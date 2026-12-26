#!/usr/bin/env python3
"""Elbow room (2026-12-22): a fresh start on the song that grew into wip_vi. Its lead melodies over a band that repeats.

    python3 tools/music/elbow_room.py            # writes projects/elbow_room.sfx; won't write over it without --force

F# minor, 112 BPM, sixteenths swung. The rules the band is written to:
  one riff    two bars long, on bass and guitar together. Every section keeps its rhythm; only the notes change
  holes       nothing in the riff lands on the snare (steps 4 and 12), and its last beat is empty
  one talker  the guitar drops out while the lead speaks and answers when it stops
  one change  each section adds or removes one thing
  one fill    at most, every eight bars
The lead phrases are Ferris's, from wip_vi (its bars are named beside them). The lead, nylon, kick, snare and sub are its
instruments, read from projects/struggle/wip_vi.sfx as it is when this runs; the .sfx written here stands alone.
"""
import os, sys
from types import SimpleNamespace
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from sfxsong import Song, TYPES, curve
from layer_kit import LayerKit, KITS
import electro_noir as noir
import synth_guitar as sg

OUT = os.path.join(HERE, "..", "..", "projects", "elbow_room.sfx")
SRC = os.path.join(HERE, "..", "..", "projects", "struggle", "wip_vi.sfx")
BPM, SWING = 112, 0.57           # 0.5 is straight, 0.667 a triplet shuffle
NAMES = ["kick", "snare", "hats", "cymbals", "sub", "bass", "guitar", "lead", "harmony", "nylon", "haze", "slide"]
KICK, SNARE, HATS, CYM, SUB, BASS, GTR, LEAD, HARM, NYLON, HAZE, SLIDE = range(12)
# set by measuring each stem
FADERS = dict(kick=0.95, snare=0.75, hats=1.0, cymbals=0.6, sub=0.18, bass=0.7, guitar=0.62, lead=0.6, harmony=0.35, nylon=0.6, haze=0.7, slide=0.2)
FS1, FS2 = -15, -3               # semitones from A2


def at(bar, step):
    """a step (sixteenths, fractions too) of a bar in beats, swung: each pair's second half starts late"""
    pair, f = divmod(step, 2)
    f = f * SWING if f <= 1 else SWING + (f - 1) * (1 - SWING)
    return bar * 4 + (pair + f) / 2


def borrow(s, names, tracks):
    """instruments of wip_vi, and the amp / comp / eq / guitar of its tracks: tracks {theirs: ours}"""
    kinds = {v: k for k, v in TYPES.items()}
    num = lambda kv: {k: float(v) for k, v in kv}
    for l in open(SRC):
        p = l.split()
        if p and p[0] == "inst" and p[1] in names:
            kw = num(x.split("=", 1) for x in p[3:] if not x.startswith("crv="))
            if kw.get("duck_from"): kw["duck_from"] = KICK + 1
            s.inst(p[1], kinds[int(p[2])], curves=[x[4:] for x in p[3:] if x.startswith("crv=")], **kw)
        elif p and p[0] in ("amp", "comp", "eq", "guitar") and int(p[1]) in tracks:
            for t in tracks[int(p[1])]: getattr(s, p[0])(t, **num(x.split("=", 1) for x in p[2:]))
    missing = set(names) - set(s.insts)
    if missing: raise SystemExit(f"{SRC} has no {missing}")


# ---- the riff: (step, length, semitones from the root, open string or muted). Two bars; the last beat of the second is empty
RIFF = [[(0, 2, 0, 1), (3, 1, 0, 0), (6, 1, 0, 0), (7, 2, 3, 1), (10, 1, 0, 0), (14, 1, 0, 0)],
        [(0, 2, 0, 1), (3, 1, 0, 0), (6, 1, 5, 0), (7, 2, 3, 1), (10, 2, -2, 1)]]
KICKS = [(0, 6, 10), (0, 3, 10)]         # each on a note of the riff

# ---- the lead: (step, length, pitch), steps running on across the bars of a phrase
CALL = [(0, 2, 9), (2, 2, 9), (4, 2, 16), (6, 4, 19), (10, 2, 17), (12, 1, 12), (13, 3, 16),                       # wip_vi 120
        (16, 1.5, 12), (18, 1, 9), (19, 1, 9), (20, 2, 9), (22, 1, 19), (23, 1, 19), (24, 1, 12), (25, 1, 14), (26, 1, 12), (27, 4, 17)]   # 121
ANSWER = [(2, 2, 16), (4, 2, 21), (6, 2, 21), (8, 1, 16), (9, 1, 16), (10, 2, 19), (12, 2, 9), (14, 2, 17), (16, 1, 12), (17, 6, 16)]      # 126-127
HOOK = [(0, 1, 29), (1, 1, 29), (2, 2, 31), (4, 2, 33), (6, 2, 33), (8, 2, 33), (10, 2, 33), (12, 1, 33), (13, 1, 31), (14, 1, 28), (15, 1, 21),   # 201
        (16, 1, 26), (17, 1, 24), (18, 1, 29), (19, 1, 29), (20, 1, 24), (21, 1, 31), (22, 8, 33),                         # 202, its top note held
        (32, 1, 24), (33, 1, 28), (34, 1, 26), (35, 1, 24), (36, 1, 29), (37, 1, 29), (38, 2, 31), (40, 2, 33), (42, 2, 29), (44, 3, 24),          # 203
        (48, 6, 31), (54, 6, 28)]                                                                                             # new: a held end
RUN = [17, 21, 19, 17, 24, 21, 19, 21, 19, 24, 21, 19, 21, 24, 19, 21, 26, 28, 26, 24, 21, 24, 26, 28, 26, 28, 24, 28, 29, 31, 29, 31]     # 60: the one flourish
CHORUS = [-7, -5, -12, FS2]                   # D E A F#m, wip_vi 193
# the breakdown's slide lead, four bars over F#m G A F#m: (beats, pitch, seconds the slide into it takes, wobble)
SLIDES = [(0.5, None, 0), (1.5, 28, 0), (1, 33, 0.2), (0.5, 31, 0.08), (0.5, 33, 0.08), (1.5, 34, 0.1), (0.5, 33, 0.06), (1.25, 29, 0.12), (0.75, 26, 0.2),
          (1, 28, 0.1), (1, 31, 0.15), (2, 36, 0.22), (1.5, 33, 0.2), (1.5, 33, 0.01, 0.45), (1, None, 0)]


def band(title="Elbow room", comment="wip_vi's melodies over one swung riff with holes in it", extra=(), tracks=()):
    """the song with its instruments and mix, and its parts as functions. extra: more noir instruments; tracks: more tracks, (fader, name)"""
    s = Song(title, BPM, seed=1984, comment=comment, tracks=[(FADERS[n], 0, n) for n in NAMES] + [(v, 0, n) for v, n in tracks])
    noir.declare(s)
    keep = {*extra, "noir_saw", "noir_saw_edge", "noir_haze", "noir_slide", "noir_slide_wah"}
    s.insts = {k: v for k, v in s.insts.items() if k in keep}
    s.layer_sets = [l for l in s.layer_sets if l[0] in keep]; s.chokes = []
    borrow(s, ["mk_kick", "mk_kick_knock", "mk_kick_beater", "mk_snare", "mk_snare_body", "mk_snare_crack", "bass_low", "lead_guitar", "nylon"],
           {0: [LEAD, HARM], 7: [KICK], 8: [SNARE], 18: [SUB]})
    s.layers("mk_kick", "mk_kick_knock", "mk_kick_beater"); s.layers("mk_snare", "mk_snare_body", "mk_snare_crack")
    for n in ("sg_rhythm", "sg_chug"): sg.add_tone(s, n)
    s.amp(GTR, **sg.TONES["sg_rhythm"]["amp"]); s.eq(GTR, lowcut=110); s.eq(SLIDE, lowcut=180)
    kit = LayerKit(s, KITS["brass"], tracks={"*": CYM, "hat": HATS, "open_hat": HATS, "pedal_hat": HATS}, prefix="brass_", human=0.25,
                   drums=["hat", "open_hat", "ride", "crash", "dark_crash"])
    s.choke("brass_open_hat", "brass_hat")
    s.space(echo_left=round(0.75 * s.spb, 4), echo_right=round(0.5 * s.spb, 4), repeats=0.35, echo_dark=4000, echo_thin=250, echo_level=-2, echo_duck=0.4,
            room_pre=30, room_length=2.2, room_damp=0.45, room_thin=200, room_level=-2, room_duck=0.35)
    s.master(glue=-14, ratio=2, attack=30, release=180, volume=2, warmth=0.1, ceiling=-1)

    def drum(name, track, beat, vel):
        for n in next(l for l in s.layer_sets if l[0] == name):
            o = s.insts[n][1]
            s.note(n, track, beat, o["len"] / s.spb, level=round(min(1.0, o["level"] * vel ** 1.4), 4))

    def beat(bar, hats="hat", fill=False, kicks=KICKS):
        for st in kicks[bar % 2]: drum("mk_kick", KICK, at(bar, st), 1 if st == 0 else 0.88)
        for st in (4, 12): drum("mk_snare", SNARE, at(bar, st), 1)
        for st, v in ((14, 0.5), (15, 0.7)) if fill else ((9, 0.3),) if bar % 2 else (): drum("mk_snare", SNARE, at(bar, st), v)     # one ghost every other bar
        if hats == "ride":
            for st in (0, 4, 8, 12): kit.hit("ride", at(bar, st), vel=0.85 if st % 8 == 0 else 0.7)
            for st in (2, 6, 10, 14): kit.hit("hat", at(bar, st), vel=0.6)
        else:
            for st in range(0, 16, 2):               # the offbeat leads, the beat ducks under it: that is the nod
                if bar % 2 and st == 14: kit.hit("open_hat", at(bar, 14), vel=0.75)
                else: kit.hit("hat", at(bar, st), vel=0.95 if st % 4 == 2 else 0.55)
            for st in (3, 11): kit.hit("hat", at(bar, st), vel=0.32)

    def length(st, n): return at(0, st + n) - at(0, st)

    def bass(bar, root=FS2, plain=False):
        """the riff on the bass, two layers. root: the guitar's; plain: the rhythm on the root and its octave alone"""
        for st, n, iv, op in RIFF[bar % 2]:
            p = root + ((12 if op and st == 7 else 0) if plain else iv)
            low = p - 12 if p > -8 else p
            n = length(st, n) * 0.92
            noir.play(s, "noir_saw", BASS, at(bar, st), n, low, level=1 if op else 0.8)
            s.note("bass_low", SUB, at(bar, st), n, pitch=low, duck=0.3, seed=noir.SEED)

    def guitar(bar, only=None):
        for st, n, iv, op in RIFF[bar % 2]:
            if only is None or st in only:
                sg.chord(s, "sg_rhythm" if op else "sg_chug", GTR, at(bar, st), length(st, n) * 0.95, FS2 + iv, shape=(0, 7))

    def lead(bar, phrase, up=0, track=LEAD, first=0):
        for st, n, p in phrase:
            if st >= first: s.note("lead_guitar", track, at(bar, st), length(st, n), pitch=p + up)

    def below(p):
        """a third below in the key: three semitones or four"""
        scale = [o * 12 + d for o in range(-2, 5) for d in (0, 2, 4, 5, 7, 9, 11)]
        return scale[scale.index(p) - 2]

    def verse(bar, up=0, hats="hat"):
        for b in range(bar, bar + 8): beat(b, hats, fill=b == bar + 7); bass(b)
        lead(bar, CALL, up); lead(bar + 4, ANSWER, up)
        for b in (0, 4): guitar(bar + b, only=(0,))                 # one chord to stand on, then out of the way
        for b in (2, 3, 6, 7): guitar(bar + b)

    def chorus(bar, harmony=False, bars=8):
        kit.hit("crash", bar * 4, vel=0.9)
        for b in range(bars):
            r = CHORUS[b % 4]
            beat(bar + b, "ride", fill=b == 7); bass(bar + b, r, plain=True)
            sg.chord(s, "sg_rhythm", GTR, at(bar + b, 0), 3.9, r if r > -10 else r + 12, shape=(0, 7, 12), strum=0.012)      # held, not chugged
        lead(bar, HOOK)
        if bars > 4: lead(bar + 4, HOOK)
        if harmony: lead(bar + 4, [(st, n, below(p)) for st, n, p in HOOK], track=HARM)

    def arpeggio(bar, root, third, fifth_up=7):
        """wip_vi's nylon pattern, 73"""
        s.note("nylon", NYLON, bar * 4, 4, pitch=root)
        for i, iv in enumerate((12, 12 + third, 19, 12 + third, 12, 7, 12)): s.note("nylon", NYLON, at(bar, 2 + 2 * i), 1.6, pitch=root + iv)

    def trim(track, bar, bars, db):
        s.lane(track, bar * 4, bars * 4, curve("fader", round(10 ** (db / 20) - 1, 4), [(0, 1), (1, 1)]))

    return s, SimpleNamespace(**{k: v for k, v in locals().items() if k != "s"})


def build():
    s, p = band()
    kit, drum, beat, bass, guitar, lead, verse, chorus, arpeggio, trim, length = p.kit, p.drum, p.beat, p.bass, p.guitar, p.lead, p.verse, p.chorus, p.arpeggio, p.trim, p.length
    for b, n in ((12, 8), (32, 8), (49, 1)): trim(LEAD, b, n, 3)       # the low phrases and the run, up to the hook's level
    for b in (20, 50): trim(GTR, b, 8, -2.5)                            # held chords stay behind the hook
    s.marker(0, "groove")
    for b in range(0, 4): beat(b); bass(b)
    s.marker(16, "riff")
    kit.hit("crash", 16, vel=0.8)
    for b in range(4, 12): beat(b, fill=b == 11); bass(b); guitar(b)
    s.marker(48, "verse"); verse(12)
    s.marker(80, "chorus"); chorus(20)
    s.marker(112, "groove")
    kit.hit("dark_crash", 112, vel=0.8)
    for b in range(28, 32): beat(b); bass(b)
    for b in (30, 31): guitar(b)
    s.marker(128, "verse_up"); verse(32, up=12, hats="ride")
    s.marker(160, "breakdown")
    kit.hit("dark_crash", 160, vel=0.8)
    for b, (r, third, ch) in enumerate([(-3, 3, (9, 12, 16)), (-2, 4, (10, 14, 17)), (0, 4, (12, 16, 19)), (-3, 3, (9, 12, 16))] * 2):
        if b % 4 == 3:
            for i, p in enumerate((-3, 4, 9, 12, 16)): s.note("nylon", NYLON, (40 + b) * 4 + 0.12 * i, 4.2, pitch=p)
        else: arpeggio(40 + b, r, third)
        for i, p in enumerate(ch): noir.play(s, "noir_haze", HAZE, (40 + b) * 4, 5, p, level=0.8, pan=(-0.4, 0.3, 0)[i])
        if b >= 4:
            for q in range(4): drum("mk_kick", KICK, (40 + b) * 4 + q, 0.6 + 0.05 * (b - 4))
    noir.slide(s, SLIDE, 44 * 4, SLIDES)
    s.marker(192, "build")
    beat(48); bass(48); guitar(48)
    for i, p in enumerate(RUN): s.note("lead_guitar", LEAD, at(49, i / 2), length(i / 2, 0.5), pitch=p)       # alone but for the kick
    for q in range(4): drum("mk_kick", KICK, 49 * 4 + q, 0.8 + 0.06 * q)
    s.marker(200, "chorus_two"); chorus(50, harmony=True)
    s.marker(232, "out")
    kit.hit("crash", 232, vel=0.9)
    for b in range(58, 62): beat(b); bass(b); guitar(b)
    kit.hit("dark_crash", 248, vel=1); drum("mk_kick", KICK, 248, 1)
    sg.chord(s, "sg_rhythm", GTR, 248, 6, FS2, shape=(0, 7, 12)); s.note("bass_low", SUB, 248, 5, pitch=FS1)
    s.note("lead_guitar", LEAD, 248, 6, pitch=21)
    return s


if __name__ == "__main__":
    if os.path.exists(OUT) and "--force" not in sys.argv:
        sys.exit("projects/elbow_room.sfx is there already, maybe with edits in it: --force writes over it")
    song = build()
    with open(OUT, "w") as f: song.write(f)
