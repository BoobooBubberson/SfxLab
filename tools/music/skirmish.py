#!/usr/bin/env python3
"""'Dusk at the Hen House': the raid on the hens' score, a 16-bar loop in E minor at 132 BPM, by Claude (2026-12-05).

    python3 tools/music/skirmish.py > projects/skirmish.sfx
    python3 tools/music/skirmish.py last > projects/skirmish_last.sfx     # the last wave's section: the same sixteen
                                    # bars driven harder (four on the floor, sixteenth hats, the bass in octaves, the horn doubled above)

The raid's other sections and its moments are skirmish_parts.py. Once a file has been edited in the lab the lab's
file is the source: do not write over it from here.

An experiment in a score the game mixes: every track is a STEM, written to stand alone and to stack, and the game
plays the project live and rides each track's volume on the raid's signals (the mod's scores/skirmish.json says
which). It was written as the raid's score and called hen_raid until 2026-12-08, when Ferris's own song took the
raid and that name (projects/hen_raid.sfx); this one is kept, under a name of no one fight, for whatever next wants
a fight scored. So nothing here fades in or out by itself: the arrangement is the fight's. Synth clips only; every sound
is an instrument in the file (auto_insts), so it is edited in the lab a sound at a time.

  1 heart   a lub-dub kick and a low E: all that is left in the lull between waves
  2 drums   the gallop on the hats, the snare on two and four, toms into the turnarounds: a pack about
  3 bass    the gallop on the root: the later waves
  4 pluck   a plucked arpeggio, the frontier in it: a coyote committing to its leap
  5 alarm   a glass sixteenth on E and B with the flat second in it, and a clock tick: a hen in a coyote's jaws
  6 horn    the melody, long notes: it opens on the howl's own rise, E up to B (coyote_howl measures E5 rising
            to B5 and sagging), so each wave's call is in the key

E minor: | Em | Em | C | D | Em | Em | C | B | Am | Am | Em | Em | C | D | B | B |
"""
import sys, os
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from sfxsong import Song, cutoff_for_hz
from noise_kit import Kit

BPM, BARS, BAR = 132, 16, 4
LAST = len(sys.argv) > 1 and sys.argv[1] == "last"
s = Song("Dusk at the Hen House" + (", the last wave" if LAST else ""), BPM, seed=1205, loop=1,
         comment="E minor, 132 BPM, a 16-bar loop of six stems the raid on the hens mixes live, by Claude. "
                 "tracks: 1 heart 2 drums 3 bass 4 pluck 5 alarm 6 horn",
         tracks=[(1.0, 0, "heart"), (0.9, 0, "drums"), (1.0, 0, "bass"), (0.9, 0, "pluck"), (0.8, 0, "alarm"), (0.9, 0, "horn")])
s.max_beat = BARS * BAR
kit = Kit(s, kick_track=0, track=1, kick_color=0.6, kick_res=0.3, kick_drive=0.2)

# pitches are semitones from A2: E2 -5, A2 0, B2 2, C3 3, D3 5, E3 7
CH = {"Em": (-5, (7, 10, 14)), "C": (3, (3, 7, 10)), "D": (5, (5, 9, 12)), "B": (2, (2, 6, 9)), "Am": (0, (0, 3, 7))}
PROG = ["Em", "Em", "C", "D", "Em", "Em", "C", "B", "Am", "Am", "Em", "Em", "C", "D", "B", "B"]
GALLOP = (0.0, 0.5, 0.75)       # an eighth and two sixteenths: the pack running

for bar in range(BARS):
    b0 = bar * BAR
    root, tri = CH[PROG[bar]]
    turn = bar in (7, 15)

    # ---- 1 heart: lub-dub, and a low E under everything
    for half in (0, 2):
        kit.kick(b0 + half, 0.95)
        kit.kick(b0 + half + 0.75, 0.55, beats=0.5)
        if LAST:
            kit.kick(b0 + half + 1, 0.9)
    if bar % 2 == 0:
        s.clip("deep", "tones", 0, b0, 2 * BAR, level=0.16, attack=0.6, release=0.8, pitch=-5, interval=12,
               timbre=0.0, detune=0.1, cutoff=0.32)

    # ---- 2 drums
    for beat in range(BAR):
        for i, off in enumerate(GALLOP):
            if turn and beat >= 2:
                break
            kit.hat(b0 + beat + off, (1.0, 0.6, 0.75)[i])
        if LAST and not (turn and beat >= 2):
            kit.hat(b0 + beat + 0.25, 0.5, pan=0.25)
    kit.snare(b0 + 1)
    if not turn:
        kit.snare(b0 + 3)
    else:
        for i, off in enumerate((2, 2.5, 2.75, 3, 3.25, 3.5, 3.75)):
            kit.tom(b0 + off, n=min(5, i), vel=0.7 + 0.04 * i)
    if bar in (0, 8) or (LAST and bar % 4 == 0):
        kit.crash(b0, level=0.16)

    # ---- 3 bass: the gallop on the root, the fifth on the last beat
    for beat in range(BAR):
        for i, off in enumerate(GALLOP):
            p = root + (7 if beat == 3 and i > 0 and not turn else 0)
            if LAST and i == 1:
                p = root + 12
            s.clip("bass", "tones", 2, b0 + beat + off, 0.45 if i == 0 else 0.24, level=0.2 * (1.0, 0.7, 0.8)[i],
                   attack=0.003, release=0.05, pitch=p, interval=0, timbre=1.0, resonance=0.55, drive=0.3,
                   cutoff=0.2, env_cut=0.42, mod_decay=0.14)

    # ---- 4 pluck: eighths up and over the triad, an octave up
    order = (0, 1, 2, 1, 0, 2, 1, 2) if bar % 2 == 0 else (2, 1, 0, 1, 2, 0, 1, 0)
    for i, k in enumerate(order):
        p = tri[k] + 12 + (12 if i in (2, 5) else 0)
        s.clip("pluck", "pluck", 3, b0 + i * 0.5, 1.6, level=0.8 if i % 2 == 0 else 0.6, attack=0.001,
               release="full", pitch=p, damp=0.16, sustain=0.9, pick=0.9, reverb=0.25,
               pan=-0.35 + 0.1 * i)

    # ---- 5 alarm: glass sixteenths on E and B, the flat second every other beat; a clock tick on the eighths
    for i in range(16):
        p = 38 if i % 2 else (32 if i % 8 == 6 else 31)
        s.clip("glass", "tones", 4, b0 + i * 0.25, 0.5, level=0.45 if i % 4 == 0 else 0.3, attack=0.001,
               release="full", pitch=p, interval=0, timbre=2.0, fm_ratio=3.5, fm_depth=0.7, mod_decay=0.04,
               env_curve=0.8, reverb=0.35, pan=0.4 if i % 2 else -0.4)
    for i in range(8):
        s.clip("tick", "noise", 4, b0 + i * 0.5, 0.1, level=0.3, attack=0.001, release="full", filter=1,
               cutoff=cutoff_for_hz(3200), resonance=0.7, color=0.0, env_curve=0.8, keyed=0)

# ---- 6 horn: (bar, beat, beats, pitch). E4 19, F#4 21, G4 22, A4 24, B4 26, C5 27, D#5 30, E5 31, F#5 33
HORN = [(0, 0, 3, 19), (0, 3, 5, 26), (2, 0, 2, 27), (2, 2, 2, 26), (3, 0, 3, 24), (3, 3, 1, 21),
        (4, 0, 3, 19), (4, 3, 5, 26), (6, 0, 2, 27), (6, 2, 2, 31), (7, 0, 4, 30),
        (8, 0, 2, 24), (8, 2, 2, 27), (9, 0, 4, 31), (10, 0, 2, 26), (10, 2, 2, 22), (11, 0, 4, 19),
        (12, 0, 2, 22), (12, 2, 2, 19), (13, 0, 2, 24), (13, 2, 2, 21), (14, 0, 4, 26), (15, 0, 2, 30), (15, 2, 2, 33)]
for bar, beat, beats, p in HORN:
    for det, pan in ((-0.07, -0.25), (0.07, 0.25)):
        s.clip("horn", "tones", 5, bar * BAR + beat, beats, level=0.18, attack=0.06, release=min(0.2, beats * 0.3 * s.spb),
               pitch=p + det, interval=-12, timbre=1.0, detune=0.12, cutoff=0.3, resonance=0.15, drive=0.2,
               env_cut=0.4, decay=0.35, sus_level=0.7, lfo_rate=5.0, **{"lfo>pitch": 0.04}, reverb=0.4, pan=pan)
    if LAST:
        s.clip("horn_high", "tones", 5, bar * BAR + beat, beats, level=0.1, attack=0.08, release=min(0.2, beats * 0.3 * s.spb),
               pitch=p + 12, interval=0, timbre=1.0, detune=0.1, cutoff=0.36, resonance=0.1, env_cut=0.35, decay=0.35,
               sus_level=0.7, lfo_rate=5.5, **{"lfo>pitch": 0.05}, reverb=0.45)

s.auto_insts()      # every sound an instrument in the lab (ctrl+I); the notes keep only what differs
s.write()
