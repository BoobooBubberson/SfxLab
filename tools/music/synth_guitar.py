#!/usr/bin/env python3
"""Synth guitars (2026-12-19): electric guitar tones from oscillators, not from the pluck's string model.

    python3 tools/music/synth_guitar.py > projects/synth_guitar.sfx     # the audition: each tone plays in turn
    ./sfxlab --bank projects/synth_guitar.sfx                            # puts the instruments in the bank

The recipe is the one synth-guitar tutorials use, on the lab's own parts:

  oscillators   an `osc` clip: a saw and a narrow pulse. A pulse of width w has harmonic n at sin(n pi w) / n, the
                spectrum of a string picked w of the way along it, which is why a thin pulse reads as "plucked"
  the string    a string loses its top first, then its level. The filter does the first (`env>cut` falling on
                `mod_decay`), the envelope the second (`decay` to `sus_level`). `key_track` keeps high notes as bright
                as low ones. A string also starts a few cents sharp: a short curve on pitch
  the pick      a 12 ms burst of band-passed noise as a second layer (`<name>_pick`)
  the amp       the track's amp and cab, as for the pluck. Chords are separate notes, so they distort as a chord

What an oscillator gives that the pluck does not: it sustains as long as the note is held (no `feedback` needed, so
no crowding between overlapping notes), its tone is the same on every note (`key_track`), and the waveform is yours to
choose. What it lacks: the string's own movement (each harmonic dying at its own rate), `legato` and `palm_mute`.
Palm mutes here are their own instrument (sg_chug): a short decay and a filter that shuts at once.

Legato (2026-12-19): play(..., legato=0.15) is a hammer-on or pull-off, 0.7 a slide: the note carries on from the one
before it (no new attack, no pick layer). Unison: `sg_chorus` is the clean guitar as three copies 9 cents apart.

Each TONES entry: the amp for its track, the osc patch, its pick layer's level, and the phrase it plays.
"""
import os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from sfxsong import Song, curve, cutoff_for_hz

SAW, PULSE, TRI, SINE = 0, 1, 2, 3
SHARP = curve("pitch", 0.18, [(0, 1), (0.25, 0.3), (1, 0)], len=0.09)          # the pick pulls the string sharp
LVL_CLEAN = 0.25   # the guitar's volume knob: a note's level is how hard it hits the amp, and this stays under its clipping
BASE = dict(attack=0.002, release=0.05, key_track=0.6, level=0.8)

TONES = {
    # high-gain rhythm, open strings: a saw and a thin pulse at one pitch, 5 cents apart, so the pair moves slowly
    "sg_rhythm": dict(
        amp=dict(gain=0.62, tight=0.5, boost=0.7, mid=-0.55, gate=0.45, double=0.85),
        osc=dict(wave_1=SAW, wave_2=PULSE, width=0.18, mix=0.45, detune=5,
                 cutoff=cutoff_for_hz(900), resonance=0.12, env_cut=0.28, mod_decay=0.3, decay=1.4, sus_level=0.35),
        pick=0.5),
    # the same guitar palm-muted: over in a tenth of a second, the top gone in a fiftieth
    "sg_chug": dict(
        amp=None,   # shares sg_rhythm's track and amp
        osc=dict(wave_1=SAW, wave_2=PULSE, width=0.18, mix=0.45, detune=5, key_track=0.3,
                 cutoff=cutoff_for_hz(260), resonance=0.2, env_cut=0.42, mod_decay=0.02, decay=0.035, sus_level=0,
                 release=0.02),
        pick=0.35),
    # crunch: a wider pulse (hollower, more "wood"), less gain, the open cab
    "sg_crunch": dict(
        amp=dict(gain=0.32, tight=0.3, boost=0.4, bass=0.1, mid=0, presence=0.3, cab=2, gate=0.15, double=0.6),
        osc=dict(wave_1=PULSE, wave_2=SAW, width=0.3, mix=0.3, detune=4,
                 cutoff=cutoff_for_hz(1100), resonance=0.1, env_cut=0.3, mod_decay=0.4, decay=1.2, sus_level=0.3),
        pick=0.6),
    # clean: a thin pulse and a triangle under it, barely driven, the open cab; the two a few cents apart is the chorus
    "sg_clean": dict(
        amp=dict(gain=0.03, tight=0.15, boost=0, bass=0.2, mid=0.1, treble=0.2, presence=0.4, cab=2, gate=0, level=2),
        osc=dict(wave_1=PULSE, wave_2=TRI, width=0.12, mix=0.4, detune=7, level=LVL_CLEAN,
                 cutoff=cutoff_for_hz(1300), resonance=0.08, env_cut=0.32, mod_decay=0.25, decay=0.9, sus_level=0.12,
                 reverb=0.25),
        pick=0.5),
    # the clean guitar three times over, 9 cents either side: a chorus pedal (unison; no detune between the pair)
    "sg_chorus": dict(
        amp=dict(gain=0.03, tight=0.15, boost=0, bass=0.2, mid=0.1, treble=0.2, presence=0.4, cab=2, gate=0, level=2),
        osc=dict(wave_1=PULSE, wave_2=TRI, width=0.12, mix=0.4, unison=3, spread=9, level=LVL_CLEAN * 1.35,
                 cutoff=cutoff_for_hz(1300), resonance=0.08, env_cut=0.32, mod_decay=0.25, decay=0.9, sus_level=0.12,
                 reverb=0.25),
        pick=0.5),
    # lead: saw and square, a slower filter, vibrato after the note has settled; it holds as long as the note
    "sg_lead": dict(
        amp=dict(gain=0.75, tight=0.35, boost=0.6, mid=-0.2, treble=-0.1, presence=0.4, gate=0.3, level=0.75),
        osc=dict(wave_1=SAW, wave_2=PULSE, width=0.5, mix=0.35, detune=6, key_track=0.8,
                 cutoff=cutoff_for_hz(1500), resonance=0.15, env_cut=0.2, mod_decay=0.6, decay=2.0, sus_level=0.7,
                 reverb=0.2, echo=0.12),
        pick=0.4, vibrato=True),
    # sync lead: oscillator 2 restarted by oscillator 1, its pitch swept down over each note: the formant falls
    # through the harmonics like a pick squeal settling into the note
    "sg_scream": dict(
        amp=dict(gain=0.7, tight=0.4, boost=0.5, mid=-0.1, presence=0.5, gate=0.3, level=0.65),
        osc=dict(wave_1=SAW, wave_2=SAW, mix=0.85, sync=1, interval=7, key_track=0.8,
                 cutoff=cutoff_for_hz(2600), resonance=0.1, decay=2.0, sus_level=0.7, reverb=0.2, echo=0.12),
        pick=0.3, vibrato=True, sweep=True),
    # fuzz: a square into the fuzz preset; odd harmonics in, a wall out
    "sg_fuzz": dict(
        amp=dict(gain=0.9, tight=0.1, boost=0.2, bass=0.3, mid=-0.7, treble=0.2, presence=0.3, cab=2, gate=0.3),
        osc=dict(wave_1=PULSE, wave_2=PULSE, width=0.5, mix=0.5, interval=12, detune=3,
                 cutoff=cutoff_for_hz(1000), resonance=0.1, env_cut=0.2, mod_decay=0.5, decay=1.5, sus_level=0.5),
        pick=0.3),
}
PICK = dict(color=0.1, filter=1, cutoff=cutoff_for_hz(2400), resonance=0.25, attack=0.0005, release=0.011, env_curve=0.3)
PICK_LEN = 0.012   # seconds


def add_tone(s, name):
    """declares the tone's instruments (the osc head and its pick layer) and their `layers` line in a Song"""
    t = TONES[name]
    curves = [SHARP]
    if t.get("sweep"):      # the sync sweep: oscillator 2 from 19 st over the note down onto its resting interval
        curves.append(curve("interval", 12, [(0, 1), (0.12, 0.45), (0.4, 0.1), (1, 0)], len=0.7))
    if t.get("vibrato"):    # fades in after a third of a second
        curves += [curve(f"c{len(curves) + 2}.depth", 1, [(0, -1), (0.3, -1), (0.6, 0), (1, 0)], len=1.2),
                   curve("pitch", 0.22, [(0, 0), (0.25, 1), (0.5, 0), (0.75, -1), (1, 0)], len=1 / 5.5, loop=True, shape="smooth")]
    s.inst(name, "osc", **{**BASE, **t["osc"]}, curves=curves)
    # len: the pick's own length. Under 0.1 s the lab takes the layer for a strike: its notes stay this long however
    # long the note is drawn (a body layer's are stretched with the head's)
    s.inst(name + "_pick", "noise", len=PICK_LEN, level=t["pick"], **PICK)
    s.layers(name, name + "_pick")


def play(s, name, track, beat, beats, pitch, level=None, legato=0, **kw):
    """a note of the tone: the osc and its pick, as the lab writes a layered note. legato (0.15 a hammer-on or
    pull-off, 0.7 a slide): the note carries on from the one before it on the track and is not picked (the lab: B)"""
    lv = {} if level is None else dict(level=level)
    if legato:
        s.note(name, track, beat, beats, pitch=pitch, legato=legato, **lv, **kw)
        return
    s.note(name, track, beat, beats, pitch=pitch, **lv, **kw)
    s.note(name + "_pick", track, beat, PICK_LEN / s.spb, **({} if level is None else dict(level=TONES[name]["pick"] * level / {**BASE, **TONES[name]["osc"]}["level"])))


def chord(s, name, track, beat, beats, root, shape=(0, 7, 12), strum=0.006, **kw):
    """stacked notes, each string `strum` seconds after the one below"""
    for i, iv in enumerate(shape):
        play(s, name, track, beat + i * strum / s.spb, beats, root + iv, **kw)


E = -5   # E2


def audition():
    s = Song("synth guitar", bpm=120, seed=19, comment="electric guitar tones from oscillators through the track amp; "
             "each tone plays in turn, the pluck first for comparison", tracks=[(1.0, 0, n) for n in
             ("pluck_ref", "rhythm", "crunch", "clean", "lead", "scream", "fuzz", "legato", "chorus", "pluck_plain", "pluck_comp")])
    riff = [(0, E, 1), (0.5, E, 1), (1, E, 1), (1.5, E + 3, 0), (2.5, E, 1), (3, E, 1), (3.5, E + 5, 0),
            (4.5, E, 1), (5, E, 1), (5.5, E, 1), (6, E + 6, 0), (7, E + 5, 0)]            # (beat, root, muted)
    ends = [1.5, 1.5, 1.5, 2.5, 3.5, 3.5, 4.5, 6, 6, 6, 7, 8]
    # 0: the pluck through the same amp, for reference
    s.amp(0, **TONES["sg_rhythm"]["amp"])
    for (b, r, m), e in zip(riff, ends):
        kw = dict(damp=0.4 if m else 0.3, sustain=0.9 if m else 0.97, palm_mute=0.75 if m else 0, pick=0.6 if m else 0.9,
                  pick_pos=0.13, release=0.02 if m else 0.08, level=0.8)
        n = 0.45 if m else e - b
        s.clip("gtr", "pluck", 0, beat=b, beats=n, pitch=r, interval=7, **kw)
        s.clip("gtr8", "pluck", 0, beat=b + 0.016, beats=n, pitch=r + 12, **dict(kw, level=0.6))
    for name in TONES:
        add_tone(s, name)
    beat = 10
    # 1: the same riff on sg_rhythm / sg_chug
    s.amp(1, **TONES["sg_rhythm"]["amp"])
    for (b, r, m), e in zip(riff, ends):
        chord(s, "sg_chug" if m else "sg_rhythm", 1, beat + b, 0.45 if m else e - b, r)
    beat += 10
    # 2: crunch, open chords let ring: E5 G5 A5 D5
    s.amp(2, **TONES["sg_crunch"]["amp"])
    for k, r in enumerate((E, E + 3, E + 5, E + 10)):
        chord(s, "sg_crunch", 2, beat + 2 * k, 1.9, r, strum=0.012)
    beat += 10
    # 3: clean arpeggio: Em(add9), then C maj7
    s.amp(3, **TONES["sg_clean"]["amp"])
    for k, p in enumerate([7, 14, 19, 21, 22, 21, 19, 14, 3, 14, 19, 22, 26, 22, 19, 14]):
        play(s, "sg_clean", 3, beat + 0.5 * k, 2.0, p)
    beat += 11
    # 4, 5: a lead line, then the same on the sync lead
    line = [(0, 1, 19), (1, 0.5, 22), (1.5, 0.5, 24), (2, 2, 26), (4, 0.5, 24), (4.5, 0.5, 26), (5, 0.5, 29), (5.5, 2.5, 31)]
    for tr, name in ((4, "sg_lead"), (5, "sg_scream")):
        s.amp(tr, **TONES[name]["amp"])
        for b, n, p in line:
            play(s, name, tr, beat + b, n - 0.03, p)
        beat += 10
    # 6: fuzz, a slow riff
    s.amp(6, **TONES["sg_fuzz"]["amp"])
    for b, n, p in [(0, 1.5, E), (1.5, 0.5, E + 3), (2, 1, E + 5), (3, 1, E + 3), (4, 1.5, E), (5.5, 0.5, E + 7), (6, 2, E + 6)]:
        play(s, "sg_fuzz", 6, beat + b, n - 0.03, p)
        play(s, "sg_fuzz", 6, beat + b + 0.012, n - 0.03, p + 7)
    beat += 10
    # 7: legato on the lead: the same run picked, then with hammer-ons and pull-offs, then into a slide and a held note
    s.amp(7, **TONES["sg_lead"]["amp"])
    run = [19, 22, 24, 26, 24, 22, 24, 26]
    for i, p in enumerate(run):
        play(s, "sg_lead", 7, beat + i * 0.25, 0.25, p)
    for i, p in enumerate(run):
        play(s, "sg_lead", 7, beat + 3 + i * 0.25, 0.25, p, legato=0 if i % 4 == 0 else 0.15)
    for i, (p, n, lg) in enumerate([(29, 0.5, 0), (31, 0.5, 0.7), (29, 0.25, 0.15), (26, 0.25, 0.15), (24, 0.5, 0), (31, 3, 0.8)]):
        play(s, "sg_lead", 7, beat + 5 + sum(x[1] for x in [(29, 0.5), (31, 0.5), (29, 0.25), (26, 0.25), (24, 0.5), (31, 3)][:i]), n, p, legato=lg)
    beat += 11
    # 8: the clean arpeggio again on the chorus (unison 3)
    s.amp(8, **TONES["sg_chorus"]["amp"])
    for k, p in enumerate([7, 14, 19, 21, 22, 21, 19, 14, 3, 14, 19, 22, 26, 22, 19, 14]):
        play(s, "sg_chorus", 8, beat + 0.5 * k, 2.0, p)
    beat += 11
    # 9, 10: the track compressor as a sustain pedal: four held pluck notes into a crunch amp, plain, then compressed
    # before the amp (no `feedback`: the notes hold because the pedal turns them up as they die)
    crunch = dict(gain=0.3, tight=0.3, boost=0.4, mid=0, presence=0.3, cab=2, gate=0.1)
    for tr in (9, 10):
        s.amp(tr, **crunch)
        for k, p in enumerate((7, 10, 14, 12)):
            s.clip("held", "pluck", tr, beat + 2 * k, 1.95, pitch=p, damp=0.25, sustain=0.97, pick=0.9, pick_pos=0.13,
                   even_ring=1, release=0.05, level=0.5)
        beat += 9
    s.comp(10, thresh=-36, ratio=8, attack=8, release=250, makeup=22)   # 22: the pick hits the amp as hard as on the plain track
    return s


if __name__ == "__main__":
    audition().write(sys.stdout)
