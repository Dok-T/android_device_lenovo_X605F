// SPDX-License-Identifier: Apache-2.0
// The steps before and after the networks are those of OpenCV (FaceDetectorYN, FaceRecognizerSF, Apache 2.0) and of
// Silent-Face-Anti-Spoofing (Minivision, Apache 2.0): the models were trained with them.
#include "face.h"

#include <algorithm>
#include <cmath>

namespace x605f {

namespace {

const float MIN_SCORE = 0.8f;
const int DETECT_SIDE = 320;

// Place of the five marks in the 112 x 112 picture that the recognition model expects
const float TEMPLATE[10] = {38.2946f, 51.6963f, 73.5318f, 51.5014f, 56.0252f, 71.7366f, 41.5493f, 92.3655f, 70.7299f,
        92.2041f};

inline float clamp01(float v) { return v < 0 ? 0 : v > 1 ? 1 : v; }

inline uint8_t byteOf(int v) { return v < 0 ? 0 : v > 255 ? 255 : uint8_t(v); }

float overlap(const Face& a, const Face& b) {
    const float w = std::min(a.x + a.width, b.x + b.width) - std::max(a.x, b.x);
    const float h = std::min(a.y + a.height, b.y + b.height) - std::max(a.y, b.y);
    if (w <= 0 || h <= 0) return 0;
    return w * h / (a.width * a.height + b.width * b.height - w * h);
}

}  // namespace

std::unique_ptr<FaceEngine> FaceEngine::create(Bytes detect, Bytes recognize, Bytes live27, Bytes live40,
        int threads) {
    std::unique_ptr<FaceEngine> engine(new FaceEngine);
    engine->pool.reset(new Pool(std::min(std::max(threads, 1), 8)));
    Pool* pool = engine->pool.get();
    engine->detector = Net::load(detect.data, detect.size, pool);
    engine->recognizer = Net::load(recognize.data, recognize.size, pool);
    engine->live27 = Net::load(live27.data, live27.size, pool);
    engine->live40 = Net::load(live40.data, live40.size, pool);
    if (!engine->detector || !engine->recognizer || !engine->live27 || !engine->live40) return nullptr;
    return engine;
}

bool FaceEngine::setPicture(const uint8_t* nv21, size_t size, int width, int height, int rotation) {
    if (width < 32 || height < 32 || width > 4096 || height > 4096 || width % 2 || height % 2) return false;
    if (size < size_t(width) * height * 3 / 2) return false;
    const bool turned = rotation == 90 || rotation == 270;
    pictureWidth = turned ? height : width;
    pictureHeight = turned ? width : height;
    picture.resize(size_t(pictureWidth) * pictureHeight * 3);
    const uint8_t* chroma = nv21 + size_t(width) * height;
    // Step in the target for one pixel to the right and one pixel down in the camera picture
    long start = 0, right = 3, down = long(pictureWidth) * 3;
    if (rotation == 90) {
        start = long(pictureWidth - 1) * 3, right = long(pictureWidth) * 3, down = -3;
    } else if (rotation == 180) {
        start = (long(pictureWidth) * pictureHeight - 1) * 3, right = -3, down = -long(pictureWidth) * 3;
    } else if (rotation == 270) {
        start = long(pictureHeight - 1) * pictureWidth * 3, right = -long(pictureWidth) * 3, down = 3;
    }
    pool->run(height / 32 + 1, [&](int part) {
        for (int y = part * 32; y < std::min(height, part * 32 + 32); y++) {
            const uint8_t* light = nv21 + size_t(y) * width;
            const uint8_t* color = chroma + size_t(y / 2) * width;
            uint8_t* target = picture.data() + start + down * y;
            for (int x = 0; x < width; x++, target += right) {
                const int v = color[x & ~1] - 128;
                const int u = color[x | 1] - 128;
                const int l = light[x] * 1024 + 512;
                target[0] = byteOf((l + 1815 * u) >> 10);
                target[1] = byteOf((l - 352 * u - 731 * v) >> 10);
                target[2] = byteOf((l + 1436 * v) >> 10);
            }
        }
    });
    return true;
}

bool FaceEngine::detect(Face* face) {
    if (picture.empty()) return false;
    const int shrink = std::max(1, (std::max(pictureWidth, pictureHeight) + DETECT_SIDE - 1) / DETECT_SIDE);
    const int width = pictureWidth / shrink;
    const int height = pictureHeight / shrink;
    const int fullWidth = (width + 31) / 32 * 32;
    const int fullHeight = (height + 31) / 32 * 32;
    Blob& in = detector->input(fullHeight, fullWidth);
    std::fill(in.data, in.data + in.size(), 0.0f);
    const float share = 1.0f / (shrink * shrink);
    for (int y = 0; y < height; y++) {
        for (int x = 0; x < width; x++) {
            int sum[3] = {0, 0, 0};
            for (int j = 0; j < shrink; j++) {
                const uint8_t* p = pixel(x * shrink, y * shrink + j);
                for (int i = 0; i < shrink; i++, p += 3) sum[0] += p[0], sum[1] += p[1], sum[2] += p[2];
            }
            float* target = in.data + (size_t(y) * fullWidth + x) * 4;
            for (int c = 0; c < 3; c++) target[c] = sum[c] * share;
        }
    }
    if (!detector->run()) return false;
    std::vector<Face> found;
    for (int level = 0; level < 3; level++) {
        const int stride = 8 << level;
        const Blob& known = detector->output(level * 4);
        const Blob& object = detector->output(level * 4 + 1);
        const Blob& box = detector->output(level * 4 + 2);
        const Blob& marks = detector->output(level * 4 + 3);
        for (int r = 0; r < known.height; r++) {
            for (int c = 0; c < known.width; c++) {
                const float score = sqrtf(clamp01(known.at(0, r, c)) * clamp01(object.at(0, r, c)));
                if (score < MIN_SCORE) continue;
                Face f;
                f.score = score;
                f.width = expf(box.at(2, r, c)) * stride * shrink;
                f.height = expf(box.at(3, r, c)) * stride * shrink;
                f.x = (c + box.at(0, r, c)) * stride * shrink - f.width / 2;
                f.y = (r + box.at(1, r, c)) * stride * shrink - f.height / 2;
                for (int m = 0; m < 5; m++) {
                    f.marks[m * 2] = (marks.at(m * 2, r, c) + c) * stride * shrink;
                    f.marks[m * 2 + 1] = (marks.at(m * 2 + 1, r, c) + r) * stride * shrink;
                }
                if (std::isfinite(f.width + f.height + f.x + f.y) && f.width > 1 && f.height > 1) found.push_back(f);
            }
        }
    }
    if (found.empty()) return false;
    // Several boxes for each face: the largest one gives the face, the best score gives the box
    const Face large = *std::max_element(found.begin(), found.end(), [](const Face& a, const Face& b) {
        return a.width * a.height < b.width * b.height;
    });
    *face = large;
    for (const Face& f : found) {
        if (f.score > face->score && overlap(f, large) > 0.3f) *face = f;
    }
    return true;
}

float FaceEngine::light(const Face& face) const {
    const int left = std::max(0, int(face.x)), right = std::min(pictureWidth, int(face.x + face.width));
    const int top = std::max(0, int(face.y)), bottom = std::min(pictureHeight, int(face.y + face.height));
    long sum = 0, count = 0;
    for (int y = top; y < bottom; y += 4) {
        for (int x = left; x < right; x += 4, count++) {
            const uint8_t* p = pixel(x, y);
            sum += p[0] + 2 * p[1] + p[2];
        }
    }
    return count ? float(sum) / (4 * count) : 0;
}

bool FaceEngine::measure(const Face& face, float* features) {
    // Rotation, size and shift that put the marks of the template on those of the face (least squares)
    float mx = 0, my = 0, tx = 0, ty = 0;
    for (int i = 0; i < 5; i++) {
        mx += face.marks[i * 2] / 5, my += face.marks[i * 2 + 1] / 5;
        tx += TEMPLATE[i * 2] / 5, ty += TEMPLATE[i * 2 + 1] / 5;
    }
    float same = 0, cross = 0, norm = 0;
    for (int i = 0; i < 5; i++) {
        const float sx = face.marks[i * 2] - mx, sy = face.marks[i * 2 + 1] - my;
        const float dx = TEMPLATE[i * 2] - tx, dy = TEMPLATE[i * 2 + 1] - ty;
        same += sx * dx + sy * dy;
        cross += sx * dy - sy * dx;
        norm += sx * sx + sy * sy;
    }
    const float length = same * same + cross * cross;
    if (!(norm > 1) || !(length > 1e-6f)) return false;
    // face to template: (a, b) = (same, cross) / norm. Here its inverse.
    const float a = same * norm / length, b = -cross * norm / length;
    Blob& in = recognizer->input(112, 112);
    for (int y = 0; y < 112; y++) {
        for (int x = 0; x < 112; x++) {
            const float ox = x - tx, oy = y - ty;
            const float px = a * ox - b * oy + mx, py = b * ox + a * oy + my;
            float* target = in.data + (size_t(y) * 112 + x) * 4;
            target[0] = target[1] = target[2] = target[3] = 0;
            const int x0 = int(floorf(px)), y0 = int(floorf(py));
            for (int corner = 0; corner < 4; corner++) {
                const int cx = x0 + (corner & 1), cy = y0 + (corner >> 1);
                if (cx < 0 || cy < 0 || cx >= pictureWidth || cy >= pictureHeight) continue;
                const float weight = (corner & 1 ? px - x0 : 1 - px + x0) * (corner >> 1 ? py - y0 : 1 - py + y0);
                const uint8_t* p = pixel(cx, cy);
                target[0] += weight * p[2], target[1] += weight * p[1], target[2] += weight * p[0];
            }
        }
    }
    if (!recognizer->run()) return false;
    const Blob& out = recognizer->output(0);
    if (out.channels != FEATURES) return false;
    float square = 0;
    for (int i = 0; i < FEATURES; i++) square += out.data[i] * out.data[i];
    if (!(square > 0) || !std::isfinite(square)) return false;
    for (int i = 0; i < FEATURES; i++) features[i] = out.data[i] / sqrtf(square);
    return true;
}

float FaceEngine::liveScore(Net& net, const Face& face, float scale) {
    // Square around the face, moved to stay inside the picture
    scale = std::min(scale, std::min((pictureHeight - 1) / face.height, (pictureWidth - 1) / face.width));
    float left = face.x + face.width / 2 - face.width * scale / 2;
    float top = face.y + face.height / 2 - face.height * scale / 2;
    float right = left + face.width * scale, bottom = top + face.height * scale;
    if (left < 0) right -= left, left = 0;
    if (top < 0) bottom -= top, top = 0;
    if (right > pictureWidth - 1) left -= right - pictureWidth + 1, right = pictureWidth - 1;
    if (bottom > pictureHeight - 1) top -= bottom - pictureHeight + 1, bottom = pictureHeight - 1;
    const int x0 = std::max(0, int(left)), y0 = std::max(0, int(top));
    const int cropWidth = std::min(int(right), pictureWidth - 1) - x0 + 1;
    const int cropHeight = std::min(int(bottom), pictureHeight - 1) - y0 + 1;
    if (cropWidth < 2 || cropHeight < 2) return -1;
    Blob& in = net.input(80, 80);
    for (int y = 0; y < 80; y++) {
        const float py = std::min(std::max((y + 0.5f) * cropHeight / 80 - 0.5f, 0.0f), cropHeight - 1.0f);
        const int row = std::min(int(py), cropHeight - 2);
        for (int x = 0; x < 80; x++) {
            const float px = std::min(std::max((x + 0.5f) * cropWidth / 80 - 0.5f, 0.0f), cropWidth - 1.0f);
            const int column = std::min(int(px), cropWidth - 2);
            const uint8_t* p = pixel(x0 + column, y0 + row);
            const uint8_t* q = pixel(x0 + column, y0 + row + 1);
            float* target = in.data + (size_t(y) * 80 + x) * 4;
            for (int c = 0; c < 3; c++) {
                const float up = p[c] + (p[c + 3] - p[c]) * (px - column);
                const float low = q[c] + (q[c + 3] - q[c]) * (px - column);
                target[c] = up + (low - up) * (py - row);
            }
            target[3] = 0;
        }
    }
    if (!net.run()) return -1;
    const Blob& out = net.output(0);
    if (out.channels != 3) return -1;
    const float top3 = std::max(out.data[0], std::max(out.data[1], out.data[2]));
    float sum = 0;
    for (int i = 0; i < 3; i++) sum += expf(out.data[i] - top3);
    return expf(out.data[1] - top3) / sum;
}

float FaceEngine::live(const Face& face) {
    const float near = liveScore(*live27, face, 2.7f);
    const float far = liveScore(*live40, face, 4.0f);
    return near < 0 || far < 0 ? -1 : (near + far) / 2;
}

}  // namespace x605f
