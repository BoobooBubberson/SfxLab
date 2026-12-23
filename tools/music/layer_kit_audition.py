#!/usr/bin/env python3
"""The layered kits (layer_kit.py) in one groove, against the noise kit.

    python3 tools/music/layer_kit_audition.py --ab > projects/kit_ab.sfx     # the A/B: one groove, five ways
    python3 tools/music/layer_kit_audition.py --kits                         # projects/kit_<name>.sfx for each kit
    python3 tools/music/layer_kit_audition.py --list                         # the A/B's running order

The groove is eight bars at 100 BPM: four of a backbeat with 16th hats, ghost snares, an open hat choked by
the next closed one and a tom fill, then four on the ride with clap, rim, shaker and cowbell, ending on a crash.
Every hit carries a velocity; the 'flat' pass plays the same notes all at full velocity.

Each kit project holds the kit's instruments, named `<kit>_<drum>[_<layer>]` with a `kit <kit> <kit>_` line, and the
groove on one track per drum. Open one and ctrl+J: the pads are the kit, each drum with its layers.
`./sfxlab --bank projects/kit_studio.sfx` puts the kit in the instrument bank (ctrl+I > add from the bank > kits).
"""
import sys
from sfxsong import Song
from layer_kit import LayerKit, KITS, ORDER
from noise_kit import Kit as NoiseKit

BPM = 100
BAR = 4.0
SEC = 8 * BAR + 4          # beats per A/B section (the groove plus the crash ringing out)

# levels matched by rendering each pass alone (RMS over the groove), so the A/B is about the sound, not loudness
GAIN = {"studio": 1.0, "tr": 1.0, "foundry": 1.0}
# the A/B's track volumes on top: each pass at about -20 dB RMS over its groove (measured 2026-12-08)
AB_VOL = [1.46, 0.87, 1.12, 0.68, 0.93]


def steps(pattern, vels):
    """'x.x.' style: x a hit at the vel given for that step (vels: one per step, or a default)."""
    return [(i, vels[i] if isinstance(vels, list) else vels) for i, ch in enumerate(pattern) if ch != "."]


def groove(play):
    """play(drum, beat, vel, **kw). Bars 0-3 backbeat, 4-7 ride section, a crash at bar 8."""
    hatv = [0.85, 0.35, 0.6, 0.38] * 4
    for b in range(4):
        t0 = b * BAR
        kick = ["x......xx.x.....", "x.......x.x..x..", "x......xx.x.....", "x.....x.x......."][b]
        for i, v in steps(kick, 1.0):
            play("kick", t0 + i / 4, 0.62 if i in (7, 13) else (1.0 if i == 0 else 0.88))
        play("snare", t0 + 1, 1.0); play("snare", t0 + 3, 0.95 if b < 3 else 1.0)
        for i in ([6, 11] if b % 2 == 0 else [9, 15]):               # ghosts
            if b == 3 and i > 8:
                continue
            play("snare", t0 + i / 4, 0.28)
        last = 8 if b == 3 else 16
        for i in range(last):
            if b in (1, 2) and i == 14:
                play("open_hat", t0 + i / 4, 0.7)
                continue
            if b in (1, 2) and i == 15:
                continue
            play("hat", t0 + i / 4, hatv[i])
        if b == 3:                                                  # tom fill: 16ths down the kit, getting louder
            for k in range(8):
                play("tom", t0 + 2 + k / 4, 0.55 + 0.06 * k, tom=min(5, k * 6 // 8))
    for b in range(4, 8):
        t0 = b * BAR
        if b == 4:
            play("crash", t0, 0.9)
        for i in range(8):                                          # ride: quarters loud, 8ths soft
            play("ride", t0 + i / 2, 0.9 if i % 2 == 0 else 0.55)
        for i, v in steps(["x.....x...x.....", "x.....x.........", "x.....x...x...x.", "x.x...x...x....."][b - 4], 1.0):
            play("kick", t0 + i / 4, 0.95 if i == 0 else 0.8)
        play("snare", t0 + 1, 0.9); play("clap", t0 + 1, 0.8)
        play("snare", t0 + 3, 0.9); play("clap", t0 + 3, 0.85)
        for i in (3, 10) if b % 2 else (7, 13):
            play("rim", t0 + i / 4, 0.6)
        for i in range(16):
            play("shaker", t0 + i / 4, [0.7, 0.3, 0.5, 0.35][i % 4])
        if b == 6:
            play("cowbell", t0 + 2.5, 0.7)
            play("cowbell", t0 + 3.5, 0.6)
        play("pedal_hat", t0 + 1, 0.6); play("pedal_hat", t0 + 3, 0.6)
    play("crash", 8 * BAR, 1.0)
    play("kick", 8 * BAR, 1.0)


def layer_player(kit, flat=False):
    def play(drum, beat, vel, **kw):
        if drum in kit.kit:
            kit.hit(drum, beat, 1.0 if flat else vel, **kw)
    return play


def noise_player(kit):
    """The same groove on the noise kit: its drums, its own levels (shaker, rim, clap and cowbell it has none of)."""
    def play(drum, beat, vel, **kw):
        if drum in ("kick", "snare", "hat", "open_hat", "ride"):
            getattr(kit, drum)(beat, vel)
        elif drum == "tom":
            kit.tom(beat, kw.get("tom", 0), vel)
        elif drum == "crash":
            kit.crash(beat)
    return play


PASSES = [
    ("the noise kit (what the bank has now)", None),
    ("studio kit, every hit at full velocity", ("studio", True)),
    ("studio kit, velocities as written", ("studio", False)),
    ("TR kit (808-style circuits)", ("tr", False)),
    ("Foundry kit (machine hall)", ("foundry", False)),
]


def ab():
    s = Song("Layered kits A/B", BPM, seed=8_12_2026, comment="the layered kits against the noise kit, by Claude",
             tracks=[(v, 0, n) for v, n in zip(AB_VOL, ("noise", "studio_flat", "studio", "tr", "foundry"))])
    for i, (label, which) in enumerate(PASSES):
        t0 = i * SEC
        shift = lambda f: (lambda d, b, v, **kw: f(d, t0 + b, v, **kw))
        if which is None:
            groove(shift(noise_player(NoiseKit(s, kick_track=i, track=i))))
        else:
            name, flat = which
            pre = f"{name}{'_flat' if flat else ''}_"
            kit = LayerKit(s, KITS[name], tracks={"*": i}, prefix=pre, human=0 if flat else 0.4, gain=GAIN[name])
            groove(shift(layer_player(kit, flat)))
    return s


def kit_project(name):
    kit = KITS[name]
    drums = [d for d in ORDER if d in kit]
    tracks = {d: i for i, d in enumerate(drums)}
    s = Song(f"Kit: {name}", BPM, seed=8_12_2026, comment=f"the {name} layered kit (tools/music/layer_kit.py), by Claude",
             tracks=[(1.0, 0, d) for d in drums])
    s.kit(name, f"{name}_")
    hats = [f"{name}_{d}" for d in ("hat", "open_hat", "pedal_hat") if d in kit]
    s.choke(*hats)                                    # a closed hat stops an open one (the groove trims them too)
    if name == "tr":
        s.choke(f"{name}_kick")                       # the 808's kick restarts its boom on each hit
    lk = LayerKit(s, kit, tracks=tracks, prefix=f"{name}_", human=0.4, gain=GAIN[name], drums=drums)
    groove(layer_player(lk))
    return s


if __name__ == "__main__":
    if "--list" in sys.argv:
        for i, (label, _) in enumerate(PASSES):
            print(f"{i * SEC * 60 / BPM:5.1f} s  {label}")
    elif "--kits" in sys.argv:
        import os
        here = os.path.dirname(os.path.abspath(__file__))
        for name in GAIN:                                   # brass and neon (metal only) are written by metal_audition.py
            path = os.path.join(here, "..", "..", "projects", f"kit_{name}.sfx")
            with open(path, "w") as f:
                kit_project(name).write(f)
    elif "--kit" in sys.argv:
        kit_project(sys.argv[sys.argv.index("--kit") + 1]).write()
    else:
        ab().write()
