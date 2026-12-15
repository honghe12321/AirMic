"""Acoustic loop measurement. Both signals must be recorded on the SAME sample clock."""
import argparse
import array
import math
import operator
import statistics
import sys
import wave
from pathlib import Path

RATE = 48000

def chirp(rate):
    n = round(rate * .016)
    return [math.sin(math.pi*i/n)**2 * math.sin(2*math.pi*(650*i/rate + 1900*i*i/(n*rate)))
            for i in range(n)]

def generate(path, count=10, delay_ms=None):
    """delay_ms is used only in synthetic tests."""
    pulse = array.array("h", (round(x*6000) for x in chirp(RATE)))
    channels = 1 if delay_ms is None else 2
    with wave.open(str(path), "wb") as wav:
        wav.setparams((channels,2,RATE,0,"NONE","NONE"))
        for _ in range(count):
            block = array.array("h",[0])*(RATE*channels)
            start = RATE//4
            for i, sample in enumerate(pulse):
                block[(start+i)*channels] = sample
                if channels==2:
                    block[(start+i+round(delay_ms*RATE/1000))*channels+1] = -sample//2
            if sys.byteorder!="little":
                block.byteswap()
            wav.writeframes(block.tobytes())

def matched(signal, rate):
    # Decimate to ~12 kHz for a coarse max; refine each candidate at the recorder's rate.
    hop = max(1,rate//12000)
    template = chirp(rate)
    kernel = template[::hop]
    data = signal[::hop].tolist()
    scores = [abs(sum(map(operator.mul,kernel,data[i:i+len(kernel)])))
              for i in range(len(data)-len(kernel))]
    if not scores or max(scores)==0:
        return []
    floor = max(statistics.median(scores)*12, max(scores)*.025, len(kernel)*3)
    peaks = []
    guard = int(.005 * rate / hop)
    for i,score in enumerate(scores):
        if score<floor or score!=max(scores[max(0,i-guard):i+guard+1]):
            continue
        def dot(pos):
            return abs(sum(map(operator.mul,template,signal[pos:pos+len(template)])))
        pos=max(range(max(0,i*hop-hop),min(len(signal)-len(template)+1,i*hop+hop+1)),key=dot)
        block=signal[pos:pos+len(template)]
        denom=math.sqrt(sum(x*x for x in block)*sum(x*x for x in template))
        if denom and dot(pos)/denom >= .18:
            peaks.append((pos,dot(pos)))
    return peaks

def analyze(path, mono=False, low=8, high=350, extra_m=0):
    with wave.open(str(path),"rb") as wav:
        rate,channels=wav.getframerate(),wav.getnchannels()
        if (channels != (1 if mono else 2) or wav.getsampwidth()!=2 or not 32000<=rate<=96000
                or wav.getnframes()>rate*120):
            raise ValueError("Use 16-bit PCM, 32–96 kHz, up to 120 s, stereo L=source/R=TV or explicit --mono.")
        data=array.array("h",wav.readframes(wav.getnframes()))
        if sys.byteorder!="little":
            data.byteswap()
    if max(map(abs,data),default=0)>=32767:
        raise ValueError("Clipping detected. Reduce input gain and repeat.")
    reference=matched(data[::channels],rate)
    output=reference if mono else matched(data[1::2],rate)
    if not reference or not output:
        raise ValueError("No usable sweep on one or both channels.")
    threshold=max(x[1] for x in reference)*.20
    last=-rate
    results=[]
    for pos,power in reference:
        if pos-last < .65*rate or power<threshold:
            continue
        last=pos
        candidates=[(t,p) for t,p in output if low <= 1000*(t-pos)/rate <= high]
        if not candidates:
            continue
        best=max(candidates,key=lambda x:x[1])
        results.append(1000*((best[0]-pos)/rate-extra_m/343.0))
    if len(results)<3:
        raise ValueError("Fewer than three pairs. Check routing, microphone placement and mute control.")
    return results

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    group=parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--generate",type=Path,metavar="SOURCE.wav")
    group.add_argument("--analyze",type=Path,metavar="RECORDED.wav")
    parser.add_argument("--mono",action="store_true",help="exploratory only, subject to reflections")
    parser.add_argument("--min-ms",type=float,default=8)
    parser.add_argument("--max-ms",type=float,default=350)
    parser.add_argument("--extra-m",type=float,default=0,help="net acoustic path difference (meters)")
    args=parser.parse_args()
    if args.generate:
        generate(args.generate)
        return
    if not 0<args.min_ms<args.max_ms<650:
        parser.error("Require 0 < min < max < 650 ms.")
    values=analyze(args.analyze,args.mono,args.min_ms,args.max_ms,args.extra_m)
    print("Matched delays (ms):",", ".join("%.2f"%v for v in values))
    print("N=%d   median=%.2f ms   P95=%.2f ms   range=%.2f..%.2f ms" %
          (len(values),statistics.median(values),sorted(values)[math.ceil(.95*len(values))-1],min(values),max(values)))
    print("Check a muted control for acoustic leakage. Mono estimates may be room echoes.")

if __name__=="__main__":
    main()
