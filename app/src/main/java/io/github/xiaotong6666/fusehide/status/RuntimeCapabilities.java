// Copyright (C) 2026 XiaoTong6666
// SPDX-License-Identifier: Apache-2.0
package io.github.xiaotong6666.fusehide.status;

/** Wire format shared with fusehide/runtime/native_runtime.hpp. */
public final class RuntimeCapabilities {
    public static final int HOST_BOUND = 1 << 0;
    public static final int TARGET_OBSERVED = 1 << 1;
    public static final int INSTALL_COMPLETED = 1 << 2;
    public static final int SESSIONS_COVERED = 1 << 3;
    public static final int CONFIG_PUBLISHED = 1 << 4;
    public static final int INVALIDATIONS_VERIFIED = 1 << 5;

    private static final int REQUIRED =
            TARGET_OBSERVED | INSTALL_COMPLETED | SESSIONS_COVERED | CONFIG_PUBLISHED | INVALIDATIONS_VERIFIED;

    private RuntimeCapabilities() {}

    public static boolean isReady(int flags) {
        // The observer-only backend can provide full coverage without a v2/v3 host.
        return (flags & REQUIRED) == REQUIRED;
    }

    public static boolean has(int flags, int capability) {
        return (flags & capability) == capability;
    }
}
