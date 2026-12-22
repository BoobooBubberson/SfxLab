#!/usr/bin/env python3
"""wip_v_mix3 from wip_v_mix2 (2026-12-21): python3 tools/music/space_mix.py MIX2.sfx MIX3.sfx

An echo in time and a room that keeps out of the way, and the breakdown given some air: from bar 163 the 2-5 kHz of the mix never let
up (it moved 4 dB, where the verse and the climax move 5 to 11), most of it sg_lead, which mix1 had turned up there as well.
"""
import re, sys

BAR = 240 / 132
Q = 60 / 132
SPACE = dict(echo_left=0.75 * Q, echo_right=1.0 * Q, repeats=0.35, echo_dark=4500, echo_thin=300, echo_level=-2, echo_duck=0.5,
             room_pre=25, room_length=1.5, room_damp=0.4, room_thin=220, room_level=0, room_duck=0.35)
ECHO = {"lead_sing": 0.22, "lead_sigh": 0.22, "sg_lead_held": 0.18}   # the leads had none
EQ = {3: dict(b1=-3, b1f=3200, b1q=0.7, high=-2, highf=6000)}            # sg_lead: its amp has treble and presence all the way up
TRIMS = [(3, 163, 184, -2.5)]                                            # takes mix1's lift off again there


def n(v):
    return f"{v:.5f}".rstrip("0").rstrip(".")


def main():
    src, out = sys.argv[1:3]
    if src == out:
        sys.exit("the source is only read: name another file")
    res = []
    for l in open(src).read().splitlines():
        t = l.split()
        if t and t[0] == "inst" and t[1] in ECHO:
            l = re.sub(r"(\secho=)\S+", lambda m: m.group(1) + n(ECHO[t[1]]), l)
        if t and (t[0] == "space" or t[0] == "eq" and int(t[1]) in EQ):
            sys.exit(f"the source already has: {l[:60]}")
        res.append(l)
    res.append("space " + " ".join(f"{k}={n(v)}" for k, v in SPACE.items()))
    res += [f"eq {tr} " + " ".join(f"{k}={n(v)}" for k, v in kw.items()) for tr, kw in EQ.items()]
    for tr, a, b, db in TRIMS:
        start, dur, d = (a - 1) * BAR, (b - a + 1) * BAR, 10 ** (db / 20) - 1
        e = 0.02 / dur
        res.append(f"lane {tr} {start:.4f} {dur:.4f} fader/{d:.5f}/0/-/0:0;{n(e)}:1;{n(1 - e)}:1;1:0")
    open(out, "w").write("\n".join(res) + "\n")
    print(out)


if __name__ == "__main__":
    main()
