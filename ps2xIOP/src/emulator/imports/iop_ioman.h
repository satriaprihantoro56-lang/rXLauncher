#pragma once

#include <cstdint>
#include <string>
#include <vector>

namespace ps2x::iop
{
    class IopHost;
}

namespace ps2x::iop::detail
{
    struct IopCpuState;
    class IopGuestExecutor;
    class IopMemory;

    class IopIoman
    {
    public:
        IopIoman(IopHost &host, IopMemory &memory) noexcept;

        void reset();
        [[nodiscard]] bool dispatchImport(uint16_t ordinal, IopCpuState &cpu, IopGuestExecutor &executor);

    private:
        struct Device
        {
            uint32_t address = 0u;
            uint32_t gp = 0u;
            std::string name;
        };

        // NSUN5: files opened with ioman (the sound driver reads its data with it), read from the host's disc folder
        struct File
        {
            uint64_t handle = 0u;
            uint64_t position = 0u;
            uint64_t size = 0u;
            uint32_t discSector = 0u; // NSUN5: where a cdrom0: file starts on the disc, for the drive's time
        };

        IopHost &m_host;
        IopMemory &m_memory;
        std::vector<Device> m_devices;
        std::vector<File> m_files;
    };
}
