cmake_minimum_required(VERSION 3.22.1)
project(hyperhand_native C CXX ASM)

add_library(hyperhand_native SHARED
        hyperhand_native.cpp
        libapp_probe.cpp
        runtime_resolver.cpp
        shape_resolver.cpp
        safe_mem.cpp
        hook_health.cpp
        launcher_touch_probe.cpp
        launcher_dart_geom.cpp
        dart_geom_shim.S
        inline_hook.cpp
        hook_probe.cpp
        third_party/xz/xz_crc32.c
        third_party/xz/xz_crc64.c
        third_party/xz/xz_dec_stream.c
        third_party/xz/xz_dec_lzma2.c
        third_party/xz/xz_dec_bcj.c)

target_include_directories(hyperhand_native PRIVATE third_party/xz)
target_compile_options(hyperhand_native PRIVATE -Os -fvisibility=hidden)
target_link_libraries(hyperhand_native PRIVATE log dl)
