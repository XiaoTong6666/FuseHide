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

#include <chrono>
#include <cstddef>
#include <cstdint>
#include <string>

#include "fusehide/hooks/readdir_wire_diagnostics.hpp"

namespace fusehide {

// Request-local observations only. In particular, an empty upstream result is
// not evidence of EOF, a policy decision, or a failed filesystem operation.
struct ReaddirDiagnostics {
    using Clock = std::chrono::steady_clock;
    Clock::time_point started{};
    const char* operation = "READDIR";
    int64_t offset = 0;
    std::string directoryPath;
    Clock::duration ruleResolveTime{};
    Clock::duration getDirTime{};
    Clock::duration cacheLookupTime{};
    Clock::duration directoryFilterTime{};
    size_t originalCalls = 0;
    size_t cacheCalls = 0;
    size_t rawEntries = 0;
    size_t filteredEntries = 0;
    size_t lowerFsRemoved = 0;
    size_t emptyDirectoryCalls = 0;
    const char* originalStatus = "not_observed";
    int originalError = 0;
    size_t replyInputBytes = 0;
    size_t replyBytes = 0;
    const char* replyFilterMode = "none";
    ReaddirWireLayout replyWireLayout = ReaddirWireLayout::Unknown;
    ReaddirWireSummary replyInputWire{};
    ReaddirWireSummary replyOutputWire{};
    bool suppressedPage = false;
    size_t continuedPages = 0;
    int64_t lastContinuationOffset = -1;
    size_t replyRemoved = 0;
    int replyRet = 0;
    int replyErrno = 0;
    bool replyObserved = false;
    bool replyOriginalPresent = false;
    bool replyWireObserved = false;
    bool replyEmpty = false;
    bool nullDirp = false;
    const char* emptyReason = nullptr;

    void RecordDirectory(bool fromCache, size_t raw, size_t filtered, const char* reason) {
        if (fromCache) {
            ++cacheCalls;
        } else {
            ++originalCalls;
            rawEntries += raw;
        }
        filteredEntries += filtered;
        if (filtered == 0) {
            ++emptyDirectoryCalls;
            emptyReason = reason;
        }
    }

    void RecordReply(size_t bytes, int ret, int error, bool empty, size_t removed) {
        replyObserved = true;
        replyBytes = bytes;
        replyRet = ret;
        replyErrno = error;
        replyEmpty = empty;
        replyRemoved += removed;
        if (ret < 0) {
            emptyReason = "reply_send_failed";
        } else if (error != 0) {
            emptyReason = "reply_error";
        } else if (empty) {
            if (removed != 0) {
                emptyReason = "reply_filtered_all";
            } else if (emptyReason == nullptr) {
                emptyReason = originalCalls + cacheCalls == 0
                                  ? "empty_reply_no_directory_sample"
                                  : "empty_reply_after_nonempty_directory";
            }
        }
    }

    void RecordReplyWire(const char* original, size_t originalBytes, const char* output,
                         size_t outputBytes, size_t removed, ReaddirWireLayout layout,
                         const char* mode) {
        replyWireObserved = true;
        replyInputBytes = originalBytes;
        replyWireLayout = layout;
        replyFilterMode = mode != nullptr ? mode : "none";
        replyInputWire = InspectReaddirWire(original, originalBytes, layout);
        replyOutputWire = InspectReaddirWire(output, outputBytes, layout);
        suppressedPage = originalBytes != 0 && outputBytes == 0 && removed != 0;
    }

    const char* Source() const {
        if (cacheCalls != 0)
            return originalCalls != 0 ? "mixed" : "cache";
        return originalCalls != 0 ? "original" : "not_observed";
    }

    // Cached snapshots contain post-filter entries, not their historical raw count.
    bool RawEntriesKnown() const {
        return originalCalls != 0 && cacheCalls == 0;
    }

    bool ShouldLog(Clock::duration total) const {
        return total > std::chrono::milliseconds(200) || emptyReason != nullptr;
    }
};

}  // namespace fusehide
