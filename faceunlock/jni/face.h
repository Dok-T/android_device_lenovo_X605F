// SPDX-License-Identifier: Apache-2.0
// Finds the face in a camera picture, measures it and tells a real face from a photo.
#pragma once

#include <memory>
#include <vector>

#include "net.h"

namespace x605f {

struct Face {
    float score;
    float x, y, width, height;  // pixels of the upright picture
    float marks[10];            // right eye, left eye, nose, right and left corner of the mouth: x, y
};

struct Bytes {
    const uint8_t* data;
    size_t size;
};

class FaceEngine {
public:
    static const int FEATURES = 128;

    // Returns null when a model is damaged
    static std::unique_ptr<FaceEngine> create(Bytes detect, Bytes recognize, Bytes live27, Bytes live40, int threads);

    // Camera picture in NV21, turned clockwise by 0, 90, 180 or 270 degrees to put it upright
    bool setPicture(const uint8_t* nv21, size_t size, int width, int height, int rotation);
    int width() const { return pictureWidth; }
    int height() const { return pictureHeight; }

    // The largest face
    bool detect(Face* face);
    // Mean light of the face, 0 to 255
    float light(const Face& face) const;
    // Vector of length 1: the product of two vectors is the likeness of two faces
    bool measure(const Face& face, float* features);
    // 0 for a photo or a screen, 1 for a real face, below 0 on error
    float live(const Face& face);

private:
    float liveScore(Net& net, const Face& face, float scale);
    const uint8_t* pixel(int x, int y) const { return &picture[(size_t(y) * pictureWidth + x) * 3]; }

    std::unique_ptr<Pool> pool;
    std::unique_ptr<Net> detector, recognizer, live27, live40;
    std::vector<uint8_t> picture;  // blue, green, red
    int pictureWidth = 0;
    int pictureHeight = 0;
};

}  // namespace x605f
