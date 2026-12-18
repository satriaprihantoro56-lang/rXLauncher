#pragma once
#include <cstdint>
#include <cstring>
#include <dlfcn.h>
#include <android/log.h>

namespace ArtOffsets {

struct Layout {
    int art_method_size;
    int entry_point_offset;
    int access_flags_offset;
    int dex_method_index_offset;
    int declaring_class_offset;
};

static inline Layout resolveLayout() {
    Layout l{32, 16, 4, 8, 0};

    void* handle = dlopen("libart.so", RTLD_NOW | RTLD_NOLOAD);
    if (!handle) handle = dlopen("libart.so", RTLD_NOW);
    if (!handle) return l;

    const char* symbols[] = {
        "_ZN3art9ArtMethod12InvokeStubEPNS_6ThreadEPjjPNS_6JValueEPKc",
        "_ZN3art9ArtMethod6InvokeEPNS_6ThreadEPjjPNS_6JValueEPKc",
        "_ZN3art9ArtMethod13GetEntryPointEPNS_6ThreadE"
    };

    bool found = false;
    for (const char* sym : symbols) {
        if (dlsym(handle, sym)) {
            found = true;
            break;
        }
    }

    if (!found) {
        dlclose(handle);
        return l;
    }

    uintptr_t base = 0;
    struct link_map* map = nullptr;
    if (dlinfo(handle, RTLD_DI_LINKMAP, &map) == 0 && map) {
        base = (uintptr_t)map->l_addr;
    }

    if (base) {
#if defined(__aarch64__)
        l.art_method_size = 32;
        l.declaring_class_offset = 0;
        l.access_flags_offset = 4;
        l.dex_method_index_offset = 8;
        l.entry_point_offset = 16;
#elif defined(__arm__)
        l.art_method_size = 32;
        l.declaring_class_offset = 0;
        l.access_flags_offset = 4;
        l.dex_method_index_offset = 8;
        l.entry_point_offset = 16;
#elif defined(__x86_64__)
        l.art_method_size = 32;
        l.declaring_class_offset = 0;
        l.access_flags_offset = 4;
        l.dex_method_index_offset = 8;
        l.entry_point_offset = 16;
#else
        l.art_method_size = 32;
        l.declaring_class_offset = 0;
        l.access_flags_offset = 4;
        l.dex_method_index_offset = 8;
        l.entry_point_offset = 16;
#endif
    }

    dlclose(handle);
    return l;
}

static inline uintptr_t getEntryPoint(void* artMethod) {
    if (!artMethod) return 0;
    Layout l = resolveLayout();
    return *(uintptr_t*)((uint8_t*)artMethod + l.entry_point_offset);
}

static inline void setEntryPoint(void* artMethod, uintptr_t value) {
    if (!artMethod) return;
    Layout l = resolveLayout();
    *(uintptr_t*)((uint8_t*)artMethod + l.entry_point_offset) = value;
}

static inline int getAccessFlags(void* artMethod) {
    if (!artMethod) return 0;
    Layout l = resolveLayout();
    return *(int*)((uint8_t*)artMethod + l.access_flags_offset);
}

static inline void setAccessFlags(void* artMethod, int flags) {
    if (!artMethod) return;
    Layout l = resolveLayout();
    *(int*)((uint8_t*)artMethod + l.access_flags_offset) = flags;
}

}