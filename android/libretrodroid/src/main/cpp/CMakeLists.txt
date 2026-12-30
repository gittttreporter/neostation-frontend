cmake_minimum_required(VERSION 3.13.2)

# now build app's shared lib
set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -std=c++17 -Wall")

add_definitions("-DVFS_FRONTEND -DHAVE_STRL")

# Pinned sources, fetched at build time: oboe and libretro-common at the commits
# LibretroDroid's submodules point to, and rcheevos (RetroAchievements).
include(FetchContent)
FetchContent_Declare(oboe
        URL https://github.com/google/oboe/archive/b15f5e39c01a7ada306d959e5129620b145fb8b4.tar.gz
        URL_HASH SHA256=bc605cc0cee75126ab22443a4b4eb3d2b69d0bdc3caf07450659a11798fcb4a1)
FetchContent_Declare(libretrocommon
        URL https://github.com/libretro/libretro-common/archive/b0c348ea5543c4d7fb0bc479258aa6988b20c0c9.tar.gz
        URL_HASH SHA256=d6a1d65898b067132a66ef69a15ff59c7fb752da69f7744d9e17260c8c9b60b9
        SOURCE_DIR ${CMAKE_BINARY_DIR}/_deps/libretro-common)
FetchContent_Declare(rcheevos
        URL https://github.com/RetroAchievements/rcheevos/archive/1433173220a7eaede6a9ed7a18e94117be1821e0.tar.gz
        URL_HASH SHA256=da635153d2dab228f3a3ef672bae56a7a6e5f57f1aacd420133521c5d3768cec)

# Reads CHD disc images, so they can be identified for achievements.
FetchContent_Declare(libchdr
        URL https://github.com/rtissera/libchdr/archive/72db197125ab29f1ef3bec4066884ec0e10851c8.tar.gz
        URL_HASH SHA256=e4978b4701cba7e429789c8db51af32c8b0032f85f51c140def49556eafd867d)
set(CHDR_WANT_TESTS OFF CACHE BOOL "" FORCE)
set(WITH_SYSTEM_ZLIB ON CACHE BOOL "" FORCE)

FetchContent_MakeAvailable(oboe libchdr)
# These two have no CMake project of their own.
foreach(dependency libretrocommon rcheevos)
    FetchContent_GetProperties(${dependency})
    if(NOT ${dependency}_POPULATED)
        FetchContent_Populate(${dependency})
    endif()
endforeach()

include_directories(${oboe_SOURCE_DIR}/include ${oboe_SOURCE_DIR}/src)
include_directories(${libretrocommon_SOURCE_DIR}/include)

file(GLOB RCHEEVOS_SOURCES
        ${rcheevos_SOURCE_DIR}/src/*.c
        ${rcheevos_SOURCE_DIR}/src/rcheevos/*.c
        ${rcheevos_SOURCE_DIR}/src/rapi/*.c
        ${rcheevos_SOURCE_DIR}/src/rhash/*.c)
include_directories(${rcheevos_SOURCE_DIR}/include ${rcheevos_SOURCE_DIR}/src)
add_definitions(-DRC_CLIENT_SUPPORTS_HASH)

set (LIBRETRO_COMMON
        ${libretrocommon_SOURCE_DIR}/vfs/vfs_implementation.c
        ${libretrocommon_SOURCE_DIR}/string/stdstring.c
        ${libretrocommon_SOURCE_DIR}/encodings/encoding_utf.c
        ${libretrocommon_SOURCE_DIR}/file/file_path.c
        ${libretrocommon_SOURCE_DIR}/time/rtime.c
)

add_library(libretrodroid SHARED
        libretrodroidjni.h
        libretrodroidjni.cpp
        libretrodroid.h
        libretrodroid.cpp
        log.h
        core.h
        core.cpp
        sharedcontext.h
        sharedcontext.cpp
        video.h
        video.cpp
        immersivemode.h
        immersivemode.cpp
        videolayout.h
        videolayout.cpp
        renderers/renderer.h
        renderers/renderer.cpp
        renderers/es3/es3utils.h
        renderers/es3/es3utils.cpp
        renderers/es3/framebufferrenderer.h
        renderers/es3/framebufferrenderer.cpp
        renderers/es2/imagerendereres2.h
        renderers/es2/imagerendereres2.cpp
        renderers/es3/imagerendereres3.h
        renderers/es3/imagerendereres3.cpp
        audio.h
        audio.cpp
        resamplers/resampler.h
        resamplers/linearresampler.h
        resamplers/linearresampler.cpp
        resamplers/sincresampler.h
        resamplers/sincresampler.cpp
        fpssync.h
        fpssync.cpp
        environment.h
        environment.cpp
        input.h
        input.cpp
        shadermanager.h
        shadermanager.cpp
        rumble.h
        rumble.cpp
        rumblestate.h
        rumblestate.cpp
        utils/javautils.h
        utils/javautils.cpp
        utils/utils.cpp
        utils/utils.h
        utils/jnistring.h
        utils/jnistring.cpp
        utils/libretrodroidexception.h
        utils/libretrodroidexception.cpp
        utils/rect.h
        utils/rect.cpp
        errorcodes.h
        errorcodes.cpp
        vfs/vfs.h
        vfs/vfs.cpp
        vfs/vfsinterfacenegotiation.h
        vfs/vfsfile.h
        vfs/vfsfile.cpp
        vfs/fdwrapper.h
        vfs/fdwrapper.cpp
        microphone/microphone.h
        microphone/microphone.cpp
        microphone/microphoneinterface.h
        microphone/microphoneinterface.cpp
        achievements.h
        achievements.cpp
        discreader.h
        discreader.cpp
        rewind.h
        rewind.cpp
        ${LIBRETRO_COMMON}
        ${RCHEEVOS_SOURCES}
)

# libretro-common ships older libchdr headers, so these must be searched first.
target_include_directories(libretrodroid BEFORE PRIVATE ${libchdr_SOURCE_DIR}/include)

# Support 16k pages for Android 15
target_link_options(libretrodroid PRIVATE "-Wl,-z,max-page-size=16384")

# add lib dependencies
target_link_libraries(libretrodroid
                      android
                      log 
                      EGL
                      oboe
                      z
                      chdr-static
                      GLESv3
)
