/*
 * Copyright (C) 2026 XiaoTong6666
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package io.github.xiaotong6666.fusehide.runtime;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.util.Log;
import io.github.xiaotong6666.fusehide.config.HideConfig;
import io.github.xiaotong6666.fusehide.config.HideConfigNativeBridge;
import io.github.xiaotong6666.fusehide.config.HideConfigStore;
import io.github.xiaotong6666.fusehide.config.PackageHideRule;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

final class ConfigReloadHelper {
    private static final String APP_PACKAGE = io.github.xiaotong6666.fusehide.BuildConfig.APPLICATION_ID;
    private static final long CONFIG_RETRY_DELAY_MS = 15000L;
    private static final int CONFIG_MAX_RETRIES = 8;

    private final Handler mainHandler;
    private final Context appContext;
    // Lifecycle/queue state belongs to the main looper. Only the generation is
    // read by the worker; all native configuration writes run on that worker.
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> new Thread(r, "FuseHide-config"));
    private volatile long generation;
    private Request active;
    private Request pending;
    private boolean configLoadCompleted;
    private boolean reloadAfterUnlock;
    private int pendingConfigRetryCount;
    // Worker-owned: never restore an old snapshot over a successfully applied config.
    private boolean configApplied;
    private String appliedToken;
    private final Runnable configRetryRunnable = () -> startConfigReload("delayed_retry_" + pendingConfigRetryCount);

    private static final class Request {
        final long generation;
        final String source;
        final String token;
        final AtomicBoolean finished = new AtomicBoolean();

        Request(long generation, String source, String token) {
            this.generation = generation;
            this.source = source;
            this.token = token;
        }
    }

    ConfigReloadHelper(Context context, Handler mainHandler) {
        this.appContext = context;
        this.mainHandler = mainHandler;
    }

    private static java.util.List<String> splitRuleLines(String value) {
        if (value == null || value.isEmpty()) {
            return java.util.Collections.emptyList();
        }
        final java.util.ArrayList<String> out = new java.util.ArrayList<>();
        for (String line : value.split("\\n")) {
            final String trimmed = line.trim();
            if (!trimmed.isEmpty()) {
                out.add(trimmed);
            }
        }
        return out;
    }

    static HideConfig currentNativeHideConfig() {
        final String[][] snapshot = HideConfigNativeBridge.getCurrentConfigSnapshot();
        final String[] rulePackages = snapshot[5];
        final String[] ruleRoots = snapshot[6];
        final String[] ruleRelatives = snapshot[7];
        final java.util.ArrayList<PackageHideRule> packageRules = new java.util.ArrayList<>();
        for (int i = 0; i < rulePackages.length; i++) {
            final java.util.List<String> roots =
                    i < ruleRoots.length ? splitRuleLines(ruleRoots[i]) : java.util.Collections.emptyList();
            final java.util.List<String> relatives =
                    i < ruleRelatives.length ? splitRuleLines(ruleRelatives[i]) : java.util.Collections.emptyList();
            packageRules.add(new PackageHideRule(rulePackages[i], roots, relatives));
        }
        return new HideConfig(
                "1".equals(snapshot[0][0]),
                java.util.Arrays.asList(snapshot[1]),
                java.util.Arrays.asList(snapshot[2]),
                java.util.Arrays.asList(snapshot[3]),
                java.util.Arrays.asList(snapshot[4]),
                packageRules,
                "1".equals(snapshot[0][1]),
                java.util.Arrays.asList(snapshot[8]));
    }

    private static void sendConfigStatus(Context context, String requestedToken, boolean applied, String message) {
        context.sendBroadcast(new Intent(HideConfigStore.ACTION_SET_CONFIG_STATUS)
                .setPackage(APP_PACKAGE)
                .putExtra(HideConfigStore.EXTRA_RELOAD_TOKEN, requestedToken)
                .putExtra(HideConfigStore.EXTRA_RELOAD_APPLIED, applied)
                .putExtra(HideConfigStore.EXTRA_RELOAD_MESSAGE, message));
    }

    private boolean isCurrent(Request request) {
        return !request.finished.get() && request.generation == generation;
    }

    private boolean applyConfig(Request request, Bundle bundle) {
        if (!isCurrent(request) || !HideConfigStore.applyBundleToNative(bundle)) return false;
        configApplied = true;
        appliedToken = HideConfigStore.reloadTokenFromBundle(bundle);
        return true;
    }

    private void runRequest(Request request) {
        try {
            if (!isCurrent(request)) {
                finish(request, false, false, "superseded", request.source, false);
                return;
            }
            if (request.token == null && !configApplied) {
                Bundle snapshot = HideConfigStore.loadInjectedProcessSnapshotBundle(appContext);
                if (applyConfig(request, snapshot)) {
                    Log.d("FuseHide", "initial config loaded from media snapshot");
                }
            }
            Bundle provider = HideConfigStore.loadViaProviderBundle(appContext);
            if (!isCurrent(request)) {
                finish(request, false, false, "superseded", request.source, false);
                return;
            }
            if (request.token == null) {
                if (provider != null && applyInitial(request, provider, "provider")) return;
            } else if (request.token.equals(HideConfigStore.reloadTokenFromBundle(provider))) {
                applyExplicit(request, provider, "provider");
                return;
            }
            // A fallback can complete on the main looper. Re-enter the same worker,
            // and keep the logical request active until it has finished.
            HideConfigStore.requestInjectedProcessConfigBundle(
                    appContext,
                    bundle -> worker.execute(() -> {
                        if (request.finished.get()) return;
                        try {
                            if (request.token == null) {
                                if (!applyInitial(request, bundle, "broadcast_fallback")) {
                                    finish(request, false, false, "hide config unavailable", request.source, false);
                                }
                            } else {
                                applyExplicit(request, bundle, "broadcast_fallback");
                            }
                        } catch (Throwable th) {
                            fail(request, th);
                        }
                    }));
        } catch (Throwable th) {
            fail(request, th);
        }
    }

    private boolean persistSnapshot(Request request, HideConfig config, String token) {
        // The single config worker serializes persistence with publication.
        // Stop retrying immediately when a newer request supersedes this one.
        for (int attempt = 0; attempt < 3 && isCurrent(request); attempt++) {
            if (attempt != 0) {
                try {
                    Thread.sleep(attempt * 250L);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return false;
                }
                if (!isCurrent(request)) return false;
            }
            try {
                if (HideConfigStore.saveInjectedProcessSnapshot(appContext, config, token)) return true;
            } catch (Exception error) {
                Log.w("FuseHide", "save injected snapshot attempt=" + (attempt + 1), error);
            }
        }
        return false;
    }

    private boolean applyInitial(Request request, Bundle bundle, String source) {
        if (!isCurrent(request)) {
            finish(request, false, false, "superseded", source, false);
            return true;
        }
        HideConfig config = HideConfigStore.fromBundle(bundle);
        if (config == null) return false;
        String token = HideConfigStore.reloadTokenFromBundle(bundle);
        boolean same = token != null && !token.isEmpty() && configApplied && token.equals(appliedToken);
        if (!same && !applyConfig(request, bundle)) return false;
        boolean persisted = persistSnapshot(request, config, token);
        if (source.equals("broadcast_fallback")) {
            Log.d("FuseHide", "initial config fallback applied=true");
        }
        finish(request, true, persisted, persisted ? "initial config applied" : "snapshot save failed", source, false);
        return true;
    }

    private void applyExplicit(Request request, Bundle bundle, String source) {
        HideConfig config = HideConfigStore.fromBundle(bundle);
        String bundleToken = HideConfigStore.reloadTokenFromBundle(bundle);
        boolean matches = request.token.equals(bundleToken);
        if (!isCurrent(request)) {
            finish(request, false, false, "superseded", source, matches);
            return;
        }
        boolean nativeApplied = false;
        boolean ready = false;
        String message;
        if (bundle == null || config == null) {
            message = "hide config unavailable";
        } else if (!matches) {
            message = "reload token mismatch";
        } else if (!(nativeApplied = applyConfig(request, bundle))) {
            message = "apply failed";
        } else if (!isCurrent(request)) {
            message = "superseded";
        } else if (!persistSnapshot(request, config, bundleToken)) {
            message = "snapshot save failed";
        } else {
            boolean notificationsFinished = HideConfigNativeBridge.waitForHideInvalidations(12000);
            boolean callbacksCovered = HideConfigNativeBridge.hasCompleteFuseCallbackCoverage();
            message = !callbacksCovered
                    ? "config applied; FUSE callback coverage incomplete"
                    : notificationsFinished
                            ? "config applied; invalidation notifications finished (not atomic)"
                            : "config applied; invalidation pending or failed";
            ready = callbacksCovered && notificationsFinished;
        }
        finish(request, nativeApplied, ready, message, source, matches);
    }

    private void fail(Request request, Throwable th) {
        Log.e("FuseHide", "config reload failed source=" + request.source, th);
        finish(request, false, false, "config reload failed", request.source, false);
    }

    private void finish(
            Request request, boolean applied, boolean ready, String message, String source, boolean matches) {
        if (!request.finished.compareAndSet(false, true)) return;
        mainHandler.post(() -> {
            if (active != request) return;
            active = null;
            boolean current = request.generation == generation;
            if (request.token != null) {
                try {
                    sendConfigStatus(appContext, request.token, current && ready, current ? message : "superseded");
                } catch (Throwable th) {
                    Log.e("FuseHide", "send config status", th);
                }
                Log.d(
                        "FuseHide",
                        "config reload source=" + source + " ready=" + (current && ready) + " tokenMatches=" + matches
                                + " message=" + (current ? message : "superseded"));
            }
            if (current && applied) {
                configLoadCompleted = true;
                pendingConfigRetryCount = 0;
                mainHandler.removeCallbacks(configRetryRunnable);
            }
            if (pending != null) {
                Request next = pending;
                pending = null;
                dispatch(next);
            } else if (reloadAfterUnlock) {
                reloadAfterUnlock = false;
                configLoadCompleted = false;
                pendingConfigRetryCount = 0;
                startConfigReload("user_unlocked_pending");
            } else if (!configLoadCompleted) {
                scheduleConfigRetry(request.source);
            }
            if (request.token == null) {
                Log.d(
                        "FuseHide",
                        "config reload source=" + request.source + " applied=" + (current && applied) + " persisted="
                                + (current && ready));
            }
        });
    }

    private void dispatch(Request request) {
        active = request;
        worker.execute(() -> runRequest(request));
    }

    private void scheduleConfigRetry(String source) {
        if (configLoadCompleted || pendingConfigRetryCount >= CONFIG_MAX_RETRIES) {
            if (!configLoadCompleted) Log.w("FuseHide", "config retry exhausted source=" + source);
            return;
        }
        pendingConfigRetryCount++;
        mainHandler.removeCallbacks(configRetryRunnable);
        mainHandler.postDelayed(configRetryRunnable, CONFIG_RETRY_DELAY_MS);
        Log.d(
                "FuseHide",
                "scheduled config retry source=" + source + " attempt=" + pendingConfigRetryCount + " delayMs="
                        + CONFIG_RETRY_DELAY_MS);
    }

    void startConfigReload(String source) {
        if (configLoadCompleted || active != null) return;
        dispatch(new Request(++generation, source, null));
    }

    void requestReload(String token) {
        if (token == null || token.isEmpty()) return;
        if ((active != null && token.equals(active.token) && pending == null)
                || (pending != null && token.equals(pending.token))) return;
        mainHandler.removeCallbacks(configRetryRunnable);
        Request next = new Request(++generation, "explicit", token);
        if (active == null) {
            dispatch(next);
        } else {
            // At most one waiting reload. The current worker may finish an in-flight
            // native call, but it cannot apply anything after the newer request runs.
            if (pending != null && pending.finished.compareAndSet(false, true)) {
                try {
                    sendConfigStatus(appContext, pending.token, false, "superseded");
                } catch (Exception error) {
                    Log.w("FuseHide", "send superseded config status", error);
                }
            }
            pending = next;
        }
    }

    void onSystemStateChanged(String action) {
        if (action == null || configLoadCompleted) return;
        if (Intent.ACTION_USER_UNLOCKED.equals(action) && active != null) {
            reloadAfterUnlock = true;
            return;
        }
        pendingConfigRetryCount = 0;
        mainHandler.removeCallbacks(configRetryRunnable);
        Log.d("FuseHide", "system config trigger action=" + action);
        startConfigReload(action);
    }
}
