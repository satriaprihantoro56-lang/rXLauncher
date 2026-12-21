#pragma once

#include <cstdint>
#include <memory>
#include <string>
#include <vector>

namespace hl::assets
{
    struct ArchiveEntry
    {
        std::string name;
        uint64_t offset = 0;
        uint64_t size = 0;
    };

    class DiscReader
    {
    public:
        virtual ~DiscReader() = default;

        virtual bool openIso(const std::string &isoPath) = 0;
        virtual void close() = 0;
        virtual bool findFile(const std::string &path, ArchiveEntry &out) const = 0;
        virtual int64_t readFile(const ArchiveEntry &entry, uint64_t offset, void *dst, uint64_t bytes) const = 0;
        virtual std::vector<ArchiveEntry> listDir(const std::string &dirPath) const = 0;
    };

    std::unique_ptr<DiscReader> makeIsoDiscReader();
} // namespace hl::assets
