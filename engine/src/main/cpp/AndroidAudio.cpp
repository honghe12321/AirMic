#include <oboe/Oboe.h>
#include <jni.h>
#include <chrono>
#include <memory>
#include "Effects.hpp"

namespace ktv {
using namespace oboe;
using Clock = std::chrono::steady_clock;

struct Lane {
    Ring<Frame, 32> inbox;
    Counters stats;
    Playout buffer{stats};
    Voice voice;
    Feedback detector;
    std::atomic<int> id{0}, effect{0};
    std::atomic<float> gain{0}, peak{0};
    std::atomic<bool> gate{false};
    int active = 0, frequency = 0, preset = 0;
    float level = 0, target = 0;
    bool noiseGate = false;

    void begin(int frames, int hz) {
        int next = id.load();
        if (active != next) {
            active = next;
            buffer.reset();
            voice.setup(hz);
            peak = 0;
        }
        Frame f;
        for (int i=0; i<32 && inbox.pop(f); ++i)
            if (active && active == f.generation) buffer.insert(f);
        if (!active) return;
        buffer.begin(frames,hz);
        frequency = detector.frequency;
        voice.prepare(frequency);
        target = gain;
        preset = effect;
        noiseGate = gate;
        level = 0;
    }
    float render(int hz) {
        if (!active) return 0;
        float sample = buffer.sample(hz);
        level = std::max(level,std::abs(sample));
        return voice.tick(sample,target,preset,frequency,noiseGate);
    }
};

struct Callback final : AudioStreamDataCallback, AudioStreamErrorCallback {
    Lane lanes[tracks];
    Ring<Frame, 32> outgoing;
    Resampler resampler;
    Frame packet;
    int offset = 0, tonePhase = 0;
    float master = 0;
    std::atomic<int> toneLeft{0}, callbackUs{0}, dropped{0}, error{0}, ticks{0};
    std::atomic<float> meter{0}, volume{.5f};
    std::atomic<bool> trip{false};
    bool output = false;

    bool onError(AudioStream*, Result reason) override {
        // The service's monitor owns stop/close and reopens the route off-thread.
        error = int(reason);
        return true;
    }
    void capture(const float* data, int frames, int hz, int channels) {
        float peak = 0;
        const bool muted = volume.load() == 0;
        for (int i=0; i<frames; ++i) {
            float x = clean(data[i*channels]);
            peak = std::max(peak, std::abs(x));
            resampler.push(muted ? 0 : x, hz, [this](float sample) {
                packet.pcm[offset++] = int16_t(std::clamp(sample,-1.f,1.f)*32767);
                if (offset == packet.count) {
                    if (!outgoing.push(packet)) ++dropped;
                    ++packet.number;
                    offset = 0;
                }
            });
        }
        meter = std::max(peak,meter.load());
    }
    void playback(float* data, int frames, int hz, int channels) {
        for (auto& lane : lanes) lane.begin(frames,hz);
        const float target = volume;
        int remaining = toneLeft.load();
        const int initial = remaining;
        bool silenced = trip;
        float peak = 0;
        for (int i=0; i<frames; ++i) {
            float value = 0;
            for (auto& lane : lanes) {
                value += lane.render(hz);
                if (lane.active && lane.voice.loud > hz/3) silenced = true;
            }
            if (remaining > 0) {
                if (tonePhase < hz / 16) {
                    auto fade = std::min({1.f, tonePhase*200.f/hz, (hz/16-tonePhase)*200.f/hz});
                    value += .18f * fade * std::sin(2*pi*880*tonePhase/hz);
                }
                if (++tonePhase == hz) tonePhase = 0;
                --remaining;
            } else tonePhase = 0;
            master += .003f*(target-master);
            const float out = silenced ? 0 : limit(value*master);
            peak = std::max(peak,std::abs(out));
            for (int c=0; c<channels; ++c) data[i*channels+c] = out;
        }
        if (silenced) trip = true;
        int expected = initial;
        toneLeft.compare_exchange_strong(expected,remaining);
        for (auto& lane : lanes) if (lane.active) lane.peak = std::max(lane.peak.load(),lane.level);
        meter = std::max(peak,meter.load());
    }
    DataCallbackResult onAudioReady(AudioStream* stream, void* data, int32_t count) override {
        const auto start = Clock::now();
        int hz = stream->getSampleRate(), ch = stream->getChannelCount();
        if (output) playback(static_cast<float*>(data),count,hz,ch);
        else {
            packet.arrivalUs = std::chrono::duration_cast<std::chrono::microseconds>(
                start.time_since_epoch()).count();
            capture(static_cast<float*>(data),count,hz,ch);
        }
        int cost = int(std::chrono::duration_cast<std::chrono::microseconds>(Clock::now()-start).count());
        callbackUs = std::max(callbackUs.load(),cost);
        ++ticks;
        return DataCallbackResult::Continue;
    }
};

struct Engine {
    std::shared_ptr<Callback> cb = std::make_shared<Callback>();
    std::shared_ptr<AudioStream> stream;
    ~Engine() { close(); }
    void close() {
        if (stream) { stream->requestStop(); stream->close(); stream.reset(); }
    }
    Result start(bool output, bool shared, int length, int device, int bursts) {
        cb->output = output;
        cb->packet.count = length;
        Result result = Result::ErrorUnavailable;
        for (int pass = shared ? 1 : 0; pass < 3; ++pass) {
            AudioStreamBuilder builder;
            builder.setDirection(output ? Direction::Output : Direction::Input)
                ->setDataCallback(cb)->setErrorCallback(cb)
                ->setFormat(AudioFormat::Float)->setFormatConversionAllowed(true)
                ->setSharingMode(pass ? SharingMode::Shared : SharingMode::Exclusive)
                ->setPerformanceMode(pass == 2 ? PerformanceMode::None : PerformanceMode::LowLatency);
            if (output) builder.setUsage(Usage::Media)->setContentType(ContentType::Music);
            else builder.setInputPreset(pass == 2 ? InputPreset::Generic : InputPreset::Unprocessed)
                ->setDeviceId(pass == 2 ? 0 : device)->setChannelCount(1)->setChannelConversionAllowed(true);
            cb->error = 0;
            result = builder.openStream(stream);
            if (result != Result::OK) continue;
            if (stream->getFormat()!=AudioFormat::Float || stream->getSampleRate()<8000 ||
                stream->getSampleRate()>192000 || stream->getChannelCount()<1) {
                close();
                result = Result::ErrorInvalidFormat;
                continue;
            }
            if (output) stream->setBufferSizeInFrames(stream->getFramesPerBurst()*std::clamp(bursts,1,4));
            result = stream->requestStart();
            if (result == Result::OK) break;
            close();
        }
        return result;
    }
};
} // namespace ktv

using namespace ktv;
#define JNI(name) Java_com_yexinghe_pocketktv_Native_##name
#define ENGINE reinterpret_cast<Engine*>(handle)

extern "C" JNIEXPORT jlong JNICALL JNI(open)(JNIEnv* env, jobject, jboolean tv, jboolean shared,
                                              jint length, jint device, jint bursts) {
    if (length!=120 && length!=240 && length!=480) return 0;
    auto engine = std::make_unique<Engine>();
    auto result = engine->start(tv, shared, length, device, bursts);
    if (result != oboe::Result::OK) {
        env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), oboe::convertToText(result));
        return 0;
    }
    return reinterpret_cast<jlong>(engine.release());
}
extern "C" JNIEXPORT void JNICALL JNI(close)(JNIEnv*, jobject, jlong handle) { delete ENGINE; }

extern "C" JNIEXPORT jlong JNICALL JNI(read)(JNIEnv* env, jobject, jlong handle, jbyteArray bytes) {
    auto& cb = *ENGINE->cb;
    Frame f;
    if (!cb.outgoing.pop(f) || env->GetArrayLength(bytes) < 2*f.count) return -1;
    // A single 16 ms HAL burst can contain seven 2.5 ms packets. Count age, not packets.
    const auto now = std::chrono::duration_cast<std::chrono::microseconds>(Clock::now().time_since_epoch()).count();
    for (int i=0; i<31 && staleCapture(f,now) && cb.outgoing.pop(f); ++i) ++cb.dropped;
    if (staleCapture(f,now)) { ++cb.dropped; return -1; }
    env->SetByteArrayRegion(bytes,0,2*f.count,reinterpret_cast<jbyte*>(f.pcm)); // Android ABIs are LE
    return f.number;
}
extern "C" JNIEXPORT void JNICALL JNI(push)(JNIEnv* env, jobject, jlong handle, jint index, jint id,
                                           jlong number, jlong us, jbyteArray bytes) {
    if (index<0 || index>=tracks || number<0 || id==0) return;
    auto& cb = *ENGINE->cb;
    auto& lane = cb.lanes[index];
    int size = env->GetArrayLength(bytes);
    if (lane.id!=id || (size!=240 && size!=480 && size!=960)) return;
    Frame f;
    f.number = number; f.count = size/2; f.arrivalUs = us; f.generation = id;
    env->GetByteArrayRegion(bytes,0,size,reinterpret_cast<jbyte*>(f.pcm));
    if (!lane.inbox.push(f)) lane.stats.overflow++;
    lane.detector.feed(f);
    if (lane.detector.alarm.exchange(false)) cb.trip = true;
}
extern "C" JNIEXPORT void JNICALL JNI(mix)(JNIEnv*, jobject, jlong handle, jint index, jint id,
                                           jint db, jboolean mute, jint effect, jboolean gate) {
    auto& cb = *ENGINE->cb;
    float gain = mute ? 0.f : std::pow(10.f,std::clamp(db,-36,index<0 ? 0 : 6)/20.f);
    if (index<0) { cb.volume = gain; return; }
    if (index>=tracks) return;
    auto& lane = cb.lanes[index];
    if (id!=lane.id) lane.detector.reset();
    lane.gain = gain; lane.effect = effect; lane.gate = gate; lane.id = id;
}
extern "C" JNIEXPORT void JNICALL JNI(command)(JNIEnv*, jobject, jlong handle, jint seconds) {
    auto& cb = *ENGINE->cb;
    if (seconds<0) cb.trip = false;
    else cb.toneLeft = std::min(60,seconds)*ENGINE->stream->getSampleRate();
}
extern "C" JNIEXPORT jintArray JNICALL JNI(stats)(JNIEnv* env, jobject, jlong handle) {
    auto& cb = *ENGINE->cb;
    auto& s = *ENGINE->stream;
    const auto xruns = s.getXRunCount();
    const auto latency = s.calculateLatencyMillis();
    jint a[16 + tracks*13] = {
        s.getSampleRate(), s.getFramesPerBurst(), s.getBufferSizeInFrames(), s.getDeviceId(),
        s.getSharingMode()==SharingMode::Exclusive, s.getPerformanceMode()==PerformanceMode::LowLatency,
        xruns ? xruns.value() : -1, latency ? int(latency.value()*1000) : -1,
        cb.callbackUs.exchange(0), int(cb.meter.exchange(0)*1000), cb.error, cb.dropped,
        cb.trip, (cb.toneLeft + s.getSampleRate() - 1) / s.getSampleRate(), s.getChannelCount(), cb.ticks
    };
    int i=16;
    for (auto& lane : cb.lanes) {
        auto& c = lane.stats;
        a[i++] = int(lane.peak.exchange(0)*1000);
        a[i++] = c.depthUs; a[i++] = c.goalUs; a[i++] = c.jitterUs;
        a[i++] = c.missed; a[i++] = c.reordered; a[i++] = c.duplicate;
        a[i++] = c.late; a[i++] = c.underrun; a[i++] = c.overflow;
        a[i++] = c.driftPpm; a[i++] = c.correctionPpm; a[i++] = lane.detector.frequency;
    }
    auto array = env->NewIntArray(i);
    env->SetIntArrayRegion(array,0,i,a);
    return array;
}
