#pragma once

#include <cstdint>
#include <memory>
#include <string>

namespace hl::io
{
    class FileSystem
    {
    public:
        virtual ~FileSystem() = default;

        virtual bool exists(const std::string &path) const = 0;
        virtual int64_t fileSize(const std::string &path) const = 0;
        virtual int64_t readAt(const std::string &path, uint64_t offset, void *dst, uint64_t bytes) const = 0;
        virtual bool writeFile(const std::string &path, const void *src, uint64_t bytes) const = 0;
    };

    class MemoryCard
    {
    public:
        virtual ~MemoryCard() = default;

        virtual bool open(int slot, const std::string &dirPath) = 0;
        virtual bool sync() = 0;
        virtual void close() = 0;
        virtual std::string slotPath() const = 0;
    };

    std::unique_ptr<FileSystem> makePosixFileSystem();
    std::unique_ptr<MemoryCard> makeDirMemoryCard();
} // namespace hl::io
