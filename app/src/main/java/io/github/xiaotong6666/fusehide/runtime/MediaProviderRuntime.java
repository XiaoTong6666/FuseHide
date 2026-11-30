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
import android.content.IntentFilter;
import android.os.Handler;
import android.os.Looper;
import io.github.xiaotong6666.fusehide.config.DebugLogSettings;
import io.github.xiaotong6666.fusehide.config.HideConfig;
import io.github.xiaotong6666.fusehide.config.HideConfigNativeBridge;
import io.github.xiaotong6666.fusehide.config.HideConfigStore;
import io.github.xiaotong6666.fusehide.status.StatusBroadcastReceiver;
import io.github.xiaotong6666.fusehide.util.Logger;

/** Shared Java runtime for the injected MediaProvider process. */
public final class MediaProviderRuntime {
    private static final Logger LOGGER = new Logger("Runtime");

    private static final String APP_PACKAGE = io.github.xiaotong6666.fusehide.BuildConfig.APPLICATION_ID;
    private static final String ACTION_GET_STATUS = APP_PACKAGE + ".GET_STATUS";
    // Main-looper owned; native arbitration still guards different class loaders.
    private static MediaProviderRuntime instance;
    private static final int MAX_START_ATTEMPTS = 3;
    private final Context appContext;
    private final String backend;
    private final ConfigReloadHelper configReload;
    private final Handler mainHandler;
    private final ReceiverHelper receivers;
    private int startAttempts;
    private boolean started;

    private MediaProviderRuntime(Context context, String backend, Handler handler) {
        this.appContext = context;
        this.backend = backend;
        this.mainHandler = handler;
        this.receivers = new ReceiverHelper(context);
        this.configReload = new ConfigReloadHelper(context, handler);
    }

    public static void start(Context context, String backend) {
        if (context == null) return;
        Handler handler = new Handler(Looper.getMainLooper());
        handler.post(() -> {
            if (instance != null) {
                if (!instance.backend.equals(backend)) {
                    LOGGER.w("ignore competing Java runtime backend=" + backend);
                }
                return;
            }
            try {
                Context app = context.getApplicationContext();
                instance = new MediaProviderRuntime(app != null ? app : context, backend, handler);
                instance.registerStatusReceiver();
            } catch (Throwable th) {
                LOGGER.e("start Java runtime", th);
            }
        });
    }

    private void registerStatusReceiver() {
        startAttempts++;
        final Context app = appContext;
        try {
            BroadcastReceiver configReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (!started || intent == null) return;
                    // The reload ACK is a separate token-based broadcast. Do not
                    // keep a PendingResult open across provider IO or invalidation waits.
                    try {
                        configReload.requestReload(intent.getStringExtra(HideConfigStore.EXTRA_RELOAD_TOKEN));
                    } catch (Throwable th) {
                        LOGGER.e("request config reload", th);
                    }
                }
            };
            IntentFilter configFilter = new IntentFilter(HideConfigStore.ACTION_RELOAD_HIDE_CONFIG);
            receivers.register(configReceiver, configFilter, true);

            BroadcastReceiver queryReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (!started || intent == null) return;
                    try {
                        final String queryToken = intent.getStringExtra(HideConfigStore.EXTRA_QUERY_TOKEN);
                        final HideConfig config = ConfigReloadHelper.currentNativeHideConfig();
                        Intent reply = new Intent(HideConfigStore.ACTION_SET_APPLIED_HIDE_CONFIG)
                                .setPackage(APP_PACKAGE)
                                .putExtra(HideConfigStore.EXTRA_QUERY_TOKEN, queryToken)
                                .putExtras(HideConfigStore.toBundle(config));
                        app.sendBroadcast(reply);
                        LOGGER.d("reported applied hide config queryToken=" + queryToken);
                    } catch (Throwable th) {
                        LOGGER.e("query applied config", th);
                    }
                }
            };
            IntentFilter queryFilter = new IntentFilter(HideConfigStore.ACTION_GET_APPLIED_HIDE_CONFIG);
            receivers.register(queryReceiver, queryFilter, true);

            BroadcastReceiver systemStateReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (!started || intent == null) return;
                    final String action = intent != null ? intent.getAction() : null;
                    configReload.onSystemStateChanged(action);
                }
            };
            IntentFilter systemFilter = new IntentFilter();
            systemFilter.addAction(Intent.ACTION_LOCKED_BOOT_COMPLETED);
            systemFilter.addAction(Intent.ACTION_BOOT_COMPLETED);
            systemFilter.addAction(Intent.ACTION_USER_UNLOCKED);
            receivers.register(systemStateReceiver, systemFilter, false);

            // The native uid-rule caches depend on PackageManager's package set, not only on the
            // serialized hide config pushed through the provider.
            BroadcastReceiver packageStateReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (!started || intent == null) return;
                    final String action = intent != null ? intent.getAction() : null;
                    if (action == null) {
                        return;
                    }
                    // Package replacement emits remove/add pairs for the same app. Skip that churn
                    // and only invalidate when the uid-visible package set really changes.
                    if (intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) {
                        return;
                    }
                    final String pkg =
                            intent.getData() != null ? intent.getData().getSchemeSpecificPart() : null;
                    final String reason = pkg == null ? action : action + ":" + pkg;
                    try {
                        HideConfigNativeBridge.notifyPackageSetChanged(reason);
                        LOGGER.d("package set changed reason=" + reason);
                    } catch (Throwable th) {
                        LOGGER.e("notify package set changed", th);
                    }
                }
            };
            IntentFilter packageFilter = new IntentFilter();
            packageFilter.addAction(Intent.ACTION_PACKAGE_ADDED);
            packageFilter.addAction(Intent.ACTION_PACKAGE_REMOVED);
            packageFilter.addDataScheme("package");
            receivers.register(packageStateReceiver, packageFilter, false);
            // Register status last, so partially registered runtimes never advertise readiness.
            StatusBroadcastReceiver receiver = new StatusBroadcastReceiver(
                    app instanceof android.content.ContextWrapper
                            ? (android.content.ContextWrapper) app
                            : new android.content.ContextWrapper(app),
                    0,
                    backend);
            IntentFilter filter = new IntentFilter(ACTION_GET_STATUS);
            receivers.register(receiver, filter, true);

        } catch (Throwable th) {
            LOGGER.e("register", th);
            // Never retry over partially registered receivers whose ownership is uncertain.
            if (receivers.rollback() && startAttempts < MAX_START_ATTEMPTS) {
                mainHandler.postDelayed(this::registerStatusReceiver, 1000);
            }
            return;
        }
        started = true;
        try {
            DebugLogSettings.registerInjectedProcess(app);
        } catch (Throwable th) {
            LOGGER.e("register debug settings", th);
        }
        configReload.startConfigReload("initial");
        LOGGER.d("registered");
    }
}
