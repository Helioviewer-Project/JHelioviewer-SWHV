cmake_minimum_required(VERSION 3.20)
project(jhvj2k LANGUAGES C CXX)

set(ESAJPIP "" CACHE PATH "esajpip source directory")
# Build the client with the bridge's toolchain. The OpenJPEG decoder is part
# of the extended client, esajpip_client_wasm.
option(ESAJPIP_CLIENT_ONLY "Build the client without the server or tests" ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
add_subdirectory("${ESAJPIP}" client EXCLUDE_FROM_ALL)

add_library(jhvj2k SHARED jhv_j2k.cc jhv_opj.cc)
target_link_libraries(jhvj2k PRIVATE esajpip_client_wasm)
set_target_properties(jhvj2k PROPERTIES
    OUTPUT_NAME jhvj2k_opj
    CXX_STANDARD 11 CXX_STANDARD_REQUIRED ON CXX_EXTENSIONS OFF)
if(WIN32)
    set_target_properties(jhvj2k PROPERTIES PREFIX "")
endif()
# Match the client's LTO settings at the final link (including older GCC).
foreach(config RELEASE RELWITHDEBINFO MINSIZEREL)
    get_target_property(client_ipo esajpip_client_wasm INTERPROCEDURAL_OPTIMIZATION_${config})
    if(client_ipo)
        set_property(TARGET jhvj2k PROPERTY INTERPROCEDURAL_OPTIMIZATION_${config} ON)
    endif()
endforeach()
if(WIN32)
    if(NOT MINGW)
        message(FATAL_ERROR "JHV's Windows JPEG 2000 bridge requires the MinGW toolchain")
    endif()
    target_link_options(jhvj2k PRIVATE -static -static-libgcc -static-libstdc++
        -Wl,--no-insert-timestamp,--major-subsystem-version,5,--minor-subsystem-version,2)
endif()
if(APPLE)
    set_target_properties(jhvj2k PROPERTIES BUILD_WITH_INSTALL_RPATH TRUE INSTALL_RPATH "@loader_path")
elseif(UNIX)
    set_target_properties(jhvj2k PROPERTIES BUILD_WITH_INSTALL_RPATH TRUE INSTALL_RPATH "$ORIGIN")
    target_link_options(jhvj2k PRIVATE -Wl,-z,defs)
endif()
if(NOT MSVC)
    target_compile_options(jhvj2k PRIVATE -Wall -Wextra -Werror)
endif()
