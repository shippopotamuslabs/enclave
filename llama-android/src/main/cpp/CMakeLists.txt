cmake_minimum_required(VERSION 3.22.1)
project("llama-jni" C CXX)

# Set C++ standard
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Set build type to Release for optimization
if(NOT CMAKE_BUILD_TYPE)
    set(CMAKE_BUILD_TYPE Release)
endif()

# Force 16KB page size alignment for all targets
set(CMAKE_SHARED_LINKER_FLAGS "${CMAKE_SHARED_LINKER_FLAGS} -Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384")
add_link_options("-Wl,--gc-sections")

# Android specific settings
set(CMAKE_ANDROID_STL_TYPE c++_shared)
set(CMAKE_ANDROID_NDK_DEPRECATED_HEADERS ON)

# Disable unnecessary llama.cpp targets BEFORE adding subdirectory
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON ON CACHE BOOL "" FORCE)

# CPU-only mode - disable all GPU backends for stability
set(GGML_VULKAN OFF CACHE BOOL "" FORCE)
set(GGML_OPENCL OFF CACHE BOOL "" FORCE)
set(GGML_CUDA OFF CACHE BOOL "" FORCE)
set(GGML_METAL OFF CACHE BOOL "" FORCE)

# =============================================================================
# KleidiAI Micro-Kernels Configuration
# =============================================================================
# Enable KleidiAI for optimized ARM compute kernels
# Ref: https://github.com/ggerganov/llama.cpp/tree/master/ggml/src/ggml-cpu/clever/kleidi
# Disable OpenMP - it causes crashes on Android with custom threadpools
# and llama.cpp's internal threading works fine without it
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)

set(GGML_CPU_KLEIDIAI ON CACHE BOOL "" FORCE)

# Vendor KleidiAI locally to avoid FetchContent network issues
# IMPORTANT: Variable name must match FetchContent content name exactly (KleidiAI_Download -> KLEIDIAI_DOWNLOAD)
set(FETCHCONTENT_SOURCE_DIR_KLEIDIAI_DOWNLOAD
    ${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/kleidiai-1.22.0
    CACHE PATH "" FORCE)

# Disable llamafile
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)

# =============================================================================
# ARM CPU Optimization
# =============================================================================
# Enable ARMv8.2-a features for better performance on modern AArch64 phones.
# dotprod = UDOT/SDOT instructions for faster matrix ops
# fp16    = half-precision float for better throughput
# i8mm    = int8 matrix multiply (KleidiAI); runtime-gated in ggml_cpu_has_matmul_int8()
set(ENCLAVE_ARM_MARCH "armv8.2-a+dotprod+fp16+i8mm")
set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -march=${ENCLAVE_ARM_MARCH}")
set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -march=${ENCLAVE_ARM_MARCH}")

# Log the configuration for debugging
message(STATUS "CPU Backend Configuration:")
message(STATUS "  GGML_OPENMP: ${GGML_OPENMP}")
message(STATUS "  GGML_CPU_KLEIDIAI: ${GGML_CPU_KLEIDIAI}")
message(STATUS "  GGML_LLAMAFILE: ${GGML_LLAMAFILE}")
message(STATUS "  CMAKE_C_FLAGS: ${CMAKE_C_FLAGS}")

# Source directory for llama.cpp - relative path from this CMakeLists.txt to root
set(LLAMA_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/llama.cpp)

find_package(Threads REQUIRED)

# =============================================================================
# LLAMA.CPP SUBDIRECTORY (single NEON build for every device, ENC-629)
# =============================================================================
# Output to the CMake build directory; AGP merges the resulting
# libllama-jni.so into the APK. The NEON kernels are compiled with the
# armv8.2-a+dotprod+fp16+i8mm flags above (I8MM stays runtime-gated).
set(CMAKE_LIBRARY_OUTPUT_DIRECTORY ${CMAKE_BINARY_DIR}/cmake-output/${CMAKE_ANDROID_ARCH_ABI})

add_subdirectory(${LLAMA_DIR} llama-build)

# =============================================================================
# MAIN LLAMA JNI LIBRARY
# =============================================================================
# Define JNI library - links to whatever llama.cpp variant was built
add_library(llama-jni SHARED
    llama-jni.cpp
)

add_library(mtmd STATIC
    ${LLAMA_DIR}/tools/mtmd/mtmd.cpp
    ${LLAMA_DIR}/tools/mtmd/mtmd-audio.cpp
    ${LLAMA_DIR}/tools/mtmd/mtmd-helper.cpp
    ${LLAMA_DIR}/tools/mtmd/clip.cpp
    ${LLAMA_DIR}/tools/mtmd/models/cogvlm.cpp
    ${LLAMA_DIR}/tools/mtmd/models/conformer.cpp
    ${LLAMA_DIR}/tools/mtmd/models/glm4v.cpp
    ${LLAMA_DIR}/tools/mtmd/models/internvl.cpp
    ${LLAMA_DIR}/tools/mtmd/models/kimivl.cpp
    ${LLAMA_DIR}/tools/mtmd/models/kimik25.cpp
    ${LLAMA_DIR}/tools/mtmd/models/nemotron-v2-vl.cpp
    ${LLAMA_DIR}/tools/mtmd/models/llama4.cpp
    ${LLAMA_DIR}/tools/mtmd/models/llava.cpp
    ${LLAMA_DIR}/tools/mtmd/models/minicpmv.cpp
    ${LLAMA_DIR}/tools/mtmd/models/paddleocr.cpp
    ${LLAMA_DIR}/tools/mtmd/models/pixtral.cpp
    ${LLAMA_DIR}/tools/mtmd/models/qwen2vl.cpp
    ${LLAMA_DIR}/tools/mtmd/models/qwen3vl.cpp
    ${LLAMA_DIR}/tools/mtmd/models/siglip.cpp
    ${LLAMA_DIR}/tools/mtmd/models/whisper-enc.cpp
    ${LLAMA_DIR}/tools/mtmd/models/mobilenetv5.cpp
    ${LLAMA_DIR}/tools/mtmd/models/youtuvl.cpp
)

# Include directories
target_include_directories(mtmd PUBLIC
    ${LLAMA_DIR}/tools/mtmd
)
target_include_directories(mtmd PRIVATE
    ${LLAMA_DIR}
    ${LLAMA_DIR}/vendor
)

target_include_directories(llama-jni PRIVATE
    ${LLAMA_DIR}/src
    ${LLAMA_DIR}/include
    ${LLAMA_DIR}/common
    ${LLAMA_DIR}/ggml/include
    ${LLAMA_DIR}/tools/mtmd
)

# Link libraries - CPU only
target_link_libraries(mtmd
    PUBLIC
    ggml
    llama
    PRIVATE
    Threads::Threads
)

target_link_libraries(llama-jni
    common
    llama
    ggml
    ggml-cpu
    mtmd
    log
    android
    dl
)

# Compiler options for optimization
set_target_properties(llama-jni PROPERTIES
    COMPILE_OPTIONS "-O3;-fPIC;-ffunction-sections;-fdata-sections;-march=${ENCLAVE_ARM_MARCH}"
    LINK_OPTIONS "-Wl,--gc-sections;-Wl,-z,max-page-size=16384;-Wl,-z,common-page-size=16384"
)

