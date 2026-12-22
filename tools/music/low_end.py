#!/usr/bin/env python3
"""New low end for wip_v (2026-12-21): python3 tools/music/low_end.py MIX1.sfx MIX2.sfx AUDITION.sfx

Reads the first, writes the other two. What was measured in wip_v_mix1, and what this does about it:

  kick   tr_kick was a 50 Hz tone with no pitch drop that rang for a third of a second, so where hits are left to ring they join into
         a drone (the quick runs of the breakdown were already cut short: those lengths are kept).
         mk_kick falls from 220 to 55 Hz in 45 ms and is gone in 200 ms; mk_kick_knock and mk_kick_beater are what small speakers play.
  bass   two notes a fourth apart at 69 and 92 Hz through one distorted amp (they beat 23 times a second), each ringing into the
         next, and the amp's cab took the bottom away. Now one note at a time (the chord's root), in two layers: bass_low, clean
         and mono on its own track, ducked by the kick; and the old sound above 150 Hz, where it can be wide.
  snare  a longer body with a pitch drop, more wires, some room.
The audition plays old then new, one drum at a time, then together, a marker on each.
"""
import re, sys

BAR = 240 / 132
KICK, SNARE, BASS, LOW = 7, 8, 6, 18
EQS = {
    BASS: dict(lowcut=150, b1=-3, b1f=300, b1q=0.8, b2=4, b2f=1100, b2q=0.6),
    LOW: dict(lowcut=36, low=-3, lowf=58),                 # its 46 and 49 Hz notes against its 92 and 98
    KICK: dict(lowcut=32, b1=-3, b1f=320, b1q=0.9, b2=5, b2f=3000, b2q=0.6),
    SNARE: dict(lowcut=110, b1=-3, b1f=400, b1q=0.9, b2=3, b2f=2200, b2q=0.7),
}
AMPS = {BASS: dict(double=0.6)}
FADERS = {KICK: 0.727, SNARE: 0.70, BASS: 0.62}
LOW_FADER = 0.15   # under the kick, not over it: at 0.40 it was 10 dB more bottom than the song had


def f(v):
    return f"{v:.5f}".rstrip("0").rstrip(".") if isinstance(v, float) else str(v)


def clone(line, name, kw, crv=None):
    """an inst line under another name, keys changed or added"""
    t = [x for x in line.split() if not x.startswith("crv=")]
    t[1] = name
    kv = dict(x.split("=", 1) for x in t[3:])
    kv.update({k: f(v) for k, v in kw.items()})
    return " ".join(t[:3] + [f"{k}={v}" for k, v in kv.items()] + ([f"crv={crv}"] if crv else []))


def root(ps):
    """the note a low chord stands on: a fourth is an upside-down fifth, so its upper note"""
    lo = min(ps)
    iv = {round(p - lo) for p in ps}
    return lo + 5 if 5 in iv and 7 not in iv else lo


def pitch(t):
    return next((float(x[6:]) for x in t if x.startswith("pitch=")), 0.0)


def key(l, k):
    return float(re.search(rf"\s{k}=(\S+)", l).group(1))


def convert(lines):
    inst = {l.split()[1]: l for l in lines if l.startswith("inst ")}
    tone, noise = inst["tr_kick"], inst["tr_kick_click"]
    quiet = dict(pitch_swp=0, drive=0, fm_depth=0, bank=0, decay=0.1, release=0.02, attack=0.001, mod_decay=0)
    new = [
        clone(tone, "mk_kick", {**quiet, "level": 0.62, "pitch": -12, "drive": 0.12, "decay": 0.075, "release": 0.05, "len": 0.26}, "pitch/24/0.045/-/0:1;0.15:0.55;0.4:0.2;1:0"),
        clone(tone, "mk_kick_knock", {**quiet, "level": 0.30, "pitch": 3, "decay": 0.018, "len": 0.08}, "pitch/14/0.02/-/0:1;0.3:0.4;1:0"),
        clone(noise, "mk_kick_beater", dict(level=0.9, attack=0.0005, cutoff=0.78, decay=0.006, release=0.01, len=0.03)),
        clone(inst["studio_snare"], "mk_snare", dict(level=0.70, decay=0.085, release=0.08, reverb=0.22, len=0.30)),
        clone(tone, "mk_snare_body", {**quiet, "level": 0.60, "pitch": 9.5, "drive": 0.1, "decay": 0.05, "release": 0.04, "len": 0.18}, "pitch/10/0.03/-/0:1;0.3:0.4;1:0"),
        clone(inst["studio_snare_crack"], "mk_snare_crack", dict(level=0.75, decay=0.010, len=0.04)),
        clone(inst["sg_chug"], "bass_low", dict(level=0.8, attack=0.004, release=0.03, wave_1=3, wave_2=2, mix=0.3, detune=0, interval=0, noise=0, cutoff=0.45, cutoff_swp=0,
              key_track=0, resonance=0, drive=0.35, decay=0.5, sus_level=0.6, env_curve=0, echo=0, reverb=0, mod_decay=0, duck=0.75, duck_from=KICK + 1)),
    ]
    LEN = {"mk_kick": 0.26, "mk_kick_knock": 0.08, "mk_kick_beater": 0.03, "mk_snare": 0.30, "mk_snare_body": 0.18, "mk_snare_crack": 0.04}
    LVL = {n.split()[1]: key(n, "level") for n in new}
    out, bass, hits = [], [], {KICK: [], SNARE: []}
    for l in lines:
        t = l.split()
        if not t:
            continue
        if t[0] == "clip" and int(t[3]) == BASS:
            bass.append(t)
        elif t[0] == "clip" and (t[1].startswith("tr_kick") or t[1].startswith("studio_snare")):
            if t[1] in ("tr_kick", "studio_snare"):
                hits[int(t[3])].append((t, key(l, "level") / key(inst[t[1]], "level") if " level=" in l else 1.0))
        elif t[0] == "track" and int(t[1]) in FADERS:
            t[2] = f(FADERS[int(t[1])]); out.append(" ".join(t))
        elif t[0] == "track" and int(t[1]) == LOW:
            out.append(f"track {LOW} {LOW_FADER} 0 name=bass_low")
        elif t[0] == "amp" and int(t[1]) in AMPS:
            for k, v in AMPS[int(t[1])].items():
                l = re.sub(rf"(\s{k}=)\S+", rf"\g<1>{v}", l)
            out.append(l)
        elif t[0] == "eq" and int(t[1]) in EQS:
            pass
        else:
            out.append(l)
    first = next(i for i, l in enumerate(out) if l.startswith("clip "))
    out[first:first] = new
    for tr, kw in EQS.items():
        out.append(f"eq {tr} " + " ".join(f"{k}={v}" for k, v in kw.items()))
    for l in list(out):                                    # the low layer follows the bass's trims
        if l.startswith(f"lane {BASS} "):
            out.append(l.replace(f"lane {BASS} ", f"lane {LOW} ", 1))
    for tr, head in ((KICK, "mk_kick"), (SNARE, "mk_snare")):
        for t, v in hits[tr]:
            for n in (head, *(k for k in LEN if k.startswith(head + "_"))):
                typ = next(x for x in new if x.split()[1] == n).split()[2]
                out.append(f"clip {n} {typ} {tr} {t[4]} {min(LEN[n], float(t[5]) if head == "mk_kick" else 9):.4f} {t[6]}" + (f" level={f(v * LVL[n])}" if v != 1 else ""))
    # the bass, one note at a time
    bass.sort(key=lambda t: float(t[4]))
    groups = []
    for t in bass:
        if groups and float(t[4]) - float(groups[-1][0][4]) < 0.025:
            groups[-1].append(t)
        else:
            groups.append([t])
    for i, g in enumerate(groups):
        notes = [t for t in g if not t[1].endswith("_pick")]
        if not notes:
            out += [" ".join(t) for t in g]
            continue
        r, start = root([pitch(t) for t in notes]), max(float(t[4]) for t in g)
        nxt = float(groups[i + 1][0][4]) if i + 1 < len(groups) else 1e9
        keep = min(notes, key=lambda t: abs(pitch(t) - r))
        dur = min(float(keep[5]), nxt - start - 0.002)
        picks = [t for t in g if t[1].endswith("_pick")]
        for t in [keep] + picks[:1]:
            t = list(t)
            t[4], t[5] = f"{start:.4f}", f"{min(float(t[5]), dur):.4f}"
            out.append(" ".join(t))
        p = pitch(keep)
        low = [(p, 1.0)] if p > -12.5 else [(p, 0.35), (p + 12, 0.7)]   # under 52 Hz: mostly its octave, or it is held pressure more than a note
        for q, v in low:
            out.append(f"clip bass_low 9 {LOW} {start:.4f} {dur:.4f} 1207 pitch={f(q)}" + (f" level={f(v * LVL['bass_low'])}" if v != 1 else ""))
    return out


def audition(old, new):
    """each part from the same bars of both mixes, old then new"""
    OLD, NEW = {KICK: 0, SNARE: 1, BASS: 2}, {KICK: 3, SNARE: 4, BASS: 5, LOW: 6}
    LABEL = {0: "kick_old", 1: "snare_old", 2: "bass_old", 3: "kick_new", 4: "snare_new", 5: "bass_new", 6: "bass_low"}
    head = [l for l in new if l.split()[0] not in ("clip", "track", "amp", "comp", "eq", "lane", "guitar", "marker", "master", "inst")]
    names = {}
    for l in old + new:
        if l.startswith("inst "):
            names[l.split()[1]] = l
    out = head + [re.sub(r"duck_from=8\b", "duck_from=4", l) if l.startswith("inst bass_low ") else l for l in names.values()]
    body = []
    for src, tm in ((old, OLD), (new, NEW)):
        for l in src:
            t = l.split()
            if t[0] in ("track", "amp", "comp", "eq") and int(t[1]) in tm:
                t[1] = str(tm[int(t[1])])
                if t[0] == "track":
                    t = t[:4] + [f"name={LABEL[int(t[1])]}"]
                (out if t[0] == "track" else body).append(" ".join(t))
    steps = [("kick", 165, {KICK}), ("snare", 149, {SNARE}), ("bass", 113, {BASS, LOW}), ("bass_2", 169, {BASS, LOW}), ("together_verse", 113, {KICK, SNARE, BASS, LOW}), ("together_breakdown", 165, {KICK, SNARE, BASS, LOW})]
    at = 0
    for name, bar, trs in steps:
        for tag, src, tm in (("old", old, OLD), ("new", new, NEW)):
            body.append(f"marker {at * BAR:.4f} {name}_{tag}")
            for l in src:
                t = l.split()
                if t[0] == "clip" and int(t[3]) in trs and (bar - 1) * BAR - 0.01 <= float(t[4]) < (bar + 1) * BAR - 0.01:
                    t[3] = str(tm[int(t[3])])
                    t[4] = f"{max(0, float(t[4]) - (bar - 1) * BAR + at * BAR):.4f}"
                    body.append(" ".join(t))
            at += 2
        at += 1
    return out + body


def main():
    src, mix, aud = sys.argv[1:4]
    if src in (mix, aud):
        sys.exit("the source is only read: name other files")
    old = [l for l in open(src).read().splitlines() if l.strip()]
    if not any(l.startswith("track 18 ") for l in old):
        old.append("track 18 1.000 0")
    new = convert(old)
    open(mix, "w").write("\n".join(new) + "\n")
    open(aud, "w").write("\n".join(audition(old, new)) + "\n")
    print(f"{mix}: {sum(l.startswith('clip bass_low') for l in new)} low notes; {aud}: {sum(l.startswith('clip') for l in audition(old, new))} clips")


if __name__ == "__main__":
    main()
