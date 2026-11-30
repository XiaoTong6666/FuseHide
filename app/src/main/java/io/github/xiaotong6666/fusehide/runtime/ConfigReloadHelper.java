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

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.util.Log;
import io.github.xiaotong6666.fusehide.config.HideConfig;
import io.github.xiaotong6666.fusehide.config.HideConfigNativeBridge;
import io.github.xiaotong6666.fusehide.config.HideConfigStore;
import io.github.xiaotong6666.fusehide.config.PackageHideRule;

final class ConfigReloadHelper {
    private static final String APP_PACKAGE = io.github.xiaotong6666.fusehide.BuildConfig.APPLICATION_ID;
    private static final long CONFIG_RETRY_DELAY_MS = 15000L;
    private static final int CONFIG_MAX_RETRIES = 8;

    private final Handler mainHandler;
    private final Context appContext;
    private boolean configLoadCompleted;
    private boolean configLoadInFlight;
    private boolean reloadAfterUnlock;
    private int pendingConfigRetryCount;
    private final Runnable configRetryRunnable = new Runnable() {
        @Override
        public void run() {
            startConfigReload("delayed_retry_" + pendingConfigRetryCount);
        }
    };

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
        final String[] rulePackages = HideConfigNativeBridge.getCurrentPackageRulePackages();
        final String[] ruleRoots = HideConfigNativeBridge.getCurrentPackageRuleHiddenRootEntryNames();
        final String[] ruleRelatives = HideConfigNativeBridge.getCurrentPackageRuleHiddenRelativePaths();
        final java.util.ArrayList<PackageHideRule> packageRules = new java.util.ArrayList<>();
        for (int i = 0; i < rulePackages.length; i++) {
            final java.util.List<String> roots =
                    i < ruleRoots.length ? splitRuleLines(ruleRoots[i]) : java.util.Collections.emptyList();
            final java.util.List<String> relatives =
                    i < ruleRelatives.length ? splitRuleLines(ruleRelatives[i]) : java.util.Collections.emptyList();
            packageRules.add(new PackageHideRule(rulePackages[i], roots, relatives));
        }
        return new HideConfig(
                HideConfigNativeBridge.getCurrentEnableHideAllRootEntries(),
                java.util.Arrays.asList(HideConfigNativeBridge.getCurrentHideAllRootEntriesExemptions()),
                java.util.Arrays.asList(HideConfigNativeBridge.getCurrentHiddenRootEntryNames()),
                java.util.Arrays.asList(HideConfigNativeBridge.getCurrentHiddenRelativePaths()),
                java.util.Arrays.asList(HideConfigNativeBridge.getCurrentHiddenPackages()),
                packageRules,
                HideConfigNativeBridge.getCurrentEnableHideAllPublicRootEntries(),
                java.util.Arrays.asList(HideConfigNativeBridge.getCurrentHideAllPublicRootEntriesExemptions()));
    }

    private static void sendConfigStatus(Context context, String requestedToken, boolean applied, String message) {
        context.sendBroadcast(new Intent(HideConfigStore.ACTION_SET_CONFIG_STATUS)
                .setPackage(APP_PACKAGE)
                .putExtra(HideConfigStore.EXTRA_RELOAD_TOKEN, requestedToken)
                .putExtra(HideConfigStore.EXTRA_RELOAD_APPLIED, applied)
                .putExtra(HideConfigStore.EXTRA_RELOAD_MESSAGE, message));
    }

    static void finishConfigReload(
            Context context,
            String requestedToken,
            android.os.Bundle bundle,
            String source,
            BroadcastReceiver.PendingResult pendingResult) {
        try {
            final HideConfig config = HideConfigStore.fromBundle(bundle);
            final String bundleToken = HideConfigStore.reloadTokenFromBundle(bundle);
            final boolean tokenMatches = requestedToken != null && requestedToken.equals(bundleToken);
            boolean applied = false;
            String message;
            if (bundle == null || config == null) {
                message = "hide config unavailable";
            } else if (!tokenMatches) {
                message = "reload token mismatch";
            } else {
                applied = HideConfigStore.applyBundleToNative(bundle);
                if (applied) {
                    applied = HideConfigStore.saveInjectedProcessSnapshot(context, config, bundleToken);
                    if (applied) {
                        final boolean notificationsFinished = HideConfigNativeBridge.waitForHideInvalidations(12000);
                        final boolean callbacksCovered = HideConfigNativeBridge.hasCompleteFuseCallbackCoverage();
                        message = !callbacksCovered
                                ? "config applied; FUSE callback coverage incomplete"
                                : notificationsFinished
                                        ? "config applied; invalidation notifications finished (not atomic)"
                                        : "config applied; invalidation pending or failed";
                        applied = callbacksCovered && notificationsFinished;
                    } else {
                        message = "snapshot save failed";
                    }
                } else {
                    message = "apply failed";
                }
            }
            sendConfigStatus(context, requestedToken, applied, message);
            Log.d(
                    "FuseHide",
                    "config reload source=" + source + " ready=" + applied + " tokenMatches=" + tokenMatches
                            + " message=" + message);
        } finally {
            pendingResult.finish();
        }
    }

    private void onConfigReloadFinished(String source, boolean applied) {
        configLoadInFlight = false;
        if (reloadAfterUnlock) {
            reloadAfterUnlock = false;
            pendingConfigRetryCount = 0;
            mainHandler.removeCallbacks(configRetryRunnable);
            startConfigReload("user_unlocked_pending");
            return;
        }
        if (applied) {
            configLoadCompleted = true;
            pendingConfigRetryCount = 0;
            mainHandler.removeCallbacks(configRetryRunnable);
            Log.d("FuseHide", "config reload source=" + source + " applied=true");
            return;
        }
        Log.d("FuseHide", "config reload source=" + source + " applied=false");
        scheduleConfigRetry(source);
    }

    private void scheduleConfigRetry(String source) {
        if (appContext == null || configLoadCompleted) {
            return;
        }
        if (pendingConfigRetryCount >= CONFIG_MAX_RETRIES) {
            Log.w("FuseHide", "config retry exhausted source=" + source);
            return;
        }
        pendingConfigRetryCount += 1;
        mainHandler.removeCallbacks(configRetryRunnable);
        mainHandler.postDelayed(configRetryRunnable, CONFIG_RETRY_DELAY_MS);
        Log.d(
                "FuseHide",
                "scheduled config retry source="
                        + source
                        + " attempt="
                        + pendingConfigRetryCount
                        + " delayMs="
                        + CONFIG_RETRY_DELAY_MS);
    }

    void startConfigReload(String source) {
        final Context context = appContext;
        if (context == null || configLoadCompleted || configLoadInFlight) {
            return;
        }
        configLoadInFlight = true;
        HideConfigStore.reloadInjectedProcessConfig(context, applied -> onConfigReloadFinished(source, applied));
    }

    void onSystemStateChanged(String action) {
        if (action == null || configLoadCompleted) {
            return;
        }
        if (Intent.ACTION_USER_UNLOCKED.equals(action) && configLoadInFlight) {
            reloadAfterUnlock = true;
            return;
        }
        pendingConfigRetryCount = 0;
        mainHandler.removeCallbacks(configRetryRunnable);
        Log.d("FuseHide", "system config trigger action=" + action);
        startConfigReload(action);
    }
}
