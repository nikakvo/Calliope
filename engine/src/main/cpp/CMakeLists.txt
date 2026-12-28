cmake_minimum_required(VERSION 3.22)
project(calliope_jni CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Prebuilt by native/build-libpiper.sh
set(PREBUILT_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/${ANDROID_ABI})
set(PIPER_INCLUDE ${CMAKE_CURRENT_SOURCE_DIR}/../../../../native/out/include)
if(NOT EXISTS ${PREBUILT_DIR}/libpiper.so OR NOT EXISTS ${PIPER_INCLUDE}/piper.h)
  message(FATAL_ERROR "libpiper is missing: run native/build-libpiper.sh first")
endif()

add_library(piper SHARED IMPORTED)
set_target_properties(piper PROPERTIES IMPORTED_LOCATION ${PREBUILT_DIR}/libpiper.so)

add_library(calliope_jni SHARED calliope_jni.cpp onnx_split.cpp)
target_include_directories(calliope_jni PRIVATE ${PIPER_INCLUDE})
target_compile_options(calliope_jni PRIVATE -Wall -Wextra -O2)
target_link_libraries(calliope_jni piper log)
target_link_options(calliope_jni PRIVATE "-Wl,-z,max-page-size=16384")

# Glas BG and TinyVoca voices, directly on ONNX Runtime
if(NOT EXISTS ${PIPER_INCLUDE}/onnxruntime/onnxruntime_cxx_api.h)
  message(FATAL_ERROR "ONNX Runtime headers are missing: run native/build-libpiper.sh first")
endif()
add_library(onnxruntime SHARED IMPORTED)
set_target_properties(onnxruntime PROPERTIES IMPORTED_LOCATION ${PREBUILT_DIR}/libonnxruntime.so)
add_library(calliope_glas SHARED glas_jni.cpp glas_voice.cpp tiny_jni.cpp tiny_voice.cpp tiny_question.cpp)
target_include_directories(calliope_glas PRIVATE ${PIPER_INCLUDE}/onnxruntime)
target_compile_options(calliope_glas PRIVATE -Wall -Wextra -O2)
target_link_libraries(calliope_glas onnxruntime)
target_link_options(calliope_glas PRIVATE "-Wl,-z,max-page-size=16384")

# fastText language identification (vendored MIT sources, model fetched by native/fetch-langid.sh)
file(GLOB FASTTEXT_SRC ${CMAKE_CURRENT_SOURCE_DIR}/third_party/fasttext/*.cc)
add_library(calliope_lid SHARED lid_jni.cpp ${FASTTEXT_SRC})
target_include_directories(calliope_lid PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/third_party/fasttext)
# v0.9.2 sources miss <cstdint> (newer standard libraries no longer pull it in)
target_compile_options(calliope_lid PRIVATE -O2 -w -include cstdint)
target_link_options(calliope_lid PRIVATE "-Wl,-z,max-page-size=16384")
