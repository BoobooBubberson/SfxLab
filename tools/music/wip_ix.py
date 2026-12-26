#!/usr/bin/env python3
"""wip_ix from wip_viii_gallop (2026-12-23): python3 tools/music/wip_ix.py [--force]

Ferris's list: bass_low back under the whole bass and next to it; lead_chords and sg_clean into sg_lead; aria into voices; the
nylon+bell track into nylon_room. 21 tracks become 17. Merged notes keep the loudness they had. Won't overwrite wip_ix without --force.
"""
import collections, os, sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
BAR = 240 / 132
MERGE = {2: 3, 4: 3, 15: 14, 13: 20}                         # old track -> the old track it joins
ORDER = [0, 1, 3, 19, 5, 6, 18, 7, 8, 9, 10, 11, 12, 20, 14, 16, 17]   # old tracks, in their new places
BASS, LOW, LEAD = 6, 18, 3
CLEAN_LANE = 0.46                                            # sg_lead's fader in bars 193-200, for sg_clean's old loudness (measured)
LOW_VOL = 0.14
EASE = [(131, 137, 0.7), (155, 172, 0.8), (193, 200, 0.8)]    # low layer's level where it came out heavier than the rest


def root(ps):
    """the note a low chord stands on: a fourth is an upside-down fifth, so its upper note"""
    lo = min(ps); iv = {round(p - lo) for p in ps}
    return lo + 5 if 5 in iv and 7 not in iv else lo


def fold(p):
    """into the octave above the kick, 69 to 131 Hz: the same register the low layer has in 103-130"""
    while p > 3: p -= 12
    while p < -8: p += 12
    return p


def key(t, k, d=None):
    return next((float(x.split("=", 1)[1]) for x in t[7:] if x.startswith(k + "=")), d)


def setk(t, **kw):
    return t[:7] + [f"{k}={v:.5f}" for k, v in kw.items()] + [x for x in t[7:] if x.split("=", 1)[0] not in kw]


def lane(track, b0, b1, depth):
    s, d = (b0 - 1) * BAR, (b1 - b0 + 1) * BAR
    r = 0.02 / d
    return f"lane {track} {s:.4f} {d:.4f} fader/{depth:.5f}/0/-/0:0;{r:.5f}:1;{1 - r:.5f}:1;1:0"


def build(src):
    lines = open(src).read().splitlines()
    head = [l for l in lines if l and not l.startswith("clip ")]
    clips = [l.split() for l in lines if l.startswith("clip ")]
    inst = {}
    for l in head:
        if l.startswith("inst "):
            t = l.split(); inst[t[1]] = [None] * 7 + t[3:]      # so key() finds its values
    vol = {int(l.split()[1]): float(l.split()[2]) for l in head if l.startswith("track ")}
    new = {o: i for i, o in enumerate(ORDER)}

    # the low layer: one note at a time under every bass note outside the bars that have it
    starts = collections.defaultdict(list)
    for t in clips:
        if int(t[3]) == BASS and not t[1].endswith("_pick") and t[1] != "lead_guitar" and not 103 <= int(float(t[4]) / BAR + .02) + 1 <= 130:
            starts[round(float(t[4]), 2)].append(t)
    ks, low = sorted(starts), []
    for i, k in enumerate(ks):
        g = starts[k]
        end = max(float(t[4]) + float(t[5]) for t in g)
        if i + 1 < len(ks): end = min(end, ks[i + 1])
        p = fold(root([key(t, "pitch", key(inst.get(t[1], []), "pitch", 0.0)) for t in g]))
        if end - k > 0.03:
            b = int(k / BAR + .02) + 1
            v = key(inst['bass_low'], 'level') * next((e for a, z, e in EASE if a <= b <= z), 1)
            low.append(setk(["clip", "bass_low", "9", str(LOW), g[0][4], f"{end - k:.4f}", "1207"], pitch=p, release=0.03, level=v))

    every = sorted([t for t in clips if t[1] == "bass_low"] + low, key=lambda t: float(t[4]))
    for t, n in zip(every, every[1:]):
        gap = float(n[4]) - float(t[4])
        if float(t[5]) > gap > 0.03: t[5] = f"{gap:.4f}"
    out = []
    for t in clips + low:
        tr = int(t[3])
        if tr in (15, 13):                                   # no amp or compressor on either side: the fader is just a level
            t = setk(t, level=key(t, "level", key(inst.get(t[1], []), "level")) * vol[tr] / vol[MERGE[tr]])
        t = list(t); t[3] = str(new[MERGE.get(tr, tr)])
        df = key(t, "duck_from", 0)
        if df >= 1:
            t = setk(t, duck_from=new[MERGE.get(int(df) - 1, int(df) - 1)] + 1)
        out.append(t)
    out.sort(key=lambda t: float(t[4]))

    per, rest = collections.defaultdict(list), []
    for l in head:
        t = l.split()
        if t[0] in ("track", "amp", "comp", "eq", "guitar", "lane") and t[1] != "all":
            o = int(t[1])
            if o in MERGE: continue
            if t[0] == "lane" and o == LOW and t[2] == "72.7273": continue   # +78% from when the layer was silent
            if t[0] == "track" and o == LOW: t[2] = str(LOW_VOL)
            t[1] = str(new[o]); per[t[0]].append(" ".join(t))
            if per[t[0]][-1:] and not any(x == "@" + t[0] for x in rest): rest.append("@" + t[0])
        elif t[0] == "inst":
            for i, x in enumerate(t):
                if x.startswith("duck_from=") and float(x[10:]) >= 1:
                    o = int(float(x[10:])) - 1; t[i] = f"duck_from={new[MERGE.get(o, o)] + 1:.5f}"
            rest.append(" ".join(t))
        else: rest.append(l)
    if CLEAN_LANE: per["lane"].append(lane(new[LEAD], 193, 200, CLEAN_LANE))
    res = []
    for l in rest:
        if l.startswith("@"):
            res += per[l[1:]] if l == "@lane" else sorted(per[l[1:]], key=lambda x: int(x.split()[1]))
        else: res.append(l)
    return "\n".join(res + [" ".join(t) for t in out]) + "\n"


if __name__ == "__main__":
    p = os.path.join(ROOT, "projects", "struggle", "wip_ix.sfx")
    if os.path.exists(p) and "--force" not in sys.argv: sys.exit(f"exists, left alone (--force to rewrite): {p}")
    text = build(os.path.join(ROOT, "projects", "struggle", "wip_viii_gallop.sfx"))
    open(p, "w").write(text)
    print("wrote", p)
