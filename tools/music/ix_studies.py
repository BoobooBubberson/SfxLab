#!/usr/bin/env python3
"""Two stretches of wip_ix, each as it is and then reworked (2026-12-24). wip_ix itself is only read.

    python3 tools/music/ix_studies.py [handoff|finale|brutal|x] [--force]    # projects/struggle/ix_handoff.sfx, ix_finale.sfx, ix_brutal.sfx, wip_x.sfx

  ix_handoff  bars 142-157: the F# / G riff handed between guitar and growl, a stop, the melody back in harmony
  ix_finale   bars 193-208: D E A F#m with the snare on 3, the melody in two and then three voices, a chopped wall
  ix_brutal   bars 179-184, then the two heavy hits in them as a section: chopped, swayed, dived, answered by growls
  wip_x       the whole song with the three in their places

Measured first: when Mark of the Beast's drums hit they stand 2 dB over everything else; here they were 6 dB under it, with FEWER
hits. So the drums are not thinned so much as given room: one snare a bar on beat 3, kicks on the guitar's accents, and `room()`,
a `fader` lane that dips whatever is playing for a moment under each hit.

Tracks 0-16 are wip_ix's own, with its instruments, amps and faders, and the melody's notes are copied as they stand, so a
reworked stretch can be pasted back. Everything new is on tracks 17 and up. `harmony()` is the twin guitar: see there.
Needs the bars to be where they were on 2026-12-24.
"""
import io, json, os, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import dubstep as d
import dub_metal as dm
from sfxsong import curve
from layer_kit import LayerKit, KITS

ROOT = os.path.join(HERE, "..", "..", "projects", "struggle")
SRC = os.path.join(ROOT, "wip_ix.sfx")
BPM = 132
SPB, BAR = 60 / BPM, 240 / BPM
FS = -3                                          # F#2
LEAD, SG = 0, 2                                  # wip_ix's two melody tracks
# the new tracks: dubstep's numbers -> this project's. TWIN / TWIN2 follow the lead's amp, SG_TWIN / SG_TWIN2 sg_lead's
NEW = {d.KICK: 17, d.SNARE: 18, d.HATS: 19, d.PERC: 20, d.SUB: 21, d.BASS: 22, d.ANSWER: 23, d.AIR: 24, dm.HEAVY: 25, dm.WALL: 26, dm.WHAMMY: 27}
LABEL = {17: "new_kick", 18: "new_snare", 19: "new_metal", 20: "boom", 21: "new_sub", 22: "growl", 23: "answer", 24: "riser", 25: "new_heavy", 26: "wall", 27: "whammy",
         28: "twin", 29: "sg_twin", 30: "sg_twin_2"}
TWIN, SG_TWIN, SG_TWIN2 = 28, 29, 30
SCALE = [12 * o + n for o in range(-2, 6) for n in (0, 2, 4, 5, 7, 9, 10)]       # A B C# D E F# G, from A
CHORDS = {"F#m": (9, 0, 4), "G": (10, 2, 5), "D": (5, 9, 0), "Em": (7, 10, 2), "A": (0, 4, 7), "Bm": (2, 5, 9)}


def harmony(p, chord, strong, voice=1):
    """The second guitar's note under p. A third below in the key; but where the ear rests (on a beat, or a note held) it has to
    belong to the chord, so there it may be the fourth or the sixth below instead. In between the thirds just run along.
    voice 2: the next chord note below that one"""
    i = SCALE.index(min(SCALE, key=lambda q: abs(q - p)))
    ok = lambda k: SCALE[i - k] % 12 in CHORDS[chord]
    ways = [k for k in (2, 3, 5) if ok(k)] if strong or voice == 2 else [2]
    ways = ways or [2]
    if voice == 1: return SCALE[i - ways[0]]
    more = [k for k in range(ways[0] + 2, ways[0] + 6) if ok(k)]
    return SCALE[i - (more[0] if more else ways[0] + 2)]


class Study:
    def __init__(self, key, title, first, bars, chords, whole=False):
        self.key, self.first, self.bars, self.chords = key, first, bars, chords      # chords: for each bar, its chord or one for each half
        self.src = [l.split() for l in open(SRC) if l.strip()]
        self.inst = {p[1]: p for p in self.src if p[0] == "inst"}
        self.s = d.start("ix", title, BPM, 1406, "", extra=dm.EXTRA)
        d.growls(self.s)
        d.wobbles(self.s, "wob", dict(wave_1=d.SAW, wave_2=d.PULSE, width=0.35, mix=0.45, detune=9, attack=0.003, release=0.02, level=0.75, resonance=0.42, filter_2=d.HP2, cutoff_2=d.hz(105)), 130, 0.6,
                  speeds=(1, 2, 3, 4, 6, 8), layer=dict(wave_1=d.SAW, wave_2=d.PULSE, width=0.2, mix=0.5, detune=14, noise=0.2, attack=0.003, release=0.02, level=0.6, filter=d.HP, cutoff=d.hz(1800)))
        for n in ("sg_rhythm", "sg_chug", "sg_scream"): dm.sg.add_tone(self.s, n)
        for t in (dm.HEAVY, dm.WALL):
            self.s.amp(t, **{**dm.sg.TONES["sg_rhythm"]["amp"], "double": 1, "level": 1.3}); self.s.eq(t, lowcut=100, b1=-2, b1f=320, b1q=0.8, b2=2, b2f=2600, b2q=0.7)
        self.s.amp(dm.WHAMMY, **{**dm.sg.TONES["sg_scream"]["amp"], "double": 0.7}); self.s.eq(dm.WHAMMY, lowcut=180)
        self.brass = LayerKit(self.s, KITS["brass"], tracks={"*": d.HATS}, prefix="new_brass_", human=0.2, drums=["china", "crash", "ride", "dark_crash", "hat"])
        self.m = dm.machine(self.s, self.brass, E=FS)
        self.lines, self.markers, self.made, self.loopr = [], [], {}, []
        self.whole = whole                       # wip_x: the whole song, the sections in their places
        if not whole:
            self.copy(range(17), first, first + bars - 1, 0); self.markers.append((0, "as_it_is"))
        self.at = bars + 1                       # the rework starts after a bar of silence

    def place(self, at, first, chords):
        """the next section: from bar `at` (from 0) of this project, standing for wip_ix's bars from `first`"""
        self.at, self.first, self.chords = at, first, chords

    def copy(self, tracks, a, b, to, lanes=True, twins=True, up=0):
        """wip_ix's bars a..b (from 1) on these tracks, and their lanes, to bar `to` (from 0)"""
        t0, t1, off = (a - 1) * BAR, b * BAR, (to - a + 1) * BAR
        for p in self.src:
            if p[0] == "clip" and int(p[3]) in tracks and t0 - 0.03 <= float(p[4]) < t1 - 0.03:
                q = list(p); q[4] = f"{max(0, float(p[4]) + off):.4f}"
                if up and p[2] != "2": q = q[:7] + [f"pitch={self.value(p, 'pitch') + up:g}"] + [x for x in q[7:] if not x.startswith("pitch=")]
                self.lines.append(q)
            elif lanes and p[0] == "lane" and p[1] != "all" and int(p[1]) in tracks:
                x, y = max(t0, float(p[2])), min(t1, float(p[2]) + float(p[3]))
                flat = p[4].split("/")[0] == "fader"      # every fader lane in it is a trim: level but for 20 ms at its ends
                if y - x > 0.05 and (flat or (x, y) == (float(p[2]), float(p[2]) + float(p[3]))):
                    also = {LEAD: (TWIN,), SG: (SG_TWIN, SG_TWIN2)}.get(int(p[1]), ()) if to and twins else ()      # a trim on the melody is one on its harmony
                    for q in (p[1], *also): self.lines.append(["lane", str(q), f"{x + off:.4f}", f"{y - x:.4f}", p[4]])

    def value(self, p, k, default=0.0):
        for src in (p[7:], self.inst.get(p[1], [])[3:]):
            for x in src:
                if x.startswith(k + "="): return float(x.split("=", 1)[1])
        return default

    def twin(self, a, b, voice=1, sg_track=SG_TWIN, to=None, chord=None, up=0):
        """the harmony to bars a..b's melody, note for note as it is played: its lengths, its hammer-ons, its picks"""
        to = self.at + a - self.first if to is None else to
        notes = [p for p in self.src if p[0] == "clip" and int(p[3]) in (LEAD, SG) and (a - 1) * BAR - 0.03 <= float(p[4]) < b * BAR - 0.03]
        tops = {}
        for p in notes:
            if p[2] != "2":
                k = (p[3], round(float(p[4]), 2)); tops[k] = max(tops.get(k, -99), self.value(p, "pitch"))
        for p in notes:
            t = float(p[4]); pos = t / BAR + 1e-3; bar = int(pos); step = (pos - bar) * 16
            q = list(p); q[3] = str(TWIN if int(p[3]) == LEAD else sg_track); q[4] = f"{max(0, t + (to - a + 1) * BAR):.4f}"; q[6] = str(int(p[6]) ^ (0x5bd1e995 * voice))
            if p[2] != "2":
                pitch = self.value(p, "pitch")
                if pitch < tops[(p[3], round(t, 2))] - 0.5: continue          # a chord's lower note: the harmony goes under the top one
                ch = chord or self.chords[bar + 1 - self.first]; ch = ch if isinstance(ch, str) else ch[int(step >= 8)]
                strong = abs(step / 4 - round(step / 4)) < 0.05 or float(p[5]) > 1.6 * BAR / 16
                q = q[:7] + [f"pitch={harmony(round(pitch), ch, strong, voice) + up}"] + [x for x in q[7:] if not x.startswith("pitch=")]
            self.lines.append(q)

    def variant(self, name, of, *curves, **kw):
        """an instrument of wip_ix's with curves of its own: `heavy_dive` is heavy_gtr8 and a fall"""
        p = [x for x in self.inst[of] if not any(x.startswith(k + "=") for k in kw)]
        self.made[name] = self.inst[name] = ["inst", name, *p[2:], *(f"{k}={v}" for k, v in kw.items()), *(f"crv={c}" for c in curves)]

    def own(self, name, track, beat, beats, pitch, level=None):
        """a note of one of wip_ix's instruments (or a variant) on one of its tracks"""
        self.lines.append(["clip", name, self.inst[name][2], str(track), f"{beat * SPB:.4f}", f"{beats * SPB:.4f}", str(self.s.R.getrandbits(62)), f"pitch={pitch}"]
                          + ([f"level={level}"] if level is not None else []))

    def lane(self, track, beat, beats, crv): self.lines.append(["lane", str(track), f"{beat * SPB:.4f}", f"{beats * SPB:.4f}", crv])

    def room(self, tracks, bar, bars, hits, depth=0.55, back=0.55):
        """whatever plays steps aside for the drums: the tracks' faders dip at each hit (sixteenths of a bar, one snare louder than the
        kicks) and are back `back` beats later. New tracks by dubstep's numbers, wip_ix's own by negative ones: ~0 is its track 0"""
        pts = []
        hs = sorted(hits)
        for i, h in enumerate(hs):
            x, end = h / 16, (hs[i + 1] if i + 1 < len(hs) else 16) / 16
            pts += [(x, 1), (min(x + 0.025, end - 0.004), 1), (min(x + back / 4, end - 0.003), 0), (end - 0.002, 0)]
        pts = ([(0, 0), (hs[0] / 16 - 0.002, 0)] if hs[0] else []) + pts + [(1, 1 if hs[0] == 0 else 0)]
        for t in tracks:
            line = ["lane", str(~t if t < 0 else NEW.get(t, t)), f"{bar * BAR:.4f}", f"{bars * BAR:.4f}", curve("fader", -depth, pts, len=BAR, loop=True)]
            self.lines.append(line)

    @staticmethod
    def joined(lanes):
        """level trims cut at a section's edge and going on in the next become one lane again, with 20 ms ramps at its ends"""
        flat, rest = [], []
        for p in lanes:
            pts = p[4].split("/")
            is_trim = pts[0] == "fader" and pts[3] == "-" and len(pts[4].split(";")) == 4 and [x.split(":")[1] for x in pts[4].split(";")] == ["0", "1", "1", "0"]
            (flat if is_trim else rest).append(p)
        flat.sort(key=lambda p: (int(p[1]), p[4].split("/")[1], float(p[2])))
        out = []
        for p in flat:
            k = (p[1], p[4].split("/")[1]); a, e = float(p[2]), float(p[2]) + float(p[3])
            if out and out[-1][0] == k and a - out[-1][2] < 0.05: out[-1][2] = max(out[-1][2], e)
            else: out.append([k, a, e])
        for (tr, depth), a, e in out:
            x = 0.02 / (e - a); rest.append(["lane", tr, f"{a:.4f}", f"{e - a:.4f}", f"fader/{depth}/0/-/0:0;{x:.5f}:1;{1 - x:.5f}:1;1:0"])
        return rest

    def write(self, path):
        d.prune(self.s)
        out = io.StringIO(); self.s.write(out)
        rename = lambda n: {"sg_rhythm": "wall_gtr", "sg_rhythm_pick": "wall_gtr_pick", "sg_chug": "wall_chug", "sg_chug_pick": "wall_chug_pick"}.get(n, n)
        f = json.load(open(d.FADERS)); f = {**f["ix"], **f.get("ix_" + self.key, {})}
        head, tail = [], []
        names = {i: n for i, n in enumerate((*d.NAMES, *dm.EXTRA))}
        for l in out.getvalue().splitlines():
            p = l.split()
            if not p or p[0] in ("loop", "root", "tempo", "space", "master", "track") or l.startswith("#"): continue
            if p[0] in ("amp", "eq", "comp"):
                if int(p[1]) not in NEW: continue
                p[1] = str(NEW[int(p[1])])
            elif p[0] == "lane": p[1] = str(NEW[int(p[1])])
            elif p[0] in ("inst", "clip"):
                p[1] = rename(p[1]); p = [f"duck_from={NEW[int(float(x[10:])) - 1] + 1}" if x.startswith("duck_from=") and float(x[10:]) else x for x in p]
                if p[0] == "clip": p[3] = str(NEW[int(p[3])])
            elif p[0] in ("layers", "choke"): p = [p[0]] + [rename(n) for n in p[1:]]
            (tail if p[0] in ("clip", "lane") else head).append(p)
        used = {p[1] for p in self.lines if p[0] == "clip"}
        live = used and {int(p[3]) for p in self.lines + tail if p[0] == "clip"}          # a new track with nothing on it gets no name, amp or lanes
        head = [p for p in head if p[0] not in ("amp", "eq", "comp") or int(p[1]) in live]
        own = [p for n, p in self.made.items() if n in used]
        if self.whole:                           # everything wip_ix has but its notes, lanes and markers
            own += [p for p in self.src if p[0] not in ("clip", "lane", "marker", "loopr", "loop") and not p[0].startswith("#")]
            self.lines = self.joined([p for p in self.lines if p[0] == "lane"]) + [p for p in self.lines if p[0] == "clip"]
        for p in self.src:
            if self.whole and p[0] not in ("amp", "comp", "eq", "guitar"): continue
            if self.whole: pass
            elif p[0] == "inst" and p[1] in used: own.append(p)
            elif p[0] in ("layers", "choke") and all(n in used for n in p[1:]): own.append(p)
            elif p[0] in ("root", "tempo", "space", "master", "track", "amp", "comp", "eq", "guitar"): own.append(p)
            if p[0] in ("amp", "comp", "eq", "guitar") and int(p[1]) in (LEAD, SG):      # the twins play through the same rigs
                own += [[p[0], str(t), *p[2:]] for t in ((TWIN,) if int(p[1]) == LEAD else (SG_TWIN, SG_TWIN2)) if t in live]
        dubname = {v: names[k] for k, v in NEW.items()}
        tracks = [["track", str(t), f"{f[dubname.get(t, LABEL[t])]:.3f}", "0", f"name={LABEL[t]}"] for t in sorted(LABEL) if t in live]
        marks = [["marker", f"{b * BAR:.4f}", n] for b, n in self.markers]
        body = [["loop", "1" if self.whole else "0"]] + self.loopr + own + tracks + head + marks + sorted((p for p in self.lines + tail if p[0] == "lane" and int(p[1]) in live), key=lambda p: (int(p[1]), float(p[2]))) \
            + sorted((p for p in self.lines + tail if p[0] == "clip"), key=lambda p: (float(p[4]), int(p[3])))
        with open(path, "w") as o:
            o.write("# SfxLab project v2: clip name type track start dur seed key=value...\n" + "\n".join(" ".join(p) for p in body) + "\n")


def handoff(st=None):
    x = st is not None                               # in the whole song: on to bar 162, and no ending
    st = st or Study("handoff", "wip_ix handoff", 142, 16, [("F#m", "F#m")] * 4 + ["F#m", "G", "F#m", "F#m", "Em", "F#m", "F#m", "F#m", "Em", "F#m", "F#m", "F#m"])
    s, m, B = st.s, st.m, st.at
    b4 = lambda bar: (B + bar) * 4                 # the rework's bar 0 is wip_ix's 142
    # the riff wip_ix has here, F# G F# G in sixteenths, said once a bar by the guitar and answered by the growl
    SAY = [[(0, 1, 0, "c"), (1, 1, 1, "c"), (2, 1, 0, "c"), (3, 1, 1, "c"), (4, 4, 0, "o"), (8, 4, 0, "g", "growl_3"), (12, 1, 0, "c"), (13, 1, 1, "c"), (14, 2, 0, "g", "bark")],
           [(0, 1, 0, "c"), (1, 1, 1, "c"), (2, 1, 0, "c"), (3, 1, 1, "c"), (4, 2, 3, "o"), (6, 2, 1, "o"), (8, 2, 1, "g", "bark"), (10, 2, 0, "g", "bark"), (12, 4, 0, "g", "growl_4")]]
    TURN = [SAY[0], [(0, 1, 0, "c"), (1, 1, 1, "c"), (2, 1, 0, "c"), (3, 1, 1, "c"), (4, 3, 5, "o"), (7, 1, 3, "o"), (8, 6, 1, "g", "snarl"), (14, 2, 0, "g", "bark")]]
    # under the melody the riff says half as much: a chord to stand on, the growl only where the bar turns
    UNDER = [[(0, 6, 0, "o"), (6, 2, 1, "o"), (8, 4, 0, "o"), (12, 4, 0, "g", "growl_3")], [(0, 6, 0, "o"), (6, 2, 3, "o"), (8, 3, 1, "o"), (11, 1, 1, "c"), (12, 4, 0, "g", "growl_4")]]

    def play(bar, pat, kicks=(0, 6), hat="hats", ghost=False):
        b = B + bar
        m.riff(b, {b % 2: pat}, kicks=False); m.snares(b, ghost=ghost)
        for k in kicks: m.kick(b * 4 + k * d.S, 1 if k == 0 else 0.9)
        for q in range(4): st.brass.hit("hat" if hat == "hats" else hat, b * 4 + q, vel=0.9 if q % 2 == 0 else 0.7)

    st.markers.append((B, "machine_alone"))
    d.land(s, B, 1)
    for i, pat in enumerate((SAY[0], SAY[1], TURN[0], TURN[1])): play(i, pat, (0, 4) if i % 2 == 0 else (0, 4, 6), ghost=i == 3)
    for t in (dm.HEAVY, d.BASS, d.ANSWER): d.trim(s, t, B, 4, 2)        # nobody to share the bars with yet
    st.markers.append((B + 4, "melody_with_a_twin"))
    st.copy((LEAD, SG), 146, 149, B + 4); st.twin(146, 149)
    play(4, UNDER[0], (0, 6))
    m.chop(b4(5), (3, 4, 6, 8), 1); m.snares(B + 5); m.kick(b4(5)); s.note("riser", d.AIR, b4(5), 4)
    for i, r in ((6, (2, 2, 3, 3)), (7, (3, 3, 4, 6))):
        m.chop(b4(i), r, 0); m.snares(B + i, ghost=i == 7); m.kick(b4(i)); m.kick(b4(i) + 1.5, 0.9); m.metal(B + i, "china")
    st.markers.append((B + 8, "stop"))
    st.copy((LEAD, SG), 150, 150, B + 8); st.twin(150, 150)
    m.kick(b4(8)); m.sub(b4(8), 0.25, 0); dm.sg.chord(s, "sg_chug", dm.HEAVY, b4(8), 0.24, FS)
    m.kick(b4(8) + 3.5); m.sub(b4(8) + 3.5, 0.5, 0)
    st.markers.append((B + 9, "all_of_it"))
    d.land(s, B + 9, 1)
    st.copy((LEAD, SG), 151, 157, B + 9); st.twin(151, 157)
    for i in range(11 if x else 7):
        play(9 + i, TURN[1] if i in (6, 10) else UNDER[i % 2], (0, 6) if i % 2 == 0 else (0, 6, 11), hat="ride" if i < 7 else "china", ghost=i in (5, 9))
    if x:                                            # 162: one last chord, the melody walks on into its own silence
        st.copy((LEAD, SG, 14), 158, 162, B + 16); st.twin(158, 161)
        b = b4(20); m.kick(b); dm.sg.chord(s, "sg_rhythm", dm.HEAVY, b, 4, FS + 1); m.sub(b, 3.5, 1); st.brass.hit("crash", b, vel=0.9)
        st.room((d.BASS, dm.HEAVY, ~LEAD, ~SG, TWIN, SG_TWIN), B + 16, 4, (0, 6, 8), 0.5, 0.4)
        return st
    st.brass.hit("china", b4(16), vel=1); m.kick(b4(16)); dm.sg.chord(s, "sg_rhythm", dm.HEAVY, b4(16), 5, FS); m.sub(b4(16), 5, 0, release=1.5); m.bomb(b4(16), 4, 33)
    st.room((d.BASS, d.ANSWER, dm.HEAVY), B, 4, (0, 4, 8), 0.6, 0.4)
    st.room((d.BASS, d.ANSWER, dm.HEAVY), B + 4, 1, (0, 6, 8), 0.6); st.room((d.BASS, d.ANSWER, dm.HEAVY), B + 9, 7, (0, 6, 8), 0.6)
    st.room((d.BASS, dm.WALL), B + 6, 2, (0, 6, 8), 0.5, 0.35)
    for a, n in ((4, 4), (9, 7)): st.room((~LEAD, ~SG, TWIN, SG_TWIN), B + a, n, (0, 6, 8), 0.45, 0.4)
    return st


def finale(st=None):
    prog = ["D", "Em", "A", "F#m"] * 4
    x = st is not None
    st = st or Study("finale", "wip_ix finale", 193, 16, prog)
    s, m, B = st.s, st.m, st.at
    ROOT_IV = [-4, -2, 3, 0]                         # D2 E2 A2 F#2 over the guitar's F#
    b4 = lambda bar: (B + bar) * 4

    def held(bar, hits=((0, 6), (6, 10))):
        iv = ROOT_IV[bar % 4]
        for a, n in hits: dm.sg.chord(s, "sg_rhythm", dm.HEAVY, b4(bar) + a * d.S, n * d.S * 0.98, FS + iv)
        return iv

    def wob(bar, speeds):
        for q, r in enumerate(speeds): d.play(s, f"wob_{r}", d.BASS, b4(bar) + q, 0.97, FS + ROOT_IV[bar % 4])

    def drums(bar, kicks=(0, 6), hat="hat", ghost=False):
        for k in kicks: m.kick(b4(bar) + k * d.S, 1 if k == 0 else 0.9)
        m.snares(B + bar, ghost=ghost)
        for q in range(4): st.brass.hit(hat, b4(bar) + q, vel=0.9 if q % 2 == 0 else 0.7)

    st.markers.append((B, "two_voices"))
    d.land(s, B, 1)
    st.copy((LEAD, SG), 193, 208, B)
    for i in range(4):
        iv = held(i); wob(i, ((1, 1, 2, 2), (1, 1, 2, 3), (2, 2, 3, 3), (2, 2, 4, 4))[i]); m.sub(b4(i), 1.5, iv); m.sub(b4(i) + 1.5, 2.5, iv); drums(i, ghost=i == 3)
    st.twin(193, 199)
    st.markers.append((B + 4, "three_voices"))
    st.brass.hit("crash", b4(4), vel=1)
    for i in range(4, 7):
        iv = held(i); wob(i, ((2, 2, 3, 4), (3, 3, 4, 4), (4, 4, 6, 6))[i - 4]); m.sub(b4(i), 1.5, iv); m.sub(b4(i) + 1.5, 2.5, iv); drums(i, (0, 6) if i < 6 else (0, 6, 10), "ride")
    st.twin(197, 199, voice=2, sg_track=SG_TWIN2)
    st.markers.append((B + 7, "stop"))                # bar 200: the three guitars hold their chord with nobody under them
    st.twin(200, 200); st.twin(200, 200, voice=2, sg_track=SG_TWIN2)
    m.kick(b4(7)); m.sub(b4(7), 0.25, 0); dm.sg.chord(s, "sg_chug", dm.HEAVY, b4(7), 0.24, FS); s.note("riser", d.AIR, b4(7), 3.4)
    m.kick(b4(7) + 3.5); m.sub(b4(7) + 3.5, 0.5, 0)
    st.markers.append((B + 8, "shred_over_held_chords"))
    d.land(s, B + 8, 1); st.twin(201, 208)
    TALK = ("bark", "growl_3", "snarl", "growl_4")
    for i in range(8, 12):                            # the lead has the bar, the growl its last beat
        iv = held(i, ((0, 6), (6, 6))); m.sub(b4(i), 1.5, iv); m.sub(b4(i) + 1.5, 1.5, iv); m.sub(b4(i) + 3, 1, iv)
        d.play(s, TALK[i - 8], d.BASS, b4(i) + 3, 0.96, FS + iv); drums(i, (0, 6), "ride", ghost=i == 11)
    st.markers.append((B + 12, "shred_over_the_chopped_wall"))
    st.brass.hit("crash", b4(12), vel=1)
    for i in range(12, 16):
        iv = ROOT_IV[i % 4]; m.chop(b4(i), ((2, 2, 3, 3), (3, 3, 4, 4), (4, 4, 6, 6), (6, 6, 8, 8))[i - 12], iv, low=False)
        m.sub(b4(i), 1.5, iv); m.sub(b4(i) + 1.5, 2.5, iv); drums(i, (0, 6), "china", ghost=i == 15)
    if x:                                            # 209-212: B A G, down to the brutal hit; there the twin leaves the lead alone with the nylon
        st.markers.append((B + 16, "way_down"))
        st.brass.hit("crash", b4(16), vel=1); st.copy((LEAD, SG), 209, 212, B + 16); st.twin(209, 211)
        for i, (iv, sp) in enumerate(((-7, (2, 2, 3, 3)), (3, (3, 3, 4, 4)), (1, (4, 4, 6, 6)))):
            for a, n in ((0, 6), (6, 10)): dm.sg.chord(s, "sg_rhythm", dm.HEAVY, b4(16 + i) + a * d.S, n * d.S * 0.98, FS + iv)
            for q, sp1 in enumerate(sp): d.play(s, f"wob_{sp1}", d.BASS, b4(16 + i) + q, 0.97, FS + iv)
            m.sub(b4(16 + i), 1.5, iv); m.sub(b4(16 + i) + 1.5, 2.5, iv); drums(16 + i, (0, 6), "ride", ghost=i == 2)
        st.copy((3, 4, 5, 6, 7, 10, 11, 13), 212, 213, B + 19)
        d.land(s, B + 19, 1); m.kick(b4(19)); m.sub(b4(19), 4, 0, release=1.5); st.brass.hit("china", b4(19), vel=1)
        st.room((d.BASS, dm.HEAVY), B + 16, 3, (0, 6, 8), 0.6); st.room((~LEAD, TWIN), B + 16, 3, (0, 6, 8), 0.45, 0.4)
    else:
        st.brass.hit("china", b4(16), vel=1); m.kick(b4(16)); dm.sg.chord(s, "sg_rhythm", dm.HEAVY, b4(16), 5, FS); m.sub(b4(16), 5, 0, release=1.5); m.bomb(b4(16), 4, 33)
    st.room((d.BASS, d.ANSWER, dm.HEAVY), B, 7, (0, 6, 8), 0.6); st.room((d.BASS, d.ANSWER, dm.HEAVY), B + 8, 4, (0, 6, 8), 0.6)
    st.room((d.BASS, dm.WALL), B + 12, 4, (0, 6, 8), 0.5, 0.35)
    for a, n in ((0, 7), (8, 8)): st.room((~LEAD, ~SG, TWIN, SG_TWIN, SG_TWIN2), B + a, n, (0, 6, 8), 0.45, 0.4)
    return st


def brutal(st=None):
    """bars 181-183's hits, made a section: one string in two octaves, G falling to F#, with nothing else in the room"""
    x = st is not None                               # in the whole song: the first two hits bare, the answers spaced out with chugs and shred
    st = st or Study("brutal", "wip_ix brutal", 179, 6, ["Em", "G", "F#m", "F#m", "F#m", "F#m"])
    s, m = st.s, st.m
    HG, HB, HL = 4, 5, 6                             # wip_ix's heavy, bass and bass_low, with their own amps and faders
    if not x:
        st.markers.append((st.at, "the_blast_before"))
        st.copy(range(17), 179, 180, st.at)
    B = st.at if x else st.at + 2
    CHOP, SLAM = (12, 16) if x else (8, 12)          # where its last two parts begin
    b4 = lambda bar: (B + bar) * 4
    st.markers.append((B, "as_written_then_it_moves"))
    # ---- the hit's guitar and bass with a motion of their own, as instruments: pick one per note
    turn = lambda per: dict(len=SPB / per, loop=True, shape="smooth")
    fall = [curve("pitch", -12, [(0, 0), (0.35, 0), (0.7, 0.3), (1, 1)])]                                    # holds, then falls an octave
    for g, of in (("heavy", "heavy_gtr8"), ("bass", "bass_gtr")):
        st.variant(g + "_dive", of, *fall)
        for n in (2, 3): st.variant(f"{g}_sway_{n}", of, curve("pitch", 1, [(0, 0), (0.5, 1), (1, 0)], **turn(n)))      # F# to G and back: the riff's own step as a wobble
        for n in (1, 2, 3): st.variant(f"{g}_wow_{n}", of, curve("cutoff", -0.85 if g == "heavy" else -0.3, [(0, 0), (0.45, 1), (1, 0)], **turn(n)))

    st.variant("low_dive", "bass_low", *fall)

    def hit(b, n, p, how="", kick=True, low=True, china=0.8):
        """guitar in two octaves, the second string 5 ms behind; bass; sub; and the kick exactly on it"""
        g, bs = (f"heavy_{how}", f"bass_{how}") if how else ("heavy_gtr8", "bass_gtr")
        st.own(g, HG, b, n, p); st.own(g, HG, b + 0.01, n, p + 12); st.own(bs, HB, b, n, p)
        if low:
            st.own("low_dive" if how == "dive" else "bass_low", HL, b, n, p + 12)
            s.note("dub_sub", d.SUB, b, n * 0.5 if how == "dive" else max(0.2, n - 0.03), seed=d.SEED, pitch=p)        # the sub lets go of a dive
        if how.startswith("wow"):                    # the amp puts back much of what its filter takes: the fader shuts with it
            for t in (HG, HB): st.lane(t, b, n, curve("fader", -0.75, [(0, 0), (0.45, 1), (1, 0)], len=SPB / int(how[-1]), loop=True, shape="smooth"))
        if kick: m.kick(b)
        if china: st.brass.hit("china", b, vel=china)

    def cut(b, rates, tracks=(HG, HB)):
        """the chop, on wip_ix's own guitar: one speed a beat"""
        for i, r in enumerate(rates):
            if r:
                for t in tracks: st.lane(t, b + i, 1, curve("fader", -0.97, [(0, 0), (0.45, 0.1), (0.6, 1), (0.95, 1), (1, 0)], len=SPB / r, loop=True))

    def suck(b, n, struck=True):
        """backwards: the ringing string drops away and swells into whatever comes next, then is cut dead"""
        for t in (HG, HB): st.lane(t, b, n, curve("fader", -1, ([(0, 0), (0.06, 1)] if struck else [(0, 1)]) + [(0.3, 0.93), (0.6, 0.7), (0.93, 0), (0.96, 1), (1, 1)]))

    def hand(b, n, p, name="snarl"):
        """struck on the guitar, swallowed by a growl"""
        hit(b, n, p)
        d.play(s, name, d.BASS, b, n - 0.03, p + 12)
        for t in (HG, HB): st.lane(t, b, n, curve("fader", -1, [(0, 0), (0.3, 0.05), (0.62, 1), (1, 1)], shape="smooth"))
        s.lane(d.BASS, b, n, curve("fader", -0.97, [(0, 1), (0.2, 0.9), (0.58, 0), (1, 0)], shape="smooth"))

    def growl(b, n, p, name): d.play(s, name, d.BASS, b, n - 0.03, p + 12); s.note("dub_sub", d.SUB, b, n - 0.03, seed=d.SEED, pitch=p)

    def snare(bar, **kw): m.snares(B + bar, **kw)

    G1, F1, A1, E1, C2 = -14, -15, -12, -17, -9
    # 1-4: the two bars as they are in the song, scream and all, but the long note starts to move. Then again, swaying
    if x:                                            # as Ferris wrote them, crash and all, and not a fader near them: only a kick and a sub under each
        st.copy(range(17), 181, 181, B, lanes=False); st.copy((SG, 10, 14, 16), 182, 182, B + 1, lanes=False)
        for b, p in ((b4(0), G1), (b4(0) + 2, F1)): m.kick(b); s.note("dub_sub", d.SUB, b, 1.97, seed=d.SEED, pitch=p)
        st.brass.hit("crash", b4(0), vel=0.9); snare(0)
    else:
        st.copy((SG, 14, 16), 181, 182, B)
        hit(b4(0), 2, G1); hit(b4(0) + 2, 2, F1); snare(0)
    hit(b4(1), 4, F1); cut(b4(1), (0, 2, 3, 6)); snare(1)
    hit(b4(2), 2, G1, "sway_2"); hit(b4(2) + 2, 2, F1); snare(2); suck(b4(2) + 3, 1)
    hand(b4(3), 3.5, F1); snare(3); m.kick(b4(3) + 3.5)
    if x:
        for tr in (HG, HB, HL): st.lane(tr, b4(0) - 0.05, 16, curve("fader", 0.25893, [(0, 1), (1, 1)]))
    for tr in (HG, HB, HL): st.lane(tr, b4(4 if x else 0) - (0.05 if x else 0), 17.9 * 4, curve("fader", 0.5 if tr != HL else 0.25893, [(0, 1), (1, 1)]))      # the song has +2 dB on them here; a little more
    # 5-8: hit, hit, and the growl answers in the hole
    st.markers.append((B + 4, "growls_answer"))
    for i, (a, b, ans) in enumerate((((G1, F1), "", (("bark", 2, 0.75, G1), ("snarl", 2.75, 1.25, F1))), ((F1, F1), "dive", (("growl_3", 2, 2, F1),)),
                                     ((A1, G1), "", (("bark", 2, 0.75, A1), ("snarl", 2.75, 1.25, G1))))):
        k = 4 + ((0, 2, 5)[i] if x else i)
        hit(b4(k), 0.75, a[0]); hit(b4(k) + 0.75, 1.2, a[1], b); snare(k)
        for name, at_, n, p in ans: growl(b4(k) + at_, n, p, name)
        m.kick(b4(k) + 3, 0.85)
    up = CHOP - 1
    for i, p in enumerate((F1, G1, A1, C2)): hit(b4(up) + i / 2, 0.46, p, china=0.6)           # four steps up to the tritone, and off it
    snare(up); growl(b4(up) + 2, 1.5, C2, "snarl"); m.kick(b4(up) + 3.5)
    if x:
        # between the answers wip_ix's own gallop (166-167) and, over it, its own run (59-61); the last time up an octave and in two voices.
        # (bar here, chug bar there, run bar there, octaves up, twin)
        for k, src, run, oct_, two in ((5, 167, 59, 0, False), (7, 166, 60, 0, False), (8, 167, 61, 0, False), (9, None, 65, 12, False), (10, 166, 60, 12, True)):
            if src:
                st.copy((HG, HB, HL), src, src, B + k, lanes=False); snare(k, ghost=k in (8, 10))
                for q in (0, 3, 6, 9, 12): m.kick(b4(k) + q * d.S, 1 if q == 0 else 0.85)
                for q in range(4): st.brass.hit("china" if k == 10 else "hat", b4(k) + q, vel=0.9 if q == 0 else 0.65)
                for q in range(5): s.note("dub_sub", d.SUB, b4(k) + 0.75 * q, 0.7 if q < 4 else 0.95, seed=d.SEED, pitch=(G1 if src == 166 else (F1, F1, G1, F1, F1)[q]))
            st.copy((LEAD,), run, run, B + k, lanes=False, up=oct_)
            if two: st.twin(run, run, to=B + k, chord="F#m", up=oct_)
        for t in (LEAD, TWIN): st.lane(t, b4(10) - 0.05, 4, curve("fader", -0.25, [(0, 1), (1, 1)]))         # two voices up there are plenty
        for k in (5, 7, 8, 10):                      # the drums stay on top of the gallop
            for t in (HG, HB, HL): st.lane(t, b4(k) - 0.05, 4, curve("fader", -0.2, [(0, 1), (1, 1)]))
            st.room((~HG, ~HB, ~HL, ~LEAD, TWIN), B + k, 1, (0, 3, 6, 9, 12), 0.5, 0.3)
    # 9-12: the string held and chopped, faster every bar; over it the high note from the song, in two and three voices
    st.markers.append((B + CHOP, "chopped_under_long_notes"))
    d.land(s, B + CHOP, 1)
    for i, (p, rates) in enumerate(((G1, (2, 2, 3, 3)), (F1, (3, 3, 4, 4)), (A1, (4, 4, 6, 6)))):
        hit(b4(CHOP + i), 3.95, p, china=1); cut(b4(CHOP + i), rates); snare(CHOP + i, ghost=i == 2)
        for k in (1.5, 3): m.kick(b4(CHOP + i) + k, 0.85)
    for q in range(1, 12):
        if q % 4: st.brass.hit("china", b4(CHOP) + q, vel=0.55)
    hit(b4(CHOP + 3), 2, G1, "wow_2"); hit(b4(CHOP + 3) + 2, 2, F1, "wow_3"); snare(CHOP + 3); suck(b4(CHOP + 3) + 3, 1)
    for i, (n, p, lo, lo2) in enumerate(((4, 34, 29, 26), (4, 33, 28, 24), (2, 31, 28, 24), (2, 33, 28, 24), (2, 34, 29, 26), (2, 33, 28, 24))):    # G5 F#5 E5 F#5 G5 F#5
        b = b4(CHOP) + sum((4, 4, 2, 2, 2, 2)[:i])
        for tr, q in ((SG, p), (SG_TWIN, lo), (SG_TWIN2, lo2)):
            if tr == SG_TWIN2 and i < 1: continue
            st.own("sg_lead", tr, b, n, q); st.own("sg_lead_pick", tr, b, 0.012 / SPB, 0)
    # 13-16: half the speed again. One hit a bar, each doing one thing
    st.markers.append((B + SLAM, "slam_one_hit_a_bar"))
    d.land(s, B + SLAM, 1)
    for tr in (HG, HB): st.lane(tr, b4(SLAM), 23.9, curve("fader", 0.26, [(0, 1), (1, 1)]))
    d.trim(s, d.BASS, B + SLAM, 4, 2)
    hit(b4(SLAM), 4, G1, "wow_1", china=1); snare(SLAM)
    hand(b4(SLAM + 1), 4, F1, "growl_3"); snare(SLAM + 1)
    hit(b4(SLAM + 2), 2, A1, "sway_3", china=1); hit(b4(SLAM + 2) + 2, 2, G1, "dive"); snare(SLAM + 2, ghost=True)
    m.kick(b4(SLAM + 3)); hit(b4(SLAM + 3), 0.4, F1, kick=False); suck_from = b4(SLAM + 3) + 1                # a hole; the string breathes in
    hit(suck_from, 3, F1, kick=False, low=False, china=0); suck(suck_from, 3, struck=False)
    st.markers.append((B + SLAM + 4, "end"))
    st.copy((16,), 181, 181, B + SLAM + 4)
    d.land(s, B + SLAM + 4, 1); hit(b4(SLAM + 4), 7, F1, "dive", china=1)
    for a, n, hs in ((1, 3, (0, 8)), (4, 1, (0, 3, 8)), (6, 1, (0, 3, 8)), (9, 1, (0, 3, 8)), (11, 1, (0, 8))) if x else ((0, 4, (0, 8)), (4, 3, (0, 3, 8))): st.room((~HG, ~HB, ~HL, d.BASS), B + a, n, hs, 0.35, 0.3)
    if x: st.room((~LEAD,), B + 9, 1, (0, 8), 0.35, 0.3)
    for a, n, hs in ((CHOP, 3, (0, 6, 8)), (CHOP + 3, 1, (0, 8)), (SLAM, 3, (0, 8))): st.room((~HG, ~HB, ~HL, d.BASS), B + a, n, hs, 0.35, 0.3)
    st.room((~SG, SG_TWIN, SG_TWIN2), B + CHOP, 4, (0, 6, 8), 0.4, 0.4)
    return st


def whole():
    """wip_x: all of wip_ix, with the three sections where they belong. 213 bars become 231"""
    st = Study("x", "wip_x", 1, 0, [], whole=True)
    def as_is(a, b, to): st.copy(range(17), a, b, to, twins=False)
    def level(a, n, **db):                           # the studies' own faders, as trims: here they share one set of tracks
        for k, v in db.items(): d.trim(st.s, dict(sub=d.SUB, bass=d.BASS, heavy=dm.HEAVY, wall=dm.WALL)[k], a, n, v)
    as_is(1, 141, 0)
    st.place(141, 142, [("F#m", "F#m")] * 4 + ["F#m", "G", "F#m", "F#m", "Em", "F#m", "F#m", "F#m", "Em", "F#m", "F#m", "F#m", "Em", "F#m", ("G", "F#m"), "F#m", "G"])
    handoff(st); level(141, 21, sub=-2.7, bass=2.3, heavy=2.85, wall=1)
    as_is(163, 180, 162)
    st.place(180, 181, []); brutal(st); level(180, 22, sub=-1.9, bass=2.5)
    as_is(183, 192, 201)
    st.place(211, 193, ["D", "Em", "A", "F#m"] * 4 + ["Bm", "A", "G", "F#m"]); finale(st)
    new = lambda t: t if t < 141 * BAR else t + 18 * BAR if t > 182 * BAR else t      # wip_ix's markers and loop, moved with their bars
    st.markers += [(new(float(p[1])) / BAR, p[2]) for p in st.src if p[0] == "marker"]
    st.loopr = [["loopr", *(f"{new(float(v)):.4f}" for v in p[1:3])] for p in st.src if p[0] == "loopr"]
    return st


if __name__ == "__main__":
    out = os.environ.get("DUB_OUT", ROOT)
    for k, f in (("handoff", handoff), ("finale", finale), ("brutal", brutal), ("x", whole)):
        if any(a in ("handoff", "finale", "brutal", "x") for a in sys.argv[1:]) and k not in sys.argv: continue
        path = os.path.join(out, "wip_x.sfx" if k == "x" else f"ix_{k}.sfx")
        if os.path.exists(path) and "--force" not in sys.argv: print(f"{path} is there already, maybe with edits in it: --force writes over it"); continue
        f().write(path)
