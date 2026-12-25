#!/usr/bin/env python3
"""Three darker grooves for wip_vi's lead (2026-12-22): python3 tools/music/dark_grooves.py  -> projects/dark_grooves.sfx

Elbow room's riff was too cheerful for the lead; its drums, breakdown and chorus were liked. Here the lead, drums and chorus stay and only
what is under the lead changes. Each groove: four bars alone, eight with the lead, four of chorus, two bars of nothing.
  stalk   a low F# that never moves until it leans on G; a growl in the gaps after the kicks
  loom    held chords, F# G F# C: the half step and the tritone, long notes against the drums
  prowl   wip_vi's own heavy figure (169), 3+3+3+3+4 on F# and G, chugged, with the kick on it
"""
import os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import elbow_room as er
from elbow_room import at, noir, sg, FS1, FS2, SUB, GTR, LEAD, CALL, ANSWER

OUT = os.path.join(er.HERE, "..", "..", "projects", "dark_grooves.sfx")
GROWL, THROAT, WALL = 12, 13, 14
G, C = 1, 6                                # semitones over F#
# (step, semitones over F#): never on the snare, louder toward the end of each group
STALK = [[(1, 0), (2, 0), (3, 0), (7, 0), (8, 0), (9, C), (11, 0)], [(1, 0), (2, 0), (5, 0), (6, 0), (7, 0), (11, G), (13, G), (14, G)]]
LOOM = [0, G, 0, C]
PROWL = [[(0, 0), (3, 0), (6, G), (9, 0), (12, 0)], [(0, G), (3, G), (6, G), (9, G), (12, G)]]


def build():
    s, p = er.band("Dark grooves", "three grooves under one lead: stalk, loom, prowl",
                   extra=("noir_growl", "noir_growl_edge", "noir_growl_f1", "noir_growl_f2", "noir_throat", "noir_throat_res", "noir_throat_edge", "noir_wall", "noir_wall_sub"),
                   tracks=((1.25, "growl"), (0.43, "throat"), (0.5, "wall")))
    s.comp(GROWL, thresh=-20, ratio=5, attack=2, release=50, makeup=7)
    span = lambda st, n: at(0, st + n) - at(0, st)

    def low(bar, st, n, iv): s.note("bass_low", SUB, at(bar, st), span(st, n), pitch=FS1 + iv, duck=0.5, seed=noir.SEED)

    def stalk(b):
        if b % 2: low(b, 0, 10, 0); low(b, 10, 6, G)
        else: low(b, 0, 16, 0)
        for i, (st, iv) in enumerate(STALK[b % 2]):
            noir.play(s, "noir_growl", GROWL, at(b, st), span(st, 1) * 0.92, FS1 + iv, level=(0.8, 0.9, 1)[min(2, st % 4)])

    def loom(b):
        iv = LOOM[(b - 18) % 4]             # it starts at bar 18
        low(b, 0, 16, iv)
        noir.play(s, "noir_wall", WALL, at(b, 0), 3.95, FS1 + iv, duck=0.4, duck_from=1)
        sg.chord(s, "sg_rhythm", GTR, at(b, 0), 3.9, FS1 + iv, shape=(0, 7, 12), strum=0.012)

    def prowl(b):
        for st, iv in PROWL[b % 2]:
            n = 4 if st == 12 else 3
            low(b, st, n * 0.9, iv)
            noir.play(s, "noir_throat", THROAT, at(b, st), span(st, n) * 0.85, FS1 + iv)
            hard = st in (0, 6, 12)
            sg.chord(s, "sg_rhythm" if hard else "sg_chug", GTR, at(b, st), span(st, 2 if hard else 1), FS1 + iv, shape=(0, 7, 12))

    for i, (name, part, kicks) in enumerate((("stalk", stalk, er.KICKS), ("loom", loom, er.KICKS), ("prowl", prowl, [(0, 6, 9), (0, 3, 9)]))):
        b0 = i * 18                       # even, so the two-bar patterns fall the right way round
        s.marker(b0 * 4, name); s.marker((b0 + 4) * 4, name + " lead"); s.marker((b0 + 12) * 4, name + " chorus")
        for b in range(12): p.beat(b0 + b, fill=b == 11, kicks=kicks); part(b0 + b)
        p.lead(b0 + 4, CALL); p.lead(b0 + 8, ANSWER)
        p.trim(LEAD, b0 + 4, 8, 2); p.trim(GTR, b0 + 12, 4, -2.5)
        p.chorus(b0 + 12, bars=4)
    return s


if __name__ == "__main__":
    if os.path.exists(OUT) and "--force" not in sys.argv:
        sys.exit("projects/dark_grooves.sfx is there already, maybe with edits in it: --force writes over it")
    song = build()
    with open(OUT, "w") as f: song.write(f)
