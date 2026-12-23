#!/usr/bin/env python3
"""The metal kits, brass and neon (2026-12-22), against the ones the lab had: one groove, only the cymbals change.

    python3 tools/music/metal_audition.py      # writes projects/metal_audition.sfx, kit_brass.sfx and kit_neon.sfx
"""
import os
from sfxsong import Song
from layer_kit import LayerKit, KITS
HERE = os.path.dirname(os.path.abspath(__file__))
BPM = 108


def groove(s, k, d, bar, ride):
    """two bars; k the metal, d the drums (the same all through)"""
    for b in (bar, bar + 1):
        for q, drum, v in ((0, "kick", 1), (1, "snare", .9), (1.75, "kick", .7), (2.5, "kick", .9), (3, "snare", 1)):
            d.hit(drum, b * 4 + q, vel=v)
        for i in range(8):
            last = b > bar and i == 7
            if ride: k.hit("ride", b * 4 + i / 2, vel=.8 if i % 2 == 0 else .5)
            else: k.hit("open_hat" if last else "hat", b * 4 + i / 2, vel=.9 if i % 2 == 0 else .55)
    if ride: k.hit("crash", bar * 4, vel=.9)


def audition():
    s = Song("Metal audition", BPM, seed=9, comment="the same groove with each kit's cymbals, then every new piece alone",
             tracks=[(0.8, 0, "drums"), (1.0, 0, "metal")])
    s.master(glue=-10, ratio=1, volume=4, warmth=0, ceiling=-1)
    d = LayerKit(s, KITS["studio"], tracks={"*": 0}, drums=["kick", "snare"])
    ks = {n: LayerKit(s, KITS[n], tracks={"*": 1}, prefix=n + "_", human=.2, drums=[x for x in KITS[n] if x not in ("kick", "snare", "tom", "clap", "rim", "cowbell")]) for n in ("studio", "brass", "tr", "neon")}
    bar = 0
    for ride in (False, True):
        for n in ("studio", "brass", "tr", "neon"):
            if ride and "ride" not in KITS[n]: continue
            s.marker(bar * 4, n + ("_ride_and_crash" if ride else "_hats")); groove(s, ks[n], d, bar, ride); bar += 2
    for n in ("brass", "neon"):
        for drum, layers in KITS[n].items():
            s.marker(bar * 4, n + "_" + drum)
            long = layers[0].len > 2
            for q, v in (((0, 1),) if long else ((0, 1), (1, .7), (2, .45), (3, .9))): ks[n].hit(drum, bar * 4 + q, vel=v)
            bar += 2 if long else 1
    return s


def kit(n):
    s = Song(f"Kit {n}", BPM, seed=4, comment="hats and cymbals, for any kit", tracks=[(1.0, 0, d) for d in KITS[n]])
    s.kit(n, n + "_"); k = LayerKit(s, KITS[n], tracks={d: i for i, d in enumerate(KITS[n])}, prefix=n + "_")
    s.choke(*[f"{n}_{d}" for d in ("hat", "half_hat", "open_hat", "pedal_hat") if d in KITS[n]])
    for i, d in enumerate(KITS[n]): k.hit(d, i * 4)
    return s


if __name__ == "__main__":
    for name, song in (("metal_audition", audition()), ("kit_brass", kit("brass")), ("kit_neon", kit("neon"))):
        with open(os.path.join(HERE, "..", "..", "projects", name + ".sfx"), "w") as f: song.write(f)
