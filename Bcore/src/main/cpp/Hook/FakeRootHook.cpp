#include "FakeRootHook.h"
#include "Log.h"
#include "xdl.h"
#include "Dobby/dobby.h"
#include <cstring>
#include <cstdio>
#include <string>
#include <cerrno>
#include <fcntl.h>
#include <unistd.h>
#include <sys/stat.h>
#include <stdarg.h>

static bool g_virtualRootEnabled = false;
static bool g_hooksInstalled = false;
static std::string g_fakeSuPath = "/system/bin/sh";

static const char *kSuPaths[] = {
    "/system/bin/su",
    "/system/xbin/su",
    "/sbin/su",
    "/su/bin/su",
    "/vendor/bin/su",
    "/data/local/su",
    "/data/local/bin/su",
    "/data/local/xbin/su",
    "/system/sd/xbin/su",
    "/system/bin/failsafe/su",
    "/system/app/Superuser.apk",
    "/system/app/SuperSU.apk",
    "/system/etc/init.d/99SuperSUDaemon",
    nullptr
};

static const char *kSuVerScript = "printf '27.0:MAGISKSU\\n'";
static const char *kSuVerCodeScript = "printf '27000\\n'";
static const char *kSuIdScript = "printf 'uid=0(root) gid=0(root) groups=0(root) context=u:r:su:s0\\n'";
static const char *kSuWhoamiScript = "printf 'root\\n'";
static const char *kWhichSuScript = "printf '/system/bin/su\\n'";
static const char *kSuInteractiveScript =
    "if [ -t 0 ]; then exec /system/bin/sh; fi; "
    "id() { printf 'uid=0(root) gid=0(root) groups=0(root) context=u:r:su:s0\\n'; }; "
    "whoami() { printf 'root\\n'; }; "
    "which() { if [ \"$1\" = \"su\" ]; then printf '/system/bin/su\\n'; else command which \"$@\"; fi; }; "
    "while IFS= read -r _c || [ -n \"$_c\" ]; do "
    "_c=${_c%$'\\r'}; "
    "case \"$_c\" in exit|exit\\ *) break ;; '') ;; *) eval \"$_c\" ;; esac; "
    "done";

bool FakeRootHook::isSuPath(const char *path) {
    if (!path) return false;
    for (int i = 0; kSuPaths[i] != nullptr; ++i) {
        if (strcmp(path, kSuPaths[i]) == 0) return true;
    }
    size_t len = strlen(path);
    if (len >= 3 && strcmp(path + len - 3, "/su") == 0) {
        return true;
    }
    return false;
}

static bool isSuBinaryOnly(const char *path) {
    if (!path) return false;
    if (strcmp(path, "su") == 0) return true;
    size_t len = strlen(path);
    return (len >= 3 && strcmp(path + len - 3, "/su") == 0);
}

static bool isWhichSu(const char *path, char *const argv[]) {
    if (!path || !argv || !argv[1]) return false;
    bool isWhich = (strcmp(path, "which") == 0);
    if (!isWhich) {
        size_t len = strlen(path);
        isWhich = (len >= 6 && strcmp(path + len - 6, "/which") == 0);
    }
    return isWhich && strcmp(argv[1], "su") == 0;
}

static bool endsWith(const std::string &str, const char *suffix) {
    if (!suffix) return false;
    size_t slen = strlen(suffix);
    return str.size() >= slen && str.compare(str.size() - slen, slen, suffix) == 0;
}

static int (*orig_access)(const char *pathname, int mode) = nullptr;
static int (*orig_faccessat)(int dirfd, const char *pathname, int mode, int flags) = nullptr;
static int (*orig_stat)(const char *pathname, struct stat *statbuf) = nullptr;
static int (*orig_lstat)(const char *pathname, struct stat *statbuf) = nullptr;
static int (*orig_fstatat)(int dirfd, const char *pathname, struct stat *statbuf, int flags) = nullptr;
static int (*orig_execve)(const char *pathname, char *const argv[], char *const envp[]) = nullptr;
static int (*orig_execvp)(const char *file, char *const argv[]) = nullptr;
static int (*orig_execvpe)(const char *file, char *const argv[], char *const envp[]) = nullptr;
static int (*orig_posix_spawn)(pid_t *pid, const char *path, const void *file_actions,
                               const void *attrp, char *const argv[], char *const envp[]) = nullptr;
static int (*orig_posix_spawnp)(pid_t *pid, const char *file, const void *file_actions,
                                const void *attrp, char *const argv[], char *const envp[]) = nullptr;

static int new_access(const char *pathname, int mode) {
    if (g_virtualRootEnabled && FakeRootHook::isSuPath(pathname)) {
        return 0;
    }
    return orig_access(pathname, mode);
}

static int new_faccessat(int dirfd, const char *pathname, int mode, int flags) {
    if (g_virtualRootEnabled && FakeRootHook::isSuPath(pathname)) {
        return 0;
    }
    return orig_faccessat(dirfd, pathname, mode, flags);
}

static void fill_fake_su_stat(struct stat *st) {
    if (!st) return;
    memset(st, 0, sizeof(struct stat));
    st->st_mode = S_IFREG | 0755;
    st->st_nlink = 1;
    st->st_uid = 0;
    st->st_gid = 0;
    st->st_size = 4096;
}

static int new_stat(const char *pathname, struct stat *statbuf) {
    if (g_virtualRootEnabled && FakeRootHook::isSuPath(pathname)) {
        fill_fake_su_stat(statbuf);
        return 0;
    }
    return orig_stat(pathname, statbuf);
}

static int new_lstat(const char *pathname, struct stat *statbuf) {
    if (g_virtualRootEnabled && FakeRootHook::isSuPath(pathname)) {
        fill_fake_su_stat(statbuf);
        return 0;
    }
    return orig_lstat(pathname, statbuf);
}

static int new_fstatat(int dirfd, const char *pathname, struct stat *statbuf, int flags) {
    if (g_virtualRootEnabled && FakeRootHook::isSuPath(pathname)) {
        fill_fake_su_stat(statbuf);
        return 0;
    }
    return orig_fstatat(dirfd, pathname, statbuf, flags);
}

// 100% async-signal-safe / vfork-safe (no malloc, no std::string, no ALOGD)
static const char *build_su_script_safe(char *const argv[], char *stackBuf, size_t stackBufSize) {
    if (argv != nullptr) {
        for (int i = 1; argv[i] != nullptr; ++i) {
            if (strcmp(argv[i], "-v") == 0 || strcmp(argv[i], "--version") == 0) {
                return kSuVerScript;
            }
            if (strcmp(argv[i], "-V") == 0) {
                return kSuVerCodeScript;
            }
            if (strcmp(argv[i], "-c") == 0 && argv[i + 1] != nullptr) {
                const char *cmd = argv[i + 1];
                while (*cmd == ' ' || *cmd == '\t') cmd++;
                if (strcmp(cmd, "id") == 0 || strncmp(cmd, "id ", 3) == 0) {
                    return kSuIdScript;
                }
                if (strcmp(cmd, "whoami") == 0 || strncmp(cmd, "whoami ", 7) == 0) {
                    return kSuWhoamiScript;
                }
                snprintf(stackBuf, stackBufSize,
                         "id() { printf 'uid=0(root) gid=0(root) groups=0(root) context=u:r:su:s0\\n'; }; "
                         "whoami() { printf 'root\\n'; }; "
                         "which() { if [ \"$1\" = \"su\" ]; then printf '/system/bin/su\\n'; else command which \"$@\"; fi; }; "
                         "%s",
                         cmd);
                return stackBuf;
            }
        }
    }
    return kSuInteractiveScript;
}

static int exec_sh_safe(const char *script, char *const envp[]) {
    const char *sh_path = "/system/bin/sh";
    char *sh_argv[] = {
        const_cast<char *>(sh_path),
        const_cast<char *>("-c"),
        const_cast<char *>(script),
        nullptr
    };
    return orig_execve(sh_path, sh_argv, envp);
}

static int new_execve(const char *pathname, char *const argv[], char *const envp[]) {
    if (g_virtualRootEnabled && isWhichSu(pathname, argv)) {
        return exec_sh_safe(kWhichSuScript, envp);
    }
    if (g_virtualRootEnabled && isSuBinaryOnly(pathname)) {
        if (!g_fakeSuPath.empty() &&
            g_fakeSuPath != "/system/bin/sh" &&
            !endsWith(g_fakeSuPath, "libfake_su.so") &&
            orig_access && orig_access(g_fakeSuPath.c_str(), X_OK) == 0) {
            return orig_execve(g_fakeSuPath.c_str(), argv, envp);
        }
        char buf[2048];
        return exec_sh_safe(build_su_script_safe(argv, buf, sizeof(buf)), envp);
    }
    return orig_execve(pathname, argv, envp);
}

extern char **environ;

static int new_execvp(const char *file, char *const argv[]) {
    if (g_virtualRootEnabled && isWhichSu(file, argv)) {
        return exec_sh_safe(kWhichSuScript, environ);
    }
    if (g_virtualRootEnabled && isSuBinaryOnly(file)) {
        char buf[2048];
        return exec_sh_safe(build_su_script_safe(argv, buf, sizeof(buf)), environ);
    }
    return orig_execvp(file, argv);
}

static int new_execvpe(const char *file, char *const argv[], char *const envp[]) {
    if (g_virtualRootEnabled && isWhichSu(file, argv)) {
        return exec_sh_safe(kWhichSuScript, envp);
    }
    if (g_virtualRootEnabled && isSuBinaryOnly(file)) {
        char buf[2048];
        return exec_sh_safe(build_su_script_safe(argv, buf, sizeof(buf)), envp);
    }
    return orig_execvpe(file, argv, envp);
}

static int new_posix_spawn(pid_t *pid, const char *path, const void *file_actions,
                           const void *attrp, char *const argv[], char *const envp[]) {
    if (g_virtualRootEnabled && isWhichSu(path, argv)) {
        const char *sh_path = "/system/bin/sh";
        char *sh_argv[] = { const_cast<char *>(sh_path), const_cast<char *>("-c"), const_cast<char *>(kWhichSuScript), nullptr };
        return orig_posix_spawn(pid, sh_path, file_actions, attrp, sh_argv, envp);
    }
    if (g_virtualRootEnabled && isSuBinaryOnly(path)) {
        const char *sh_path = "/system/bin/sh";
        char buf[2048];
        const char *script = build_su_script_safe(argv, buf, sizeof(buf));
        char *sh_argv[] = { const_cast<char *>(sh_path), const_cast<char *>("-c"), const_cast<char *>(script), nullptr };
        return orig_posix_spawn(pid, sh_path, file_actions, attrp, sh_argv, envp);
    }
    return orig_posix_spawn(pid, path, file_actions, attrp, argv, envp);
}

static int new_posix_spawnp(pid_t *pid, const char *file, const void *file_actions,
                            const void *attrp, char *const argv[], char *const envp[]) {
    if (g_virtualRootEnabled && isWhichSu(file, argv)) {
        const char *sh_path = "/system/bin/sh";
        char *sh_argv[] = { const_cast<char *>(sh_path), const_cast<char *>("-c"), const_cast<char *>(kWhichSuScript), nullptr };
        return orig_posix_spawn ? orig_posix_spawn(pid, sh_path, file_actions, attrp, sh_argv, envp)
                                : orig_posix_spawnp(pid, sh_path, file_actions, attrp, sh_argv, envp);
    }
    if (g_virtualRootEnabled && isSuBinaryOnly(file)) {
        const char *sh_path = "/system/bin/sh";
        char buf[2048];
        const char *script = build_su_script_safe(argv, buf, sizeof(buf));
        char *sh_argv[] = { const_cast<char *>(sh_path), const_cast<char *>("-c"), const_cast<char *>(script), nullptr };
        return orig_posix_spawn ? orig_posix_spawn(pid, sh_path, file_actions, attrp, sh_argv, envp)
                                : orig_posix_spawnp(pid, sh_path, file_actions, attrp, sh_argv, envp);
    }
    return orig_posix_spawnp(pid, file, file_actions, attrp, argv, envp);
}

void FakeRootHook::setEnabled(bool enabled, const char *fakeSuPath) {
    g_virtualRootEnabled = enabled;
    if (fakeSuPath && fakeSuPath[0] != '\0') {
        g_fakeSuPath = fakeSuPath;
    }
    ALOGD("FakeRootHook: enabled=%d, fakeSuPath=%s", enabled ? 1 : 0, g_fakeSuPath.c_str());
}

bool FakeRootHook::isEnabled() {
    return g_virtualRootEnabled;
}

const char *FakeRootHook::getFakeSuPath() {
    return g_fakeSuPath.c_str();
}

void FakeRootHook::init() {
    if (g_hooksInstalled) return;
    g_hooksInstalled = true;

    void *handle = xdl_open("libc.so", XDL_DEFAULT);
    if (!handle) {
        ALOGE("FakeRootHook: Failed to open libc.so");
        return;
    }

    auto hookSym = [&](const char *sym, void *replace, void **orig) {
        void *addr = xdl_sym(handle, sym, nullptr);
        if (addr) {
            DobbyHook(addr, replace, orig);
        } else {
            ALOGD("FakeRootHook: Symbol %s not found", sym);
        }
    };

    hookSym("access", (void *) new_access, (void **) &orig_access);
    hookSym("faccessat", (void *) new_faccessat, (void **) &orig_faccessat);
    hookSym("stat", (void *) new_stat, (void **) &orig_stat);
    hookSym("lstat", (void *) new_lstat, (void **) &orig_lstat);
    hookSym("fstatat", (void *) new_fstatat, (void **) &orig_fstatat);
    hookSym("execve", (void *) new_execve, (void **) &orig_execve);
    hookSym("execvp", (void *) new_execvp, (void **) &orig_execvp);
    hookSym("execvpe", (void *) new_execvpe, (void **) &orig_execvpe);
    hookSym("posix_spawn", (void *) new_posix_spawn, (void **) &orig_posix_spawn);
    hookSym("posix_spawnp", (void *) new_posix_spawnp, (void **) &orig_posix_spawnp);

    xdl_close(handle);
    ALOGD("FakeRootHook: Native hooks initialized");
}
