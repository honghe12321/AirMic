#ifdef NDEBUG
#error "The audio tests require assertions. Build with CMake or undefine NDEBUG."
#endif

#include "Effects.hpp"
#include <cassert>
#include <iostream>
#include <random>
#include <map>
#include <memory>
#include <thread>
using namespace ktv;

static Frame frame(int64_t n, int length=240) {
    Frame f;
    f.number = n; f.arrivalUs = 5000*n+1; f.count = length;
    std::fill_n(f.pcm,length,10000);
    return f;
}
static void basics() {
    Ring<Frame,16> capture;
    for(int i=0; i<7; ++i) {
        auto f=frame(i,120);
        f.arrivalUs=100;
        assert(capture.push(f));
    }
    Frame data;
    for(int i=0; i<7; ++i) {
        assert(capture.pop(data) && !staleCapture(data,5000));
        assert(staleCapture(data,30100));
    }
    Ring<int,4> ring;
    int out;
    assert(!ring.pop(out));
    for (int i=0; i<4; ++i) assert(ring.push(i));
    assert(!ring.push(5));
    for (int i=0; i<4; ++i) assert(ring.pop(out) && i==out);
    std::thread sender([&] { for(int i=0; i<100000; ++i) while(!ring.push(i)) {} });
    for (int i=0; i<100000; ++i) { while(!ring.pop(out)) {} assert(out==i); }
    sender.join();
    for (int hz : {32000,44100,48000,96000}) {
        Resampler r;
        int emitted=0;
        for (int i=0; i<hz; ++i) r.push(.3f,hz,[&](float v) { assert(std::abs(v-.3f)<1e-6); ++emitted; });
        assert(std::abs(emitted-48000)<=1);
    }
    Counters c;
    Playout b(c);
    auto n = int64_t(UINT32_MAX)-1;
    for (int i : {0,2,1,1}) b.insert(frame(n+i));
    b.begin(240,48000);
    assert(c.reordered==1 && c.duplicate==1 && c.depthUs==15000);
    for (int i=0; i<650; ++i) { float x=b.sample(48000); if (i>110) assert(x>.3f); }
    b.insert(frame(n));
    assert(c.late==1);
    for (int i=0; i<1300; ++i) b.sample(48000);
    assert(c.underrun==1);
    b.insert(frame(n+200)); b.insert(frame(n+201)); b.begin(240,48000);
    assert(c.overflow==1 && c.depthUs==10000);
}
static void effects() {
    for (auto shape : {Shape::LowShelf,Shape::HighShelf,Shape::Notch,Shape::Peak,Shape::HighPass,Shape::LowPass}) {
        Biquad b;
        b.configure(shape,48000,1000,.707f,5);
        for (int i=0; i<10000; ++i) {
            auto x = b.tick(i==0 ? NAN : 1);
            assert(std::isfinite(x));
            if (i>9500 && shape==Shape::HighPass) assert(std::abs(x)<.001f);
        }
    }
    Compressor c;
    c.setup(48000);
    for (int i=0; i<4800; ++i) c.tick(1);
    assert(c.tick(1)<.8f);
    for (float x : {INFINITY,NAN,100.f,-100.f,-1.f,.05f}) assert(std::abs(limit(x))<=.951f);
    auto voices = std::make_unique<Voice[]>(2);
    for(int i=0;i<2;++i) voices[i].setup(44100);
    float power=0;
    for(int i=0; i<44100; ++i) {
        float v=voices[0].tick(std::sin(i*.1f),1,0,0,false);
        float other=voices[1].tick(std::sin(i*.1f),.5f,0,0,false);
        assert(std::abs(v-2*other)<.001f);
        power+=std::abs(limit(v+other));
    }
    assert(power>1000);
    for(int preset=1;preset<=4;++preset) {
        Reverb r;
        r.tick(1,preset,48000);
        float energy=0;
        for(int i=1;i<48000;++i) {
            float x=r.tick(0,preset,48000);
            if(i<900) assert(x==0);
            energy+=x*x;
        }
        assert(energy>0);
    }
    Feedback detector;
    auto tone = frame(0, 128);
    for (int block=0; block<24; ++block) {
        const float gain = block<14 ? 1000.f : 1000.f*std::pow(1.4f,block-13);
        for(int k=0;k<8;++k) {
            for(int i=0;i<128;++i) tone.pcm[i]=int16_t(gain*std::sin(i*2*pi/32));
            detector.feed(tone);
        }
        if(block<14) assert(!detector.frequency && !detector.alarm);
    }
    assert(detector.frequency==1500 && detector.alarm);
}

static void network(int seconds,int ppm,int loss,int jitter,int delay,int duplicate,int outage) {
    std::mt19937 rng(817);
    Counters c;
    Playout buffer(c);
    std::multimap<int64_t,int64_t> packets;
    int64_t sent=0;
    int maxDepth=0;
    double energy=0;
    for (int64_t t=0; t<seconds*1000000LL; t+=4000) {
        while (sent*5000.0 / (1+ppm*1e-6) <= t) {
            auto due=int64_t(sent*5000.0 / (1+ppm*1e-6))+delay + int(rng()%(2*jitter+1))-jitter;
            if (int(rng()%10000)>=loss && (t<10000000 || t>=10000000+outage)) {
                packets.emplace(due,sent);
                if(int(rng()%10000)<duplicate) packets.emplace(due+80,sent);
            }
            ++sent;
        }
        while(!packets.empty() && packets.begin()->first<=t) {
            auto it=packets.begin();
            Frame f=frame(it->second);
            f.arrivalUs=it->first;
            buffer.insert(f);
            packets.erase(it);
        }
        buffer.begin(192,48000);
        maxDepth=std::max(maxDepth,c.depthUs.load());
        for(int i=0; i<192; ++i) energy+=std::abs(buffer.sample(48000));
    }
    std::cout<<"simulatedSeconds="<<seconds<<" ppm="<<ppm<<" maxQueueUs="<<maxDepth
        <<" driftPpm="<<c.driftPpm<<" under="<<c.underrun<<" overflow="<<c.overflow
        <<" reordered="<<c.reordered<<" duplicate="<<c.duplicate<<" late="<<c.late<<std::endl;
    assert(maxDepth<=50000 && energy>seconds*3000);
    if(!loss && !jitter && !outage && seconds>=180) {
        assert(!c.underrun && !c.overflow && std::abs(c.driftPpm-ppm)<30);
    }
}
int main(int argc,char** argv) {
    basics(); effects();
    if (argc==8) network(atoi(argv[1]),atoi(argv[2]),atoi(argv[3]),atoi(argv[4]),atoi(argv[5]),atoi(argv[6]),atoi(argv[7]));
    else {
        network(200,250,0,0,6000,0,0);
        network(200,-250,0,0,6000,0,0);
        network(120,100,100,4000,6000,50,320000);
    }
    std::cout<<"Audio checks passed"<<std::endl;
}
