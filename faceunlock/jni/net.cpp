// SPDX-License-Identifier: Apache-2.0
#include "net.h"

#include <algorithm>
#include <cmath>
#include <condition_variable>
#include <cstring>
#include <mutex>
#include <thread>

#ifdef __aarch64__
#include <arm_neon.h>
#endif

namespace x605f {

namespace {

typedef float Vec __attribute__((vector_size(16)));

inline Vec get(const float* p) {
    Vec v;
    memcpy(&v, p, sizeof(v));
    return v;
}

inline void put(float* p, Vec v) { memcpy(p, &v, sizeof(v)); }

inline Vec splat(float f) { return Vec{f, f, f, f}; }

// sum += k0 * x[0] + k1 * x[1] + k2 * x[2] + k3 * x[3]
inline Vec addFour(Vec sum, Vec k0, Vec k1, Vec k2, Vec k3, Vec x) {
#ifdef __aarch64__
    float32x4_t s = (float32x4_t) sum;
    const float32x4_t v = (float32x4_t) x;
    s = vfmaq_laneq_f32(s, (float32x4_t) k0, v, 0);
    s = vfmaq_laneq_f32(s, (float32x4_t) k1, v, 1);
    s = vfmaq_laneq_f32(s, (float32x4_t) k2, v, 2);
    s = vfmaq_laneq_f32(s, (float32x4_t) k3, v, 3);
    return (Vec) s;
#else
    return sum + k0 * splat(x[0]) + k1 * splat(x[1]) + k2 * splat(x[2]) + k3 * splat(x[3]);
#endif
}

inline Vec addProduct(Vec sum, Vec a, Vec b) {
#ifdef __aarch64__
    return (Vec) vfmaq_f32((float32x4_t) sum, (float32x4_t) a, (float32x4_t) b);
#else
    return sum + a * b;
#endif
}

inline Vec larger(Vec a, Vec b) {
#ifdef __aarch64__
    return (Vec) vmaxq_f32((float32x4_t) a, (float32x4_t) b);
#else
    Vec r;
    for (int i = 0; i < 4; i++) r[i] = a[i] > b[i] ? a[i] : b[i];
    return r;
#endif
}

inline Vec smaller(Vec a, Vec b) { return -larger(-a, -b); }

enum Kind { CONV1 = 1, CONVDW, CONV, POOL, UP, ADD, GAP, MULC, FC, SIGMOID, SCALE };
enum Activation { NONE, RELU, PRELU };

const int MAX_SIDE = 2048;
const int MAX_CHANNELS = 1 << 17;

}  // namespace

struct Pool::State {
    std::mutex lock;
    std::condition_variable wake;
    std::condition_variable finished;
    std::vector<std::thread> threads;
    const std::function<void(int)>* body = nullptr;
    int count = 0;
    int next = 0;
    int busy = 0;
    uint64_t round = 0;
    bool stop = false;

    // Called with the lock
    void work(std::unique_lock<std::mutex>& hold) {
        busy++;
        while (next < count) {
            const int index = next++;
            const std::function<void(int)>* current = body;
            hold.unlock();
            (*current)(index);
            hold.lock();
        }
        if (--busy == 0) finished.notify_all();
    }
};

Pool::Pool(int threads) : state(new State) {
    for (int i = 1; i < threads; i++) {
        state->threads.emplace_back([this] {
            std::unique_lock<std::mutex> hold(state->lock);
            uint64_t seen = 0;
            while (true) {
                state->wake.wait(hold, [&] { return state->stop || state->round != seen; });
                if (state->stop) return;
                seen = state->round;
                state->work(hold);
            }
        });
    }
}

Pool::~Pool() {
    {
        std::lock_guard<std::mutex> hold(state->lock);
        state->stop = true;
    }
    state->wake.notify_all();
    for (std::thread& thread : state->threads) thread.join();
}

void Pool::run(int count, const std::function<void(int)>& body) {
    if (count <= 1 || state->threads.empty()) {
        for (int i = 0; i < count; i++) body(i);
        return;
    }
    std::unique_lock<std::mutex> hold(state->lock);
    state->body = &body;
    state->count = count;
    state->next = 0;
    state->round++;
    state->wake.notify_all();
    state->work(hold);
    state->finished.wait(hold, [&] { return state->busy == 0 && state->next >= state->count; });
    state->body = nullptr;
    state->count = 0;
}

struct Net::Op {
    int kind, in0, in1, out;
    int cin, cout, kernel, stride, pad, activation;
    std::vector<float> weights;  // in the order that the matching run function reads
    std::vector<float> bias;     // padded to a multiple of four, like the slopes
    std::vector<float> slope;
    std::vector<float> scale;
    std::vector<int8_t> small;   // 8 bit weights of the fully connected layers

    Vec finish(Vec v, int group) const {
        if (activation == RELU) return larger(v, Vec{0, 0, 0, 0});
        if (activation == PRELU) {
            const Vec zero = {0, 0, 0, 0};
            return larger(v, zero) + smaller(v, zero) * get(&slope[group * 4]);
        }
        return v;
    }
};

Net::Net() = default;
Net::~Net() = default;

std::unique_ptr<Net> Net::load(const uint8_t* file, size_t size, Pool* pool) {
    size_t at = 0;
    auto read = [&](void* target, size_t bytes) {
        if (bytes > size - at) return false;
        memcpy(target, file + at, bytes);
        at += bytes;
        return true;
    };
    char magic[4];
    int32_t head[3];
    if (!read(magic, 4) || memcmp(magic, "XFN1", 4) != 0 || !read(head, sizeof(head))) return nullptr;
    if (head[0] < 2 || head[0] > 1000 || head[1] < 1 || head[1] > 1000 || head[2] < 1 || head[2] > 32) return nullptr;
    std::unique_ptr<Net> net(new Net);
    net->pool = pool;
    net->blobs.resize(head[0]);
    net->lastUse.assign(head[0], -1);
    for (int i = 0; i < head[2]; i++) {
        int32_t id;
        if (!read(&id, 4) || id < 1 || id >= head[0]) return nullptr;
        net->outputs.push_back(id);
    }
    for (int i = 0; i < head[1]; i++) {
        int32_t v[11];
        if (!read(v, sizeof(v))) return nullptr;
        Op op;
        op.kind = v[0], op.in0 = v[1], op.in1 = v[2], op.out = v[3], op.cin = v[4], op.cout = v[5];
        op.kernel = v[6], op.stride = v[7], op.pad = v[8], op.activation = v[9];
        const bool two = op.kind == ADD || op.kind == MULC;
        if (op.kind < CONV1 || op.kind > SCALE || op.in0 < 0 || op.in0 >= head[0] || op.out < 1 || op.out >= head[0] ||
                (two && (op.in1 < 0 || op.in1 >= head[0])) || op.activation < NONE || op.activation > PRELU) {
            return nullptr;
        }
        net->lastUse[op.in0] = i;
        if (two) net->lastUse[op.in1] = i;
        if (op.kind == CONV1 || op.kind == CONVDW || op.kind == CONV || op.kind == FC || op.kind == SCALE) {
            if (op.cin < 1 || op.cin > MAX_CHANNELS || op.cout < 1 || op.cout > MAX_CHANNELS || op.kernel < 1 ||
                    op.kernel > 7 || op.stride < 1 || op.stride > 2 || op.pad < 0 || op.pad >= 7) {
                return nullptr;
            }
            const int area = op.kernel * op.kernel;
            const bool single = op.kind == CONVDW || op.kind == SCALE;
            const size_t row = size_t(single ? 1 : op.cin) * area;
            const size_t total = row * op.cout;
            const int groups = (op.cout + 3) / 4;
            if (total > (64u << 20)) return nullptr;
            std::vector<float> plain;
            if (v[10]) {
                op.scale.resize(op.cout);
                op.small.resize(total);
                if (!read(op.scale.data(), op.scale.size() * 4) || !read(op.small.data(), total)) return nullptr;
                at += (4 - total % 4) % 4;
                if (at > size) return nullptr;
                if (op.kind != FC) {
                    plain.resize(total);
                    for (size_t j = 0; j < total; j++) plain[j] = op.small[j] * op.scale[j / row];
                    op.small.clear();
                    op.small.shrink_to_fit();
                }
            } else {
                plain.resize(total);
                if (!read(plain.data(), total * 4)) return nullptr;
            }
            op.bias.assign(groups * 4, 0.0f);
            if (!read(op.bias.data(), size_t(op.cout) * 4)) return nullptr;
            if (op.activation == PRELU) {
                op.slope.assign(groups * 4, 0.0f);
                if (!read(op.slope.data(), size_t(op.cout) * 4)) return nullptr;
            }
            if (op.kind == CONV1 || op.kind == CONV) {
                // [group of outputs][kernel position][group of inputs][input lane][output lane]
                const int inGroups = (op.cin + 3) / 4;
                op.weights.assign(size_t(groups) * area * inGroups * 16, 0.0f);
                for (int o = 0; o < op.cout; o++) {
                    for (int c = 0; c < op.cin; c++) {
                        for (int k = 0; k < area; k++) {
                            op.weights[(((size_t(o / 4) * area + k) * inGroups + c / 4) * 4 + c % 4) * 4 + o % 4] =
                                    plain[(size_t(o) * op.cin + c) * area + k];
                        }
                    }
                }
            } else if (op.kind == CONVDW || op.kind == SCALE) {
                op.weights.assign(size_t(groups) * area * 4, 0.0f);
                for (int o = 0; o < op.cout; o++) {
                    for (int k = 0; k < area; k++) {
                        op.weights[(size_t(o / 4) * area + k) * 4 + o % 4] = plain[size_t(o) * area + k];
                    }
                }
            } else {
                if (op.cin % 4) return nullptr;
                op.weights.swap(plain);
            }
        }
        net->ops.push_back(std::move(op));
    }
    for (int id : net->outputs) net->lastUse[id] = head[1];
    return net;
}

float* Net::take(size_t floats) {
    Memory* best = nullptr;
    for (Memory& m : memory) {
        if (!m.busy && m.floats >= floats && (!best || m.floats < best->floats)) best = &m;
    }
    if (!best) {
        memory.push_back({std::unique_ptr<float[]>(new float[floats]), floats, false});
        best = &memory.back();
    }
    best->busy = true;
    return best->data.get();
}

void Net::give(float* data) {
    for (Memory& m : memory) {
        if (m.data.get() == data) m.busy = false;
    }
}

bool Net::resize(Blob& blob, int channels, int height, int width) {
    if (channels < 1 || height < 1 || width < 1 || height > MAX_SIDE || width > MAX_SIDE) return false;
    blob.channels = channels;
    blob.height = height;
    blob.width = width;
    blob.data = take(blob.size());
    return true;
}

Blob& Net::input(int height, int width) {
    for (Memory& m : memory) m.busy = false;
    resize(blobs[0], 3, height, width);
    return blobs[0];
}

bool Net::runConv1(const Op& op, const Blob& in, Blob& out) {
    if (in.channels != op.cin || op.stride != 1 || op.pad != 0) return false;
    if (!resize(out, op.cout, in.height, in.width)) return false;
    const int pixels = in.height * in.width;
    const int inGroups = in.groups();
    const int blocks = pixels / 8;
    // Eight pixels of every input channel side by side, then the last pixels one by one
    float* packed = take(size_t(pixels) * inGroups * 4);
    pool->run(blocks, [&](int b) {
        float* target = packed + size_t(b) * inGroups * 32;
        for (int g = 0; g < inGroups; g++) {
            memcpy(target + g * 32, in.data + (size_t(g) * pixels + b * 8) * 4, 32 * sizeof(float));
        }
    });
    for (int p = blocks * 8; p < pixels; p++) {
        float* target = packed + size_t(p) * inGroups * 4;
        for (int g = 0; g < inGroups; g++) memcpy(target + g * 4, in.data + (size_t(g) * pixels + p) * 4, 16);
    }
    pool->run(out.groups(), [&](int o) {
        const float* kernel = &op.weights[size_t(o) * inGroups * 16];
        const Vec bias = get(&op.bias[o * 4]);
        float* target = out.data + size_t(o) * pixels * 4;
        for (int b = 0; b < blocks; b++) {
            const float* x = packed + size_t(b) * inGroups * 32;
            const float* k = kernel;
            Vec s0 = bias, s1 = bias, s2 = bias, s3 = bias, s4 = bias, s5 = bias, s6 = bias, s7 = bias;
            for (int g = 0; g < inGroups; g++, x += 32, k += 16) {
                const Vec k0 = get(k), k1 = get(k + 4), k2 = get(k + 8), k3 = get(k + 12);
                s0 = addFour(s0, k0, k1, k2, k3, get(x));
                s1 = addFour(s1, k0, k1, k2, k3, get(x + 4));
                s2 = addFour(s2, k0, k1, k2, k3, get(x + 8));
                s3 = addFour(s3, k0, k1, k2, k3, get(x + 12));
                s4 = addFour(s4, k0, k1, k2, k3, get(x + 16));
                s5 = addFour(s5, k0, k1, k2, k3, get(x + 20));
                s6 = addFour(s6, k0, k1, k2, k3, get(x + 24));
                s7 = addFour(s7, k0, k1, k2, k3, get(x + 28));
            }
            const Vec sums[8] = {s0, s1, s2, s3, s4, s5, s6, s7};
            for (int i = 0; i < 8; i++) put(target + (b * 8 + i) * 4, op.finish(sums[i], o));
        }
        for (int p = blocks * 8; p < pixels; p++) {
            const float* x = packed + size_t(p) * inGroups * 4;
            const float* k = kernel;
            Vec sum = bias;
            for (int g = 0; g < inGroups; g++, x += 4, k += 16) {
                sum = addFour(sum, get(k), get(k + 4), get(k + 8), get(k + 12),
                        get(x));
            }
            put(target + p * 4, op.finish(sum, o));
        }
    });
    give(packed);
    return true;
}

bool Net::runConv(const Op& op, const Blob& in, Blob& out) {
    const int k = op.kernel;
    if (in.channels != op.cin) return false;
    if (!resize(out, op.cout, (in.height + 2 * op.pad - k) / op.stride + 1,
                (in.width + 2 * op.pad - k) / op.stride + 1)) {
        return false;
    }
    const int inGroups = in.groups();
    const size_t plane = size_t(in.height) * in.width;
    pool->run(out.groups(), [&](int o) {
        const float* kernel = &op.weights[size_t(o) * k * k * inGroups * 16];
        const Vec bias = get(&op.bias[o * 4]);
        float* target = out.data + size_t(o) * out.height * out.width * 4;
        for (int y = 0; y < out.height; y++) {
            for (int x = 0; x < out.width; x++, target += 4) {
                Vec sum = bias;
                for (int ky = 0; ky < k; ky++) {
                    const int row = y * op.stride - op.pad + ky;
                    if (row < 0 || row >= in.height) continue;
                    for (int kx = 0; kx < k; kx++) {
                        const int column = x * op.stride - op.pad + kx;
                        if (column < 0 || column >= in.width) continue;
                        const float* w = kernel + size_t(ky * k + kx) * inGroups * 16;
                        for (int g = 0; g < inGroups; g++, w += 16) {
                            sum = addFour(sum, get(w), get(w + 4), get(w + 8),
                                    get(w + 12),
                                    get(in.data + (g * plane + size_t(row) * in.width + column) * 4));
                        }
                    }
                }
                put(target, op.finish(sum, o));
            }
        }
    });
    return true;
}

bool Net::runConvDw(const Op& op, const Blob& in, Blob& out) {
    const int k = op.kernel;
    if (in.channels != op.cin || op.cin != op.cout) return false;
    if (!resize(out, op.cout, (in.height + 2 * op.pad - k) / op.stride + 1,
                (in.width + 2 * op.pad - k) / op.stride + 1)) {
        return false;
    }
    const int width = in.width + 2 * op.pad;
    const int height = in.height + 2 * op.pad;
    const int groups = in.groups();
    const size_t plane = size_t(width) * height * 4;
    float* padded = op.pad ? take(plane * groups) : nullptr;
    pool->run(groups, [&](int g) {
        const float* source = in.data + size_t(g) * in.height * in.width * 4;
        if (op.pad) {
            float* target = padded + g * plane;
            memset(target, 0, plane * sizeof(float));
            for (int y = 0; y < in.height; y++) {
                memcpy(target + (size_t(y + op.pad) * width + op.pad) * 4, source + size_t(y) * in.width * 4,
                        size_t(in.width) * 16);
            }
            source = target;
        }
        const float* kernel = &op.weights[size_t(g) * k * k * 4];
        const Vec bias = get(&op.bias[g * 4]);
        float* target = out.data + size_t(g) * out.height * out.width * 4;
        if (k == 3) {
            Vec w[9];
            for (int i = 0; i < 9; i++) w[i] = get(kernel + i * 4);
            for (int y = 0; y < out.height; y++) {
                const float* r0 = source + size_t(y * op.stride) * width * 4;
                const float* r1 = r0 + width * 4;
                const float* r2 = r1 + width * 4;
                const int step = op.stride * 4;
                for (int x = 0; x < out.width; x++, r0 += step, r1 += step, r2 += step, target += 4) {
                    Vec a = addProduct(bias, w[0], get(r0));
                    Vec b = w[1] * get(r0 + 4);
                    a = addProduct(a, w[2], get(r0 + 8));
                    b = addProduct(b, w[3], get(r1));
                    a = addProduct(a, w[4], get(r1 + 4));
                    b = addProduct(b, w[5], get(r1 + 8));
                    a = addProduct(a, w[6], get(r2));
                    b = addProduct(b, w[7], get(r2 + 4));
                    a = addProduct(a, w[8], get(r2 + 8));
                    put(target, op.finish(a + b, g));
                }
            }
            return;
        }
        for (int y = 0; y < out.height; y++) {
            for (int x = 0; x < out.width; x++, target += 4) {
                Vec sum = bias;
                for (int i = 0; i < k * k; i++) {
                    sum = addProduct(sum, get(kernel + i * 4), get(source
                            + (size_t(y * op.stride + i / k) * width + x * op.stride + i % k) * 4));
                }
                put(target, op.finish(sum, g));
            }
        }
    });
    if (padded) give(padded);
    return true;
}

bool Net::runFc(const Op& op, const Blob& in, Blob& out) {
    if (in.size() != size_t(op.cin)) return false;
    if (!resize(out, op.cout, 1, 1)) return false;
    memset(out.data, 0, out.size() * sizeof(float));
    pool->run(op.cout, [&](int o) {
        const float* x = in.data;
        Vec sum = {0, 0, 0, 0};
        float result;
        if (!op.small.empty()) {
            const int8_t* w = &op.small[size_t(o) * op.cin];
            for (int i = 0; i < op.cin; i += 4) {
#ifdef __aarch64__
                int32_t four;
                memcpy(&four, w + i, 4);
                const int16x8_t half = vmovl_s8(vreinterpret_s8_s32(vdup_n_s32(four)));
                const Vec weight = (Vec) vcvtq_f32_s32(vmovl_s16(vget_low_s16(half)));
#else
                const Vec weight = {float(w[i]), float(w[i + 1]), float(w[i + 2]), float(w[i + 3])};
#endif
                sum = addProduct(sum, weight, get(x + i));
            }
            result = (sum[0] + sum[1] + sum[2] + sum[3]) * op.scale[o];
        } else {
            const float* w = &op.weights[size_t(o) * op.cin];
            for (int i = 0; i < op.cin; i += 4) sum = addProduct(sum, get(w + i), get(x + i));
            result = sum[0] + sum[1] + sum[2] + sum[3];
        }
        out.data[o] = result + op.bias[o];
    });
    for (int g = 0; g < out.groups(); g++) {
        put(out.data + g * 4, op.finish(get(out.data + g * 4), g));
    }
    return true;
}

bool Net::run() {
    for (size_t i = 0; i < ops.size(); i++) {
        const Op& op = ops[i];
        const Blob in = blobs[op.in0];
        Blob& out = blobs[op.out];
        if (!in.data) return false;
        const int pixels = in.height * in.width;
        bool good = true;
        switch (op.kind) {
            case CONV1:
                good = runConv1(op, in, out);
                break;
            case CONVDW:
                good = runConvDw(op, in, out);
                break;
            case CONV:
                good = runConv(op, in, out);
                break;
            case FC:
                good = runFc(op, in, out);
                break;
            case POOL:
                good = resize(out, in.channels, in.height / 2, in.width / 2);
                if (!good) break;
                for (int g = 0; g < in.groups(); g++) {
                    float* target = out.data + size_t(g) * out.height * out.width * 4;
                    for (int y = 0; y < out.height; y++) {
                        const float* r0 = in.data + (size_t(g) * pixels + size_t(y) * 2 * in.width) * 4;
                        const float* r1 = r0 + in.width * 4;
                        for (int x = 0; x < out.width; x++, r0 += 8, r1 += 8, target += 4) {
                            put(target, larger(larger(get(r0), get(r0 + 4)),
                                    larger(get(r1), get(r1 + 4))));
                        }
                    }
                }
                break;
            case UP:
                good = resize(out, in.channels, in.height * 2, in.width * 2);
                if (!good) break;
                for (int g = 0; g < in.groups(); g++) {
                    float* target = out.data + size_t(g) * out.height * out.width * 4;
                    for (int y = 0; y < out.height; y++) {
                        const float* row = in.data + (size_t(g) * pixels + size_t(y / 2) * in.width) * 4;
                        for (int x = 0; x < out.width; x++, target += 4) put(target, get(row + x / 2 * 4));
                    }
                }
                break;
            case ADD: {
                const Blob other = blobs[op.in1];
                good = other.data && other.channels == in.channels && other.height == in.height
                        && other.width == in.width && resize(out, in.channels, in.height, in.width);
                if (!good) break;
                for (size_t j = 0; j < in.size(); j += 4) {
                    put(out.data + j, get(in.data + j) + get(other.data + j));
                }
                break;
            }
            case GAP:
                good = resize(out, in.channels, 1, 1);
                if (!good) break;
                for (int g = 0; g < in.groups(); g++) {
                    Vec sum = {0, 0, 0, 0};
                    for (int p = 0; p < pixels; p++) {
                        sum += get(in.data + (size_t(g) * pixels + p) * 4);
                    }
                    put(out.data + g * 4, sum * splat(1.0f / pixels));
                }
                break;
            case MULC: {
                const Blob factor = blobs[op.in1];
                good = factor.data && factor.channels == in.channels && factor.height == 1 && factor.width == 1
                        && resize(out, in.channels, in.height, in.width);
                if (!good) break;
                for (int g = 0; g < in.groups(); g++) {
                    const Vec f = get(factor.data + g * 4);
                    for (int p = 0; p < pixels; p++) {
                        const size_t j = (size_t(g) * pixels + p) * 4;
                        put(out.data + j, get(in.data + j) * f);
                    }
                }
                break;
            }
            case SIGMOID:
                good = resize(out, in.channels, in.height, in.width);
                if (!good) break;
                for (size_t j = 0; j < in.size(); j++) out.data[j] = 1.0f / (1.0f + expf(-in.data[j]));
                break;
            case SCALE:
                good = in.channels == op.cout && resize(out, in.channels, in.height, in.width);
                if (!good) break;
                for (int g = 0; g < in.groups(); g++) {
                    const Vec a = get(&op.weights[g * 4]);
                    const Vec b = get(&op.bias[g * 4]);
                    for (int p = 0; p < pixels; p++) {
                        const size_t j = (size_t(g) * pixels + p) * 4;
                        put(out.data + j, addProduct(b, a, get(in.data + j)));
                    }
                }
                break;
        }
        if (!good) return false;
        if (lastUse[op.in0] == int(i)) give(in.data);
        if ((op.kind == ADD || op.kind == MULC) && lastUse[op.in1] == int(i)) give(blobs[op.in1].data);
    }
    return true;
}

}  // namespace x605f
