#pragma once
#include <cstdint>
#include <deque>
#include <functional>
#include <string>
#include <vector>
#include "stun.h"

class Link {
public:
    std::uint32_t packetsIn() const {return got_;}
    std::uint32_t packetsOut() const {return sent_;}
    std::uint32_t sendsFailed() const {return sendFailed_;}
    int lastSendErrno() const {return lastSendErrno_;}
    enum State {Closed, Open, Linking, Up, Failed};

    struct Channel {
        std::function<bool(const std::uint8_t*, std::size_t)> send;
        std::function<std::size_t(std::uint8_t*, std::size_t)> receive;
    };

    ~Link();
    bool open(std::uint16_t wanted = 0);
    void close();
    std::vector<std::string> localAddresses() const;
    bool symmetricRouter() const {return stun_.symmetric();}
    void setChannel(Channel channel) {channel_ = std::move(channel);}
    void setRelayAfterMs(std::uint32_t ms) {relayAfter_ = ms;}
    void start(const std::string& code, const std::vector<std::string>& addresses, const std::string& token = "");
    void poll();
    State state() const {return state_;}
    int roundTripMs() const {return rtt_;}
    bool peerAddress(std::string& out) const;
    bool peerLeft() const {return peerLeft_;}
    int silentMs() const;
    void sayBye();
    bool viaRelay() const {return remote_.relayed;}
    bool wantsRelay() const {return relayNoted_ || (state_ == Up && remote_.relayed);}
    struct Message {std::uint8_t type = 0; std::vector<std::uint8_t> payload;};
    static constexpr std::uint8_t first_message_type = 6;
    static constexpr std::size_t max_payload = 1200;
    bool sendMessage(std::uint8_t type, const std::uint8_t* payload, std::size_t size);
    bool popMessage(Message& out);
    std::uint16_t port() const {return port_;}
    void setGiveUpMs(std::uint32_t ms) {giveUp_ = ms;}
    void setTestLoss(int percent) {testLoss_ = percent;}
    void setTestNoDirect(bool on) {testNoDirect_ = on;}
    std::vector<std::string> takeNotes() {auto out = std::move(notes_); notes_.clear(); return out;}

private:
    struct Candidate {std::uint32_t ip = 0; std::uint16_t port = 0; bool relayed = false;};
    void send(std::uint8_t type, std::uint32_t number, std::uint32_t echo, const Candidate& to, const std::uint8_t* payload = nullptr, std::size_t size = 0);
    void take(const std::uint8_t* p, std::size_t got, const Candidate& source, std::uint32_t t);
    static std::uint32_t now();

    void note(const std::string& text) {if (notes_.size() < 64) notes_.push_back(text);}
    static std::string text(const Candidate& c);

    int socket_ = -1;
    std::vector<std::string> notes_;
    std::deque<Message> inbox_;
    Channel channel_;
    std::uint32_t relayAfter_ = 3000;
    bool relayNoted_ = false;
    int testLoss_ = 0;
    bool testNoDirect_ = false;
    std::uint32_t giveUp_ = 15000;
    std::uint32_t lossState_ = 2463534242u;
    std::uint32_t sent_ = 0, got_ = 0, foreign_ = 0, lastNote_ = 0, sendFailed_ = 0;
    int lastSendErrno_ = 0;
    Candidate lastForeign_;
    State state_ = Closed;
    std::uint16_t port_ = 0;
    std::uint32_t session_ = 0, number_ = 0, started_ = 0, lastHello_ = 0, lastPing_ = 0;
    std::vector<std::string> local_;
    std::vector<Candidate> candidates_;
    Candidate remote_;
    int rtt_ = -1;
    bool peerLeft_ = false;
    std::uint32_t heard_ = 0;
    Stun stun_;
    std::uint32_t openedAt_ = 0;
};
