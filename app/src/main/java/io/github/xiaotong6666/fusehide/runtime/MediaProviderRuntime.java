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

import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import androidx.core.content.ContextCompat;
import io.github.xiaotong6666.fusehide.config.DebugLogSettings;
import io.github.xiaotong6666.fusehide.config.HideConfig;
import io.github.xiaotong6666.fusehide.config.HideConfigNativeBridge;
import io.github.xiaotong6666.fusehide.config.HideConfigStore;
import io.github.xiaotong6666.fusehide.status.StatusBroadcastReceiver;

/** Shared Java runtime for the injected MediaProvider process. */
public final class MediaProviderRuntime {
    private static final String APP_PACKAGE = io.github.xiaotong6666.fusehide.BuildConfig.APPLICATION_ID;
    private static final String ACTION_GET_STATUS = APP_PACKAGE + ".GET_STATUS";
    private final Context appContext;
    private final String backend;
    private final ConfigReloadHelper configReload;

    private MediaProviderRuntime(Context context, String backend, Handler handler) {
        this.appContext = context;
        this.backend = backend;
        this.configReload = new ConfigReloadHelper(context, handler);
    }

    public static void start(Context context, String backend) {
        if (context == null) return;
        Handler handler = new Handler(Looper.getMainLooper());
        MediaProviderRuntime runtime = new MediaProviderRuntime(context, backend, handler);
        handler.post(runtime::registerStatusReceiver);
    }

    @SuppressLint({"DiscouragedPrivateApi", "PrivateApi"})
    private void registerStatusReceiver() {
        try {
            final Context app = appContext;
            if (app == null) {
                return;
            }
            StatusBroadcastReceiver receiver = new StatusBroadcastReceiver(
                    app instanceof android.content.ContextWrapper
                            ? (android.content.ContextWrapper) app
                            : new android.content.ContextWrapper(app),
                    0,
                    backend);
            IntentFilter filter = new IntentFilter(ACTION_GET_STATUS);
            if (Build.VERSION.SDK_INT >= 33) {
                app.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
            } else {
                ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_EXPORTED);
            }

            BroadcastReceiver configReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    final PendingResult pendingResult = goAsync();
                    final String requestedToken = intent.getStringExtra(HideConfigStore.EXTRA_RELOAD_TOKEN);
                    new Thread(() -> {
                                final android.os.Bundle bundle = HideConfigStore.loadViaProviderBundle(app);
                                final String providerToken = HideConfigStore.reloadTokenFromBundle(bundle);
                                final boolean providerTokenMatches =
                                        requestedToken != null && requestedToken.equals(providerToken);
                                if (bundle != null && providerTokenMatches) {
                                    ConfigReloadHelper.finishConfigReload(
                                            app, requestedToken, bundle, "provider", pendingResult);
                                    return;
                                }
                                HideConfigStore.requestInjectedProcessConfigBundle(
                                        app,
                                        fallbackBundle -> ConfigReloadHelper.finishConfigReload(
                                                app,
                                                requestedToken,
                                                fallbackBundle,
                                                "broadcast_fallback",
                                                pendingResult));
                            })
                            .start();
                }
            };
            IntentFilter configFilter = new IntentFilter(HideConfigStore.ACTION_RELOAD_HIDE_CONFIG);
            if (Build.VERSION.SDK_INT >= 33) {
                app.registerReceiver(configReceiver, configFilter, Context.RECEIVER_EXPORTED);
            } else {
                ContextCompat.registerReceiver(app, configReceiver, configFilter, ContextCompat.RECEIVER_EXPORTED);
            }

            BroadcastReceiver queryReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    final String queryToken = intent.getStringExtra(HideConfigStore.EXTRA_QUERY_TOKEN);
                    final HideConfig config = ConfigReloadHelper.currentNativeHideConfig();
                    Intent reply = new Intent(HideConfigStore.ACTION_SET_APPLIED_HIDE_CONFIG)
                            .setPackage(APP_PACKAGE)
                            .putExtra(HideConfigStore.EXTRA_QUERY_TOKEN, queryToken)
                            .putExtras(HideConfigStore.toBundle(config));
                    app.sendBroadcast(reply);
                    Log.d("FuseHide", "reported applied hide config queryToken=" + queryToken);
                }
            };
            IntentFilter queryFilter = new IntentFilter(HideConfigStore.ACTION_GET_APPLIED_HIDE_CONFIG);
            if (Build.VERSION.SDK_INT >= 33) {
                app.registerReceiver(queryReceiver, queryFilter, Context.RECEIVER_EXPORTED);
            } else {
                ContextCompat.registerReceiver(app, queryReceiver, queryFilter, ContextCompat.RECEIVER_EXPORTED);
            }

            BroadcastReceiver systemStateReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    final String action = intent != null ? intent.getAction() : null;
                    configReload.onSystemStateChanged(action);
                }
            };
            IntentFilter systemFilter = new IntentFilter();
            systemFilter.addAction(Intent.ACTION_LOCKED_BOOT_COMPLETED);
            systemFilter.addAction(Intent.ACTION_BOOT_COMPLETED);
            systemFilter.addAction(Intent.ACTION_USER_UNLOCKED);
            if (Build.VERSION.SDK_INT >= 33) {
                app.registerReceiver(systemStateReceiver, systemFilter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                ContextCompat.registerReceiver(
                        app, systemStateReceiver, systemFilter, ContextCompat.RECEIVER_NOT_EXPORTED);
            }

            // The native uid-rule caches depend on PackageManager's package set, not only on the
            // serialized hide config pushed through the provider.
            BroadcastReceiver packageStateReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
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
                    HideConfigNativeBridge.notifyPackageSetChanged(reason);
                    Log.d("FuseHide", "package set changed reason=" + reason);
                }
            };
            IntentFilter packageFilter = new IntentFilter();
            packageFilter.addAction(Intent.ACTION_PACKAGE_ADDED);
            packageFilter.addAction(Intent.ACTION_PACKAGE_REMOVED);
            packageFilter.addDataScheme("package");
            if (Build.VERSION.SDK_INT >= 33) {
                app.registerReceiver(packageStateReceiver, packageFilter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                ContextCompat.registerReceiver(
                        app, packageStateReceiver, packageFilter, ContextCompat.RECEIVER_NOT_EXPORTED);
            }

            DebugLogSettings.registerInjectedProcess(app);
            configReload.startConfigReload("initial");
            Log.d("FuseHide", "registered");
        } catch (Throwable th) {
            Log.e("FuseHide", "register", th);
        }
    }
}
