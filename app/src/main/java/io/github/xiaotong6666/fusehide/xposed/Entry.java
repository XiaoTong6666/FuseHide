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

package io.github.xiaotong6666.fusehide.xposed;

import android.annotation.SuppressLint;
import android.app.Application;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam;
import io.github.xiaotong6666.fusehide.config.HideConfigNativeBridge;
import io.github.xiaotong6666.fusehide.config.HideConfigStore;
import io.github.xiaotong6666.fusehide.runtime.MediaProviderRuntime;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

public class Entry extends XposedModule {
    private static final String PACKAGE_MEDIA = HideConfigStore.PACKAGE_MEDIA;
    private static final String PACKAGE_MEDIA_GOOGLE = HideConfigStore.PACKAGE_MEDIA_GOOGLE;
    private final AtomicBoolean entryStarted = new AtomicBoolean();
    private final AtomicBoolean applicationCaptured = new AtomicBoolean();

    @Override
    @SuppressLint("PrivateApi")
    public void onPackageLoaded(@androidx.annotation.NonNull PackageLoadedParam param) {
        final String packageName = param.getPackageName();
        if (!PACKAGE_MEDIA.equals(packageName) && !PACKAGE_MEDIA_GOOGLE.equals(packageName)) {
            return;
        }

        if (!entryStarted.compareAndSet(false, true)) return;
        try {
            System.loadLibrary("fusehide");
        } catch (Throwable th) {
            Log.e("FuseHide", "load native runtime", th);
            return;
        }
        if (Build.SUPPORTED_ABIS.length > 0 && "x86_64".equals(Build.SUPPORTED_ABIS[0])) {
            if (!HideConfigNativeBridge.startXposedNativeHookObserver()) {
                Log.w("FuseHide", "x64 LSPosed FUSE bootstrap unavailable; hiding not verified");
            }
        }
        Log.d("FuseHide", "injected");

        final ClassLoader classLoader = param.getDefaultClassLoader();

        hookApplicationAttach(classLoader);

        if ((param.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            try {
                Class<?> mediaProviderClass = classLoader.loadClass("com.android.providers.media.MediaProvider");
                Method targetMethod = mediaProviderClass.getMethod(
                        "isUidAllowedAccessToDataOrObbPathForFuse", int.class, String.class);
                hook(targetMethod).intercept(chain -> {
                    Object result = chain.proceed();
                    Log.d(
                            "FuseHide",
                            "isUidAllowedAccessToDataOrObbPathForFuse uid="
                                    + chain.getArgs().get(0)
                                    + " path="
                                    + chain.getArgs().get(1)
                                    + " result="
                                    + result);
                    return result;
                });
            } catch (Throwable th) {
                Log.e("FuseHide", "hook isUidAllowedAccessToDataOrObbPathForFuse", th);
            }
        }
    }

    @SuppressLint({"DiscouragedPrivateApi", "PrivateApi"})
    private void hookApplicationAttach(ClassLoader classLoader) {
        try {
            Class<?> applicationClass = classLoader.loadClass("android.app.Application");
            Method attachMethod = applicationClass.getDeclaredMethod("attach", Context.class);
            hook(attachMethod).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    captureApplication((Application) chain.getThisObject(), "attach hook");
                } catch (Throwable th) {
                    Log.e("FuseHide", "capture Application", th);
                }
                return result;
            });
        } catch (Throwable th) {
            Log.e("FuseHide", "hook Application.attach", th);
        }
        // If the attach hook was installed late, the Application may already exist.
        // Retry briefly on the main looper without holding up package loading.
        Handler handler = new Handler(Looper.getMainLooper());
        handler.post(new Runnable() {
            private int attempts;

            @Override
            public void run() {
                if (applicationCaptured.get()) return;
                try {
                    Class<?> activityThread = Class.forName("android.app.ActivityThread");
                    Method current = activityThread.getDeclaredMethod("currentApplication");
                    captureApplication((Application) current.invoke(null), "ActivityThread");
                } catch (Throwable th) {
                    Log.w("FuseHide", "get current Application", th);
                    return;
                }
                if (!applicationCaptured.get() && ++attempts < 20) handler.postDelayed(this, 250);
            }
        });
    }

    private void captureApplication(Application app, String source) {
        if (app == null
                || (!PACKAGE_MEDIA.equals(app.getPackageName()) && !PACKAGE_MEDIA_GOOGLE.equals(app.getPackageName())))
            return;
        if (!applicationCaptured.compareAndSet(false, true)) return;
        Log.d("FuseHide", "captured Application via " + source);
        MediaProviderRuntime.start(app, "xposed");
    }
}
