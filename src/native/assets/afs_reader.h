#pragma once

#include "assets/assets.h"

#include <cstdint>
#include <memory>
#include <string>
#include <vector>

namespace hl::assets
{
    struct AfsEntry
    {
        uint32_t index = 0;
        uint32_t offset = 0;
        uint32_t size = 0;
        std::string name; // empty if archive has no filename table
    };

    // Standalone CRI AFS archive reader backed by DiscReader (reads straight from ISO).
    class AfsReader
    {
    public:
        bool open(const DiscReader &disc, const ArchiveEntry &isoEntry);
        void close();

        size_t count() const { return m_entries.size(); }
        const std::vector<AfsEntry> &entries() const { return m_entries; }
        bool findByName(const std::string &name, AfsEntry &out) const;
        int64_t readEntry(const DiscReader &disc, const ArchiveEntry &isoEntry,
                          uint32_t index, uint64_t offset, void *dst, uint64_t bytes) const;

    private:
        std::vector<AfsEntry> m_entries;
        uint64_t m_archiveSize = 0;
    };
} // namespace hl::assets
