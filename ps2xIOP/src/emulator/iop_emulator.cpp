#include "iop_emulator.h"
#include "imports/iop_cdvd.h"
#include "core/iop_cpu.h"
#include "core/iop_blocks.h"
#include "imports/iop_heaplib.h"
#include "imports/iop_imports.h"
#include "imports/iop_intrman.h"
#include "imports/iop_ioman.h"
#include "core/iop_kernel.h"
#include "imports/iop_loadcore.h"
#include "core/iop_memory.h"
#include "services/iop_module_loader.h"
#include "services/iop_rpc.h"
#include "imports/iop_stdio.h"
#include "imports/iop_sysclib.h"
#include "imports/iop_sysmem.h"
#include "imports/iop_timrman.h"
#include "imports/iop_vblank.h"
#include "iop_emulator_const.h"

#include <algorithm>
#include <cctype>
#include <cstdio>
#include <cstring>
#include <cstdlib>
#include <iostream>
#include <string>
#include <vector>
#include <map>
#include <memory>
#include <optional>
#include <span>
#include <sstream>
#include <utility>

namespace ps2x::iop::detail
{
    inline bool g_iopStepLog = false;
    namespace
    {
        constexpr uint32_t kRamSize = IopMemory::RamSize;
        constexpr uint32_t kKernelHeapBase = IopMemory::HeapBase;
        constexpr uint32_t kKernelHeapLimit = IopMemory::HeapLimit;
        constexpr uint32_t kCallStackBase = kKernelHeapLimit;
        constexpr uint32_t kCallStackLimit = 0x001FFF00u;
        constexpr uint32_t kCallStackSize = 0x2000u;
        constexpr uint32_t kCallStackCapacity = (kCallStackLimit - kCallStackBase) / kCallStackSize;
        constexpr uint64_t kCdvdCompletionCycles = 128u;

        uint32_t physicalAddress(uint32_t address)
        {
            return IopMemory::physicalAddress(address);
        }

        int32_t sign16(uint32_t value)
        {
            return static_cast<int16_t>(value & 0xFFFFu);
        }

        bool iequals(std::string_view lhs, std::string_view rhs)
        {
            if (lhs.size() != rhs.size())
                return false;
            for (size_t i = 0; i < lhs.size(); ++i)
            {
                if (std::tolower(static_cast<unsigned char>(lhs[i])) !=
                    std::tolower(static_cast<unsigned char>(rhs[i])))
                    return false;
            }
            return true;
        }

    }

    class IopEmulator::Impl final : public IopGuestExecutor
    {
    public:
        using CpuState = IopCpuState;

        struct Module
        {
            int id = 0;
            std::string path;
            std::string name;
            uint32_t base = 0;
            uint32_t size = 0;
            uint32_t entry = 0;
            uint32_t gp = 0;
            bool resident = false;
        };

        struct GuestCallback
        {
            uint32_t function = 0;
            uint32_t gp = 0;
        };

        struct ScheduledGuestCallback
        {
            uint32_t function = 0u;
            uint32_t gp = 0u;
            uint32_t argument = 0u;
        };

        explicit Impl(IopHost &hostRef)
            : host(hostRef),
              sysmem(host, memory),
              kernel(memory),
              cdvd(host, memory, kernel),
              vblank(kernel),
              rpc(host, memory, kernel),
              sysclib(memory),
              stdio(host, memory),
              heaplib(memory),
              intrman(memory),
              timrman(),
              ioman(host, memory),
              cpuCore(memory),
              imports(memory),
              loadcore(memory, imports)
        {
            reset();
        }

        void reset()
        {
            memory.reset();
            kernel.reset();
            modules.clear();
            imports.reset();
            rpc.reset();
            cdvd.reset();
            intrman.reset();
            timrman.reset();
            ioman.reset();
            pendingDmaInterrupts.clear();
            nextDmaDue = UINT64_MAX;
            pendingGuestCallbacks.clear();
            nextModuleId = 1;
            moduleCursor = kModuleLoadBase;
            totalCycles = 0;
            totalInstructions = 0;
            eeCycleCarry = 0;
            activeCpu = nullptr;
            lastError.clear();
            servicingDmaInterrupts = false;
            servicingGuestCallbacks = false;
            callDepth = 0u;
            secrMcCommandHandler = {};
            secrMcDevIdHandler = {};
            checkKelfPathCallback = {};
        }

        uint8_t read8(uint32_t address) const
        {
            return memory.read8(address);
        }

        uint16_t read16(uint32_t address) const
        {
            return memory.read16(address);
        }

        uint32_t read32(uint32_t address) const
        {
            return memory.read32(address);
        }

        void write8(uint32_t address, uint8_t value)
        {
            memory.write8(address, value);
            schedulePendingDma();
        }

        void write16(uint32_t address, uint16_t value)
        {
            memory.write16(address, value);
            schedulePendingDma();
        }

        void write32(uint32_t address, uint32_t value)
        {
            memory.write32(address, value);
            schedulePendingDma();
        }

        void schedulePendingDma()
        {
            if (!memory.dmaStartPending()) // (once per IOP instruction)
                return;
            if (const auto dma = memory.takeDmaStart())
            {
                pendingDmaInterrupts[dma->irq] = totalCycles + dma->delayCycles;
                nextDmaDue = std::min(nextDmaDue, totalCycles + dma->delayCycles);
            }
        }

        static bool isMemoryRangeImpl(uint32_t address, size_t size)
        {
            const bool physicalSegment = address < IopMemory::RamSize;
            const bool cachedSegment = address >= 0x80000000u && address < 0x80200000u;
            const bool uncachedSegment = address >= 0xA0000000u && address < 0xA0200000u;
            if (!physicalSegment && !cachedSegment && !uncachedSegment)
                return false;
            const uint32_t physical = IopMemory::physicalAddress(address);
            return physical <= IopMemory::RamSize && size <= IopMemory::RamSize - physical;
        }

        bool readRam(uint32_t address, void *destination, size_t size) const
        {
            return memory.readRam(address, destination, size);
        }

        bool writeRam(uint32_t address, const void *source, size_t size)
        {
            return memory.writeRam(address, source, size);
        }

        bool zeroRam(uint32_t address, size_t size)
        {
            return memory.zeroRam(address, size);
        }

        bool isHardwareAddress(uint32_t phys) const
        {
            return memory.isHardwareAddress(phys);
        }

        uint32_t allocate(uint32_t size, uint32_t alignment = 16u, std::optional<uint32_t> fixed = std::nullopt)
        {
            return memory.allocate(size, alignment, fixed);
        }

        bool freeAllocation(uint32_t address)
        {
            return memory.freeAllocation(address);
        }

        void log(LogLevel level, std::string_view text)
        {
            host.log(level, text);
        }

        bool checkInterrupt(CpuState &cpu)
        {
            const uint32_t status = cpu.cop0[12];
            if ((status & 1u) == 0u)
                return false;
            if ((status & 0x2u) != 0u)
                return false;
            const bool pending = memory.interruptControl() != 0u && (memory.interruptStatus() & memory.interruptMask()) != 0u;
            if (!pending)
                return false;
            cpu.cop0[13] |= 0x400u;
            cpuCore.raiseException(cpu, 0u, cpu.pc, false);
            return true;
        }

        enum class ImportDisposition
        {
            Handled,
            JumpToGuest,
            Missing,
        };

        ImportDisposition dispatchImport(const IopImportCall &call, CpuState &cpu)
        {
            const uint32_t a0 = cpu.gpr[4];
            auto setV0 = [&](uint32_t value)
            {
                cpu.gpr[2] = value;
            };

            if (iequals(call.library, "sysmem") && sysmem.dispatchImport(call.ordinal, cpu))
                return ImportDisposition::Handled;

            if (iequals(call.library, "cdvdman") && cdvd.dispatchImport(call.ordinal, cpu))
            {
                if (const auto callback = cdvd.takeCompletionCallback())
                {
                    pendingGuestCallbacks.emplace(
                        totalCycles + kCdvdCompletionCycles,
                        ScheduledGuestCallback{
                            callback->address,
                            callback->gp,
                            callback->reason,
                        });
                }
                return ImportDisposition::Handled;
            }

            if (iequals(call.library, "loadcore") && loadcore.dispatchImport(call.ordinal, cpu))
                return ImportDisposition::Handled;

            if (iequals(call.library, "thbase") || iequals(call.library, "threadman"))
            {
                return kernel.dispatchThreadImport(call.ordinal, cpu, totalCycles)
                           ? ImportDisposition::Handled
                           : ImportDisposition::Missing;
            }
            if (iequals(call.library, "thsemap"))
            {
                return kernel.dispatchSemaphoreImport(call.ordinal, cpu)
                           ? ImportDisposition::Handled
                           : ImportDisposition::Missing;
            }
            if (iequals(call.library, "thevent"))
            {
                // WaitEventFlag outside any IOP thread (an RPC server called straight from the EE) cannot block: let
                // the DMA it waits for finish first (Ultimate Ninja 5: libsd's sceSdVoiceTransStatus from SNDBASE's
                // RPC, else the next sceSdVoiceTrans finds the channel busy and modhsyn fails the bank transfer)
                if (call.ordinal == 10u && !kernel.hasCurrentThread() && !servicingDmaInterrupts)
                {
                    for (int i = 0; i < 64 && !pendingDmaInterrupts.empty() &&
                                    !kernel.eventFlagReady(static_cast<int>(cpu.gpr[4]), cpu.gpr[5], cpu.gpr[6]);
                         ++i)
                    {
                        uint64_t due = pendingDmaInterrupts.begin()->second;
                        for (const auto &[irq, cycle] : pendingDmaInterrupts)
                            due = std::min(due, cycle);
                        totalCycles = std::max(totalCycles, due);
                        servicePendingDmaInterrupts();
                    }
                    // (with a real SPU2 the DMA's end is not in that list until the SPU2 gets there: move its clock)
                    for (int i = 0; g_spu2 && i < 2048 && !kernel.eventFlagReady(static_cast<int>(cpu.gpr[4]), cpu.gpr[5], cpu.gpr[6]); ++i)
                    {
                        totalCycles += 2048u;
                        serviceSpu2();
                        servicePendingDmaInterrupts();
                    }
                }
                return kernel.dispatchEventImport(call.ordinal, cpu)
                           ? ImportDisposition::Handled
                           : ImportDisposition::Missing;
            }
            if (iequals(call.library, "sifcmd"))
            {
                return rpc.dispatchSifCmdImport(call.ordinal, cpu)
                           ? ImportDisposition::Handled
                           : ImportDisposition::Missing;
            }
            if (iequals(call.library, "intrman") && intrman.dispatchImport(call.ordinal, cpu, *this))
                return ImportDisposition::Handled;
            if (iequals(call.library, "secrman"))
            {
                switch (call.ordinal)
                {
                case 4: // SecrSetMcCommandHandler
                    secrMcCommandHandler = {a0, cpu.gpr[28]};
                    setV0(0);
                    return ImportDisposition::Handled;
                case 5: // SecrSetMcDevIDHandler
                    secrMcDevIdHandler = {a0, cpu.gpr[28]};
                    setV0(0);
                    return ImportDisposition::Handled;
                default:
                    break;
                }
            }
            if (iequals(call.library, "modload") && call.ordinal == 13u)
            {
                checkKelfPathCallback = {a0, cpu.gpr[28]};
                setV0(0);
                return ImportDisposition::Handled;
            }
            if (iequals(call.library, "ioman") && ioman.dispatchImport(call.ordinal, cpu, *this))
                return ImportDisposition::Handled;
            if (iequals(call.library, "sifman"))
            {
                return rpc.dispatchSifManImport(call.ordinal, cpu)
                           ? ImportDisposition::Handled
                           : ImportDisposition::Missing;
            }
            if (iequals(call.library, "vblank") && vblank.dispatchImport(call.ordinal, cpu, totalCycles))
                return ImportDisposition::Handled;
            if (iequals(call.library, "timrman") && timrman.dispatchImport(call.ordinal, cpu, totalCycles))
                return ImportDisposition::Handled;
            if (iequals(call.library, "dmacman"))
            {
                setV0(0);
                return ImportDisposition::Handled;
            }
            if (iequals(call.library, "stdio") && stdio.dispatchImport(call.ordinal, cpu))
                return ImportDisposition::Handled;
            if (iequals(call.library, "sysclib"))
            {
                return sysclib.dispatchImport(call.ordinal, cpu)
                           ? ImportDisposition::Handled
                           : ImportDisposition::Missing;
            }
            if (iequals(call.library, "heaplib") && heaplib.dispatchImport(call.ordinal, cpu))
                return ImportDisposition::Handled;

            const uint32_t target = imports.resolve(call.library, call.ordinal, call.version);
            if (target != 0u)
            {
                cpu.pc = target;
                cpu.branchPending = false;
                return ImportDisposition::JumpToGuest;
            }

            std::ostringstream out;
            out << "[IOP] unhandled import " << call.library << ':' << call.ordinal
                << " version=0x" << std::hex << call.version << " pc=0x" << cpu.pc;
            log(LogLevel::Warning, out.str());
            setV0(0);
            return ImportDisposition::Missing;
        }

        static constexpr uint32_t kMaxBlock = 64u;
        static inline const bool s_blocksOn = []
        {
            const char *v = std::getenv("HL_IOP_BLOCKS");
            return !(v && v[0] == '0') && !std::getenv("HL_IOP_PROF");
        }();
        std::vector<std::unique_ptr<IopBlock>> blocks;
        uint64_t budgetEnd = UINT64_MAX; // runCpu's: the instruction count its slice ends at

        bool isImportStub(uint32_t pc, uint32_t word) const
        {
            return word == 0x03E00008u && imports.decode(pc).has_value();
        }

        IopBlock &buildBlock(uint32_t pc, uint32_t phys)
        {
            std::unique_ptr<IopBlock> &slot = blocks[phys >> 2];
            if (!slot)
                slot = std::make_unique<IopBlock>();
            IopBlock &b = *slot;
            b.ops.clear();
            b.start = pc;
            b.phys = phys;
            b.branchAt = ~0u;
            uint8_t pending = 0;
            for (uint32_t i = 0;; ++i)
            {
                if (i >= kMaxBlock && b.branchAt == ~0u) // (a branch's delay slot may go one past)
                    break;
                const uint32_t a = phys + i * 4u;
                if (a > kRamSize - 4u)
                    break;
                const uint32_t word = memory.read32(a);
                if (isImportStub(pc + i * 4u, word))
                    break;
                IopOp op{};
                const IopDecoded d = iopDecode(pc + i * 4u, word, op);
                if (!d.fn)
                    break;
                const bool delaySlot = b.branchAt != ~0u;
                if (d.branch)
                {
                    if (delaySlot || a + 4u > kRamSize - 4u)
                        break;
                    const uint32_t next = memory.read32(a + 4u);
                    IopOp slotOp{};
                    const IopDecoded slotDecoded = iopDecode(pc + i * 4u + 4u, next, slotOp);
                    if (!slotDecoded.fn || slotDecoded.branch || isImportStub(pc + i * 4u + 4u, next))
                        break;
                }
                op.fn = d.fn;
                op.written = d.written;
                op.prevLoad = pending;
                op.applyReg = (pending != 0u && pending != d.written) ? pending : 0u;
                b.ops.push_back(op);
                pending = d.loadReg;
                if (d.branch)
                    b.branchAt = i;
                if (delaySlot)
                    break;
            }
            b.count = static_cast<uint32_t>(b.ops.size());
            b.lastLoadReg = pending;
            const uint32_t last = phys + (b.count ? b.count - 1u : 0u) * 4u;
            memory.watchCode(phys);
            memory.watchCode(last);
            b.genFirst = memory.codeGeneration(phys);
            b.genLast = memory.codeGeneration(last);
            return b;
        }

        uint32_t runBlockAt(CpuState &cpu)
        {
            const uint32_t phys = IopMemory::physicalAddress(cpu.pc);
            if (blocks.empty())
                blocks.resize(kRamSize / 4u);
            IopBlock *b = blocks[phys >> 2].get();
            if (!b || b->start != cpu.pc || b->genFirst != memory.codeGeneration(phys) ||
                b->genLast != memory.codeGeneration(phys + (b->count ? b->count - 1u : 0u) * 4u))
                b = &buildBlock(cpu.pc, phys);
            // (a DMA started by an import waits for the next instruction's schedulePendingDma: the interpreter's)
            if (b->count == 0u || memory.dmaStartPending())
                return 0u;
            // the events the interpreter tests after each instruction: none may fall inside what runs
            uint64_t limit = b->count;
            if (budgetEnd - totalInstructions < limit)
                limit = budgetEnd > totalInstructions ? budgetEnd - totalInstructions : 0u;
            if (!servicingDmaInterrupts && !pendingDmaInterrupts.empty())
                limit = std::min<uint64_t>(limit, nextDmaDue > totalCycles ? nextDmaDue - totalCycles : 0u);
            if (!servicingGuestCallbacks && !pendingGuestCallbacks.empty())
            {
                const uint64_t due = pendingGuestCallbacks.begin()->first;
                limit = std::min<uint64_t>(limit, due > totalCycles ? due - totalCycles : 0u);
            }
            if (limit == 0u)
                return 0u;
            return iopRunBlock(*b, cpu, memory, static_cast<uint32_t>(limit));
        }

        bool step(CpuState &cpu)
        {
            if (cpu.stopped)
                return false;
            if (cpu.pc == kThreadReturnSentinel || cpu.pc == kCallReturnSentinel)
            {
                cpu.stopped = true;
                return false;
            }
            if (physicalAddress(cpu.pc) >= kRamSize)
            {
                std::ostringstream out;
                out << "[IOP] execution outside RAM pc=0x" << std::hex << cpu.pc;
                log(LogLevel::Error, out.str());
                cpu.stopped = true;
                return false;
            }
            if (checkInterrupt(cpu))
                return true;

            // NSUN5: HL_IOP_TRACE=pc[,pc...] (hex) prints the registers each time the IOP gets to one of them
            static const std::vector<uint32_t> s_tracePcs = []
            {
                std::vector<uint32_t> pcs;
                if (const char *list = std::getenv("HL_IOP_TRACE"))
                {
                    std::istringstream in(list);
                    std::string item;
                    while (std::getline(in, item, ','))
                        pcs.push_back(static_cast<uint32_t>(std::stoul(item, nullptr, 16)));
                }
                return pcs;
            }();
            if (!s_tracePcs.empty() && std::find(s_tracePcs.begin(), s_tracePcs.end(), cpu.pc) != s_tracePcs.end())
            {
                std::ostringstream out;
                out << "[iop-trace] pc=0x" << std::hex << cpu.pc << " a0=0x" << cpu.gpr[4] << " a1=0x" << cpu.gpr[5]
                    << " a2=0x" << cpu.gpr[6] << " a3=0x" << cpu.gpr[7] << " v0=0x" << cpu.gpr[2] << " ra=0x" << cpu.gpr[31]
                    << " sp=0x" << cpu.gpr[29] << " [sp+10]=0x" << memory.read32(cpu.gpr[29] + 0x10u);
                std::cerr << out.str() << std::endl;
            }

            if (g_iopStepLog)
                std::fprintf(stderr, "[iop-step] pc %x i %llu c %llu pl %d bp %d\n", cpu.pc, static_cast<unsigned long long>(totalInstructions),
                             static_cast<unsigned long long>(totalCycles), cpu.pendingLoad, cpu.branchPending);
            // NSUN5: the block cache (core/iop_blocks.h): a run of plain instructions at once, with the same result
            // One block after another while nothing the interpreter tests between two instructions can change: inside
            // the blocks no interrupt is raised or enabled, no DMA starts, nothing stops or yields; the stop is the PC
            // leaving RAM or reaching a sentinel, a branch left pending, or an event due (runBlockAt's limit).
            if (s_blocksOn && !cpu.branchPending && s_tracePcs.empty())
            {
                uint32_t ran = runBlockAt(cpu);
                if (ran)
                {
                    for (;;)
                    {
                        totalInstructions += ran;
                        totalCycles += ran;
                        if (cpu.branchPending || cpu.pc == kThreadReturnSentinel || cpu.pc == kCallReturnSentinel ||
                            physicalAddress(cpu.pc) >= kRamSize)
                            break;
                        ran = runBlockAt(cpu);
                        if (!ran)
                            break;
                    }
                    return !cpu.stopped;
                }
            }

            if (memory.read32(cpu.pc) == 0x03E00008u) // (decode's first test: an import stub starts with JR RA)
            {
                if (const auto import = imports.decode(cpu.pc))
                {
                    const ImportDisposition disposition = dispatchImport(*import, cpu);
                    ++totalInstructions;
                    ++totalCycles;
                    if (disposition == ImportDisposition::JumpToGuest)
                        return true;
                    cpu.pc = cpu.gpr[31];
                    cpu.branchPending = false;
                    return !cpu.stopped;
                }
            }

            // NSUN5: HL_IOP_PROF=1 counts the instructions per address and prints the hottest every 2^28
            static uint32_t *const s_iopHist = std::getenv("HL_IOP_PROF") ? static_cast<uint32_t *>(std::calloc(kRamSize / 4u, 4u)) : nullptr;
            if (s_iopHist)
            {
                ++s_iopHist[(physicalAddress(cpu.pc) & (kRamSize - 1u)) >> 2];
                if ((totalInstructions & ((1ull << 26) - 1u)) == 0u && totalInstructions != 0u)
                {
                    std::vector<std::pair<uint32_t, uint32_t>> top;
                    for (uint32_t i = 0; i < kRamSize / 4u; ++i)
                        if (s_iopHist[i] != 0u)
                            top.emplace_back(s_iopHist[i], i * 4u);
                    std::sort(top.rbegin(), top.rend());
                    static const char *s_histPath = std::getenv("HL_IOP_PROF");
                    if (s_histPath[0] == '/')
                        if (FILE *hf = std::fopen(s_histPath, "a"))
                        {
                            std::fprintf(hf, "# %llu\n", static_cast<unsigned long long>(totalInstructions));
                            for (const auto &[count, addr] : top)
                                std::fprintf(hf, "%x %u\n", addr, count);
                            std::fclose(hf);
                        }
                    std::fprintf(stderr, "[iop-prof] %llu instructions; hottest:", static_cast<unsigned long long>(totalInstructions));
                    for (size_t i = 0; i < top.size() && i < 40u; ++i)
                        std::fprintf(stderr, " %x:%u", top[i].second, top[i].first);
                    std::fprintf(stderr, "\n");
                    std::memset(s_iopHist, 0, kRamSize);
                }
            }
            const bool running = cpuCore.executeInstruction(cpu);
            schedulePendingDma();
            ++totalInstructions;
            ++totalCycles;
            return running;
        }

        uint32_t runCpu(CpuState &cpu, uint32_t instructionBudget)
        {
            CpuState *previous = activeCpu;
            activeCpu = &cpu;
            const uint64_t start = totalInstructions;
            const uint64_t previousBudgetEnd = budgetEnd;
            budgetEnd = start + instructionBudget;
            while (!cpu.stopped && !cpu.yielded && totalInstructions - start < instructionBudget)
            {
                if (!step(cpu))
                    break;
                if (!servicingDmaInterrupts && !pendingDmaInterrupts.empty())
                    servicePendingDmaInterrupts();
                if (!servicingGuestCallbacks && !pendingGuestCallbacks.empty())
                    servicePendingGuestCallbacks();
            }
            activeCpu = previous;
            budgetEnd = previousBudgetEnd;
            return static_cast<uint32_t>(totalInstructions - start);
        }

        uint32_t callFunction(uint32_t address,
                              uint32_t a0,
                              uint32_t a1,
                              uint32_t a2,
                              uint32_t a3,
                              uint32_t gp,
                              uint32_t budget = kMaxCallInstructions)
        {
            struct CallDepthGuard
            {
                uint32_t &depth;
                ~CallDepthGuard() { --depth; }
            };

            const uint32_t depth = callDepth++;
            const CallDepthGuard depthGuard{callDepth};
            CpuState cpu{};
            cpu.pc = address;
            cpu.gpr[4] = a0;
            cpu.gpr[5] = a1;
            cpu.gpr[6] = a2;
            cpu.gpr[7] = a3;
            cpu.gpr[28] = gp;
            if (depth < kCallStackCapacity)
            {
                const uint32_t stackTop = kCallStackLimit - depth * kCallStackSize;
                cpu.gpr[29] = stackTop - 32u;
            }
            else if (activeCpu && activeCpu->gpr[29] > kCallStackBase + kStackGuardBytes)
            {
                // Extremely deep re-entrancy borrows unused space below the
                // suspended caller's live frame. Stack growth remains away
                // from the caller, so its saved registers stay intact.
                cpu.gpr[29] = (activeCpu->gpr[29] - kStackGuardBytes) & ~15u;
            }
            else
            {
                cpu.gpr[29] = kCallStackBase - 32u;
            }
            cpu.gpr[31] = kCallReturnSentinel;
            runCpu(cpu, budget);
            return cpu.gpr[2];
        }

        uint32_t executeGuestFunction(uint32_t address,
                                      uint32_t a0,
                                      uint32_t a1,
                                      uint32_t a2,
                                      uint32_t a3,
                                      uint32_t gp) override
        {
            return callFunction(address, a0, a1, a2, a3, gp);
        }

        uint32_t executeGuestFunctionWithBudget(uint32_t address,
                                                uint32_t a0,
                                                uint32_t a1,
                                                uint32_t a2,
                                                uint32_t a3,
                                                uint32_t gp,
                                                uint32_t instructionBudget) override
        {
            return callFunction(address, a0, a1, a2, a3, gp, instructionBudget);
        }

        // Not that good to use exception handling for control flow but will do for now
        void servicePendingDmaInterrupts()
        {
            if (servicingDmaInterrupts || pendingDmaInterrupts.empty() || totalCycles < nextDmaDue)
                return;

            servicingDmaInterrupts = true;

            std::vector<int> completed;
            for (auto it = pendingDmaInterrupts.begin(); it != pendingDmaInterrupts.end();)
            {
                if (it->second > totalCycles)
                {
                    ++it;
                    continue;
                }
                completed.push_back(it->first);
                it = pendingDmaInterrupts.erase(it);
            }
            nextDmaDue = UINT64_MAX;
            for (const auto &[irq, cycle] : pendingDmaInterrupts)
                nextDmaDue = std::min(nextDmaDue, cycle);
            try
            {
                for (const int irq : completed)
                    (void)intrman.dispatchInterrupt(irq, *this);
            }
            catch (...)
            {
                servicingDmaInterrupts = false;
                throw;
            }
            servicingDmaInterrupts = false;
        }

        void servicePendingGuestCallbacks()
        {
            if (servicingGuestCallbacks || pendingGuestCallbacks.empty())
                return;

            std::vector<ScheduledGuestCallback> callbacks;
            for (auto it = pendingGuestCallbacks.begin(); it != pendingGuestCallbacks.end();)
            {
                if (it->first > totalCycles)
                    break;
                callbacks.push_back(it->second);
                it = pendingGuestCallbacks.erase(it);
            }
            if (callbacks.empty())
                return;

            servicingGuestCallbacks = true;
            try
            {
                for (const ScheduledGuestCallback &callback : callbacks)
                {
                    if (callback.function != 0u)
                    {
                        (void)callFunction(callback.function,
                                           callback.argument,
                                           0u,
                                           0u,
                                           0u,
                                           callback.gp,
                                           100000u);
                    }
                }
            }
            catch (...)
            {
                servicingGuestCallbacks = false;
                throw;
            }
            servicingGuestCallbacks = false;
        }

        void serviceSpu2()
        {
            if (!spu2Attached)
            {
                g_spu2->attach(&totalCycles, memory.ramData());
                spu2Attached = true;
            }
            g_spu2->advance();
            if (const uint32_t irqs = g_spu2->takeIrqs())
            {
                if (irqs & Spu2Hooks::kDma4Done)
                    pendingDmaInterrupts[kSpu2Dma4Irq] = totalCycles;
                if (irqs & Spu2Hooks::kDma7Done)
                    pendingDmaInterrupts[kSpu2Dma7Irq] = totalCycles;
                if (irqs & Spu2Hooks::kSpu2Irq)
                    pendingDmaInterrupts[kSpu2Irq] = totalCycles;
                nextDmaDue = std::min(nextDmaDue, totalCycles);
            }
        }

        void runCycles(uint64_t cycles) noexcept
        {
            try
            {
                const uint64_t target = totalCycles + cycles;
                while (totalCycles < target)
                {
                    if (memory.interruptControl() != 0u) // (CpuSuspendIntr: no interrupt until it ends)
                    {
                        if (g_spu2)
                            serviceSpu2();
                        servicePendingDmaInterrupts();
                        servicePendingGuestCallbacks();
                        timrman.serviceDue(totalCycles, *this);
                    }
                    IopThread *next = kernel.beginNextReady(totalCycles);
                    if (!next)
                    {
                        uint64_t nextWake = kernel.nextWakeCycle(target);
                        for (const auto &[irq, completionCycle] : pendingDmaInterrupts)
                            nextWake = std::min(nextWake, completionCycle);
                        if (!pendingGuestCallbacks.empty())
                            nextWake = std::min(nextWake, pendingGuestCallbacks.begin()->first);
                        nextWake = timrman.nextEventCycle(nextWake);
                        totalCycles = std::max(totalCycles + 1u, std::min(target, nextWake));
                        continue;
                    }
                    const uint64_t before = totalCycles;
                    runCpu(next->cpu, static_cast<uint32_t>(std::min<uint64_t>(kDefaultSlice, target - totalCycles)));
                    kernel.endTimeslice(*next, kThreadReturnSentinel);
                    if (totalCycles == before)
                        ++totalCycles;
                }
            }
            catch (...)
            {
                // Runtime scheduling must never throw through EeScheduler::accountCycles().
            }
        }

        ModuleLoadResult loadImage(std::string path, std::span<const uint8_t> image, const void *arguments, uint32_t argumentSize)
        {
            ModuleLoadResult result{true, -1, -1};
            const IopImageLoadResult loaded = IopModuleLoader::load(image, memory, moduleCursor);
            moduleCursor = loaded.nextModuleCursor;
            if (!loaded)
            {
                if (loaded.error == IopImageLoadError::InvalidElf)
                    log(LogLevel::Error, "[IOP] rejected invalid/non-MIPS IRX ELF");
                else if (loaded.error == IopImageLoadError::ArenaExhausted)
                    log(LogLevel::Error, "[IOP] module arena exhausted");
                return result;
            }
            if (!loaded.relocationsComplete)
                log(LogLevel::Warning, "[IOP] one or more IRX relocations were unsupported");

            Module module;
            module.id = nextModuleId++;
            module.path = std::move(path);
            const size_t slash = module.path.find_last_of("/\\:");
            module.name = slash == std::string::npos ? module.path : module.path.substr(slash + 1u);
            module.base = loaded.base;
            module.size = loaded.size;
            module.entry = loaded.entry;
            module.gp = loaded.gp;

            uint32_t args = 0u;
            if (arguments && argumentSize)
            {
                args = allocate(argumentSize + 1u, 16u);
                if (args)
                {
                    writeRam(args, arguments, argumentSize);
                    write8(args + argumentSize, 0u);
                }
            }
            const uint32_t startResult = callFunction(module.entry, argumentSize, args, 0u, 0u, module.gp);
            if (args)
                freeAllocation(args);
            module.resident = startResult == 0u || startResult == 2u;
            result.moduleId = module.id;
            result.startResult = static_cast<int32_t>(startResult);
            modules[module.id] = std::move(module);

            std::ostringstream out;
            out << "[IOP] loaded IRX id=" << result.moduleId
                << " entry=0x" << std::hex << modules[result.moduleId].entry
                << " base=0x" << modules[result.moduleId].base
                << " start=" << std::dec << result.startResult;
            log(LogLevel::Info, out.str());
            return result;
        }

        ModuleLoadResult loadModule(std::string_view path, const void *arguments, uint32_t argumentSize)
        {
            std::vector<uint8_t> image;
            if (!IopModuleLoader::readWholeHostFile(host, path, image))
            {
                log(LogLevel::Warning, std::string("[IOP] failed to open IRX '") + std::string(path) + "'");
                return {true, -1, -1};
            }
            return loadImage(std::string(path), image, arguments, argumentSize);
        }

        bool readBufferImage(uint32_t guestAddress, std::vector<uint8_t> &image)
        {
            const bool fromIop = isMemoryRangeImpl(guestAddress, 4u) &&
                                 IopModuleLoader::readElf([this](uint32_t a, void *d, size_t n)
                                                          { return isMemoryRangeImpl(a, n) && memory.readRam(a, d, n); },
                                                          guestAddress, image);
            return fromIop || IopModuleLoader::readElfFromGuest(host, guestAddress, image);
        }

        std::string bufferModuleName(uint32_t guestAddress)
        {
            std::vector<uint8_t> image;
            return readBufferImage(guestAddress, image) ? IopModuleLoader::iopModuleName(image) : std::string{};
        }

        ModuleLoadResult loadModuleBuffer(uint32_t guestAddress, const void *arguments, uint32_t argumentSize)
        {
            // The SDK's sceSifLoadModuleBuffer takes an IOP address: the game copies the IRX there with
            // sceSifSetDma (into IOP RAM) first. Read it from IOP RAM; fall back to EE RAM for callers that pass an EE buffer.
            std::vector<uint8_t> image;
            if (!readBufferImage(guestAddress, image))
            {
                std::ostringstream bad;
                bad << "[IOP] no IRX ELF at buffer 0x" << std::hex << guestAddress;
                log(LogLevel::Warning, bad.str());
                return {true, -1, -1};
            }
            std::ostringstream tag;
            tag << "buffer@0x" << std::hex << guestAddress;
            const std::string modName = IopModuleLoader::iopModuleName(image);
            if (!modName.empty())
                tag << ":" << modName;
            return loadImage(tag.str(), image, arguments, argumentSize);
        }

        bool stopModule(int32_t moduleId, int32_t *result)
        {
            auto it = modules.find(moduleId);
            if (it == modules.end())
                return false;
            // A removable IRX normally exposes a stop entry through module metadata. We do not guess it; terminate owned execution and release the image cleanly.
            kernel.terminateThreadsInRange(it->second.base, it->second.size);
            rpc.removeServersInRange(it->second.base, it->second.size);
            imports.eraseRange(it->second.base, it->second.size);
            modules.erase(it);
            kernel.cleanupDeadThreads();
            if (result)
                *result = 0;
            return true;
        }

        IopHost &host;
        IopMemory memory;
        IopSysmem sysmem;
        IopKernel kernel;
        IopCdvd cdvd;
        IopVblank vblank;
        IopRpcBridge rpc;
        IopSysclib sysclib;
        IopStdio stdio;
        IopHeaplib heaplib;
        IopIntrman intrman;
        IopTimrman timrman;
        IopIoman ioman;
        IopCpuCore cpuCore;
        IopImportRegistry imports;
        IopLoadcore loadcore;
        std::map<int, Module> modules;
        std::map<int, uint64_t> pendingDmaInterrupts;
        bool spu2Attached = false;
        static constexpr int kSpu2Dma4Irq = 0x24, kSpu2Dma7Irq = 0x28, kSpu2Irq = 9; // (intrman's numbers: DMA 4, DMA 7, SPU2)
        uint64_t nextDmaDue = UINT64_MAX; // the earliest of them
        std::multimap<uint64_t, ScheduledGuestCallback> pendingGuestCallbacks;
        uint32_t nextModuleId = 1;
        uint32_t moduleCursor = kModuleLoadBase;
        uint64_t totalCycles = 0;
        uint64_t totalInstructions = 0;
        uint64_t eeCycleCarry = 0;
        CpuState *activeCpu = nullptr;
        std::string lastError;
        bool servicingDmaInterrupts = false;
        bool servicingGuestCallbacks = false;
        uint32_t callDepth = 0u;
        GuestCallback secrMcCommandHandler;
        GuestCallback secrMcDevIdHandler;
        GuestCallback checkKelfPathCallback;
    };

    IopEmulator::IopEmulator(IopHost &host)
        : m_impl(std::make_unique<Impl>(host))
    {
    }

    IopEmulator::~IopEmulator() = default;

    void IopEmulator::reset()
    {
        m_impl->reset();
    }

    ModuleLoadResult IopEmulator::loadModule(std::string_view path, const void *arguments, uint32_t argumentSize)
    {
        return m_impl->loadModule(path, arguments, argumentSize);
    }

    std::string IopEmulator::bufferModuleName(uint32_t guestAddress)
    {
        return m_impl->bufferModuleName(guestAddress);
    }

    ModuleLoadResult IopEmulator::loadModuleBuffer(uint32_t guestAddress, const void *arguments, uint32_t argumentSize)
    {
        return m_impl->loadModuleBuffer(guestAddress, arguments, argumentSize);
    }

    bool IopEmulator::stopModule(int32_t moduleId, int32_t *result)
    {
        return m_impl->stopModule(moduleId, result);
    }

    // HL_IOP_STEPLOG=N: every step of the Nth runEeCycles call (pc, instructions, cycles)
    static const uint64_t s_stepLogCall = []
    {
        const char *v = std::getenv("HL_IOP_STEPLOG");
        return v ? std::strtoull(v, nullptr, 10) : 0ull;
    }();

    void IopEmulator::runEeCycles(uint64_t eeCycles) noexcept
    {
        const uint64_t total = m_impl->eeCycleCarry + eeCycles;
        const uint64_t iopCycles = total / 8u;
        m_impl->eeCycleCarry = total % 8u;
        if (iopCycles)
            m_impl->runCycles(iopCycles);
        // NSUN5: HL_IOP_HASH=N prints the IOP's RAM, registers and clock every N calls (the block cache's test)
        static const uint64_t s_hashEvery = []
        {
            const char *v = std::getenv("HL_IOP_HASH");
            return v ? std::strtoull(v, nullptr, 10) : 0ull;
        }();
        static uint64_t s_calls = 0;
        static const uint64_t s_hashFrom = []
        {
            const char *v = std::getenv("HL_IOP_HASH_FROM");
            return v ? std::strtoull(v, nullptr, 10) : 0ull;
        }();
        if (s_hashEvery && (++s_calls % s_hashEvery == 0u || (s_hashFrom && s_calls >= s_hashFrom && s_calls < s_hashFrom + 2000u)))
        {
            uint64_t h = 1469598103934665603ull;
            for (const uint8_t byte : m_impl->memory.ram())
                h = (h ^ byte) * 1099511628211ull;
            std::fprintf(stderr, "[iop-hash] call %llu cycles %llu instructions %llu ram %016llx\n",
                         static_cast<unsigned long long>(s_calls), static_cast<unsigned long long>(m_impl->totalCycles),
                         static_cast<unsigned long long>(m_impl->totalInstructions), static_cast<unsigned long long>(h));
        }
        g_iopStepLog = s_stepLogCall != 0u && s_calls + 1u == s_stepLogCall; // (the next call is the Nth)
    }

    RpcResult IopEmulator::handleRpc(const RpcRequest &request)
    {
        return m_impl->rpc.handleRpc(request, *m_impl);
    }

    bool IopEmulator::hasRpcServer(uint32_t sid) const noexcept
    {
        return m_impl->rpc.hasServer(sid);
    }

    void IopEmulator::onSifTransfer(const SifTransfer &transfer)
    {
        m_impl->rpc.onSifTransfer(transfer);
    }

    uint32_t IopEmulator::allocateMemory(uint32_t size, uint32_t alignment)
    {
        return m_impl->memory.allocate(size, alignment);
    }

    bool IopEmulator::freeMemory(uint32_t address)
    {
        return m_impl->memory.freeAllocation(address);
    }

    bool IopEmulator::readMemory(uint32_t address, void *destination, size_t size) const
    {
        return isMemoryRange(address, size) &&
               m_impl->memory.readRam(address, destination, size);
    }

    bool IopEmulator::writeMemory(uint32_t address, const void *source, size_t size)
    {
        return isMemoryRange(address, size) &&
               m_impl->memory.writeRam(address, source, size);
    }

    bool IopEmulator::zeroMemory(uint32_t address, size_t size)
    {
        return isMemoryRange(address, size) &&
               m_impl->memory.zeroRam(address, size);
    }

    bool IopEmulator::isMemoryRange(uint32_t address, size_t size) const
    {
        const bool physicalSegment = address < IopMemory::RamSize;
        const bool cachedSegment = address >= 0x80000000u && address < 0x80200000u;
        const bool uncachedSegment = address >= 0xA0000000u && address < 0xA0200000u;
        if (!physicalSegment && !cachedSegment && !uncachedSegment)
            return false;
        const uint32_t physical = IopMemory::physicalAddress(address);
        return physical <= IopMemory::RamSize && size <= IopMemory::RamSize - physical;
    }

    uint64_t IopEmulator::cycles() const noexcept
    {
        return m_impl->totalCycles;
    }

    uint64_t IopEmulator::instructions() const noexcept
    {
        return m_impl->totalInstructions;
    }

    uint32_t IopEmulator::loadedModuleCount() const noexcept
    {
        return static_cast<uint32_t>(m_impl->modules.size());
    }

    std::vector<std::string> IopEmulator::threadDump() const
    {
        static const char *const kStates[] = {"dormant", "ready", "running", "sleep", "delay", "sema", "evflag", "suspended", "dead"};
        std::vector<std::string> rows;
        for (const auto &[id, t] : m_impl->kernel.threads())
        {
            std::ostringstream row;
            const auto state = static_cast<size_t>(t.state);
            row << "[IOP] thread " << id << " " << (state < 9 ? kStates[state] : "?") << std::hex << " entry=0x" << t.entry
                << " pc=0x" << t.cpu.pc << " ra=0x" << t.cpu.gpr[31] << " sp=0x" << t.cpu.gpr[29] << " s0=0x" << t.cpu.gpr[16] << " s1=0x" << t.cpu.gpr[17] << " a0=0x" << t.cpu.gpr[4] << " v0=0x" << t.cpu.gpr[2] << std::dec << " wait=" << t.waitId << " prio=" << t.priority;
            rows.push_back(row.str());
        }
        return rows;
    }

    uint32_t IopEmulator::threadCount() const noexcept
    {
        return static_cast<uint32_t>(m_impl->kernel.threadCount());
    }

    uint32_t IopEmulator::rpcServerCount() const noexcept
    {
        return static_cast<uint32_t>(m_impl->rpc.serverCount());
    }

}
