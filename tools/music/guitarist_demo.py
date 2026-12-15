"""The guitarist's demo (2026-12-15): Em C G D at 100 BPM, every chord written plainly as stacked notes (what you'd
draw in the piano roll), in the classic strum rhythm (beats 1, 2, 2&, 3&, 4, 4&). With a guitarist on the track it
comes out down, down-up, up, down-up: fitted to strings, strummed, notes ringing over, a "chk" where a chord lets go.

    python3 tools/music/guitarist_demo.py > projects/guitarist_demo.sfx
    python3 tools/music/guitarist_demo.py --plain > projects/guitarist_demo_plain.sfx   # the same notes, no guitarist
"""
import os, sys; sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from sfxsong import Song
PLAIN = "--plain" in sys.argv
BPM = 100
# open-position voicings as stacked notes, in semitones from A2
CHORDS = {"Em": [-5, 2, 7, 10, 14, 19], "C": [3, 7, 10, 15, 19], "G": [-2, 2, 5, 10, 14, 22], "D": [5, 12, 17, 21]}
# (eighth it starts on, eighths it lasts): 1 . 2 2& . 3& 4 4& - the first hit let go early, so it can "chk"
RHYTHM = [(0, 1), (2, 1), (3, 2), (5, 1), (6, 1), (7, 1)]
s = Song("guitarist demo" + (" (plain)" if PLAIN else ""), bpm=BPM, seed=11,
         comment="Em C G D, written as stacked notes" + ("" if PLAIN else ", played by a guitarist"))
if not PLAIN:
    s.guitar(0, strum=6, ring=0.35, scratch=0.6)
s.amp(0, gain=0.25, tight=0.3, boost=0.3, mid=0.1, presence=0.3, cab=2, gate=0.1)
bar = 0
for rep in range(2):
    for name in ("Em", "C", "G", "D"):
        for e, n in RHYTHM:
            beat = bar * 4 + e / 2
            for p in CHORDS[name]:
                s.clip(name, "pluck", 0, beat=beat, beats=n / 2 * 0.95, pitch=p, damp=0.3, sustain=0.93, pick=0.75,
                       pick_pos=0.15, level=0.55, release=0.04)
        bar += 1
for p in CHORDS["Em"]:   # the last chord, held
    s.clip("Em", "pluck", 0, beat=bar * 4, beats=4, pitch=p, damp=0.3, sustain=0.95, pick=0.75, pick_pos=0.15, level=0.55, release=0.5)
s.write()
