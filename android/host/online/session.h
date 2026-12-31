#pragma once
#include <cstddef>
#include <cstdint>
#include "net_version.h"

class SessionControl {
public:
    enum Type : std::uint8_t {tConfig = 6, tConfigAck = 7, tArrived = 8};
    static constexpr std::uint32_t version = HL_NET_VERSION;
    struct Config {std::uint8_t delay = 3; bool hostIsP1 = true; std::uint32_t seed = 0;};

    void begin(bool host, const Config& offer);
    bool begun() const {return begun_;}
    bool isHost() const {return host_;}

    bool configKnown() const {return host_ ? acked_ : haveConfig_;}
    const Config& config() const {return cfg_;}
    bool versionBad() const {return versionBad_;}

    void setArrived(std::uint32_t field);
    bool met() const {return configKnown() && arrived_ && peerArrived_;}
    std::uint32_t myField() const {return myField_;}
    std::uint32_t peerField() const {return peerField_;}
    bool fieldsDiffer() const {return met() && peerField_ && myField_ != peerField_;}
    void peerIsRunning() {if (arrived_) peerArrived_ = true; if (host_) acked_ = true;}

    int next(std::uint32_t nowMs, std::uint8_t& type, std::uint8_t* out, std::size_t cap);
    bool onMessage(std::uint8_t type, const std::uint8_t* payload, std::size_t size);

private:
    static constexpr std::uint32_t every = 100;
    static std::uint32_t sum(const std::uint8_t* p, std::size_t n);
    bool begun_ = false, host_ = false, acked_ = false, haveConfig_ = false, versionBad_ = false;
    bool arrived_ = false, peerArrived_ = false, ackDue_ = false, replyDue_ = false;
    Config cfg_;
    std::uint32_t myField_ = 0, peerField_ = 0, lastConfig_ = 0, lastArrived_ = 0;
    bool sentConfig_ = false, sentArrived_ = false;
};
