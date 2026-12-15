"""Sample PocketKTV's diagnostic dump. No PCM, pairing codes or network addresses."""
import argparse
import csv
import math
import statistics
import subprocess
import time
from pathlib import Path

COLUMNS = ("uptime_s phase rate burst buffer_frames device_id exclusive low_latency xruns "
           "oboe_us callback_peak_us peak_permille dropped protected tone_s callbacks "
           "reopens rtt_us sent_pps ack_packets").split()
MIC = ("slot pps packets rtt_us peak_permille buffer_us target_us jitter_us missed reordered "
       "duplicates late underruns overflows drift_ppm correction_ppm notch_hz").split()

def collect(command):
    report=subprocess.run(command,capture_output=True,text=True,encoding="utf-8",errors="replace",
                          check=True,timeout=8).stdout
    rows=[line.strip().split(" ",1) for line in report.splitlines() if line.strip().startswith(("PKTV ","MIC "))]
    if not rows or rows[0][0]!="PKTV":
        raise RuntimeError("No active PocketKTV audio stream. Start reception or connect the phone.")
    result=dict(zip(COLUMNS, rows[0][1].split(","),strict=True))
    for kind, values in rows[1:]:
        if kind=="MIC":
            for k,v in zip(MIC,values.split(","),strict=True):
                result[f"mic{values[0]}_{k}"]=v
    return result

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("file",type=Path)
    p.add_argument("--serial","-s",required=True)
    p.add_argument("--adb",default="adb")
    p.add_argument("--seconds",type=int,default=60)
    p.add_argument("--label",default="baseline")
    a=p.parse_args()
    command=[a.adb,"-s",a.serial,"shell","dumpsys","activity","service","com.yexinghe.pocketktv.mobile"]
    first=collect(command)
    latencies=[]
    start=time.monotonic()
    with a.file.open("x",encoding="utf-8",newline="") as stream:
        writer=csv.DictWriter(stream,["label","elapsed_s"]+COLUMNS+[f"mic{i}_{k}" for i in range(2) for k in MIC])
        writer.writeheader()
        row=first
        while True:
            elapsed=time.monotonic()-start
            writer.writerow(dict(label=a.label,elapsed_s=round(elapsed,2),**row))
            stream.flush()
            if int(row["oboe_us"])>=0:
                latencies.append(int(row["oboe_us"])/1000)
            if elapsed>=a.seconds:
                break
            time.sleep(1)
            row=collect(command)
    print("callbacks:",first["callbacks"],"->",row["callbacks"],"XRun:",first["xruns"],"->",row["xruns"])
    if latencies:
        print("Oboe estimate ONLY (ms): N=%d median=%.2f P95=%.2f" %
              (len(latencies),statistics.median(latencies),sorted(latencies)[math.ceil(.95*len(latencies))-1]))

if __name__=="__main__":
    main()
