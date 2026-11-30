// Copyright (C) 2026 XiaoTong6666
// SPDX-License-Identifier: Apache-2.0
#include "fusehide/runtime/library_monitor.hpp"

#include <android/log.h>
#include <link.h>
#include <pthread.h>

#include <atomic>
#include <chrono>
#include <string>
#include <new>
#include <thread>

namespace {
std::atomic<fusehide::LibraryObserverCallback> gObserverOwner{nullptr};

bool FindLoadedFuseLibrary(std::string& path) {
    dl_iterate_phdr(
        [](dl_phdr_info* info, size_t, void* data) -> int {
            if (!info || !info->dlpi_name || !fusehide::IsFuseLibrary(info->dlpi_name))
                return 0;
            *static_cast<std::string*>(data) = info->dlpi_name;
            return 1;
        },
        &path);
    return !path.empty();
}

bool Poll(fusehide::LibraryObserverCallback callback, fusehide::LibraryObserverStop stop) {
    if (stop())
        return true;
    std::string path;
    if (FindLoadedFuseLibrary(path))
        return callback(path.c_str());
    return false;
}
struct ObserverArgs {
    fusehide::LibraryObserverCallback callback;
    fusehide::LibraryObserverStop stop;
    bool bounded;
};

void* Observe(void* opaque) {
    const auto args = *static_cast<ObserverArgs*>(opaque);
    delete static_cast<ObserverArgs*>(opaque);
    struct ReleaseOwner {
        ~ReleaseOwner() {
            gObserverOwner.store(nullptr, std::memory_order_release);
        }
    } release;
    for (unsigned attempt = 0;;) {
        if (Poll(args.callback, args.stop))
            return nullptr;
        if (args.bounded) {
            if (++attempt >= 30000) {
                __android_log_print(ANDROID_LOG_ERROR, "FuseHide",
                                    "phdr observer timed out; coverage unverified");
                return nullptr;
            }
            std::this_thread::sleep_for(attempt < 10000 ? std::chrono::microseconds(200)
                                                        : std::chrono::milliseconds(5));
            continue;
        }
        if (attempt < 1000) {
#if defined(__x86_64__)
            std::this_thread::sleep_for(std::chrono::microseconds(200));
#else
            std::this_thread::sleep_for(std::chrono::milliseconds(5));
#endif
        } else if (attempt < 2200) {
            std::this_thread::sleep_for(std::chrono::milliseconds(50));
        } else {
            if (attempt == 2200) {
                __android_log_print(ANDROID_LOG_INFO, "FuseHide",
                                    "continuing low-frequency phdr observer");
            }
            std::this_thread::sleep_for(std::chrono::milliseconds(500));
        }
        if (attempt <= 2200)
            ++attempt;
    }
}
}  // namespace

extern "C" bool fusehide_start_library_observer(fusehide::LibraryObserverCallback callback,
                                                fusehide::LibraryObserverStop stop, bool bounded) {
    if (!callback || !stop)
        return false;
    fusehide::LibraryObserverCallback expected = nullptr;
    if (!gObserverOwner.compare_exchange_strong(expected, callback, std::memory_order_acq_rel)) {
        // Never report a competing host's observer as our own.
        return expected == callback;
    }
    if (Poll(callback, stop)) {
        gObserverOwner.store(nullptr, std::memory_order_release);
        return true;
    }
    // std::thread construction can terminate a -fno-exceptions build on failure.
    // An observer is optional; report a creation failure without killing MediaProvider.
    auto* args = new (std::nothrow) ObserverArgs{callback, stop, bounded};
    pthread_t thread;
    const int result = args ? pthread_create(&thread, nullptr, Observe, args) : -1;
    if (result != 0) {
        delete args;
        gObserverOwner.store(nullptr, std::memory_order_release);
        __android_log_print(ANDROID_LOG_ERROR, "FuseHide", "cannot start phdr observer: %d",
                            result);
        return false;
    }
    pthread_detach(thread);
    return true;
}
