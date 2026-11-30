// Copyright (C) 2026 XiaoTong6666
// SPDX-License-Identifier: Apache-2.0
#pragma once

#include <string_view>

namespace fusehide {

// Both linker callbacks and phdr discovery use the same exact basename.
// An APK-embedded DSO has a path such as base.apk!/lib/arm64-v8a/libfuse_jni.so.
constexpr bool IsFuseLibrary(std::string_view name) {
    const auto slash = name.rfind('/');
    return name.substr(slash == std::string_view::npos ? 0 : slash + 1) == "libfuse_jni.so";
}

using LibraryObserverCallback = bool (*)(const char* path);
using LibraryObserverStop = bool (*)();

}  // namespace fusehide

// Implemented only in libfusehide.so. The caller must keep callback/stop text
// resident for the lifetime of the observer. A true callback stops observation.
extern "C" __attribute__((visibility("default"))) bool fusehide_start_library_observer(
    fusehide::LibraryObserverCallback callback, fusehide::LibraryObserverStop stop, bool bounded);
