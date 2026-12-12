cmake_minimum_required(VERSION 3.22.1)
project(briandyy VERSION 0.1.0 LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
option(ENGINE_HOST_TESTS "Build the Linux host fixture and tests" OFF)
option(ENGINE_FIXTURE_ACCESSORS "Export owned-buffer accessors for the test target" OFF)
option(ENGINE_ENABLE_HOOK "Link the ShadowHook backend on ARM ABIs" ON)

set(core_sources core/memory.cpp core/operations.cpp core/elf.cpp core/hook.cpp platform/module.cpp platform/live_memory.cpp)
if(ENGINE_HOST_TESTS)
    if(ANDROID OR NOT CMAKE_SYSTEM_NAME STREQUAL "Linux")
        message(FATAL_ERROR "ENGINE_HOST_TESTS requires a Linux host build")
    endif()
    add_library(engine_fixture SHARED ../../../tests/target/fixture.cpp)
    add_executable(engine_host_tests ../../../tests/host.cpp ${core_sources})
    target_include_directories(engine_host_tests PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
    target_link_libraries(engine_host_tests PRIVATE ${CMAKE_DL_LIBS})
    enable_testing()
    add_test(NAME engine_host_tests COMMAND engine_host_tests $<TARGET_FILE:engine_fixture>)
    return()
endif()

set(engine_hook_enabled OFF)
if(ENGINE_ENABLE_HOOK AND ANDROID_ABI MATCHES "^(arm64-v8a|armeabi-v7a)$")
    set(engine_hook_enabled ON)
endif()

add_library(briandyy SHARED native_ping.cpp native_bridge.cpp native_profile.cpp ${core_sources})
target_include_directories(briandyy PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
if(ENGINE_FIXTURE_ACCESSORS)
    target_sources(briandyy PRIVATE fixture_accessors.cpp)
endif()

if(engine_hook_enabled)
    find_package(shadowhook REQUIRED CONFIG)
    target_sources(briandyy PRIVATE native_hook.cpp platform/hook.cpp)
    target_link_libraries(briandyy PRIVATE shadowhook::shadowhook)
    target_compile_definitions(briandyy PRIVATE ENGINE_HAS_HOOK=1)
endif()

target_link_libraries(briandyy PRIVATE ${CMAKE_DL_LIBS})
set_target_properties(briandyy PROPERTIES
    OUTPUT_NAME briandyy
    CXX_VISIBILITY_PRESET hidden
)

target_compile_definitions(briandyy PRIVATE
    ENGINE_VERSION="${PROJECT_VERSION}"
    ENGINE_ABI="${ANDROID_ABI}"
)

target_link_options(briandyy PRIVATE
    "-Wl,-z,max-page-size=16384"
    "-Wl,-z,common-page-size=16384"
)
