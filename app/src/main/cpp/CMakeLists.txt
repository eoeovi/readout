cmake_minimum_required(VERSION 3.22.1)

project(nce_whisper CXX C)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(WHISPER_ROOT ${CMAKE_CURRENT_SOURCE_DIR})
set(WHISPER_SRC ${WHISPER_ROOT}/whisper_src)
set(WHISPER_INCLUDE ${WHISPER_ROOT}/whisper_include)
set(GGML_ROOT ${WHISPER_ROOT}/whisper_ggml)

add_library(whisper SHARED
    ${WHISPER_SRC}/whisper.cpp
    ${WHISPER_SRC}/aneforge/whisper-aneforge.cpp
    ${CMAKE_CURRENT_SOURCE_DIR}/whisper_jni.c
)

# whisper.cpp 源码里会引用 WHISPER_VERSION 宏
# 从 whisper.cpp 源码的 CMakeLists 里读版本号
file(READ "${WHISPER_ROOT}/whisper_src/CMakeLists.txt" _whisper_main_cmake)
if(_whisper_main_cmake MATCHES "project\\(\"whisper\\.cpp\" VERSION ([0-9]+\\.[0-9]+\\.[0-9]+)\\)")
    set(WHISPER_VERSION ${CMAKE_MATCH_1})
endif()
message(STATUS " whisper.cpp version: ${WHISPER_VERSION}")
target_compile_definitions(whisper PUBLIC GGML_USE_CPU)
target_compile_definitions(whisper PRIVATE WHISPER_VERSION="${WHISPER_VERSION}")
target_compile_options(whisper PRIVATE -O3 -fvisibility=hidden -ffunction-sections -fdata-sections)
target_link_options(whisper PRIVATE -Wl,--gc-sections)

target_include_directories(whisper PRIVATE
    ${WHISPER_INCLUDE}
    ${WHISPER_SRC}
    ${GGML_ROOT}/include
    ${GGML_ROOT}/src
    ${GGML_ROOT}/src/ggml-cpu
)

# ggml 子模块
add_subdirectory(${GGML_ROOT} ggml-build)

target_link_libraries(whisper log android ggml m)
