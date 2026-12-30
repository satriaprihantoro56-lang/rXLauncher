#pragma once
#include <cstdint>
#include <cstdio>
#include "hlgs_frontend.h"
#include "hlgs_null_backend.h"

namespace hlgs
{
    class Tap
    {
    public:
        explicit Tap(std::FILE *out, uint32_t every = 250);
        void header(const uint8_t *regs8192);
        void registers(const uint8_t *regs8192);
        void transfer(uint8_t path, const uint8_t *data, uint32_t size, bool sceneOn);
        void readFifo();
        void vsync(uint8_t field, bool sceneOn);
        const Stats &stats() const { return m_fe.stats(); }
        uint64_t vsyncs() const { return m_v; }

    private:
        std::FILE *m_out;
        uint32_t m_every;
        SurveyBackend m_be;
        Frontend m_fe;
        hl_survey::Survey m_off;
        bool m_sceneOn = false;
        uint64_t m_v = 0;
        uint64_t m_unknownReported[2] = {};
    };

    namespace tap
    {
        bool enabled();
        void header(const uint8_t *regs8192);
        void registers(const uint8_t *regs8192);
        void transfer(uint8_t path, const uint8_t *data, uint32_t size, bool sceneOn);
        void readFifo();
        void vsync(uint8_t field, bool sceneOn);
    }
}
