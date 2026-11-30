// Copyright (C) 2026 XiaoTong6666
// SPDX-License-Identifier: Apache-2.0
#include "fusehide/runtime/native_runtime.hpp"
#include "fusehide/runtime/library_monitor.hpp"
#include "fusehide/hooks/wrappers.hpp"
#include "fusehide/native_callback_gate.hpp"

#include <atomic>

namespace {
enum class BindingState : uint8_t { kUnbound, kBinding, kV2, kV3 };
std::atomic<BindingState> gBindingState{BindingState::kUnbound};
fusehide::NativeHostBinding gHost;
fusehide::NativeCallbackGate gGate;
std::atomic_bool gTargetObserved{false};
std::atomic_bool gInstallCompleted{false};
std::atomic_bool gUncertainHookPublication{false};
volatile bool gDisableFuseHooksForDiagnostic = false;

struct Admission {
    bool entered = gGate.TryEnter();
    ~Admission() {
        if (entered)
            gGate.Exit();
    }
};

bool ObserveTarget(const char* name) {
    if (!name || !fusehide::IsFuseLibrary(name))
        return false;
    Admission admission;
    if (!admission.entered)
        return true;
    gTargetObserved.store(true, std::memory_order_release);
    if (gDisableFuseHooksForDiagnostic)
        return true;
    if (fusehide::InstallFuseHooks()) {
        gInstallCompleted.store(true, std::memory_order_release);
        return true;
    }
    return false;
}
}  // namespace

extern "C" void PostNativeInit(const char* loadedLibrary, void*) {
    ObserveTarget(loadedLibrary);
}

namespace fusehide {
NativeHostBinding GetNativeHost() {
    const auto state = gBindingState.load(std::memory_order_acquire);
    return state == BindingState::kV2 || state == BindingState::kV3 ? gHost : NativeHostBinding{};
}

void* BindNativeHost(const NativeApiEntries* api, StrictHookInstaller strict) {
    Admission admission;
    if (!admission.entered)
        return nullptr;
    const auto ready = strict ? BindingState::kV3 : BindingState::kV2;
    auto expected = BindingState::kUnbound;
    if (!gBindingState.compare_exchange_strong(expected, BindingState::kBinding,
                                               std::memory_order_acq_rel)) {
        const bool same = expected == ready && gHost.hook == api->hookFunc &&
                          gHost.unhook == api->unhookFunc && gHost.strict == strict;
        __android_log_print(same ? ANDROID_LOG_INFO : ANDROID_LOG_ERROR, kLogTag,
                            same ? "native_init repeated; suppress duplicate callback registration"
                                 : "native_init rejected conflicting or unfinished API binding");
        return nullptr;
    }
    gHost = {api->hookFunc, strict, api->unhookFunc};
    gBindingState.store(ready, std::memory_order_release);
    __android_log_print(
        ANDROID_LOG_INFO, kLogTag,
        strict ? "Native API v3 strict publication enabled" : "Native API v2 bound");
    return reinterpret_cast<void*>(+PostNativeInit);
}

bool StartXposedLibraryObserver() {
#if defined(__x86_64__)
    const auto state = gBindingState.load(std::memory_order_acquire);
    if (state == BindingState::kV2)
        return true;
    if (state != BindingState::kUnbound)
        return false;
    return fusehide_start_library_observer(
        +[](const char* name) {
            if (gBindingState.load(std::memory_order_acquire) != BindingState::kUnbound)
                return true;
            return ObserveTarget(name);
        },
        +[]() {
            return gBindingState.load(std::memory_order_acquire) != BindingState::kUnbound ||
                   gGate.GetState() != NativeCallbackGate::State::kActive;
        },
        true);
#else
    return false;
#endif
}

void RecordUncertainHookPublication() {
    gUncertainHookPublication.store(true, std::memory_order_release);
}

bool HasVerifiedSessionCoverage() {
    return gInstallCompleted.load(std::memory_order_acquire) &&
           !gUncertainHookPublication.load(std::memory_order_acquire) &&
           AllActiveSessionsHaveLowlevelCallbacks() &&
           !gUncertainHookPublication.load(std::memory_order_acquire);
}

uint32_t GetRuntimeCapabilities() {
    uint32_t flags = 0;
    if (GetNativeHost().hook)
        flags |= kHostBound;
    if (gTargetObserved.load(std::memory_order_acquire))
        flags |= kTargetObserved;
    if (gInstallCompleted.load(std::memory_order_acquire))
        flags |= kInstallCompleted;
    // Never certify a Session based solely on an installation attempt.
    if ((flags & kInstallCompleted) && HasVerifiedSessionCoverage())
        flags |= kSessionsCovered;
    const auto generation = gHideConfigGeneration.load(std::memory_order_acquire);
    if (generation > 1)
        flags |= kConfigPublished;
    if ((flags & (kSessionsCovered | kConfigPublished)) == (kSessionsCovered | kConfigPublished) &&
        HasVerifiedHideInvalidations() &&
        generation == gHideConfigGeneration.load(std::memory_order_acquire))
        flags |= kInvalidationsVerified;
    return flags;
}
}  // namespace fusehide

extern "C" void fusehide_close_loader_callback_admission() {
    gGate.CloseAdmission();
}
extern "C" bool fusehide_finish_loader_callback_drain() {
    return gGate.FinishDrain();
}
extern "C" uint32_t fusehide_loader_callback_in_flight() {
    return gGate.InFlight();
}
