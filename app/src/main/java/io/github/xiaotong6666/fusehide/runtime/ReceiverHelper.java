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
import android.os.Build;
import io.github.xiaotong6666.fusehide.util.Logger;
import java.util.ArrayList;
import java.util.List;

/** Tracks receiver registrations owned by one runtime start attempt. Main thread only. */
final class ReceiverHelper {
    private static final Logger LOGGER = new Logger("Runtime");

    private final Context context;
    private final List<BroadcastReceiver> registered = new ArrayList<>();

    ReceiverHelper(Context context) {
        this.context = context;
    }

    void registerExported(BroadcastReceiver receiver, IntentFilter filter) {
        registered.add(receiver);
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            context.registerReceiver(receiver, filter);
        }
    }

    void registerProtectedSystem(BroadcastReceiver receiver, IntentFilter filter) {
        ensureProtectedSystemFilter(filter);
        registered.add(receiver);
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            // Android 12 has no dynamic RECEIVER_NOT_EXPORTED flag. Restrict this
            // path to framework protected broadcasts that third-party apps cannot
            // send instead of silently exposing an arbitrary custom action.
            context.registerReceiver(receiver, filter);
        }
    }

    void registerExported(BroadcastReceiver receiver, IntentFilter filter, String broadcastPermission) {
        registered.add(receiver);
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(receiver, filter, broadcastPermission, null, Context.RECEIVER_EXPORTED);
        } else {
            context.registerReceiver(receiver, filter, broadcastPermission, null);
        }
    }

    private static void ensureProtectedSystemFilter(IntentFilter filter) {
        for (java.util.Iterator<String> actions = filter.actionsIterator(); actions.hasNext(); ) {
            String action = actions.next();
            if (!Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action)
                    && !Intent.ACTION_BOOT_COMPLETED.equals(action)
                    && !Intent.ACTION_USER_UNLOCKED.equals(action)
                    && !Intent.ACTION_PACKAGE_ADDED.equals(action)
                    && !Intent.ACTION_PACKAGE_REMOVED.equals(action)) {
                throw new IllegalArgumentException("non-protected action in system-only receiver: " + action);
            }
        }
    }

    boolean rollback() {
        for (int i = registered.size() - 1; i >= 0; i--) {
            try {
                context.unregisterReceiver(registered.get(i));
                registered.remove(i);
            } catch (IllegalArgumentException notRegistered) {
                registered.remove(i);
            } catch (Throwable th) {
                LOGGER.e("receiver rollback failed", th);
            }
        }
        return registered.isEmpty();
    }
}
