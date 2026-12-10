cmake_minimum_required(VERSION 3.22.1)
project(briandyy VERSION 0.1.0 LANGUAGES CXX)

add_library(briandyy SHARED native_ping.cpp)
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
