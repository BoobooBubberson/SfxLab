#!/usr/bin/env python3
"""audition.py <src.sfx> <out.sfx> [levels.json]: bars 53-60 of the lead (track 0), rhythm (track 1) and drums, once per
variant, each variant's guitars on tracks of their own with their own amp / compressor / instrument."""
import sys, json, re
src, out = sys.argv[1], sys.argv[2]
lv = json.load(open(sys.argv[3])) if len(sys.argv) > 3 else {}
BAR = 4 * 60 / 132
B0, NB, STEP = 53, 8, 9
L = open(src).read().splitlines()
def kv(line): return dict(x.split('=', 1) for x in line.split()[2:] if '=' in x)
amp = {int(l.split()[1]): kv(l) for l in L if l.startswith('amp ')}
comp = {int(l.split()[1]): kv(l) for l in L if l.startswith('comp ')}
gtr = {int(l.split()[1]): l.split()[2:] for l in L if l.startswith('guitar ')}
def A(base, **k): d = dict(amp[base]); d.update({a: str(b) for a, b in k.items()}); return d
def C(base, **k): d = dict(comp[base]); d.update({a: str(b) for a, b in k.items()}); return d
# name, lead amp, lead comp, rhythm amp, rhythm comp, instrument suffix
V = [
 ("1_as_it_is", A(0), C(0), A(1), C(1), ""),
 ("2_gain_only", A(0, gain=-0.15), C(0), A(1, gain=-0.4), C(1), ""),
 ("3_open_cab_only", A(0, cab=2), C(0), A(1, cab=2), C(1), ""),
 ("4_crunch_rhythm_driven_lead",
    A(0, gain=0.1, tight=0.45, boost=0.5, bass=0, mid=0.3, treble=0.2, presence=0.6, cab=1, gate=0.25, double=0.35), C(0),
    A(1, gain=-0.35, tight=0.5, boost=0.35, bass=0.1, mid=0.1, treble=0.25, presence=0.6, cab=2, gate=0.3, double=1),
    C(1, thresh=-22, ratio=3, attack=25, release=150, makeup=4), ""),
 ("5_both_light",
    A(0, gain=-0.25, tight=0.4, boost=0.4, bass=0, mid=0.2, treble=0.2, presence=0.6, cab=2, gate=0.2, double=0.35), C(0, attack=20),
    A(1, gain=-0.35, tight=0.5, boost=0.35, bass=0.1, mid=0.1, treble=0.25, presence=0.6, cab=2, gate=0.3, double=1),
    C(1, thresh=-22, ratio=3, attack=25, release=150, makeup=4), ""),
 ("6_as_4_brighter_strings",
    A(0, gain=0.1, tight=0.45, boost=0.5, bass=0, mid=0.3, treble=0.2, presence=0.6, cab=1, gate=0.25, double=0.35), C(0),
    A(1, gain=-0.35, tight=0.5, boost=0.35, bass=0.1, mid=0.1, treble=0.25, presence=0.6, cab=2, gate=0.3, double=1),
    C(1, thresh=-22, ratio=3, attack=25, release=150, makeup=4), "_b"),
]
BRIGHT = {"lead_guitar": {"cutoff": "0.52000"}, "rhythm_guitar": {"damp": "0.30000", "pick_pos": "0.18000"}}
o = []
for l in L:
    if l.startswith(('clip ', 'amp ', 'comp ', 'guitar ', 'lane ', 'marker ')): continue
    if l.startswith('loop '): l = 'loop 0'
    o.append(l)
    if l.startswith('inst ') and l.split()[1] in BRIGHT:
        p = l.split(); n = p[1]; p[1] = n + "_b"
        p = [(k.split('=')[0] + '=' + BRIGHT[n][k.split('=')[0]]) if '=' in k and k.split('=')[0] in BRIGHT[n] else k for k in p]
        o.append(' '.join(p))
t0 = (B0 - 1) * BAR; t1 = t0 + NB * BAR
clips = [l.split() for l in L if l.startswith('clip ')]
for i, (name, la, lc, ra, rc, suf) in enumerate(V):
    sh = i * STEP * BAR - t0
    lt, rt = 18 + 2 * i, 19 + 2 * i
    o.append(f"marker {i * STEP * BAR:.4f} {name}")
    fl = max(1, lv.get(f"{name}/lead", 1) / 2); fr = max(1, lv.get(f"{name}/rhythm", 1) / 2)   # past the amp's level 2: the fader
    o.append(f"track {lt} {0.923 * fl:.3f} 0 name=lead_{i + 1}"); o.append(f"track {rt} {0.893 * fr:.3f} 0 name=rhythm_{i + 1}")
    for tr, a, c, g, key in ((lt, la, lc, 0, 'lead'), (rt, ra, rc, 1, 'rhythm')):
        a = dict(a)
        if f"{name}/{key}" in lv: a['level'] = f"{min(2, lv[f'{name}/{key}']):.4f}"
        o.append(f"amp {tr} " + ' '.join(f"{k}={v}" for k, v in a.items()))
        o.append(f"comp {tr} " + ' '.join(f"{k}={v}" for k, v in c.items()))
        o.append(f"guitar {tr} " + ' '.join(gtr[g]))
    for p in clips:
        s = float(p[4])
        if not (t0 - 1e-6 <= s < t1 - 1e-6): continue
        tr = int(p[3])
        if tr > 1 and tr not in (7, 8, 9, 10, 11): continue
        q = list(p)
        if tr == 0: q[3] = str(lt); q[1] += suf
        elif tr == 1: q[3] = str(rt); q[1] += suf
        q[4] = f"{s + sh:.4f}"
        o.append(' '.join(q))
open(out, 'w').write('\n'.join(o) + '\n')
print(json.dumps([v[0] for v in V]))
