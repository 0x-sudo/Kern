#include <android/bitmap.h>
#include <jni.h>
#include <tesseract/baseapi.h>
#include <tesseract/ocrclass.h>

#include <cstdint>
#include <cstring>
#include <exception>
#include <memory>
#include <vector>

extern "C" JNIEXPORT jbyteArray JNICALL
Java_ly_anoma_hex_VisionOcr_recognize(JNIEnv *env, jobject, jobject bitmap, jbyteArray model,
                                    jboolean singleLine) {
    try {
        AndroidBitmapInfo info{};
        if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS ||
            info.format != ANDROID_BITMAP_FORMAT_RGBA_8888 || !info.width || !info.height ||
            info.width > 2400 || info.height > 2400) {
            return nullptr;
        }

        std::vector<unsigned char> gray(static_cast<size_t>(info.width) * info.height);
        void *pixels = nullptr;
        if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS) {
            return nullptr;
        }
        for (uint32_t y = 0; y < info.height; ++y) {
            auto row = static_cast<const unsigned char *>(pixels) + y * info.stride;
            for (uint32_t x = 0; x < info.width; ++x) {
                auto p = row + 4 * x;
                // Android stores premultiplied RGB. Composite transparent pixels on white.
                gray[y * info.width + x] = (77 * p[0] + 150 * p[1] + 29 * p[2]) / 256 + 255 - p[3];
            }
        }
        AndroidBitmap_unlockPixels(env, bitmap);

        const jsize modelSize = env->GetArrayLength(model);
        std::vector<char> data(modelSize);
        env->GetByteArrayRegion(model, 0, modelSize, reinterpret_cast<jbyte *>(data.data()));
        if (env->ExceptionCheck()) {
            return nullptr;
        }

        tesseract::TessBaseAPI tess;
        if (tess.Init(data.data(), modelSize, "eng", tesseract::OEM_LSTM_ONLY,
                      nullptr, 0, nullptr, nullptr, false, nullptr) != 0) {
            return nullptr;
        }
        tess.SetPageSegMode(singleLine ? tesseract::PSM_SINGLE_LINE : tesseract::PSM_AUTO);
        tess.SetImage(gray.data(), info.width, info.height, 1, info.width);
        tess.SetSourceResolution(150);
        tesseract::ETEXT_DESC monitor;
        monitor.set_deadline_msecs(15000);
        if (tess.Recognize(&monitor) != 0) {
            return nullptr;
        }
        const std::unique_ptr<char[]> text(tess.GetUTF8Text());
        if (!text || monitor.deadline_exceeded()) {
            return nullptr;
        }
        const auto size = static_cast<jsize>(std::strlen(text.get()));
        auto result = env->NewByteArray(size);
        if (result) {
            env->SetByteArrayRegion(result, 0, size, reinterpret_cast<const jbyte *>(text.get()));
        }
        return result;
    } catch (const std::exception &) {
        return nullptr;
    }
}
