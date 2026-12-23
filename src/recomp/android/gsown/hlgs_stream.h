// hlgs: o stream do jogo (um dump de GS do PCSX2: cabeçalho, depois pacotes Transfer / VSync / ReadFIFO2 / Registers)
// lido de uma ByteSource (o anel de memória em hlgs_ring.h, ou um vetor nos testes) e entregue ao Frontend.
// O formato é o mesmo que hl_gsx.cpp lê hoje, então este leitor substitui o dele sem mexer no produtor (libun5).
#pragma once
#include <cstdint>
#include <functional>
#include <vector>
#include "hlgs_frontend.h"

namespace hlgs
{
    class ByteSource
    {
    public:
        virtual ~ByteSource() = default;
        virtual uint64_t available() = 0;
        virtual void peek(uint64_t skip, void *dst, uint64_t size) = 0;
        virtual void consume(uint64_t size) = 0;
        // Espera até `bytes` disponíveis (no máximo `ms`). true: já tem.
        virtual bool wait(uint64_t bytes, uint32_t ms) = 0;
        virtual bool quit() = 0; // o lado do jogo pediu para parar
    };

    class Stream
    {
    public:
        enum class Result { Idle, Packet, Quit, Error };
        using Readback = std::function<void(const uint8_t *data, uint32_t bytes)>;

        Stream(ByteSource &src, Frontend &fe, Readback readback) : m_src(src), m_fe(fe), m_readback(std::move(readback)) {}

        // Consome o cabeçalho do dump. false: ainda não chegou inteiro (chame de novo).
        // O bloco de estado inicial do GS (freeze do PCSX2) NÃO é interpretado: só os registradores privilegiados.
        bool readHeader();
        Result step(); // um pacote, se houver

        uint64_t packets() const { return m_packets; }

    private:
        ByteSource &m_src;
        Frontend &m_fe;
        Readback m_readback;
        bool m_headerDone = false;
        uint64_t m_packets = 0;
        std::vector<uint8_t> m_buf;
    };
} // namespace hlgs
