#pragma once
#include <atomic>
#include <cstdint>
#include <memory>
#include <string>
#include <vector>

class Stun {
public:
    void begin();
    void reset();
    void poll(int socket);
    bool handle(const std::uint8_t* packet, int size, std::uint32_t fromIp, std::uint16_t fromPort);
    bool finished() const;
    std::vector<std::string> mapped() const;
    bool symmetric() const;

private:
    struct Server {
        std::string host, port;
        std::atomic<bool> ready{false};
        std::uint32_t ip = 0;
        std::uint16_t portNet = 0;
        std::uint8_t transaction[12] = {};
        bool answered = false;
        std::uint32_t mappedIp = 0;
        std::uint16_t mappedPort = 0;
    };
    std::vector<std::shared_ptr<Server>> servers_;
    bool began_ = false;
    int rounds_ = 0;
    std::uint32_t lastAsk_ = 0;
};
