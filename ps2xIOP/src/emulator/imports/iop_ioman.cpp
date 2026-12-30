#include "iop_ioman.h"

#include "../core/iop_cpu.h"
#include "../core/iop_memory.h"
#include "../services/iop_rpc.h"

#include "ps2x/iop/iop_host.h"
#include "ps2x/iop/hl_cd_drive.h"

#include <algorithm>
#include <iostream>

namespace ps2x::iop::detail
{
    IopIoman::IopIoman(IopHost &host, IopMemory &memory) noexcept
        : m_host(host), m_memory(memory)
    {
    }

    void IopIoman::reset()
    {
        m_devices.clear();
        for (const File &file : m_files)
        {
            if (file.handle != 0u)
                m_host.closeHostFile(file.handle);
        }
        m_files.clear();
    }

    bool IopIoman::dispatchImport(uint16_t ordinal, IopCpuState &cpu, IopGuestExecutor &executor)
    {
        constexpr size_t kMaxDevices = 16u;
        const uint32_t a0 = cpu.gpr[4];
        const auto setV0 = [&](uint32_t value)
        {
            cpu.gpr[2] = value;
        };

        // descriptors start at 3; 0, 1 and 2 are the console's
        constexpr uint32_t kFirstDescriptor = 3u;
        const auto fileOf = [&](uint32_t descriptor) -> File *
        {
            if (descriptor < kFirstDescriptor || descriptor - kFirstDescriptor >= m_files.size())
                return nullptr;
            File &file = m_files[descriptor - kFirstDescriptor];
            return file.handle != 0u ? &file : nullptr;
        };

        switch (ordinal)
        {
        case 4: // open
        {
            const std::string guestPath = m_memory.readString(a0, 256u);
            const std::string hostPath = m_host.translateGuestPath(guestPath);
            const uint64_t handle = hostPath.empty() ? 0u : m_host.openHostFile(hostPath);
            uint64_t size = 0u;
            if (handle == 0u || !m_host.hostFileSize(handle, size))
            {
                std::cerr << "[ioman] open failed: " << guestPath << " -> " << hostPath << std::endl;
                if (handle != 0u)
                    m_host.closeHostFile(handle);
                setV0(0xFFFFFFFFu);
                return true;
            }
            std::cerr << "[ioman] open " << guestPath << " size " << size << std::endl;
            // NSUN5: a file of the disc keeps its sector, so its reads move the drive's head (ps2x/iop/hl_cd_drive.h):
            // UN5's sound driver reads SNDDATA.BIN through cdrom0: as the round starts, and the game's next read pays
            // the seek and the spindle's change from 4x CAV back to 2x CLV, as on the console
            uint32_t discSector = 0u;
            if (hl_cd::enabled() && guestPath.rfind("cdrom", 0) == 0)
                discSector = hl_cd::fileSector(m_host.hostPath(HostPathKind::CdRoot), hostPath);
            m_files.push_back({handle, 0u, size, discSector});
            setV0(kFirstDescriptor + static_cast<uint32_t>(m_files.size() - 1u));
            return true;
        }
        case 5: // close: UN5's sound driver retries forever unless close returns the descriptor it was given
        {
            if (File *file = fileOf(a0))
            {
                m_host.closeHostFile(file->handle);
                file->handle = 0u;
            }
            setV0(a0);
            return true;
        }
        case 6: // read
        {
            File *file = fileOf(a0);
            const uint32_t destination = cpu.gpr[5];
            const uint32_t wanted = cpu.gpr[6];
            if (!file)
            {
                setV0(0xFFFFFFFFu);
                return true;
            }
            std::vector<uint8_t> bytes(wanted);
            size_t bytesRead = 0u;
            if (!m_host.readHostFile(file->handle, file->position, bytes.data(), bytes.size(), bytesRead) ||
                !m_memory.writeRam(destination, bytes.data(), bytesRead))
            {
                setV0(0xFFFFFFFFu);
                return true;
            }
            if (file->discSector != 0u && bytesRead != 0u)
            {
                const uint64_t first = file->position / 2048u;
                const uint64_t last = (file->position + bytesRead - 1u) / 2048u;
                (void)hl_cd::read(file->discSector + static_cast<uint32_t>(first), static_cast<uint32_t>(last - first + 1u),
                                  hl_cd::spindleFor(1u));
            }
            file->position += bytesRead;
            setV0(static_cast<uint32_t>(bytesRead));
            return true;
        }
        case 8: // lseek
        {
            File *file = fileOf(a0);
            if (!file)
            {
                setV0(0xFFFFFFFFu);
                return true;
            }
            const int64_t offset = static_cast<int32_t>(cpu.gpr[5]);
            const uint32_t whence = cpu.gpr[6];
            const int64_t base = whence == 0u ? 0 : (whence == 1u ? static_cast<int64_t>(file->position) : static_cast<int64_t>(file->size));
            if (base + offset < 0)
            {
                setV0(0xFFFFFFFFu);
                return true;
            }
            file->position = static_cast<uint64_t>(base + offset);
            setV0(static_cast<uint32_t>(file->position));
            return true;
        }
        case 20: // AddDrv
        {
            if (a0 == 0u || m_devices.size() >= kMaxDevices)
            {
                setV0(0xFFFFFFFFu);
                return true;
            }

            const uint32_t nameAddress = m_memory.read32(a0);
            const uint32_t operations = m_memory.read32(a0 + 16u);
            const std::string name = m_memory.readString(nameAddress, 64u);
            if (nameAddress == 0u || operations == 0u || name.empty())
            {
                setV0(0xFFFFFFFFu);
                return true;
            }

            m_devices.push_back({a0, cpu.gpr[28], name});
            const uint32_t init = m_memory.read32(operations);
            if (init != 0u)
            {
                const int32_t result = static_cast<int32_t>(
                    executor.executeGuestFunction(init, a0, 0u, 0u, 0u, cpu.gpr[28]));
                if (result < 0)
                {
                    m_devices.pop_back();
                    setV0(0xFFFFFFFFu);
                    return true;
                }
            }

            setV0(0u);
            return true;
        }
        case 21: // DelDrv
        {
            const std::string name = m_memory.readString(a0, 64u);
            const auto device = std::find_if(
                m_devices.begin(), m_devices.end(),
                [&](const Device &candidate)
                { return candidate.name == name; });
            if (device == m_devices.end())
            {
                setV0(0xFFFFFFFFu);
                return true;
            }

            const uint32_t operations = m_memory.read32(device->address + 16u);
            const uint32_t deinit = operations != 0u ? m_memory.read32(operations + 4u) : 0u;
            if (deinit != 0u)
                (void)executor.executeGuestFunction(deinit, device->address, 0u, 0u, 0u, device->gp);
            m_devices.erase(device);
            setV0(0u);
            return true;
        }
        default:
            return false;
        }
    }
}
