"""Bubby's prog song (2026-12-18): projects/struggle/wip.sfx (movement I) with movements II and III appended after its outro.

    python3 tools/music/wip_song.py > projects/struggle/wip_song.sfx

Reads projects/struggle/wip.sfx as it is (every line kept), so editing wip and re-running carries the edits over; hand edits to
wip_song.sfx are lost on a re-run. Every voice is an instrument and its notes override only pitch (and chord), so the
lab's instrument edits reach every note; drum hits keep their velocities.
  --aria vowel|arc    the soprano: vowel (default), an "ah" built from a buzz and three fixed formant band-passes
                      (900 / 1300 / 2900 Hz); arc, the coil voice of the first draft
  --blast dark|bright the blast's second half (lab bars 83-86): dark (default), the tremolo theme carries on and the
                      lead sits out; bright, open chords on D - E - A - F#m under the blast with wip's fast lead on top
The new music starts on the bar after wip's last note and keeps its 132 BPM grid and
its instruments. Tracks (lab numbering): 1 lead, 2 ocarina, 3-7 wip's drums (kick, snare, hats, pedal hat + cymbals,
toms), 8 bass (through wip's track-8 amp), 9 aria, 10 heavy rhythm guitar, 11 choir + strings, 12 nylon + bell.

The idea: wip is written in F# phrygian but almost never plays its G, so the ear hears D major / F# minor (D-E-A-F#m in
the opening is IV-V-I-vi of A: that's the hope). Movement II is the same scale with the G put back on top of an F#
pedal, the phrygian half step G -> F# as its signature gesture, and wip's own themes carried through it:

  pivot     1 bar   G5 slam, F#5 slam: the bII -> i "door" (the tail's lick ends on D, expecting the bright chord)
  riff      8 bars  half time; F#1 chugs grouped 3+3+3+3+4 against 4/4, chords on the group accents; the opening theme
                    (D F# | E D | A C# | F# A) on the lead, re-harmonised F#m - G - F#m - D (then G -> F# the 2nd time)
  blast     8 bars  blast beat; the opening theme as a tremolo riff, choir chords (--blast bright: bars 5-8 turn to
                    wip's fast lead's own chords, D - E - A - F#m, ringing, with the lead back over them)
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
SRC = os.path.join(ROOT, "projects", "struggle", "wip.sfx")
BANK = os.path.join(ROOT, "instrument-bank.sfx")
BPM = 132

orig = open(SRC).read().splitlines()
bar_s = 4 * 60 / BPM
end_s = max(float(l.split()[4]) + float(l.split()[5]) for l in orig if l.startswith("clip "))
B0 = math.ceil(end_s / bar_s - 1e-3)            # first bar of the new movement (69 for wip as of 2026-12-18)
def opt(name, default):
    return sys.argv[sys.argv.index(name) + 1] if name in sys.argv else default


ARIA_PATCH = opt("--aria", "vowel")              # vowel | arc
BLAST_B = opt("--blast", "dark")               # bright | dark: the blast's second half (lab bars 83-86)

s = Song("wip song", bpm=BPM, seed=1869, comment="movements II and III")
LEAD, OCA, KICK, SNARE, HAT, CYM, TOM, BASS, ARIA, HEAVY, CHOIR, NYLON = range(12)
OCT = 0.008 * BPM / 60                          # the octave string a hair behind the chord


def at(bar, six=0.0):
    """beat of a bar (counted from the new movement's start) and a sixteenth within it"""
    return (B0 + bar) * 4 + six / 4


# ---------------------------------------------------------------- instruments (every voice here is one)
GTR = dict(damp=0.3, sustain=0.97, pick=0.9, pick_pos=0.13, attack=0.002)
MUTE = dict(damp=0.4, sustain=0.9, palm_mute=0.75, pick=0.6, pick_pos=0.13, attack=0.002, release=0.02)
s.inst("heavy_gtr", "pluck", interval=7, release=0.06, level=0.85, **GTR)        # open power chord: root + fifth
s.inst("heavy_gtr8", "pluck", release=0.06, level=0.64, **GTR)                   # ... and its octave string
s.inst("heavy_chug", "pluck", interval=7, level=0.75, **MUTE)                     # palm-muted
s.inst("heavy_chug8", "pluck", level=0.56, **MUTE)
s.inst("heavy_trem", "pluck", interval=12, release=0.03, level=0.66, **dict(GTR, damp=0.35))   # tremolo: note + octave
s.inst("bass_gtr", "pluck", damp=0.5, sustain=0.95, pick=0.7, pick_pos=0.15, cutoff=0.55, release=0.05, level=0.744,
       attack=0.002)
s.inst("nylon", "pluck", damp=0.45, sustain=0.965, pick=0.5, pick_pos=0.2, cutoff=0.8, reverb=0.4, release=0.3,
       level=0.21, attack=0.002)
VIBRATO = curve("pitch", 0.3, [(0, 0), (0.25, 1), (0.5, 0), (0.75, -1), (1, 0)], len=1 / 5.5, loop=True, shape="smooth")
SING = dict(feedback=0.55, release=0.6, damp=0.2, sustain=1.0, pick=0.8, pick_pos=0.12, drive=0.34, reverb=0.5)
s.inst("lead_sing", "pluck", level=0.1, curves=[VIBRATO], **SING)               # slow melody: held by amp feedback
s.inst("lead_sigh", "pluck", level=0.1, curves=[                                # held, then bent down a half step
    curve("pitch", -1, [(0, 0), (0.45, 0), (0.6, 1), (1, 1)]), VIBRATO], **SING)
BANK_LINES = {l.split()[1]: l.split() for l in open(BANK).read().splitlines() if l.startswith("inst ")}
TYPE_NAMES = ["cloud", "tones", "noise", "sparkle", "pluck", "sample", "choir", "partials", "arc"]


def bank_inst(src, name, **over):
    """an instrument from the bank under its own name, some params changed"""
    t = BANK_LINES[src]
    kw = {k: float(v) for k, v in (x.split("=", 1) for x in t[3:]) if k not in ("keyed", "len")}
    kw.update(over)
    s.inst(name, TYPE_NAMES[int(t[2])], **kw)


bank_inst("choir_ooh", "ooh", level=0.33)                                         # movement II's choir
bank_inst("choir_ooh", "ooh_soft", level=0.16)                                    # ... under the nylon
# a sung vowel ("ah"): a flat harmonic buzz through fixed band-passes, one layer per formant, summed (each layer's
# two filters sit on the same band: one alone is too broad to stand out from the buzz). Formants stay put whatever
# the note, which is what makes it a vowel; the 2.9 kHz one is the singer's ring that carries an opera voice over a band
U = lambda hz: round(math.log(hz / 40) / math.log(250), 4)       # cutoff slider (40 Hz .. 10 kHz) for a frequency
BUZZ = dict(bank=1, tilt=0, harmonics=24, timbre=2, interval=0, filter=1, filter_2=2)


def formant_layers(name, typ, formants, **kw):
    """one instrument per formant: [(Hz, level)]"""
    for i, (hz, lv) in enumerate(formants):
        s.inst(f"{name}_f{i + 1}", typ, cutoff=U(hz), resonance=0.5, cutoff_2=U(hz), res_2=0.5, level=lv, **kw)


ARIA_AH = [(900, 0.158), (1300, 0.095), (2900, 0.063)]                 # soprano "ah"
CHOIR_AH = [(700, 0.1), (1100, 0.07)]                            # a mixed choir's "ah"
if ARIA_PATCH == "vowel":
    formant_layers("aria", "tones", ARIA_AH, attack=0.15, release=0.5, reverb=0.6, lfo_rate=5.4,
                   **{"lfo>pitch": 0.35}, **BUZZ)
else:                                           # the coil voice from the_coil_forgets
    s.inst("aria", "arc", level=0.25, attack=0.2, release=0.5, ring=0.95, formant=12, burst=14, jitter=0.02,
           flicker=0.08, snap=0.1, color=0.3, reverb=0.6, echo=0.15, lfo_rate=5.4, **{"lfo>pitch": 0.14})
s.inst("strings", "cloud", level=0.28, attack=0.7, release=0.8, voices=10, gather=1.0, drift=0.1, timbre=0.6, sub=0.0,
       cutoff=0.5, reverb=0.55)
formant_layers("choir_ah", "cloud", CHOIR_AH, attack=0.6, release=0.9, voices=8, drift=0.15, timbre=1.0, chord=2,
               reverb=0.65, filter=1, filter_2=2)
s.amp(HEAVY, gain=0.62, tight=0.5, boost=0.7, bass=0, mid=-1, treble=0, presence=0.2, cab=1, gate=0.45, level=1,
      double=0.85)                              # mids scooped deep: that's where the lead sings
BANK_INSTS = ["studio_crash", "studio_crash_splash", "studio_ride", "studio_ride_tick", "tubular_bell"]
# the new tracks' faders (after the amp where there is one: on the heavy guitar the fader is its volume, its notes'
# levels are how hard they hit the amp). Set so the lead's melody sits above the band in its range, as in movement I
FADERS = {BASS: 0.8, ARIA: 0.55 if ARIA_PATCH == "vowel" else 0.8, HEAVY: 0.6, CHOIR: 0.8, NYLON: 1.0}

# pitches: semitones from A2
F1, G1, A1, B1, Cs2, D2, E2 = -15, -14, -12, -10, -8, -7, -5
CHORD = dict(minor=5, major=2, power=1, unison=3)


def chug(beat, root=F1, sixteenths=1):
    """palm-muted power chord (root + fifth, octave a hair late, as guitar_demo)"""
    b = sixteenths / 4 + 0.05
    s.note("heavy_chug", HEAVY, beat, b, pitch=root)
    s.note("heavy_chug8", HEAVY, beat + OCT, b, pitch=root + 12)


def slam(beat, root, beats):
    """open, ringing power chord"""
    s.note("heavy_gtr", HEAVY, beat, beats, pitch=root)
    s.note("heavy_gtr8", HEAVY, beat + OCT, beats, pitch=root + 12)


def trem(beat, pitch, sixteenths):
    """tremolo picking: every sixteenth picked, the note and its octave"""
    for i in range(sixteenths):
        s.note("heavy_trem", HEAVY, beat + i / 4, 0.3, pitch=pitch)


def bass(beat, pitch, beats):
    s.note("bass_gtr", BASS, beat, beats, pitch=pitch)


def choir(beat, beats, root, kind, soft=False):
    s.note("ooh_soft" if soft else "ooh", CHOIR, beat, beats, pitch=root, chord=CHORD[kind])


# drums: wip's own kit (instrument names from its inst lines), hits as wip writes them; velocities as levels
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


def lead(beat, beats, pitch):
    s.note("lead_sing", LEAD, beat, beats, pitch=pitch)


def lead_sigh(beat, beats, pitch):
    s.note("lead_sigh", LEAD, beat, beats, pitch=pitch)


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


def door(bar):
    """the bII -> i slam: G5 on beat 1, F#5 on beat 3, choir and lead with it"""
    b = at(bar)
    slam(b, G1, 2.1); slam(b + 2, F1, 2.4)
    bass(b, G1, 2); bass(b + 2, F1, 2)
    kick(b); crash(b); kick(b + 2); crash(b + 2); snare(b + 2)
    choir(b, 2.2, 10, "major"); choir(b + 2, 2.6, 9, "minor")


#                 root (A2 = 0), kind, heavy guitar root, nylon voicing
HARM = {"D":   (5, "major", D2, [-7, 0, 5, 9, 12]),
        "E":   (7, "major", E2, [-5, 2, 7, 11, 14]),
        "A":   (0, "major", A1, [0, 7, 12, 16, 19]),
        "F#m": (9, "minor", F1, [-3, 4, 9, 12, 16]),
        "G":   (10, "major", G1, [-2, 5, 10, 14, 17]),
        "Bm":  (2, "minor", B1, [2, 9, 14, 17, 21]),
        "F#":  (9, "major", F1, [-3, 4, 9, 13, 16])}


# ================================================================ movement II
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
        slam(b, acc, 0.55)
        for k in range(1, size):
            chug(b + k / 4, F1, 1)
        kick(b, short=True)
        bass(b, acc, size / 4 - 0.02)
    snare(at(bar, 8))
    for e in range(8):
        hat(at(bar, e * 2))
    if i in (0, 4):
        crash(at(bar))
    choir(at(bar), 4.2, {F1: 9, G1: 10, D2: 5}[root] if i != 7 else 10, "minor" if root == F1 else "major")

# the theme on the lead, slow, an octave above wip's opening: (D F#)(E D)(A C#)(F# A)
THEME = [(17, 21), (19, 17), (12, 16), (9, 12)]
THEME2 = [(17, 21), (19, 17), (24, 28), (22, 21)]   # 2nd time: up to A-C#, then G -> F#
for rep, theme in enumerate((THEME, THEME2)):
    for j, (n1, n2) in enumerate(theme):
        bar = 1 + rep * 4 + j
        lead(at(bar), 2.0, n1 + 12)
        lead(at(bar, 8), 2.2 if not (rep and j == 3) else 3.5, n2 + 12)

# ---------------------------------------------------------------- blast (bars 9-16)
TREM = [5, 9, 7, 5, 0, 4, -3, 0,                    # D F# E D A C# F# A: the opening theme as a tremolo riff
        5, 9, 10, 9, 7, 5, 4, -2]                   # 2nd: D F# G F# E D C#, G (falls to F# at the cadence)
BLAST_CHORDS = [(9, "minor"), (10, "major"), (9, "minor"), (5, "major"),
                (5, "major"), (9, "minor"), (10, "major"), (10, "major")]
BLAST_BASS = [F1 + 12, G1 + 12, F1 + 12, D2, D2, F1 + 12, G1 + 12, G1 + 12]
BRIGHT = ["D", "E", "A", "F#m"]                     # bright: wip's fast lead's own chords (as in reprise B)
for i in range(8):
    bar = 9 + i
    bright = BLAST_B == "bright" and i >= 4
    for half in range(2):
        if bright:                                  # open chords ringing over the blast (the blackgaze move)
            slam(at(bar, half * 8), HARM[BRIGHT[i - 4]][2], 2.1)
        else:
            trem(at(bar, half * 8), TREM[i * 2 + half], 8)
    for six in range(16):
        kick(at(bar, six), level=0.3 if six % 2 else 0.4, short=True)
        if six % 2 == 1:
            snare(at(bar, six), 0.55)
    for e in range(8):
        ride(at(bar, e * 2))
    if i % 2 == 0:
        crash(at(bar))
    root, kind = HARM[BRIGHT[i - 4]][:2] if bright else BLAST_CHORDS[i]
    choir(at(bar), 4.3, root + 12, kind)            # an octave up: it has to sing over the wall
    choir(at(bar), 4.3, root, kind)
    for q in range(4):
        bass(at(bar, q * 4), HARM[BRIGHT[i - 4]][2] + 12 if bright else BLAST_BASS[i], 0.98)

# bars 13-16 of the blast (lab 83-86), bright: wip's own fast lead (its bars 41-44) comes back over its own chords
if BLAST_B == "bright":
    copy_bars(41, 4, 13, [LEAD])

# a tom fill into the cadence (last two beats of the blast)
for k, p in enumerate([9, 9, 6, 6, 3, 3, 0, 0]):
    tom(at(16, 8 + k), p)

# ---------------------------------------------------------------- cadence (bars 17-18)
door(17)
lead_sigh(at(17), 6.0, 34)                          # G5 -> F#5, high, left to ring into the silence
slam(at(18), F1, 3.5)
bass(at(18), F1, 3.5)
kick(at(18)); crash(at(18))
choir(at(18), 4.5, 9, "minor")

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
        s.note("nylon", NYLON, at(bar, e * 2 if not last else e * 0.5), ring, pitch=v[idx])
    root = {"F#m": 9, "G": 10, "Em": 7, "D": 5}[ch]
    choir(at(bar), 4.5, root, "minor" if ch in ("F#m", "Em") else "major", soft=True)

# the ocarina (wip's opening voice, its own instrument) sings the opening theme again, slower, over the new harmony
MELODY = [(19, 0, 8, 17), (19, 8, 8, 21),           # D4 over F#m (the b6: sad), F#4
          (20, 0, 8, 19), (20, 8, 8, 17),           # E4 D4 over G
          (21, 0, 8, 12), (21, 8, 8, 16),           # A3 C#4 over F#m
          (22, 0, 12, 21), (22, 12, 4, 19),         # F#4 over G (maj7), E4
          (23, 0, 8, 14), (23, 8, 8, 10),           # B3 G3 over Em
          (24, 0, 8, 12), (24, 8, 8, 9),            # A3 F#3 over D
          (25, 0, 16, 10),                          # G3 over G, held...
          (26, 0, 22, 9)]                           # ...and down to F#3: the third and gentlest G -> F#
for bar, six, n, p in MELODY:
    s.clip("ocarina", "arc", OCA, at(bar, six), n / 4 + 0.3, pitch=p)

# ================================================================ movement III: the reprise (bars 27-50)
# the climb out: the ocarina's last F# goes up to G, then A (the sigh reversed). G -> A is bVII -> I in A major, the
# heroic cadence; then the opening theme comes home in its own key (D - E - A - F#m, IV - V - I - vi of A) with the
# full band, then wip's fast lead and the theme at the same time, then the finale: B minor, A, G, F# MAJOR (a falling
# bass B A G F#, the Andalusian cadence). The song's home note F# finally gets its major chord, and its last new note
# is A#, a note the song has never played.


def aria(beat, beats, pitch):
    for name in ([f"aria_f{i + 1}" for i in range(len(ARIA_AH))] if ARIA_PATCH == "vowel" else ["aria"]):
        s.note(name, ARIA, beat, beats + 0.4, pitch=pitch)


def vox(beat, beats, root, kind):
    """the choir singing "ah": root as semitones from A2, voiced around A3-F#4"""
    for i in range(len(CHOIR_AH)):
        s.note(f"choir_ah_f{i + 1}", CHOIR, beat - 0.3, beats + 0.3, pitch=root, chord=CHORD[kind])


def strings(beat, beats, root, kind):
    s.note("strings", CHOIR, beat - 0.3, beats + 0.3, pitch=root, chord=CHORD[kind])


def bell(beat, pitch):
    s.clip("tubular_bell", "tones", NYLON, beat, 6, pitch=pitch)


def pads(bar, name, beats=4.2):
    root, kind = HARM[name][:2]
    vox(at(bar), beats, root + (12 if root < 9 else 0), kind)
    strings(at(bar), beats, root, kind)


def band_chord(bar, name, style):
    """one bar of the full band on a chord: bass, heavy guitar, choir, strings"""
    groot = HARM[name][2]
    b = at(bar)
    if style == "drive":                               # eighth-note power chords, ringing a little
        for e in range(8):
            slam(b + e / 2, groot, 0.55)
            bass(b + e / 2, groot, 0.48)
    elif style == "ring":                              # half notes left to ring
        for h in range(2):
            slam(b + 2 * h, groot, 2.1)
        for e in range(8):
            bass(b + e / 2, groot, 0.48)
    pads(bar, name)


# ---------------------------------------------------------------- the turn (bars 27-28)
for i, name in enumerate(["G", "A"]):
    bar = 27 + i
    v = HARM[name][3]
    for e, idx in enumerate(PATTERN):
        s.note("nylon", NYLON, at(bar, e * 2), 4.0 if idx == 0 else 1.6, pitch=v[idx])
    pads(bar, name)
aria(at(27), 3.6, 22)                                 # G4 ...
aria(at(28), 3.8, 24)                                 # ... rising to A4: the sigh goes up this time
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
        lead(at(bar), 2.0, n1 + 12)
        lead(at(bar, 8), 2.2, n2 + 12)

# ---------------------------------------------------------------- reprise B (bars 37-44): both themes at once
# wip's fast lead (its bars 37-44, untouched) on the guitar; the opening theme sung over it in long notes
copy_bars(37, 8, 37, [LEAD])
copy_bars(49, 8, 37, [KICK, SNARE, HAT, CYM, TOM])     # wip's groove from its bars 49-56
for i, name in enumerate(PROG3):
    band_chord(37 + i, name, "ring")
crash(at(37)); crash(at(41))
for rep_, theme in enumerate((THEME3, THEME3B)):
    for j, (n1, n2) in enumerate(theme):
        bar = 37 + rep_ * 4 + j
        aria(at(bar), 2.0, n1 + 12)
        aria(at(bar, 8), 2.0, n2 + 12)

# ---------------------------------------------------------------- finale (bars 45-50): Bm - A - G - F#
for i, name in enumerate(["Bm", "A", "G"]):
    bar = 45 + i
    groot = HARM[name][2]
    b = at(bar)
    slam(b, groot, 2.1); slam(b + 2, groot, 2.1)
    for e in range(8):
        bass(b + e / 2, groot, 0.48)
    pads(bar, name)
    kick(b); kick(b + 2); snare(b + 2); crash(b)
    for e in range(8):
        hat(b + e / 2)
for k, p in enumerate([9, 9, 6, 6, 3, 3, 0, 0]):       # tom fill into the last chord
    tom(at(47, 8 + k), p, 0.7)
# the soprano falls in thirds over the falling bass: D5 C#5 B4, then B -> A# (a half step, the sigh's last form)
for i, p in enumerate([29, 28, 26]):
    aria(at(45 + i), 3.8, p)
aria(at(48), 11.0, 25)                                # A#4: the major third of F#, the song's last new note
lead(at(45), 19.0, 33)                                # a high F#5 held over all four chords
# the last chord: F# major, everything rings
b = at(48)
slam(b, F1, 9.0)
bass(b, F1, 8.0)
kick(b); crash(b)
pads(48, "F#", 11.0)
vox(b, 11.0, 21, "major")
bell(b, 21); bell(b, 9)
for k, n in enumerate([-3, 4, 9, 13, 16, 21]):        # the nylon rolls F# major one last time
    s.note("nylon", NYLON, b + 0.75 + k * 0.08, 8.0 - k * 0.1, pitch=n)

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
def track_line(l):
    t = l.split()
    tr = int(t[1])
    if tr in FADERS:
        t[2] = f"{FADERS[tr]:.3f}"
    l = " ".join(t)
    return l + f" name={names[tr]}" if tr in names and "name=" not in l else l


tracks = [track_line(l) for l in tracks]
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
