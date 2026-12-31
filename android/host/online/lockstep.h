#pragma once
#include <string>
#include <array>
#include <cstddef>
#include <cstdint>

class Lockstep {
public:
    std::string stateText() const {
        return "remote next " + std::to_string(remoteNext_) + ", floor " + std::to_string(floor_) + ", pushed to " + std::to_string(pushedEnd_) +
               ", they hold to " + std::to_string(ackFromPeer_) + ", refused " + std::to_string(refused_);
    }
    using Sample = std::array<std::uint8_t, 6>;
    struct Pair {Sample p1, p2;};
    static constexpr std::size_t max_samples = 64;
    static constexpr std::size_t digest_every = 32;
    static constexpr std::uint32_t none = 0xFFFFFFFFu;
    static Sample neutralSample() {return Sample{0, 0, 0x80, 0x80, 0x80, 0x80};}
    static constexpr std::uint8_t messageType = 9;
    static constexpr unsigned min_delay = 2, max_delay = 8;

    static unsigned delayFor(int rttMs) {
        if (rttMs < 0) return 4;
        const unsigned oneWay = unsigned((rttMs / 2 + 19) / 20);
        return oneWay + 1 < min_delay ? min_delay : oneWay + 1 > max_delay ? max_delay : oneWay + 1;
    }
    void begin(int role, unsigned delay);
    bool active() const {return active_;}
    int role() const {return role_;}
    unsigned delay() const {return delay_;}

    void pushLocal(std::uint32_t field, const Sample& sample);
    bool ready(std::uint32_t field) const;
    Pair pair(std::uint32_t field) const;
    void done(std::uint32_t field);

    std::size_t makePacket(std::uint8_t* out, std::size_t cap, std::uint32_t at);
    bool receive(const std::uint8_t* in, std::size_t size);

    void noteDigest(std::uint32_t field, std::uint64_t value);
    bool desync() const {return desync_;}
    std::uint32_t desyncField() const {return desyncField_;}
    unsigned compared() const {return compared_;}
    unsigned mismatches() const {return mismatches_;}
    std::uint32_t lastMismatch() const {return lastMismatch_;}

    std::int32_t peerAhead() const {return peerAhead_;}
    std::int32_t myAhead() const {return myAhead_;}
    std::uint32_t nextFromPeer() const {return remoteNext_;}
    std::uint32_t unacked() const;

private:
    static constexpr std::size_t ring = 1024;
    static constexpr std::size_t head = 32;
    static constexpr std::uint16_t mark = 0x4C35;
    struct Slot {Sample s{}; bool have = false;};
    Slot local_[ring], remote_[ring];
    struct Note {std::uint32_t field = none; std::uint64_t value = 0;};
    Note mine_[16], theirs_[16];

    bool active_ = false;
    int role_ = 0;
    unsigned delay_ = 0;
    std::uint32_t pushedEnd_ = 0;
    std::uint32_t remoteNext_ = 0;
    std::uint32_t ackFromPeer_ = 0;
    std::uint32_t refused_ = 0;
    std::uint32_t floor_ = 0;
    std::uint32_t localFloor_ = 0;
    std::int32_t peerAhead_ = 0;
    std::int32_t myAhead_ = 0;
    std::uint32_t latestDigest_ = none;
    bool desync_ = false;
    std::uint32_t desyncField_ = none;
    unsigned compared_ = 0;
    unsigned mismatches_ = 0;
    std::uint32_t lastMismatch_ = none;
    std::uint32_t lastCompared_ = none;

    Slot& L(std::uint32_t f) {return local_[f % ring];}
    Slot& R(std::uint32_t f) {return remote_[f % ring];}
    const Slot& R(std::uint32_t f) const {return remote_[f % ring];}
    void advanceRemote();
    void trimLocal();
    static std::uint32_t check(const std::uint8_t* packet, std::size_t size);
    void compare(std::uint32_t field, std::uint64_t value);
};
