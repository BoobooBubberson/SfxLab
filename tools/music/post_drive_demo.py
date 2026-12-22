#!/usr/bin/env python3
"""`post drive` heard (2026-12-21): distortion after the filter, against `drive`, which is ahead of it. No amp anywhere.

    python3 tools/music/post_drive_demo.py > projects/post_drive_demo.sfx

One bass line, four bars a time, a marker on each and loudness-matched: clean; `drive`; more `drive` with the filter
lowered to clean it up; then `post drive` at 0.25, 0.5, 0.75, and 0.75 with filter 2 trimming its top. Then a reese whose
post drive a lane raises over eight bars, and roll_5's rumble as it was and with post drive (its note is 44 Hz: the
harmonics are what headphones can play)."""
import os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from sfxsong import Song, curve, cutoff_for_hz as hz
SAW, TRI, SEED, S = 0, 2, 1207, 0.25
s = Song("Post drive demo", 130, seed=707, comment="distortion before the filter, and after it",
         tracks=[(0.8, 0, "line"), (0.8, 0, "reese"), (0.8, 0, "rumble")])
BASE = dict(wave_1=SAW, attack=0.001, release=0.015, cutoff=hz(200), resonance=0.6, key_track=0.3, env_cut=0.3, mod_decay=0.14)
#        name               what differs                                                         level (matched by measuring)
WAYS = [("a_clean",         {},                                                                  0.59),
        ("b_drive_0.1",     dict(drive=0.1),                                                     0.41),
        ("c_drive_shut",    dict(drive=0.35, cutoff=hz(110), env_cut=0.2),                       0.49),
        ("d_post_0.25",     dict(post_drive=0.25),                                               0.69),
        ("e_post_0.5",      dict(post_drive=0.5),                                                0.79),
        ("f_post_0.75",     dict(post_drive=0.75),                                               0.65),
        ("g_post_trimmed",  dict(post_drive=0.75, filter_2=1, cutoff_2=hz(1500), res_2=0.05),    0.68)]
LINE = [(0, 0, 0), (1, 0, 0), (2, 12, 1), (3, 10, 0), (4, 0, 0), (6, 0, 0), (7, 3, 1), (8, 5, 0), (9, 0, 0), (10, 0, 0), (11, 12, 0),
        (12, 0, 0), (13, 10, 1), (14, 7, 1), (15, 3, 0)]     # (sixteenth, semitones, slides into the next)
bar = 0
for name, kw, lv in WAYS:
    s.marker(bar * 4, name)
    s.inst(name, "osc", **{**BASE, **kw}, level=lv)
    for b in range(4):
        was = 0
        for st, iv, sl in LINE:
            s.note(name, 0, (bar + b) * 4 + st * S, S * (1 if sl else 0.7), seed=SEED, pitch=-12 + iv, **(dict(legato=0.6) if was else {}))
            was = sl
    bar += 4
s.marker(bar * 4, "h_reese_post_rises")
s.inst("reese_post", "osc", wave_1=SAW, wave_2=SAW, mix=0.5, detune=18, unison=3, spread=9, attack=0.006, release=0.05, cutoff=hz(500), resonance=0.35, level=0.7)
for k, iv in enumerate((0, 0, 3, -2)):
    s.note("reese_post", 1, bar * 4 + 8 * k, 7.9, seed=SEED, pitch=-4 + iv)
s.lane(1, bar * 4, 32, curve("post_drive", 0.8, [(0, 0), (1, 1)]))
s.lane(1, bar * 4, 32, curve("cutoff", 0.18, [(0, 0), (0.5, 1), (1, 0)], len=4 * s.spb, loop=True, shape="smooth"))
bar += 8
LOW = dict(wave_1=TRI, noise=0.5, attack=0.01, release=0.05, level=0.8, cutoff=hz(120), resonance=0.35)
s.inst("i_rumble_as_it_was", "osc", **LOW)
s.inst("j_rumble_post", "osc", **LOW, post_drive=0.65, filter_2=1, cutoff_2=hz(450))
ROLL = curve("volume", -1, [(0, 1), (0.22, 1), (0.27, 0.45), (0.45, 0.8), (0.52, 0.2), (0.7, 0.65), (0.77, 0), (0.95, 0.35), (1, 1)], len=s.spb, loop=True)
for n in ("i_rumble_as_it_was", "j_rumble_post"):
    s.marker(bar * 4, n); s.note(n, 2, bar * 4, 16, seed=SEED, pitch=-16); s.lane(2, bar * 4, 16, ROLL); bar += 4
s.write()
