"""Bubby's prog song (2026-12-18): projects/wip.sfx (movement I) with movements II and III appended after its outro.

    python3 tools/music/wip_song.py > projects/wip_song.sfx

Reads projects/wip.sfx as it is (every line kept), so editing wip and re-running carries the edits over; hand edits to
wip_song.sfx are lost on a re-run. The new music starts on the bar after wip's last note and keeps its 132 BPM grid and
its instruments. Tracks (lab numbering): 1 lead, 2 ocarina, 3-7 wip's drums (kick, snare, hats, pedal hat + cymbals,
toms), 8 bass (through wip's track-8 amp), 9 aria, 10 heavy rhythm guitar, 11 choir + strings, 12 nylon + bell.

The idea: wip is written in F# phrygian but almost never plays its G, so the ear hears D major / F# minor (D-E-A-F#m in
the opening is IV-V-I-vi of A: that's the hope). Movement II is the same scale with the G put back on top of an F#
pedal, the phrygian half step G -> F# as its signature gesture, and wip's own themes carried through it:

  pivot     1 bar   G5 slam, F#5 slam: the bII -> i "door" (the tail's lick ends on D, expecting the bright chord)
  riff      8 bars  half time; F#1 chugs grouped 3+3+3+3+4 against 4/4, chords on the group accents; the opening theme
                    (D F# | E D | A C# | F# A) on the lead, re-harmonised F#m - G - F#m - D (then G -> F# the 2nd time)
  blast     8 bars  blast beat; the opening theme as a tremolo riff, choir chords; bars 5-8 bring back wip's fast lead
                    (its bars 41-44, untouched) over the darkness: the hopeful voice fighting back
  cadence   2 bars  the door again, then one F#1 left ringing
  acoustic  8 bars  nylon fingerpicking in true F# phrygian, the ocarina singing the opening theme over it, ending on
                    the gentlest G -> F# yet

Movement III, the reprise (from lab bar 97):

  turn      2 bars  the ocarina's last F# climbs to G, then A (the sigh reversed): G -> A, bVII -> I of A, the heroic
                    cadence; snare roll into the band
  reprise A 8 bars  the opening theme comes home in its own key, D - E - A - F#m, full band on wip's own groove
  reprise B 8 bars  both themes at once: wip's fast lead (its bars 37-44) on the guitar, the opening theme sung over it
  finale    6 bars  Bm - A - G - F# MAJOR (falling bass B A G F#); the soprano falls D C# B A#: A# is the song's last
                    new note, and its home F# finally gets a major chord
"""
import io, math, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from sfxsong import Song, curve

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
SRC = os.path.join(ROOT, "projects", "wip.sfx")
BANK = os.path.join(ROOT, "instrument-bank.sfx")
BPM = 132

orig = open(SRC).read().splitlines()
bar_s = 4 * 60 / BPM
end_s = max(float(l.split()[4]) + float(l.split()[5]) for l in orig if l.startswith("clip "))
B0 = math.ceil(end_s / bar_s - 1e-3)            # first bar of the new movement (69 for wip as of 2026-12-18)

s = Song("wip II", bpm=BPM, seed=1869, comment="movement II")
HEAVY, CHOIR, NYLON, BASS, LEAD, OCA = 9, 10, 11, 7, 0, 1
KICK, SNARE, HAT, CYM, TOM = 2, 3, 4, 5, 6


def at(bar, six=0.0):
    """beat of a bar (counted from the new movement's start) and a sixteenth within it"""
    return (B0 + bar) * 4 + six / 4


# ---------------------------------------------------------------- instruments
s.inst("heavy_gtr", "pluck", damp=0.3, sustain=0.97, pick=0.9, pick_pos=0.13, release=0.08, level=0.8, attack=0.002)
s.inst("bass_gtr", "pluck", damp=0.5, sustain=0.95, pick=0.7, pick_pos=0.15, cutoff=0.55, release=0.05, level=0.75,
       attack=0.002)
s.inst("nylon", "pluck", damp=0.45, sustain=0.965, pick=0.5, pick_pos=0.2, cutoff=0.8, reverb=0.4, release=0.3,
       level=0.55, attack=0.002)
s.amp(HEAVY, gain=0.62, tight=0.5, boost=0.7, bass=0, mid=-0.55, treble=0, presence=0.5, cab=1, gate=0.45, level=1,
      double=0.85)
BANK_INSTS = ["choir_ooh", "studio_crash", "studio_crash_splash", "studio_ride", "studio_ride_tick", "tubular_bell"]

# pitches: semitones from A2
F1, G1, A1, B1, Cs2, D2, E2 = -15, -14, -12, -10, -8, -7, -5
MUTE = dict(damp=0.4, sustain=0.9, palm_mute=0.75, pick=0.6, release=0.02)


def chug(beat, root=F1, sixteenths=1, level=0.8):
    """palm-muted power chord (root + fifth, octave a hair late, as guitar_demo)"""
    b = sixteenths / 4 + 0.05
    s.note("heavy_gtr", HEAVY, beat, b, pitch=root, interval=7, level=level, **MUTE)
    s.note("heavy_gtr", HEAVY, beat + 0.008 * BPM / 60, b, pitch=root + 12, level=level * 0.75, **MUTE)


def slam(beat, root, beats, level=0.85):
    """open, ringing power chord"""
    s.note("heavy_gtr", HEAVY, beat, beats, pitch=root, interval=7, level=level)
    s.note("heavy_gtr", HEAVY, beat + 0.008 * BPM / 60, beats, pitch=root + 12, level=level * 0.75)


def trem(beat, pitch, sixteenths, level=0.7):
    """tremolo picking: every sixteenth picked, the note and its octave"""
    for i in range(sixteenths):
        lv = level * (1.0 if i % 2 == 0 else 0.82)      # down/up strokes aren't equal
        s.note("heavy_gtr", HEAVY, beat + i / 4, 0.3, pitch=pitch, level=lv, release=0.03, damp=0.35)
        s.note("heavy_gtr", HEAVY, beat + i / 4 + 0.006 * BPM / 60, 0.3, pitch=pitch + 12, level=lv * 0.6,
               release=0.03, damp=0.35)


def bass(beat, pitch, beats, level=1.0):
    s.note("bass_gtr", BASS, beat, beats, pitch=pitch, level=level)


CHORD = dict(minor=5, major=2, power=1)


def choir(beat, beats, root, kind, level=0.4):
    s.clip("choir_ooh", "cloud", CHOIR, beat, beats, pitch=root, chord=CHORD[kind], level=level)


# drums: wip's own kit (instrument names from its inst lines), hits as wip writes them
LEVELS = {l.split()[1]: float(l.split("level=")[1].split()[0]) for l in orig if l.startswith("inst ") and "level=" in l}


def kick(beat, level=None, short=False):
    kw = {} if level is None else dict(level=level)
    s.clip("tr_kick", "tones", KICK, beat, 0.18 if short else 0.9 * BPM / 60, **kw)
    s.clip("tr_kick_thump", "noise", KICK, beat, 0.15 * BPM / 60)


def snare(beat, scale=1.0):
    """scale: the hit's velocity against wip's own snare (blast snares are lighter)"""
    for name, typ, dur in (("studio_snare", "noise", 0.1979), ("studio_snare_body", "tones", 0.1361),
                           ("studio_snare_crack", "noise", 0.0309)):
        kw = {} if scale == 1.0 else dict(level=round(LEVELS[name] * scale, 5))
        s.clip(name, typ, SNARE, beat, dur * BPM / 60, **kw)


def hat(beat):
    s.clip("studio_hat", "tones", HAT, beat, 0.09 * BPM / 60)
    s.clip("studio_hat_air", "noise", HAT, beat, 0.07 * BPM / 60)


def crash(beat):
    s.clip("studio_crash", "tones", CYM, beat, 2.6667 * BPM / 60)
    s.clip("studio_crash_splash", "noise", CYM, beat, 1.6 * BPM / 60)


def ride(beat):
    s.clip("studio_ride", "tones", CYM, beat, 1.6 * BPM / 60)
    s.clip("studio_ride_tick", "noise", CYM, beat, 0.03 * BPM / 60)


def tom(beat, pitch, scale=1.0):
    kw = {} if scale == 1.0 else dict(level=round(LEVELS["studio_tom"] * scale, 5))
    s.clip("studio_tom", "tones", TOM, beat, 0.7 * BPM / 60, pitch=pitch, **kw)
    s.clip("studio_tom_stick", "noise", TOM, beat, 0.04 * BPM / 60)


def lead(beat, beats, pitch, **kw):
    s.clip("lead_guitar", "pluck", LEAD, beat, beats, pitch=pitch, **kw)


# a held lead note bent down a half step: the phrygian gesture (G -> F#)
def lead_sigh(beat, beats, pitch, level=0.06):
    s.clip("lead_sigh", "pluck", LEAD, beat, beats, pitch=pitch, feedback=0.55, release=0.4, level=level,
           damp=0.2, sustain=1.0, pick=0.8, pick_pos=0.12, drive=0.34, reverb=0.5, curves=[
               curve("pitch", -1, [(0, 0), (0.45, 0), (0.6, 1), (1, 1)]),                     # G bends down to F#
               curve("pitch", 0.25, [(0, 0), (0.25, 1), (0.5, 0), (0.75, -1), (1, 0)], len=1 / 5.5, loop=True,
                     shape="smooth")])


def door(bar):
    """the bII -> i slam: G5 on beat 1, F#5 on beat 3, choir and lead with it"""
    b = at(bar)
    slam(b, G1, 2.1); slam(b + 2, F1, 2.4)
    bass(b, G1, 2); bass(b + 2, F1, 2)
    kick(b); crash(b); kick(b + 2); crash(b + 2); snare(b + 2)
    choir(b, 2.2, 10, "major", 0.45); choir(b + 2, 2.6, 9, "minor", 0.45)


# ---------------------------------------------------------------- pivot (bar 0)
door(0)
lead_sigh(at(0), 4.2, 22)                           # G4 sung over the slams, sinking to F#4

# ---------------------------------------------------------------- riff (bars 1-8)
# one bar: groups of 3+3+3+3+4 sixteenths; each group an open accent chord then F#1 chugs
GROUPS = [0, 3, 6, 9, 12]
# accent roots per bar, following the re-harmonised theme: F#m, G, F#m, D, F#m, G, F#m, G->F#
ROOTS = [F1, G1, F1, D2, F1, G1, F1, G1]
for i, root in enumerate(ROOTS):
    bar = 1 + i
    for g, six in enumerate(GROUPS):
        b = at(bar, six)
        size = 4 if six == 12 else 3
        acc = root if g != 2 else (G1 if root == F1 else root)      # the 3rd group of an F# bar leans on G
        if i == 7 and six == 12:
            acc = F1                                                # last group: the G finally falls to F#
        s.note("heavy_gtr", HEAVY, b, 0.55, pitch=acc, interval=7, level=0.85, release=0.04)
        s.note("heavy_gtr", HEAVY, b + 0.008 * BPM / 60, 0.55, pitch=acc + 12, level=0.62, release=0.04)
        for k in range(1, size):
            chug(b + k / 4, F1, 1, 0.75)
        kick(b, short=True)
        bass(b, acc, size / 4 - 0.02)
    snare(at(bar, 8))
    for e in range(8):
        hat(at(bar, e * 2))
    if i in (0, 4):
        crash(at(bar))
    choir(at(bar), 4.2, {F1: 9, G1: 10, D2: 5}[root] if i != 7 else 10, "minor" if root == F1 else "major", 0.3)

# the theme on the lead, slow, an octave above wip's opening: (D F#)(E D)(A C#)(F# A)
THEME = [(17, 21), (19, 17), (12, 16), (9, 12)]
THEME2 = [(17, 21), (19, 17), (24, 28), (22, 21)]   # 2nd time: up to A-C#, then G -> F# (the sigh, written out)
for rep, theme in enumerate((THEME, THEME2)):
    for j, (n1, n2) in enumerate(theme):
        bar = 1 + rep * 4 + j
        lead(at(bar), 2.0, n1 + 12, level=0.095)
        lead(at(bar, 8), 2.2 if not (rep and j == 3) else 3.5, n2 + 12, level=0.095, legato=0.7 if rep and j == 3 else 0)

# ---------------------------------------------------------------- blast (bars 9-16)
TREM = [5, 9, 7, 5, 0, 4, -3, 0,                    # D F# E D A C# F# A: the opening theme as a tremolo riff
        5, 9, 10, 9, 7, 5, 4, -2]                   # 2nd: D F# G F# E D C#, G (falls to F# at the cadence)
BLAST_CHORDS = [(9, "minor"), (10, "major"), (9, "minor"), (5, "major"),
                (5, "major"), (9, "minor"), (10, "major"), (10, "major")]
BLAST_BASS = [F1 + 12, G1 + 12, F1 + 12, D2, D2, F1 + 12, G1 + 12, G1 + 12]
for i in range(8):
    bar = 9 + i
    for half in range(2):
        trem(at(bar, half * 8), TREM[i * 2 + half], 8, 0.7)
    for six in range(16):
        kick(at(bar, six), level=0.3 if six % 2 else 0.4, short=True)
        if six % 2 == 1:
            snare(at(bar, six), 0.55)
    for e in range(8):
        ride(at(bar, e * 2))
    if i % 2 == 0:
        crash(at(bar))
    root, kind = BLAST_CHORDS[i]
    choir(at(bar), 4.3, root + 12, kind, 0.36)        # an octave up: it has to sing over the wall
    choir(at(bar), 4.3, root, kind, 0.25)
    for q in range(4):
        bass(at(bar, q * 4), BLAST_BASS[i], 0.98)

def copy_bars(src_bar, bars, dst_bar, tracks):
    """copy wip's own clips on these tracks, note for note, from its bar src_bar (counted from 0) to the new
    movement's bar dst_bar"""
    for l in orig:
        p = l.split()
        if p and p[0] == "clip" and int(p[3]) in tracks:
            st = float(p[4])
            if src_bar * bar_s - 1e-6 <= st < (src_bar + bars) * bar_s - 1e-6:
                s.clips.append((st + (B0 + dst_bar - src_bar) * bar_s, float(p[5]), p[1], int(p[2]), int(p[3]),
                                int(p[6]), dict(kv.split("=", 1) for kv in p[7:])))


# bars 13-16 of the blast: wip's own fast lead (its bars 41-44) comes back, note for note
copy_bars(41, 4, 13, [LEAD])

# a tom fill into the cadence (last two beats of the blast)
for k, p in enumerate([9, 9, 6, 6, 3, 3, 0, 0]):
    tom(at(16, 8 + k), p)

# ---------------------------------------------------------------- cadence (bars 17-18)
door(17)
lead_sigh(at(17), 6.0, 34, level=0.055)            # G5 -> F#5, high, left to ring into the silence
slam(at(18), F1, 3.5, 0.9)
bass(at(18), F1, 3.5)
kick(at(18)); crash(at(18))
choir(at(18), 4.5, 9, "minor", 0.35)

# ---------------------------------------------------------------- acoustic (bars 19-26)
# true F# phrygian now: the G is the colour, not hidden. Fingerpicked eighths, bass note held
VOICINGS = {
    "F#m": [-3, 4, 9, 12, 16],
    "G":   [-2, 5, 10, 14, 17],
    "Em":  [-5, 2, 7, 10, 14],
    "D":   [-7, 0, 5, 9, 12],
}
PROG = ["F#m", "G", "F#m", "G", "Em", "D", "G", "F#m"]
PATTERN = [0, 2, 3, 4, 3, 2, 1, 2]                   # thumb, then up the strings and back
for i, ch in enumerate(PROG):
    bar = 19 + i
    v = VOICINGS[ch]
    last = i == len(PROG) - 1
    for e, idx in enumerate(PATTERN if not last else [0, 1, 2, 3, 4]):
        ring = 4.0 if idx == 0 else 1.6
        if last:
            ring = 4.6 - e * 0.15                     # the last chord rolled, ringing into the reprise
        lv = 0.27 if idx == 0 else 0.19 + 0.03 * (e % 2 == 0)
        s.note("nylon", NYLON, at(bar, e * 2 if not last else e * 0.5), ring, pitch=v[idx], level=lv)
    root = {"F#m": 9, "G": 10, "Em": 7, "D": 5}[ch]
    choir(at(bar), 4.5, root, "minor" if ch in ("F#m", "Em") else "major", 0.16)

# the ocarina (wip's opening voice) sings the opening theme again, slower, over the new harmony
MELODY = [(19, 0, 8, 17), (19, 8, 8, 21),           # D4 over F#m (the b6: sad), F#4
          (20, 0, 8, 19), (20, 8, 8, 17),           # E4 D4 over G
          (21, 0, 8, 12), (21, 8, 8, 16),           # A3 C#4 over F#m
          (22, 0, 12, 21), (22, 12, 4, 19),         # F#4 over G (maj7), E4
          (23, 0, 8, 14), (23, 8, 8, 10),           # B3 G3 over Em
          (24, 0, 8, 12), (24, 8, 8, 9),            # A3 F#3 over D
          (25, 0, 16, 10),                          # G3 over G, held...
          (26, 0, 22, 9)]                           # ...and down to F#3: the third and gentlest G -> F#
for bar, six, n, p in MELODY:
    s.clip("ocarina", "arc", OCA, at(bar, six), n / 4 + 0.3, pitch=p, level=0.32)


# ================================================================ movement III: the reprise (bars 27-50)
# the climb out: the ocarina's last F# goes up to G, then A (the sigh reversed). G -> A is bVII -> I in A major, the
# heroic cadence; then the opening theme comes home in its own key (D - E - A - F#m, IV - V - I - vi of A) with the
# full band, then wip's fast lead and the theme at the same time, then the finale: B minor, A, G, F# MAJOR (a falling
# bass B A G F#, the Andalusian cadence). The song's home note F# finally gets its major chord, and its last new note
# is A#, a note the song has never played.
ARIA, ORCH = 8, CHOIR
TREBLE = "luminal/luminal_synth_vocal_treble_00004.ogg"   # recorded on C4: choir pitch -2.94 is A3


def aria(beat, beats, pitch, level=0.25):
    """a soprano line on an arc voice (the_coil_forgets' coil voice, more vibrato)"""
    long = beats >= 1.5
    s.clip("aria", "arc", ARIA, beat, beats + 0.4, level=level, attack=0.25 if long else 0.1,
           release=min(0.9, (beats + 0.4) * s.spb * 0.45), pitch=pitch, ring=0.95, formant=12, burst=14,
           jitter=0.02, flicker=0.08, snap=0.1, color=0.3, reverb=0.6, echo=0.15,
           **({"lfo_rate": 5.4, "lfo>pitch": 0.14} if long else {"lfo_rate": 5.4, "lfo>pitch": 0.05}))


def vox(beat, beats, root, kind, level=0.42):
    """the sampled choir: root as semitones from A2, voiced around A3-F#4"""
    s.clip("choir_vox", "choir", ORCH, beat - 0.3, beats + 0.3, level=level, attack=0.6, release=0.9,
           pitch=round(root - 14.94, 2), chord=CHORD[kind], file=TREBLE, start=0.2, speed=0.3, voices=8,
           gather=1.0, drift=0.4, wander=2, scatter=0.4, reverb=0.65, cutoff=0.75)


def strings(beat, beats, root, kind, level=0.24):
    s.clip("strings", "cloud", ORCH, beat - 0.3, beats + 0.3, level=level, attack=0.7, release=0.8, pitch=root,
           voices=10, gather=1.0, drift=0.1, timbre=0.6, chord=CHORD[kind], sub=0.0, cutoff=0.5, reverb=0.55)


def lead_hold(beat, beats, pitch, level=0.07):
    """a held lead note kept alive by amp feedback, with vibrato"""
    s.clip("lead_hold", "pluck", LEAD, beat, beats, pitch=pitch, feedback=0.55, release=0.6, level=level, damp=0.2,
           sustain=1.0, pick=0.8, pick_pos=0.12, drive=0.34, reverb=0.5, curves=[
               curve("pitch", 0.3, [(0, 0), (0.25, 1), (0.5, 0), (0.75, -1), (1, 0)], len=1 / 5.5, loop=True,
                     shape="smooth")])


def bell(beat, pitch, level=0.27):
    s.clip("tubular_bell", "tones", NYLON, beat, 6, pitch=pitch, level=level)


#                 root (A2 = 0), kind, heavy guitar root, nylon voicing
HARM = {"D":   (5, "major", D2, [-7, 0, 5, 9, 12]),
        "E":   (7, "major", E2, [-5, 2, 7, 11, 14]),
        "A":   (0, "major", A1, [0, 7, 12, 16, 19]),
        "F#m": (9, "minor", F1, [-3, 4, 9, 12, 16]),
        "G":   (10, "major", G1, [-2, 5, 10, 14, 17]),
        "Bm":  (2, "minor", B1, [2, 9, 14, 17, 21]),
        "F#":  (9, "major", F1, [-3, 4, 9, 13, 16])}


def band_chord(bar, name, style, level=1.0):
    """one bar of the full band on a chord: bass, heavy guitar, choir, strings"""
    root, kind, groot, _ = HARM[name]
    b = at(bar)
    if style == "drive":                               # eighth-note power chords, ringing a little
        for e in range(8):
            slam(b + e / 2, groot, 0.55, (0.85 if e == 0 else 0.68) * level)
            bass(b + e / 2, groot, 0.48)
    elif style == "ring":                              # half notes left to ring
        for h in range(2):
            slam(b + 2 * h, groot, 2.1, 0.8 * level)
        for e in range(8):
            bass(b + e / 2, groot, 0.48, 0.9)
    vox(b, 4.2, root + (12 if root < 9 else 0), kind, 0.55 * level)
    strings(b, 4.2, root, kind, 0.3 * level)


# ---------------------------------------------------------------- the turn (bars 27-28)
for i, name in enumerate(["G", "A"]):
    bar = 27 + i
    v = HARM[name][3]
    for e, idx in enumerate(PATTERN):
        s.note("nylon", NYLON, at(bar, e * 2), 4.0 if idx == 0 else 1.6, pitch=v[idx],
               level=0.27 if idx == 0 else 0.19 + 0.03 * (e % 2 == 0))
    root, kind = HARM[name][:2]
    strings(at(bar), 4.2, root, kind, 0.1 + 0.08 * i)  # swelling in
    vox(at(bar), 4.2, root + (12 if root < 9 else 0), kind, 0.18 + 0.12 * i)
aria(at(27), 3.6, 22, 0.16)                            # G4 ...
aria(at(28), 3.8, 24, 0.19)                           # ... rising to A4: the sigh goes up this time
bass(at(28), A1, 4)
for k in range(16):                                   # snare roll and low toms, a crescendo into the band
    snare(at(28, k), 0.25 + 0.6 * k / 15)
    if k % 2 == 0:
        tom(at(28, k), -6 + k // 4, 0.25 + 0.4 * k / 15)

# ---------------------------------------------------------------- reprise A (bars 29-36): the theme comes home
PROG3 = ["D", "E", "A", "F#m"] * 2
copy_bars(41, 8, 29, [KICK, SNARE, HAT, CYM, TOM])     # wip's own groove (its bars 41-48)
for i, name in enumerate(PROG3):
    band_chord(29 + i, name, "drive")
crash(at(29)); crash(at(33))
THEME3 = [(17, 21), (19, 17), (12, 16), (9, 12)]
THEME3B = [(17, 21), (19, 17), (24, 28), (26, 24)]     # 2nd time up to A - C#, then B - A
for rep_, theme in enumerate((THEME3, THEME3B)):
    for j, (n1, n2) in enumerate(theme):
        bar = 29 + rep_ * 4 + j
        lead(at(bar), 2.0, n1 + 12, level=0.095)
        lead(at(bar, 8), 2.2, n2 + 12, level=0.095)

# ---------------------------------------------------------------- reprise B (bars 37-44): both themes at once
# wip's fast lead (its bars 37-44, untouched) on the guitar; the opening theme sung over it in long notes
copy_bars(37, 8, 37, [LEAD])
copy_bars(49, 8, 37, [KICK, SNARE, HAT, CYM, TOM])     # wip's groove from its bars 49-56
for i, name in enumerate(PROG3):
    band_chord(37 + i, name, "ring", 0.9)
crash(at(37)); crash(at(41))
for rep_, theme in enumerate((THEME3, THEME3B)):
    for j, (n1, n2) in enumerate(theme):
        bar = 37 + rep_ * 4 + j
        aria(at(bar), 2.0, n1 + 12)
        aria(at(bar, 8), 2.0, n2 + 12)

# ---------------------------------------------------------------- finale (bars 45-50): Bm - A - G - F#
for i, name in enumerate(["Bm", "A", "G"]):
    bar = 45 + i
    root, kind, groot, _ = HARM[name]
    b = at(bar)
    slam(b, groot, 2.1, 0.88); slam(b + 2, groot, 2.1, 0.8)
    for e in range(8):
        bass(b + e / 2, groot, 0.48, 0.95)
    vox(b, 4.2, root + (12 if root < 9 else 0), kind, 0.48)
    strings(b, 4.2, root, kind, 0.28)
    kick(b); kick(b + 2); snare(b + 2); crash(b)
    for e in range(8):
        hat(b + e / 2)
for k, p in enumerate([9, 9, 6, 6, 3, 3, 0, 0]):       # tom fill into the last chord
    tom(at(47, 8 + k), p, 0.7)
# the soprano falls in thirds over the falling bass: D5 C#5 B4, then B -> A# (a half step, the sigh's last form)
for i, p in enumerate([29, 28, 26]):
    aria(at(45 + i), 3.8, p, 0.3)
aria(at(48), 11.0, 25, 0.27)                           # A#4: the major third of F#, the song's last new note
lead_hold(at(45), 19.0, 33)                           # a high F#5 held over all four chords
# the last chord: F# major, everything rings
b = at(48)
slam(b, F1, 9.0, 0.95)
bass(b, F1, 8.0, 1.0)
kick(b); crash(b)
vox(b, 11.0, 9, "major", 0.5)
vox(b, 11.0, 21, "major", 0.32)
strings(b, 11.0, 9, "major", 0.3)
bell(b, 21); bell(b, 9, 0.2)
for k, n in enumerate([-3, 4, 9, 13, 16, 21]):        # the nylon rolls F# major one last time
    s.note("nylon", NYLON, b + 0.75 + k * 0.08, 8.0 - k * 0.1, pitch=n, level=0.22)

# ---------------------------------------------------------------- merge into wip
buf = io.StringIO()
s.write(buf)
new = buf.getvalue().splitlines()
orig_insts = {(l.split()[1], l.split()[2]) for l in orig if l.startswith("inst ")}
bank = {l.split()[1]: l for l in open(BANK).read().splitlines() if l.startswith("inst ")}

head, tracks, amps, guitars, rest_cfg, insts, clips = [], [], [], [], [], [], []
for l in orig:
    k = l.split()[0] if l.strip() else ""
    {"track": tracks, "amp": amps, "guitar": guitars, "inst": insts, "clip": clips}.get(k, head if k in ("#", "loop", "root", "tempo")
                                                                    else rest_cfg).append(l)
names = {0: "lead", 1: "ocarina", 2: "kick", 3: "snare", 4: "hats", 5: "cymbals", 6: "toms", 7: "bass", 8: "aria",
         9: "heavy", 10: "choir+strings", 11: "nylon+bell"}
tracks = [l + f" name={names[int(l.split()[1])]}" if int(l.split()[1]) in names and "name=" not in l else l
          for l in tracks]
amps += [l for l in new if l.startswith("amp ")]
for name in BANK_INSTS:
    if not any(n == name for n, _ in orig_insts):
        insts.append(bank[name])
for l in new:
    if l.startswith("inst ") and (l.split()[1], l.split()[2]) not in orig_insts:
        insts.append(l)
clips += [l for l in new if l.startswith("clip ")]
clips.sort(key=lambda l: (float(l.split()[4]), int(l.split()[3])))
head.insert(1, f"# wip.sfx + movements II and III from bar {B0 + 1}, by tools/music/wip_song.py (edit wip.sfx and "
               "re-run it; hand edits to this file are lost on a re-run)")
print("\n".join(head + rest_cfg + tracks + amps + guitars + insts + clips))
sys.stderr.write(f"movement II from bar {B0} (lab bar {B0 + 1}), III from lab bar {B0 + 28}, {len(clips)} clips total\n")
