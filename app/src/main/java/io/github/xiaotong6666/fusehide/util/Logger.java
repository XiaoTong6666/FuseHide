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

package io.github.xiaotong6666.fusehide.util;

import android.util.Log;

/** A single logcat tag, with the originating component in the message. */
public final class Logger {
    public static final String TAG = "FuseHide";
    private final String prefix;

    public Logger(String component) {
        prefix = "[" + component + "] ";
    }

    public void v(String message) {
        Log.v(TAG, prefix + message);
    }

    public void v(String message, Throwable error) {
        Log.v(TAG, prefix + message, error);
    }

    public void d(String message) {
        Log.d(TAG, prefix + message);
    }

    public void d(String message, Throwable error) {
        Log.d(TAG, prefix + message, error);
    }

    public void i(String message) {
        Log.i(TAG, prefix + message);
    }

    public void i(String message, Throwable error) {
        Log.i(TAG, prefix + message, error);
    }

    public void e(String message) {
        Log.e(TAG, prefix + message);
    }

    public void e(String message, Throwable error) {
        Log.e(TAG, prefix + message, error);
    }

    public void w(String message) {
        Log.w(TAG, prefix + message);
    }

    public void w(String message, Throwable error) {
        Log.w(TAG, prefix + message, error);
    }
}
