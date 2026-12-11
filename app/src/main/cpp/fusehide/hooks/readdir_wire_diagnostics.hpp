// Copyright (C) 2026 XiaoTong6666
// SPDX-License-Identifier: Apache-2.0
#pragma once

#include <cstddef>
#include <cstdint>
#include <cstring>
#include "fusehide/core/state.hpp"

namespace fusehide {

// Read-only parser for the known FUSE dirent layouts. Unknown layouts remain
// unknown; never infer EOF or a valid cookie from an unverified byte stream.
enum class ReaddirWireLayout : uint8_t { Unknown, Dirent, Direntplus, ReadOutDirent };

inline const char* ReaddirWireLayoutName(ReaddirWireLayout layout) {
    switch (layout) {
        case ReaddirWireLayout::Dirent:
            return "dirent";
        case ReaddirWireLayout::Direntplus:
            return "direntplus";
        case ReaddirWireLayout::ReadOutDirent:
            return "read_out_dirent";
        default:
            return "unknown";
    }
}

struct ReaddirWireSummary {
    bool valid = false;
    size_t records = 0;
    uint64_t lastCookie = 0;
};

inline ReaddirWireSummary InspectReaddirWire(const char* data, size_t size,
                                             ReaddirWireLayout layout) {
    if (layout == ReaddirWireLayout::Unknown || (size != 0 && data == nullptr))
        return {};
    if (layout == ReaddirWireLayout::ReadOutDirent) {
        if (size < sizeof(fuse_read_out))
            return {};
        fuse_read_out header{};
        std::memcpy(&header, data, sizeof(header));
        if (header.size != size - sizeof(header))
            return {};
        data += sizeof(header);
        size = header.size;
    }
    constexpr size_t kEntryOutSize = 128;  // Android FUSE entry_out wire ABI.
    constexpr size_t kDirentHeaderSize = offsetof(fuse_dirent, name);
    const size_t recordHeader = layout == ReaddirWireLayout::Direntplus
                                    ? kEntryOutSize + kDirentHeaderSize
                                    : kDirentHeaderSize;
    ReaddirWireSummary result{.valid = true};
    size_t offset = 0;
    while (offset < size) {
        if (size - offset < recordHeader)
            return {};
        uint32_t nameLength = 0;
        uint64_t cookie = 0;
        const char* dirent = data + offset + recordHeader - kDirentHeaderSize;
        std::memcpy(&cookie, dirent + offsetof(fuse_dirent, off), sizeof(cookie));
        std::memcpy(&nameLength, dirent + offsetof(fuse_dirent, namelen), sizeof(nameLength));
        if (nameLength == 0)
            return {};
        const uint64_t alignedName = (static_cast<uint64_t>(nameLength) + 7) & ~uint64_t(7);
        if (alignedName > size - offset - recordHeader)
            return {};
        offset += recordHeader + static_cast<size_t>(alignedName);
        ++result.records;
        result.lastCookie = cookie;
    }
    return result;
}

}  // namespace fusehide
