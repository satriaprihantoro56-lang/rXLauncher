#pragma once

#include <cstddef>
#include <cstdint>
#include <cstring>
#include <array>
#include <optional>
#include <span>
#include <string>
#include <unordered_map>
#include <vector>

namespace ps2x::iop::detail
{
    // NSUN5: a real SPU2 under the IOP, when the host has one (recomp/android/spu2/hl_spu2.cpp). Without it, the
    // registers stay plain memory and a DMA just ends after a while, with no sound.
    struct Spu2Hooks
    {
        static constexpr uint32_t kDma4Done = 1u, kDma7Done = 2u, kSpu2Irq = 4u;
        void (*attach)(const uint64_t *cycles, uint8_t *ram);
        void (*advance)();                                                     // its clock up to the IOP's
        uint16_t (*read16)(uint32_t phys);
        void (*write16)(uint32_t phys, uint16_t value);
        void (*dma)(bool secondCore, uint32_t madr, uint32_t bcr, uint32_t chcr);
        uint32_t (*takeIrqs)();                                                // what ended since the last call
    };
    inline const Spu2Hooks *g_spu2 = nullptr;

    class IopMemory
    {
    public:
        static constexpr uint32_t RamSize = 2u * 1024u * 1024u;
        static constexpr uint32_t ScratchBase = 0x1F800000u;
        static constexpr uint32_t ScratchSize = 0x400u;
        static constexpr uint32_t HardwareBase = 0x1F801000u;
        static constexpr uint32_t HardwareEnd = 0x1F900000u;
        static constexpr uint32_t Spu2Base = 0x1F900000u;
        static constexpr uint32_t Spu2End = 0x1FA00000u;
        static constexpr uint32_t SifBase = 0x1D000000u;
        static constexpr uint32_t SifEnd = 0x1D001000u;
        static constexpr uint32_t HeapBase = 0x00120000u;
        static constexpr uint32_t HeapLimit = 0x001F0000u;

        struct Allocation
        {
            uint32_t address = 0;
            uint32_t size = 0;
        };

        struct DmaStart
        {
            int irq = 0;
            uint64_t delayCycles = 0;
        };

        IopMemory();

        void reset();

        [[nodiscard]] uint8_t read8(uint32_t address) const;
        [[nodiscard]] uint16_t read16(uint32_t address) const;
        // (a load, a store and every instruction fetch of the IOP: RAM here, the rest in the .cpp)
        [[nodiscard]] uint32_t read32(uint32_t address) const
        {
            const uint32_t phys = physicalAddress(address);
            if ((phys & 3u) == 0u && phys + 3u < RamSize)
            {
                uint32_t value;
                std::memcpy(&value, m_ram.data() + phys, sizeof(value));
                return value;
            }
            return read32Slow(address);
        }
        void write8(uint32_t address, uint8_t value);
        void write16(uint32_t address, uint16_t value);
        void write32(uint32_t address, uint32_t value)
        {
            const uint32_t phys = physicalAddress(address);
            if ((phys & 3u) == 0u && phys + 3u < RamSize)
            {
                std::memcpy(m_ram.data() + phys, &value, sizeof(value));
                std::memset(m_owned.data() + phys, 1, sizeof(value));
                noteCodeWrite(phys);
                return;
            }
            write32Slow(address, value);
        }

        [[nodiscard]] bool readRam(uint32_t address, void *destination, size_t size) const;
        [[nodiscard]] bool writeRam(uint32_t address, const void *source, size_t size);
        [[nodiscard]] bool zeroRam(uint32_t address, size_t size);
        [[nodiscard]] bool ownsRamRange(uint32_t address, size_t size) const;
        [[nodiscard]] bool isHardwareAddress(uint32_t address) const;
        [[nodiscard]] std::string readString(uint32_t address, size_t limit = 1024u) const;

        [[nodiscard]] uint32_t allocate(uint32_t size, uint32_t alignment = 16u, std::optional<uint32_t> fixed = std::nullopt);
        [[nodiscard]] bool freeAllocation(uint32_t address);
        [[nodiscard]] uint32_t maxFreeMemory() const;
        [[nodiscard]] std::optional<Allocation> allocationContaining(uint32_t address) const;

        [[nodiscard]] uint32_t interruptStatus() const noexcept { return m_interruptStatus; }
        [[nodiscard]] uint32_t interruptMask() const noexcept { return m_interruptMask; }
        [[nodiscard]] uint32_t interruptControl() const noexcept { return m_interruptControl; }
        void setInterruptStatus(uint32_t value) noexcept { m_interruptStatus = value; }
        void setInterruptMask(uint32_t value) noexcept { m_interruptMask = value; }
        void setInterruptControl(uint32_t value) noexcept { m_interruptControl = value & 1u; }

        [[nodiscard]] bool dmaStartPending() const noexcept { return m_dmaStart.has_value(); }
        [[nodiscard]] std::optional<DmaStart> takeDmaStart() noexcept;
        [[nodiscard]] std::span<const uint8_t> ram() const noexcept { return m_ram; }
        [[nodiscard]] uint8_t *ramData() noexcept { return m_ram.data(); }

        [[nodiscard]] static uint32_t physicalAddress(uint32_t address) noexcept { return address & 0x1FFFFFFFu; }

        // NSUN5: the IOP block cache (iop_blocks.h) watches the 1 KB pages its blocks were decoded from; a write
        // to a watched page moves the page's generation on, and the blocks of the old generation are decoded again.
        static constexpr uint32_t kCodePageShift = 10u;
        static constexpr uint32_t kCodePages = RamSize >> kCodePageShift;
        [[nodiscard]] uint32_t codeGeneration(uint32_t phys) const noexcept { return m_codeGen[phys >> kCodePageShift]; }
        void watchCode(uint32_t phys) noexcept { m_codeWatched[phys >> kCodePageShift] = 1u; }
        void noteCodeWrite(uint32_t phys) noexcept
        {
            const uint32_t page = phys >> kCodePageShift;
            if (m_codeWatched[page])
            {
                m_codeWatched[page] = 0u;
                ++m_codeGen[page];
            }
        }
        void noteCodeWrites(uint32_t phys, size_t size) noexcept
        {
            if (size == 0u)
                return;
            for (uint32_t page = phys >> kCodePageShift; page <= (phys + size - 1u) >> kCodePageShift && page < kCodePages; ++page)
                noteCodeWrite(page << kCodePageShift);
        }

    private:
        [[nodiscard]] uint32_t read32Slow(uint32_t address) const;
        void write32Slow(uint32_t address, uint32_t value);
        [[nodiscard]] uint32_t readHardware32(uint32_t address) const;
        void writeHardware32(uint32_t address, uint32_t value);
        void markOwned(uint32_t address, size_t size);

        std::vector<uint8_t> m_ram;
        std::vector<uint8_t> m_owned;
        std::vector<uint8_t> m_scratch;
        std::unordered_map<uint32_t, uint32_t> m_hardware;
        std::vector<Allocation> m_allocations;
        uint32_t m_heapCursor = HeapBase;
        uint32_t m_interruptStatus = 0;
        uint32_t m_interruptMask = 0;
        uint32_t m_interruptControl = 1;
        std::optional<DmaStart> m_dmaStart;
        std::array<uint8_t, kCodePages> m_codeWatched{};
        std::array<uint32_t, kCodePages> m_codeGen{};
    };
}
