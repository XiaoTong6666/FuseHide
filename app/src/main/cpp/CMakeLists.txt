cmake_minimum_required(VERSION 3.22.1)

project(fusehide)

add_library(
    fusehide
    SHARED
    local_atexit.cpp
    fusehide.cpp
    fusehide/core/runtime_state.cpp
    fusehide/core/root_snapshot_cache.cpp
    fusehide/elf/elf_utils.cpp
    fusehide/filters/dirent_filter.cpp
    fusehide/filters/reply_buf_filter.cpp
    fusehide/hooks/wrapper_context.cpp
    fusehide/hooks/fuse_wrappers.cpp
    fusehide/hooks/fuse_directory_hooks.cpp
    fusehide/hooks/fuse_mutation_hooks.cpp
    fusehide/hooks/fuse_reply_hooks.cpp
    fusehide/hooks/fuse_lower_fs_hooks.cpp
    fusehide/hooks/fuse_path_gate_hooks.cpp
    fusehide/hooks/hook_resolver.cpp
    fusehide/hooks/hook_backend.cpp
    fusehide/hooks/hook_install_paths.cpp
    fusehide/hooks/hook_session.cpp
    fusehide/hooks/hook_install.cpp
    fusehide/runtime/native_runtime.cpp
    fusehide/runtime/library_monitor.cpp
    fusehide/jni/jni_entry.cpp
    fusehide/policy/path_policy.cpp
    fusehide/policy/unicode_policy.cpp
    third_party/xz-embedded/xz_dec_stream.c
    third_party/xz-embedded/xz_dec_lzma2.c
    third_party/xz-embedded/xz_crc32.c
)

target_compile_features(fusehide PRIVATE cxx_std_20)

target_compile_options(
    fusehide
    PRIVATE
    -Wall
    -Wextra
    -Werror
    -fvisibility=hidden
    $<$<COMPILE_LANGUAGE:CXX>:-fno-exceptions>
    $<$<COMPILE_LANGUAGE:CXX>:-fno-rtti>
)

target_link_options(
    fusehide
    PRIVATE
    -Wl,--as-needed
)

if(NOT CMAKE_BUILD_TYPE MATCHES "Debug")
    target_compile_options(fusehide PRIVATE
        -Oz
        -flto=full
        -ffunction-sections
        -fdata-sections
        $<$<COMPILE_LANGUAGE:CXX>:-fno-unwind-tables>
        $<$<COMPILE_LANGUAGE:CXX>:-fno-asynchronous-unwind-tables>
        -fno-ident
        -fno-math-errno
        -fomit-frame-pointer
    )

    target_link_options(fusehide PRIVATE
        -flto=full
        -Wl,--gc-sections
        -Wl,--icf=all
        -Wl,--exclude-libs,ALL
        -Wl,-s
        -Wl,--hash-style=gnu
        -Wl,--build-id=none
        -Wl,-Bsymbolic
    )
endif()

target_include_directories(
    fusehide
    PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
    third_party/xz-embedded
)

find_library(log-lib log)
find_library(dl-lib dl)
target_link_libraries(fusehide ${log-lib} ${dl-lib})


# Vector/LSPosed retains native_init's onModuleLoaded function pointer for
# the process lifetime and provides no callback unregistration. Physical
# Unhook alone cannot prove that a racing loader thread has stopped holding
# this module's callback PC. Keep its text/data mapped even after dlclose.
target_link_options(fusehide PRIVATE -Wl,-z,max-page-size=16384 -Wl,-z,nodelete)

# The fork exports a single "dobby" target; embed its static variant in libzygisk.so.
set(DOBBY_GENERATE_SHARED OFF CACHE BOOL "Build Dobby statically for Zygisk" FORCE)
if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(NearBranch ON CACHE BOOL "Require available ARM64 near trampoline backend" FORCE)
endif()
add_subdirectory(third_party/Dobby)
target_compile_definitions(dobby PRIVATE ANDROID_LOG_TAG="FuseHide" DOBBY_LOG_COMPONENT="Dobby")

add_library(
    zygisk
    SHARED
    local_atexit.cpp
    zygisk/module.cpp
    zygisk/lsposed_scope.cpp
    zygisk/dex_loader.cpp
    zygisk/dlopen_monitor.cpp
    zygisk/native_hook_adapter.cpp
    fusehide/elf/elf_utils.cpp
    third_party/xz-embedded/xz_dec_stream.c
    third_party/xz-embedded/xz_dec_lzma2.c
    third_party/xz-embedded/xz_crc32.c
)

target_compile_features(zygisk PRIVATE cxx_std_20)

target_compile_options(
    zygisk
    PRIVATE
    -Wall
    -Wextra
    -Werror
    -fvisibility=hidden
    $<$<COMPILE_LANGUAGE:CXX>:-fno-exceptions>
    $<$<COMPILE_LANGUAGE:CXX>:-fno-rtti>
)

target_include_directories(
    zygisk
    PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
    third_party/Dobby/include
    third_party/xz-embedded
    zygisk/include
)

target_link_libraries(zygisk dobby ${log-lib} ${dl-lib})
target_link_options(zygisk PRIVATE
    -Wl,-z,max-page-size=16384
    -Wl,--exclude-libs,ALL
)

# Some Zygisk loaders map modules themselves rather than using Bionic's
# dlopen. They may not register PT_TLS or resolve TLSDESC/DTPMOD relocations.
# Use compiler-rt's pthread-backed TLS for our module AND its static Dobby
# objects. libfusehide.so is loaded through Bionic and does not need this.
if(ANDROID)
    target_compile_options(zygisk PRIVATE -femulated-tls)
    target_compile_options(dobby PRIVATE
        -femulated-tls
        $<$<COMPILE_LANGUAGE:CXX>:-fno-exceptions>
    )
    add_custom_command(TARGET zygisk POST_BUILD
        COMMAND "${CMAKE_COMMAND}"
            "-DREADELF=${CMAKE_READELF}"
            "-DMODULE=$<TARGET_FILE:zygisk>"
            -P "${CMAKE_CURRENT_SOURCE_DIR}/verify_zygisk_tls.cmake"
        VERBATIM)
endif()


option(FUSEHIDE_NATIVE_HOOK_REVIEW_TEST "Build standalone native v2 ownership regression" OFF)
option(FUSEHIDE_LINKER_REVIEW_TEST "Build isolated Android do_dlopen smoke test" OFF)
option(FUSEHIDE_CALLBACK_LIFETIME_TEST "Build native module callback lifetime review" OFF)
if(FUSEHIDE_NATIVE_HOOK_REVIEW_TEST OR FUSEHIDE_LINKER_REVIEW_TEST OR
   FUSEHIDE_CALLBACK_LIFETIME_TEST)
    # Review tests are local-only and deliberately excluded from committed
    # sources and production artifacts. Diagnose missing local sources only
    # when a developer explicitly asks CMake to build those review targets.
    set(FUSEHIDE_LOCAL_REVIEW_TARGETS
        "${CMAKE_CURRENT_LIST_DIR}/../../../../tests/native/ReviewTargets.cmake")
    if(NOT EXISTS "${FUSEHIDE_LOCAL_REVIEW_TARGETS}")
        message(FATAL_ERROR
            "Local review tests are unavailable: ${FUSEHIDE_LOCAL_REVIEW_TARGETS}")
    endif()
    include("${FUSEHIDE_LOCAL_REVIEW_TARGETS}")
endif()
