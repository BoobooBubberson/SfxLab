#!/usr/bin/env python3
"""Electro-noir instruments (2026-12-22), measured off three reference songs (Burning, Fall, No Trouble) and rebuilt
from the lab's own clip types. No audio of the songs is in them, and the sketch's notes are its own.

    python3 tools/music/electro_noir.py            # writes projects/noir_instruments.sfx and projects/noir_sketch.sfx
"""
import os
import random, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from sfxsong import Song, curve, cutoff_for_hz as hz
from layer_kit import LayerKit, KITS

SAW, PULSE, TRI, SINE = 0, 1, 2, 3
SEED = 1222          # one seed for every note of a bass or a kick: each starts at the same phase
S = 0.25             # a sixteenth, in beats
LP, BP, HP = 0, 1, 2      # `filter`
LP2, BP2, HP2 = 1, 2, 3   # `filter_2` counts from 1 (0 is off)


def drop(points, ms):
    """a kick's fall in pitch as a curve: [(ms, semitones above where it lands)]"""
    top = max(v for _, v in points)
    return curve("pitch", top, [(t / ms, v / top) for t, v in points], len=ms / 1000)


def declare(s):
    """every instrument, and its layers"""
    # Burning: a growl on the three sixteenths after each kick. A saw and a thin pulse distorted after the filter,
    # two moving formants over it (300-480 Hz and 800-1000 Hz), and nothing under 150 Hz: the sub is its own part
    g = dict(wave_1=SAW, wave_2=PULSE, width=0.18, mix=0.45, detune=9, attack=0.003, release=0.03, decay=0.11, sus_level=0.35)
    s.inst("noir_growl", "osc", **g, level=0.85, noise=0.1, drive=0.12, cutoff=hz(3000), env_cut=0.12, mod_decay=0.08,
           post_drive=0.4, filter_2=HP2, cutoff_2=hz(150))
    # the edge: a saw falls 3 dB an octave however open its filter; the original is level up to 4 kHz. High-passed saw and noise
    s.inst("noir_growl_edge", "osc", **g, level=1.0, noise=0.4, filter=HP, cutoff=hz(1100), post_drive=0.3, filter_2=LP2, cutoff_2=hz(5000))
    s.inst("noir_growl_f1", "osc", **g, level=0.6, filter=BP, cutoff=hz(430), resonance=0.75, post_drive=0.25,
           curves=[curve("cutoff", 0.07, [(0, -1), (0.45, 1), (1, -0.4)], len=0.13, shape="smooth")])
    s.inst("noir_growl_f2", "osc", **g, level=0.5, filter=BP, cutoff=hz(900), resonance=0.75, post_drive=0.25,
           curves=[curve("cutoff", 0.06, [(0, 1), (0.5, -1), (1, 0.5)], len=0.13, shape="smooth")])
    s.layers("noir_growl", "noir_growl_edge", "noir_growl_f1", "noir_growl_f2")
    s.inst("noir_sub", "osc", wave_1=SINE, wave_2=TRI, mix=0.2, attack=0.006, release=0.04, level=0.7)
    # Burning: the purr. A high whistle (F6 and its overtones) zig-zagging a semitone and a half either way, 39 times a second:
    # too fast to hear as vibrato, it turns to rattling metal. (The first try, a spark 19.5 times a second, flapped)
    s.inst("noir_purr", "osc", level=0.45, pitch=44, wave_1=SAW, wave_2=PULSE, width=0.3, mix=0.4, detune=7, attack=0.3, release=0.4, noise=0.12,
           filter=HP, cutoff=hz(2400), filter_2=LP2, cutoff_2=hz(8000), reverb=0.12,
           curves=[curve("pitch", 1.6, [(0, -1), (0.24, 1), (0.5, -0.75), (0.77, 0.85), (1, -1)], len=0.0515, loop=True)])
    # Fall: a low piano. 24 harmonics, each a little sharp as a stiff string's are; it loses its top first
    s.inst("noir_piano", "tones", level=0.7, timbre=2, interval=0, detune=0.05, bank=1, tilt=0.1, stretch=0.004,
           attack=0.003, release=0.8, decay=3.2, sus_level=0, cutoff=hz(1100), env_cut=0.2, mod_decay=0.9, reverb=0.35)
    s.inst("noir_piano_hammer", "noise", len=0.03, level=0.12, filter=BP, cutoff=hz(500), resonance=0.3, attack=0.001, release=0.025, reverb=0.35)
    s.layers("noir_piano", "noir_piano_hammer")
    # Fall: the arpeggio, the same piano far up and barely touched: a sine, a faint octave
    s.inst("noir_felt", "tones", level=0.5, timbre=2, interval=0, detune=0.03, bank=0.0, attack=0.006, release=0.35, decay=0.42, sus_level=0,
           fm_ratio=1, fm_depth=0.9, mod_decay=0.25, reverb=0.5, echo=0.25)
    # Fall: the haze behind it. Detuned voices close together, beating at random, nothing under 300 Hz
    s.inst("noir_haze", "osc", level=0.35, wave_1=TRI, wave_2=SAW, mix=0.4, detune=14, unison=5, spread=26, attack=1.2, release=1.6,
           cutoff=hz(1000), noise=0.02, filter_2=HP2, cutoff_2=hz(300), lfo_rate=0.35, lfo_pitch=0.06, reverb=0.6)
    # Fall: the drop's bass, a saw on A1 with a bright high-passed twin; the gaps are the kick's
    st = dict(wave_1=SAW, wave_2=SAW, mix=0.5, detune=8, attack=0.003, release=0.03)
    s.inst("noir_saw", "osc", **st, level=0.5, cutoff=hz(800), resonance=0.1, env_cut=0.25, mod_decay=0.09, decay=0.2, sus_level=0.6)
    s.inst("noir_saw_edge", "osc", **st, level=1.0, noise=0.06, filter=HP, cutoff=hz(1300), decay=0.12, sus_level=0.6, post_drive=0.5)
    s.layers("noir_saw", "noir_saw_edge")
    # No Trouble: the throat. A dark saw with one resonance parked near 230 Hz whatever the note, louder than its own root
    th = dict(wave_1=SAW, wave_2=PULSE, width=0.3, mix=0.35, detune=6, attack=0.012, release=0.05)
    s.inst("noir_throat", "osc", **th, level=0.22, cutoff=hz(300), resonance=0.1, post_drive=0.2)
    s.inst("noir_throat_res", "osc", **th, level=0.8, filter=BP, cutoff=hz(232), resonance=0.93)
    s.inst("noir_throat_edge", "osc", **th, level=0.55, noise=0.08, filter=HP, cutoff=hz(450), filter_2=LP2, cutoff_2=hz(1500), post_drive=0.4)
    s.layers("noir_throat", "noir_throat_res", "noir_throat_edge")
    # No Trouble: the wire. A detuned saw with its first five harmonics cut away, sliding between notes
    s.inst("noir_wire", "osc", level=1.0, wave_1=SAW, wave_2=SAW, mix=0.5, detune=12, attack=0.02, release=0.5, filter=HP, cutoff=hz(2000),
           resonance=0.2, filter_2=LP2, cutoff_2=hz(5500), unison=2, spread=6, reverb=0.3)
    # No Trouble: the breakdown's chord bass. Wide detuned saws nearly shut, a clean sub under them
    s.inst("noir_wall", "osc", level=0.6, wave_1=SAW, wave_2=SAW, mix=0.5, detune=11, unison=5, spread=22, attack=0.02, release=0.15,
           cutoff=hz(800), resonance=0.05, reverb=0.2)
    s.inst("noir_wall_sub", "osc", level=0.1, wave_1=SINE, attack=0.02, release=0.12, pitch=-12)
    s.layers("noir_wall", "noir_wall_sub")
    # No Trouble: the siren. A whistle inside narrow noise falling ten semitones into a long room
    s.inst("noir_siren", "noise", level=0.7, filter=BP, cutoff=hz(1200), resonance=0.93, attack=0.15, release=0.7, reverb=0.8, echo=0.3,
           curves=[curve("cutoff", -0.105, [(0, 0), (0.12, 0.08), (0.85, 1), (1, 1)])])
    s.inst("noir_siren_tone", "osc", level=0.16, wave_1=SINE, pitch=41.3, attack=0.15, release=0.7, reverb=0.8, echo=0.3, lfo_rate=6.5, lfo_pitch=0.25,
           curves=[curve("pitch", -10, [(0, 0), (0.12, 0.08), (0.85, 1), (1, 1)])])
    s.layers("noir_siren", "noir_siren_tone")
    # Telling Lies: the slide lead at 3:03. Hollow (its 2nd overtone all but missing) with a resonance parked at 2.5 kHz like a
    # half-open wah, louder than the note itself. No vibrato: the slides are the expression. Write lines with slide()
    sl = dict(wave_1=PULSE, wave_2=SAW, width=0.42, mix=0.22, detune=5, attack=0.012, release=0.09, reverb=0.25, echo=0.22)
    s.inst("noir_slide", "osc", **sl, level=0.12, cutoff=hz(900), resonance=0.1, post_drive=0.25, filter_2=HP2, cutoff_2=hz(250))
    s.inst("noir_slide_wah", "osc", **sl, level=1.0, noise=0.03, filter=BP, cutoff=hz(2550), resonance=0.72, post_drive=0.35, filter_2=LP2, cutoff_2=hz(4200))
    s.layers("noir_slide", "noir_slide_wah")
    # Telling Lies: the intro. The song's chords with everything under 850 Hz cut off, notes overlapping at their own paces
    s.inst("noir_glass", "osc", level=0.4, wave_1=PULSE, wave_2=TRI, width=0.5, mix=0.5, detune=7, attack=0.03, release=0.5, decay=0.5, sus_level=0.45,
           filter=HP, cutoff=hz(850), resonance=0.15, unison=2, spread=7, reverb=0.35, echo=0.25)
    # Telling Lies: the chord pulse, every third sixteenth
    s.inst("noir_pulse", "osc", level=0.35, wave_1=SAW, wave_2=PULSE, width=0.35, mix=0.4, detune=8, unison=3, spread=12, attack=0.004, release=0.09,
           decay=0.12, sus_level=0.4, cutoff=hz(2200), resonance=0.12, env_cut=0.18, mod_decay=0.08, filter_2=HP2, cutoff_2=hz(170), reverb=0.2)
    # Telling Lies: the climb at 1:30, a chopped cluster creeping upward. Give it a long note
    s.inst("noir_climb", "osc", level=0.4, wave_1=SAW, wave_2=SAW, mix=0.5, detune=14, unison=3, spread=16, attack=0.05, release=0.3, pitch_swp=5,
           filter=BP, cutoff=hz(900), resonance=0.35, cutoff_swp=0.1, filter_2=HP2, cutoff_2=hz(380), reverb=0.35, echo=0.2)
    # the kicks: one sine whose fall is the measured one. `noir_kick` (Fall) lands near F1 and stops dead at a quarter
    # second; `noir_kick_long` (No Trouble) is on its note in 50 ms and stays there, A1
    k = dict(wave_1=SINE, attack=0.0008, keyed=0)
    s.inst("noir_kick", "osc", **{**k, "attack": 0.003}, level=0.9, pitch=-16, decay=0.15, sus_level=0, release=0.03, post_drive=0.12, len=0.25,
           curves=[drop([(0, 60), (2, 52), (4, 40), (6, 31), (8, 28.5), (14, 24), (20, 22), (31, 17.5), (44, 13.8), (61, 10.7), (82, 7.2), (107, 4.6), (135, 2), (190, 0)], 190)])
    s.inst("noir_kick_click", "noise", len=0.012, level=0.2, filter=BP, cutoff=hz(3000), resonance=0.1, attack=0.0005, release=0.011, keyed=0)
    s.layers("noir_kick", "noir_kick_click")
    s.inst("noir_kick_long", "osc", **k, level=0.75, pitch=-12, decay=0.6, sus_level=0, release=0.13, post_drive=0.25, len=0.36,
           curves=[drop([(0, 36), (2, 22), (7, 13.8), (16, 9.5), (26, 7), (35, 5), (47, 1.5), (56, 0)], 56)])
    s.inst("noir_kick_long_click", "noise", len=0.02, level=0.7, color=0.2, filter=BP, cutoff=hz(3000), resonance=0, attack=0.0005, release=0.011, keyed=0)
    s.layers("noir_kick_long", "noir_kick_long_click")
    s.choke("noir_kick", "noir_kick_long")


def play(s, name, track, beat, beats, pitch=None, **kw):
    """a note of an instrument with all its layers, as the lab writes one. pitch None: a drum, or a sound with its own"""
    for head, *rest in s.layer_sets:
        if head == name:
            break
    else:
        rest = []
    lead = s.insts[name][1]
    for n in (name, *rest):
        own = s.insts[n][1]
        k = dict(kw)
        if pitch is not None and s.insts[n][0] != "noise":
            k["pitch"] = pitch + own.get("pitch", 0) - lead.get("pitch", 0)
        if "level" in kw:
            k["level"] = round(own["level"] * kw["level"], 4)      # level here is a share of the instrument's own
        strike = own.get("len", 1) < 0.1
        s.note(n, track, beat, own["len"] / s.spb if strike else beats, **({"seed": SEED} if s.insts[n][0] == "osc" and "unison" not in own else {}), **k)


def slide(s, track, beat, notes, name="noir_slide", level=1.0):
    """a slide line: [(beats, pitch, seconds the slide into it takes)]; 0 a fresh note, up to 0.25 s. pitch None: a rest"""
    for beats, p, sec, *wob in notes:
        w = {"lfo_rate": 5, "lfo>pitch": wob[0]} if wob and wob[0] else {}
        if p is not None:
            play(s, name, track, beat, beats, p, level=level, **w, **({"legato": round(min(1.0, max(0.42, (sec / 0.25) ** 0.5)), 3)} if sec else {}))
        beat += beats


def bend(s, track, beat, notes, name="noir_slide", level=1.0, wah="rock", overshoot=0.0, sway=0.28, centre=0.2, seed=1):
    """A phrase as ONE long note, its pitch and its wah drawn by lanes, which bend every layer on the track alike (so give
    the phrase a track of its own). notes: [(beats, pitch, seconds the slide into it takes, cycles of vibrato on it)].
    overshoot  semitones past each note a slide goes before it settles
    wah        "rock": to and fro about five times a second, uneven, whatever the notes do (what the reference measures as)
               "follow": shut as a slide sets off, open `lag` after it lands (the wah trails the hand)
    sway       how far the wah goes each way, octaves; centre: where it rocks about, octaves above the instrument's own"""
    rnd, spb, lag = random.Random(seed), s.spb, 0.09
    base, total = notes[0][1], sum(n[0] for n in notes) * spb
    pts, wpts, at = [(0.0, 0.0)], [(0.0, 0.0)], 0.0
    for i, (beats, p, sec, vib) in enumerate(notes):
        y, end = p - base, at + beats * spb
        last = end - (notes[i + 1][2] / 2 if i + 1 < len(notes) else 0.0)      # where the next slide sets off
        land = at + sec / 2 if i else 0.0
        if i:
            up = 1 if y > pts[-1][1] else -1
            pts.append((at - sec / 2, pts[-1][1]))
            wpts += [(at - sec / 2, -1.0), (min(land + lag, last - 0.02), 1.0)]
            if overshoot and land + 0.16 < last:                # a passing note has no time for it
                pts += [(land, y + up * overshoot), (land + 0.08, y - up * overshoot * 0.4)]; land += 0.15
            pts.append((land, y))
        if vib:                                             # the hand settles first, then rocks the string about a semitone wide
            swings = min(int(vib * 2), int((last - land - 0.18) / 0.1))
            v0 = max(land + 0.04, min(land + 0.28, last - 0.12 - swings * 0.1))
            pts.append((v0, y))
            for k in range(swings):
                pts.append((v0 + 0.06 + 0.1 * k, y + (0.45 if k % 2 == 0 else -0.5) * rnd.uniform(0.8, 1.15)))
            pts.append((v0 + 0.06 + 0.1 * swings, y))
        at = end
    pts.append((total, pts[-1][1]))
    if wah == "rock":
        wpts, x, k = [(0.0, 0.0)], 0.06, 0
        while x < total - 0.05:
            wpts.append((x, (1 if k % 2 == 0 else -1) * rnd.uniform(0.55, 1.0))); k += 1; x += rnd.uniform(0.085, 0.12)
    wpts.append((total, 0.0))
    wpts = [(x, y + centre / sway) for x, y in wpts]
    play(s, name, track, beat, total / spb, base, level=level)
    for target, line, unit in (("pitch", pts, 1.0), ("cutoff", wpts, 0.125 * sway)):
        line = [(round(x, 4), y) for x, y in line]
        if any(b[0] < a[0] for a, b in zip(line, line[1:])): raise ValueError(f"bend {target}: a note too short for its slide or vibrato: {line}")
        depth = max(1e-3, max(abs(y) for _, y in line))
        for i in range(0, len(line) - 1, 30):               # a curve holds 32 points: longer lines go on in the next lane
            part = line[i:i + 31]; x0, x1 = part[0][0], part[-1][0]
            s.lane(track, beat + x0 / spb, (x1 - x0) / spb, curve(target, round(depth * unit, 5), [((x - x0) / (x1 - x0), y / depth) for x, y in part], shape="smooth"))


def wah_lane(s, track, beat, notes, long=1.4, rest=0.2, rock=0.28, bar=4):
    """The wah for a line of linked notes, one `cutoff` lane a bar so each is easy to redraw. notes as for bend().
    A note of `long` beats or more: the pedal opens as it lands, then rocks. A dive (a slide of 0.2 s up): shut going
    down, open coming back. Everything between: left near `rest`. Heights in octaves (`rock`: each way)"""
    spb, at, pts = s.spb, 0.0, [(0.0, rest)]
    for i, (beats, p, sec, vib) in enumerate(notes):
        end = at + beats * spb
        if beats >= long:
            if pts[-1][0] < at - 0.08: pts.append((at - 0.05, rest))
            x, k = at + 0.13, 0
            while x < end - 0.12:
                pts.append((x, rest + rock * (1 if k % 2 == 0 else -0.8) * (1 - 0.35 * (x - at) / (end - at)))); k += 1; x += 0.11 if k > 1 else 0.13
            pts.append((end - 0.04, rest))
        elif sec >= 0.2:
            if pts[-1][0] < at - sec / 2 - 0.02: pts.append((at - sec / 2, rest))
            pts += [((at + sec / 2 + end) / 2 - 0.03, -0.45), (end + 0.05, 0.40)]
        at = end
    pts = [q for i, q in enumerate(pts) if i == 0 or q[0] > max(z[0] for z in pts[:i]) + 0.015]
    pts.append((at, rest)) if pts[-1][0] < at - 0.02 else None
    def value(x):
        for (x0, y0), (x1, y1) in zip(pts, pts[1:]):
            if x0 <= x <= x1:
                f = (x - x0) / (x1 - x0); return y0 + (y1 - y0) * f * f * (3 - 2 * f)
        return pts[-1][1]
    B = bar * spb
    for b in range(round(at / B)):
        part = [(0.0, value(b * B))] + [((x - b * B) / B, y) for x, y in pts if b * B + 0.02 < x < (b + 1) * B - 0.02] + [(1.0, value((b + 1) * B))]
        s.lane(track, beat + b * bar, bar, curve("cutoff", 0.0625, [(round(x, 4), max(-1, min(1, y / 0.5))) for x, y in part], shape="smooth"))   # top of the graph: half an octave up


def settle(notes):
    """slide() notes in which the wobble is a linked note of its own, half way into the note it is on"""
    out = []
    for beats, p, sec, vib in notes:
        out += [(beats, p, sec, 0)] if not vib or beats < 1.4 else [(beats / 2, p, sec, 0), (beats / 2, p, 0.01, 0.45)]
    return out


TRACKS = ["kick", "clap", "hats", "sub", "growl", "saw", "throat", "purr", "piano", "felt", "haze", "wire", "wall", "siren"]
KICK, CLAP, HATS, SUB, GROWL, SAW_T, THROAT, PURR, PIANO, FELT, HAZE, WIRE, WALL, SIREN = range(14)
# faders, set by measuring each stem of the sketch
FADERS = dict(kick=1.0, clap=0.85, hats=0.75, sub=0.72, growl=1.1, saw=1.1, throat=0.95, purr=0.75, piano=0.28, felt=0.24, haze=0.95, wire=0.7, wall=0.95, siren=0.42)
F1, GB1, AB1, C2, DB2, EB2 = -16, -15, -13, -9, -8, -6


def song(title, seed, comment):
    s = Song(title, 108, seed=seed, comment=comment, tracks=[(FADERS[n], 0, n) for n in TRACKS])
    declare(s)
    s.space(echo_left=round(0.75 * s.spb, 4), echo_right=round(0.5 * s.spb, 4), repeats=0.45, echo_dark=3500, echo_thin=250,
            room_length=2.6, room_damp=0.45, room_thin=180, room_pre=18)
    s.comp(GROWL, thresh=-20, ratio=5, attack=2, release=50, makeup=7)    # its peaks, not its loudness, were driving the limiter
    s.master(glue=-12, ratio=2, attack=30, release=180, volume=2, warmth=0.15, ceiling=-1)
    return s


# ---- the parts. bar counts from 0; every part writes one bar (or the bars it says)
def kick(s, bar, name="noir_kick", steps=(0, 4, 8, 12)):
    for i in steps:
        play(s, name, KICK, bar * 4 + i * S, s.insts[name][1]["len"] / s.spb)


GROWLS = [  # (semitones above F1, formant shift) for the three sixteenths after each kick: two bars
    [(0, 0), (0, .05), (0, -.03)], [(0, .02), (7, .06), (0, 0)], [(0, -.04), (0, .08), (3, .02)], [(1, 0), (0, .05), (0, -.05)],
    [(0, 0), (0, .05), (0, -.03)], [(0, .09), (0, 0), (0, .04)], [(3, -.02), (0, .06), (0, 0)], [(1, .04), (1, .09), (0, -.05)]]


def growl(s, bar, root=F1, level=1.0):
    for b in range(4):
        for i, (iv, fm) in enumerate(GROWLS[(bar % 2) * 4 + b]):
            at, p = bar * 4 + b + (i + 1) * S, root + iv
            for n in ("noir_growl", "noir_growl_edge", "noir_growl_f1", "noir_growl_f2"):
                o = s.insts[n][1]
                k = {"cutoff": o["cutoff"] + fm} if n.endswith(("f1", "f2")) else {}
                s.note(n, GROWL, at, S * 0.92, seed=SEED, pitch=p, level=round(o["level"] * level * (0.85, 0.92, 1)[i], 3), **k)


def sub(s, bar, root=F1, bars=1):
    for b in range(bars):
        s.note("noir_sub", SUB, (bar + b) * 4, 4, seed=SEED, pitch=root, duck=0.6, duck_from=1)


def saw(s, bar, root=F1, line=((2, 0), (3, 12), (6, 0), (7, 0), (10, 12), (11, 10), (14, 0), (15, 7))):
    for i, iv in line:
        play(s, "noir_saw", SAW_T, bar * 4 + i * S, S * 0.95, root + iv, duck=0.9, duck_from=1)


def throat(s, bar, root=F1, line=((1, 1.5, 0), (3, 1, 0), (5, 2, 1), (7, 1, 0), (9, 1.5, 0), (11, 1, 12), (13, 2, 3), (15, 1, 1))):
    for i, n, iv in line:
        play(s, "noir_throat", THROAT, bar * 4 + i * S, n * S, root + iv, duck=0.9, duck_from=1)


def felt(s, bar, notes, level=1.0):
    for b, p in notes:
        play(s, "noir_felt", FELT, bar * 4 + b, 2.2, p, level=level)


FELT_A = [(0, 27), (1.5, 32), (2.25, 35), (3.5, 34), (4.5, 27), (5.25, 30), (6.75, 32), (7.5, 23)]          # two bars
FELT_C = [(0, 27), (1.5, 31), (2.25, 34), (3.5, 37), (4.5, 27), (5.25, 31), (6.75, 34), (7.5, 22)]          # over C
FELT_G = [(0, 28), (1.5, 33), (2.25, 37), (3.5, 33), (4.5, 28), (5.25, 30), (6.75, 33), (7.5, 25)]          # over G flat


def haze(s, bar, bars, chord, level=1.0):
    for i, p in enumerate(chord):
        play(s, "noir_haze", HAZE, bar * 4, bars * 4 + 1.5, p, level=level, pan=(-0.4, 0.3, -0.15, 0.45)[i % 4])


FM, DBM, GBM, CM = (15, 16, 20, 23), (13, 16, 20, 23), (14, 18, 21, 25), (13, 15, 19, 22)


def wall(s, bar, bars, root, *up):
    play(s, "noir_wall", WALL, bar * 4, bars * 4 - 0.1, root)
    for u in up:
        s.note("noir_wall", WALL, bar * 4, bars * 4 - 0.1, pitch=root + u, level=0.3)


def drums(s, bars, clap=True, hats=True):
    names = (["clap"] if clap else []) + (["hat", "open_hat"] if hats else [])
    k = LayerKit(s, KITS["tr"], tracks={"clap": CLAP, "hat": HATS, "open_hat": HATS}, human=0.15, drums=names, gain=2.0)
    for bar in bars:
        for b in range(4):
            if hats:
                k.hit("open_hat", bar * 4 + b + 0.5, vel=0.75)
                for i in (0.25, 0.75):
                    k.hit("hat", bar * 4 + b + i, vel=0.45 if i < 0.5 else 0.65)
            if clap and b % 2:
                k.hit("clap", bar * 4 + b, vel=0.85)


def siren(s, bar):
    play(s, "noir_siren", SIREN, bar * 4, 4.5)


def pulse(s, bar, chord, track=WALL, level=1.0):
    """the chord on every third sixteenth: 3 + 3 + 3 + 3 + 4"""
    for i in (0, 3, 6, 9, 12, 14):
        for k, p in enumerate(chord):
            play(s, "noir_pulse", track, bar * 4 + i * S, S * 1.3, p, level=level * (0.8 if i in (3, 9, 14) else 1), pan=(-0.3, 0.2, -0.1, 0.35)[k % 4])


# slide lines, two bars each: (beats, pitch, seconds the slide into it takes). F minor: 32 F5, 27 C5, 30 E flat 5, 35 A flat 5
SLIDE_A = [(0.5, None, 0), (1.5, 27, 0), (1, 32, 0.2), (0.5, 30, 0.08), (0.5, 32, 0.08), (1.5, 35, 0.22), (0.5, 34, 0.06), (1.25, 32, 0.12), (0.75, 20, 0.25)]
SLIDE_B = [(0.5, None, 0), (1, 37, 0), (0.5, 35, 0.09), (0.5, 34, 0.09), (1.5, 30, 0.2), (0.5, 32, 0.07), (0.75, 27, 0.18), (2.75, 32, 0.25)]


# ---- the audition: each sound alone for two bars, then with a kick where it belongs to one
def instruments():
    s = song("Noir instruments", 1, "sounds rebuilt from three electro-noir songs, one at a time; a marker on each")
    at = 0
    def mark(name, bars=2):
        nonlocal at
        s.marker(at * 4, name)
        at += bars
        return at - bars
    b = mark("piano_low");  play(s, "noir_piano", PIANO, b * 4, 7.5, F1)
    b = mark("felt");       felt(s, b, FELT_A)
    b = mark("haze", 3);    haze(s, b, 2, FM)
    b = mark("purr", 2);    play(s, "noir_purr", PURR, b * 4, 8)
    b = mark("siren", 2);   siren(s, b)
    b = mark("wire", 3)
    for i, p in enumerate((20, 19, 15)):
        play(s, "noir_wire", WIRE, b * 4 + i * 3, 3, p, **({"legato": 0.95} if i else {}))
    b = mark("wall", 4);    wall(s, b, 2, DB2, 7); wall(s, b + 2, 2, C2, 7)
    b = mark("kick", 1);    kick(s, b)
    b = mark("kick_long", 1); kick(s, b, "noir_kick_long")
    b = mark("growl_alone");  growl(s, b); growl(s, b + 1)
    b = mark("growl_kick_sub"); [(growl(s, b + i), kick(s, b + i), sub(s, b + i)) for i in (0, 1)]
    b = mark("saw_alone");    saw(s, b); saw(s, b + 1)
    b = mark("saw_kick");     [(saw(s, b + i), kick(s, b + i)) for i in (0, 1)]
    b = mark("glass", 2)
    for i, (at_, p) in enumerate(((0, 36), (0.75, 39), (1.75, 43), (2.5, 46), (3.75, 36), (4.75, 41), (5.25, 44))):
        play(s, "noir_glass", WIRE, b * 4 + at_, 2.6, p, pan=(-0.35, 0.3, -0.1, 0.4)[i % 4])
    b = mark("pulse", 2)
    pulse(s, b, (8, 11, 15, 20)); pulse(s, b + 1, (8, 12, 15, 17))
    b = mark("climb", 3);     [play(s, "noir_climb", WIRE, b * 4, 10, p) for p in (24, 27, 31)]
    b = mark("slide", 4);     slide(s, FELT, b * 4, SLIDE_A); slide(s, FELT, b * 4 + 8, SLIDE_B)
    b = mark("throat_alone"); throat(s, b); throat(s, b + 1)
    b = mark("throat_kick_long"); [(throat(s, b + i), kick(s, b + i, "noir_kick_long")) for i in (0, 1)]
    return s


def after_hours():
    """a short piece for the second batch: glass, pulse, the slide lead, the climb, and the brass and neon metal"""
    s = song("Noir after hours", 3, "glass and pulse, the throat under a slide lead, brass and neon cymbals")
    kits = {n: LayerKit(s, KITS[n], tracks={"*": HATS}, prefix=n + "_", human=0.2) for n in ("brass", "neon")}
    tr = LayerKit(s, KITS["tr"], tracks={"clap": CLAP}, human=0.15, drums=["clap"])
    chords = [(8, 11, 15, 20), (8, 11, 15, 20), (4, 8, 11, 16), (6, 9, 13, 18)]      # Fm, Fm, D flat, G flat over the roots
    roots = [F1, F1, DB2, GB1]
    s.marker(0, "glass")
    for b in range(0, 6):
        for i, (at, p) in enumerate(((0, 36), (0.75, 39), (1.75, 44), (2.5, 46 if b % 4 == 3 else 43), (3.25, 41))):
            play(s, "noir_glass", WIRE, b * 4 + at, 2.4, p, level=0.45 + 0.09 * min(b, 6), pan=(-0.35, 0.3, -0.1, 0.4, 0)[i])
    play(s, "noir_purr", PURR, 8, 24, level=0.8)
    for b in range(2, 8):
        pulse(s, b, chords[b % 4], level=0.55 + 0.07 * b)
    for b in range(4, 8):
        for i in range(4): kits["brass"].hit("ride", b * 4 + i, vel=0.6 + 0.06 * i)
    [play(s, "noir_climb", FELT, 24, 8, p, level=0.7) for p in (24, 27, 31)]
    s.marker(32, "neon_hats")
    kits["brass"].hit("dark_crash", 32, vel=0.9)
    for b in range(8, 28):
        r, neon = roots[b % 4], b < 16
        k = kits["neon" if neon else "brass"]
        kick(s, b, "noir_kick" if neon else "noir_kick_long")
        for i in (1, 3): tr.hit("clap", b * 4 + i, vel=0.8)
        throat(s, b, r - (12 if r > -10 else 0) if r != DB2 else r)
        pulse(s, b, chords[b % 4], level=0.7)
        for q in range(4):
            if neon:
                for j, v in ((0.25, 0.45), (0.75, 0.65)): k.hit("hat", b * 4 + q + j, vel=v)
                k.hit("open_hat", b * 4 + q + 0.5, vel=0.75)
                if q in (1, 2): k.hit("tick", b * 4 + q + 0.75, vel=0.6)
            else:
                k.hit("ride", b * 4 + q, vel=0.7 if q % 2 else 0.85)
                k.hit("ride", b * 4 + q + 0.5, vel=0.5)
                if q == 3 and b % 2: k.hit("ride_bell", b * 4 + 3.5, vel=0.8)
                k.hit("pedal_hat", b * 4 + q + (0.5 if q % 2 else 0), vel=0.6)
    s.marker(48, "slide_lead")
    for b, line in ((12, SLIDE_A), (14, SLIDE_B), (20, SLIDE_A), (22, SLIDE_B), (24, SLIDE_A), (26, SLIDE_B)):
        slide(s, FELT, b * 4, line)
    s.marker(64, "brass_ride")
    for b, d in ((16, "crash"), (20, "china"), (24, "crash"), (26, "splash"), (28, "dark_crash")):
        kits["brass"].hit(d, b * 4, vel=0.85)
    play(s, "noir_purr", PURR, 96, 16)
    s.marker(112, "out")
    play(s, "noir_piano", PIANO, 112, 10, F1); haze(s, 28, 2, FM)
    s.eq(FELT, lowcut=180)
    s.tracks[HATS] = (1.25, 0, "hats")
    return s


# phrases for bend(), two bars each: (beats, pitch, slide seconds, vibrato cycles). A long note, a dive, a scoop back up
BEND_A = [(0.5, 30, 0, 0), (1.5, 32, 0.10, 1.5), (0.5, 20, 0.24, 0), (1.5, 35, 0.14, 1.5), (0.75, 32, 0.10, 0), (0.5, 30, 0.07, 0), (0.5, 27, 0.09, 0), (2.25, 32, 0.12, 2)]
BEND_B = [(1.5, 35, 0, 1.5), (0.5, 34, 0.06, 0), (0.5, 32, 0.08, 0), (0.5, 24, 0.22, 0), (1.5, 30, 0.12, 1.5), (0.5, 27, 0.10, 0), (0.5, 18, 0.26, 0), (2.5, 32, 0.16, 2)]


def slide_studies():
    """the same two phrases four ways, alone and then over a groove: see bend()"""
    s = song("Noir slide studies", 5, "one phrase played as linked notes, as one drawn note, and with the wah trailing the slides")
    kit = LayerKit(s, KITS["brass"], tracks={"*": HATS}, prefix="brass_", human=0.2)
    clap = LayerKit(s, KITS["tr"], tracks={"clap": CLAP}, human=0.15, drums=["clap"])
    ways = [("linked_notes", None), ("drawn_wah_rocks", dict(wah="rock")), ("drawn_wah_follows", dict(wah="follow", overshoot=0.5, sway=0.45))]
    def solo(bar, how):
        for b, ph in ((bar, BEND_A), (bar + 2, BEND_B)):
            if how is None: slide(s, FELT, b * 4, [n[:3] for n in ph])
            else: bend(s, FELT, b * 4, ph, seed=b, **how)
    bar = 0
    for n, how in ways:
        s.marker(bar * 4, n); solo(bar, how); bar += 5
    for n, how in ways[1:]:
        s.marker(bar * 4, n.replace("drawn", "groove"))
        for b in range(bar, bar + 8):
            r, ch = [(F1, (8, 11, 15, 20)), (F1, (8, 11, 15, 20)), (DB2, (4, 8, 11, 16)), (GB1, (6, 9, 13, 18))][(b - bar) % 4]
            kick(s, b); throat(s, b, r if r == DB2 else r - (12 if r > -10 else 0)); pulse(s, b, ch, level=0.6)
            for q in range(4):
                kit.hit("ride", b * 4 + q, vel=0.8); kit.hit("ride", b * 4 + q + 0.5, vel=0.5)
                if q % 2: clap.hit("clap", b * 4 + q, vel=0.8)
        kit.hit("crash", bar * 4, vel=0.85)
        solo(bar, how); solo(bar + 4, how); bar += 8
    kit.hit("dark_crash", bar * 4, vel=0.8); play(s, "noir_piano", PIANO, bar * 4, 8, F1)
    s.eq(FELT, lowcut=180)
    return s


def wah_template():
    """four bars to loop and redraw: the slides are linked notes, the wobble linked notes with the lfo on pitch, the wah four lanes"""
    s = song("Noir wah template", 6, "linked notes for the slides, one cutoff lane a bar for the wah: loop it, select a note, Y, lanes")
    kit = LayerKit(s, KITS["brass"], tracks={"*": HATS}, prefix="brass_", human=0.2)
    for b, ph in ((0, BEND_A), (2, BEND_B)):
        slide(s, FELT, b * 4, settle(ph)); wah_lane(s, FELT, b * 4, ph)
    for b in range(4):
        r = (F1, F1, DB2, GB1)[b]
        kick(s, b); throat(s, b, r if r == DB2 else r - (12 if r > -10 else 0))
        for q in range(4): kit.hit("ride", b * 4 + q, vel=0.75); kit.hit("ride", b * 4 + q + 0.5, vel=0.5)
    s.eq(FELT, lowcut=180)
    return s


# ---- the sketch: F minor, 108 BPM, 48 bars
def sketch():
    s = song("Noir sketch", 2, "the noir instruments together: piano and haze, a growling drop, a throat, a wall, all of it")
    s.marker(0, "piano_and_haze")
    for b, r, ch in ((0, F1, FM), (2, DB2, DBM), (4, F1, FM), (6, C2, CM)):
        play(s, "noir_piano", PIANO, b * 4, 8, r)
        haze(s, b, 2, ch)
    play(s, "noir_purr", PURR, 8, 24)
    for b in (4, 6):
        felt(s, b, FELT_A if b == 4 else FELT_C)
    siren(s, 7)
    s.marker(32, "growl")
    drums(s, range(8, 24))
    for b in range(8, 16):
        growl(s, b, GB1 if b == 15 else F1); sub(s, b, GB1 if b == 15 else F1)
        kick(s, b, steps=(0, 4, 8, 12) if b != 15 else (0, 4, 8))
    play(s, "noir_purr", PURR, 48, 16)
    for i, p in enumerate((20, 18, 15, 16)):
        play(s, "noir_wire", WIRE, 48 + i * 4, 4, p, **({"legato": 0.95} if i else {}))
    s.marker(64, "throat")
    for b in range(16, 24):
        throat(s, b, (F1, F1, F1, AB1, F1, F1, GB1, GB1)[b - 16])
        kick(s, b, "noir_kick_long")
    for b in (18, 22):
        felt(s, b, FELT_A if b == 18 else FELT_G, 0.7)
    siren(s, 23)
    s.marker(96, "wall")
    for b, r, ch in ((24, DB2, DBM), (26, C2, CM), (28, DB2, DBM), (30, GB1, GBM)):
        wall(s, b, 2, r + (12 if r < C2 else 0), 7)
        haze(s, b, 2, ch, 0.8)
        felt(s, b, {26: FELT_C, 30: FELT_G}.get(b, FELT_A))
    play(s, "noir_piano", PIANO, 96, 8, DB2)
    play(s, "noir_piano", PIANO, 112, 8, DB2)
    siren(s, 31)
    s.marker(128, "all_of_it")
    drums(s, range(32, 44))
    for b in range(32, 44):
        r = (F1, F1, AB1, GB1)[(b - 32) // 2 % 4]
        kick(s, b)
        growl(s, b, r, 0.9)
        if b >= 36: saw(s, b, r)
        else: sub(s, b, r)
        if b % 2 == 0: felt(s, b, FELT_G if b % 8 == 6 else FELT_A, 0.9)
    play(s, "noir_purr", PURR, 128, 48)
    for i, p in enumerate((23, 21, 20, 15)):
        play(s, "noir_wire", WIRE, 144 + i * 8, 8, p, **({"legato": 0.95} if i else {}))
    haze(s, 36, 4, FM, 0.7); haze(s, 40, 4, FM, 0.7)
    s.marker(176, "what_is_left")
    play(s, "noir_piano", PIANO, 176, 12, F1)
    haze(s, 44, 3, FM)
    felt(s, 44, FELT_A[:5])
    return s


if __name__ == "__main__":
    for name, make in (("noir_instruments", instruments), ("noir_sketch", sketch), ("noir_after_hours", after_hours), ("noir_slide_studies", slide_studies), ("noir_wah_template", wah_template)):
        path = os.path.join(HERE, "..", "..", "projects", name + ".sfx")
        with open(path, "w") as f:
            make().write(f)
