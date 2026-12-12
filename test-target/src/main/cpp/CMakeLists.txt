cmake_minimum_required(VERSION 3.22.1)
project(overlaykit_test_target LANGUAGES CXX)

add_library(target SHARED target.cpp)
target_compile_features(target PRIVATE cxx_std_17)
target_link_libraries(target PRIVATE ${CMAKE_DL_LIBS})
target_link_options(target PRIVATE "-Wl,-z,max-page-size=16384" "-Wl,-z,common-page-size=16384")
