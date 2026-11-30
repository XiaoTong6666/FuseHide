// Copyright (C) 2026 XiaoTong6666
// SPDX-License-Identifier: Apache-2.0
#pragma once

#include <cstdint>
#include "fusehide/native_hook_api.hpp"

namespace fusehide::zygisk {

// Scope the ordinary x64 policy to synchronous target initialization.
// This is a scheduling choice, not a quiescence lease.
class ScopedLoaderHookPolicy {
   public:
    explicit ScopedLoaderHookPolicy(bool loaderReturn);
    ~ScopedLoaderHookPolicy();
    ScopedLoaderHookPolicy(const ScopedLoaderHookPolicy&) = delete;
    ScopedLoaderHookPolicy& operator=(const ScopedLoaderHookPolicy&) = delete;

   private:
    bool previous_;
};

int InstallNativeHook(void* target, void* replacement, void** backup);
int InstallNativeHookWithPublication(void* target, void* replacement, void* user_data,
                                     HookBackupPublisher publish);
int UninstallNativeHook(void* target);
const NativeApiEntries& GetNativeHookApi();
const NativeApiEntriesV3& GetStrictNativeHookApi();

}  // namespace fusehide::zygisk
