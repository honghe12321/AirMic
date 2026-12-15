#pragma once
#include <algorithm>
#include <array>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <type_traits>

namespace ktv {
constexpr int wireRate = 48000, maxFrame = 480, tracks = 2;
static_assert(std::atomic<int>::is_always_lock_free && std::atomic<float>::is_always_lock_free);

inline float clean(float x) {
    return std::isfinite(x) ? std::clamp(x, -4.f, 4.f) : 0.f;
}

template<class T, unsigned N>
class Ring {
    static_assert(N && !(N & (N - 1)));
    std::array<T, N> slots{};
    alignas(64) std::atomic<unsigned> head{0};
    alignas(64) std::atomic<unsigned> tail{0};
public:
    bool push(const T& value) {
        const unsigned i = head.load(std::memory_order_relaxed);
        if (i - tail.load(std::memory_order_acquire) == N) return false;
        slots[i % N] = value;
        head.store(i + 1, std::memory_order_release);
        return true;
    }
    unsigned size() const { return head.load(std::memory_order_acquire) - tail.load(); }
    bool pop(T& value) {
        const unsigned i = tail.load(std::memory_order_relaxed);
        if (i == head.load(std::memory_order_acquire)) return false;
        value = slots[i % N];
        tail.store(i + 1, std::memory_order_release);
        return true;
    }
};

struct Frame {
    int generation = 0;
    int count = 0;
    int64_t number = 0; // extended sequence = sample timestamp / negotiated packet length
    int64_t arrivalUs = 0;
    int16_t pcm[maxFrame]{};
};

inline bool staleCapture(const Frame& f, int64_t nowUs) {
    return nowUs - f.arrivalUs > std::max(20000, int(f.count*1000000LL/wireRate*3));
}

// The input and output clocks can both differ from the wire clock.
class Resampler {
    double next = 0;
    float last = 0;
    bool started = false;
public:
    template<class Emit>
    void push(float x, double inputRate, Emit emit) {
        x = clean(x);
        if (!started) { last = x; started = true; }
        while (next < 1.0) {
            emit(last + float(next) * (x - last));
            next += inputRate / wireRate;
        }
        next -= 1;
        last = x;
    }
};

struct Counters {
    std::atomic<int> late{0}, reordered{0}, duplicate{0}, missed{0}, underrun{0}, overflow{0};
    std::atomic<int> depthUs{0}, goalUs{0}, jitterUs{0}, correctionPpm{0}, driftPpm{0};
    void reset() {
        late = reordered = duplicate = missed = underrun = overflow = 0;
        depthUs = goalUs = jitterUs = correctionPpm = driftPpm = 0;
    }
};

// Owned entirely by the output callback. No waiting for packets or retransmissions.
class Playout {
    static constexpr int capacity = 32;
    std::array<Frame, capacity> frames{};
    int64_t cursor = -1, highest = -1, arrival = 0, baseTime = 0, baseSeq = 0;
    int length = 240, pos = 0, target = 2, lossRun = 0, reserve = 0, stable = 0;
    bool running = false, missing = false;
    double phase = 0, jitter = 0, filteredError = 0, rateOffset = 0, drift = 0;
    float a = 0, b = 0, tail = 0, ramp = 0;
    Counters& stats;

    void seek(int64_t start) {
        cursor = start;
        pos = lossRun = 0;
        running = missing = false;
        ramp = tail = a = b = 0;
        phase = filteredError = rateOffset = 0;
        for (auto& f : frames) f.number = -1;
    }
    float pull() {
        if (!running) return 0;
        auto& frame = frames[cursor % capacity];
        if (!pos) {
            missing = frame.number != cursor;
            if (missing) {
                stats.missed++;
                if (++lossRun >= 3) {
                    stats.underrun++;
                    reserve = std::min(2, reserve+1);
                    stable = 0;
                    running = false;
                    cursor++;
                    ramp = 0;
                    return 0;
                }
            } else {
                if (lossRun) ramp = 0;
                lossRun = 0;
            }
        }
        if (missing) tail *= .96f;
        else {
            ramp = std::min(1.f, ramp + 1.f/96);
            tail = ramp * (frame.pcm[pos] / 32768.f);
        }
        if (++pos == length) { ++cursor; pos = 0; }
        return tail;
    }
public:
    explicit Playout(Counters& metrics) : stats(metrics) { reset(); }
    void reset() {
        seek(-1);
        highest = -1;
        baseTime = arrival = 0;
        jitter = drift = 0;
        target = 2;
        reserve = stable = 0;
        stats.reset();
    }
    void insert(const Frame& f) {
        const auto n = f.number;
        if (cursor < 0) { length = f.count; cursor = n; }
        if (n < cursor || (n == cursor && pos)) { stats.late++; return; }
        if (frames[n % capacity].number == n) { stats.duplicate++; return; }
        if (n < highest) stats.reordered++;
        const int duration = length * 1000000LL / wireRate;
        if (n > highest) {
            if (arrival && n == highest + 1) {
                const auto delta = std::abs(double(f.arrivalUs - arrival - duration));
                jitter += (std::min(delta, 50000.) - jitter) / 16;
                stats.jitterUs = int(jitter);
            }
            if (!baseTime || f.arrivalUs - arrival > 200000) {
                baseTime = f.arrivalUs;
                baseSeq = n;
            } else if (f.arrivalUs - baseTime >= 5000000) {
                const double skew = double((n - baseSeq) * duration) / (f.arrivalUs - baseTime) - 1;
                drift += .15 * (std::clamp(skew, -.002, .002) - drift);
                stats.driftPpm = int(drift * 1e6);
                baseTime = f.arrivalUs;
                baseSeq = n;
            }
            arrival = f.arrivalUs;
            highest = n;
            if (++stable >= 5000000 / duration) {
                stable = 0;
                if (reserve) --reserve;
            }
            target = std::clamp(2 + int(2 * jitter / duration), 2, 4) + reserve;
            stats.goalUs = target * duration;
        }
        // Bound latency after a stall. Never replay an old speech backlog.
        if (n - cursor >= std::min(capacity - 1, target + std::max(4, 24000 / duration))) {
            stats.overflow++;
            // A scheduling spike need not silence the next callback. Keep the newest
            // contiguous suffix if available. A real outage still needs a fresh start.
            int keep = 1;
            while (keep < target && n >= keep && frames[(n-keep)%capacity].number == n-keep)
                ++keep;
            if (keep == 1) seek(n);
            else {
                cursor = n - keep + 1;
                pos = lossRun = 0;
                tail = ramp = a = b = 0;
                phase = filteredError = rateOffset = 0;
                missing = false;
                running = keep == target;
            }
        }
        frames[n % capacity] = f;
    }
    void begin(int samples, int hz) {
        const auto available = cursor < 0 ? 0 : std::max<int64_t>(0, highest - cursor + 1);
        if (!running && available >= target) running = true;
        const double depth = double(available) - double(pos) / length;
        stats.depthUs = int(std::max(depth, 0.) * length * 1e6 / wireRate);
        if (!running) return;
        // Filter packet quantization before steering the fractional read position.
        double error = depth - target - .5 * samples * wireRate / hz / length + .5;
        filteredError += std::min(1., samples / (.45 * hz)) * (error - filteredError);
        const double desired = std::clamp(drift + filteredError * .0015, -.004, .004);
        rateOffset += std::min(1., samples / (.1 * hz)) * (desired - rateOffset);
        stats.correctionPpm = int(rateOffset * 1e6);
    }
    float sample(int outputRate) {
        const float result = a + (b - a) * float(phase);
        phase += wireRate * (1. + rateOffset) / outputRate;
        while (phase >= 1) { a = b; b = pull(); phase -= 1; }
        return result;
    }
};
} // namespace ktv
