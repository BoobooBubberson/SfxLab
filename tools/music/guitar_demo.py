"""The track amp's demo (2026-12-14): E minor chugs at 150 BPM, double-tracked (track 1 left, track 2 right, the second
take a few ms loose, as two real takes are), then a held lead on track 3 bent from D up to E with vibrato fading in.
Every hit is two pluck clips, root + fifth (`interval=7`) and the octave 8 ms later: a strummed three-string power chord.
Chugs are palm-muted with `mute`; the lead sustains on `feedback` (args: feedback, lead seconds).

    python3 tools/music/guitar_demo.py 0.5 4 > projects/guitar_demo.sfx         # the note holds
    python3 tools/music/guitar_demo.py 0.85 6 > projects/guitar_demo_bloom.sfx  # it blooms into its octave
"""
import os, sys, random; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from sfxsong import Song, curve
FB = float(sys.argv[1]) if len(sys.argv) > 1 else 0.5
BPM = 150; S = 60 / BPM / 4; E = -5
ev = []
def hit(step, steps, root, mute): ev.append((step * S, steps * S, root, mute))
for rep in range(2):
    b = rep * 32
    for i in (0, 1, 2, 4, 5, 6, 8, 9): hit(b + i, 1, E, True)
    hit(b + 10, 3, E + 3, False); hit(b + 13, 3, E + 5, False)
    for i in (16, 17, 18, 20, 21, 22): hit(b + i, 1, E, True)
    hit(b + 24, 2, E + 6, False); hit(b + 26, 2, E + 5, False); hit(b + 28, 4, E + 1 if rep else E + 3, False)
s = Song("guitar demo", bpm=BPM, seed=3, comment="the track amp: doubled chugs, a held lead on feedback")
s.amp(0); s.amp(1)                       # the defaults: a high-gain rhythm amp, 4x12
s.amp(2, gain=0.75, tight=0.35, mid=-0.2, gate=0.3)
rnd = random.Random(5)
B = 60 / BPM
for take, (tr, pan) in enumerate([(0, -0.85), (1, 0.85)]):
    for t, d, r, m in ev:
        j = rnd.uniform(-0.006, 0.006) if take else 0
        kw = dict(damp=0.4 if m else 0.3, sustain=0.9 if m else 0.97, mute=0.75 if m else 0, pick=0.6 if m else 0.9, pick_pos=0.13,
                  release=0.02 if m else 0.08, pan=pan, level=0.8)
        s.clip("gtr", "pluck", tr, beat=(t + j) / B, beats=(d + (0.0 if m else 0.02)) / B + 0.05, pitch=r, interval=7, **kw)
        s.clip("gtr8", "pluck", tr, beat=(t + j + 0.008) / B, beats=(d + (0.0 if m else 0.02)) / B + 0.05, pitch=r + 12, **dict(kw, level=0.6))
L = 64 * S; LEAD = float(sys.argv[2]) if len(sys.argv) > 2 else 3.2
s.clip("lead", "pluck", 2, beat=L / B, beats=LEAD / B, pitch=19, damp=0.15, sustain=1.0, pick=0.95, pick_pos=0.12,
       feedback=FB, release=0.15, level=0.8, curves=[
           curve("pitch", 2, [(0, -1), (0.056, -1), (0.1, 0), (1, 0)]),                     # D bent up to E
           curve("c3.depth", 1, [(0, -1), (0.25, -1), (0.44, 0), (1, 0)]),                  # vibrato fades in
           curve("pitch", 0.32, [(0, 0), (0.25, 1), (0.5, 0), (0.75, -1), (1, 0)], len=1 / 5.6, loop=True, shape="smooth")])
s.write()
