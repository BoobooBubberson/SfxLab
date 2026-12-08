#!/usr/bin/env python3
"""The raid's moments for Ferris's fight song (projects/fightsong1.sfx), by Claude (2026-12-07): hen_raid_parts.py's
seven one-shots moved to its key and time, C at 120 BPM (hen_raid's are E minor at 132, so every tuned note comes
down a major third and the beat is the song's own).

    python3 tools/music/fightsong1_parts.py wave > projects/fightsong1_wave.sfx
    python3 tools/music/fightsong1_parts.py --all        # every moment into projects/fightsong1_<moment>.sfx

The notes are hen_raid_parts.py's, read from there: wave, taken, saved, hen_lost, open, won, lost (its lull is not
taken: the fight song's lull is its own tracks falling away, by the mod's scores/fightsong1.json). The mod's map
names each file and tools/sync_score.py fightsong1 brings them. Once one has been edited in the lab the lab's file
is the source: do not write over it from here.
"""
import sys, os
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import hen_raid_parts as hp
from sfxsong import Song

BPM, DOWN = 120, -4          # E to C
TUNED = ("tones", "pluck")   # the kit and the breath are noise: no key to move


class Moved(Song):
    def clip(self, name, typ, track, beat, beats, seed=None, **kw):
        if typ in TUNED and "pitch" in kw:
            kw["pitch"] = kw["pitch"] + DOWN
        return super().clip(name, typ, track, beat, beats, seed=seed, **kw)


def song(part, loop, tracks, about):
    return Moved("Fight song: " + part, BPM, seed=1207 + sum(map(ord, part)), loop=loop,
                 comment="C, 120 BPM, a moment of the raid's score for projects/fightsong1.sfx: hen_raid_parts.py's, "
                         "a major third down, by Claude. " + about, tracks=tracks)


hp.song, hp.BPM = song, BPM
PARTS = {k: v for k, v in hp.PARTS.items() if k != "lull"}

if __name__ == "__main__":
    arg = sys.argv[1] if len(sys.argv) > 1 else ""
    if arg == "--all":
        root = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "projects")
        for name, make in PARTS.items():
            s = make()
            s.auto_insts()
            with open(os.path.join(root, f"fightsong1_{name}.sfx"), "w", encoding="utf-8") as f:
                s.write(f)
    elif arg in PARTS:
        s = PARTS[arg]()
        s.auto_insts()
        s.write()
    else:
        sys.exit(__doc__)
