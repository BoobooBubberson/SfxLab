"""The track amp's demo (2026-12-14, legato and `double` 2026-12-15): E minor chugs at 150 BPM on track 1, its amp
double-tracking them (`double`: a second take of every clip, panned apart), then a lead on track 2: a legato lick (picked
notes, hammer-ons, a slide) into a held E bent up from D, vibrato fading in, sustaining on `feedback`.
Every rhythm hit is two pluck clips, root + fifth (`interval=7`) and the octave 8 ms later: a strummed power chord.
Chugs are palm-muted with `palm_mute`. Args: feedback, held seconds.

    python3 tools/music/guitar_demo.py 0.5 4 > projects/guitar_demo.sfx         # the note holds
    python3 tools/music/guitar_demo.py 0.85 6 > projects/guitar_demo_bloom.sfx  # it blooms into its octave
"""
import os, sys; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from sfxsong import Song, curve
FB = float(sys.argv[1]) if len(sys.argv) > 1 else 0.5
HOLD = float(sys.argv[2]) if len(sys.argv) > 2 else 3.2
BPM = 150; S = 60 / BPM / 4; B = 60 / BPM; E = -5
ev = []
def hit(step, steps, root, mute): ev.append((step * S, steps * S, root, mute))
for rep in range(2):
    b = rep * 32
    for i in (0, 1, 2, 4, 5, 6, 8, 9): hit(b + i, 1, E, True)
    hit(b + 10, 3, E + 3, False); hit(b + 13, 3, E + 5, False)
    for i in (16, 17, 18, 20, 21, 22): hit(b + i, 1, E, True)
    hit(b + 24, 2, E + 6, False); hit(b + 26, 2, E + 5, False); hit(b + 28, 4, E + 1 if rep else E + 3, False)

s = Song("guitar demo", bpm=BPM, seed=3, comment="the track amp: doubled chugs, a legato lick into a held lead on feedback")
s.amp(0, double=0.85)                    # the default high-gain rhythm amp, 4x12, double-tracked
s.amp(1, gain=0.75, tight=0.35, mid=-0.2, gate=0.3)
for t, d, r, m in ev:
    kw = dict(damp=0.4 if m else 0.3, sustain=0.9 if m else 0.97, palm_mute=0.75 if m else 0, pick=0.6 if m else 0.9,
              pick_pos=0.13, release=0.02 if m else 0.08, level=0.8)
    beats = (d + (0 if m else 0.02)) / B + 0.05
    s.clip("gtr", "pluck", 0, beat=t / B, beats=beats, pitch=r, interval=7, **kw)
    s.clip("gtr8", "pluck", 0, beat=(t + 0.008) / B, beats=beats, pitch=r + 12, **dict(kw, level=0.6))

# the lick: (pitch, sixteenths, legato) - 0 picked, 0.15 a hammer-on, 0.7 a slide
lick = [(19, 1, 0), (22, 1, 0.15), (24, 1, 0), (26, 1, 0.15), (24, 1, 0.15), (22, 1, 0.15), (24, 1, 0), (26, 1, 0.15),
        (29, 2, 0), (31, 2, 0.7), (29, 1, 0.15), (26, 1, 0.15)]
t = 64 * S
lead = dict(damp=0.15, sustain=1.0, pick=0.95, pick_pos=0.12, level=0.8, attack=0.002)
for p, n, lg in lick:
    s.clip("lead", "pluck", 1, beat=t / B, beats=n * S / B, pitch=p, legato=lg, release=0.006, **lead)
    t += n * S
s.clip("lead_hold", "pluck", 1, beat=t / B, beats=HOLD / B, pitch=31, feedback=FB, release=0.15, legato=0.15, **lead, curves=[
    curve("pitch", 2, [(0, -1), (0.056, -1), (0.1, 0), (1, 0)], len=3.2),                    # D bent up to E
    curve("c3.depth", 1, [(0, -1), (0.25, -1), (0.44, 0), (1, 0)], len=3.2),                 # vibrato fades in
    curve("pitch", 0.32, [(0, 0), (0.25, 1), (0.5, 0), (0.75, -1), (1, 0)], len=1 / 5.6, loop=True, shape="smooth")])
s.write()
