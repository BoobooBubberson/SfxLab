#!/usr/bin/env python3
"""Rolling basses (2026-12-21): six short pieces, each getting its roll from a different part of the lab.

    python3 tools/music/rolling_bass.py            # writes projects/roll_*.sfx
    python3 tools/music/rolling_bass.py acid       # one of them

Every piece opens by building its bass in steps (bars 1-8, a marker on each): `s1_...`, `s2_...` are the same line with
one more thing switched on, on a track with no amp. Click a note of each to see what changed. Then the groove.

  roll_1_psy      short notes. The roll is the gap the kick leaves; the tone is env>cut + mod decay
  roll_2_acid     resonance, slides and accents, distorted AFTER the filter (the track amp, cab 0)
  roll_3_reese    detune and a phaser steered by a lane, over a separate clean sub
  roll_4_talker   two band-passes moved by curves: vowels, and wobbles whose speed is the rhythm
  roll_5_rumble   one held note per four bars; every bit of rhythm is a looping lane
  roll_6_fingers  three layers with a job each: string (attack), sine (weight), FM (knock)

What the engine makes true of basses in general:
  - a clip runs oscillators > drive > phaser > filter > filter 2 > envelope, then the track's compressor and amp.
    `drive` is ahead of the filter: for a filter you can hear growl, distort after it, with an amp at cab 0
  - cab 1 and 2 cut everything under 75-100 Hz: a sub never goes through them. Sub on its own track, no amp
  - an osc starts at its SEED's phase: give a bass's notes one seed and each hits the kick the same way (SEED below)
  - a driven amp gives back one level whatever goes in, so `duck` does little on its track: pump it with a looping
    `fader` lane, which comes after the amp
"""
import json, os, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from sfxsong import Song, curve, cutoff_for_hz as hz
from layer_kit import LayerKit, KITS

SAW, PULSE, TRI, SINE = 0, 1, 2, 3
SEED = 1207            # one seed for every note of a bass
S = 0.25               # a sixteenth, in beats
CLEAN_AMP = dict(tight=0, boost=0, bass=0, mid=0, treble=0, presence=0, cab=0, gate=0)   # only the distortion: no guitar in it


def pump(s, track, bar, bars, depth, back=0.6):
    """a sidechain drawn as a lane on the fader: down on every beat, back by `back` of the beat. Works after an amp"""
    s.lane(track, bar * 4, bars * 4, curve("fader", -depth, [(0, 1), (0.12, 1), (back, 0), (0.97, 0), (1, 1)], len=s.spb, loop=True))


def sub(s, name="sub", **kw):
    """a sine with a little triangle in it (so a small speaker has something to play)"""
    s.inst(name, "osc", **{**dict(wave_1=SINE, wave_2=TRI, mix=0.25, attack=0.004, release=0.03, level=0.8), **kw})


def drums(s, kit, tracks, bars, pats, kick_len=None):
    """pats: {drum: 16 characters a bar, 'x' loud, 'o' medium, '.' soft, '-' none}; more bars than one repeat"""
    HATS = ("hat", "open_hat")
    k = LayerKit(s, KITS[kit], tracks=tracks, human=0.15, drums=[d for d in pats if d not in HATS])
    h = LayerKit(s, KITS[kit], tracks=tracks, human=0.15, drums=[d for d in pats if d in HATS], gain=2.5)
    vel = dict(x=1.0, o=0.7)
    vel["."] = 0.4
    for bar in bars:
        for d, p in pats.items():
            p = p.replace(" ", "")
            one = p[(bar * 16) % len(p):][:16]
            for i, ch in enumerate(one):
                if ch in vel:
                    (h if d in HATS else k).hit(d, bar * 4 + i * S, vel=vel[ch], length=kick_len if d == "kick" else None)


# ------------------------------------------------------------------------------------------------ 1. psy
def psy():
    s = Song("Roll 1: psy", 145, seed=101, comment="the kick takes the beat, the bass the three sixteenths after it",
             tracks=[(0.9, 0, "kick"), (0.8, 0, "bass"), (0.5, 0, "bite"), (0.8, 0, "steps"), (0.6, 0, "hats"), (0.6, 0, "clap"), (0.5, 0, "squelch")])
    R = -15   # F#1
    # the sweet spot: a cutoff that is nearly shut (130 Hz), opened a lot (0.42) and shut again well INSIDE the note
    # (0.04 s of a 0.09 s note). Any one of them alone does nothing: see the steps
    osc = dict(wave_1=SAW, attack=0.001, release=0.012, level=0.8)
    flt = dict(cutoff=hz(130), resonance=0.25)
    env = dict(env_cut=0.42, mod_decay=0.04)
    s.inst("s1_saw", "osc", **osc)
    s.inst("s2_shut_filter", "osc", **osc, **flt)
    s.inst("s3_filter_opens", "osc", **osc, **flt, **env)
    s.inst("psy_bass", "osc", **osc, **flt, **env, decay=0.09, sus_level=0.3)
    # the bite: the same notes an octave up with the bottom taken off, distorted; it carries the line on small speakers
    s.inst("psy_bite", "osc", wave_1=SAW, wave_2=PULSE, width=0.25, mix=0.5, attack=0.001, release=0.012, level=0.6,
           cutoff=hz(350), resonance=0.45, env_cut=0.38, mod_decay=0.03, filter_2=3, cutoff_2=hz(250), decay=0.05, sus_level=0.1)
    s.amp(2, **CLEAN_AMP, gain=0.6, level=1.5)

    def roll(name, track, bar, root=R, steps=(1, 2, 3), up=0, **kw):
        for beat in range(4):
            for i in steps:
                s.note(name, track, bar * 4 + beat + i * S, S * 0.86, seed=SEED, pitch=root + up,
                       level=round(s.insts[name][1]["level"] * (0.82, 0.8, 0.9, 1.0)[i], 3), **kw)
    for i, n in enumerate(("s1_saw", "s2_shut_filter", "s3_filter_opens")):
        s.marker(i * 8, n)
        for b in (0, 1):
            roll(n, 3, 2 * i + b)
    s.marker(24, "s4_short_notes_and_a_kick")
    s.marker(32, "groove_the_filter_opens")
    s.marker(64, "groove_roots_move")
    s.marker(96, "last_turn")
    roots = [R] * 10 + [R, R, R, R, R, R, R, R + 1] + [R, R, R + 3, R + 3, R, R, R + 1, R - 2]
    for bar in range(6, 32):
        r = roots[bar - 6] if bar - 6 < len(roots) else R
        roll("psy_bass", 1, bar, r)
        if bar >= 8:
            roll("psy_bite", 2, bar, r, up=12)
    # variations no slider makes: the last beat of every fourth bar as octave jumps
    for bar in range(11, 32, 4):
        for i, up in enumerate((12, 0, 12, 24)):
            s.note("psy_bite", 2, bar * 4 + 3 + i * S, S * 0.86, seed=SEED, pitch=R + 12 + up, level=0.55)
    # the long movement: cutoff and mod decay open TOGETHER over eight bars (one without the other is only louder)
    for a in (8, 16, 24):
        for tr, d in ((1, 0.1), (2, 0.22)):
            s.lane(tr, a * 4, 32, curve("cutoff", d, [(0, 0), (0.85, 1), (1, 0.2)]))
            s.lane(tr, a * 4, 32, curve("mod_decay", 0.05, [(0, 0), (0.85, 1), (1, 0)]))
    # the squelch: a self-ringing band-pass on noise-free pulses, every note a different cutoff from one stepped lane
    s.inst("psy_squelch", "osc", wave_1=PULSE, width=0.15, attack=0.001, release=0.05, level=0.5, filter=1, cutoff=hz(500),
           resonance=0.9, env_cut=0.3, mod_decay=0.05, decay=0.08, sus_level=0, echo=0.35)
    for bar in range(16, 32):
        for i in (3, 6, 11, 14) if bar % 2 else (2, 7, 10):
            s.note("psy_squelch", 6, bar * 4 + i * S, 0.5, pitch=R + 24 + (0, 3, 7, 10)[(bar + i) % 4])
    s.lane(6, 64, 64, curve("cutoff", 0.25, [(0, 0), (0.2, 0.7), (0.4, 0.2), (0.6, 1), (0.8, 0.45), (1, 0.45)], len=1.25 * s.spb, loop=True, shape="steps"))
    drums(s, "tr", {"kick": 0, "hat": 4, "open_hat": 4, "clap": 5}, range(6, 8), {"kick": "x---x---x---x---"}, 0.2)
    drums(s, "tr", {"kick": 0, "hat": 4, "open_hat": 4, "clap": 5}, range(8, 32),
          {"kick": "x---x---x---x---", "open_hat": "--o---o---o---o-", "hat": ".-----..------..", "clap": "----x-------x---"}, 0.2)
    return s


# ------------------------------------------------------------------------------------------------ 2. acid
def acid():
    s = Song("Roll 2: acid", 130, seed=202, comment="resonance, slides, accents; distorted after the filter",
             tracks=[(0.9, 0, "kick"), (0.8, 0, "acid"), (0.6, 0, "sub"), (0.6, 0, "steps"), (0.6, 0, "hats"), (0.6, 0, "clap")])
    A = -12   # A1
    osc = dict(wave_1=SAW, attack=0.001, release=0.015, level=0.7)
    flt = dict(cutoff=hz(280), resonance=0.8, key_track=0.3, env_cut=0.34, mod_decay=0.14)
    s.inst("s1_saw", "osc", **osc, cutoff=hz(900))
    s.inst("s2_resonant", "osc", **osc, **flt)
    s.inst("s3_slides_accents", "osc", **osc, **flt)
    s.inst("acid", "osc", **osc, **flt)
    s.amp(1, **{**CLEAN_AMP, "tight": 0.7}, gain=0.15, level=1.4)   # tight: a low cut AHEAD of the clipping, or the bottom eats it all
    # (step, semitones, accent, slides into the next)
    P1 = [(0, 0, 1, 0), (1, 0, 0, 0), (2, 12, 0, 1), (3, 10, 0, 0), (4, 0, 0, 0), (6, 0, 1, 0), (7, 3, 0, 1), (8, 5, 0, 0),
          (9, 0, 0, 0), (10, 0, 1, 0), (11, 12, 0, 0), (12, 0, 0, 0), (13, 10, 0, 1), (14, 7, 1, 1), (15, 3, 0, 0)]
    P2 = [(0, 0, 1, 0), (1, 0, 0, 0), (2, 12, 0, 1), (3, 15, 0, 1), (4, 12, 0, 0), (6, 0, 1, 0), (7, 3, 0, 1), (8, 5, 0, 1),
          (9, 6, 0, 1), (10, 7, 1, 0), (11, 0, 0, 0), (12, 0, 0, 0), (13, 1, 0, 1), (14, 0, 1, 0), (15, 12, 0, 0)]

    def line(name, track, bar, pat, slides=True, sub_too=False):
        was = False
        for st, iv, acc, sl in pat:
            kw = {}
            if slides:
                # an accent is three things at once: louder, opened further, and shut faster
                if acc: kw.update(level=1.0, env_cut=0.46, mod_decay=0.09)
                if was: kw.update(legato=0.6)       # above 0.4 a slide: the pitch glides from the note before
            s.note(name, track, bar * 4 + st * S, S * (1.0 if sl and slides else 0.62), seed=SEED, pitch=A + iv, **kw)
            was = bool(sl)
        if sub_too:
            for st, iv, acc, sl in pat:
                if iv < 9:
                    s.note("sub", 2, bar * 4 + st * S, S * 0.9, seed=SEED, pitch=A + iv)
    sub(s, duck=0.8, duck_from=1, release=0.02)
    for i, n in enumerate(("s1_saw", "s2_resonant", "s3_slides_accents")):
        s.marker(i * 8, n)
        for b in (0, 1):
            line(n, 3, 2 * i + b, P2 if b else P1, slides=i == 2)
    s.marker(24, "s4_through_the_amp")
    s.marker(32, "groove_8_bar_opening")
    s.marker(64, "groove_cutoff_in_dotted_eighths")
    s.marker(96, "everything_open")
    for bar in range(6, 32):
        line("acid", 1, bar, P2 if bar % 4 == 3 else P1, sub_too=bar >= 8)
    # start nearly shut: opened from an already bright place it only gets duller (more bottom reaches the amp and wins)
    # the three knobs an acid player's hands are on: cutoff, resonance, decay. Moved together, slowly
    s.lane(1, 32, 32, curve("cutoff", 0.2, [(0, -1), (0.9, 0.25), (1, -1)]))
    s.lane(1, 32, 32, curve("mod_decay", 0.2, [(0, 0), (0.5, 0.1), (0.9, 1), (1, 0)]))
    # a stepped lane three sixteenths long against a four-beat bar: the bright note lands somewhere new every time
    s.lane(1, 64, 32, curve("cutoff", 0.2, [(0, 0.3), (0.3333, -1), (0.6667, -0.4), (1, -0.4)], len=0.75 * s.spb, loop=True, shape="steps"))
    s.lane(1, 96, 32, curve("cutoff", 0.15, [(0, -0.7), (0.5, 0.6), (1, -0.7)], shape="smooth"))
    s.lane(1, 96, 32, curve("resonance", 0.15, [(0, 0), (0.5, 1), (1, 0)]))
    tr = {"kick": 0, "hat": 4, "open_hat": 4, "clap": 5}
    drums(s, "tr", tr, range(8, 32), {"kick": "x---x---x---x---", "open_hat": "--o---o---o---o-", "hat": "..-...-...-...-.", "clap": "----x-------x---"}, 0.3)
    return s


# ------------------------------------------------------------------------------------------------ 3. reese
def reese():
    s = Song("Roll 3: reese", 174, seed=303, comment="detuned saws, a phaser steered by a lane, a clean sub under them",
             tracks=[(0.9, 0, "kick"), (0.8, 0, "snare"), (0.5, 0, "hats"), (0.8, 0, "sub"), (0.7, 0, "reese"), (0.6, 0, "steps")])
    F = -16   # F1
    # the beating IS the sound: 18 cents at F2 is about one slow beat a second in the fundamental, eight in the 8th harmonic
    one = dict(wave_1=SAW, wave_2=SAW, attack=0.006, release=0.03, level=0.6, cutoff=hz(1300), resonance=0.1)
    two = dict(one, mix=0.5, detune=18)
    band = dict(two, filter_2=3, cutoff_2=hz(170), res_2=0.05)                      # the bottom out: the sub's room
    s.inst("s1_one_saw", "osc", **one)
    s.inst("s2_two_detuned", "osc", **two)
    s.inst("s3_phaser_no_bottom", "osc", **band, phaser=0.8, ph_stages=6, ph_pos=0.2)
    s.inst("reese", "osc", **band, phaser=0.8, ph_stages=6, ph_pos=0.2, unison=2, spread=9)
    sub(s, attack=0.006)
    s.amp(4, **CLEAN_AMP, gain=0.5, level=1.2, double=0.6)   # double: a second take with other phases = width, with the sub left in the middle
    # (beat, length, semitones, legato) over two bars; roots F F Ab Eb
    P = [(0, 1.5, 0, 0), (1.5, 0.5, 0, 0), (2, 0.75, 3, 0.55), (2.75, 1.0, 0, 0.55), (4, 0.75, 0, 0), (4.75, 0.75, -2, 0), (5.5, 0.5, 0, 0.5),
         (6, 1.25, 7, 0.7), (7.25, 0.75, 5, 0.5)]
    Q = [(0, 1.5, 0, 0), (1.5, 1.25, 0, 0), (2.75, 1.0, 2, 0.6), (4, 1.0, 0, 0), (5, 0.5, 0, 0), (5.5, 0.5, 3, 0.5), (6, 1.0, 2, 0.5), (7, 1.0, -2, 0.7)]

    def line(name, track, bar, pat, root, up=0):
        for i, (b, n, iv, lg) in enumerate(pat):
            tied = i + 1 < len(pat) and pat[i + 1][3] > 0
            s.note(name, track, bar * 4 + b, n if tied else n - 0.06, seed=SEED, pitch=root + iv + up, **(dict(legato=lg) if lg else {}))
    for i, n in enumerate(("s1_one_saw", "s2_two_detuned", "s3_phaser_no_bottom")):
        s.marker(i * 8, n)
        line(n, 5, 2 * i, P, F, 12)
    s.marker(24, "s4_amp_unison_and_sub")
    s.marker(32, "groove_slow_phaser")
    s.marker(64, "groove_the_phaser_rolls")
    s.marker(96, "groove_cutoff_opens")
    for k, bar in enumerate(range(6, 40, 2)):
        root = F if bar < 8 else F + (0, 0, 3, -2)[((bar - 8) // 2) % 4]
        pat = Q if bar >= 8 and ((bar - 8) // 2) % 2 else P
        line("reese", 4, bar, pat, root, 12)
        line("sub", 3, bar, pat, root)
    # the phaser's place is a lane: slow over the steps and the first half, then in eighths, then dotted: same notes, new groove
    s.lane(5, 16, 8, curve("ph_pos", 0.6, [(0, 0), (0.5, 1), (1, 0)], shape="smooth"))
    s.lane(4, 24, 40, curve("ph_pos", 0.7, [(0, 0), (0.5, 1), (1, 0)], len=8 * s.spb, loop=True, shape="smooth"))
    s.lane(4, 64, 32, curve("ph_pos", 0.6, [(0, 1), (0.6, 0), (1, 1)], len=0.5 * s.spb, loop=True, shape="smooth"))
    s.lane(4, 96, 64, curve("ph_pos", 0.7, [(0, 0), (0.7, 1), (1, 0)], len=0.75 * s.spb, loop=True, shape="smooth"))
    s.lane(4, 64, 32, curve("cutoff", 0.08, [(0, 0), (1, 1)]))
    s.lane(4, 96, 64, curve("cutoff", 0.26, [(0, 0.2), (0.8, 1), (1, 0.3)]))
    tr = {"kick": 0, "snare": 1, "hat": 2, "ride": 2, "rim": 1}
    drums(s, "studio", tr, range(8, 40), {
        "kick": "x---------x----- x---------x--o--", "snare": "----x--.-.--x--- ----x--.-.--x-.-",
        "hat": "o-.-o-.-o-.-o-.. o-.-o-.-o-.-o.-."})
    return s


# ------------------------------------------------------------------------------------------------ 4. talker
VOWELS = dict(a=(750, 1250), o=(450, 850), u=(310, 700), e=(420, 1950), i=(290, 2300))


def mouth(which, word, len, loop=True):
    """a cutoff curve through a word's vowels, for formant 0 (throat) or 1 (tongue); the clip's own cutoff must be 0"""
    n = max(1, builtin_len(word) - 1)
    return curve("cutoff", 1, [(k / n, hz(VOWELS[v][which])) for k, v in enumerate(word)], len=len, loop=loop, shape="smooth")


builtin_len = len


def talker():
    s = Song("Roll 4: talker", 140, seed=404, comment="two formants moved by curves; the wobble's speed is the rhythm",
             tracks=[(0.9, 0, "kick"), (0.8, 0, "snare"), (0.5, 0, "hats"), (0.8, 0, "sub"), (0.7, 0, "talk"), (0.7, 0, "steps"), (0.6, 0, "fm_answer")])
    F = -16
    src = dict(wave_1=SAW, wave_2=PULSE, width=0.2, mix=0.4, detune=8, attack=0.004, release=0.03)
    bp = dict(src, filter=1, cutoff=0, resonance=0.72)
    s.inst("s1_no_mouth", "osc", **src, level=0.5, cutoff=hz(1500))
    s.inst("s2_one_formant", "osc", **bp, level=0.7, curves=[mouth(0, "uau", s.spb)])
    # a voice is TWO bands at once, so it is two layers with the same notes. Words: the vowels one pass goes through;
    # the number is how many passes a beat takes
    words = {"wow2": ("uau", 2), "wow3": ("uau", 3), "wow4": ("uau", 4), "yoi": ("ioi", 1), "eya": ("iea", 1), "oui": ("oui", 2)}
    for w, (v, per) in words.items():
        s.inst(w, "osc", **bp, level=0.8, curves=[mouth(0, v, s.spb / per)])
        s.inst(w + "_f2", "osc", **bp, level=0.65, curves=[mouth(1, v, s.spb / per)])
        s.layers(w, w + "_f2")
    s.amp(4, **CLEAN_AMP, gain=0.35, level=1.2, double=0.45)
    sub(s)
    # the answer: FM (a sine bent by another at half its pitch), its depth a drawn curve: another way to make a mouth
    s.inst("fm_answer", "tones", timbre=2, interval=0, fm_ratio=0.5, fm_depth=0.6, env_fm=0, attack=0.004, release=0.05, level=0.6, reverb=0.12,
           curves=[curve("fm_depth", 6.5, [(0, 0), (0.25, 1), (0.6, 0.3), (0.8, 0.8), (1, 0)], len=s.spb, loop=True, shape="smooth")])
    for d, per in (("fm_fast", 3),):
        s.inst(d, "tones", timbre=2, interval=0, fm_ratio=0.5, fm_depth=0.6, env_fm=0, attack=0.004, release=0.05, level=0.6, reverb=0.12,
               curves=[curve("fm_depth", 5.5, [(0, 0), (0.4, 1), (1, 0)], len=s.spb / per, loop=True, shape="smooth")])
    # two bars: (beat, length, word, semitones)
    P = [(0, 1, "wow2", 0), (1, 1, "wow3", 0), (2, 0.5, "yoi", 0), (2.5, 0.5, "yoi", 3), (3, 1, "wow4", 0),
         (4, 1, "eya", 0), (5, 1, "wow3", -2), (6, 0.75, "oui", 1), (6.75, 1.25, "wow4", 0)]
    Q = [(0, 1.5, "wow3", 0), (1.5, 0.5, "yoi", 7), (2, 1, "wow2", 0), (3, 1, "eya", 5),
         (4, 0.5, "wow4", 0), (4.5, 0.5, "wow4", 3), (5, 1, "wow4", 1), (6, 2, "answer", 0)]

    def line(track, bar, pat, up=12, with_sub=True):
        for b, n, w, iv in pat:
            beat = bar * 4 + b
            if w == "answer":
                s.note("fm_answer", 6, beat, 1, seed=SEED, pitch=F + 12 + iv)
                s.note("fm_fast", 6, beat + 1, 0.95, seed=SEED, pitch=F + 15 + iv)
            else:
                for x in (w, w + "_f2"):
                    s.note(x, track, beat, n - 0.04, seed=SEED, pitch=F + up + iv)
            if with_sub:
                s.note("sub", 3, beat, n - 0.04, seed=SEED, pitch=F + iv)
    for i, n in enumerate(("s1_no_mouth", "s2_one_formant")):
        s.marker(i * 8, n)
        for b, l, w, iv in P:
            s.note(n, 5, 8 * i + b, l - 0.04, seed=SEED, pitch=F + 12 + iv)
    s.marker(16, "s3_two_formants_words")
    line(5, 4, P, with_sub=False)
    s.marker(24, "s4_through_the_amp_with_sub")
    line(4, 6, P)
    s.marker(32, "groove")
    for bar in range(8, 28, 2):
        line(4, bar, Q if (bar // 2) % 2 else P)
    s.marker(80, "resonance_up_the_mouth_narrows")
    s.lane(4, 80, 32, curve("resonance", 0.2, [(0, 0), (0.7, 1), (1, 1)]))
    tr = {"kick": 0, "snare": 1, "hat": 2, "open_hat": 2, "clap": 1}
    drums(s, "foundry", tr, range(8, 28), {
        "kick": "x-----o---x----- x--o------x---o-", "snare": "--------x------- --------x-----.-",
        "hat": "o-.-o-..o-.-..o- o-.-o-.-o...o-.-"})
    return s


# ------------------------------------------------------------------------------------------------ 5. rumble
def rumble():
    s = Song("Roll 5: rumble", 134, seed=505, comment="one held note per four bars; every rhythm is a lane",
             tracks=[(0.9, 0, "kick"), (0.8, 0, "rumble"), (0.6, 0, "hollow"), (0.6, 0, "steps"), (0.5, 0, "hats"), (0.5, 0, "clap"), (0.35, 0, "air")])
    F = -16
    # a triangle with noise in it, everything over ~120 Hz gone. The low noise is what makes it a room and not a note
    low = dict(wave_1=TRI, noise=0.5, attack=0.01, release=0.05, level=0.9, cutoff=hz(120), resonance=0.35)
    s.inst("s1_held_note", "osc", **low)
    s.inst("s2_lane_makes_the_roll", "osc", **low)
    s.inst("rumble", "osc", **low)
    # sixteenths that swell from under the kick to the next one: drawn once, a beat long, looping
    ROLL = curve("volume", -1, [(0, 1), (0.22, 1), (0.27, 0.45), (0.45, 0.8), (0.52, 0.2), (0.7, 0.65), (0.77, 0), (0.95, 0.35), (1, 1)], len=s.spb, loop=True)
    s.marker(0, "s1_held_note"); s.note("s1_held_note", 3, 0, 8, seed=SEED, pitch=F)
    s.marker(8, "s2_lane_makes_the_roll"); s.note("s2_lane_makes_the_roll", 3, 8, 8, seed=SEED, pitch=F)
    s.lane(3, 8, 8, ROLL)
    s.marker(16, "s3_and_the_kick")
    s.marker(32, "hollow_in_threes")
    s.marker(64, "hollow_in_fives")
    s.marker(96, "both_open")
    roots = [F, F, F, F + 3, F, F, F - 2]
    for k, r in enumerate(roots):
        s.note("rumble", 1, 16 + 16 * k, 16, seed=SEED, pitch=r)
    s.lane(1, 16, 112, ROLL)
    s.lane(1, 32, 96, curve("cutoff", 0.1, [(0, 0), (0.5, 1), (1, 0)], len=32 * s.spb, loop=True, shape="smooth"))   # breathes over eight bars
    # the hollow voice: FM on a held note, gated by a lane that is NOT a bar long
    s.inst("hollow", "tones", timbre=2, interval=7, fm_ratio=1.5, fm_depth=0.5, env_fm=0, attack=0.02, release=0.1, level=0.45,
           filter=1, cutoff=hz(380), resonance=0.5, echo=0.2, reverb=0.25)
    for k, r in enumerate(roots[1:]):
        s.note("hollow", 2, 32 + 16 * k, 16, seed=SEED, pitch=r + 12)

    def gate(n):   # a hit at the start of every n sixteenths, and a softer one two later
        on = 1 / n
        return [(0, 0), (on * 0.7, 0.35), (on * 0.95, 1), (2 * on, 1), (2 * on + 0.001, 0.45), (2.8 * on, 1), (1, 1)]
    s.lane(2, 32, 32, curve("volume", -1, gate(3), len=0.75 * s.spb, loop=True))
    s.lane(2, 64, 32, curve("volume", -1, gate(5), len=1.25 * s.spb, loop=True))
    s.lane(2, 96, 32, curve("volume", -1, gate(3), len=0.75 * s.spb, loop=True))
    s.lane(2, 32, 96, curve("fm_depth", 4, [(0, 0), (0.4, 0.5), (0.8, 1), (1, 0.2)], shape="smooth"))
    s.lane(2, 32, 96, curve("cutoff", 0.2, [(0, 0), (0.5, 1), (1, 0)], len=7 * s.spb, loop=True, shape="smooth"))  # seven beats: never the same bar twice
    s.inst("air", "noise", color=0.3, filter=1, cutoff=hz(1500), resonance=0.4, attack=1.0, release=1.0, level=0.3, reverb=0.5)
    for a in (32, 64, 96):
        s.note("air", 6, a, 32)
    s.lane(6, 32, 96, curve("volume", -0.9, [(0, 1), (0.6, 0.3), (0.95, 0), (1, 1)], len=s.spb, loop=True))
    tr = {"kick": 0, "hat": 4, "open_hat": 4, "clap": 5}
    drums(s, "tr", tr, range(4, 8), {"kick": "x---x---x---x---"})
    drums(s, "tr", tr, range(8, 32), {"kick": "x---x---x---x---", "open_hat": "--o---o---o---o-", "hat": ".-.-..-.-.-..-.-",
                                      "clap": "------------x--- ----------.-x---"})
    return s


# ------------------------------------------------------------------------------------------------ 6. fingers
def fingers():
    s = Song("Roll 6: fingers", 112, seed=606, comment="a bass guitar from three layers: string, sine, FM knock; ghosts and hammer-ons",
             tracks=[(0.9, 0, "kick"), (0.8, 0, "snare"), (0.5, 0, "hats"), (0.8, 0, "bass"), (0.6, 0, "bass_sine"), (0.5, 0, "bass_knock"),
                     (0.6, 0, "steps"), (0.45, 0, "keys")])
    E = -17   # E1
    string = dict(damp=0.45, sustain=0.95, pick=0.4, pick_pos=0.18, even_pick=1, attack=0.001, release=0.04, level=0.75)
    s.inst("s1_string", "pluck", **string)
    # the string has little below 100 Hz (its energy is its pick): a sine under it is the weight. An FM blip is the finger
    s.inst("fing", "pluck", **string)
    s.inst("fing_sine", "osc", wave_1=SINE, wave_2=TRI, mix=0.3, attack=0.006, release=0.04, level=0.8, decay=0.5, sus_level=0.4)
    s.inst("fing_knock", "tones", timbre=2, interval=0, fm_ratio=3, fm_depth=4, mod_decay=0.012, attack=0.001, release=0.02,
           decay=0.03, sus_level=0, level=0.5)
    s.layers("fing", "fing_sine", "fing_knock")
    s.comp(3, thresh=-24, ratio=3, attack=12, release=120, makeup=4)
    SW = 0.06     # every other sixteenth this much of a beat late

    # (step, sixteenths, semitones, kind): n a note, g a ghost (palm-muted, quiet, no sine), h hammered from the note before
    A1 = [(0, 2, 0, "n"), (2, 1, 0, "g"), (3, 1, 10, "n"), (4, 2, 12, "h"), (6, 1, 0, "n"), (7, 1, 0, "g"), (8, 1, 3, "n"), (9, 1, 5, "h"),
          (10, 2, 0, "n"), (12, 1, 0, "g"), (13, 1, 7, "n"), (14, 1, 10, "n"), (15, 1, 0, "g")]
    A2 = [(0, 2, 0, "n"), (2, 1, 0, "g"), (3, 1, 10, "n"), (4, 2, 12, "h"), (6, 1, 0, "n"), (7, 1, 0, "g"), (8, 1, 10, "n"), (9, 1, 7, "n"),
          (10, 1, 5, "n"), (11, 1, 7, "h"), (12, 1, 3, "n"), (13, 1, 0, "g"), (14, 1, 5, "n"), (15, 1, 6, "h")]
    B1 = [(0, 2, 5, "n"), (2, 1, 5, "g"), (3, 1, 15, "n"), (4, 2, 17, "h"), (6, 1, 5, "n"), (7, 1, 5, "g"), (8, 1, 8, "n"), (9, 1, 9, "h"),
          (10, 2, 5, "n"), (12, 1, 5, "g"), (13, 1, 12, "n"), (14, 1, 10, "n"), (15, 1, 7, "n")]

    def at(bar, st):
        return bar * 4 + st * S + (SW if st % 2 else 0)

    def line(bar, pat, head="fing", tracks=(3, 4, 5), ghosts=True, sine=True, knock=True):
        for i, (st, n, iv, k) in enumerate(pat):
            if k == "g" and not ghosts: continue
            b = at(bar, st)
            next_h = i + 1 < len(pat) and pat[i + 1][3] == "h"
            ln = (at(bar, st + n) - b) * (1.0 if next_h else 0.86)
            p = E + iv
            if k == "g":
                s.note(head, tracks[0], b, 0.14, seed=SEED + st, pitch=p, level=0.4, palm_mute=0.9, pick=0.25)
                continue
            acc = 1.0 if st % 4 == 0 else 0.86
            h = k == "h" and ghosts
            s.note(head, tracks[0], b, ln, seed=SEED + st, pitch=p, level=round(0.75 * acc, 3), **(dict(legato=0.2) if h else {}))
            if sine: s.note("fing_sine", tracks[1], b, ln, seed=SEED, pitch=p, **(dict(legato=0.2) if h else {}))
            if knock and not h: s.note("fing_knock", tracks[2], b, 0.12, pitch=p + 12, level=round(0.5 * acc, 3))
    s.marker(0, "s1_string"); s.marker(8, "s2_ghosts_and_hammer_ons"); s.marker(16, "s3_the_sine_under_it"); s.marker(24, "s4_and_the_knock")
    s.marker(32, "groove"); s.marker(64, "groove_with_a_moving_filter")
    for b in (0, 1): line(b, A2 if b else A1, "s1_string", (6, 4, 5), ghosts=False, sine=False, knock=False)
    for b in (2, 3): line(b, A2 if b == 3 else A1, "s1_string", (6, 4, 5), sine=False, knock=False)
    for b in (4, 5): line(b, A2 if b == 5 else A1, knock=False)
    for b in (6, 7): line(b, A2 if b == 7 else A1)
    for bar in range(8, 24): line(bar, (A1, A2, B1, A2)[bar % 4])
    # an auto-wah made of a lane on the string's filter only: the sine under it stays put, so the bottom never leaves
    s.lane(3, 64, 32, curve("cutoff", -0.42, [(0, 1), (0.12, 0.1), (0.5, 0.8), (1, 1)], len=0.5 * s.spb, loop=True, shape="smooth"))
    s.lane(3, 64, 32, curve("resonance", 0.6, [(0, 1), (1, 1)]))
    s.inst("keys", "tones", timbre=2, interval=0, fm_ratio=1, fm_depth=1.6, mod_decay=0.25, attack=0.003, release=0.2, decay=0.6, sus_level=0.2,
           level=0.3, reverb=0.3, echo=0.12)
    for bar in range(8, 24):
        ch = (7, 10, 14, 17) if bar % 4 != 2 else (4, 7, 10, 14)     # Em7(9) and A9, over the bass
        for st, n in ((3, 1.2), (10, 0.6)) if bar % 2 == 0 else ((6, 1.6),):
            for p in ch: s.note("keys", 7, at(bar, st), n, pitch=p)
    k = LayerKit(s, KITS["studio"], tracks={"kick": 0, "snare": 1, "hat": 2, "open_hat": 2}, human=0.3, drums=["kick", "snare"])
    hk = LayerKit(s, KITS["studio"], tracks={"hat": 2, "open_hat": 2}, human=0.3, drums=["hat", "open_hat"], gain=2.5)
    for bar in range(8, 24):
        for st, v in ((0, 1), (6, 0.7), (10, 0.95)) + (((15, 0.5),) if bar % 2 else ()): k.hit("kick", at(bar, st), v)
        for st, v in ((4, 1), (7, 0.3), (9, 0.3), (12, 1), (15, 0.35)): k.hit("snare", at(bar, st), v)
        for st in range(16):
            if st == 14 and bar % 2: hk.hit("open_hat", at(bar, st), 0.6)
            else: hk.hit("hat", at(bar, st), (0.8, 0.35, 0.6, 0.3)[st % 4])
    return s


FADERS = os.path.join(HERE, "rolling_bass_faders.json")   # track faders, set by measuring each stem
PIECES = dict(psy=("roll_1_psy", psy), acid=("roll_2_acid", acid), reese=("roll_3_reese", reese), talker=("roll_4_talker", talker),
              rumble=("roll_5_rumble", rumble), fingers=("roll_6_fingers", fingers))

if __name__ == "__main__":
    vol = json.load(open(FADERS)) if os.path.exists(FADERS) else {}
    for k in [a for a in sys.argv[1:] if a in PIECES] or PIECES:
        name, make = PIECES[k]
        s = make()
        s.tracks = [(vol.get(name, {}).get(t[2], t[0]), *t[1:]) for t in s.tracks]
        with open(os.path.join(HERE, "..", "..", "projects", name + ".sfx"), "w") as f:
            s.write(f)
