cmake_minimum_required(VERSION 3.20)
project(JNISpice LANGUAGES C)

set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(CMAKE_MSVC_RUNTIME_LIBRARY MultiThreaded)
set(CMAKE_C_STANDARD 90)
set(CMAKE_C_EXTENSIONS OFF)

foreach(part IN ITEMS cspice csupport tutils_c)
    file(GLOB files "${JNISPICE_SOURCE}/src/${part}/*.c")
    add_library(${part} STATIC ${files})
    target_include_directories(${part} PRIVATE "${JNISPICE_SOURCE}/include")
endforeach()

file(GLOB wrapper_sources "${JNISPICE_SOURCE}/src/JNISpice/*.c")
add_library(JNISpice SHARED ${wrapper_sources})
target_include_directories(JNISpice PRIVATE
    "${JNISPICE_JDK_INCLUDE}"
    "${JNISPICE_JDK_INCLUDE}/${JNISPICE_JDK_PLATFORM}"
    "${JNISPICE_SOURCE}/include"
    "${JNISPICE_SOURCE}/src/tutils_c")
target_link_libraries(JNISpice PRIVATE tutils_c csupport cspice)

if(WIN32)
    foreach(part IN ITEMS cspice csupport tutils_c JNISpice)
        target_compile_definitions(${part} PRIVATE _COMPLEX_DEFINED MSDOS NON_ANSI_STDIO)
        target_compile_options(${part} PRIVATE /O2)
    endforeach()
    foreach(part IN ITEMS cspice tutils_c JNISpice)
        target_compile_definitions(${part} PRIVATE OMIT_BLANK_CC)
    endforeach()
    # NAIF builds this machine limits routine without optimization.
    set_source_files_properties("${JNISPICE_SOURCE}/src/cspice/zzsecprt.c" PROPERTIES COMPILE_OPTIONS /Od)
    target_link_options(JNISpice PRIVATE /SUBSYSTEM:WINDOWS,6.00)
else()
    foreach(part IN ITEMS cspice csupport tutils_c)
        target_compile_definitions(${part} PRIVATE NON_UNIX_STDIO)
        target_compile_options(${part} PRIVATE -O2)
    endforeach()
    target_compile_options(JNISpice PRIVATE -O0)
    target_link_libraries(JNISpice PRIVATE m)
    if(APPLE)
        target_compile_definitions(JNISpice PRIVATE _REENTRANT)
        foreach(part IN ITEMS cspice csupport tutils_c JNISpice)
            target_compile_options(${part} PRIVATE -Wno-deprecated-non-prototype)
        endforeach()
    else()
        target_link_options(JNISpice PRIVATE -Wl,--no-undefined)
    endif()
endif()

file(WRITE "${CMAKE_BINARY_DIR}/compiler.txt" "${CMAKE_C_COMPILER_ID} ${CMAKE_C_COMPILER_VERSION}\n")
install(TARGETS JNISpice LIBRARY DESTINATION . RUNTIME DESTINATION .)
