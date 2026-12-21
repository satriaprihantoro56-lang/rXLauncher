#include "assets/afs_reader.h"

#include <algorithm>
#include <cassert>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <string>
#include <vector>

namespace
{
    void putLe32(std::vector<uint8_t> &buf, size_t off, uint32_t v)
    {
        buf[off] = static_cast<uint8_t>(v & 0xFF);
        buf[off + 1] = static_cast<uint8_t>((v >> 8) & 0xFF);
        buf[off + 2] = static_cast<uint8_t>((v >> 16) & 0xFF);
        buf[off + 3] = static_cast<uint8_t>((v >> 24) & 0xFF);
    }

    // Minimal in-memory DiscReader for unit testing AfsReader
    class MemDiscReader final : public hl::assets::DiscReader
    {
    public:
        explicit MemDiscReader(std::vector<uint8_t> data) : m_data(std::move(data)) {}
        bool openIso(const std::string &) override { return true; }
        void close() override {}
        bool findFile(const std::string &, hl::assets::ArchiveEntry &out) const override
        {
            out = hl::assets::ArchiveEntry{"DATA/TEST.AFS", 0, m_data.size()};
            return true;
        }
        int64_t readFile(const hl::assets::ArchiveEntry &entry, uint64_t offset, void *dst, uint64_t bytes) const override
        {
            if (offset >= entry.size)
                return 0;
            const uint64_t n = std::min<uint64_t>(bytes, entry.size - offset);
            std::memcpy(dst, m_data.data() + entry.offset + offset, static_cast<size_t>(n));
            return static_cast<int64_t>(n);
        }
        std::vector<hl::assets::ArchiveEntry> listDir(const std::string &) const override { return {}; }

    private:
        std::vector<uint8_t> m_data;
    };
} // namespace

int main()
{
    const std::string f0 = "NARUTO_MODEL_HEADER";
    const std::string f1 = "SASUKE_ANIM_DATA_BLOCK";

    // Layout:
    // 0x00: "AFS\0", count=2
    // 0x08: entry0 (0x800, f0.size), entry1 (0x1000, f1.size)
    // 0x18: dirPtr (0x1800, 96)
    // 0x800: f0 payload, 0x1000: f1 payload, 0x1800: two 48-byte filename records
    std::vector<uint8_t> buf(0x1860, 0);
    std::memcpy(buf.data(), "AFS\0", 4);
    putLe32(buf, 4, 2);
    putLe32(buf, 8, 0x800);
    putLe32(buf, 12, static_cast<uint32_t>(f0.size()));
    putLe32(buf, 16, 0x1000);
    putLe32(buf, 20, static_cast<uint32_t>(f1.size()));
    putLe32(buf, 24, 0x1800);
    putLe32(buf, 28, 96);
    std::memcpy(buf.data() + 0x800, f0.data(), f0.size());
    std::memcpy(buf.data() + 0x1000, f1.data(), f1.size());
    std::memcpy(buf.data() + 0x1800, "naruto.bin", 10);
    std::memcpy(buf.data() + 0x1800 + 48, "sasuke.bin", 10);

    MemDiscReader disc(buf);
    hl::assets::ArchiveEntry isoEntry{};
    assert(disc.findFile("DATA/TEST.AFS", isoEntry));

    hl::assets::AfsReader afs;
    assert(afs.open(disc, isoEntry));
    assert(afs.count() == 2);

    hl::assets::AfsEntry e{};
    assert(afs.findByName("SASUKE.BIN", e));
    assert(e.index == 1 && e.size == f1.size());

    std::string out(f1.size(), '\0');
    assert(afs.readEntry(disc, isoEntry, e.index, 0, out.data(), out.size()) == static_cast<int64_t>(f1.size()));
    assert(out == f1);

    std::string slice(6, '\0');
    assert(afs.readEntry(disc, isoEntry, 0, 7, slice.data(), slice.size()) == 6);
    assert(slice == "MODEL_");

    std::puts("STAGE5_AFS_TESTS_PASSED");
    return 0;
}
