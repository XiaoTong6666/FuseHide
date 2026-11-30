// Copyright (C) 2026 XiaoTong6666
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//     http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

#include "dlopen_monitor.hpp"

#include <android/dlext.h>
#include <android/log.h>
#include <dlfcn.h>
#include <jni.h>
#include <link.h>

#include <atomic>
#include <chrono>
#include <cstdio>
#include <cstring>
#include <string>
#include <string_view>
#include <thread>

#include "dex_loader.hpp"
#include "native_hook_adapter.hpp"
#include "zygisk_log.hpp"

// module.cpp provides these process-local values.
extern JavaVM* gVm;
extern void* gFuseHideHandle;

namespace {

constexpr char kLogTag[] = "FuseHide";
constexpr char kFuseJniMarker[] = "libfuse_jni.so";
constexpr char kFuseHideMarker[] = "libfusehide.so";

using LoaderDlopen = void* (*)(const char*, int, const void*);
using LoaderDlopenExt = void* (*)(const char*, int, const android_dlextinfo*, const void*);
using JniOnLoad = jint (*)(JavaVM*, void*);
using NativeInit = void* (*)(void*);
using PostNativeInit = void (*)(const char*, void*);

std::atomic<void*> gOriginalLoaderDlopen{nullptr};
std::atomic<void*> gOriginalLoaderDlopenExt{nullptr};
std::atomic_bool gDlopenMonitorActive{false};
std::atomic_bool gObserverStarted{false};
enum class FuseHideInitState : uint8_t {
    kNotStarted,
    kInitializing,
    kReady,
    kSkippedForNativeFramework,
    // JNI_OnLoad may already have made irreversible changes. Do not rerun it
    // after a partial native initialization failure.
    kFailedAfterJni,
};
std::atomic<FuseHideInitState> gFuseHideInitState{FuseHideInitState::kNotStarted};

bool HasOtherFuseHideRuntime() {
    struct SearchState {
        void* ownBase;
        bool found;
    } state{nullptr, false};
    if (gFuseHideHandle != nullptr) {
        Dl_info own{};
        if (dladdr(dlsym(gFuseHideHandle, "JNI_OnLoad"), &own) == 0) {
            return false;
        }
        state.ownBase = own.dli_fbase;
    }
    dl_iterate_phdr(
        [](dl_phdr_info* info, size_t, void* opaque) -> int {
            auto* search = static_cast<SearchState*>(opaque);
            if (info == nullptr || info->dlpi_name == nullptr ||
                reinterpret_cast<void*>(info->dlpi_addr) == search->ownBase) {
                return 0;
            }
            const std::string_view name(info->dlpi_name);
            if (name == kFuseHideMarker || name.ends_with("/libfusehide.so")) {
                search->found = true;
                return 1;
            }
            return 0;
        },
        &state);
    return state.found;
}

bool IsInitializationFinished(FuseHideInitState state) {
    return state == FuseHideInitState::kReady || state == FuseHideInitState::kFailedAfterJni ||
           state == FuseHideInitState::kSkippedForNativeFramework;
}

bool IsFuseJni(const char* name) {
    return name != nullptr && std::string_view(name).ends_with(kFuseJniMarker);
}

bool FindLoadedFuseJni(std::string* path) {
    if (path == nullptr) {
        return false;
    }
    struct SearchState {
        std::string* path;
        bool found;
    } state{path, false};
    dl_iterate_phdr(
        [](dl_phdr_info* info, size_t, void* opaque) -> int {
            auto* search = static_cast<SearchState*>(opaque);
            if (info == nullptr || info->dlpi_name == nullptr) {
                return 0;
            }
            const std::string_view name(info->dlpi_name);
            if (name.find(kFuseJniMarker) == std::string_view::npos) {
                return 0;
            }
            search->path->assign(name.data(), name.size());
            search->found = true;
            return 1;
        },
        &state);
    return state.found;
}

bool GetJniEnv(JNIEnv** env, bool* attached) {
    if (gVm == nullptr || env == nullptr || attached == nullptr) {
        return false;
    }
    *attached = false;
    const jint result = gVm->GetEnv(reinterpret_cast<void**>(env), JNI_VERSION_1_6);
    if (result == JNI_OK) {
        return true;
    }
    if (result != JNI_EDETACHED || gVm->AttachCurrentThread(env, nullptr) != JNI_OK) {
        return false;
    }
    *attached = true;
    return true;
}

void StartInjectedJavaWhenApplicationReady(JNIEnv* env) {
    if (StartInjectedJava(env)) {
        return;
    }
    std::thread([]() {
        JNIEnv* workerEnv = nullptr;
        if (gVm == nullptr || gVm->AttachCurrentThread(&workerEnv, nullptr) != JNI_OK ||
            workerEnv == nullptr) {
            __android_log_print(ANDROID_LOG_ERROR, kLogTag,
                                "failed to attach Java initialization worker");
            return;
        }
        constexpr int kMaxAttempts = 100;
        for (int attempt = 1; attempt <= kMaxAttempts; ++attempt) {
            std::this_thread::sleep_for(std::chrono::milliseconds(100));
            if (StartInjectedJava(workerEnv)) {
                __android_log_print(ANDROID_LOG_INFO, kLogTag,
                                    "Application ready after %d Java initialization attempts",
                                    attempt);
                gVm->DetachCurrentThread();
                return;
            }
        }
        __android_log_print(ANDROID_LOG_ERROR, kLogTag,
                            "timed out waiting for MediaProvider Application");
        gVm->DetachCurrentThread();
    }).detach();
}

void InitFuseHideOnFuseLoaded(const char* loadedLibrary, void* loadedHandle) {
    if (gFuseHideHandle == nullptr) {
        __android_log_print(ANDROID_LOG_ERROR, kLogTag, "preloaded libfusehide.so is unavailable");
        return;
    }

    auto expected = FuseHideInitState::kNotStarted;
    if (!gFuseHideInitState.compare_exchange_strong(expected, FuseHideInitState::kInitializing,
                                                    std::memory_order_acq_rel)) {
        return;
    }

    if (HasOtherFuseHideRuntime()) {
        gFuseHideInitState.store(FuseHideInitState::kSkippedForNativeFramework,
                                 std::memory_order_release);
        __android_log_print(
            ANDROID_LOG_INFO, kLogTag,
            "another libfusehide.so instance is loaded; skip Zygisk initialization");
        return;
    }

    JNIEnv* env = nullptr;
    bool attached = false;
    if (!GetJniEnv(&env, &attached)) {
        __android_log_print(ANDROID_LOG_ERROR, kLogTag, "failed to obtain JNIEnv");
        // No module initialization has started: a later loader event may retry.
        gFuseHideInitState.store(FuseHideInitState::kNotStarted, std::memory_order_release);
        return;
    }

    auto jniOnLoad = reinterpret_cast<JniOnLoad>(dlsym(gFuseHideHandle, "JNI_OnLoad"));
    if (jniOnLoad == nullptr) {
        __android_log_print(ANDROID_LOG_ERROR, kLogTag, "JNI_OnLoad not found in libfusehide.so");
        gFuseHideInitState.store(FuseHideInitState::kFailedAfterJni, std::memory_order_release);
        if (attached) {
            gVm->DetachCurrentThread();
        }
        return;
    }
    // A failed JNI_OnLoad can already have registered methods or initialized
    // native globals, so retrying the same library is not demonstrably safe.
    if (jniOnLoad(gVm, nullptr) < JNI_VERSION_1_6) {
        __android_log_print(ANDROID_LOG_ERROR, kLogTag, "JNI_OnLoad failed for libfusehide.so");
        gFuseHideInitState.store(FuseHideInitState::kFailedAfterJni, std::memory_order_release);
        if (attached) {
            gVm->DetachCurrentThread();
        }
        return;
    }

    auto nativeInitStrict = reinterpret_cast<NativeInit>(dlsym(gFuseHideHandle, "native_init_v3"));
    auto nativeInit = reinterpret_cast<NativeInit>(dlsym(gFuseHideHandle, "native_init"));
    if (nativeInitStrict == nullptr && nativeInit == nullptr) {
        __android_log_print(ANDROID_LOG_ERROR, kLogTag, "native_init not found in libfusehide.so");
        gFuseHideInitState.store(FuseHideInitState::kFailedAfterJni, std::memory_order_release);
        if (attached) {
            gVm->DetachCurrentThread();
        }
        return;
    }

    void* postInitAddress = nullptr;
    if (nativeInitStrict) {
        const auto& api = fusehide::zygisk::GetStrictNativeHookApi();
        postInitAddress = nativeInitStrict(const_cast<fusehide::NativeApiEntriesV3*>(&api));
    } else {
        const auto& api = fusehide::zygisk::GetNativeHookApi();
        postInitAddress = nativeInit(const_cast<fusehide::NativeApiEntries*>(&api));
    }
    auto postNativeInit = reinterpret_cast<PostNativeInit>(postInitAddress);
    if (postNativeInit == nullptr) {
        __android_log_print(ANDROID_LOG_ERROR, kLogTag, "native_init returned null");
        gFuseHideInitState.store(FuseHideInitState::kFailedAfterJni, std::memory_order_release);
        if (attached) {
            gVm->DetachCurrentThread();
        }
        return;
    }

    RegisterAllNativeMethods(env);
    postNativeInit(loadedLibrary, loadedHandle);
    gFuseHideInitState.store(FuseHideInitState::kReady, std::memory_order_release);
    StartInjectedJavaWhenApplicationReady(env);
    __android_log_print(ANDROID_LOG_INFO, kLogTag, "FuseHide initialized after %s", loadedLibrary);

    if (attached) {
        gVm->DetachCurrentThread();
    }
}

void MaybeInitAfterLoad(const char* name, void* handle) {
    if (handle != nullptr && IsFuseJni(name)) {
        InitFuseHideOnFuseLoaded(name, handle);
    }
}

// Bionic libdl captures the caller's return address before entering the linker.
// Hook only an interface that receives that address explicitly; wrapping public
// dlopen/android_dlopen_ext changes the caller namespace (#135).
[[maybe_unused]] void* HookedLoaderDlopen(const char* name, int flags, const void* callerAddress) {
    const auto original =
        reinterpret_cast<LoaderDlopen>(gOriginalLoaderDlopen.load(std::memory_order_acquire));
    if (original == nullptr) {
        __android_log_print(ANDROID_LOG_ERROR, kLogTag, "loader dlopen callback without backup");
        return nullptr;
    }
    void* handle = original(name, flags, callerAddress);
    MaybeInitAfterLoad(name, handle);
    return handle;
}

[[maybe_unused]] void* HookedLoaderDlopenExt(const char* name, int flags,
                                             const android_dlextinfo* extinfo,
                                             const void* callerAddress) {
    const auto original =
        reinterpret_cast<LoaderDlopenExt>(gOriginalLoaderDlopenExt.load(std::memory_order_acquire));
    if (original == nullptr) {
        __android_log_print(ANDROID_LOG_ERROR, kLogTag, "loader ext callback without backup");
        return nullptr;
    }
    void* handle = original(name, flags, extinfo, callerAddress);
    MaybeInitAfterLoad(name, handle);
    return handle;
}

void StartFuseJniObserver() {
    bool expected = false;
    if (!gObserverStarted.compare_exchange_strong(expected, true, std::memory_order_acq_rel)) {
        return;
    }
    gDlopenMonitorActive.store(true, std::memory_order_release);

    std::string loadedPath;
    if (FindLoadedFuseJni(&loadedPath)) {
        InitFuseHideOnFuseLoaded(loadedPath.c_str(), nullptr);
        return;
    }

    std::thread([]() {
        constexpr int kFastAttempts = 1000;
        constexpr int kMediumAttempts = 2200;
        bool slowObserverLogged = false;
        for (int attempt = 0;; ++attempt) {
            const auto state = gFuseHideInitState.load(std::memory_order_acquire);
            if (IsInitializationFinished(state)) {
                return;
            }
            std::string path;
            if (FindLoadedFuseJni(&path)) {
                InitFuseHideOnFuseLoaded(path.c_str(), nullptr);
                const auto after = gFuseHideInitState.load(std::memory_order_acquire);
                if (IsInitializationFinished(after)) {
                    return;
                }
            }
            if (attempt < kFastAttempts) {
#if defined(__x86_64__)
                // Narrow the phdr observation race before MediaProvider creates FUSE sessions.
                std::this_thread::sleep_for(std::chrono::microseconds(200));
#else
                std::this_thread::sleep_for(std::chrono::milliseconds(5));
#endif
            } else if (attempt < kMediumAttempts) {
                std::this_thread::sleep_for(std::chrono::milliseconds(50));
            } else {
                if (!slowObserverLogged) {
                    __android_log_print(
                        ANDROID_LOG_INFO, kLogTag,
                        "libfuse_jni.so not loaded yet; continuing low-frequency phdr observer");
                    slowObserverLogged = true;
                }
                std::this_thread::sleep_for(std::chrono::milliseconds(500));
            }
        }
    }).detach();
}

}  // namespace

bool InstallEarlyDlopenGotMonitor() {
#if defined(__aarch64__) || defined(__x86_64__)
    if (gFuseHideHandle == nullptr)
        return false;
    using Installer = bool (*)(const char*, void*, std::atomic<void*>*);
    const auto installer = reinterpret_cast<Installer>(
        dlsym(gFuseHideHandle, "FuseHideInstallEarlyCallerAwareLoaderGotHook"));
    if (!installer) {
        __android_log_print(ANDROID_LOG_ERROR, kLogTag,
                            "early loader GOT installer export missing");
        return false;
    }
    const bool ext =
        installer("__loader_android_dlopen_ext", reinterpret_cast<void*>(+HookedLoaderDlopenExt),
                  &gOriginalLoaderDlopenExt);
    const bool plain = installer("__loader_dlopen", reinterpret_cast<void*>(+HookedLoaderDlopen),
                                 &gOriginalLoaderDlopen);
    if (!ext || !plain) {
        __android_log_print(ANDROID_LOG_WARN, kLogTag,
                            "early caller-aware GOT coverage partial: ext=%d dlopen=%d; observer "
                            "remains available",
                            ext, plain);
        return false;
    }
    __android_log_print(ANDROID_LOG_INFO, kLogTag,
                        "early loader GOT interceptor ready before app specialization");
    return true;
#else
    return false;
#endif
}

void InstallDlopenMonitor() {
    // ARM64 and x86_64 share the early caller-aware GOT path. Do not patch
    // public loader entries or relocate linker instructions on a live process.
    StartFuseJniObserver();
}

#if defined(FUSEHIDE_LINKER_REVIEW_TEST)
extern "C" int FuseHideDlopenMonitorReviewState() {
    return gDlopenMonitorActive.load(std::memory_order_acquire) ? 1 : 0;
}
// Legacy inline rollback fixture: no inline transaction is created anymore.
extern "C" int FuseHideDlopenMonitorReviewRecoveryState() {
    return 0;
}
extern "C" void* FuseHideDlopenMonitorReviewTarget() {
    return nullptr;
}
#endif
