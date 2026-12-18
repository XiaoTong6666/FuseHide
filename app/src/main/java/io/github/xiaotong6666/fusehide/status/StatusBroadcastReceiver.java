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

package io.github.xiaotong6666.fusehide.status;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.os.Build;
import android.os.Process;
import io.github.xiaotong6666.fusehide.config.HideConfigNativeBridge;
import io.github.xiaotong6666.fusehide.util.Logger;
import java.util.concurrent.atomic.AtomicBoolean;

public final class StatusBroadcastReceiver extends BroadcastReceiver {
    private static final Logger LOGGER = new Logger("Status");

    private static final String APP_PACKAGE = io.github.xiaotong6666.fusehide.BuildConfig.APPLICATION_ID;
    private static final String ACTION_GET_STATUS = APP_PACKAGE + ".GET_STATUS";
    private static final String ACTION_SET_STATUS = APP_PACKAGE + ".SET_STATUS";
    private static final String EXTRA_STATUS_QUERY_TOKEN = APP_PACKAGE + ".extra.STATUS_QUERY_TOKEN";
    private static final String EXTRA_BACKEND = APP_PACKAGE + ".extra.BACKEND";
    private static final String EXTRA_RUNTIME_CAPABILITIES = APP_PACKAGE + ".extra.RUNTIME_CAPABILITIES";
    private static final String PACKAGE_MEDIA = "com.android.providers.media.module";
    private static final String PACKAGE_MEDIA_GOOGLE = "com.google.android.providers.media.module";

    public interface HookStatusCallback {
        String getActiveStatusCheckToken();

        void onHookStatusReceived(String packageName, int pid, String backend, int capabilities);
    }

    private final int mode;
    private final ContextWrapper owner;
    private final HookStatusCallback hookStatusCallback;
    private final String backend;
    private final AtomicBoolean statusProbeInFlight = new AtomicBoolean();

    @SuppressWarnings("deprecation")
    private static PendingIntent getPendingIntentExtra(Intent intent) {
        if (Build.VERSION.SDK_INT >= 33) {
            return intent.getParcelableExtra("EXTRA_PENDING_INTENT", PendingIntent.class);
        }
        return intent.getParcelableExtra("EXTRA_PENDING_INTENT");
    }

    public StatusBroadcastReceiver(ContextWrapper owner, int mode) {
        this(owner, mode, null, null);
    }

    public StatusBroadcastReceiver(ContextWrapper owner, int mode, HookStatusCallback hookStatusCallback) {
        this(owner, mode, null, hookStatusCallback);
    }

    public StatusBroadcastReceiver(ContextWrapper owner, int mode, String backend) {
        this(owner, mode, backend, null);
    }

    private StatusBroadcastReceiver(
            ContextWrapper owner, int mode, String backend, HookStatusCallback hookStatusCallback) {
        this.mode = mode;
        this.owner = owner;
        this.backend = backend;
        this.hookStatusCallback = hookStatusCallback;
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (mode == 0) {
            handleGetStatus(intent);
        } else {
            handleSetStatus(intent);
        }
    }

    private void handleGetStatus(Intent intent) {
        try {
            LOGGER.d("recv " + intent);
            PendingIntent pendingIntent = getPendingIntentExtra(intent);
            if (pendingIntent == null) {
                LOGGER.e("no pendingintent?");
                return;
            }
            if (!APP_PACKAGE.equals(pendingIntent.getCreatorPackage())) {
                LOGGER.e("invalid pkg " + pendingIntent.getCreatorPackage());
                return;
            }

            String token = intent.getStringExtra(EXTRA_STATUS_QUERY_TOKEN);
            if (token == null || token.isEmpty() || !statusProbeInFlight.compareAndSet(false, true)) return;
            // Mount/Session inspection may acquire native locks. Keep it off the
            // MediaProvider main looper, with at most one outstanding status probe.
            PendingResult result = goAsync();
            try {
                new Thread(
                                () -> {
                                    try {
                                        int capabilities = 0;
                                        try {
                                            capabilities = HideConfigNativeBridge.getRuntimeCapabilities();
                                        } catch (Throwable th) {
                                            LOGGER.e("query native capabilities", th);
                                        }
                                        sendStatus(token, capabilities);
                                    } finally {
                                        statusProbeInFlight.set(false);
                                        result.finish();
                                    }
                                },
                                "FuseHide-status")
                        .start();
            } catch (Throwable th) {
                statusProbeInFlight.set(false);
                result.finish();
                throw th;
            }
        } catch (Throwable th) {
            LOGGER.e("send: ", th);
        }
    }

    private void sendStatus(String token, int capabilities) {
        try {
            Intent statusIntent = new Intent(ACTION_SET_STATUS).setPackage(APP_PACKAGE);
            statusIntent.putExtra(
                    "EXTRA_PENDING_INTENT",
                    PendingIntent.getBroadcast(owner, 1, statusIntent, PendingIntent.FLAG_IMMUTABLE));
            statusIntent.putExtra("EXTRA_PID", Process.myPid());
            statusIntent.putExtra(EXTRA_BACKEND, backend);
            statusIntent.putExtra(EXTRA_STATUS_QUERY_TOKEN, token);
            statusIntent.putExtra(EXTRA_RUNTIME_CAPABILITIES, capabilities);
            owner.sendBroadcast(statusIntent);
        } catch (Throwable th) {
            LOGGER.e("send status", th);
        }
    }

    private void handleSetStatus(Intent intent) {
        try {
            LOGGER.d("recv status " + intent);
            if (hookStatusCallback == null) {
                LOGGER.e("status callback missing");
                return;
            }
            String token = intent.getStringExtra(EXTRA_STATUS_QUERY_TOKEN);
            String activeToken = hookStatusCallback.getActiveStatusCheckToken();
            if (token == null || !token.equals(activeToken)) {
                LOGGER.d("ignore stale status token=" + token + " active=" + activeToken);
                return;
            }
            PendingIntent pendingIntent = getPendingIntentExtra(intent);
            if (pendingIntent == null) {
                LOGGER.e("status pendingintent missing");
                return;
            }
            String creatorPackage = pendingIntent.getCreatorPackage();
            if (!PACKAGE_MEDIA.equals(creatorPackage) && !PACKAGE_MEDIA_GOOGLE.equals(creatorPackage)) {
                LOGGER.e("invalid status pkg " + creatorPackage);
                return;
            }
            hookStatusCallback.onHookStatusReceived(
                    creatorPackage,
                    intent.getIntExtra("EXTRA_PID", -1),
                    intent.getStringExtra(EXTRA_BACKEND),
                    intent.getIntExtra(EXTRA_RUNTIME_CAPABILITIES, 0));
        } catch (Throwable th) {
            LOGGER.e("send: ", th);
        }
    }
}
