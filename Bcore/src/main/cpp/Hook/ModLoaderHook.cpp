#include "ModLoaderHook.h"
#include "../Log.h"
#include <algorithm>
#include <cerrno>
#include <cstring>
#include <dirent.h>
#include <dlfcn.h>
#include <fcntl.h>
#include <string>
#include <sys/stat.h>
#include <unistd.h>
#include <vector>

static bool g_modsLoaded = false;

static std::string getProcessPackageName() {
    int fd = open("/proc/self/cmdline", O_RDONLY);
    if (fd < 0) return "";
    char buf[256] = {0};
    ssize_t n = read(fd, buf, sizeof(buf) - 1);
    close(fd);
    if (n <= 0) return "";

    std::string proc(buf);
    size_t colon = proc.find(':');
    if (colon != std::string::npos) {
        proc = proc.substr(0, colon);
    }
    return proc;
}

static bool endsWithSo(const std::string &name) {
    return name.size() > 3 && name.compare(name.size() - 3, 3, ".so") == 0;
}

static bool ensureDir(const std::string &path) {
    struct stat st{};
    if (stat(path.c_str(), &st) == 0 && S_ISDIR(st.st_mode)) {
        return true;
    }
    return mkdir(path.c_str(), 0755) == 0 || errno == EEXIST;
}

static bool copyFileExecutable(const std::string &src, const std::string &dst) {
    int inFd = open(src.c_str(), O_RDONLY);
    if (inFd < 0) {
        ALOGE("ModLoaderHook: Gagal buka %s (%s)", src.c_str(), strerror(errno));
        return false;
    }

    unlink(dst.c_str());
    int outFd = open(dst.c_str(), O_WRONLY | O_CREAT | O_TRUNC, 0755);
    if (outFd < 0) {
        ALOGE("ModLoaderHook: Gagal buat %s (%s)", dst.c_str(), strerror(errno));
        close(inFd);
        return false;
    }

    char buf[16384];
    ssize_t r;
    bool ok = true;
    while ((r = read(inFd, buf, sizeof(buf))) > 0) {
        ssize_t off = 0;
        while (off < r) {
            ssize_t w = write(outFd, buf + off, r - off);
            if (w <= 0) {
                ok = false;
                break;
            }
            off += w;
        }
        if (!ok) break;
    }
    if (r < 0) ok = false;

    close(inFd);
    close(outFd);
    if (ok) {
        chmod(dst.c_str(), 0755);
    }
    return ok;
}

static void loadSingleSo(const std::string &path, JavaVM *vm) {
    void *handle = dlopen(path.c_str(), RTLD_NOW | RTLD_GLOBAL);
    if (!handle) {
        ALOGE("ModLoaderHook: dlopen gagal untuk %s -> %s", path.c_str(), dlerror());
        return;
    }
    ALOGD("ModLoaderHook: Loaded %s", path.c_str());

    if (vm != nullptr) {
        using JniOnLoadFn = jint (*)(JavaVM *, void *);
        auto onLoad = reinterpret_cast<JniOnLoadFn>(dlsym(handle, "JNI_OnLoad"));
        if (onLoad) {
            jint ver = onLoad(vm, nullptr);
            ALOGD("ModLoaderHook: JNI_OnLoad(%s) -> 0x%x", path.c_str(), ver);
        }
    }
}

void ModLoaderHook::init(JavaVM *vm) {
    if (g_modsLoaded) return;
    g_modsLoaded = true;

    std::string pkg = getProcessPackageName();
    if (pkg.empty()) {
        ALOGD("ModLoaderHook: Gagal mendeteksi package name");
        return;
    }

    // Cek direktori /sdcard/rXLauncher/data/<pkg>/mods (fallback /storage/emulated/0/...)
    std::string modsDir = "/sdcard/rXLauncher/data/" + pkg + "/mods";
    struct stat st{};
    if (stat(modsDir.c_str(), &st) != 0 || !S_ISDIR(st.st_mode)) {
        std::string altDir = "/storage/emulated/0/rXLauncher/data/" + pkg + "/mods";
        if (stat(altDir.c_str(), &st) != 0 || !S_ISDIR(st.st_mode)) {
            ALOGD("ModLoaderHook: Folder mods tidak ditemukan untuk %s", pkg.c_str());
            return;
        }
        modsDir = altDir;
    }

    DIR *dir = opendir(modsDir.c_str());
    if (!dir) {
        ALOGE("ModLoaderHook: Tidak bisa membuka %s (%s)", modsDir.c_str(), strerror(errno));
        return;
    }

    std::vector<std::string> soFiles;
    bool hasAml = false;
    struct dirent *ent;
    while ((ent = readdir(dir)) != nullptr) {
        std::string name(ent->d_name);
        if (name == "." || name == "..") continue;
        if (!endsWithSo(name)) continue;
        if (name == "libAML.so") {
            hasAml = true;
        } else {
            soFiles.push_back(name);
        }
    }
    closedir(dir);

    if (!hasAml && soFiles.empty()) {
        ALOGD("ModLoaderHook: Tidak ada file .so di %s", modsDir.c_str());
        return;
    }

    std::sort(soFiles.begin(), soFiles.end());

    // Salin ke cache internal agar lolos SELinux Android 10+ (W^X / noexec di /sdcard)
    std::string cacheBase = "/data/data/" + pkg + "/cache";
    ensureDir(cacheBase);
    std::string execDir = cacheBase + "/rx_mods";
    if (!ensureDir(execDir)) {
        ALOGE("ModLoaderHook: Gagal membuat folder cache %s", execDir.c_str());
        return;
    }

    // Jika ada libAML.so, load duluan agar interface AML siap untuk mod lain
    if (hasAml) {
        std::string src = modsDir + "/libAML.so";
        std::string dst = execDir + "/libAML.so";
        if (copyFileExecutable(src, dst)) {
            loadSingleSo(dst, vm);
        }
    }

    for (const std::string &name : soFiles) {
        std::string src = modsDir + "/" + name;
        std::string dst = execDir + "/" + name;
        if (copyFileExecutable(src, dst)) {
            loadSingleSo(dst, vm);
        }
    }
}
