#ifndef BLACKBOX_FAKEROOT_HOOK_H
#define BLACKBOX_FAKEROOT_HOOK_H

#include <jni.h>

class FakeRootHook {
public:
    static void init();
    static void setEnabled(bool enabled, const char *fakeSuPath);
    static bool isEnabled();
    static const char *getFakeSuPath();
    static bool isSuPath(const char *path);
};

#endif // BLACKBOX_FAKEROOT_HOOK_H
