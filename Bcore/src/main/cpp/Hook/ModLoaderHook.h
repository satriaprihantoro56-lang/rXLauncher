#ifndef RXVIRTUALBOX_MODLOADER_HOOK_H
#define RXVIRTUALBOX_MODLOADER_HOOK_H

#include <jni.h>

class ModLoaderHook {
public:
    static void init(JavaVM *vm);
};

#endif // RXVIRTUALBOX_MODLOADER_HOOK_H
