# SPDX-License-Identifier: GPL-3.0-or-later

cmake_minimum_required(VERSION 3.22.1)
project(phosphorvis)

add_library(phosphorvis SHARED phosphor_projectm.cpp)

add_library(projectM-4 SHARED IMPORTED)
set_target_properties(projectM-4 PROPERTIES IMPORTED_LOCATION
    ${CMAKE_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}/libprojectM-4.so)

add_library(projectM-4-playlist SHARED IMPORTED)
set_target_properties(projectM-4-playlist PROPERTIES IMPORTED_LOCATION
    ${CMAKE_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}/libprojectM-4-playlist.so)

find_library(log-lib log)
find_library(gles-lib GLESv3)

target_link_options(phosphorvis PRIVATE "-Wl,-z,max-page-size=16384")
target_link_libraries(phosphorvis projectM-4 projectM-4-playlist ${gles-lib} ${log-lib})
