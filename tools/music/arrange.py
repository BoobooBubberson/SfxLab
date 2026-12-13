#!/usr/bin/env python3
"""Rearrange a song by its bars: hear a dynamic arrangement before anything is built to play it.

  python3 tools/music/arrange.py projects/hen_raid_v2.sfx \\
      --sections intro=0-3 groove=3-11 tense=19-23 build=23-25 release=25-29 \\
      --play "intro groove groove tense*3 build release groove" > renders/arrange/a.sfx
  JAVA_TOOL_OPTIONS=-Dsfxlab.noautosave=true ./sfxlab --render renders/arrange/a.sfx renders/arrange/a.wav

A section is a bar range of the source (bars from 0, the end not included; 3.5-4 is the last half of bar 3), and
--play is the order they are heard in, `name*N` for N turns; a bare range (19-23) may be played unnamed. Sections
with no --sections come from the source's own markers (K in the lab): each marker names the section that runs to
the next marker, the last to the end of the song.

A clip belongs to the section it starts in and moves with it whole, so a crash or a choir rings on over whatever is
played next, as it would with each section on an engine of its own; --ring BARS (2) is the most a clip may ring past
its section's end (its length is cut, so its release still fades it). --mute and --only (track names) leave tracks
out of every section; `name:-toms,crash` in --play mutes tracks for that turn only, `name:+kick,sub` plays only those.

The output is a project like the source (instruments, tracks, tempo), its loop region taken off, with a marker at
every section played, so it opens in the lab with the arrangement labelled. The source is only read.
"""
import argparse, re, sys


def parse_range(s):
    m = re.fullmatch(r"([0-9.]+)-([0-9.]+)", s)
    if not m:
        return None
    a, b = float(m.group(1)), float(m.group(2))
    if b <= a:
        sys.exit(f"{s}: a section ends after it begins")
    return a, b


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("source")
    ap.add_argument("--sections", nargs="*", default=[])
    ap.add_argument("--play", required=True)
    ap.add_argument("--ring", type=float, default=2.0)
    ap.add_argument("--mute", default="")
    ap.add_argument("--only", default="")
    a = ap.parse_args()

    head, clips, markers, names = [], [], [], {}
    bar = None
    for line in open(a.source, encoding="utf-8"):
        t = line.split()
        if not t:
            continue
        if t[0] == "clip":
            clips.append(t)
        elif t[0] == "marker":
            markers.append((float(t[1]), t[2]))
        elif t[0] == "loopr":
            continue
        else:
            if t[0] == "tempo":
                bar = 60.0 / float(t[1]) * int(t[2].split("/")[0]) * 4 / int(t[2].split("/")[1])
            if t[0] == "track":
                for x in t:
                    if x.startswith("name="):
                        names[x[5:]] = int(t[1])
            head.append(line.rstrip("\n"))
    if bar is None:
        sys.exit(f"{a.source} has no tempo line: bars are not known")
    end = max(float(c[4]) + float(c[5]) for c in clips)

    sections = {}
    for s in a.sections:
        name, _, r = s.partition("=")
        if parse_range(r) is None:
            sys.exit(f"--sections {s}: name=FROM-TO in bars")
        sections[name] = parse_range(r)
    if not a.sections:
        markers.sort()
        for i, (t, name) in enumerate(markers):
            sections[name] = (t / bar, (markers[i + 1][0] if i + 1 < len(markers) else end) / bar)

    def tracks(csv):
        out = set()
        for n in filter(None, csv.split(",")):
            if n not in names:
                sys.exit(f"no track named {n} (there are: {', '.join(names)})")
            out.add(names[n])
        return out

    mute, only = tracks(a.mute), tracks(a.only)

    out, marks, at = [], [], 0.0
    for item in a.play.split():
        item, _, mix = item.partition(":")
        item, _, n = item.partition("*")
        rng = sections.get(item) or parse_range(item)
        if rng is None:
            sys.exit(f"--play {item}: no such section ({', '.join(sections) or 'none named'})")
        tmute, tonly = set(mute), set(only)
        if mix.startswith("-"):
            tmute |= tracks(mix[1:])
        elif mix.startswith("+"):
            tonly = tracks(mix[1:])
        elif mix:
            sys.exit(f"--play {item}:{mix}: -tracks to mute or +tracks to play only those")
        lo, hi = rng[0] * bar, rng[1] * bar
        for turn in range(int(n or 1)):
            marks.append((at, item if item in sections else "bars_" + item))
            for c in clips:
                s, d, tr = float(c[4]), float(c[5]), int(c[3])
                if not (lo - 1e-3 <= s < hi - 1e-3) or tr in tmute or (tonly and tr not in tonly):
                    continue
                d = min(d, hi - s + a.ring * bar)
                out.append((at + s - lo, c[:4] + ["%.4f" % max(0.0, at + s - lo), "%.4f" % d] + c[6:]))
            at += hi - lo
    out.sort(key=lambda x: x[0])

    print("\n".join(head))
    for t, name in marks:
        print("marker %.4f %s" % (t, name))
    for _, c in out:
        print(" ".join(c))
    sys.stderr.write("%d clips, %.1f s (%.0f bars): %s\n" % (len(out), at, at / bar,
                     "  ".join("%s@%d" % (n, round(t / bar)) for t, n in marks)))


if __name__ == "__main__":
    main()
