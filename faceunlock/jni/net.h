// SPDX-License-Identifier: Apache-2.0
// Small neural network engine for the four face models. It only knows the operations that they use.
// Pictures are stored by groups of four channels: data[group][row][column][4].
#pragma once

#include <cstddef>
#include <cstdint>
#include <functional>
#include <memory>
#include <vector>

namespace x605f {

// Runs a loop on the threads of the pool and on the calling thread
class Pool {
public:
    explicit Pool(int threads);
    ~Pool();
    void run(int count, const std::function<void(int)>& body);

private:
    struct State;
    std::unique_ptr<State> state;
};

struct Blob {
    int channels = 0;
    int height = 0;
    int width = 0;
    float* data = nullptr;

    int groups() const { return (channels + 3) / 4; }
    size_t size() const { return size_t(groups()) * height * width * 4; }
    float at(int channel, int row, int column) const {
        return data[(size_t(channel / 4) * height * width + size_t(row) * width + column) * 4 + channel % 4];
    }
};

class Net {
public:
    ~Net();

    // Returns null when the file is not a valid model
    static std::unique_ptr<Net> load(const uint8_t* file, size_t size, Pool* pool);

    // Picture to fill before run(): 3 channels, the fourth float of each pixel stays at 0
    Blob& input(int height, int width);
    bool run();
    const Blob& output(int index) const { return blobs[outputs[index]]; }

private:
    struct Op;

    Net();
    float* take(size_t floats);
    void give(float* data);
    bool resize(Blob& blob, int channels, int height, int width);
    bool runConv1(const Op& op, const Blob& in, Blob& out);
    bool runConv(const Op& op, const Blob& in, Blob& out);
    bool runConvDw(const Op& op, const Blob& in, Blob& out);
    bool runFc(const Op& op, const Blob& in, Blob& out);

    Pool* pool = nullptr;
    std::vector<Op> ops;
    std::vector<Blob> blobs;
    std::vector<int> outputs;
    std::vector<int> lastUse;

    struct Memory {
        std::unique_ptr<float[]> data;
        size_t floats;
        bool busy;
    };
    std::vector<Memory> memory;
};

}  // namespace x605f
