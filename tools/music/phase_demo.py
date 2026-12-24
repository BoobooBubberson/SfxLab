#!/usr/bin/env python3
"""`phase` heard (2026-12-23): an 808 from a square and a sine at one pitch, out of step and in step. No amp anywhere.

    python3 tools/music/phase_demo.py > projects/phase_demo.sfx

One bass line, four bars a time, a marker on each. a-c have the same settings but for what the name says, and are NOT
loudness-matched: the weight is the difference (the fundamental is 18 dB up from b to c). d and e are the same two
driven. Then two saws at one pitch whose phase a lane carries slowly round a whole cycle: the comb that sweep makes."""
import os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from sfxsong import Song, curve, cutoff_for_hz as hz
SAW, PULSE, SINE, SEED = 0, 1, 3, 1223
s = Song("Phase demo", 140, seed=808, comment="oscillator 2's phase: an 808 out of step and in step",
         tracks=[(0.8, 0, "808"), (0.8, 0, "saws")])
BASE = dict(wave_1=PULSE, wave_2=SINE, mix=0.5, attack=0.002, decay=0.45, sus_level=0.15, release=0.06, cutoff=hz(700), level=0.6)
BLIP = curve("pitch", 14, [(0, 1), (0.25, 0.25), (1, 0)], len=0.05)      # the drum's knock: the pitch falls into the note
WAYS = [("a_square_alone",     dict(mix=0)),
        ("b_sine_at_0",        dict(phase=0)),
        ("c_sine_at_180",      dict(phase=180)),
        ("d_at_0_driven",      dict(phase=0, drive=0.3)),
        ("e_at_180_driven",    dict(phase=180, drive=0.3))]
LINE = [(0, 1.4, 0), (1.5, 0.45, 0), (2.5, 1.4, 3), (4, 1.4, 0), (5.5, 0.45, 0), (6, 0.9, -2), (7, 0.9, 5)]    # (beat, beats, semitones), two bars
bar = 0
for name, kw in WAYS:
    s.marker(bar * 4, name)
    s.inst(name, "osc", **{**BASE, **kw}, curves=[BLIP])
    for b in range(0, 4, 2):
        for at, ln, iv in LINE:
            s.note(name, 0, (bar + b) * 4 + at, ln, seed=SEED, pitch=-12 + iv)
    bar += 4
s.marker(bar * 4, "f_two_saws_phase_moving")
s.inst("saws_phase", "osc", wave_1=SAW, wave_2=SAW, mix=0.5, attack=0.01, release=0.08, cutoff=hz(3000), resonance=0.1, level=0.4)
for k, iv in enumerate((0, 3, -2, 0)):
    s.note("saws_phase", 1, bar * 4 + 4 * k, 3.95, seed=SEED, pitch=iv)
s.lane(1, bar * 4, 16, curve("phase", 360, [(0, 0), (1, 1)], len=8 * s.spb, loop=True))
s.write()
