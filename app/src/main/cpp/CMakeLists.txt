cmake_minimum_required(VERSION 3.22.1)
project(openshelf_djvu CXX)

# DjVuLibre predates C++17 (it still uses `register`).
set(CMAKE_CXX_STANDARD 14)
set(CMAKE_CXX_EXTENSIONS ON)

file(GLOB DJVU_SOURCES CONFIGURE_DEPENDS ${CMAKE_CURRENT_SOURCE_DIR}/djvulibre/*.cpp)
add_library(djvu STATIC ${DJVU_SOURCES} djvu_stubs.cpp)
target_include_directories(djvu PUBLIC ${CMAKE_CURRENT_SOURCE_DIR}/djvulibre)
target_compile_definitions(djvu PRIVATE HAVE_CONFIG_H)
target_include_directories(djvu PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/djvulibre)
target_compile_options(djvu PRIVATE -O2 -w -Wno-register -fexceptions -frtti)

add_library(shelfdjvu SHARED djvu_jni.cpp)
target_compile_options(shelfdjvu PRIVATE -O2 -fexceptions)
target_link_libraries(shelfdjvu djvu jnigraphics log)
target_link_options(shelfdjvu PRIVATE "-Wl,-z,max-page-size=16384")

# PDFium: prebuilt from chromium sources (pdfium-binaries), fetched and checksum-verified by Gradle.
if(NOT PDFIUM_DIR)
    message(FATAL_ERROR "PDFIUM_DIR is not set")
endif()
if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(PDFIUM_ABI arm64)
elseif(ANDROID_ABI STREQUAL "armeabi-v7a")
    set(PDFIUM_ABI arm)
elseif(ANDROID_ABI STREQUAL "x86_64")
    set(PDFIUM_ABI x64)
elseif(ANDROID_ABI STREQUAL "x86")
    set(PDFIUM_ABI x86)
endif()
add_library(pdfium SHARED IMPORTED)
set_target_properties(pdfium PROPERTIES
    IMPORTED_LOCATION ${PDFIUM_DIR}/${PDFIUM_ABI}/lib/libpdfium.so
    INTERFACE_INCLUDE_DIRECTORIES ${PDFIUM_DIR}/${PDFIUM_ABI}/include)

add_library(shelfpdf SHARED pdf_jni.cpp)
target_compile_options(shelfpdf PRIVATE -O2 -fexceptions)
target_link_libraries(shelfpdf pdfium jnigraphics log)
target_link_options(shelfpdf PRIVATE "-Wl,-z,max-page-size=16384")
