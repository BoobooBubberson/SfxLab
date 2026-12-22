#!/usr/bin/env python3
"""A suggested mix of wip_v (2026-12-21): python3 tools/music/wip_v_mix.py SOURCE.sfx OUT.sfx

Reads the song, never writes it. What it changes, and the measurement behind each, is in the tables below: faders and
trims in dB relative to the source's own, track equalisers, a compressor on the snare, the bass amp's stereo width, and a click
on every kick (its only energy was at 40-60 Hz: nothing a small speaker plays). Notes and tones are left alone.
"""
import re, sys

BAR = 240 / 132
FADERS = {   # track: dB
    7: 0.5,    # kick: its click and its equaliser do the rest; more fader is only more 50 Hz, which the limiter pays for
    8: 2.0,    # snare: 14 dB under the mix (its compressor adds more)
    9: 7.0,    # hats: 23 dB under it, as good as not there
    10: 2.0,   # ride and pedal hat
    11: -1.0,  # toms were the loudest drum
}
TRIMS = [    # track, first bar, last bar, dB
    (0, 9, 16, -4.0),     # the lead comes in alone, 7 dB over the ocarina it follows
    (0, 17, 20, -2.0),
    (6, 41, 72, 5.0),     # the verse bass is 9 dB under the guitars
    (0, 137, 164, 2.5), (3, 133, 184, 2.5),   # the leads in the climax: 4 to 10 dB under the rest
    (0, 205, 212, 1.5),
]
EQS = {
    5: dict(lowcut=90, b1=-1.5, b1f=300, b1q=0.8, b2=-2, b2f=1900, b2q=0.7),   # heavy: 40 % of 1.6-2.5 kHz, where the leads speak
    6: dict(low=3, lowf=90, b1=-4, b1f=420, b1q=0.6),                        # bass: thick at 250-630 Hz, under the guitars
    7: dict(low=-2, lowf=50, b1=5, b1f=100, b1q=1, b2=4, b2f=3000, b2q=0.6),  # kick: less rumble, more knock and tick
    8: dict(b2=3, b2f=1800, b2q=0.7),                                        # snare: all body and air, a hole between
}
COMPS = {8: dict(thresh=-16, ratio=4, attack=3, release=90, makeup=6)}
AMPS = {6: dict(double=0.3)}   # the bass was spread wide: 1.6 dB of it goes in mono
CLICK = "tr_kick_click"
CLICK_LEVEL = 0.8


def num(v):
    return f"{v:.4f}".rstrip("0").rstrip(".")


def setkeys(line, kw):
    for k, v in kw.items():
        line = re.sub(rf"(\s{k}=)\S+", lambda m: m.group(1) + num(v), line)
    return line


def main():
    src, out = sys.argv[1:3]
    if src == out:
        sys.exit("the source is only read: name another file")
    lines = open(src).read().splitlines()
    if any(l.startswith("eq ") for l in lines):
        sys.exit("the source already has equalisers: this script starts from a song without any")
    res, clicks, last_track = [], [], 0
    for i, l in enumerate(lines):
        t = l.split()
        if not t:
            continue
        if t[0] == "track" and int(t[1]) in FADERS:
            t[2] = f"{min(1.25, float(t[2]) * 10 ** (FADERS[int(t[1])] / 20)):.3f}"
            l = " ".join(t)
        elif t[0] == "amp" and int(t[1]) in AMPS:
            l = setkeys(l, AMPS[int(t[1])])
        elif t[0] == "inst" and t[1] == "tr_kick_thump":   # the click: a 5 ms tick of filtered noise round 3 kHz
            keep = setkeys(l, dict(level=CLICK_LEVEL, attack=0.0005, release=0.012, cutoff=0.76, resonance=0.2, filter=1, color=0, decay=0.008, len=0.03))
            res.append(setkeys(keep, {"env>cut": 0, "mod_decay": 0}).replace("inst tr_kick_thump ", f"inst {CLICK} ", 1))
        elif t[0] == "clip" and t[1] == "tr_kick":
            v = re.search(r"\slevel=(\S+)", l)              # a ghost note's click is as much softer
            clicks.append(f"clip {CLICK} 2 {t[3]} {t[4]} 0.0300 {(int(t[6]) * 31 + 7) % 1000003}" + (f" level={num(float(v.group(1)) / KICK * CLICK_LEVEL)}" if v else ""))
        elif t[0] == "inst" and t[1] == "tr_kick":
            pass
        res.append(l)
    for tr, kw in EQS.items():
        res.append(f"eq {tr} " + " ".join(f"{k}={num(v)}" for k, v in kw.items()))
    for tr, kw in COMPS.items():
        res.append(f"comp {tr} " + " ".join(f"{k}={num(v)}" for k, v in kw.items()))
    for tr, a, b, db in TRIMS:                              # as the lab's trims: a flat fader lane, 20 ms at each end
        start, dur, d = (a - 1) * BAR, (b - a + 1) * BAR, 10 ** (db / 20) - 1
        e = 0.02 / dur
        res.append(f"lane {tr} {start:.4f} {dur:.4f} fader/{d:.5f}/0/-/0:0;{num5(e)}:1;{num5(1 - e)}:1;1:0")
    open(out, "w").write("\n".join(res + clicks) + "\n")
    print(f"{out}: {len(clicks)} kick clicks, {len(EQS)} equalisers, {len(TRIMS)} trims")


def num5(v):
    return f"{v:.5f}".rstrip("0").rstrip(".")


KICK = 0.5   # tr_kick's own level

if __name__ == "__main__":
    main()
