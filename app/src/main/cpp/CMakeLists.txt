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
