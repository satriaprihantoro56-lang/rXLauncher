#include "io/io.h"

#include <cerrno>
#include <fcntl.h>
#include <sys/stat.h>
#include <unistd.h>

namespace hl::io
{
    namespace
    {
        class PosixFileSystem final : public FileSystem
        {
        public:
            bool exists(const std::string &path) const override
            {
                struct stat st{};
                return stat(path.c_str(), &st) == 0;
            }

            int64_t fileSize(const std::string &path) const override
            {
                struct stat st{};
                if (stat(path.c_str(), &st) != 0)
                    return -1;
                return static_cast<int64_t>(st.st_size);
            }

            int64_t readAt(const std::string &path, uint64_t offset, void *dst, uint64_t bytes) const override
            {
                if (dst == nullptr)
                    return -1;
                if (bytes == 0)
                    return 0;
                const int fd = open(path.c_str(), O_RDONLY);
                if (fd < 0)
                    return -1;
                uint64_t total = 0;
                auto *out = static_cast<uint8_t *>(dst);
                while (total < bytes)
                {
                    const ssize_t n = pread(fd, out + total, static_cast<size_t>(bytes - total), static_cast<off_t>(offset + total));
                    if (n < 0)
                    {
                        if (errno == EINTR)
                            continue;
                        close(fd);
                        return -1;
                    }
                    if (n == 0)
                        break;
                    total += static_cast<uint64_t>(n);
                }
                close(fd);
                return static_cast<int64_t>(total);
            }

            bool writeFile(const std::string &path, const void *src, uint64_t bytes) const override
            {
                if (src == nullptr && bytes > 0)
                    return false;
                const int fd = open(path.c_str(), O_WRONLY | O_CREAT | O_TRUNC, 0644);
                if (fd < 0)
                    return false;
                uint64_t total = 0;
                const auto *in = static_cast<const uint8_t *>(src);
                while (total < bytes)
                {
                    const ssize_t n = write(fd, in + total, static_cast<size_t>(bytes - total));
                    if (n < 0)
                    {
                        if (errno == EINTR)
                            continue;
                        close(fd);
                        return false;
                    }
                    total += static_cast<uint64_t>(n);
                }
                const bool ok = fsync(fd) == 0;
                close(fd);
                return ok;
            }
        };

        class DirMemoryCard final : public MemoryCard
        {
        public:
            bool open(int slot, const std::string &dirPath) override
            {
                if (slot < 0 || slot > 1 || dirPath.empty())
                    return false;
                m_slotPath = dirPath + "/mc" + std::to_string(slot);
                if (mkdir(dirPath.c_str(), 0755) != 0 && errno != EEXIST)
                    return false;
                if (mkdir(m_slotPath.c_str(), 0755) != 0 && errno != EEXIST)
                    return false;
                m_open = true;
                return true;
            }

            bool sync() override
            {
                if (!m_open)
                    return false;
                const int fd = ::open(m_slotPath.c_str(), O_RDONLY);
                if (fd < 0)
                    return false;
                const bool ok = fsync(fd) == 0;
                ::close(fd);
                return ok;
            }

            void close() override
            {
                m_open = false;
                m_slotPath.clear();
            }

            std::string slotPath() const override { return m_slotPath; }

        private:
            bool m_open = false;
            std::string m_slotPath;
        };
    } // namespace

    std::unique_ptr<FileSystem> makePosixFileSystem()
    {
        return std::make_unique<PosixFileSystem>();
    }

    std::unique_ptr<MemoryCard> makeDirMemoryCard()
    {
        return std::make_unique<DirMemoryCard>();
    }
} // namespace hl::io
