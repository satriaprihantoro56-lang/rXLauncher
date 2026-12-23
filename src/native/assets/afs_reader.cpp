#include "assets/afs_reader.h"

#include <algorithm>
#include <cctype>
#include <cstring>

namespace hl::assets
{
    namespace
    {
        uint32_t readLe32(const uint8_t *p)
        {
            return static_cast<uint32_t>(p[0]) |
                   (static_cast<uint32_t>(p[1]) << 8) |
                   (static_cast<uint32_t>(p[2]) << 16) |
                   (static_cast<uint32_t>(p[3]) << 24);
        }

        std::string toLowerAscii(std::string s)
        {
            std::transform(s.begin(), s.end(), s.begin(), [](unsigned char c) {
                return static_cast<char>(std::tolower(c));
            });
            return s;
        }
    } // namespace

    bool AfsReader::open(const DiscReader &disc, const ArchiveEntry &isoEntry)
    {
        close();
        if (isoEntry.size < 8)
            return false;

        uint8_t hdr[8];
        if (disc.readFile(isoEntry, 0, hdr, sizeof(hdr)) != static_cast<int64_t>(sizeof(hdr)))
            return false;
        if (std::memcmp(hdr, "AFS\0", 4) != 0)
            return false;

        const uint32_t count = readLe32(hdr + 4);
        constexpr uint32_t kMaxEntries = 65536u;
        if (count > kMaxEntries)
            return false;

        const uint64_t tableBytes = static_cast<uint64_t>(count) * 8ull;
        if (8ull + tableBytes > isoEntry.size)
            return false;

        std::vector<uint8_t> table(static_cast<size_t>(tableBytes));
        if (tableBytes > 0 && disc.readFile(isoEntry, 8, table.data(), tableBytes) != static_cast<int64_t>(tableBytes))
            return false;

        m_entries.reserve(count);
        for (uint32_t i = 0; i < count; ++i)
        {
            const uint32_t off = readLe32(table.data() + i * 8u);
            const uint32_t sz = readLe32(table.data() + i * 8u + 4u);
            if (static_cast<uint64_t>(off) + sz > isoEntry.size)
            {
                close();
                return false;
            }
            m_entries.push_back(AfsEntry{i, off, sz, {}});
        }

        // Optional trailing filename directory pointer sits right after the entry table.
        if (8ull + tableBytes + 8ull <= isoEntry.size)
        {
            uint8_t dirPtr[8];
            if (disc.readFile(isoEntry, 8ull + tableBytes, dirPtr, sizeof(dirPtr)) == static_cast<int64_t>(sizeof(dirPtr)))
            {
                const uint32_t nameOff = readLe32(dirPtr);
                const uint32_t nameSize = readLe32(dirPtr + 4);
                const uint64_t need = static_cast<uint64_t>(count) * 48ull;
                if (nameOff != 0 && nameSize >= need && static_cast<uint64_t>(nameOff) + need <= isoEntry.size)
                {
                    std::vector<uint8_t> names(static_cast<size_t>(need));
                    if (disc.readFile(isoEntry, nameOff, names.data(), need) == static_cast<int64_t>(need))
                    {
                        for (uint32_t i = 0; i < count; ++i)
                        {
                            const char *rec = reinterpret_cast<const char *>(names.data() + i * 48u);
                            const size_t n = strnlen(rec, 32);
                            m_entries[i].name.assign(rec, n);
                        }
                    }
                }
            }
        }

        m_archiveSize = isoEntry.size;
        return true;
    }

    void AfsReader::close()
    {
        m_entries.clear();
        m_archiveSize = 0;
    }

    bool AfsReader::findByName(const std::string &name, AfsEntry &out) const
    {
        const std::string key = toLowerAscii(name);
        for (const auto &e : m_entries)
        {
            if (!e.name.empty() && toLowerAscii(e.name) == key)
            {
                out = e;
                return true;
            }
        }
        return false;
    }

    int64_t AfsReader::readEntry(const DiscReader &disc, const ArchiveEntry &isoEntry,
                                 uint32_t index, uint64_t offset, void *dst, uint64_t bytes) const
    {
        if (index >= m_entries.size() || dst == nullptr)
            return -1;
        const AfsEntry &e = m_entries[index];
        if (offset >= e.size)
            return 0;
        const uint64_t clamped = std::min<uint64_t>(bytes, e.size - offset);
        if (static_cast<uint64_t>(e.offset) + offset + clamped > m_archiveSize)
            return -1;
        return disc.readFile(isoEntry, static_cast<uint64_t>(e.offset) + offset, dst, clamped);
    }
} // namespace hl::assets
