// Copyright (C) 2026 XiaoTong6666
// SPDX-License-Identifier: Apache-2.0
#pragma once

#include "fusehide/native_hook_api.hpp"
#include <jni.h>

namespace fusehide {

struct NativeHostBinding {
    HookInstaller hook = nullptr;
    StrictHookInstaller strict = nullptr;
    int (*unhook)(void*) = nullptr;
};

// Returns a coherent immutable host snapshot, or an empty binding when no
// host has published its API yet. Legacy observer-only operation is allowed.
NativeHostBinding GetNativeHost();
void* BindNativeHost(const NativeApiEntries* api, StrictHookInstaller strict);
bool StartXposedLibraryObserver();

// Capability bits describe evidence, never merely successful injection.
enum RuntimeCapability : uint32_t {
    kHostBound = 1u << 0,
    kTargetObserved = 1u << 1,
    kInstallCompleted = 1u << 2,
    kSessionsCovered = 1u << 3,
    kConfigPublished = 1u << 4,
    kInvalidationsVerified = 1u << 5,
};
bool HasVerifiedSessionCoverage();
uint32_t GetRuntimeCapabilities();
void RecordUncertainHookPublication();

}  // namespace fusehide
