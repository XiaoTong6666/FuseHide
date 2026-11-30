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

#pragma once

#include <android/log.h>

namespace fusehide {
inline constexpr char kLogTag[] = "FuseHide";

template <typename... Args>
inline void DebugLogPrintUnchecked(int priority, const char* message, Args... args) {
    if constexpr (sizeof...(Args) == 0)
        __android_log_write(priority, kLogTag, message);
    else
        __android_log_print(priority, kLogTag, message, args...);
}
}  // namespace fusehide

// The tag is shared by both injection backends and all native components.
// Keep the prefix in the format literal, without an extra formatting buffer.
#define FH_LOG_MESSAGE(component, fmt) "[" component "] " fmt
#define FH_LOG(priority, component, fmt, ...)          \
    __android_log_print(priority, ::fusehide::kLogTag, \
                        FH_LOG_MESSAGE(component, fmt) __VA_OPT__(, ) __VA_ARGS__)
