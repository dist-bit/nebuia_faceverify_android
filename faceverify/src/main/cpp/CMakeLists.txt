cmake_minimum_required(VERSION 3.18.1)
project(nebuia_faceverify)

# ncnn precompilado (estático, con OpenMP) para arm64-v8a y armeabi-v7a.
set(ncnn_DIR ${CMAKE_SOURCE_DIR}/ncnn/${ANDROID_ABI}/lib/cmake/ncnn)
find_package(ncnn REQUIRED)

set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -O3 -fvisibility=hidden -fvisibility-inlines-hidden -fno-rtti -fno-exceptions -ffunction-sections -fdata-sections")

add_library(nebuia_faceverify SHARED face_detector.cpp)

# Alineación de páginas de 16 KB (requisito de Google Play para Android 15+).
target_link_options(nebuia_faceverify PRIVATE
        "-Wl,-z,max-page-size=16384"
        "-Wl,--gc-sections"
        "-Wl,--exclude-libs,ALL")

target_link_libraries(nebuia_faceverify ncnn android jnigraphics log)
