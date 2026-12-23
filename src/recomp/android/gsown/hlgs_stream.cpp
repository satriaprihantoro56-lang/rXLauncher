#include "hlgs_stream.h"

#include <cstdio>

namespace hlgs
{
    namespace
    {
        constexpr uint8_t kTransfer = 0, kVSync = 1, kReadFifo2 = 2, kRegisters = 3;
        constexpr uint64_t kPrivRegs = 8192;
    } // namespace

    bool Stream::readHeader()
    {
        if (m_headerDone)
            return true;
        if (!m_src.wait(8, 10))
            return false;
        uint32_t crc = 0, hsize = 0;
        m_src.peek(0, &crc, 4);
        m_src.peek(4, &hsize, 4);
        uint64_t stateSize = hsize, headerBytes = 0;
        if (crc == 0xFFFFFFFFu)
        {
            headerBytes = hsize;
            if (headerBytes < 8) { std::fprintf(stderr, "hlgs: cabecalho do dump invalido\n"); return false; }
            if (!m_src.wait(8 + headerBytes, 10))
                return false;
            uint32_t dumpState = 0;
            m_src.peek(8 + 4, &dumpState, 4);
            stateSize = dumpState;
        }
        const uint64_t total = 8 + headerBytes + stateSize + kPrivRegs;
        if (!m_src.wait(total, 10))
            return false;
        std::vector<uint8_t> regs(kPrivRegs);
        m_src.peek(total - kPrivRegs, regs.data(), kPrivRegs);
        m_fe.privRegs(regs.data());
        m_src.consume(total);
        m_headerDone = true;
        return true;
    }

    Stream::Result Stream::step()
    {
        if (m_src.quit())
            return Result::Quit;
        if (m_src.available() < 1 && !m_src.wait(1, 10))
            return Result::Idle;
        uint8_t type = 0;
        m_src.peek(0, &type, 1);
        switch (type)
        {
        case kTransfer:
        {
            if (!m_src.wait(6, 10))
                return Result::Idle;
            uint8_t path = 0;
            uint32_t len = 0;
            m_src.peek(1, &path, 1);
            m_src.peek(2, &len, 4);
            if (!m_src.wait(6ull + len, 10))
                return Result::Idle;
            m_buf.resize(len);
            m_src.peek(6, m_buf.data(), len);
            m_src.consume(6ull + len);
            m_fe.path(path, m_buf.data(), len);
            break;
        }
        case kVSync:
        {
            if (!m_src.wait(2, 10))
                return Result::Idle;
            uint8_t field = 0;
            m_src.peek(1, &field, 1);
            m_src.consume(2);
            m_fe.vsync(field);
            break;
        }
        case kReadFifo2:
        {
            if (!m_src.wait(5, 10))
                return Result::Idle;
            uint32_t qwords = 0;
            m_src.peek(1, &qwords, 4);
            m_src.consume(5);
            m_buf.assign(static_cast<size_t>(qwords) * 16u, 0);
            const uint32_t bytes = m_fe.readFifo(qwords, m_buf.data());
            if (m_readback)
                m_readback(m_buf.data(), bytes);
            break;
        }
        case kRegisters:
        {
            if (!m_src.wait(1 + kPrivRegs, 10))
                return Result::Idle;
            m_buf.resize(kPrivRegs);
            m_src.peek(1, m_buf.data(), kPrivRegs);
            m_src.consume(1 + kPrivRegs);
            m_fe.privRegs(m_buf.data());
            break;
        }
        default:
        {
            static int s_unkLogged = 0;
            if (s_unkLogged < 20)
            {
                ++s_unkLogged;
                std::fprintf(stderr, "hlgs: pacote desconhecido 0x%02X no stream do GS (packets=%llu)\n",
                             type, static_cast<unsigned long long>(m_packets));
            }
            return Result::Error;
        }
        }
        ++m_packets;
        return Result::Packet;
    }
} // namespace hlgs
