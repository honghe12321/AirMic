#pragma once
#include "Stream.hpp"
#include <complex>

namespace ktv {
constexpr float pi = 3.14159265359f;

enum class Shape { HighPass, LowPass, Notch, Peak, LowShelf, HighShelf };

class Biquad {
    float b0 = 1, b1 = 0, b2 = 0, a1 = 0, a2 = 0, x1 = 0, x2 = 0;
public:
    void configure(Shape shape, int hz, float frequency, float q = .707f, float db = 0) {
        const float w = 2*pi * std::clamp(frequency, 10.f, .48f*hz) / hz;
        const float c = std::cos(w), alpha = std::sin(w)/(2*std::clamp(q,.2f,40.f));
        const float A = std::pow(10.f, std::clamp(db,-12.f,12.f)/40);
        float d = 1+alpha;
        a1 = -2*c; a2 = 1-alpha;
        if (shape == Shape::Notch) {
            b0 = b2 = 1; b1 = -2*c;
        } else if (shape == Shape::Peak) {
            b0 = 1+alpha*A; b1 = -2*c; b2 = 1-alpha*A;
            d = 1+alpha/A; a2 = 1-alpha/A;
        } else if (shape == Shape::HighPass || shape == Shape::LowPass) {
            float sign = shape == Shape::HighPass ? -1.f : 1.f;
            b0 = b2 = .5f*(1-sign*c); b1 = sign*2*b0;
        } else {
            float s = shape == Shape::LowShelf ? 1.f : -1.f;
            float p = A+1, m = A-1, t = 2*std::sqrt(A)*alpha;
            b0 = A*(p-s*m*c+t); b1 = 2*A*(s*m-p*c); b2 = A*(p-s*m*c-t);
            d = p+s*m*c+t; a1 = -2*(s*m+p*c); a2 = p+s*m*c-t;
        }
        b0 /= d; b1 /= d; b2 /= d; a1 /= d; a2 /= d;
        x1 = x2 = 0;
    }
    float tick(float v) {
        const float x = clean(v), y = clean(b0*x + x1);
        x1 = b1*x - a1*y + x2;
        x2 = b2*x - a2*y;
        return y;
    }
};

class Compressor {
    float env = 0, attack = .005f, release = .0002f, threshold = .32f, slope = .55f, makeup = 1;
public:
    void setup(int hz, float limit=.32f, float ratio=2.2f, float attackMs=5, float releaseMs=110, float gain=1) {
        attack = std::min(1.f, 1000.f / (hz * std::max(.1f, attackMs)));
        release = std::min(1.f, 1000.f / (hz * std::max(5.f, releaseMs)));
        threshold = std::clamp(limit,.03f,1.f);
        slope = 1 - 1/std::clamp(ratio,1.f,12.f);
        makeup = std::clamp(gain,.1f,2.f);
    }
    float tick(float x) {
        x = clean(x);
        const float level = std::abs(x);
        env += (level > env ? attack : release)*(level-env);
        return makeup*x*(env <= threshold ? 1.f : 1-slope*(1-threshold/env));
    }
};

inline float limit(float x) {
    x = clean(x);
    float excess = std::max(0.f,std::abs(x)-.65f);
    return excess ? std::copysign(.65f + .3f * excess/(excess+.3f),x) : x;
}

// A mono send with four independently damped feedback delays. The dry path never waits.
class Reverb {
    struct Preset { float size, decay, damping, preMs, wet; };
    static constexpr Preset rooms[] = {
        {1,.0f,.3f,0,0}, {.70f,.45f,.55f,7,.13f}, {1,.68f,.40f,16,.23f},
        {1.3f,.77f,.32f,27,.28f}, {1.5f,.83f,.24f,35,.34f}
    };
    static constexpr unsigned size = 16384;
    float line[5][size]{}, low[4]{}, wet = 0;
    unsigned head = 0, written = 0;
    int active = 0;
    float delayed(int index, unsigned delay) const {
        delay = std::clamp(delay,1u,size-1);
        return written < delay ? 0.f : line[index][(head-delay) % size];
    }
public:
    void reset() { wet = 0; written = head = 0; active = 0; for (float& f : low) f = 0; }
    float tick(float x, int preset, int hz) {
        preset = std::clamp(preset, 0, 4);
        if (active != preset && wet < .0005f) { reset(); active = preset; }
        const Preset& r = rooms[active];
        wet += .003f*((active == preset ? r.wet : 0)-wet);
        if (!active) return 0;
        const float input = delayed(4, unsigned(r.preMs * hz/1000));
        line[4][head] = clean(x);
        float y = 0;
        constexpr float ms[] = {29.7f,37.1f,41.1f,43.7f};
        for (int i=0; i<4; ++i) {
            float tap = delayed(i, unsigned(ms[i]*hz*r.size/1000));
            low[i] += r.damping*(tap-low[i]);
            line[i][head] = input + low[i]*r.decay;
            y += tap;
        }
        head = (head+1)%size;
        if (written < size) ++written;
        return wet*y*.25f;
    }
};

// Run only on the packet worker. A stable singing note alone must not latch protection.
class Feedback {
    static constexpr int n = 1024;
    std::complex<float> bins[n];
    float window[n];
    int at = 0, last = -10, streak = 0, hold = 0;
    float previous = 0;
    void analyze() {
        for (int i=1,j=0; i<n; ++i) {
            int bit=n/2;
            for (; j&bit; bit>>=1) j ^= bit;
            j |= bit;
            if (i<j) std::swap(bins[i],bins[j]);
        }
        for (int k=2; k<=n; k*=2) {
            auto root = std::polar(1.f,-2*pi/k);
            for (int i=0; i<n; i+=k) {
                std::complex<float> w(1,0);
                for (int j=0; j<k/2; ++j) {
                    auto u = bins[i+j], v = w*bins[i+j+k/2];
                    bins[i+j] = u+v;
                    bins[i+j+k/2] = u-v;
                    w *= root;
                }
            }
        }
        int peak = 0;
        float total = 0, top = 0;
        for (int i=5; i<n/2; ++i) {
            float power = std::norm(bins[i]);
            total += power;
            if (power > top) { top = power; peak = i; }
        }
        const bool growing = top > 80 && top > .42f*total &&
            std::abs(peak-last) <= 1 && top > previous*1.10f;
        streak = growing ? streak+1 : 0;
        if (streak >= 4) {
            frequency = peak*wireRate/n;
            hold = 85;
            if (top > 20000) alarm = true;
        } else if (hold > 0 && --hold == 0) frequency = 0;
        previous = top;
        last = peak;
    }
public:
    std::atomic<int> frequency{0};
    std::atomic<bool> alarm{false};
    Feedback() { for (int i=0; i<n; ++i) window[i] = (.5f-.5f*std::cos(2*pi*i/n))/32768; }
    void reset() {
        at = streak = hold = 0; last = -10; previous = 0; frequency = 0; alarm = false;
    }
    void feed(const Frame& f) {
        for (int i=0; i<f.count; ++i) {
            bins[at] = f.pcm[i]*window[at];
            if (++at == n) { analyze(); at = 0; }
        }
    }
};

struct Voice {
    Biquad hp, presence, notch;
    Compressor dynamics;
    Reverb room;
    float gain = 0, blend = 0, envelope = 0;
    int center = 0, rate = 48000, loud = 0;
    void setup(int hz) {
        rate = hz;
        gain = blend = envelope = 0;
        center = loud = 0;
        hp.configure(Shape::HighPass,hz,80);
        presence.configure(Shape::Peak,hz,3000,.85f,1.5f);
        dynamics = Compressor{};
        dynamics.setup(hz);
        room.reset();
    }
    void prepare(int frequency) {
        if (center != frequency && blend < .001f) {
            center = frequency;
            if (center) notch.configure(Shape::Notch,rate,float(center),14);
        }
    }
    float tick(float x, float target, int effect, int frequency, bool gate) {
        loud = std::abs(x) > .78f ? std::min(rate, loud + 3) : std::max(0,loud-1);
        gain += .002f*(target-gain);
        float y = hp.tick(x);
        envelope += .002f*(std::abs(y)-envelope);
        if (gate) y *= .25f+.75f*std::min(1.f, envelope*250.f);
        if (center) {
            blend += .002f*((center == frequency ? .87f : 0)-blend);
            y += blend*(notch.tick(y)-y);
        }
        y = dynamics.tick(presence.tick(y));
        return gain*(y + room.tick(y,effect,rate));
    }
};
} // namespace ktv
