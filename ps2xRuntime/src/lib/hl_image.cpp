// NSUN5: the disc image, read in place. On Android the launcher hands it over open, as /proc/self/fd/<n>: opening that
// path again repeats the storage permission check, which an app without storage permission fails, so it is read through the
// descriptor, with pread (no shared offset). Sectors are the disc's real ones; file names come from its ISO 9660 directory.
//
// HL_MODS=<folder>\n<folder>...: the mods switched on, in order, each a folder with the disc's paths (the launcher's
// modlib/<id>/disc). Their files are read in place of the disc's (a later mod wins): a file that fits in the sectors of the
// one it replaces takes its place there; a larger or a new one gets sectors after the end of the image.
#include <cstddef>
#include <cstdint>
#include <string>
#include <cstdio>
bool hlImageRead(uint64_t offset, void *dst, size_t bytes);
bool hlImageResolve(const std::string &guestPath, uint32_t &lbn, uint32_t &size);

#include <algorithm>
#include <cctype>
#include <cstdlib>
#include <cstring>
#include <fcntl.h>
#include <filesystem>
#include <map>
#include <mutex>
#include <sys/stat.h>
#include <unistd.h>
#include <vector>

namespace
{
    int s_fd = -1;
    std::string s_path;
    uint64_t s_size = 0;

    constexpr uint32_t kSector = 2048u;

    struct ModFile
    {
        std::string host;
        uint64_t size;
        uint32_t lbn, sectors;
        int fd;
        uint64_t lastUse;
    };
    std::vector<ModFile> s_mods;               // by lbn
    std::map<std::string, size_t> s_modByPath; // the disc's path (upper case, '/') -> s_mods
    uint64_t s_virtualSize = 0;                 // the image and the mods' sectors after it
    std::mutex s_modFdMutex;
    uint64_t s_modFdTick = 0;
    uint32_t s_modOpenCount = 0;
    constexpr uint32_t kMaxModFds = 32u;

    int acquireModFd(ModFile &m)
    {
        if (m.fd >= 0)
        {
            m.lastUse = ++s_modFdTick;
            return m.fd;
        }
        if (s_modOpenCount >= kMaxModFds)
        {
            ModFile *oldest = nullptr;
            for (ModFile &other : s_mods)
            {
                if (other.fd >= 0 && (oldest == nullptr || other.lastUse < oldest->lastUse))
                    oldest = &other;
            }
            if (oldest != nullptr)
            {
                ::close(oldest->fd);
                oldest->fd = -1;
                --s_modOpenCount;
            }
        }
        m.fd = ::open(m.host.c_str(), O_RDONLY | O_CLOEXEC);
        if (m.fd >= 0)
        {
            m.lastUse = ++s_modFdTick;
            ++s_modOpenCount;
        }
        return m.fd;
    }
    void loadMods();

    // HL_TEXTPAK: bytes read in place of the disc's (the Indonesian text). "NSTX", count, {u64 offset, u32 length}
    // for each, then the data; sorted by offset, not overlapping.
    struct TextPiece
    {
        uint64_t at;
        uint32_t len;
        std::vector<uint8_t> data;
    };
    std::vector<TextPiece> s_text;

    void textOver(uint64_t offset, uint8_t *out, size_t bytes)
    {
        const uint64_t end = offset + bytes;
        auto it = std::lower_bound(s_text.begin(), s_text.end(), offset,
                                   [](const TextPiece &p, uint64_t o) { return p.at + p.len <= o; });
        for (; it != s_text.end() && it->at < end; ++it)
        {
            const uint64_t a = std::max<uint64_t>(it->at, offset), b = std::min<uint64_t>(it->at + it->len, end);
            std::memcpy(out + (a - offset), it->data.data() + (a - it->at), static_cast<size_t>(b - a));
        }
    }

    // Only for the disc the text was taken from (PAL SLES-55605): another layout would be damaged.
    void loadText()
    {
        s_text.clear();
        const char *path = std::getenv("HL_TEXTPAK");
        if (!path || !path[0])
            return;
        uint32_t menu = 0u, story = 0u, size = 0u;
        if (!hlImageResolve("PRG/TEXTENG.BIN", menu, size) || !hlImageResolve("DATA/DATA.CVM", story, size) ||
            static_cast<uint64_t>(menu) * 2048u != 0x688800u || static_cast<uint64_t>(story) * 2048u != 0xd1fc000u)
        {
            std::fprintf(stderr, "[hl] text pack: not the disc it was made for, left alone\n");
            return;
        }
        std::FILE *f = std::fopen(path, "rb");
        char magic[4];
        uint32_t count = 0u;
        bool ok = f && std::fread(magic, 1, 4, f) == 4 && std::memcmp(magic, "NSTX", 4) == 0 &&
                  std::fread(&count, 4, 1, f) == 1 && count <= 100000u;
        std::vector<TextPiece> pieces(ok ? count : 0u);
        for (TextPiece &p : pieces)
            ok = ok && std::fread(&p.at, 8, 1, f) == 1 && std::fread(&p.len, 4, 1, f) == 1 && p.len <= (1u << 24);
        for (TextPiece &p : pieces)
        {
            if (!ok)
                break;
            p.data.resize(p.len);
            ok = std::fread(p.data.data(), 1, p.len, f) == p.len;
        }
        if (f)
            std::fclose(f);
        if (ok)
            s_text.swap(pieces);
        std::fprintf(stderr, "[hl] text pack: %s, %zu pieces\n", ok ? "on" : "cannot be read", s_text.size());
    }

    bool baseRead(uint64_t offset, void *dst, size_t bytes)
    {
        auto *out = static_cast<uint8_t *>(dst);
        if (offset >= s_size)
        {
            std::memset(out, 0, bytes);
            return true;
        }
        const size_t inImage = static_cast<size_t>(std::min<uint64_t>(bytes, s_size - offset));
        std::memset(out + inImage, 0, bytes - inImage);
        size_t left = inImage;
        while (left > 0u)
        {
            const ssize_t n = ::pread(s_fd, out, left, static_cast<off_t>(offset));
            if (n <= 0)
                return false;
            out += n;
            offset += static_cast<uint64_t>(n);
            left -= static_cast<size_t>(n);
        }
        if (!s_text.empty())
            textOver(offset - inImage, out - inImage, inImage);
        return true;
    }

    uint32_t le32(const uint8_t *p)
    {
        return static_cast<uint32_t>(p[0]) | static_cast<uint32_t>(p[1]) << 8 | static_cast<uint32_t>(p[2]) << 16 |
               static_cast<uint32_t>(p[3]) << 24;
    }

    // finds `name` (upper case, no version) in a directory extent
    bool findEntry(uint32_t lbn, uint32_t size, const std::string &name, uint32_t &outLbn, uint32_t &outSize)
    {
        std::vector<uint8_t> dir(size);
        if (!baseRead(static_cast<uint64_t>(lbn) * kSector, dir.data(), size))
            return false;
        uint32_t pos = 0;
        while (pos + 33u < size)
        {
            const uint32_t len = dir[pos];
            if (len == 0u)
            {   // the rest of this sector is padding
                pos = (pos / kSector + 1u) * kSector;
                continue;
            }
            const uint32_t nameLen = dir[pos + 32u];
            std::string entry(reinterpret_cast<const char *>(&dir[pos + 33u]), nameLen);
            const size_t semi = entry.find(';');
            if (semi != std::string::npos)
                entry.resize(semi);
            if (entry == name)
            {
                outLbn = le32(&dir[pos + 2u]);
                outSize = le32(&dir[pos + 10u]);
                return true;
            }
            pos += len;
        }
        return false;
    }
}

bool hlImageOpen(const std::string &path)
{
    static const char kPrefix[] = "/proc/self/fd/";
    int fd = -1;
    if (path.compare(0, sizeof(kPrefix) - 1, kPrefix) == 0)
        fd = std::atoi(path.c_str() + sizeof(kPrefix) - 1);
    else
        fd = ::open(path.c_str(), O_RDONLY | O_CLOEXEC);
    struct stat st{};
    if (fd < 0 || ::fstat(fd, &st) != 0)
        return false;
    s_fd = fd;
    s_path = path;
    s_size = static_cast<uint64_t>(st.st_size);
    s_mods.clear();
    s_modByPath.clear();
    loadText();
    loadMods();
    return true;
}

bool hlImageActive() { return s_fd >= 0; }

bool hlImageIs(const std::string &path) { return s_fd >= 0 && path == s_path; }

uint64_t hlImageSize() { return s_virtualSize; }

int hlImageDup() { return s_fd >= 0 ? ::dup(s_fd) : -1; }

bool hlImageRead(uint64_t offset, void *dst, size_t bytes)
{
    if (!baseRead(offset, dst, bytes))
        return false;
    if (s_mods.empty())
        return true;
    auto *out = static_cast<uint8_t *>(dst);
    const uint64_t end = offset + bytes;
    for (ModFile &m : s_mods)
    {
        const uint64_t from = static_cast<uint64_t>(m.lbn) * kSector, to = from + static_cast<uint64_t>(m.sectors) * kSector;
        if (to <= offset || from >= end)
            continue;
        const uint64_t a = std::max(from, offset), b = std::min(to, end);
        std::memset(out + (a - offset), 0, static_cast<size_t>(b - a));
        const uint64_t fileEnd = std::min(b, from + m.size);
        std::lock_guard<std::mutex> lock(s_modFdMutex);
        const int fd = acquireModFd(m);
        if (fd < 0)
            return false;
        for (uint64_t at = a; at < fileEnd;)
        {
            const ssize_t n = ::pread(fd, out + (at - offset), static_cast<size_t>(fileEnd - at), static_cast<off_t>(at - from));
            if (n <= 0)
                return false;
            at += static_cast<uint64_t>(n);
        }
    }
    return true;
}

namespace
{
    bool baseResolve(const std::string &guestPath, uint32_t &lbn, uint32_t &size);

    std::string discKey(const std::string &guestPath)
    {
        const size_t device = guestPath.find(':');
        std::string key;
        for (const char c : device == std::string::npos ? guestPath : guestPath.substr(device + 1u))
        {
            if (c == ';')
                break;
            const char d = c == '\\' ? '/' : static_cast<char>(std::toupper(static_cast<unsigned char>(c)));
            if (d == '/' && (key.empty() || key.back() == '/'))
                continue;
            key.push_back(d);
        }
        return key;
    }

    void loadMods()
    {
        s_virtualSize = (s_size + kSector - 1u) / kSector * kSector;
        const char *list = std::getenv("HL_MODS");
        if (!list || !list[0])
            return;
        std::map<std::string, std::pair<std::string, uint64_t>> files; // later mods win
        std::string text = list;
        size_t at = 0;
        while (at <= text.size())
        {
            const size_t nl = text.find('\n', at);
            const std::string dir = text.substr(at, nl == std::string::npos ? std::string::npos : nl - at);
            at = nl == std::string::npos ? text.size() + 1u : nl + 1u;
            std::error_code ec;
            if (dir.empty() || !std::filesystem::is_directory(dir, ec))
                continue;
            for (auto it = std::filesystem::recursive_directory_iterator(dir, ec); !ec && it != std::filesystem::recursive_directory_iterator(); it.increment(ec))
            {
                if (!it->is_regular_file(ec))
                    continue;
                const std::string rel = std::filesystem::relative(it->path(), dir, ec).generic_string();
                files[discKey(rel)] = {it->path().string(), static_cast<uint64_t>(it->file_size(ec))};
            }
        }
        uint32_t next = static_cast<uint32_t>(s_virtualSize / kSector);
        next = (next + 15u) & ~15u;
        for (const auto &[key, file] : files)
        {
            if (::access(file.first.c_str(), R_OK) != 0)
            {
                std::fprintf(stderr, "[hl] mod file cannot be read: %s\n", file.first.c_str());
                continue;
            }
            const uint32_t sectors = static_cast<uint32_t>((file.second + kSector - 1u) / kSector);
            uint32_t lbn = 0u, size = 0u;
            const bool inPlace = baseResolve(key, lbn, size) && sectors <= (size + kSector - 1u) / kSector;
            if (!inPlace)
            {
                lbn = next;
                next += (sectors + 15u) & ~15u;
            }
            s_modByPath[key] = s_mods.size();
            s_mods.push_back({file.first, file.second, lbn, sectors, -1, 0u});
            std::fprintf(stderr, "[hl] mod: %s %s (%llu bytes, lbn %u)\n", key.c_str(), inPlace ? "in place" : "after the disc",
                         static_cast<unsigned long long>(file.second), lbn);
        }
        s_virtualSize = static_cast<uint64_t>(next) * kSector;
    }
}

bool hlImageResolve(const std::string &guestPath, uint32_t &lbn, uint32_t &size)
{
    if (s_fd < 0)
        return false;
    if (!s_mods.empty())
    {
        const auto it = s_modByPath.find(discKey(guestPath));
        if (it != s_modByPath.end())
        {
            lbn = s_mods[it->second].lbn;
            size = static_cast<uint32_t>(s_mods[it->second].size);
            return true;
        }
    }
    return baseResolve(guestPath, lbn, size);
}

namespace
{
bool baseResolve(const std::string &guestPath, uint32_t &lbn, uint32_t &size)
{
    if (s_fd < 0)
        return false;
    uint8_t pvd[kSector];
    if (!baseRead(16ull * kSector, pvd, kSector) || std::memcmp(pvd + 1, "CD001", 5) != 0)
        return false;
    uint32_t curLbn = le32(pvd + 156 + 2);
    uint32_t curSize = le32(pvd + 156 + 10);
    std::string part;
    const auto step = [&]() -> bool
    {
        if (part.empty())
            return true;
        const size_t semi = part.find(';');
        if (semi != std::string::npos)
            part.resize(semi);
        std::transform(part.begin(), part.end(), part.begin(), [](unsigned char c) { return static_cast<char>(std::toupper(c)); });
        const bool found = findEntry(curLbn, curSize, part, curLbn, curSize);
        part.clear();
        return found;
    };
    const size_t device = guestPath.find(':');
    for (const char c : device == std::string::npos ? guestPath : guestPath.substr(device + 1u))
    {
        if (c == '/' || c == '\\')
        {
            if (!step())
                return false;
        }
        else
            part.push_back(c);
    }
    if (!step())
        return false;
    lbn = curLbn;
    size = curSize;
    return true;
}
}

namespace
{
    // A file of the disc as a FILE: reads go straight to the image, each stream with its own position.
    struct ExtentView
    {
        uint64_t base, size, pos;
    };

    int64_t viewReadBytes(ExtentView *v, char *dst, size_t bytes)
    {
        const uint64_t left = v->pos < v->size ? v->size - v->pos : 0u;
        const size_t count = static_cast<size_t>(std::min<uint64_t>(left, bytes));
        if (count != 0u && !hlImageRead(v->base + v->pos, dst, count))
            return -1;
        v->pos += count;
        return static_cast<int64_t>(count);
    }

    int64_t viewSeekTo(ExtentView *v, int64_t offset, int whence)
    {
        const int64_t from = whence == SEEK_SET ? 0 : (whence == SEEK_CUR ? static_cast<int64_t>(v->pos) : static_cast<int64_t>(v->size));
        const int64_t target = from + offset;
        if (target < 0)
            return -1;
        v->pos = static_cast<uint64_t>(target);
        return target;
    }

#if defined(__ANDROID__)
    int viewRead(void *cookie, char *dst, int bytes) { return static_cast<int>(viewReadBytes(static_cast<ExtentView *>(cookie), dst, static_cast<size_t>(bytes))); }
    fpos64_t viewSeek(void *cookie, fpos64_t offset, int whence) { return viewSeekTo(static_cast<ExtentView *>(cookie), offset, whence); }
#else
    ssize_t viewRead(void *cookie, char *dst, size_t bytes) { return viewReadBytes(static_cast<ExtentView *>(cookie), dst, bytes); }
    int viewSeek(void *cookie, off64_t *offset, int whence)
    {
        const int64_t target = viewSeekTo(static_cast<ExtentView *>(cookie), *offset, whence);
        if (target < 0)
            return -1;
        *offset = target;
        return 0;
    }
#endif

    int viewClose(void *cookie)
    {
        delete static_cast<ExtentView *>(cookie);
        return 0;
    }
}

std::FILE *hlImageOpenFile(const std::string &guestPath, uint64_t *sizeOut)
{
    uint32_t lbn = 0u, size = 0u;
    if (!guestPath.empty() && !hlImageResolve(guestPath, lbn, size))
        return nullptr;
    // (no path: the whole image, with the mods)
    const uint64_t length = guestPath.empty() ? s_virtualSize : size;
    auto *view = new ExtentView{static_cast<uint64_t>(lbn) * kSector, length, 0u};
#if defined(__ANDROID__)
    std::FILE *stream = funopen64(view, viewRead, nullptr, viewSeek, viewClose);
#else
    cookie_io_functions_t functions{};
    functions.read = viewRead;
    functions.seek = viewSeek;
    functions.close = viewClose;
    std::FILE *stream = fopencookie(view, "rb", functions);
#endif
    if (!stream)
    {
        delete view;
        return nullptr;
    }
    if (sizeOut)
        *sizeOut = length;
    return stream;
}
