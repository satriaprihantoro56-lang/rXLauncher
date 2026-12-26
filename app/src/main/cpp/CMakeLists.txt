cmake_minimum_required(VERSION 3.22)
project(nsun5engine CXX)
add_library(nsun5engine SHARED engine.cpp)
target_compile_features(nsun5engine PRIVATE cxx_std_20)
target_compile_options(nsun5engine PRIVATE -O3 -ffp-contract=off -fno-rtti -fno-exceptions -Wall)
target_link_libraries(nsun5engine android log)

# Shader dikompilasi saat build memakai glslc bawaan NDK.
find_program(GLSLC glslc HINTS ${ANDROID_NDK}/shader-tools/${ANDROID_HOST_TAG} NO_CMAKE_FIND_ROOT_PATH REQUIRED)
foreach(s gs.vert gs.frag)
  set(out ${CMAKE_CURRENT_BINARY_DIR}/${s}.inc)
  add_custom_command(OUTPUT ${out}
    COMMAND ${GLSLC} -mfmt=num -o ${out} ${CMAKE_CURRENT_SOURCE_DIR}/shaders/${s}
    DEPENDS ${CMAKE_CURRENT_SOURCE_DIR}/shaders/${s})
  target_sources(nsun5engine PRIVATE ${out})
endforeach()
target_include_directories(nsun5engine PRIVATE ${CMAKE_CURRENT_BINARY_DIR})
