#pragma once
#include "link.h"
#include "lockstep.h"
#include "session.h"
#include <atomic>
#include <cstdint>
#include <functional>
#include <string>
#include <utility>
#include <vector>

struct SessionFile {
    bool host = false;
    std::uint16_t port = 0;
    std::string code, myName, peerName;
    std::vector<std::string> addresses;
    std::int64_t at = 0;
    unsigned delayFrames = 0;
    bool relay = false;
    unsigned version = 0;
    std::string token;
    std::string inputMode;
    bool spectator = false;
    bool broadcastSpec = false;
    bool ranked = false;
};
bool parseSessionFile(const std::string& text, SessionFile& out);
std::string formatSessionFile(const SessionFile& file);

class MatchSession {
public:
    struct Env {
        std::function<void(const std::string&)> log;
        const std::uint8_t* ram = nullptr;
        std::size_t ramSize = 0;
        std::vector<std::pair<std::uint32_t, std::uint32_t>> skip;
        std::function<void()> onMet;
        std::function<void(const std::string& why)> onEnded;
        std::function<void()> onWait;
        std::function<std::uint32_t()> nowMs;
        std::function<void(unsigned)> sleepMs;
        Link::Channel channel;
        bool strictDesync = false;
        unsigned meetTimeoutMs = 90000;
        unsigned silentRunningMs = 30000;
        std::uint32_t localUntil = 0;
        std::function<void(std::uint32_t field, std::uint8_t p1[6], std::uint8_t p2[6])> localPads;
    };
    enum class Phase {Meeting, Running, Ended};

    bool begin(const SessionFile& file, Env env);
    bool active() const {return active_;}
    int padField(const std::uint8_t local[6], std::uint8_t p1[6], std::uint8_t p2[6]);
    Phase phase() const {return phase_;}
    bool running() const {return phase_ == Phase::Running;}
    bool ended() const {return phase_ == Phase::Ended;}
    const std::string& endReason() const {return reason_;}
    const std::string& myName() const {return file_.myName;}
    const std::string& peerName() const {return file_.peerName;}
    bool iAmPlayer1() const {return p1_;}
    unsigned delay() const {return cfg_.delay;}
    std::uint32_t field() const {return field_;}
    std::uint32_t lockField() const {return field_ >= env_.localUntil ? field_ - env_.localUntil : 0u;}
    int roundTripMs() const {return link_.roundTripMs();}
    bool viaRelay() const {return link_.state() == Link::Up && link_.viaRelay();}
    bool wantsRelay() const {return link_.wantsRelay();}
    bool linked() const {return link_.state() == Link::Up;}
    unsigned waits() const {return waits_;}
    unsigned desyncs() const {return desyncs_;}
    std::uint32_t desyncField() const {return lock_.desyncField();}
    void leave(const std::string& why);
    void requestLeave() {leaveRequested_.store(true, std::memory_order_release);}
    Link& link() {return link_;}

    static std::uint64_t digestOf(const std::uint8_t* ram, std::size_t size, const std::vector<std::pair<std::uint32_t, std::uint32_t>>& skip, std::uint32_t field);

private:
    void pump();
    void sendInputs();
    void end(const std::string& why, bool said);
    const char* lineBad() const;
    std::uint32_t now() const {return env_.nowMs ? env_.nowMs() : defaultNow();}
    void sleep(unsigned ms) const;
    static std::uint32_t defaultNow();
    void log(const std::string& text) const {if (env_.log) env_.log(text);}
    void waited();

    SessionFile file_;
    Env env_;
    Link link_;
    SessionControl ctl_;
    Lockstep lock_;
    SessionControl::Config cfg_;
    bool active_ = false, p1_ = false, ctlBegun_ = false, desyncSaid_ = false;
    std::atomic<bool> leaveRequested_{false};
    std::atomic<Phase> phase_{Phase::Meeting};
    std::string reason_;
    std::uint32_t field_ = 0;
    std::uint32_t upSince_ = 0, lastSend_ = 0, lastWaitCall_ = 0, lastField_ = 0;
    unsigned waits_ = 0, desyncs_ = 0, mismatchesSaid_ = 0;
    std::uint32_t mismatchSaidAt_ = 0;
};
