# Recorder's transcription (docs/recorder.md, "Transcription"): whisper.cpp built from the pinned
# submodule, and the small JNI bridge in whisper_jni.cpp.
cmake_minimum_required(VERSION 3.22)
project(tessera_whisper C CXX)

# Reproducible builds (docs/fdroid.md): no absolute source or build paths in the binaries, so a
# rebuild in another folder gives the same bytes.
foreach(lang C CXX)
    set(CMAKE_${lang}_FLAGS "${CMAKE_${lang}_FLAGS} -ffile-prefix-map=${CMAKE_SOURCE_DIR}=. -ffile-prefix-map=${CMAKE_BINARY_DIR}=build")
endforeach()

set(BUILD_SHARED_LIBS ON CACHE BOOL "" FORCE)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(WHISPER_ALL_WARNINGS OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
# ggml's own thread pool; OpenMP would add another runtime library.
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)

if(ANDROID_ABI STREQUAL "arm64-v8a")
    # One CPU backend per feature level (ARMv8.0 up to ARMv9.2), each a library of its own;
    # whisper_jni.cpp loads the best one the phone can run.
    set(GGML_BACKEND_DL ON CACHE BOOL "" FORCE)
    set(GGML_CPU_ALL_VARIANTS ON CACHE BOOL "" FORCE)
else()
    # x86_64 (the emulator): one plain CPU backend built into libggml.
    set(GGML_BACKEND_DL OFF CACHE BOOL "" FORCE)
    set(GGML_CPU_ALL_VARIANTS OFF CACHE BOOL "" FORCE)
endif()

# ggml and whisper.cpp ask git for the commit and whether the tree is "dirty" and build that into
# the library, which differs between checkouts. Point them at `true` instead: no commit, never dirty.
find_program(TRUE_EXE true REQUIRED)
set(GIT_EXE "${TRUE_EXE}" CACHE FILEPATH "" FORCE)
set(GIT_EXECUTABLE "${TRUE_EXE}" CACHE FILEPATH "" FORCE)

add_subdirectory(whisper.cpp)

add_library(tessera_whisper SHARED whisper_jni.cpp)
target_link_libraries(tessera_whisper PRIVATE whisper ggml log)
