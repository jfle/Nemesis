# Generates app/src/test/resources/sample.mkv (black video + English & Greek SRT tracks) and prints its OpenSubtitles hash.
import random, subprocess, struct, os, sys
out = sys.argv[1]
random.seed(7)
def ts(ms): return "%02d:%02d:%02d,%03d" % (ms//3600000, ms//60000%60, ms//1000%60, ms%1000)
t = 1500; cues = []
while t < 170000:
    d = random.randint(900, 4000); cues.append((t, t+d)); t += d + random.randint(300, 4000)
def srt(lines): return "".join(f"{i+1}\n{ts(s)} --> {ts(e)}\n{txt}\n\n" for i,(s,e,txt) in enumerate(lines))
open("en.srt","w").write(srt([(s,e,f"English line {i}") for i,(s,e) in enumerate(cues)]))
open("el.srt","w",encoding="utf-8").write(srt([(s,e,f"Ελληνική γραμμή {i}") for i,(s,e) in enumerate(cues)]))
subprocess.run(["ffmpeg","-y","-loglevel","error","-f","lavfi","-i","color=c=black:s=64x36:r=23.976:d=180",
  "-i","en.srt","-i","el.srt","-map","0","-map","1","-map","2","-c:v","libx264","-preset","ultrafast","-crf","40",
  "-c:s","srt","-metadata:s:s:0","language=eng","-metadata:s:s:1","language=gre",out],check=True)
size=os.path.getsize(out); h=size
with open(out,"rb") as f:
    for pos in (0, max(0,size-65536)):
        f.seek(pos); b=f.read(65536)
        for (x,) in struct.iter_unpack("<Q", b[:len(b)//8*8]): h=(h+x)&0xFFFFFFFFFFFFFFFF
print(len(cues), "%016x" % h, size)
