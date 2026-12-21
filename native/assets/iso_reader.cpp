#include "assets/assets.h"

#include <algorithm>
#include <cctype>
#include <cerrno>
#include <cstring>
#include <fcntl.h>
#include <unistd.h>

namespace hl::assets
{
    namespace
    {
        constexpr uint64_t kSectorSize = 2048;
        constexpr uint64_t kPvdSector = 16;
        constexpr uint64_t kMaxDirBytes = 16ull * 1024ull * 1024ull;
        constexpr int kMaxDepth = 8;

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

        std::string normalizePath(std::string p)
        {
            std::replace(p.begin(), p.end(), '\\', '/');
            while (!p.empty() && p.front() == '/')
                p.erase(p.begin());
            while (!p.empty() && p.back() == '/')
                p.pop_back();
            const size_t semi = p.find(';');
            if (semi != std::string::npos)
                p.resize(semi);
            return toLowerAscii(std::move(p));
        }

        class IsoDiscReader final : public DiscReader
        {
        public:
            ~IsoDiscReader() override { close(); }

            bool openIso(const std::string &isoPath) override
            {
                close();
                m_fd = ::open(isoPath.c_str(), O_RDONLY);
                if (m_fd < 0)
                    return false;

                uint8_t pvd[kSectorSize];
                if (readExact(kPvdSector * kSectorSize, pvd, kSectorSize) != static_cast<int64_t>(kSectorSize))
                {
                    close();
                    return false;
                }
                if (pvd[0] != 1 || std::memcmp(pvd + 1, "CD001", 5) != 0)
                {
                    close();
                    return false;
                }
                const uint32_t rootLba = readLe32(pvd + 156 + 2);
                const uint32_t rootSize = readLe32(pvd + 156 + 10);
                if (!walkDir(rootLba, rootSize, "", 0))
                {
                    close();
                    return false;
                }
                return true;
            }

            void close() override
            {
                if (m_fd >= 0)
                {
                    ::close(m_fd);
                    m_fd = -1;
                }
                m_entries.clear();
            }

            bool findFile(const std::string &path, ArchiveEntry &out) const override
            {
                const std::string key = normalizePath(path);
                for (const auto &e : m_entries)
                {
                    if (toLowerAscii(e.name) == key)
                    {
                        out = e;
                        return true;
                    }
                }
                return false;
            }

            int64_t readFile(const ArchiveEntry &entry, uint64_t offset, void *dst, uint64_t bytes) const override
            {
                if (m_fd < 0 || dst == nullptr || offset >= entry.size)
                    return 0;
                const uint64_t clamped = std::min(bytes, entry.size - offset);
                if (clamped == 0)
                    return 0;
                return readExact(entry.offset + offset, static_cast<uint8_t *>(dst), clamped);
            }

            std::vector<ArchiveEntry> listDir(const std::string &dirPath) const override
            {
                std::vector<ArchiveEntry> out;
                const std::string prefix = normalizePath(dirPath);
                for (const auto &e : m_entries)
                {
                    const std::string lower = toLowerAscii(e.name);
                    if (prefix.empty())
                    {
                        if (lower.find('/') == std::string::npos)
                            out.push_back(e);
                    }
                    else
                    {
                        const std::string pfx = prefix + "/";
                        if (lower.rfind(pfx, 0) == 0 && lower.find('/', pfx.size()) == std::string::npos)
                            out.push_back(e);
                    }
                }
                return out;
            }

        private:
            int64_t readExact(uint64_t offset, uint8_t *dst, uint64_t bytes) const
            {
                uint64_t total = 0;
                while (total < bytes)
                {
                    const ssize_t n = pread(m_fd, dst + total, static_cast<size_t>(bytes - total), static_cast<off_t>(offset + total));
                    if (n < 0)
                    {
                        if (errno == EINTR)
                            continue;
                        return -1;
                    }
                    if (n == 0)
                        break;
                    total += static_cast<uint64_t>(n);
                }
                return static_cast<int64_t>(total);
            }

            bool walkDir(uint32_t lba, uint32_t size, const std::string &dir, int depth)
            {
                if (depth > kMaxDepth || size > kMaxDirBytes)
                    return false;
                std::vector<uint8_t> buf(size);
                if (readExact(static_cast<uint64_t>(lba) * kSectorSize, buf.data(), size) != static_cast<int64_t>(size))
                    return false;

                size_t pos = 0;
                while (pos + 34 <= buf.size())
                {
                    const uint8_t len = buf[pos];
                    if (len == 0)
                    {
                        pos = (pos / kSectorSize + 1) * kSectorSize;
                        continue;
                    }
                    if (pos + len > buf.size())
                        break;
                    const uint32_t extent = readLe32(buf.data() + pos + 2);
                    const uint32_t bytes = readLe32(buf.data() + pos + 10);
                    const uint8_t flags = buf[pos + 25];
                    const uint8_t nameLen = buf[pos + 32];
                    const size_t safeLen = std::min<size_t>(nameLen, len - 33);
                    const std::string raw(reinterpret_cast<const char *>(buf.data() + pos + 33), safeLen);
                    pos += len;

                    if (safeLen == 1 && (raw[0] == '\0' || raw[0] == '\x01'))
                        continue;
                    std::string name = raw.substr(0, raw.find(';'));
                    if ((flags & 2u) == 0 && !name.empty() && name.back() == '.')
                        name.pop_back();
                    const std::string fullPath = dir.empty() ? name : (dir + "/" + name);

                    if ((flags & 2u) != 0)
                    {
                        if (!walkDir(extent, bytes, fullPath, depth + 1))
                            return false;
                    }
                    else
                    {
                        if (!m_entries.empty() && m_entries.back().name == fullPath)
                            m_entries.back().size += bytes; // multi-extent file
                        else
                            m_entries.push_back(ArchiveEntry{fullPath, static_cast<uint64_t>(extent) * kSectorSize, bytes});
                    }
                }
                return true;
            }

            int m_fd = -1;
            std::vector<ArchiveEntry> m_entries;
        };
    } // namespace

    std::unique_ptr<DiscReader> makeIsoDiscReader()
    {
        return std::make_unique<IsoDiscReader>();
    }
} // namespace hl::assets
