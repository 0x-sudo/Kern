include(ExternalProject)

# llama.cpp has its own ggml targets. Build them out of tree, then hide all archive symbols.
find_program(HEXREWRITE_PATCH patch REQUIRED)
set(HEXREWRITE_FLAGS "${HEX_LTO} -fvisibility=hidden -ffunction-sections -fdata-sections")
ExternalProject_Add(hexrewrite_llama
    URL https://codeload.github.com/ggml-org/llama.cpp/tar.gz/2776db6c810cc08b44b68326204a6c6a228ad4ff
    URL_HASH SHA256=e22832e560a8a4f49a974cd373fd1c8ed62b64c486fbf9647ec966503f42c119
    TLS_VERIFY ON
    PATCH_COMMAND ${HEXREWRITE_PATCH} -p1 -N -t -F0 -i ${CMAKE_CURRENT_LIST_DIR}/llama-static-android.patch
    CMAKE_ARGS
        -DCMAKE_TOOLCHAIN_FILE=${CMAKE_TOOLCHAIN_FILE}
        -DANDROID_ABI=${ANDROID_ABI}
        -DANDROID_PLATFORM=${ANDROID_PLATFORM}
        -DANDROID_STL=${ANDROID_STL}
        -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=${ANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES}
        -DCMAKE_MAKE_PROGRAM=${CMAKE_MAKE_PROGRAM}
        -DCMAKE_BUILD_TYPE=Release
        -DCMAKE_POSITION_INDEPENDENT_CODE=ON
        "-DCMAKE_C_FLAGS=${HEXREWRITE_FLAGS}"
        "-DCMAKE_CXX_FLAGS=${HEXREWRITE_FLAGS} -fvisibility-inlines-hidden"
        -DBUILD_SHARED_LIBS=OFF -DLLAMA_BUILD_COMMON=OFF -DLLAMA_BUILD_TESTS=OFF
        -DLLAMA_BUILD_TOOLS=OFF -DLLAMA_BUILD_EXAMPLES=OFF -DLLAMA_BUILD_SERVER=OFF
        -DLLAMA_CURL=OFF -DLLAMA_HTTPLIB=OFF
        -DGGML_BACKEND_DL=OFF -DGGML_NATIVE=OFF -DGGML_OPENMP=OFF -DGGML_LLAMAFILE=OFF
        -DGGML_BLAS=OFF -DGGML_ACCELERATE=OFF
        -DGGML_CPU_ARM_ARCH=armv8-a
    INSTALL_COMMAND ""
    BUILD_BYPRODUCTS <BINARY_DIR>/src/libllama.a <BINARY_DIR>/ggml/src/libggml.a
        <BINARY_DIR>/ggml/src/libggml-cpu.a <BINARY_DIR>/ggml/src/libggml-base.a)
ExternalProject_Get_Property(hexrewrite_llama SOURCE_DIR BINARY_DIR)

add_library(hexrewrite SHARED hexrewrite.cpp)
add_dependencies(hexrewrite hexrewrite_llama)
target_compile_features(hexrewrite PRIVATE cxx_std_17)
target_compile_options(hexrewrite PRIVATE -fexceptions)
target_include_directories(hexrewrite PRIVATE ${SOURCE_DIR}/include ${SOURCE_DIR}/ggml/include)
target_link_libraries(hexrewrite PRIVATE -Wl,--start-group
    ${BINARY_DIR}/src/libllama.a ${BINARY_DIR}/ggml/src/libggml.a
    ${BINARY_DIR}/ggml/src/libggml-cpu.a ${BINARY_DIR}/ggml/src/libggml-base.a
    -Wl,--end-group android log dl)
target_link_options(hexrewrite PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL)
add_custom_command(TARGET hexrewrite POST_BUILD VERBATIM
    COMMAND ${CMAKE_COMMAND} -DNM=${CMAKE_NM} -DLIB=$<TARGET_FILE:hexrewrite>
        -P ${CMAKE_CURRENT_LIST_DIR}/../check-imports.cmake)
