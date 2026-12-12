#!/usr/bin/env python3
"""A tour of the control curves, the lanes and the second filter (2026-12-11). Open it in the lab, press Y for the
shapes panel and click a clip: its curves are drawn there and can be dragged.

    python3 tools/music/curves_demo.py > projects/curves_demo.sfx

bars 1-4    track 1  a pad through a BAND (filter 1 low-pass over filter 2 high-pass, linked), opened across the
                     four bars by a lane on the cutoff: the section-long sweep no single clip could make
bars 5-6    track 2  a pluck whose brightness is a drawn curve (jump up, fall away) in each note's own time: it
                     belongs to the instrument, so every note plays it
bars 7-10   track 3  a wobble bass: a looping curve on the cutoff, and a second curve chained onto the first one's
                     speed, so the wobble accelerates through each note
bars 11-12  track 4  noise gated by a looping step curve on the volume, with a notch swept through it
bars 13-14  all      the pad and the wobble again under a lane on every track's volume: the fade out
"""
from sfxsong import Song, curve

s = Song("Curves demo", 100, seed=12_2026, comment="control curves, lanes and the second filter, by Claude",
         tracks=[(1.0, 0, "pad band"), (1.0, 0, "pluck"), (1.0, 0, "wobble"), (0.8, 0, "gate notch")] + [(1.0, 0)] * 2)
BAR = 4

# ---- the pad: a band with a lower and an upper cutoff, moved as one by a lane
def pad(bar, bars):
    for p in (-12, -5, 0, 4, 7):
        s.clip("band_pad", "tones", 0, bar * BAR, bars * BAR, level=0.34, attack=0.6, release=1.2, pitch=p,
               interval=12, timbre=1.0, detune=0.3, resonance=0.35, reverb=0.5,
               cutoff=0.34, filter_2=3, cutoff_2=0.22, res_2=0.2, cut_2_follow=1)
pad(0, 4)
s.lane(0, 0, 4 * BAR, curve("cutoff", 0.5, [(0, 0), (0.75, 1), (1, 0.6)], shape="smooth"))

# ---- the pluck: a drawn shape on the cutoff, per note
s.inst("curve_pluck", "tones", interval=12, timbre=1.0, detune=0.2, attack=0.002, release=0.3, env_curve=0.3,
       cutoff=0.2, resonance=0.5, echo=0.25, reverb=0.3, level=0.6,
       curves=[curve("cutoff", 0.55, [(0, 0), (0.02, 1), (0.15, 0.4), (0.4, 0.12), (1, 0)])])
for i, p in enumerate([0, 3, 7, 10, 12, 10, 7, 3, 0, 3, 7, 12, 15, 12, 7, 3]):
    s.note("curve_pluck", 1, 4 * BAR + i * 0.5, 1.0, pitch=p)

# ---- the wobble: a looping curve on the cutoff, its speed driven by another curve
s.inst("wobble", "tones", interval=0, timbre=1.0, detune=0.1, attack=0.01, release=0.1, cutoff=0.2, resonance=0.6,
       drive=0.25, level=0.6,
       curves=[curve("c2.rate", 3, [(0, 0), (1, 1)]),                                    # x1 at the start, x4 by the end
               curve("cutoff", 0.4, [(0, 0), (0.5, 1), (1, 0)], len=0.6, loop=True, shape="smooth")])
for i, p in enumerate([-24, -24, -21, -19]):
    s.note("wobble", 2, (6 + i) * BAR, BAR, pitch=p)

# ---- noise: gated by steps on the volume, a notch swept through it
s.clip("gate_notch", "noise", 3, 10 * BAR, 2 * BAR, level=0.5, attack=0.01, release=0.2, cutoff=0.3, resonance=0.5,
       filter=3, reverb=0.2,
       curves=[curve("volume", 1, [(0, 0), (0.5, -1), (0.75, 0), (0.875, -1), (1, -1)], len=0.6, loop=True, shape="steps"),
               curve("cutoff", 0.5, [(0, 0), (1, 1)])])

# ---- the fade: a lane on every track's volume
pad(12, 2)
for i, p in enumerate([-24, -19]):
    s.note("wobble", 2, (12 + i) * BAR, BAR, pitch=p)
s.lane(None, 12 * BAR, 2 * BAR, curve("volume", -1, [(0, 0), (1, 1)]))

s.write()
