#!/usr/bin/env python3
"""Room in bars 103-130 of wip_viii (2026-12-23): python3 tools/music/make_room.py [--force]

Reads projects/struggle/wip_viii.sfx (never written) and writes three versions of the song, changed in those bars only:

  wip_viii_room      the same rhythms. Chords and bass lined up with the melody, the bass's bottom back an octave above
                     the kick's, guitar and nylon on tracks of their own with an EQ each, nylon and voices dipping under the guitar.
  wip_viii_stalk     that, with new bass and drums in 108-128: 3+3+4 with holes, nothing on the snare.
  wip_viii_gallop    that, with stalk up to the guitar's entry (117) and a palm-mute gallop after it.

Won't overwrite a version that exists without --force: they may have been edited by hand since.
Bars count from 1, steps are sixteenths from 0, pitch 0 is A2 (110 Hz).
"""
import os, re, sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
BAR = 240 / 132
STEP = BAR / 16
GTR0, BASS, KICK, SNARE, HATS, CYM, TOMS, NYLON0, VOICES, LOW = 4, 6, 7, 8, 9, 10, 11, 13, 14, 18
GTR, NYLON = 19, 20                                  # new tracks, so the rest of the song keeps its own settings
B1, Cs, D, E, Fs, G, A = -22, -20, -19, -17, -15, -14, -12
KIT = {
    "kick": (KICK, [("mk_kick", 0.26), ("mk_kick_knock", 0.08), ("mk_kick_beater", 0.03)]),
    "snare": (SNARE, [("mk_snare", 0.2735), ("mk_snare_body", 0.1641), ("mk_snare_crack", 0.0365)]),
    "hat": (HATS, [("brass_hat", 0.24), ("brass_hat_body", 0.24), ("brass_hat_air", 0.141), ("brass_hat_stick", 0.03)]),
    "open": (CYM, [("brass_open_hat", 0.3409), ("brass_open_hat_body", 0.3409), ("brass_open_hat_air", 0.3409), ("brass_open_hat_stick", 0.03)]),
}
# the bass's root in each rewritten bar, and where its last pickup leans
ROOTS = {108: (Fs, Fs), 109: (G, G), 110: (A, A), 111: (Fs, Fs), 112: (E, E), 113: (Fs, Cs), 114: (Fs, Fs), 115: (G, G), 116: (A, E),
         117: (Fs, Cs), 118: (Fs, Cs), 119: (G, E), 120: (Fs, Fs), 121: (G, G), 122: (Fs, A), 123: (Fs, A), 124: (A, A), 125: (E, E),
         126: (Fs, Cs), 127: (Fs, Fs), 128: (Fs, E)}
STALK = [dict(kick=[0, 3, 10], bass=[(0, 2.5), (3, .9), (6, 1.8), (10, 1.8), (14, 1.8)]),
         dict(kick=[0, 6, 11], bass=[(0, 3.5), (6, 1.8), (10, .9), (11, .9), (14, .9), (15, .9)])]
GALLOP = [dict(kick=[0, 3, 6, 10], bass=[(0, .9), (2, .9), (3, .9), (6, .9), (7, .9), (8, 1.8), (10, .9), (11, .9), (14, .9), (15, .9)]),
          dict(kick=[0, 3, 7, 10, 14], bass=[(0, .9), (2, .9), (3, .9), (6, .9), (7, .9), (10, 1.8), (14, .9), (15, .9)])]


def bar_step(t):
    s = t / STEP
    b = int((s + 0.1) // 16)
    return b + 1, s - b * 16


def at(bar, step):
    return (bar - 1) * BAR + step * STEP


def setp(t, **kw):
    """a clip's tokens with keys changed or added"""
    head, rest = t[:7], [x for x in t[7:] if x.split("=", 1)[0] not in kw]
    return head + [f"{k}={v:.5f}" for k, v in kw.items()] + rest


def getp(t, k="pitch"):
    return next((float(x.split("=", 1)[1]) for x in t[7:] if x.startswith(k + "=")), None)


def build(src, groove):
    lines = open(src).read().splitlines()
    inst = {l.split()[1]: l.split() for l in lines if l.startswith("inst ")}
    level = {n: next(float(x[6:]) for x in t if x.startswith("level=")) for n, t in inst.items()}
    head = [l for l in lines if l and not l.startswith("clip ")]
    clips = [l.split() for l in lines if l.startswith("clip ")]
    seed = [90210]

    def new(name, track, bar, step, dur, **kw):
        seed[0] += 7
        return setp(["clip", name, inst[name][2], str(track), f"{at(bar, step):.4f}", f"{dur:.4f}", str(seed[0])], **kw)

    def hit(kind, bar, step, vol=1.0, **kw):
        tr, parts = KIT[kind]
        return [new(n, tr, bar, step, d, level=level[n] * vol, **kw) for n, d in parts]

    # nylon by bar, copied before anything moves: bars 121-127 take the chords the same melody had in 105-111
    bars = {}
    for t in clips:
        if int(t[3]) == NYLON0:
            bars.setdefault(bar_step(float(t[4]))[0], []).append(t)
    out = []
    for t in clips:
        tr, (b, s) = int(t[3]), bar_step(float(t[4]))
        if not 103 <= b <= 130:
            out.append(t); continue
        if tr == NYLON0:
            continue
        if groove and 108 <= b <= 128 and tr in (BASS, KICK, SNARE, HATS, CYM, TOMS):
            continue
        if tr == GTR0:
            t = t[:3] + [str(GTR)] + t[4:]
        if tr == VOICES:
            t = setp(t, duck=0.12, duck_from=GTR + 1)
        if tr == TOMS and t[1] == "studio_tom":       # its ring sat on the bass's strongest partials, a sixteenth after every kick
            t = setp(t, pitch=(getp(t) if getp(t) is not None else 3.0248) + 5, level=level["studio_tom"] * 0.7)
        if tr == BASS and t[1] == "sg_chug":
            p = getp(t)
            want = {108: Fs, 109: G, 110: A, 115: G}.get(b, G if b == 119 and s < 1 else p)
            t = setp(t, pitch=want)
            low = ["clip", "bass_low", inst["bass_low"][2], str(LOW)] + t[4:6] + [str(1207 + b)]
            out.append(setp(low, pitch=want + 12, release=0.03))
        out.append(t)
    for b in range(103, 131):
        frm = b - 16 if 121 <= b <= 127 else b
        for t in bars.get(frm, []):
            u = t[:3] + [str(NYLON)] + [f"{float(t[4]) + (b - frm) * BAR:.4f}"] + t[5:]
            strum = groove and 117 <= b <= 125
            if strum:
                continue
            kw = dict(pan=-0.35)
            if b >= 117:
                kw.update(duck=0.25, duck_from=GTR + 1)
            out.append(setp(u, **kw))
        if groove and 117 <= b <= 125:                # one rolled chord a bar under the guitar, as bars 118 and 122 had already
            ch = {G: (-2, 5, 10, 14, 17), A: (0, 7, 12, 16, 19), Fs: (-3, 4, 9, 12, 16)}
            c = ch[{117: Fs, 118: Fs, 119: G, 120: A, 121: G, 122: A, 123: Fs, 124: Fs, 125: G}[b]]
            for i, p in enumerate(c):
                out.append(new("nylon", NYLON, b, i * 0.5, BAR - i * 0.5 * STEP - 0.02, pitch=p, pan=-0.35, duck=0.2, duck_from=GTR + 1))
    if groove:
        for b in range(108, 129):
            pat = (GALLOP if groove == "gallop" and b >= 117 else STALK)[b % 2]
            full = b >= 117
            root, lean = ROOTS[b]
            for s in pat["kick"]:
                out += hit("kick", b, s, 1.0 if s == 0 else 0.85)
            for s in (4, 12):
                out += hit("snare", b, s)
            if b % 2:
                out += hit("snare", b, 9, 0.22)       # a ghost
            for s, n in pat["bass"]:
                p = lean if s >= 14 else root
                v = 1.0 if s in pat["kick"] else 0.82
                out.append(new("sg_chug", BASS, b, s, n * STEP, pitch=p, level=level["sg_chug"] * v) + ["crv=-"])
                out.append(new("sg_chug_pick", BASS, b, s, 0.012, pitch=p + 1, level=level["sg_chug_pick"] * v))
                out.append(new("bass_low", LOW, b, s, n * STEP, pitch=p + 12, release=0.03, level=level["bass_low"] * v))
            opened = b % 4 == 3
            for s, v in ((0, .45), (2, 1), (6, .9), (8, .45), (10, 1), (14, .9)) + (((7, .3), (15, .3)) if full else ()):
                if not (opened and s >= 14):
                    out += hit("hat", b, s, v)
            if opened:
                out += hit("open", b, 14, 0.8)
            if b in (116, 120, 128):                  # fills leave the snare's place alone too
                for i, s in enumerate((13, 14, 15)):
                    v = 0.75 + 0.1 * i
                    out.append(new("studio_tom", TOMS, b, s, 0.3, pitch=10 - 3 * i, level=level["studio_tom"] * v))
                    out.append(new("studio_tom_stick", TOMS, b, s, 0.03))
            if b in (117, 121, 125):
                for t in clips:                       # every layer of a crash the song has already, moved to the downbeat
                    if t[1].startswith("brass_crash") and abs(float(t[4]) - at(125, 4)) < 0.01:
                        out.append(t[:4] + [f"{at(b, 0):.4f}"] + t[5:])
    res = []
    for l in head:
        if re.match(r"track \d+ ", l) and l.split()[1] in (str(LOW), str(GTR), str(NYLON)):
            continue                                  # rewritten below
        res.append(l)
        if l.startswith("amp 4 "):
            res.append(l.replace("amp 4 ", f"amp {GTR} ", 1))
        if l.startswith("comp 4 "):
            res.append(l.replace("comp 4 ", f"comp {GTR} ", 1))
    vol = {int(l.split()[1]): l.split()[2] for l in head if l.startswith("track ")}
    i = max(k for k, l in enumerate(res) if l.startswith("track ")) + 1
    res[i:i] = [f"track {LOW} {0.14 if groove else 0.1} 0 name=bass_low", f"track {GTR} {vol[GTR0]} 0 name=guitar_room", f"track {NYLON} {float(vol[NYLON0]) * 1.18:.3f} 0 name=nylon_room"]
    i = max(k for k, l in enumerate(res) if l.startswith("eq ")) + 1
    res[i:i] = [f"eq {LOW} lowcut=36 low=-3 lowf=58 b1=0 b1f=300 b1q=0.8 b2=0 b2f=2500 b2q=1 high=0 highf=6000",
                f"eq {GTR} lowcut=150 low=0 lowf=100 b1=-4 b1f=380 b1q=0.7 b2=2 b2f=2200 b2q=0.8 high=0 highf=6000",
                f"eq {NYLON} lowcut=140 low=0 lowf=100 b1=-1.5 b1f=450 b1q=0.7 b2=2.5 b2f=3500 b2q=0.6 high=0 highf=6000"]
    i = max(k for k, l in enumerate(res) if l.startswith("marker ")) + 1
    res[i:i] = [f"marker {at(103, 0):.4f} room", f"marker {at(117, 0):.4f} guitar"]
    out.sort(key=lambda t: float(t[4]))
    return "\n".join(res + [" ".join(t) for t in out]) + "\n"


if __name__ == "__main__":
    src = os.path.join(ROOT, "projects", "struggle", "wip_viii.sfx")
    for name, groove in (("room", None), ("stalk", "stalk"), ("gallop", "gallop")):
        p = os.path.join(ROOT, "projects", "struggle", f"wip_viii_{name}.sfx")
        if os.path.exists(p) and "--force" not in sys.argv:
            print("exists, left alone (--force to rewrite):", p); continue
        open(p, "w").write(build(src, groove))
        print("wrote", p)
