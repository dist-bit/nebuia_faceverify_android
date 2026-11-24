// Detector de rostro en el dispositivo (RFB-320 sobre ncnn).
//
// Solo dice si hay un rostro y dónde está, para el control de calidad antes de
// enviar la foto. La prueba de vida y la comparación 1:1 las hace el servidor.

#include <android/asset_manager_jni.h>
#include <android/bitmap.h>
#include <jni.h>

#include <algorithm>
#include <array>
#include <cmath>
#include <mutex>
#include <vector>

#include "cpu.h"
#include "net.h"

namespace {

constexpr int kInputSize = 320;
constexpr float kCenterVariance = 0.1f;
constexpr float kSizeVariance = 0.2f;
constexpr float kIouThreshold = 0.5f;

const float kMean[3] = {127.f, 127.f, 127.f};
const float kNorm[3] = {1.f / 128.f, 1.f / 128.f, 1.f / 128.f};

const std::vector<std::vector<float>> kMinBoxes = {
        {10.f, 16.f, 24.f},
        {32.f, 48.f},
        {64.f, 96.f},
        {128.f, 192.f, 256.f}};
const std::vector<float> kStrides = {8.f, 16.f, 32.f, 64.f};

struct Box {
    float x1, y1, x2, y2, score;
};

inline float clip01(float v) { return v < 0.f ? 0.f : (v > 1.f ? 1.f : v); }

class FaceDetector {
public:
    bool load(AAssetManager *mgr) {
        net_.opt.use_packing_layout = true;
        net_.opt.num_threads = std::max(1, std::min(ncnn::get_big_cpu_count(), 4));
        if (net_.load_param(mgr, "nebuia_fv_face.param") != 0) return false;
        if (net_.load_model(mgr, "nebuia_fv_face.bin") != 0) return false;
        buildPriors();
        return true;
    }

    std::vector<Box> detect(JNIEnv *env, jobject bitmap, float threshold) {
        std::vector<Box> out;
        AndroidBitmapInfo info;
        if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS) return out;
        if (info.format != ANDROID_BITMAP_FORMAT_RGBA_8888) return out;

        const float imgW = static_cast<float>(info.width);
        const float imgH = static_cast<float>(info.height);

        ncnn::Mat in = ncnn::Mat::from_android_bitmap_resize(
                env, bitmap, ncnn::Mat::PIXEL_RGB, kInputSize, kInputSize);
        if (in.empty()) return out;
        in.substract_mean_normalize(kMean, kNorm);

        ncnn::Extractor ex = net_.create_extractor();
        ex.input("input", in);
        ncnn::Mat scores;
        ncnn::Mat boxes;
        if (ex.extract("scores", scores) != 0 || ex.extract("boxes", boxes) != 0) return out;

        const float *s = scores.channel(0);
        const float *b = boxes.channel(0);
        std::vector<Box> candidates;
        const size_t n = priors_.size();
        for (size_t i = 0; i < n; i++) {
            const float score = s[i * 2 + 1];
            if (score < threshold) continue;
            const auto &p = priors_[i];
            const float cx = b[i * 4] * kCenterVariance * p[2] + p[0];
            const float cy = b[i * 4 + 1] * kCenterVariance * p[3] + p[1];
            const float w = std::exp(b[i * 4 + 2] * kSizeVariance) * p[2];
            const float h = std::exp(b[i * 4 + 3] * kSizeVariance) * p[3];
            candidates.push_back({
                    clip01(cx - w / 2.f) * imgW,
                    clip01(cy - h / 2.f) * imgH,
                    clip01(cx + w / 2.f) * imgW,
                    clip01(cy + h / 2.f) * imgH,
                    clip01(score)});
        }
        blendingNms(candidates, out);
        return out;
    }

private:
    void buildPriors() {
        priors_.clear();
        for (size_t idx = 0; idx < kStrides.size(); idx++) {
            const float stride = kStrides[idx];
            const int fm = static_cast<int>(std::ceil(kInputSize / stride));
            const float scale = kInputSize / stride;
            for (int j = 0; j < fm; j++) {
                for (int i = 0; i < fm; i++) {
                    const float cx = (i + 0.5f) / scale;
                    const float cy = (j + 0.5f) / scale;
                    for (float k : kMinBoxes[idx]) {
                        const float wh = k / kInputSize;
                        priors_.push_back({clip01(cx), clip01(cy), clip01(wh), clip01(wh)});
                    }
                }
            }
        }
    }

    static void blendingNms(std::vector<Box> &input, std::vector<Box> &output) {
        std::sort(input.begin(), input.end(),
                  [](const Box &a, const Box &b) { return a.score > b.score; });
        std::vector<char> merged(input.size(), 0);
        for (size_t i = 0; i < input.size(); i++) {
            if (merged[i]) continue;
            std::vector<Box> group{input[i]};
            merged[i] = 1;
            const float area0 = (input[i].x2 - input[i].x1 + 1) * (input[i].y2 - input[i].y1 + 1);
            for (size_t j = i + 1; j < input.size(); j++) {
                if (merged[j]) continue;
                const float ix0 = std::max(input[i].x1, input[j].x1);
                const float iy0 = std::max(input[i].y1, input[j].y1);
                const float ix1 = std::min(input[i].x2, input[j].x2);
                const float iy1 = std::min(input[i].y2, input[j].y2);
                const float iw = ix1 - ix0 + 1;
                const float ih = iy1 - iy0 + 1;
                if (iw <= 0 || ih <= 0) continue;
                const float inter = iw * ih;
                const float area1 = (input[j].x2 - input[j].x1 + 1) * (input[j].y2 - input[j].y1 + 1);
                if (inter / (area0 + area1 - inter) > kIouThreshold) {
                    merged[j] = 1;
                    group.push_back(input[j]);
                }
            }
            float total = 0.f;
            for (const auto &g : group) total += std::exp(g.score);
            Box blended{0, 0, 0, 0, 0};
            for (const auto &g : group) {
                const float rate = std::exp(g.score) / total;
                blended.x1 += g.x1 * rate;
                blended.y1 += g.y1 * rate;
                blended.x2 += g.x2 * rate;
                blended.y2 += g.y2 * rate;
                blended.score += g.score * rate;
            }
            output.push_back(blended);
        }
    }

    ncnn::Net net_;
    std::vector<std::array<float, 4>> priors_;
};

std::mutex gMutex;
FaceDetector *gDetector = nullptr;

}  // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_distbit_faceverify_internal_NativeFaceDetector_nativeInit(
        JNIEnv *env, jobject /*thiz*/, jobject assetManager) {
    std::lock_guard<std::mutex> lock(gMutex);
    if (gDetector != nullptr) return JNI_TRUE;
    AAssetManager *mgr = AAssetManager_fromJava(env, assetManager);
    if (mgr == nullptr) return JNI_FALSE;
    auto *detector = new FaceDetector();
    if (!detector->load(mgr)) {
        delete detector;
        return JNI_FALSE;
    }
    gDetector = detector;
    return JNI_TRUE;
}

// Devuelve [x1, y1, x2, y2, score] por cada rostro, en pixeles del bitmap.
JNIEXPORT jfloatArray JNICALL
Java_com_distbit_faceverify_internal_NativeFaceDetector_nativeDetect(
        JNIEnv *env, jobject /*thiz*/, jobject bitmap, jfloat threshold) {
    std::vector<Box> boxes;
    {
        std::lock_guard<std::mutex> lock(gMutex);
        if (gDetector != nullptr) boxes = gDetector->detect(env, bitmap, threshold);
    }
    jfloatArray result = env->NewFloatArray(static_cast<jsize>(boxes.size() * 5));
    if (result == nullptr) return nullptr;
    std::vector<float> flat;
    flat.reserve(boxes.size() * 5);
    for (const auto &b : boxes) {
        flat.insert(flat.end(), {b.x1, b.y1, b.x2, b.y2, b.score});
    }
    if (!flat.empty()) {
        env->SetFloatArrayRegion(result, 0, static_cast<jsize>(flat.size()), flat.data());
    }
    return result;
}

JNIEXPORT void JNICALL
Java_com_distbit_faceverify_internal_NativeFaceDetector_nativeRelease(
        JNIEnv * /*env*/, jobject /*thiz*/) {
    std::lock_guard<std::mutex> lock(gMutex);
    delete gDetector;
    gDetector = nullptr;
}

}  // extern "C"
