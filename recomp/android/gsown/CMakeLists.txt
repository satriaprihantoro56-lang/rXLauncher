# hlgs: GS mandiri do Hidden Leaf (terpadu: Etapa A/A2 + B0 Rumble Racing bridge + B1 standalone + B2 libhlgs.so / embedded libnsun5port.so).
cmake_minimum_required(VERSION 3.21)

set(HL_NATIVE_GFX "${CMAKE_CURRENT_SOURCE_DIR}/../../../native/gfx")

# When embedded directly inside libnsun5port.so, ps2_runtime and hl_native_seams already compile
# gs_draw_state.cpp, gs_texture.cpp, gs_cpu_backend.cpp, and ps2_gs_memory.cpp.
option(HL_GSOWN_EMBEDDED "Embed hlgs directly into libnsun5port.so (skip duplicate sources)" OFF)

set(HLGS_CORE_SOURCES
    hlgs_frontend.cpp
    hlgs_stream.cpp
    hlgs_state.cpp
    hlgs_texcache.cpp
    hlgs_vertex.cpp
    hlgs_soft_backend.cpp
    hlgs_vk_backend.cpp
)
if(NOT HL_GSOWN_EMBEDDED)
    list(APPEND HLGS_CORE_SOURCES
        "${HL_NATIVE_GFX}/gs_draw_state.cpp"
        "${HL_NATIVE_GFX}/gs_texture.cpp"
    )
endif()

add_library(hlgs STATIC ${HLGS_CORE_SOURCES})
target_compile_features(hlgs PUBLIC cxx_std_20)
target_include_directories(hlgs PUBLIC
    "${CMAKE_CURRENT_SOURCE_DIR}"
    "${CMAKE_CURRENT_SOURCE_DIR}/../host"
    "${HL_NATIVE_GFX}"
    "${CMAKE_CURRENT_SOURCE_DIR}/../../../native"
)
if(ANDROID)
    target_compile_options(hlgs PRIVATE -O3 -ffast-math -ffp-contract=off -mtune=cortex-a78 -fno-stack-protector -fno-rtti)
endif()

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
    add_library(hlgs_rr STATIC hlgs_rr_backend.cpp)
    target_link_libraries(hlgs_rr PUBLIC hlgs)
    if(NOT HL_GSOWN_EMBEDDED)
        target_sources(hlgs_rr PRIVATE
            "${HL_RR_ENGINE}/src/lib/gs/gs_cpu_backend.cpp"
            "${HL_RR_ENGINE}/src/lib/gs/ps2_gs_memory.cpp")
    endif()
    target_include_directories(hlgs_rr PUBLIC "${HL_RR_ENGINE}/include")
    target_compile_definitions(hlgs_rr PUBLIC HLGS_HAS_RR=1)
    if(HL_GSOWN_RR_DILIGENT)
        # PotatoRecomp Android flags: Vulkan-only (disable unused OpenGL/D3D backends)
        set(DILIGENT_NO_OPENGL ON CACHE BOOL "" FORCE)
        set(DILIGENT_NO_DIRECT3D11 ON CACHE BOOL "" FORCE)
        set(DILIGENT_NO_DIRECT3D12 ON CACHE BOOL "" FORCE)
        # DiligentGS.cmake memakai path relatif ke folder ps2xRuntime: arahkan ke sana
        file(READ "${HL_RR_ENGINE}/cmake/DiligentGS.cmake" dg)
        string(REPLACE "\${CMAKE_CURRENT_SOURCE_DIR}" "${HL_RR_ENGINE}" dg "${dg}")
        string(REPLACE " src/lib/gs/" " ${HL_RR_ENGINE}/src/lib/gs/" dg "${dg}")
        file(WRITE "${CMAKE_CURRENT_BINARY_DIR}/DiligentGS.cmake" "${dg}")
        include("${CMAKE_CURRENT_BINARY_DIR}/DiligentGS.cmake")
        ps2x_add_diligent_gs()
        target_link_libraries(hlgs_rr PUBLIC ps2_gs_gpu)
        target_sources(hlgs_rr PRIVATE "${HL_RR_ENGINE}/src/lib/gs/gs_diligent_backend.cpp")
        set(HL_RR_COMPAT_CPP "${CMAKE_CURRENT_BINARY_DIR}/hlgs_rr_compat.cpp")
        find_package(Python3 REQUIRED COMPONENTS Interpreter)
        if(HL_GSOWN_EMBEDDED)
            execute_process(
                COMMAND "${Python3_EXECUTABLE}"
                    "${CMAKE_CURRENT_SOURCE_DIR}/gen_rr_compat.py"
                    "${HL_RR_ENGINE}"
                    "${HL_RR_COMPAT_CPP}"
                RESULT_VARIABLE _rr_compat_rc
            )
        else()
            execute_process(
                COMMAND "${Python3_EXECUTABLE}"
                    "${CMAKE_CURRENT_SOURCE_DIR}/gen_rr_compat.py"
                    "${HL_RR_ENGINE}"
                    "${HL_RR_COMPAT_CPP}"
                    --texcount-only
                RESULT_VARIABLE _rr_compat_rc
            )
        endif()
        if(NOT _rr_compat_rc EQUAL 0)
            message(FATAL_ERROR "gen_rr_compat.py failed with code ${_rr_compat_rc}")
        endif()
        target_sources(hlgs_rr PRIVATE "${HL_RR_COMPAT_CPP}")
        target_compile_definitions(hlgs_rr PUBLIC PS2X_HAS_DILIGENT_GS=1)
    endif()
endif()

# Drop-in libhlgs.so mengekspor simbol Bt4Gsx_* (Etapa B2, hanya untuk build standalone)
option(HL_GSOWN_SHARED "Build drop-in libhlgs.so exporting Bt4Gsx_* ABI (Etapa B2)" OFF)
if(HL_GSOWN_SHARED AND NOT HL_GSOWN_EMBEDDED)
    add_library(hlgs_shared SHARED hlgs_export.cpp)
    set_target_properties(hlgs_shared PROPERTIES OUTPUT_NAME hlgs)
    target_link_libraries(hlgs_shared PRIVATE hlgs)
    if(HL_GSOWN_RR)
        target_link_libraries(hlgs_shared PRIVATE hlgs_rr)
    endif()
    if(ANDROID)
        target_link_libraries(hlgs_shared PRIVATE android log)
        target_link_options(hlgs_shared PRIVATE -Wl,--gc-sections -Wl,-z,max-page-size=16384)
    endif()
endif()
