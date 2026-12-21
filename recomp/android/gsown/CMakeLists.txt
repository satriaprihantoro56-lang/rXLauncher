# hlgs: GS mandiri do Hidden Leaf (terpadu: Etapa A/A2 + B0 Rumble Racing bridge + B1 standalone + B2 libhlgs.so).
cmake_minimum_required(VERSION 3.21)
project(hlgs LANGUAGES C CXX)

set(HL_NATIVE_GFX "${CMAKE_CURRENT_SOURCE_DIR}/../../../native/gfx")

set(HLGS_CORE_SOURCES
    hlgs_frontend.cpp
    hlgs_stream.cpp
    hlgs_state.cpp
    hlgs_texcache.cpp
    hlgs_vertex.cpp
    hlgs_soft_backend.cpp
    hlgs_vk_backend.cpp
    "${HL_NATIVE_GFX}/gs_draw_state.cpp"
    "${HL_NATIVE_GFX}/gs_texture.cpp"
)

add_library(hlgs STATIC ${HLGS_CORE_SOURCES})
target_compile_features(hlgs PUBLIC cxx_std_20)
target_include_directories(hlgs PUBLIC
    "${CMAKE_CURRENT_SOURCE_DIR}"
    "${CMAKE_CURRENT_SOURCE_DIR}/../host"
    "${HL_NATIVE_GFX}"
    "${CMAKE_CURRENT_SOURCE_DIR}/../../../native"
)

# Standalone Vulkan backend (tanpa Rumble Racing / DiligentCore)
option(HL_GSOWN_VULKAN "Enable standalone Vulkan backend in hlgs (requires Vulkan SDK or Android NDK)" OFF)
if(HL_GSOWN_VULKAN)
    target_compile_definitions(hlgs PUBLIC HLGS_HAS_VULKAN=1)
    if(ANDROID)
        target_link_libraries(hlgs PUBLIC vulkan android log)
    else()
        find_package(Vulkan REQUIRED)
        target_link_libraries(hlgs PUBLIC Vulkan::Vulkan)
    endif()
endif()

# Bridge ke renderer Rumble Racing (GSRasterBackend: GSCpuBackend & CreateDiligentGSBackend).
# Butuh build/rr-engine yang dibangun oleh tools/rr_engine.sh.
option(HL_GSOWN_RR "Build hlgs_rr (bridge hlgs -> GSRasterBackend do Rumble Racing)" OFF)
option(HL_GSOWN_RR_DILIGENT "Link Rumble Racing DiligentCore Vulkan backend into hlgs_rr" OFF)
if(HL_GSOWN_RR)
    set(HL_RR_ENGINE "${CMAKE_CURRENT_SOURCE_DIR}/../../../build/rr-engine/ps2xRuntime" CACHE PATH "tools/rr_engine.sh")
    set(HLGS_RR_SOURCES
        hlgs_rr_backend.cpp
        "${HL_RR_ENGINE}/src/lib/gs/gs_cpu_backend.cpp"
        "${HL_RR_ENGINE}/src/lib/gs/ps2_gs_memory.cpp"
    )
    if(HL_GSOWN_RR_DILIGENT)
        list(APPEND HLGS_RR_SOURCES "${HL_RR_ENGINE}/src/lib/gs/gs_diligent_backend.cpp")
    endif()
    add_library(hlgs_rr STATIC ${HLGS_RR_SOURCES})
    target_link_libraries(hlgs_rr PUBLIC hlgs)
    target_include_directories(hlgs_rr PUBLIC "${HL_RR_ENGINE}/include")
    target_compile_definitions(hlgs_rr PUBLIC HLGS_HAS_RR=1)
    if(HL_GSOWN_RR_DILIGENT)
        include("${HL_RR_ENGINE}/cmake/DiligentGS.cmake")
        ps2x_add_diligent_gs()
        target_link_libraries(hlgs_rr PUBLIC ps2_gs_gpu)
        target_compile_definitions(hlgs_rr PUBLIC PS2X_HAS_DILIGENT_GS=1)
    endif()
endif()

# Drop-in libhlgs.so mengekspor simbol Bt4Gsx_* (Etapa B2)
option(HL_GSOWN_SHARED "Build drop-in libhlgs.so exporting Bt4Gsx_* ABI (Etapa B2)" OFF)
if(HL_GSOWN_SHARED)
    add_library(hlgs_shared SHARED hlgs_export.cpp)
    set_target_properties(hlgs_shared PROPERTIES OUTPUT_NAME hlgs)
    target_link_libraries(hlgs_shared PRIVATE hlgs)
    if(HL_GSOWN_RR)
        target_link_libraries(hlgs_shared PRIVATE hlgs_rr)
    endif()
    if(ANDROID)
        target_link_options(hlgs_shared PRIVATE -Wl,--gc-sections -Wl,-z,max-page-size=16384 -s)
    endif()
endif()
