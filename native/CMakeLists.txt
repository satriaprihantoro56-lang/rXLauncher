cmake_minimum_required(VERSION 3.21)
project(hiddenleaf_native C CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

option(HL_NATIVE_USE_LEGACY_GSX "Use existing libbt4gsx.so (ARMSX2 + hl_native) behind hl::gfx" ON)
option(HL_NATIVE_EMBED_GSOWN "Call embedded hlgs Bt4Gsx_* directly inside libnsun5port.so (no dlopen)" OFF)
option(HL_NATIVE_USE_LEGACY_SPU2 "Use existing hl_spu2 (ARMSX2 SPU2) behind hl::audio" ON)
option(HL_NATIVE_USE_LEGACY_VU1 "Use existing hl_nominum_vu1 behind hl::vu1" ON)
option(HL_NATIVE_BUILD_TESTS "Build and register the unit/golden tests (desktop)" ON)
option(HL_NATIVE_USE_AAUDIO "Enable native Android AAudio output backend (Tahap 2)" OFF)

add_library(hl_native_seams STATIC
    gfx/legacy_gsx_backend.cpp
    gfx/gs_classify.cpp
    gfx/gs_draw_state.cpp
    gfx/gs_texture.cpp
    gfx/ui2d/ui2d.cpp
    vu1/legacy_nominum_backend.cpp
    vu1/vu1_skin.cpp
    vu1/vu1_golden.cpp
    audio/legacy_spu2_backend.cpp
    audio/aaudio_backend.cpp
    audio/spu_adpcm.cpp
    audio/spu_mixer.cpp
    io/posix_fs.cpp
    assets/iso_reader.cpp
    assets/afs_reader.cpp
)

target_include_directories(hl_native_seams PUBLIC
    "${CMAKE_CURRENT_SOURCE_DIR}"
)

if(HL_NATIVE_USE_LEGACY_GSX)
    target_compile_definitions(hl_native_seams PRIVATE HL_SEAM_LEGACY_GSX=1)
endif()

if(HL_NATIVE_EMBED_GSOWN)
    target_compile_definitions(hl_native_seams PRIVATE HL_SEAM_EMBED_GSOWN=1)
endif()

if(HL_NATIVE_USE_LEGACY_SPU2)
    target_compile_definitions(hl_native_seams PRIVATE HL_SEAM_LEGACY_SPU2=1)
endif()

if(HL_NATIVE_USE_LEGACY_VU1)
    target_compile_definitions(hl_native_seams PRIVATE HL_SEAM_LEGACY_VU1=1)
endif()

if(HL_NATIVE_USE_AAUDIO AND ANDROID)
    target_compile_definitions(hl_native_seams PRIVATE HL_SEAM_AAUDIO=1)
    target_link_libraries(hl_native_seams PUBLIC aaudio)
endif()

if(ANDROID)
    target_link_libraries(hl_native_seams PUBLIC dl log)
endif()

# Tests run on the desktop (ctest). On Android they are off: -DHL_NATIVE_BUILD_TESTS=OFF.
if(HL_NATIVE_BUILD_TESTS AND NOT ANDROID)
    enable_testing()
    foreach(t test_stage2 test_stage3_ui2d test_stage4_vu1 test_stage5_afs test_gs_classify test_spu_adpcm test_spu_mixer test_gs_draw_state test_gs_texture)
        add_executable(${t} ${CMAKE_CURRENT_SOURCE_DIR}/../tests/${t}.cpp)
        target_link_libraries(${t} PRIVATE hl_native_seams)
        add_test(NAME ${t} COMMAND ${t})
    endforeach()
    add_executable(test_survey ${CMAKE_CURRENT_SOURCE_DIR}/../tests/test_survey.cpp)
    target_include_directories(test_survey PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/../recomp/android/gsx)
    add_test(NAME test_survey COMMAND test_survey)
    find_package(Python3 COMPONENTS Interpreter)
    if(Python3_FOUND)
        add_test(NAME hl_fallback_report COMMAND ${Python3_EXECUTABLE} -I ${CMAKE_CURRENT_SOURCE_DIR}/../tools/hl_fallback_report.py --selftest)
    endif()
endif()
