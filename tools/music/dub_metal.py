#!/usr/bin/env python3
"""Battering ram (2026-12-24): dubstep and metal as one machine, with a lead guitar in it. 140 BPM, E phrygian dominant.

    python3 tools/music/dub_metal.py            # writes projects/dub_5_battering_ram.sfx; won't write over it without --force

What makes the two one thing, rather than a guitar over a beat:
  lock     every chug has a kick on it, and the sub's notes end where the next kick lands
  morph    a chord is struck on the guitar and a growl takes it over while it rings: two `fader` lanes, one down, one up
  chop     a guitar wall is held, and a `fader` lane cuts it 2, 3, 4, 6 times a beat with a bass wobbling at the same speeds.
           It has to be the fader: ahead of the amp a level only makes the guitar cleaner, not quieter
  stop     the band stops dead and one guitar line hangs in the hole; a kick an eighth early brings everything back
  whammy   a held lead note thrown about by a stepped `pitch` lane: the guitar's own wobble
The shape (half time at 140, a new texture every bar or two, dead stops, runs of kicks) was learnt by measuring Polyphia's
"Mark of the Beast"; the notes are this piece's own. Growls: dubstep.py. Lead, nylon and wah: Ferris's, from wip_ix, read
when this runs. Faders in dubstep_faders.json under "ram".
"""
import os, sys
from types import SimpleNamespace
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from sfxsong import TYPES, curve, cutoff_for_hz as hz
from layer_kit import LayerKit, KITS
from dubstep import (start, growls, wobbles, play, beat, roll, lift, land, breathe, trim, at, prune, S, SEED, SAW, PULSE, TRI, HP, HP2,
                     KICK, SNARE, HATS, PERC, SUB, BASS, ANSWER, CHORDS, LEAD, AIR)
import synth_guitar as sg
import electro_noir as noir

OUT = os.path.join(os.environ.get("DUB_OUT", os.path.join(HERE, "..", "..", "projects")), "dub_5_battering_ram.sfx")
SRC = os.path.join(HERE, "..", "..", "projects", "struggle", "wip_ix.sfx")
EXTRA = ["heavy", "wall", "shred", "twin", "nylon", "slide", "whammy"]
HEAVY, WALL, SHRED, TWIN, NYLON, SLIDE, WHAMMY = range(10, 17)
E = -5                                                   # E2, the guitar's bottom string; the sub is the octave under it
SCALE = [12 * o + d for o in range(-2, 5) for d in (7, 8, 11, 14, 15, 17, 19)]     # E F G# B C D E: phrygian dominant without its A
SCALE = sorted(set(SCALE) | {12 * o for o in range(-1, 5)})                          # and the A


def borrow(s, names, tracks):
    """instruments of wip_ix, and the amp, compressor and EQ of its tracks: {theirs: [ours]}"""
    kinds = {v: k for k, v in TYPES.items()}
    num = lambda kv: {k: float(v) for k, v in kv}
    for l in open(SRC):
        p = l.split()
        if p and p[0] == "inst" and p[1] in names:
            s.inst(p[1], kinds[int(p[2])], curves=[x[4:] for x in p[3:] if x.startswith("crv=")],
                   **{k: v for k, v in num(x.split("=", 1) for x in p[3:] if not x.startswith("crv=")).items() if k not in ("duck", "duck_from")})
        elif p and p[0] in ("amp", "comp", "eq") and int(p[1]) in tracks:
            for t in tracks[int(p[1])]: getattr(s, p[0])(t, **num(x.split("=", 1) for x in p[2:]))
    missing = set(names) - set(s.insts)
    if missing: raise SystemExit(f"{SRC} has no {missing}")


# ---- the riff. Two bars of (step, length, semitones over E, c a chug / o an open chord / g a growl named last)
R1 = [[(0, 1, 0, "c"), (1, 1, 0, "c"), (3, 1, 0, "c"), (4, 3, 1, "o"), (7, 1, 0, "c"), (8, 2, 0, "g", "yai"), (10, 1, 0, "c"), (11, 1, 0, "c"), (12, 4, 0, "g", "growl_3")],
      [(0, 1, 0, "c"), (1, 1, 0, "c"), (3, 1, 0, "c"), (4, 2, 4, "o"), (6, 2, 1, "o"), (8, 2, 3, "g", "bark"), (10, 2, 0, "g", "yai"), (12, 1, 0, "c"), (13, 1, 0, "c"), (14, 2, 0, "g", "growl_4")]]
R2 = [[(0, 1, 0, "c"), (1, 1, 0, "c"), (3, 1, 0, "c"), (4, 3, 1, "o"), (7, 1, 0, "c"), (8, 2, 0, "g", "screech"), (10, 1, 0, "c"), (11, 1, 0, "c"), (12, 4, 0, "g", "growl_4")],
      [(0, 1, 0, "c"), (1, 1, 0, "c"), (3, 1, 0, "c"), (4, 1, 0, "c"), (5, 3, 0, "g", "clank"), (8, 6, 0, "g", "snarl"), (14, 1, 1, "c"), (15, 1, 1, "c")]]
R3 = [[(0, 3, 0, "o"), (3, 3, 0, "g", "bark"), (6, 1, 0, "c"), (7, 1, 0, "c"), (8, 3, 1, "o"), (11, 3, 1, "g", "bark"), (14, 2, 0, "g", "yai")],
      [(0, 3, 4, "o"), (3, 3, 4, "g", "bark"), (6, 1, 0, "c"), (7, 1, 0, "c"), (8, 4, 0, "g", "dive"), (12, 1, 0, "c"), (13, 1, 0, "c"), (14, 1, 1, "c"), (15, 1, 1, "c")]]
PLAIN = [[(0, 1, 0, "c"), (1, 1, 0, "c"), (3, 1, 0, "c"), (4, 3, 1, "o"), (7, 1, 0, "c"), (10, 1, 0, "c"), (11, 1, 0, "c"), (12, 4, 0, "o")],
         [(0, 1, 0, "c"), (1, 1, 0, "c"), (3, 1, 0, "c"), (4, 2, 4, "o"), (6, 2, 1, "o"), (10, 2, 3, "o"), (12, 1, 0, "c"), (13, 1, 0, "c"), (14, 2, 1, "o")]]

# ---- the hook: (step, length, pitch, how it is reached: 0 picked, 0.15 hammered, over 0.4 a slide). Eight bars
HOOK = [[(0, 3, 35, 0), (3, 3, 31, 0), (6, 4, 26, 0.5), (10, 2, 27, 0.15), (12, 4, 31, 0.6)],
        [(0, 3, 32, 0), (3, 3, 36, 0), (6, 6, 39, 0.6), (12, 2, 36, 0), (14, 2, 32, 0.15)],
        [(0, 3, 36, 0), (3, 3, 39, 0), (6, 4, 43, 0.6), (10, 2, 39, 0.15), (12, 4, 36, 0)],
        [(0, 3, 32, 0), (3, 3, 36, 0), (6, 2, 39, 0.15), (8, 8, 36, 0.6)],
        [(0, 3, 35, 0), (3, 3, 31, 0), (6, 4, 26, 0.5), (10, 2, 27, 0.15), (12, 4, 31, 0.6)],
        [(0, 3, 32, 0), (3, 3, 36, 0), (6, 6, 39, 0.6), (12, 2, 41, 0), (14, 2, 39, 0.15)],
        [(0, 3, 41, 0), (3, 3, 39, 0), (6, 4, 36, 0.6), (10, 2, 32, 0.15), (12, 4, 29, 0)],
        [(0, 5, 31, 0), (5, 11, 35, 0.7)]]
ROOTS = [0, 1, 5, 1, 0, 1, -2, 0]                         # under it: E F A F, E F D E

# ---- runs on the picked lead: one pitch a slot, None a rest, a tuple (pitch, slots) held
STOP_1 = [31, 35, 38, 43, 38, 35, 32, 36, 39, 44, 39, 36, 31, 29, 27, 26, 24, 23, (19, 3)]                      # sixths of a beat: three beats and a half
STOP_2 = [43, 38, 35, 31, 35, 38, 44, 39, 36, 32, 36, 39, 43, 41, 39, 38, 36, 35, (47, 3)]
FILL = [26, 27, 31, 27, 26, 23, 24, 20]                  # sixteenths
CLIMB = [[19, 23, 26, 31, 26, 23], [20, 24, 27, 32, 27, 24], [23, 26, 31, 35, 31, 26], [24, 27, 32, 36, 32, 27]]


def machine(s, brass, E=E):
    """the moves, as functions; E is the pitch of the guitar's root (ix_studies.py plays them on F#)"""
    def fader(track, b, n, depth, pts, **kw): s.lane(track, b, n, curve("fader", -depth, pts, **kw))

    def sub(b, n, iv, **kw): s.note("dub_sub", SUB, b, n - 0.03, seed=SEED, pitch=E - 12 + iv if iv > -2 else E + iv, **kw)

    def kick(b, vel=1.0): play(s, "dub_kick", KICK, b, 1, level=vel)

    def riff(bar, pat, kicks=True, low=True):
        """a bar of the machine. Every struck guitar note gets a kick, but where the snare is"""
        for st, n, iv, how, *name in pat[bar % 2]:
            b, l = bar * 4 + st * S, n * S
            if how == "g":
                mid = name[0].startswith(("growl", "snarl", "bark", "clank"))
                play(s, name[0], BASS if mid else ANSWER, b, l - 0.03, E + iv + (12 if name[0] in ("screech", "dive") else 0))
                if kicks and st % 8 == 4: kick(b, 0.85)
            else:
                sg.chord(s, "sg_chug" if how == "c" else "sg_rhythm", HEAVY, b, l * 0.95, E + iv, shape=(0, 7) if how == "c" else (0, 7, 12))
                if kicks and st != 8: kick(b, 1 if st in (0, 4) else 0.85)
            if low: sub(b, l, iv)

    def snares(bar, ghost=False, hits=(8,)):
        for st in hits: play(s, "dub_snare", SNARE, bar * 4 + st * S, 1, seed=None); s.tr.hit("clap", bar * 4 + st * S, vel=0.8)
        if ghost:
            for st, v in ((13, 0.35), (14, 0.5), (15, 0.65)): play(s, "dub_snare", SNARE, bar * 4 + st * S, 1, level=v, seed=None)

    def metal(bar, how="hats"):
        for i in range(0, 16, 2):
            if how == "china" and i % 4 == 0: brass.hit("china", bar * 4 + i * S, vel=0.75 if i % 8 == 0 else 0.6)
            elif how == "ride" and i % 4 == 0: brass.hit("ride", bar * 4 + i * S, vel=0.8)
            elif how != "china": s.neon.hit("hat", bar * 4 + i * S, vel=0.9 if i % 4 == 0 else 0.55)
        if how == "hats": s.neon.hit("open_hat", bar * 4 + 14 * S, vel=0.6)

    def morph(b, n, iv, name="snarl", at_=0.35):
        """struck on the guitar, taken over by the growl: the wall's fader goes down as the bass's comes up"""
        sg.chord(s, "sg_rhythm", WALL, b, n, E + iv); play(s, name, BASS, b, n - 0.03, E + iv); sub(b, n, iv); kick(b)
        fader(WALL, b, n, 1, [(0, 0), (at_, 0.05), (min(1, at_ + 0.35), 1), (1, 1)], shape="smooth")
        fader(BASS, b, n, 0.95, [(0, 1), (at_ * 0.6, 0.9), (min(1, at_ + 0.3), 0), (1, 0)], shape="smooth")

    def chop(b, rates, iv, low=True):
        """a held wall, one speed a beat; the bass wobbles at each speed with it"""
        sg.chord(s, "sg_rhythm", WALL, b, len(rates), E + iv)
        for i, r in enumerate(rates):
            fader(WALL, b + i, 1, 0.97, [(0, 0), (0.45, 0.12), (0.6, 1), (0.95, 1), (1, 0)], len=s.spb / r, loop=True)
            play(s, f"wob_{r}", BASS, b + i, 0.97, E + iv)
        if low: sub(b, len(rates), iv)

    def run(track, b, notes, slot, level=None, up=0, name="lead_guitar"):
        """a run: the first note of each beat picked, the rest hammered on or pulled off"""
        for x in notes:
            p, k = x if isinstance(x, tuple) else (x, 1)
            if p is not None:
                on = abs(b - round(b)) < 1e-6 or k > 1
                s.note(name, track, b, k * slot, pitch=p + up, **({} if on else dict(legato=0.15)), **({} if level is None else dict(level=level)))
            b += k * slot

    def stop(bar, notes, level=None):
        """a bar with nobody in it but the lead. The last eighth is the kick that brings the band back"""
        kick(bar * 4); sg.chord(s, "sg_chug", HEAVY, bar * 4, 0.24, E); sub(bar * 4, 0.25, 0)
        run(SHRED, bar * 4, notes, 1 / 6, level)
        kick(bar * 4 + 3.5); sub(bar * 4 + 3.5, 0.5, 0)

    def cannon(bar, iv=0):
        """sixteen sixteenths of kick and chug, the snare through the middle"""
        for i in range(16):
            b = bar * 4 + i * S
            up = (0, 0, 0, 0, 1, 1, 1, 1, 0, 0, 0, 0, 3, 3, 4, 4)[i]
            sg.chord(s, "sg_chug", HEAVY, b, 0.22, E + up + iv, shape=(0, 7)); sub(b, S, up + iv)
            if i != 8: kick(b, 1 if i % 4 == 0 else 0.75)

    def whammy(b, n, p, steps, per=4):
        """one held note and a stepped pitch lane: `steps` semitones, one each 1/per beat"""
        sg.play(s, "sg_scream", WHAMMY, b, n, p)
        top = max(1, max(abs(x) for x in steps)); k = len(steps)
        s.lane(WHAMMY, b, n, curve("pitch", top, [(i / k, x / top) for i, x in enumerate(steps)] + [(1, steps[-1] / top)], len=k / per * s.spb, loop=True, shape="steps"))

    def bomb(b, n, p, down=24):
        """a dive bomb: held, then the bar pushed all the way in"""
        sg.play(s, "sg_scream", WHAMMY, b, n, p)
        s.lane(WHAMMY, b, n, curve("pitch", -down, [(0, 0), (0.25, 0.02), (0.6, 0.35), (1, 1)], shape="smooth"))
    return SimpleNamespace(**{k: v for k, v in locals().items() if k not in ("s", "brass")})


def ram():
    s = start("ram", "Battering ram", 140, 1405, "metal and dubstep as one machine, a lead guitar in the holes", extra=EXTRA,
              space=dict(repeats=0.4, room_length=1.9, echo_duck=0.55, room_duck=0.45), master=dict(volume=4, ratio=1.7, warmth=0.18))
    growls(s)
    wobbles(s, "wob", dict(wave_1=SAW, wave_2=PULSE, width=0.35, mix=0.45, detune=9, attack=0.003, release=0.02, level=0.75, resonance=0.42, filter_2=HP2, cutoff_2=hz(105)), 130, 0.6,
            speeds=(1, 2, 3, 4, 6, 8), layer=dict(wave_1=SAW, wave_2=PULSE, width=0.2, mix=0.5, detune=14, noise=0.2, attack=0.003, release=0.02, level=0.6, filter=HP, cutoff=hz(1800)))
    for n in ("sg_rhythm", "sg_chug", "sg_scream"): sg.add_tone(s, n)
    # wide apart (`double` 1) and out of the bass's way; the wall is the same guitar on a track of its own, for the chopping
    for t in (HEAVY, WALL): s.amp(t, **{**sg.TONES["sg_rhythm"]["amp"], "double": 1, "level": 1.3}); s.eq(t, lowcut=100, b1=-2, b1f=320, b1q=0.8, b2=2, b2f=2600, b2q=0.7)
    s.amp(WHAMMY, **{**sg.TONES["sg_scream"]["amp"], "double": 0.7}); s.eq(WHAMMY, lowcut=180)
    borrow(s, ["lead_guitar", "sg_lead", "sg_lead_pick", "nylon", "noir_slide", "noir_slide_wah"], {0: [SHRED], 2: [LEAD, TWIN], 13: [NYLON]})
    s.layers("sg_lead", "sg_lead_pick"); s.layers("noir_slide", "noir_slide_wah"); s.eq(SLIDE, lowcut=180)
    s.inst("haze", "osc", wave_1=TRI, wave_2=SAW, mix=0.35, detune=13, unison=5, spread=24, attack=1.0, release=1.4, level=0.22, cutoff=hz(900), filter_2=HP2, cutoff_2=hz(220), reverb=0.6)
    brass = LayerKit(s, KITS["brass"], tracks={"*": HATS}, prefix="brass_", human=0.2, drums=["china", "crash", "ride", "dark_crash"])

    m = machine(s, brass)
    fader, sub, kick, riff, snares, metal, morph, chop, run, stop, cannon, whammy, bomb = (getattr(m, n) for n in
        "fader sub kick riff snares metal morph chop run stop cannon whammy bomb".split())

    def below(p, n=2): return SCALE[SCALE.index(p) - n]

    def hook(bar, bars=8, twin=False):
        for i in range(bars):
            for st, n, p, lg in HOOK[i % 8]:
                b = (bar + i) * 4 + st * S
                sg_note(LEAD, b, n * S, p, lg)
                if twin: sg_note(TWIN, b, n * S, below(p), lg, pan=0.3)

    def sg_note(track, b, n, p, lg=0, **kw):
        s.note("sg_lead", track, b, n, pitch=p, **(dict(legato=lg) if lg else {}), **kw)
        if not lg: s.note("sg_lead_pick", track, b, 0.012 / s.spb)

    ARP = {0: (-5, 7, 11, 14, 19), 1: (-4, 8, 12, 15, 20), 5: (0, 7, 12, 15, 19), -2: (5, 12, 17, 20, 23)}

    def nylon(bar, iv, level=1.0, thin=False):
        """three and three against the bar"""
        a = ARP[iv]
        for st, k in ((0, 0), (0, 3), (3, 2), (4, 4), (6, 3), (7, 1), (9, 2), (10, 4), (12, 3), (13, 2), (15, 1)):
            if thin and st in (4, 7, 13): continue
            s.note("nylon", NYLON, bar * 4 + st * S, 1.6, pitch=a[k], level=round(0.347 * level * (1 if st % 3 == 0 else 0.75), 3))

    def haze(bar, iv, bars=2):
        for i, p in enumerate({0: (7, 14, 19, 23), 1: (8, 15, 20, 24), 5: (12, 15, 19, 24), -2: (5, 12, 20, 23)}[iv]):
            s.note("haze", CHORDS, bar * 4, bars * 4 + 1.5, pitch=p, pan=(-0.5, 0.4, -0.2, 0.5)[i])

    # ---------------------------------------------------------------- the song
    s.marker(0, "nylon")
    for b in range(0, 8): nylon(b, (0, 1, 0, 1, 0, 1, -2, 0)[b], thin=b < 2)
    for b, iv in ((0, 0), (4, 0)): haze(b, iv, 4)
    for b in range(4, 7): metal(b, "hats"); kick(b * 4, 0.7)
    run(SHRED, 5 * 4 + 2, FILL, S, 0.5)
    run(SHRED, 7 * 4 + 0.5, STOP_1[:15] + [(23, 3)], 1 / 6, 0.6)
    kick(7 * 4 + 3.5); sub(7 * 4 + 3.5, 0.5, 0)

    s.marker(32, "the_riff")
    brass.hit("crash", 32, vel=0.9)
    for b in range(8, 16):
        riff(b, PLAIN if b < 12 else R1); snares(b, ghost=b == 11); metal(b, "hats")
    s.marker(64, "build_the_wall_speeds_up")
    for b, r in zip(range(16, 19), ((1, 1, 2, 2), (3, 3, 4, 4), (6, 6, 8, 8))):
        chop(b * 4, r, (0, 1, 3)[b - 16], low=False)
        for q in range(4): kick(b * 4 + q, 0.6)
        run(SHRED, b * 4, sum((CLIMB[(b - 16 + q // 2) % 4] for q in range(4)), []), 1 / 6, 0.55)
    roll(s, 16, 3); lift(s, 19, 3, E + 24)
    for t in (WALL, BASS, SHRED): trim(s, t, 16, 3, -3.5)
    stop(19, STOP_1)

    def drop(bar, second=False):
        land(s, bar, 1); brass.hit("china", bar * 4, vel=1)
        # 1-2 the machine; 3-4 the same with the lead in its last half bar
        for b in (bar, bar + 1): riff(b, R3 if second else R1); snares(b); metal(b)
        for b in (bar + 2, bar + 3): riff(b, R2); snares(b, ghost=b == bar + 3); metal(b)
        whammy(bar * 4 + 11, 1, 31, (0, 12, 0, 12) if not second else (0, 12, 7, 12, 0, 12), 4 if not second else 6)
        # 5-6 the wall, chopped; the last bar speeds up as it climbs
        chop(bar * 4 + 16, (2, 2, 3, 4), 0); chop(bar * 4 + 20, (3, 3, 6, 8), 1)
        for b in (bar + 4, bar + 5): snares(b); metal(b, "china"); kick(b * 4); kick(b * 4 + 2.75, 0.85)
        # 7 struck, then swallowed; 8 the cannon
        morph(bar * 4 + 24, 2, 0); morph(bar * 4 + 26, 2, 3, "growl_4"); snares(bar + 6, hits=(8,)); metal(bar + 6, "ride")
        cannon(bar + 7); snares(bar + 7, hits=(8,)); metal(bar + 7, "china")
        # 9-10 the machine again, 11 falls over, 12 nobody but the lead
        for b in (bar + 8, bar + 9): riff(b, R2 if second else R3); snares(b); metal(b)
        riff(bar + 10, R1); snares(bar + 10, ghost=True); metal(bar + 10); bomb(bar * 4 + 42, 2, 43)
        stop(bar + 11, STOP_2 if not second else STOP_1)

    s.marker(80, "drop"); drop(20)
    s.marker(128, "wall_and_whammy")
    brass.hit("crash", 128, vel=1)
    for i, (r, iv) in enumerate((((2, 3, 4, 3), 0), ((2, 3, 4, 6), 1), ((4, 4, 3, 3), 5))):
        b = 32 + i; chop(b * 4, r, iv); snares(b); metal(b, "china"); kick(b * 4); kick(b * 4 + 1.5, 0.85); kick(b * 4 + 2.75, 0.85)
        whammy(b * 4 + 2, 2, (31, 32, 36)[i], ((0, 12, 0, 7, 0, 12, 7, 12), (0, 0, 12, 12, 7, 7, 12, 0), (12, 7, 0, 12, 7, 0, 12, 7))[i])
    cannon(35); snares(35, hits=(8,)); bomb(35 * 4, 4, 44, 36)

    s.marker(144, "breakdown_the_wah_sings")
    brass.hit("dark_crash", 144, vel=0.9); s.note("fall", AIR, 144, 6)
    PROG = (0, 1, 5, 1, 0, 1, -2, 0)
    for i in range(8):
        b = 36 + i; nylon(b, PROG[i], 0.9)
        if i % 2 == 0: haze(b, PROG[i])
        if i < 7: sub(b * 4, 3.9, PROG[i], level=0.6)
        if i >= 2: beat(s, b, (0, 10), (8,), "--o.--x---o.--x.")
    # (beats, pitch, seconds the slide takes, wobble): Ferris's wah, eight bars
    SING = [(1.5, 31, 0, 0), (0.5, 32, 0.08, 0), (2, 35, 0.2, 0.45), (1, 32, 0.12, 0), (1, 31, 0.08, 0), (2, 27, 0.22, 0.45), (1.5, 24, 0.12, 0), (0.5, 27, 0.08, 0), (2, 31, 0.2, 0.45),
            (1, 32, 0.08, 0), (0.5, 31, 0.08, 0), (0.5, 27, 0.08, 0), (2, 32, 0.2, 0.45), (1.5, 35, 0, 0), (0.5, 38, 0.1, 0), (2, 35, 0.12, 0.45), (1, 39, 0.2, 0), (1, 36, 0.12, 0),
            (2, 32, 0.15, 0.45), (1.5, 29, 0.12, 0), (0.5, 31, 0.08, 0), (1, 32, 0.08, 0), (1, 29, 0.12, 0), (4, 31, 0.1, 0.45)]
    noir.slide(s, SLIDE, 144, noir.settle(SING)); noir.wah_lane(s, SLIDE, 144, SING)

    s.marker(176, "build_twins")
    for i in range(3):
        b = 44 + i
        for q in range(4):
            c = CLIMB[(i + q // 2) % 4]; run(SHRED, b * 4 + q, c, 1 / 6, 0.55); run(TWIN, b * 4 + q, [below(p) for p in c], 1 / 6, 0.4)
            kick(b * 4 + q, 0.6)
        haze(b, (0, 1, 1)[i], 1)
    chop(44 * 4, (1, 1, 1, 1), 0, low=False); chop(45 * 4, (2, 2, 3, 3), 1, low=False); chop(46 * 4, (4, 4, 6, 8), 3, low=False)
    roll(s, 44, 3); lift(s, 47, 3, E + 24)
    for t in (WALL, BASS, SHRED, TWIN): trim(s, t, 44, 3, -3.5)
    stop(47, STOP_2)

    # the lead's drop: the hook over held chords, and the bass wobbling the chords' roots under it
    s.marker(192, "drop_two_the_hook")
    land(s, 48, 1)
    speeds = ((2, 2, 3, 4), (3, 3, 4, 4), (2, 2, 3, 6), (4, 4, 6, 2))
    for i in range(16):
        b, iv = 48 + i, ROOTS[i % 8]
        if i % 4 == 0: brass.hit("crash", b * 4, vel=0.9)
        if i % 8 == 7: cannon(b); snares(b, ghost=False); metal(b, "china"); continue
        snares(b, ghost=i % 4 == 3); metal(b, "ride" if i < 8 else "china")
        for st in ((0, 6), (0, 3, 11), (0, 6), (0, 6, 10))[i % 4]: kick(b * 4 + st * S, 1 if st == 0 else 0.85)
        r = E + iv + (12 if iv < 0 else 0)
        if i < 8:                                       # chords held and breathing, the wobble is the bass's alone
            for st, n in ((0, 6), (6, 10)): sg.chord(s, "sg_rhythm", HEAVY, b * 4 + st * S, n * S * 0.98, r)
            for q, sp in enumerate(speeds[i % 4]): play(s, f"wob_{sp}", BASS, b * 4 + q, 0.97, r)
            sub(b * 4, 1.5, iv); sub(b * 4 + 1.5, 2.5, iv)
        else:                                           # the second time round the wall is chopped with it
            chop(b * 4, speeds[(i + 1) % 4], iv + (12 if iv < 0 else 0), low=False); sub(b * 4, 1.5, iv); sub(b * 4 + 1.5, 2.5, iv)
    hook(48); hook(56, twin=True)
    breathe(s, HEAVY, 48, 8, 0.6, 0.5, kicks=(0, 6))

    s.marker(256, "drop_three_all_of_it"); drop(64, second=True)
    # the last four bars at half the speed again: every hit a wall that falls
    s.marker(304, "slam")
    land(s, 76, 1)
    for i, (st, n, iv) in enumerate(((0, 3, 0), (3, 1, 1), (4, 3, 0), (7, 1, 3), (8, 3, 0), (11, 1, 1), (12, 4, 0))):
        b = 304 + st
        if i < 6: morph(b, n, iv, ("snarl", "bark")[i % 2], 0.25)
        else: sg.chord(s, "sg_rhythm", HEAVY, b, 4, E); kick(b); sub(b, 4, 0, release=1.2); bomb(b, 4, 43, 36)
        brass.hit("china", b, vel=1)
    for b in (76, 77, 78): play(s, "dub_snare", SNARE, b * 4 + 2, 1, seed=None); s.tr.hit("clap", b * 4 + 2, vel=0.9)
    # room for the drops: the riff comes in smaller than it returns, and the breakdown's drums stay back
    for t in (HEAVY, KICK, SNARE, SUB): trim(s, t, 8, 4, -3); trim(s, t, 12, 4, -1.5)
    for t in (KICK, SNARE, SUB): trim(s, t, 36, 8, -4)
    for t in (KICK, SNARE): trim(s, t, 16, 3, -3); trim(s, t, 44, 3, -3)
    # breathing, wherever the machine runs
    for a, n in ((8, 8), (20, 4), (28, 3), (64, 4), (72, 3)):
        breathe(s, BASS, a, n, 0.55, 0.45, back=0.3); breathe(s, ANSWER, a, n, 0.4, 0.3, back=0.3)
    return s


if __name__ == "__main__":
    if os.path.exists(OUT) and "--force" not in sys.argv:
        sys.exit(f"{OUT} is there already, maybe with edits in it: --force writes over it")
    song = prune(ram())
    with open(OUT, "w") as f: song.write(f)
