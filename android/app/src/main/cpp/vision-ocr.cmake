function(add_hex_vision_ocr)
    set(CMAKE_POLICY_DEFAULT_CMP0077 NEW)
    # Use static, hidden dependencies so the app's native import/export checks still apply.
    set(vision_cpp "${CMAKE_CURRENT_LIST_DIR}")
    set(BUILD_SHARED_LIBS OFF)
    set(CMAKE_POSITION_INDEPENDENT_CODE ON)
    set(SW_BUILD OFF)
    set(ENABLE_PNG OFF)
    set(ENABLE_GIF OFF)
    set(ENABLE_JPEG OFF)
    set(ENABLE_TIFF OFF)
    set(ENABLE_WEBP OFF)
    set(ENABLE_OPENJPEG OFF)
    set(ENABLE_ZLIB OFF)

    FetchContent_Declare(vision_leptonica
        URL https://codeload.github.com/DanBloomberg/leptonica/tar.gz/refs/tags/1.86.0
        URL_HASH SHA256=b4447faf61a8786a9b211d58d4103d85d47fd3a5dd418d5a6bc525d41db54ccc
        TLS_VERIFY ON
        PATCH_COMMAND ${PATCH_EXECUTABLE} -p1 -N -t -F0 -i ${vision_cpp}/vision-leptonica-no-shell.patch)
    FetchContent_Populate(vision_leptonica)
    add_subdirectory(${vision_leptonica_SOURCE_DIR} ${vision_leptonica_BINARY_DIR} EXCLUDE_FROM_ALL)
    target_include_directories(leptonica INTERFACE
        $<BUILD_INTERFACE:${vision_leptonica_SOURCE_DIR}/src>
        $<BUILD_INTERFACE:${vision_leptonica_BINARY_DIR}/src>)

    set(GRAPHICS_DISABLED ON)
    set(BUILD_TRAINING_TOOLS OFF)
    set(INSTALL_CONFIGS OFF)
    set(OPENMP_BUILD OFF)
    set(ENABLE_NATIVE OFF)
    set(DISABLE_TIFF ON)
    set(DISABLE_ARCHIVE ON)
    set(DISABLE_CURL ON)
    set(ENABLE_CCACHE OFF)
    set(ENABLE_PRECOMPILED_HEADERS OFF)

    FetchContent_Declare(vision_tesseract
        URL https://codeload.github.com/tesseract-ocr/tesseract/tar.gz/refs/tags/5.5.2
        URL_HASH SHA256=6235ea0dae45ea137f59c09320406f5888383741924d98855bd2ce0d16b54f21
        TLS_VERIFY ON
        PATCH_COMMAND ${PATCH_EXECUTABLE} -p1 -N -t -F0 -i ${vision_cpp}/vision-tesseract-android.patch)
    FetchContent_Populate(vision_tesseract)
    add_subdirectory(${vision_tesseract_SOURCE_DIR} ${vision_tesseract_BINARY_DIR} EXCLUDE_FROM_ALL)

    add_library(hexvision SHARED "${vision_cpp}/hexvision.cpp")
    target_include_directories(hexvision PRIVATE ${vision_tesseract_BINARY_DIR}/include)
    target_compile_features(hexvision PRIVATE cxx_std_17)
    target_link_libraries(hexvision PRIVATE libtesseract jnigraphics)
    target_link_options(hexvision PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL)
    add_custom_command(TARGET hexvision POST_BUILD VERBATIM
        COMMAND ${CMAKE_COMMAND} -DNM=${CMAKE_NM} -DLIB=$<TARGET_FILE:hexvision> -P ${vision_cpp}/check-imports.cmake)
endfunction()

add_hex_vision_ocr()
