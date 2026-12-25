#!/usr/bin/env python3
"""Dubstep (2026-12-24): four short tracks, each from another corner of the genre, to see what the lab can do with it.

    python3 tools/music/dubstep.py                 # writes projects/dub_*.sfx; skips the ones that exist
    python3 tools/music/dubstep.py teeth --force   # one of them, over the file that is there

  dub_1_undertow  140, F minor. The early, deep kind: a sub line with holes, chord stabs into a long echo, a siren
  dub_2_wobble    140, G minor. The bass's cutoff goes round 1, 2, 3, 4, 6 times a beat, and those speeds ARE the riff
  dub_3_teeth     145, F minor. The loud kind: FM growls, vowels, sync screeches, dives, one sound answering another
  dub_4_aurora    150, D major. The melodic kind: seven-saw chords breathing round the drums, a lead that sings

How they are made:
  - half time: the bars run at 140 but the snare falls once a bar, on beat 3. The hats keep the fast count
  - a bass is two or three instruments playing the same notes: `dub_sub` (a sine: mono, no amp, ducked by the kick) and
    the moving part an octave up on its own track with everything under ~110 Hz taken off
  - a wobble is a looping curve on the cutoff, its length a fraction of a beat. Each speed is its own instrument
    (`wob_3` = three a beat), so changing a note's instrument changes its speed. wob_fall / wob_rise are drawn by hand
  - the movers go through a track amp with its guitar controls at 0 and cab 0: distortion AFTER the filter = growl.
    A driven amp gives back one level whatever goes in, so those tracks breathe by `fader` lanes, not by `duck`
Faders are in dubstep_faders.json, set by measuring each stem.
"""
import json, os, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from sfxsong import Song, curve, cutoff_for_hz as hz
from layer_kit import LayerKit, KITS
from rolling_bass import mouth, CLEAN_AMP, SEED

SAW, PULSE, TRI, SINE = 0, 1, 2, 3
LP, BP, HP = 0, 1, 2                # `filter`
LP2, BP2, HP2 = 1, 2, 3             # `filter_2` counts from 1
S = 0.25                            # a sixteenth, in beats
FADERS = os.path.join(HERE, "dubstep_faders.json")
KICK, SNARE, HATS, PERC, SUB, BASS, ANSWER, CHORDS, LEAD, AIR = range(10)
NAMES = ["kick", "snare", "hats", "perc", "sub", "bass", "answer", "chords", "lead", "air"]


# ------------------------------------------------------------------------------------------------ shared
def start(key, title, bpm, seed, comment, swing=0.5, space={}, master={}, extra=()):
    f = (json.load(open(FADERS)) if os.path.exists(FADERS) else {}).get(key, {})
    s = Song(title, bpm, seed=seed, comment=comment, tracks=[(f.get(n, 0.7), 0, n) for n in (*NAMES, *extra)])
    s.swing = swing
    s.space(**{**dict(echo_left=round(0.75 * s.spb, 4), echo_right=round(0.5 * s.spb, 4), repeats=0.45, echo_dark=3500, echo_thin=250, echo_level=-1,
                      echo_duck=0.35, room_pre=20, room_length=1.8, room_damp=0.4, room_thin=220, room_level=-2, room_duck=0.3), **space})
    s.master(**{**dict(glue=-14, ratio=2, attack=30, release=150, volume=3, warmth=0.12, ceiling=-1), **master})
    drums(s)
    s.inst("dub_sub", "osc", wave_1=SINE, wave_2=TRI, mix=0.2, attack=0.006, release=0.03, level=0.8, duck=0.85, duck_from=KICK + 1)
    # risers and falls, for the joins
    up = curve("volume", -1, [(0, 1), (0.6, 0.6), (1, 0)])
    s.inst("riser", "noise", color=0.1, filter=BP, cutoff=hz(350), cutoff_swp=0.52, resonance=0.55, attack=0.05, release=0.02, level=0.6, reverb=0.25, curves=[up])
    s.inst("riser_tone", "osc", wave_1=SAW, wave_2=SAW, mix=0.5, detune=20, unison=3, spread=20, pitch_swp=12, cutoff=hz(500), cutoff_swp=0.45,
           resonance=0.3, attack=0.05, release=0.02, level=0.35, reverb=0.3, curves=[up])
    s.inst("boom", "osc", wave_1=SINE, pitch=-4, pitch_swp=-20, attack=0.003, decay=0.7, sus_level=0, release=0.3, level=0.8, post_drive=0.15, reverb=0.15, keyed=0)
    s.inst("fall", "noise", color=0.2, filter=LP, cutoff=hz(7000), cutoff_swp=-0.5, attack=0.002, decay=0.9, sus_level=0, release=0.3, level=0.5, reverb=0.4)
    return s


def drums(s):
    """a short kick that lands on ~50 Hz and stops, and a wide snare: a 195 Hz knock, a crack, and a tail of hiss"""
    s.inst("dub_kick", "osc", len=0.26, wave_1=SINE, pitch=-13.5, attack=0.001, decay=0.12, sus_level=0, release=0.05, level=0.95, post_drive=0.25, keyed=0,
           curves=[curve("pitch", 30, [(0, 1), (0.12, 0.45), (0.4, 0.12), (1, 0)], len=0.1)])
    s.inst("dub_kick_click", "noise", len=0.014, filter=BP, cutoff=hz(3200), resonance=0.1, attack=0.0005, release=0.012, level=0.6, keyed=0)
    s.layers("dub_kick", "dub_kick_click")
    s.inst("dub_snare", "osc", len=0.24, wave_1=SINE, wave_2=TRI, mix=0.35, pitch=9.9, attack=0.001, decay=0.075, sus_level=0, release=0.05, level=0.9, post_drive=0.3,
           reverb=0.06, keyed=0, curves=[curve("pitch", 10, [(0, 1), (0.3, 0.3), (1, 0)], len=0.04)])
    s.inst("dub_snare_crack", "noise", len=0.09, color=0.2, filter=BP, cutoff=hz(1900), resonance=0.15, attack=0.0005, decay=0.022, sus_level=0, release=0.02, level=0.6, keyed=0)
    s.inst("dub_snare_tail", "noise", len=0.42, color=0.05, filter=HP, cutoff=hz(1500), attack=0.001, decay=0.1, sus_level=0, release=0.1, level=0.6, post_drive=0.15,
           reverb=0.22, keyed=0)
    s.layers("dub_snare", "dub_snare_crack", "dub_snare_tail")
    s.neon = LayerKit(s, KITS["neon"], tracks={"*": HATS}, prefix="neon_", human=0.2, drums=["hat", "open_hat", "ride", "crash", "shaker"], gain=1.4)
    s.tr = LayerKit(s, KITS["tr"], tracks={"*": PERC, "clap": SNARE}, prefix="tr_", human=0.2, drums=["rim", "clap", "tom"])
    s.choke("neon_open_hat", "neon_hat")


def at(s, bar, step):
    """a step (sixteenths) of a bar in beats; every second one late by the song's swing"""
    pair, f = divmod(step, 2)
    f = f * s.swing if f <= 1 else s.swing + (f - 1) * (1 - s.swing)
    return bar * 4 + (pair + f) / 2


def play(s, name, track, beat, beats, pitch=None, level=1.0, seed=SEED, only=None, **kw):
    """a note of an instrument and of its layers. A layer with a length of its own (a strike) keeps it"""
    group = next((l for l in s.layer_sets if l[0] == name), (name,))
    for n in group:
        o = s.insts[n][1]
        k = dict(kw)
        if pitch is not None and s.insts[n][0] != "noise": k["pitch"] = pitch
        if level != 1.0: k["level"] = round(min(1.0, o.get("level", 0.8) * level), 4)
        s.note(n, track, beat, o["len"] / s.spb if "len" in o else beats, seed=seed, **k)


def beat(s, bar, kicks=(0,), snares=(8,), hats="", ghosts=(), clap=False, shaker=False, kick=1.0):
    """hats: 16 characters, x loud, o medium, . soft, O open"""
    for k in kicks: play(s, "dub_kick", KICK, at(s, bar, k), 1, level=kick * (1 if k == 0 else 0.88))
    for n in snares: play(s, "dub_snare", SNARE, at(s, bar, n), 1, seed=None)
    for n, v in ghosts: play(s, "dub_snare", SNARE, at(s, bar, n), 1, level=v, seed=None)
    if clap:
        for n in snares: s.tr.hit("clap", at(s, bar, n), vel=0.8)
    for i, c in enumerate(hats.replace(" ", "")):
        if c == "O": s.neon.hit("open_hat", at(s, bar, i), vel=0.7)
        elif c in "xo.": s.neon.hit("hat", at(s, bar, i), vel={"x": 0.95, "o": 0.65, ".": 0.4}[c])
    if shaker:
        for i in range(0, 16, 2): s.neon.hit("shaker", at(s, bar, i), vel=0.7 if i % 4 else 0.45)


def roll(s, bar, bars=4):
    """the snare roll into a drop: quarters, eighths, sixteenths, and the last beat left empty"""
    n = bars * 4
    b, i = 0.0, 0
    while b < n - 1:
        play(s, "dub_snare", SNARE, bar * 4 + b, 1, level=0.2 + 0.45 * b / n, seed=None)
        b += 1 if b < n / 2 else 0.5 if b < n * 0.75 else 0.25


def lift(s, bar, bars, root, tone=True):
    """what leads into a drop at `bar`: a riser over the bars before it, stopping a beat short"""
    b, n = (bar - bars) * 4, bars * 4 - 1
    s.note("riser", AIR, b, n)
    if tone: s.note("riser_tone", AIR, b, n, seed=SEED, pitch=root)
    if bars >= 4:                                   # a build held back a little: the drop needs somewhere to go
        for t in (KICK, SNARE, CHORDS, LEAD, AIR): trim(s, t, bar - bars, bars, -3.5)


def land(s, bar, vel=0.9):
    s.neon.hit("crash", bar * 4, vel=vel)
    s.note("boom", PERC, bar * 4, 4, seed=SEED)
    s.note("fall", AIR, bar * 4, 6)


def breathe(s, track, bar, bars, depth=0.75, snare=0.6, kicks=(0,), back=0.4):
    """the fader dips under kick and snare and comes back: a sidechain as a lane a bar long, so it can be redrawn"""
    hits = sorted([(k / 16, 1.0) for k in kicks] + [(0.5, snare)])
    pts = []
    for i, (x, d) in enumerate(hits):
        end = hits[i + 1][0] if i + 1 < len(hits) else 1.0
        pts += [(x, d), (min(x + 0.02, end), d), (min(x + back / 4, end - 0.012), 0), (end - 0.011, 0)]
    s.lane(track, bar * 4, bars * 4, curve("fader", -depth, pts + [(1, 1)], len=4 * s.spb, loop=True))


def trim(s, track, bar, bars, db):
    s.lane(track, bar * 4, bars * 4, curve("fader", round(10 ** (db / 20) - 1, 4), [(0, 1), (1, 1)]))


def wobbles(s, prefix, patch, lo, depth, speeds=(1, 2, 3, 4, 6), layer=None):
    """one instrument per speed. Each turn starts part open (or the note has no attack), opens fast and shuts slowly"""
    turn = [(0, 0.25), (0.28, 1), (0.5, 0.75), (1, 0)]
    drawn = {f"{prefix}_{n}": (turn, s.spb / n, True) for n in speeds}
    def peaks(xs): return [p for a, b in zip(xs, xs[1:]) for p in ((a, 0.0), (a + (b - a) * 0.35, 1.0))] + [(1, 0)]
    drawn[prefix + "_fall"] = (peaks([0, 0.08, 0.17, 0.28, 0.42, 0.62, 1]), 0, False)      # running down, over the whole note
    drawn[prefix + "_rise"] = (peaks([0, 0.38, 0.58, 0.72, 0.83, 0.92, 1]), 0, False)
    for name, (pts, n, loop) in drawn.items():
        s.inst(name, "osc", **patch, cutoff=hz(lo), curves=[curve("cutoff", depth, pts, len=n, loop=loop, shape="smooth")])
        if layer:       # a high-passed twin for the top, which opens and shuts by its volume
            s.inst(name + "_top", "osc", **layer, curves=[curve("volume", -1, [(x, 1 - y) for x, y in pts], len=n, loop=loop, shape="smooth")])
            s.layers(name, name + "_top")


# ------------------------------------------------------------------------------------------------ 1. undertow
def undertow():
    s = start("undertow", "Dub 1: undertow", 140, 1401, "deep: a sub with holes, chord stabs into the echo", swing=0.57,
              space=dict(repeats=0.62, echo_dark=2600, room_length=3.0, room_level=0), master=dict(volume=2, ratio=1.7))
    F = -16
    # the sub's upper half: what a small speaker hears of it. Dull, until drop two puts a triplet wobble on its filter
    s.inst("reed", "osc", wave_1=SAW, wave_2=SAW, mix=0.5, detune=14, attack=0.008, release=0.05, level=0.6, cutoff=hz(300), resonance=0.25, env_cut=0.1, mod_decay=0.12,
           post_drive=0.4, filter_2=HP2, cutoff_2=hz(110), duck=0.5, duck_from=KICK + 1)
    s.inst("stab", "osc", wave_1=SAW, wave_2=PULSE, width=0.3, mix=0.4, detune=9, unison=3, spread=14, attack=0.003, decay=0.09, sus_level=0, release=0.08, level=0.34,
           cutoff=hz(650), resonance=0.2, env_cut=0.2, mod_decay=0.06, filter_2=HP2, cutoff_2=hz(260), echo=0.75, reverb=0.35)
    s.inst("haze", "osc", wave_1=TRI, wave_2=SAW, mix=0.35, detune=13, unison=5, spread=24, attack=1.5, release=1.6, level=0.2, cutoff=hz(900), lfo_rate=0.13, lfo_cut=0.08,
           filter_2=HP2, cutoff_2=hz(220), reverb=0.6)
    s.inst("reedpipe", "osc", wave_1=TRI, wave_2=SINE, mix=0.4, noise=0.05, attack=0.05, release=0.16, decay=0.8, sus_level=0.75, level=0.45, cutoff=hz(2400), echo=0.4, reverb=0.45,
           curves=[curve("c2.depth", -1, [(0, 1), (0.35, 0.9), (1, 0)], len=0.9),
                   curve("pitch", 0.22, [(0, 0), (0.25, 1), (0.75, -1), (1, 0)], len=0.19, loop=True, shape="smooth")])      # vibrato, once a note is held
    s.inst("siren", "osc", wave_1=SINE, wave_2=PULSE, mix=0.2, attack=0.02, release=0.4, level=0.3, cutoff=hz(2500), echo=0.8, reverb=0.4,
           curves=[curve("pitch", 5, [(0, 0), (0.5, 1), (1, 0)], len=s.spb / 2, loop=True, shape="smooth"), curve("volume", -1, [(0, 0), (0.5, 0.1), (1, 1)])])
    # (step, length, semitones, slides here from the note before). Four bars; nothing on the snare but what rings through it
    LINE = [[(0, 5, 0, 0), (6, 1.5, 0, 0), (11, 3, 3, 0), (14, 2, -2, 0.7)],
            [(0, 6, 0, 0), (10, 2, 7, 0), (12, 3, 5, 0.6)],
            [(0, 5, 0, 0), (6, 1.5, 0, 0), (11, 3, 3, 0), (14, 2, -2, 0.7)],
            [(0, 3, -4, 0), (3, 4, -4, 0), (10, 2, 1, 0), (12, 4, 1, 0)]]
    FM9, DB9 = (11, 15, 18, 22), (8, 11, 15, 20)

    def bass(bar, mid=True):
        for st, n, iv, sl in LINE[bar % 4]:
            b, l = at(s, bar, st), at(s, bar, st + n) - at(s, bar, st)
            kw = dict(legato=sl) if sl else {}
            s.note("dub_sub", SUB, b, l, seed=SEED, pitch=F + iv, **kw)
            if mid: s.note("reed", BASS, b, l, seed=SEED, pitch=F + 12 + iv, **kw)

    def stabs(bar, level=1.0):
        for st in {0: (6,), 1: (3,), 2: (6, 9), 3: (3,)}[bar % 4]:
            for i, p in enumerate(DB9 if bar % 4 == 3 else FM9):
                s.note("stab", CHORDS, at(s, bar, st), 1.0, pitch=p, level=round(0.34 * level, 3), pan=(-0.4, 0.3, -0.15, 0.4)[i])

    def haze(bar):
        for i, p in enumerate(FM9 if bar % 8 < 4 else DB9): s.note("haze", AIR, bar * 4, 17.5, pitch=p - 12 if i == 0 else p, pan=(-0.5, 0.4, -0.2, 0.5)[i])

    def tune(bar, second=False):
        A = [(0, 6, 27), (6, 2, 25), (8, 7, 23), (20, 4, 22), (24, 7, 20)]
        B = [(0, 6, 27), (6, 2, 28), (8, 6, 25), (14, 2, 23), (16, 10, 21), (28, 4, 20)]      # the G flat: the dark step above the root
        for st, n, p in B if second else A:
            s.note("reedpipe", LEAD, at(s, bar, st), n * S, seed=SEED, pitch=p)

    def groove(bar, busy=False):
        k = ((0,), (0, 11), (0, 3), (0, 10))[bar % 4]
        beat(s, bar, k, (8,), "--o.--x.--o.-xO-" if bar % 2 else "--o.--x---o.--x.", ghosts=((15, 0.22),) if bar % 4 == 1 else ((5, 0.2),) if busy else (), shaker=busy)
        for st in {1: (13,), 3: (5, 14)}.get(bar % 4, ()): s.tr.hit("rim", at(s, bar, st), vel=0.6, echo=0.5)

    s.marker(0, "intro")
    for b in (0, 4): haze(b)
    for b in range(0, 8): stabs(b, 0.7 + 0.04 * b)
    for b in range(4, 8): beat(s, b, (), (), "--o.--x---o.--x.")
    for b in (2, 3, 6): s.tr.hit("rim", at(s, b, 5), vel=0.6, echo=0.6)
    s.note("siren", LEAD, 7 * 4, 2.5, seed=SEED, pitch=15); lift(s, 8, 2, 8, tone=False)
    s.marker(32, "drop")
    land(s, 8, 0.6)
    for b in range(8, 24): groove(b); bass(b); stabs(b)
    for b in (16, 20): haze(b)
    tune(16); tune(20, True)
    s.marker(96, "break")
    for b in (24, 28): haze(b)
    for b in range(24, 32): stabs(b); beat(s, b, (0,) if b >= 28 else (), (), "--o.--x---o.--x.")
    tune(24); tune(28, True)
    s.note("siren", PERC, 31 * 4, 2.5, seed=SEED, pitch=15); lift(s, 32, 2, 8, tone=False)
    s.marker(128, "drop_two_the_reed_wobbles")
    land(s, 32, 0.7)
    for b in range(32, 48): groove(b, busy=True); bass(b); stabs(b)
    for b in (40, 44): haze(b)
    tune(40); tune(44, True)
    # the same notes; only the filter moves: quarter triplets, then eighth triplets for the last two bars of each eight
    for a in (32, 40):
        s.lane(BASS, a * 4, 24, curve("cutoff", 0.3, [(0, 0), (0.35, 1), (1, 0)], len=s.spb * 2 / 3, loop=True, shape="smooth"))
        s.lane(BASS, a * 4 + 24, 8, curve("cutoff", 0.36, [(0, 0), (0.35, 1), (1, 0)], len=s.spb / 3, loop=True, shape="smooth"))
    s.marker(192, "out")
    for b in range(48, 52): beat(s, b, (0,), (8,) if b < 51 else (), "--o.--x---o.--x."); stabs(b, 0.8)
    haze(48); s.note("dub_sub", SUB, 48 * 4, 14, seed=SEED, pitch=F, release=1.5)
    return s


# ------------------------------------------------------------------------------------------------ 2. wobble
def wobble():
    s = start("wobble", "Dub 2: wobble", 140, 1402, "the speed of the wobble is the riff", swing=0.54)
    G = -14
    patch = dict(wave_1=SAW, wave_2=PULSE, width=0.35, mix=0.45, detune=9, attack=0.003, release=0.02, level=0.75, resonance=0.42, filter_2=HP2, cutoff_2=hz(105))
    top = dict(wave_1=SAW, wave_2=PULSE, width=0.2, mix=0.5, detune=14, noise=0.2, attack=0.003, release=0.02, level=0.65, filter=HP, cutoff=hz(1800))
    wobbles(s, "wob", patch, 130, 0.6, layer=top)
    s.amp(BASS, **CLEAN_AMP, gain=0.3, level=2, double=0.35); s.eq(BASS, high=4, highf=2200)
    # the answers: a mouth (two band-passes) and an oscillator in sync, torn upwards
    src = dict(wave_1=SAW, wave_2=PULSE, width=0.2, mix=0.4, detune=8, attack=0.004, release=0.03, filter=BP, cutoff=0, resonance=0.72)
    for w, v, n in (("yoi", "ioi", 1), ("wow", "uau", 0.5)):
        s.inst(w, "osc", **src, level=0.8, curves=[mouth(0, v, s.spb * n)])
        s.inst(w + "_f2", "osc", **src, level=0.65, curves=[mouth(1, v, s.spb * n)])
        s.layers(w, w + "_f2")
    s.inst("tear", "osc", wave_1=PULSE, wave_2=SAW, mix=1, sync=1, attack=0.003, release=0.03, level=0.5, cutoff=hz(4500), interval=3, filter_2=HP2, cutoff_2=hz(250),
           curves=[curve("interval", 19, [(0, 0), (0.7, 1), (1, 0.6)])])
    s.amp(ANSWER, **CLEAN_AMP, gain=0.35, level=2, double=0.55); s.eq(ANSWER, high=4, highf=2500)
    s.inst("skank", "osc", wave_1=PULSE, wave_2=TRI, width=0.4, mix=0.5, attack=0.003, decay=0.12, sus_level=0.2, release=0.04, level=0.3, cutoff=hz(1600), env_cut=0.12, mod_decay=0.05,
           filter_2=HP2, cutoff_2=hz(280), echo=0.2, reverb=0.2)
    s.inst("bell", "tones", timbre=2, interval=0, fm_ratio=2, fm_depth=1.8, env_fm=1, mod_decay=0.25, attack=0.002, decay=0.45, sus_level=0.15, release=0.2, level=0.5, echo=0.45, reverb=0.35)
    # two bars: (beat, length, instrument, semitones). The snare is on beats 2 and 6
    A = [(0, 1.5, "wob_2", 0), (1.5, 0.5, "wob_4", 0), (2, 1, "wob_3", 0), (3, 1, "wob_4", 3),
         (4, 1, "wob_1", 0), (5, 1, "wob_6", 0), (6, 1, "wob_2", -2), (7, 1, "wob_3", -2)]
    B = [(0, 1.5, "wob_2", 0), (1.5, 0.5, "wob_4", 0), (2, 1, "wob_3", 0), (3, 1, "wob_4", 5),
         (4, 2, "wob_fall", 0), (6, 0.5, "yoi", 0), (6.5, 0.5, "yoi", 3), (7, 1, "tear", 0)]
    C = [(0, 0.75, "wob_4", 0), (0.75, 0.75, "wob_4", 0), (1.5, 0.5, "wow", 7), (2, 1, "wob_3", 0), (3, 1, "wob_6", 1),
         (4, 0.75, "wob_4", 0), (4.75, 0.75, "wob_4", 0), (5.5, 0.5, "wow", 7), (6, 1, "tear", 0), (7, 1, "wob_1", -2)]
    D = [(0, 0.75, "wob_4", 0), (0.75, 0.75, "wob_4", 0), (1.5, 0.5, "wow", 7), (2, 1, "wob_3", 0), (3, 1, "wob_6", 1),
         (4, 2.5, "wob_rise", 0), (6.5, 0.5, "yoi", 3), (7, 0.5, "yoi", 5), (7.5, 0.5, "wow", 7)]

    def bass(bar, pat):
        for b, n, name, iv in pat:
            wob = name.startswith("wob")
            play(s, name, BASS if wob else ANSWER, bar * 4 + b, n - 0.03, G + 12 + iv)
            s.note("dub_sub", SUB, bar * 4 + b, n - 0.03, seed=SEED, pitch=G + iv)

    HOOK = [(0, 3, 22), (3, 3, 25), (6, 4, 29), (12, 2, 27), (14, 2, 25), (16, 3, 27), (19, 3, 25), (22, 6, 20),
            (32, 3, 22), (35, 3, 25), (38, 4, 29), (44, 2, 30), (46, 2, 29), (48, 6, 27), (54, 2, 25), (56, 6, 24)]
    CH = [(10, 13, 17), (8, 13, 17), (6, 10, 15), (5, 9, 12)]                  # Gm, Bb/F, Cm/Eb, D

    def hook(bar, level=1.0):
        for st, n, p in HOOK: s.note("bell", LEAD, at(s, bar, st), n * S + 0.4, seed=SEED, pitch=p, level=round(0.5 * level, 3))

    def skank(bar, level=1.0):
        for st in (4, 6, 12, 14):
            for i, p in enumerate(CH[bar % 4]): s.note("skank", CHORDS, at(s, bar, st), 0.4, pitch=p, level=round(0.3 * level * (1 if st % 8 == 4 else 0.6), 3), pan=(-0.3, 0, 0.3)[i])

    def groove(bar, two=False):
        k = ((0, 6), (0, 10), (0, 6), (0, 3, 10))[bar % 4]
        beat(s, bar, k, (8,), "x-o-x-o.x-o-x-O-" if two else "--x---x.--x---xO", ghosts=((15, 0.3),) if bar % 4 == 3 else (), clap=True, shaker=two)

    s.marker(0, "intro")
    for b in range(0, 8): skank(b)
    hook(0); hook(4)
    for b in range(4, 8): beat(s, b, (0,), (8,) if b < 7 else (), "--x---x.--x---x.")
    s.marker(32, "build")
    for b in range(8, 12): skank(b); beat(s, b, (0, 4, 8, 12) if b < 11 else (0, 4, 8), (), "--x---x---x---x-" if b < 11 else "", kick=0.6)
    hook(8); roll(s, 8); lift(s, 12, 4, 10)
    play(s, "yoi", ANSWER, 47, 0.96, G + 12)                                   # the bar's last beat: one word, alone
    s.marker(48, "drop")
    land(s, 12)
    for b in range(12, 28): groove(b)
    for i, p in enumerate((A, B, A, B, A, B, C, D)): bass(12 + 2 * i, p)
    for b in range(20, 28): skank(b, 0.6)
    s.marker(112, "break")
    for b in range(28, 36): skank(b); beat(s, b, (0,) if b < 32 else (0, 4, 8, 12) if b < 35 else (0, 4, 8), (8,) if b < 32 else (), "--x---x.--x---x." if b < 35 else "", kick=1 if b < 32 else 0.6)
    hook(28); hook(32)
    for b in range(28, 32): s.note("dub_sub", SUB, b * 4, 3.6, seed=SEED, pitch=G + (0, -2, -4, -5)[b % 4])
    roll(s, 32); lift(s, 36, 4, 10)
    play(s, "wow", ANSWER, 143, 0.46, G + 12); play(s, "yoi", ANSWER, 143.5, 0.46, G + 15)
    s.marker(144, "drop_two")
    land(s, 36)
    for b in range(36, 52): groove(b, two=True)
    for i, p in enumerate((C, D, C, B, C, D, A, D)): bass(36 + 2 * i, p)
    hook(44, 0.7); hook(48, 0.7)
    for a in (12, 36):
        breathe(s, BASS, a, 16, 0.6, 0.4, kicks=(0, 6)); breathe(s, ANSWER, a, 16, 0.4, 0.35, kicks=(0, 6))
    s.marker(208, "out")
    land(s, 52, 0.7)
    play(s, "wob_fall", BASS, 208, 6, G + 12); s.note("dub_sub", SUB, 208, 6, seed=SEED, pitch=G, release=1.0)
    for i, p in enumerate(CH[0]): s.note("skank", CHORDS, 208, 1.0, pitch=p)
    return s


# ------------------------------------------------------------------------------------------------ 3. teeth
def growls(s):
    """the growls (on BASS) and what answers them (on ANSWER), with those tracks' amps; dub_metal.py uses them too"""
    # a growl is three things moving together: how hard a sine is bent (FM depth), a mouth over it, and its top end
    def growl(name, per, ratio, depth, word, shape=((0, 0.3), (0.3, 1), (0.65, 0.45), (1, 0.05)), loop=True):
        n = s.spb / per if per else 0
        fm = curve("fm_depth", depth, list(shape), len=n, loop=loop, shape="smooth")
        base = dict(timbre=2, interval=0, fm_ratio=ratio, fm_depth=0.4, env_fm=0, attack=0.003, release=0.02)
        s.inst(name, "tones", **base, level=0.7, post_drive=0.45, cutoff=hz(3500), filter_2=HP2, cutoff_2=hz(110), curves=[fm])
        s.inst(name + "_mouth", "tones", **{**base, "detune": 0.12}, level=0.8, filter=BP, cutoff=0, resonance=0.7, post_drive=0.4, curves=[fm, mouth(1, word, n, loop)])
        s.inst(name + "_teeth", "osc", wave_1=SAW, wave_2=PULSE, width=0.12, mix=0.5, detune=18, noise=0.35, attack=0.003, release=0.02, level=0.6, filter=HP, cutoff=hz(2600), post_drive=0.35,
               curves=[curve("volume", -1, [(x, 1 - y) for x, y in shape], len=n, loop=loop, shape="smooth")])
        s.layers(name, name + "_mouth", name + "_teeth")
    growl("growl_2", 2, 1, 6.5, "uau")
    growl("growl_3", 3, 1, 6.0, "oao")
    growl("growl_4", 4, 0.5, 6.5, "uaeu")
    growl("snarl", 0, 0.5, 7.5, "uoaei", ((0, 0.1), (0.5, 0.6), (0.85, 1), (1, 0.3)), loop=False)        # opens once, over its whole note
    growl("bark", 0, 1.5, 7.0, "aeu", ((0, 1), (0.4, 0.55), (1, 0)), loop=False)                          # the other way: open, then shut
    growl("clank", 0, 3.5, 5.0, "ieo", ((0, 1), (0.25, 0.5), (0.5, 0.8), (1, 0)), loop=False)             # not a whole ratio: metal
    s.amp(BASS, **CLEAN_AMP, gain=0.35, level=2, double=0.4); s.eq(BASS, high=5, highf=2200)
    src = dict(wave_1=SAW, wave_2=PULSE, width=0.15, mix=0.45, detune=9, attack=0.004, release=0.025, filter=BP, cutoff=0, resonance=0.78)
    s.inst("yai", "osc", **src, level=0.85, curves=[mouth(0, "iai", s.spb / 2)])
    s.inst("yai_f2", "osc", **src, level=0.75, curves=[mouth(1, "iai", s.spb / 2)])
    s.layers("yai", "yai_f2")
    # sync: the note stays, the second oscillator is dragged up through its harmonics
    s.inst("screech", "osc", wave_1=PULSE, wave_2=SAW, mix=1, sync=1, interval=5, attack=0.002, release=0.02, level=0.55, cutoff=hz(6000), filter_2=HP2, cutoff_2=hz(400), unison=3, spread=12,
           curves=[curve("interval", 17, [(0, 0.1), (0.5, 1), (1, 0.1)], len=s.spb / 4, loop=True, shape="smooth"), curve("pitch", 5, [(0, -1), (0.25, 0), (1, 0)], len=0.16)])
    s.inst("dive", "osc", wave_1=PULSE, wave_2=SAW, width=0.25, mix=0.5, detune=10, attack=0.002, release=0.02, level=0.55, cutoff=hz(5000), resonance=0.3, filter_2=HP2, cutoff_2=hz(200),
           curves=[curve("pitch", 24, [(0, 1), (0.4, 0.3), (1, 0)])])
    s.amp(ANSWER, **CLEAN_AMP, gain=0.4, level=2, double=0.6); s.eq(ANSWER, high=4, highf=2500)


def teeth():
    s = start("teeth", "Dub 3: teeth", 145, 1403, "FM growls, vowels, sync screeches; one sound answers another",
              space=dict(repeats=0.35, room_length=1.4, echo_duck=0.6, room_duck=0.5), master=dict(volume=4.5, ratio=2.5, warmth=0.2))
    F = -16
    growls(s)
    s.inst("hit", "osc", wave_1=SAW, wave_2=SAW, mix=0.5, detune=12, unison=5, spread=22, attack=0.002, decay=0.16, sus_level=0.15, release=0.06, level=0.32, cutoff=hz(5000), env_cut=0.1,
           mod_decay=0.1, filter_2=HP2, cutoff_2=hz(200), reverb=0.35, echo=0.15)
    s.inst("pad", "osc", wave_1=SAW, wave_2=TRI, mix=0.5, detune=11, unison=5, spread=22, attack=0.8, release=1.0, level=0.2, cutoff=hz(700), filter_2=HP2, cutoff_2=hz(180), reverb=0.5)
    s.inst("keys", "tones", timbre=2, interval=0, fm_ratio=3, fm_depth=1.4, env_fm=1, mod_decay=0.12, attack=0.002, decay=0.35, sus_level=0.05, release=0.15, level=0.5, echo=0.4, reverb=0.45)
    MID = ("growl", "snarl", "bark", "clank")
    # two bars: (beat, length, instrument, semitones over the root, octaves more). Snare on beats 2 and 6
    A = [(0, 1, "growl_2", 0), (1, 0.5, "yai", 0), (1.5, 0.5, "growl_4", 0), (2, 0.5, "screech", 0), (2.5, 0.5, "bark", 3), (3, 1, "growl_3", 0),
         (4, 0.5, "clank", 0), (4.5, 0.25, "clank", 0), (5, 0.5, "snarl", 0), (5.5, 0.5, "yai", 1), (6, 0.75, "dive", 0), (7, 1, "growl_4", -2)]
    B = [(0, 1, "growl_2", 0), (1, 0.5, "yai", 0), (1.5, 0.5, "growl_4", 0), (2, 0.5, "screech", 0), (2.5, 0.5, "bark", 3), (3, 1, "growl_3", 0),
         (4, 1 / 3, "bark", 0), (4 + 1 / 3, 1 / 3, "bark", 0), (4 + 2 / 3, 1 / 3, "bark", 0), (5, 1, "snarl", 5), (6, 0.5, "screech", 3), (6.5, 0.5, "screech", 1), (7, 0.5, "yai", 0)]
    C = [(0, 0.5, "bark", 0), (0.75, 0.5, "bark", 0), (1.5, 0.5, "screech", 0), (2, 1, "growl_3", 0), (3, 0.5, "clank", 3), (3.5, 0.5, "clank", 1),
         (4, 0.5, "bark", 0), (4.75, 0.5, "bark", 0), (5.5, 0.5, "yai", 7), (6, 1.5, "growl_4", -2), (7.5, 0.25, "clank", 0)]
    D = [(0, 0.5, "bark", 0), (0.75, 0.5, "bark", 0), (1.5, 0.5, "screech", 0), (2, 1, "growl_3", 0), (3, 0.5, "clank", 3), (3.5, 0.5, "clank", 1),
         (4, 2, "snarl", 0), (6, 0.25, "clank", 0), (6.25, 0.25, "clank", 0), (6.5, 0.25, "clank", 3), (6.75, 0.25, "clank", 5), (7, 0.75, "dive", 0)]

    def bass(bar, pat):
        for b, n, name, iv in pat:
            mid = name.startswith(MID)
            up = 24 if name in ("screech", "dive") else 12
            play(s, name, BASS if mid else ANSWER, bar * 4 + b, n - 0.03, F + up + iv)
            s.note("dub_sub", SUB, bar * 4 + b, n - 0.04, seed=SEED, pitch=F + iv, **(dict(level=0.55) if not mid else {}))

    CH = [(-4, 3, 8, 11), (-8, 4, 8, 11), (-1, 3, 6, 11), (-6, 1, 6, 10)]              # Fm, Db, Ab, Eb
    TUNE = [(0, 23), (3, 20), (6, 27), (10, 25), (12, 23), (16, 25), (19, 23), (22, 20), (26, 23), (32, 23), (35, 20), (38, 30), (42, 27), (44, 25), (48, 27), (51, 25), (54, 22), (58, 18)]

    def calm(bar, drums=True):
        for i, p in enumerate(CH[bar % 4]): s.note("pad", CHORDS, bar * 4, 5, pitch=p, pan=(0, -0.4, 0.4, 0.1)[i])
        if drums: beat(s, bar, (0, 10), (8,), "x-.-x-.-x-.-x-.-")

    def tune(bar, level=1.0):
        for st, p in TUNE: s.note("keys", LEAD, at(s, bar, st), 1.6, seed=SEED, pitch=p, level=round(0.5 * level, 3))

    def hits(bar):
        for st, ch in ((0, 0), (3, 0), (6, 1)):
            for i, p in enumerate(CH[ch]): s.note("hit", CHORDS, at(s, bar, st), 0.9, pitch=p + 12, pan=(0, -0.4, 0.4, 0.1)[i])

    def groove(bar, fill=False, two=False):
        k = ((0, 6), (0, 3, 11), (0, 6), (0, 10))[bar % 4]
        beat(s, bar, k, (8,), "x.o.x.o.x.o.x.O-" if two else "x-o-x-o-x-o-x-O-", ghosts=((13, 0.4), (14, 0.5), (15, 0.65)) if fill else (), clap=True)

    def build(bar, root):
        for b in range(bar, bar + 4):
            for i, p in enumerate(CH[b % 4]): s.note("pad", CHORDS, b * 4, 4 if b < bar + 3 else 3, pitch=p, pan=(0, -0.4, 0.4, 0.1)[i])
            beat(s, b, (0, 4, 8, 12) if b < bar + 3 else (0, 4, 8), (), "", kick=0.6)
        s.lane(CHORDS, bar * 4, 16, curve("cutoff", 0.35, [(0, 0), (1, 1)]))
        roll(s, bar); lift(s, bar + 4, 4, root)

    s.marker(0, "intro")
    for b in range(0, 8): calm(b, b >= 4)
    tune(0); tune(4)
    s.marker(32, "build")
    build(8, 8); tune(8, 0.8)
    play(s, "yai", ANSWER, 47, 0.22, F + 12); play(s, "yai", ANSWER, 47.5, 0.46, F + 12)
    s.marker(48, "drop")
    land(s, 12, 1)
    for b in range(12, 28): groove(b, fill=b % 8 == 3, two=b >= 20)
    for i, p in enumerate((A, B, A, D, C, D, C, B)): bass(12 + 2 * i, p)
    for b in (12, 20): hits(b)
    s.marker(112, "break")
    for b in range(28, 32): calm(b)
    tune(28)
    for b in range(28, 32): s.note("dub_sub", SUB, b * 4, 3.8, seed=SEED, pitch=(F, F - 4 + 12, F + 3, F - 2)[b % 4])
    build(32, 8); tune(32, 0.8)
    play(s, "bark", BASS, 143, 0.3, F + 12); play(s, "bark", BASS, 143.5, 0.3, F + 12)
    s.marker(144, "drop_two")
    land(s, 36, 1)
    for b in range(36, 52): groove(b, fill=b % 8 == 3, two=True)
    for i, p in enumerate((C, D, A, B, C, D, A, D)): bass(36 + 2 * i, p)
    for b in (36, 40, 44, 48): hits(b)
    for a in (12, 36):
        breathe(s, BASS, a, 16, 0.6, 0.5, kicks=(0, 6), back=0.3); breathe(s, ANSWER, a, 16, 0.4, 0.3, back=0.3); breathe(s, CHORDS, a, 16, 0.6, 0.6)
    s.marker(208, "out")
    land(s, 52, 1); hits(52)
    play(s, "snarl", BASS, 208, 4, F + 12); s.note("dub_sub", SUB, 208, 4, seed=SEED, pitch=F, release=0.8)
    return s


# ------------------------------------------------------------------------------------------------ 4. aurora
def aurora():
    s = start("aurora", "Dub 4: aurora", 150, 1404, "melodic: wide chords breathing round the drums, a lead that sings",
              space=dict(repeats=0.45, echo_dark=5000, room_length=2.8, room_level=0), master=dict(volume=3.5, warmth=0.1))
    # seven copies of two saws: the chord. A second, high-passed set an octave up is the air on top of it
    s.inst("wide", "osc", wave_1=SAW, wave_2=SAW, mix=0.5, detune=7, unison=7, spread=19, attack=0.006, release=0.1, level=0.3, cutoff=hz(6500), filter_2=HP2, cutoff_2=hz(170), reverb=0.25)
    s.inst("wide_air", "osc", wave_1=SAW, wave_2=PULSE, mix=0.4, detune=11, unison=5, spread=28, noise=0.06, attack=0.006, release=0.1, level=0.14, filter=HP, cutoff=hz(3000), reverb=0.3)
    s.layers("wide", "wide_air")
    s.inst("floor", "osc", wave_1=SAW, wave_2=SINE, phase=180, mix=0.4, attack=0.005, release=0.05, level=0.6, cutoff=hz(500), post_drive=0.35, filter_2=HP2, cutoff_2=hz(100))
    turn = [(0, 0.3), (0.3, 1), (0.6, 0.4), (1, 0.05)]
    for name, per in (("sing_2", 2), ("sing_3", 3), ("sing_4", 4)):                 # growls with their manners on: the fills
        fm = curve("fm_depth", 4.5, turn, len=s.spb / per, loop=True, shape="smooth")
        base = dict(timbre=2, interval=0, fm_ratio=1, fm_depth=0.5, env_fm=0, attack=0.004, release=0.03)
        s.inst(name, "tones", **base, level=0.7, post_drive=0.35, cutoff=hz(4000), filter_2=HP2, cutoff_2=hz(120), curves=[fm])
        s.inst(name + "_mouth", "tones", **base, level=0.7, filter=BP, cutoff=0, resonance=0.7, post_drive=0.3, curves=[fm, mouth(1, "oao", s.spb / per)])
        s.layers(name, name + "_mouth")
    s.amp(ANSWER, **CLEAN_AMP, gain=0.25, level=2, double=0.5); s.eq(ANSWER, high=3, highf=2500)
    vib = [curve("c2.depth", -1, [(0, 1), (0.4, 0.9), (1, 0)], len=0.6), curve("pitch", 0.2, [(0, 0), (0.25, 1), (0.75, -1), (1, 0)], len=0.18, loop=True, shape="smooth")]
    s.inst("voice", "osc", wave_1=SAW, wave_2=PULSE, width=0.3, mix=0.4, detune=8, unison=3, spread=9, attack=0.008, release=0.09, decay=0.6, sus_level=0.8, level=0.45, cutoff=hz(3600),
           env_cut=0.1, mod_decay=0.3, resonance=0.12, filter_2=HP2, cutoff_2=hz(280), echo=0.35, reverb=0.35, curves=vib)
    s.inst("glass", "tones", timbre=2, interval=0, fm_ratio=2, fm_depth=1.3, env_fm=1, mod_decay=0.2, attack=0.002, decay=0.5, sus_level=0.05, release=0.2, level=0.28, echo=0.35, reverb=0.45)
    s.inst("pluck", "osc", wave_1=SAW, wave_2=PULSE, width=0.25, mix=0.4, detune=8, unison=3, spread=16, attack=0.002, decay=0.14, sus_level=0, release=0.06, level=0.32, cutoff=hz(900),
           env_cut=0.22, mod_decay=0.08, resonance=0.2, filter_2=HP2, cutoff_2=hz(300), echo=0.4, reverb=0.3)
    # G A Bm D/F#, then G A Bm Bm: (bass, chord), the chord's notes moving as little as they can
    CH = [(-14, (10, 14, 17, 21)), (-12, (7, 12, 16, 19)), (-10, (9, 14, 17, 21)), (-15, (9, 12, 17, 21)),
          (-14, (10, 14, 17, 21)), (-12, (7, 12, 16, 19)), (-10, (9, 14, 17, 21)), (-10, (9, 14, 17, 21))]
    TUNE = [[(0, 3, 33), (3, 3, 31), (6, 6, 29), (12, 4, 26)], [(0, 3, 31), (3, 3, 29), (6, 6, 28), (12, 4, 24)],
            [(0, 3, 29), (3, 3, 31), (6, 6, 33), (12, 4, 36)], [(0, 10, 33), (12, 2, 31), (14, 2, 29)],
            [(0, 3, 33), (3, 3, 31), (6, 6, 29), (12, 4, 26)], [(0, 3, 31), (3, 3, 29), (6, 6, 28), (12, 4, 31)],
            [(0, 3, 33), (3, 3, 36), (6, 6, 38), (12, 4, 36)], [(0, 12, 33)]]

    def tune(bar, name="voice", bars=8, level=1.0, up=0, link=True):
        for b in range(bars):
            end = None
            for st, n, p in TUNE[b % 8]:
                kw = dict(legato=0.45) if link and end == st and st == 3 else {}        # the second note of each bar slides from the first
                play(s, name, LEAD, at(s, bar + b, st), n * S, p + up, level=level, **kw)
                end = st + n

    def chords(bar, steps, name="wide", level=1.0):
        root, ch = CH[bar % 8]
        for st, n in steps:
            for i, p in enumerate(ch): play(s, name, CHORDS, at(s, bar, st), n * S, p, level=level, seed=None)

    def arp(bar, level=1.0):
        _, ch = CH[bar % 8]
        for i, k in enumerate((0, 2, 1, 3, 2, 0, 3, 1, 2, 3, 0, 2, 1, 3, 2, 3)):
            s.note("pluck", CHORDS, bar * 4 + i * S, 0.6, pitch=ch[k] + 12, level=round(0.32 * level * (1 if i % 4 == 0 else 0.7), 3), pan=(-0.35, 0.35)[i % 2])

    HELD, PUSH = ((0, 6), (6, 9.5)), ((0, 3), (3, 3), (6, 6), (12, 3.6))

    def groove(bar, two=False, fill=False):
        beat(s, bar, ((0, 6), (0, 6), (0, 3), (0, 10))[bar % 4], (8,), "x.o.x.o.x.o.x.O-" if two else "x-o-x-o-x-o-x-O-",
             ghosts=((13, 0.35), (14, 0.5), (15, 0.6)) if fill else (), clap=True)
        if two:
            for st in (0, 4, 8, 12): s.neon.hit("ride", at(s, bar, st), vel=0.55)

    # the last bar of a phrase: the chords step out and the bass talks
    F1 = [(2, 1, "sing_3", 0), (3, 0.5, "sing_4", 3), (3.5, 0.5, "sing_2", 0)]
    F2 = [(1.5, 0.5, "sing_4", 0), (2, 0.75, "sing_2", 0), (2.75, 0.25, "sing_4", 12), (3, 1, "sing_3", 7)]

    s.marker(0, "intro")
    tune(0, "glass", link=False)
    for b in range(0, 8): chords(b, ((0, 16),), level=0.4)
    s.eq(CHORDS, high=4, highf=3000)
    s.lane(CHORDS, 0, 32, curve("cutoff", -0.42, [(0, 1), (0.7, 0.8), (1, 0.6)]))
    for b in range(4, 8): arp(b, 0.6 + 0.1 * (b - 4)); beat(s, b, (0,), (), "--.---.---.---.-")
    s.marker(32, "build")
    for b in range(8, 12):
        chords(b, ((0, 16),) if b < 11 else ((0, 12),), level=0.6); beat(s, b, (0, 4, 8, 12) if b < 11 else (0, 4, 8), (), "", kick=0.6)
        if b < 11: arp(b)
    s.lane(CHORDS, 32, 16, curve("cutoff", -0.26, [(0, 1), (1, 0)]))
    tune(8, "glass", bars=3, link=False); roll(s, 8); lift(s, 12, 4, 10)
    s.marker(48, "drop")
    land(s, 12)
    for i, b in enumerate(range(12, 28)):
        last = i % 8 == 7
        groove(b, two=i >= 8, fill=last)
        root, ch = CH[i % 8]
        for st, n in (((0, 6),) if last else PUSH if i % 2 else HELD):
            for p in ch: play(s, "wide", CHORDS, at(s, b, st), n * S, p, seed=None)
            s.note("dub_sub", SUB, at(s, b, st), n * S, seed=SEED, pitch=root); s.note("floor", BASS, at(s, b, st), n * S, seed=SEED, pitch=root + 12)
        if last:
            for bb, n, name, iv in F1 if i < 8 else F2:
                play(s, name, ANSWER, b * 4 + bb, n - 0.03, root + 12 + iv); s.note("dub_sub", SUB, b * 4 + bb, n - 0.03, seed=SEED, pitch=root)
    tune(12); tune(20)
    s.marker(112, "break")
    for i, b in enumerate(range(28, 36)):
        root, ch = CH[i]
        for p in ch: play(s, "wide", CHORDS, b * 4, 4 if i < 7 else 3, p, level=0.45, seed=None)
        if i < 4: s.note("dub_sub", SUB, b * 4, 3.8, seed=SEED, pitch=root)
        if i >= 4: beat(s, b, (0, 4, 8, 12) if i < 7 else (0, 4, 8), (), "", kick=0.6)
    s.lane(CHORDS, 112, 32, curve("cutoff", -0.42, [(0, 1), (0.5, 0.8), (1, 0)]))
    tune(28, "glass", link=False); roll(s, 32); lift(s, 36, 4, 10)
    s.marker(144, "drop_two")
    land(s, 36)
    for i, b in enumerate(range(36, 52)):
        last = i % 4 == 3
        groove(b, two=True, fill=i % 8 == 7)
        root, ch = CH[i % 8]
        for st, n in (((0, 6),) if last else PUSH):
            for p in ch: play(s, "wide", CHORDS, at(s, b, st), n * S, p, seed=None)
            s.note("dub_sub", SUB, at(s, b, st), n * S, seed=SEED, pitch=root); s.note("floor", BASS, at(s, b, st), n * S, seed=SEED, pitch=root + 12)
        if last:
            for bb, n, name, iv in F2 if i % 8 == 3 else F1:
                play(s, name, ANSWER, b * 4 + bb, n - 0.03, root + 12 + iv); s.note("dub_sub", SUB, b * 4 + bb, n - 0.03, seed=SEED, pitch=root)
    tune(36); tune(44); tune(44, "glass", up=12, level=0.6, link=False)
    for a in (12, 36):
        breathe(s, CHORDS, a, 16, 0.8, 0.7, back=0.8); breathe(s, BASS, a, 16, 0.6, 0.4); breathe(s, ANSWER, a, 16, 0.3, 0.3)
    s.marker(208, "out")
    land(s, 52, 0.8)
    for p in CH[0][1]: play(s, "wide", CHORDS, 208, 7, p, seed=None, level=0.6, release=2.5)
    s.note("dub_sub", SUB, 208, 7, seed=SEED, pitch=-14, release=2.0)
    s.lane(CHORDS, 208, 8, curve("cutoff", -0.45, [(0, 0), (1, 1)]))
    s.note("glass", LEAD, 208, 4, seed=SEED, pitch=33); s.note("glass", LEAD, 210, 4, seed=SEED, pitch=29)
    return s


def prune(s):
    """leaves out the instruments no note plays, so the lab's menus show only what the track uses"""
    used = {c[2] for c in s.clips}
    s.insts = {k: v for k, v in s.insts.items() if k in used}
    s.layer_sets = [l for l in s.layer_sets if all(n in used for n in l)]
    s.chokes = [g for g in s.chokes if all(n in used for n in g)]
    return s


PIECES = {"undertow": ("dub_1_undertow", undertow), "wobble": ("dub_2_wobble", wobble), "teeth": ("dub_3_teeth", teeth), "aurora": ("dub_4_aurora", aurora)}

if __name__ == "__main__":
    out = os.environ.get("DUB_OUT", os.path.join(HERE, "..", "..", "projects"))
    for key in [a for a in sys.argv[1:] if a in PIECES] or PIECES:
        name, make = PIECES[key]
        path = os.path.join(out, name + ".sfx")
        if os.path.exists(path) and "--force" not in sys.argv:
            print(f"{path} is there already, maybe with edits in it: --force writes over it"); continue
        with open(path, "w") as f: prune(make()).write(f)
