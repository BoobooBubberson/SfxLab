#!/usr/bin/env python3
"""Sung vowels: a solo voice and a choir built from formants, as layered instruments for the bank (2026-12-18).

    python3 tools/music/vowels.py > projects/vowels.sfx      # the audition: each voice sings, one after another
    ./sfxlab --bank projects/vowels.sfx                       # puts them in the instrument bank, layers lines too

A sung vowel is a buzz (the vocal folds: every harmonic of the note) through a few resonances that stay put whatever the
note (the mouth and throat: formants). Those fixed peaks are what the ear reads as "ah" or "ee". Each voice here is a
flat harmonic buzz (a tones clip's harmonic bank) through one band-pass per formant, the layers summed: a head
(the first formant) and its layers (the rest), so in the lab a note of the head brings the others along. Each layer's
two filters sit on the same band (one alone is too broad to stand out from the buzz). The solo voices' highest formant,
around 2.8 kHz, is the singer's ring that lets an opera voice carry over a band. Vibrato is the LFO on pitch.

First used as the soprano and choir of projects/struggle/wip_song.sfx (tools/music/wip_song.py); voice_ah and choir_ah are those
two. Formant frequencies are textbook averages; a high soprano note sits above an "ee"/"oo" first formant, so those two
vowels read best in the lower half of the range (as with real singers, who open the vowel up there).
"""
import math, sys
from sfxsong import Song

U = lambda hz: round(math.log(hz / 40) / math.log(250), 4)       # cutoff slider (40 Hz .. 10 kHz) for a frequency
BUZZ = dict(bank=1, tilt=0, harmonics=24, timbre=2, interval=0)

#        name        type     default pitch (A2 = 0)   formants: (Hz, level)
VOICES = {
    "voice_ah": ("tones", 24, [(900, 0.158), (1300, 0.095), (2900, 0.063)]),   # wip_song's soprano
    "voice_oh": ("tones", 24, [(550, 0.158), (900, 0.087), (2800, 0.047)]),
    "voice_ee": ("tones", 24, [(300, 0.158), (2300, 0.079), (3000, 0.063)]),
    "voice_oo": ("tones", 24, [(350, 0.158), (750, 0.071), (2700, 0.032)]),
    "choir_ah": ("cloud", 12, [(700, 0.1), (1100, 0.07)]),                     # wip_song's reprise choir
    "choir_oo": ("cloud", 12, [(400, 0.1), (800, 0.05)]),
}
# each voice's levels times this, so they sing about as loud as each other
# and as loud as the bank's own: a solo voice like flute and violin (about -19 dB RMS on the audition phrase), a choir
# like choir_ooh (about -20 dB on four bars of chords). Measured 2026-12-18
GAIN = {"voice_ah": 1.7, "voice_oh": 2.09, "voice_ee": 2.16, "voice_oo": 2.72, "choir_ah": 2.99, "choir_oo": 3.59}
SOLO = dict(attack=0.15, release=0.5, reverb=0.6, lfo_rate=5.4, **{"lfo>pitch": 0.35}, **BUZZ)
CHOIR = dict(attack=0.6, release=0.9, voices=8, drift=0.15, timbre=1.0, chord=2, reverb=0.65)


def layer_names(name):
    return [name] + [f"{name}_f{i + 1}" for i in range(1, len(VOICES[name][2]))]


def add_voice(s, name):
    """declares the voice's instruments (head + layers) and its `layers` line in a Song"""
    typ, pitch, formants = VOICES[name]
    for lname, (hz, lv) in zip(layer_names(name), formants):
        s.inst(lname, typ, pitch=pitch, filter=1, cutoff=U(hz), resonance=0.5, filter_2=2, cutoff_2=U(hz), res_2=0.5,
               level=round(lv * GAIN[name], 4), **(SOLO if typ == "tones" else CHOIR))
    s.layers(*layer_names(name))


def sing(s, name, track, beat, beats, pitch, **kw):
    """a note of the voice: every layer, as the lab writes a layered note"""
    for lname in layer_names(name):
        s.note(lname, track, beat, beats, pitch=pitch, **kw)


def audition():
    s = Song("vowels", bpm=100, seed=5, comment="sung vowels: each solo voice sings a phrase, then each choir")
    for name in VOICES:
        add_voice(s, name)
    beat = 0
    # the solo voices: wip_song's opening theme in long notes (D4 F#4 E4 D4 A3 C#4 F#3 A3, then up an octave)
    PHRASE = [17, 21, 19, 17, 12, 16, 9, 12, 29, 33, 31, 29]
    for t, name in enumerate(n for n in VOICES if VOICES[n][0] == "tones"):
        for k, p in enumerate(PHRASE):
            sing(s, name, t, beat + k * 1.5, 1.4, p)
        beat += len(PHRASE) * 1.5 + 2
    # the choirs: D - E - A - F#m, a bar each
    for t, name in enumerate((n for n in VOICES if VOICES[n][0] == "cloud"), start=4):
        for k, (root, chord) in enumerate([(5, 2), (7, 2), (0, 2), (9, 5)]):
            sing(s, name, t, beat + k * 4, 4.2, root + 12 if root < 9 else root, chord=chord)
        beat += 18
    return s


if __name__ == "__main__":
    audition().write(sys.stdout)
