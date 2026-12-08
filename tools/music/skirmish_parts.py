#!/usr/bin/env python3
"""The raid on the hens' other music: the lull between waves and the moments, by Claude (2026-12-05).

    python3 tools/music/skirmish_parts.py lull > projects/skirmish_lull.sfx
    python3 tools/music/skirmish_parts.py --all          # every part into projects/skirmish_<part>.sfx

Each is a project of its own, in the score's key and time (E minor, 132 BPM: skirmish.py), and the mod's
scores/skirmish.json names them: a SECTION is a loop the score moves to on a bar line, a MOMENT a one-shot laid over
whatever is playing, begun on the next beat or bar. Open one in the lab, change it, save it, and
tools/sync_score.py skirmish in the mod brings it in. Once a file has been edited in the lab the lab's file is the
source: do not write over it from here.

  lull      SECTION  eight bars: the heart slowed to the bar, the low E, a few glass notes far off, wind
  wave      MOMENT   a wave lands: a crash and a low brass fifth on the bar (the howl answered), toms down through it
  taken     MOMENT   a hen in a coyote's jaws: a glass cluster with the flat second in it, a snare
  saved     MOMENT   the thief put down, the hen loose: the pluck running up the E minor chord
  hen_lost  MOMENT   a hen gone: the horn falling B, G, E
  open      MOMENT   a coyote lies open: a breath in, noise swelling up to nothing
  won       MOMENT   the raid beaten: the horn's rise at last to E major, the pluck up it, a crash
  lost      MOMENT   the raid lost: the low E sinking
"""
import sys, os
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from sfxsong import Song, cutoff_for_hz
from noise_kit import Kit

BPM, BAR = 132, 4


def song(part, loop, tracks, about):
    return Song("Dusk at the Hen House: " + part, BPM, seed=1205 + sum(map(ord, part)), loop=loop,
                comment="E minor, 132 BPM, a part of the raid on the hens' score (skirmish.py), by Claude. " + about,
                tracks=tracks)


def pluck(s, track, beat, p, level=0.7, pan=0.0):
    s.clip("pluck", "pluck", track, beat, 1.8, level=level, attack=0.001, release="full", pitch=p, damp=0.16,
           sustain=0.9, pick=0.9, reverb=0.3, pan=pan)


def glass(s, track, beat, p, level=0.3, beats=3.0, pan=0.0, verb=0.6):
    s.clip("glass", "tones", track, beat, beats, level=level, attack=0.001, release="full", pitch=p, interval=0,
           timbre=2.0, fm_ratio=3.5, fm_depth=0.7, mod_decay=0.04, env_curve=0.6, reverb=verb, pan=pan)


def horn(s, track, beat, beats, p, level=0.2, swp=0.0):
    for det, pan in ((-0.07, -0.25), (0.07, 0.25)):
        s.clip("horn", "tones", track, beat, beats, level=level, attack=0.08, release=min(0.4, beats * 0.3 * s.spb),
               pitch=p + det, pitch_swp=swp, interval=-12, timbre=1.0, detune=0.12, cutoff=0.3, resonance=0.15,
               drive=0.2, env_cut=0.4, decay=0.35, sus_level=0.7, lfo_rate=5.0, **{"lfo>pitch": 0.04}, reverb=0.45,
               pan=pan)


def lull():
    s = song("the lull", 1, [(1.0, 0, "heart"), (0.9, 0, "embers"), (0.8, 0, "wind")], "SECTION, eight bars: between the waves")
    s.max_beat = 8 * BAR
    kit = Kit(s, kick_track=0, track=1, kick_color=0.6, kick_res=0.3, kick_drive=0.2)
    for bar in range(8):
        b0 = bar * BAR
        kit.kick(b0, 0.8)
        kit.kick(b0 + 0.75, 0.45, beats=0.5)
        if bar % 2 == 0:
            s.clip("deep", "tones", 0, b0, 2 * BAR, level=0.16, attack=0.6, release=0.8, pitch=-5, interval=12,
                   timbre=0.0, detune=0.1, cutoff=0.32)
            s.clip("wind", "noise", 2, b0, 2 * BAR, level=0.1, attack=1.6, release=1.8, filter=1,
                   cutoff=cutoff_for_hz(700), cutoff_swp=0.12 if bar % 4 == 0 else -0.12, resonance=0.4, color=0.4,
                   reverb=0.4, keyed=0)
    # far off: E5 31, B5 38, G5 34, F#5 33, never on a downbeat
    for bar, beat, p, pan in ((0, 2.5, 31, -0.4), (1, 3.0, 38, 0.4), (3, 1.5, 34, 0.2), (4, 2.5, 38, -0.3),
                             (5, 3.5, 33, 0.4), (7, 1.0, 31, 0.0)):
        glass(s, 1, bar * BAR + beat, p, level=0.2, pan=pan)
    return s


def wave():
    s = song("a wave", 0, [(1.0, 0, "hits"), (0.9, 0, "brass")], "MOMENT, two bars: a wave lands")
    kit = Kit(s, kick_track=0, track=0)
    for i, off in enumerate((0, 0.5, 0.75, 1, 1.5, 1.75, 2, 2.25, 2.5, 2.75, 3, 3.25, 3.5, 3.75)):
        kit.tom(off, n=min(5, i // 3 + (1 if i > 9 else 0)), vel=0.6 + 0.03 * i)
    kit.kick(0, 1.0)
    kit.crash(0, level=0.2)
    horn(s, 1, 0, 6, 14, level=0.22)            # B3 on the bar, over E: the howl's rise, low
    horn(s, 1, 0, 6, 7, level=0.16)
    return s


def taken():
    s = song("a hen taken", 0, [(1.0, 0, "stab")], "MOMENT, a bar: a hen in a coyote's jaws")
    kit = Kit(s, kick_track=0, track=0)
    for p, pan in ((31, -0.4), (32, 0.0), (38, 0.4)):      # E5, F5, B5
        glass(s, 0, 0, p, level=0.42, beats=3.5, pan=pan, verb=0.5)
        glass(s, 0, 0.5, p + 12, level=0.2, beats=3.0, pan=-pan, verb=0.6)
    kit.snare(0, 0.9, verb=0.5)
    return s


def saved():
    s = song("a hen saved", 0, [(1.0, 0, "run")], "MOMENT, a bar: the thief put down, the hen loose")
    for i, p in enumerate((19, 22, 26, 31, 34, 38)):       # E4 G4 B4 E5 G5 B5
        pluck(s, 0, i * 0.25, p, level=0.5 + 0.06 * i, pan=-0.4 + 0.16 * i)
    glass(s, 0, 1.5, 43, level=0.22, beats=3.0)             # E6 on top
    return s


def hen_lost():
    s = song("a hen lost", 0, [(1.0, 0, "fall")], "MOMENT, two bars: a hen gone")
    horn(s, 0, 0, 2, 26, level=0.2)
    horn(s, 0, 2, 2, 22, level=0.2)
    horn(s, 0, 4, 4, 19, level=0.2, swp=-1.0)
    return s


def open_():
    s = song("open", 0, [(1.0, 0, "breath")], "MOMENT, two beats: a coyote lies open to the finisher")
    s.clip("breath", "noise", 0, 0, 2.0, level=0.3, attack=0.85, release=0.03, filter=1, cutoff=cutoff_for_hz(900),
           cutoff_swp=0.3, resonance=0.5, color=0.2, reverb=0.3, keyed=0)
    glass(s, 0, 0, 38, level=0.14, beats=2.0, verb=0.6)
    return s


def won():
    s = song("won", 0, [(1.0, 0, "hits"), (0.9, 0, "brass"), (0.9, 0, "run")], "MOMENT, four bars: the raid beaten")
    kit = Kit(s, kick_track=0, track=0)
    kit.kick(0, 1.0)
    kit.crash(0, level=0.22)
    horn(s, 1, 0, 2, 19, level=0.18)            # E4
    horn(s, 1, 2, 6, 26, level=0.2)             # up to B4, held
    horn(s, 1, 2, 6, 23, level=0.16)            # and the G sharp: E major
    horn(s, 1, 0, 8, 7, level=0.14)             # E3 under it
    for i, p in enumerate((19, 23, 26, 31, 35, 38, 43)):   # E G# B E G# B E
        pluck(s, 2, 2 + i * 0.5, p, level=0.5 + 0.05 * i, pan=-0.45 + 0.15 * i)
    glass(s, 2, 6, 43, level=0.25, beats=6.0)
    return s


def lost():
    s = song("lost", 0, [(1.0, 0, "fall")], "MOMENT, two bars: the raid lost")
    kit = Kit(s, kick_track=0, track=0)
    kit.kick(0, 1.0, beats=0.9)
    s.clip("deep", "tones", 0, 0, 8, level=0.3, attack=0.02, release=3.0, pitch=7, pitch_swp=-12, interval=12,
           timbre=1.0, detune=0.2, cutoff=0.34, cutoff_swp=-0.2, drive=0.2, reverb=0.4)
    horn(s, 0, 0, 6, 14, level=0.16, swp=-2.0)
    return s


PARTS = dict(lull=lull, wave=wave, taken=taken, saved=saved, hen_lost=hen_lost, open=open_, won=won, lost=lost)

if __name__ == "__main__":
    arg = sys.argv[1] if len(sys.argv) > 1 else ""
    if arg == "--all":
        root = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "projects")
        for name, make in PARTS.items():
            s = make()
            s.auto_insts()
            with open(os.path.join(root, f"skirmish_{name}.sfx"), "w", encoding="utf-8") as f:
                s.write(f)
    elif arg in PARTS:
        s = PARTS[arg]()
        s.auto_insts()
        s.write()
    else:
        sys.exit(__doc__)
