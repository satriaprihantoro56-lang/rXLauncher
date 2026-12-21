#include "assets/assets.h"
#include "audio/audio.h"
#include "io/io.h"

#include <cassert>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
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

    size_t appendDirRecord(std::vector<uint8_t> &buf, size_t pos, uint32_t lba, uint32_t size, uint8_t flags, const std::string &name)
    {
        const size_t len = 33 + name.size() + ((name.size() % 2 == 0) ? 1 : 0);
        buf[pos] = static_cast<uint8_t>(len);
        putLe32(buf, pos + 2, lba);
        putLe32(buf, pos + 10, size);
        buf[pos + 25] = flags;
        buf[pos + 32] = static_cast<uint8_t>(name.size());
        std::memcpy(buf.data() + pos + 33, name.data(), name.size());
        return pos + len;
    }
} // namespace

int main()
{
    constexpr size_t kSector = 2048;
    const char *envTmp = std::getenv("TMPDIR");
    const std::string isoPath = std::string((envTmp && envTmp[0] != '\0') ? envTmp : ".") + "/hl_test_stage2.iso";
    const std::string payload = "SLES-55605 HIDDEN LEAF ISO TEST PAYLOAD";

    // Build a minimal valid ISO 9660 image with PVD (sector 16), root dir (sector 18), DATA dir (sector 19), file (sector 20)
    std::vector<uint8_t> iso(21 * kSector, 0);
    // PVD at sector 16
    iso[16 * kSector] = 1;
    std::memcpy(iso.data() + 16 * kSector + 1, "CD001", 5);
    appendDirRecord(iso, 16 * kSector + 156, 18, kSector, 2, std::string(1, '\0'));

    // Root dir at sector 18: ".", "..", "DATA"
    size_t p = 18 * kSector;
    p = appendDirRecord(iso, p, 18, kSector, 2, std::string(1, '\0'));
    p = appendDirRecord(iso, p, 18, kSector, 2, std::string(1, '\1'));
    appendDirRecord(iso, p, 19, kSector, 2, "DATA");

    // DATA dir at sector 19: ".", "..", "TEST.BIN;1"
    p = 19 * kSector;
    p = appendDirRecord(iso, p, 19, kSector, 2, std::string(1, '\0'));
    p = appendDirRecord(iso, p, 18, kSector, 2, std::string(1, '\1'));
    appendDirRecord(iso, p, 20, static_cast<uint32_t>(payload.size()), 0, "TEST.BIN;1");

    // Payload at sector 20
    std::memcpy(iso.data() + 20 * kSector, payload.data(), payload.size());

    auto fs = hl::io::makePosixFileSystem();
    assert(fs->writeFile(isoPath, iso.data(), iso.size()));
    assert(fs->exists(isoPath));
    assert(fs->fileSize(isoPath) == static_cast<int64_t>(iso.size()));

    auto disc = hl::assets::makeIsoDiscReader();
    assert(disc->openIso(isoPath));

    hl::assets::ArchiveEntry e{};
    assert(disc->findFile("data/test.bin;1", e)); // case-insensitive & strips ;1
    assert(e.size == payload.size());

    std::string out(payload.size(), '\0');
    assert(disc->readFile(e, 0, out.data(), out.size()) == static_cast<int64_t>(payload.size()));
    assert(out == payload);

    std::string slice(6, '\0');
    assert(disc->readFile(e, 11, slice.data(), slice.size()) == 6);
    assert(slice == "HIDDEN");

    auto list = disc->listDir("DATA");
    assert(list.size() == 1 && list[0].name == "DATA/TEST.BIN");

    auto audio = hl::audio::makeAAudioOutput();
    const float samples[4] = {0.25f, -0.25f, 0.5f, -0.5f};
    assert(audio->pushFrames(samples, 2) == 2);
    assert(audio->queuedFrames() == 2);
    audio->clear();
    assert(audio->queuedFrames() == 0);

    std::remove(isoPath.c_str());
    std::puts("STAGE2_TESTS_PASSED");
    return 0;
}
