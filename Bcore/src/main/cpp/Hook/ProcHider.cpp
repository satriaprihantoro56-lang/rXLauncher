#include "ProcHider.h"
#include <android/log.h>
#include <fcntl.h>
#include <unistd.h>
#include <string.h>
#include <stdarg.h>
#include <errno.h>
#include <stdio.h>
#include <pthread.h>
#include <atomic>
#include <unordered_set>
#include <sys/stat.h>
#include <link.h>
#include <unordered_map>
#include <vector>
#include <string>
#include <dobby.h>
#include <dlfcn.h>

#define TAG "ProcHider"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

namespace ProcHider {

static std::vector<std::string> g_patterns;
static std::unordered_map<int, ProcType> g_procFds;
static std::unordered_map<FILE*, ProcType> g_procFiles;
static std::unordered_map<int, std::string> g_leftover;
static std::string g_fakeName;
static std::string g_fakeCmdline;
static pthread_mutex_t g_lock = PTHREAD_MUTEX_INITIALIZER;
static std::atomic<int> g_procFdCount{0};
static std::atomic<int> g_procFileCount{0};
static std::unordered_set<void*> g_hookedAddrs;

static inline bool isBypassAssetOrSysPath(const char* path) {
    if (!path) return true;
    if (strstr(path, ".apk") || strstr(path, ".obb") ||
        strncmp(path, "/data/app/", 10) == 0 ||
        strncmp(path, "/apex/", 6) == 0 ||
        strncmp(path, "/system/", 8) == 0 ||
        strncmp(path, "/vendor/", 8) == 0 ||
        strncmp(path, "/product/", 9) == 0) {
        return true;
    }
    return false;
}

static int (*orig_openat)(int, const char*, int, ...) = nullptr;
static int (*orig_open)(const char*, int, ...) = nullptr;
static ssize_t (*orig_read)(int, void*, size_t) = nullptr;
static int (*orig_close)(int) = nullptr;
static int (*orig_stat)(const char*, struct stat*) = nullptr;
static int (*orig_lstat)(const char*, struct stat*) = nullptr;
static int (*orig_access)(const char*, int) = nullptr;
static FILE* (*orig_fopen)(const char*, const char*) = nullptr;
static FILE* (*orig_fopen64)(const char*, const char*) = nullptr;
static char* (*orig_fgets)(char*, int, FILE*) = nullptr;
static int (*orig_fclose)(FILE*) = nullptr;
static int (*orig_dl_iterate_phdr)(int (*)(struct dl_phdr_info*, size_t, void*), void*) = nullptr;

void addHiddenPattern(const std::string& pattern) {
    pthread_mutex_lock(&g_lock);
    g_patterns.push_back(pattern);
    pthread_mutex_unlock(&g_lock);
}

void setFakeProcessName(const std::string& name) {
    pthread_mutex_lock(&g_lock);
    g_fakeName = name;
    pthread_mutex_unlock(&g_lock);
}

void setFakeCmdline(const std::string& name) {
    pthread_mutex_lock(&g_lock);
    g_fakeCmdline = name;
    pthread_mutex_unlock(&g_lock);
}

void markAsProcFd(int fd, ProcType type) {
    if (fd < 0) return;
    pthread_mutex_lock(&g_lock);
    auto r = g_procFds.emplace(fd, type);
    if (r.second) {
        g_procFdCount.fetch_add(1, std::memory_order_release);
    } else {
        r.first->second = type;
    }
    pthread_mutex_unlock(&g_lock);
}

bool getProcType(int fd, ProcType& out) {
    if (g_procFdCount.load(std::memory_order_acquire) == 0) return false;
    pthread_mutex_lock(&g_lock);
    auto it = g_procFds.find(fd);
    bool found = it != g_procFds.end();
    if (found) out = it->second;
    pthread_mutex_unlock(&g_lock);
    return found;
}

void markAsProcFile(FILE* f, ProcType type) {
    if (!f) return;
    pthread_mutex_lock(&g_lock);
    auto r = g_procFiles.emplace(f, type);
    if (r.second) {
        g_procFileCount.fetch_add(1, std::memory_order_release);
    } else {
        r.first->second = type;
    }
    pthread_mutex_unlock(&g_lock);
}

bool getProcFileType(FILE* f, ProcType& out) {
    if (g_procFileCount.load(std::memory_order_acquire) == 0) return false;
    pthread_mutex_lock(&g_lock);
    auto it = g_procFiles.find(f);
    bool found = it != g_procFiles.end();
    if (found) out = it->second;
    pthread_mutex_unlock(&g_lock);
    return found;
}

void clearFdState(int fd) {
    if (g_procFdCount.load(std::memory_order_acquire) == 0) return;
    pthread_mutex_lock(&g_lock);
    if (g_procFds.erase(fd) > 0) {
        g_procFdCount.fetch_sub(1, std::memory_order_release);
    }
    g_leftover.erase(fd);
    pthread_mutex_unlock(&g_lock);
}

void clearFileState(FILE* f) {
    if (g_procFileCount.load(std::memory_order_acquire) == 0) return;
    pthread_mutex_lock(&g_lock);
    if (g_procFiles.erase(f) > 0) {
        g_procFileCount.fetch_sub(1, std::memory_order_release);
    }
    pthread_mutex_unlock(&g_lock);
}

static bool shouldHideLine(const char* line, size_t len) {
    pthread_mutex_lock(&g_lock);
    for (const auto& p : g_patterns) {
        if (memmem(line, len, p.data(), p.size()) != nullptr) {
            pthread_mutex_unlock(&g_lock);
            return true;
        }
    }
    pthread_mutex_unlock(&g_lock);
    return false;
}

static bool pathMatchesPattern(const char* pathname) {
    if (!pathname) return false;
    pthread_mutex_lock(&g_lock);
    for (const auto& p : g_patterns) {
        if (strstr(pathname, p.c_str())) {
            pthread_mutex_unlock(&g_lock);
            return true;
        }
    }
    pthread_mutex_unlock(&g_lock);
    return false;
}

static bool isProcPath(const char* pathname) {
    if (!pathname) return false;
    if (strncmp(pathname, "/proc/", 6) != 0) return false;
    return strstr(pathname, "/maps") ||
           strstr(pathname, "/status") ||
           strstr(pathname, "/cmdline");
}

static ProcType detectType(const char* pathname) {
    if (!pathname) return ProcType::MAPS;
    if (strstr(pathname, "/maps")) return ProcType::MAPS;
    if (strstr(pathname, "/status")) return ProcType::STATUS;
    if (strstr(pathname, "/cmdline")) return ProcType::CMDLINE;
    return ProcType::MAPS;
}

size_t filterMapsBuffer(char* buf, size_t len) {
    if (!buf || len == 0) return len;

    std::string out;
    out.reserve(len);

    const char* p = buf;
    const char* end = buf + len;

    while (p < end) {
        const char* nl = (const char*)memchr(p, '\n', end - p);
        size_t lineLen = nl ? (size_t)(nl - p + 1) : (size_t)(end - p);

        if (!shouldHideLine(p, lineLen)) {
            out.append(p, lineLen);
        }
        p += lineLen;
    }

    size_t outLen = out.size();
    if (outLen > 0) memcpy(buf, out.data(), outLen);
    return outLen;
}

size_t filterStatusBuffer(char* buf, size_t len) {
    if (!buf || len == 0) return len;

    std::string out;
    out.reserve(len);

    const char* p = buf;
    const char* end = buf + len;

    pthread_mutex_lock(&g_lock);
    std::string fakeName = g_fakeName;
    pthread_mutex_unlock(&g_lock);

    while (p < end) {
        const char* nl = (const char*)memchr(p, '\n', end - p);
        size_t lineLen = nl ? (size_t)(nl - p + 1) : (size_t)(end - p);
        std::string line(p, lineLen);

        if (line.rfind("TracerPid:", 0) == 0) {
            line = "TracerPid:\t0\n";
        } else if (!fakeName.empty() && line.rfind("Name:", 0) == 0) {
            line = "Name:\t" + fakeName + "\n";
        }

        out.append(line);
        p += lineLen;
    }

    size_t outLen = out.size();
    if (outLen > 0) memcpy(buf, out.data(), outLen);
    return outLen;
}

size_t filterCmdlineBuffer(char* buf, size_t len) {
    if (!buf || len == 0) return len;

    pthread_mutex_lock(&g_lock);
    std::string fake = g_fakeCmdline;
    pthread_mutex_unlock(&g_lock);

    if (fake.empty()) return len;

    size_t fakeLen = fake.size();
    if (fakeLen + 1 > len) fakeLen = len - 1;

    memcpy(buf, fake.data(), fakeLen);
    buf[fakeLen] = '\0';
    if (fakeLen + 1 < len) {
        memset(buf + fakeLen + 1, 0, len - fakeLen - 1);
    }
    return len;
}

static int hooked_openat(int dirfd, const char* pathname, int flags, ...) {
    mode_t mode = 0;
    if (flags & O_CREAT) {
        va_list args;
        va_start(args, flags);
        mode = va_arg(args, mode_t);
        va_end(args);
    }
    int fd = orig_openat(dirfd, pathname, flags, mode);

    if (fd >= 0 && isProcPath(pathname)) {
        markAsProcFd(fd, detectType(pathname));
    }
    return fd;
}

static int hooked_open(const char* pathname, int flags, ...) {
    mode_t mode = 0;
    if (flags & O_CREAT) {
        va_list args;
        va_start(args, flags);
        mode = va_arg(args, mode_t);
        va_end(args);
    }
    int fd = orig_open(pathname, flags, mode);

    if (fd >= 0 && isProcPath(pathname)) {
        markAsProcFd(fd, detectType(pathname));
    }
    return fd;
}

static int hooked_close(int fd) {
    clearFdState(fd);
    return orig_close(fd);
}

static ssize_t hooked_read(int fd, void* buf, size_t count) {
    ssize_t n = orig_read(fd, buf, count);
    if (n <= 0) return n;

    ProcType t;
    if (!getProcType(fd, t)) return n;

    if (t == ProcType::MAPS) {
        pthread_mutex_lock(&g_lock);
        auto it = g_leftover.find(fd);
        std::string leftover;
        if (it != g_leftover.end()) {
            leftover = it->second;
            it->second.clear();
        }
        pthread_mutex_unlock(&g_lock);

        std::string combined;
        if (!leftover.empty()) {
            combined.reserve(leftover.size() + (size_t)n);
            combined.append(leftover);
            combined.append((char*)buf, (size_t)n);
        } else {
            combined.assign((char*)buf, (size_t)n);
        }

        int maxIterations = 64;
        while (maxIterations-- > 0) {
            size_t lastNl = combined.rfind('\n');
            if (lastNl != std::string::npos) {
                std::string complete = combined.substr(0, lastNl + 1);
                std::string rest = combined.substr(lastNl + 1);

                pthread_mutex_lock(&g_lock);
                g_leftover[fd] = rest;
                pthread_mutex_unlock(&g_lock);

                std::vector<char> tmp(complete.begin(), complete.end());
                size_t filtered = filterMapsBuffer(tmp.data(), tmp.size());
                if (filtered > count) filtered = count;
                memcpy(buf, tmp.data(), filtered);
                return (ssize_t)filtered;
            }

            char tmpbuf[4096];
            ssize_t n2 = orig_read(fd, tmpbuf, sizeof(tmpbuf));
            if (n2 <= 0) {
                pthread_mutex_lock(&g_lock);
                g_leftover[fd].clear();
                pthread_mutex_unlock(&g_lock);

                std::vector<char> tmp(combined.begin(), combined.end());
                size_t filtered = filterMapsBuffer(tmp.data(), tmp.size());
                if (filtered > count) filtered = count;
                memcpy(buf, tmp.data(), filtered);
                return (ssize_t)filtered;
            }
            combined.append(tmpbuf, (size_t)n2);
        }

        std::vector<char> tmp(combined.begin(), combined.end());
        size_t filtered = filterMapsBuffer(tmp.data(), tmp.size());
        if (filtered > count) filtered = count;
        memcpy(buf, tmp.data(), filtered);
        return (ssize_t)filtered;
    }

    if (t == ProcType::STATUS) {
        return (ssize_t)filterStatusBuffer((char*)buf, (size_t)n);
    }

    if (t == ProcType::CMDLINE) {
        return (ssize_t)filterCmdlineBuffer((char*)buf, (size_t)n);
    }

    return n;
}

static int hooked_stat(const char* pathname, struct stat* st) {
    if (isBypassAssetOrSysPath(pathname)) return orig_stat(pathname, st);
    if (pathMatchesPattern(pathname)) {
        errno = ENOENT;
        return -1;
    }
    return orig_stat(pathname, st);
}

static int hooked_lstat(const char* pathname, struct stat* st) {
    if (isBypassAssetOrSysPath(pathname)) return orig_lstat(pathname, st);
    if (pathMatchesPattern(pathname)) {
        errno = ENOENT;
        return -1;
    }
    return orig_lstat(pathname, st);
}

static int hooked_access(const char* pathname, int mode) {
    if (isBypassAssetOrSysPath(pathname)) return orig_access(pathname, mode);
    if (pathMatchesPattern(pathname)) {
        errno = ENOENT;
        return -1;
    }
    return orig_access(pathname, mode);
}

static FILE* hooked_fopen(const char* path, const char* mode) {
    FILE* f = orig_fopen(path, mode);
    if (f && isProcPath(path)) {
        markAsProcFile(f, detectType(path));
    }
    return f;
}

static FILE* hooked_fopen64(const char* path, const char* mode) {
    FILE* f = orig_fopen64(path, mode);
    if (f && isProcPath(path)) {
        markAsProcFile(f, detectType(path));
    }
    return f;
}

static int hooked_fclose(FILE* f) {
    clearFileState(f);
    return orig_fclose(f);
}

static char* hooked_fgets(char* s, int size, FILE* stream) {
    ProcType t;
    if (!getProcFileType(stream, t)) {
        return orig_fgets(s, size, stream);
    }

    if (t == ProcType::STATUS) {
        while (true) {
            char* r = orig_fgets(s, size, stream);
            if (!r) return nullptr;

            size_t len = strlen(s);
            std::string line(s, len);

            if (line.rfind("TracerPid:", 0) == 0) {
                snprintf(s, size, "TracerPid:\t0\n");
                return s;
            }

            pthread_mutex_lock(&g_lock);
            std::string fakeName = g_fakeName;
            pthread_mutex_unlock(&g_lock);

            if (!fakeName.empty() && line.rfind("Name:", 0) == 0) {
                snprintf(s, size, "Name:\t%s\n", fakeName.c_str());
                return s;
            }

            return s;
        }
    }

    if (t == ProcType::CMDLINE) {
        char* r = orig_fgets(s, size, stream);
        if (!r) return nullptr;

        pthread_mutex_lock(&g_lock);
        std::string fake = g_fakeCmdline;
        pthread_mutex_unlock(&g_lock);

        if (!fake.empty()) {
            snprintf(s, size, "%s\n", fake.c_str());
        }
        return s;
    }

    while (true) {
        char* r = orig_fgets(s, size, stream);
        if (!r) return nullptr;

        size_t len = strlen(s);
        if (shouldHideLine(s, len)) {
            continue;
        }
        return s;
    }
}

struct DlCtx {
    int (*callback)(struct dl_phdr_info*, size_t, void*);
    void* data;
};

static int dlWrapper(struct dl_phdr_info* info, size_t size, void* data) {
    DlCtx* ctx = (DlCtx*)data;
    if (info && info->dlpi_name && info->dlpi_name[0]) {
        size_t len = strlen(info->dlpi_name);
        if (shouldHideLine(info->dlpi_name, len)) {
            return 0;
        }
    }
    return ctx->callback(info, size, ctx->data);
}

static int hooked_dl_iterate_phdr(int (*callback)(struct dl_phdr_info*, size_t, void*), void* data) {
    if (!callback) return orig_dl_iterate_phdr(callback, data);
    DlCtx ctx{callback, data};
    return orig_dl_iterate_phdr(dlWrapper, &ctx);
}

static void hookSym(const char* name, void* replacement, void** orig) {
    void* addr = dlsym(RTLD_DEFAULT, name);
    if (!addr) {
        LOGE("symbol not found, skip hook: %s", name);
        return;
    }
    if (g_hookedAddrs.count(addr)) {
        return;
    }
    g_hookedAddrs.insert(addr);
    DobbyHook(addr, replacement, orig);
}

void init() {
    hookSym("openat",   (void*)hooked_openat,   (void**)&orig_openat);
    hookSym("open",     (void*)hooked_open,     (void**)&orig_open);
    hookSym("read",     (void*)hooked_read,     (void**)&orig_read);
    hookSym("close",    (void*)hooked_close,    (void**)&orig_close);
    hookSym("stat",     (void*)hooked_stat,     (void**)&orig_stat);
    hookSym("lstat",    (void*)hooked_lstat,    (void**)&orig_lstat);
    hookSym("access",   (void*)hooked_access,   (void**)&orig_access);
    hookSym("fopen",    (void*)hooked_fopen,    (void**)&orig_fopen);
    hookSym("fopen64",  (void*)hooked_fopen64,  (void**)&orig_fopen64);
    hookSym("fgets",    (void*)hooked_fgets,    (void**)&orig_fgets);
    hookSym("fclose",   (void*)hooked_fclose,   (void**)&orig_fclose);
    hookSym("dl_iterate_phdr", (void*)hooked_dl_iterate_phdr, (void**)&orig_dl_iterate_phdr);

    LOGI("ProcHider initialized");
}

}