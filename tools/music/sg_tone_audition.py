#!/usr/bin/env python3
"""sg_tone_audition.py <src.sfx> <out.sfx>: bars 117-124 of the synth guitar line on track 4 of wip_v, once per variant
(saved / the amp does the distortion / drive on the notes / the same hotter), each on a track of its own with its own
amp, compressor and copies of sg_lead_short and sg_lead_held. 2026-12-21."""
import sys
src, out = sys.argv[1], sys.argv[2]
BAR = 4 * 60 / 132; B0, NB, STEP = 117, 8, 9
L = open(src).read().splitlines()
def kv(line): return dict(x.split('=', 1) for x in line.split()[2:] if '=' in x)
amp = kv([l for l in L if l.startswith('amp 4 ')][0]); comp = kv([l for l in L if l.startswith('comp 4 ')][0])
SOFT = dict(thresh=-18, ratio=2, attack=10, release=150, makeup=3)
MOVE = {"cutoff": 0.62, "env>cut": 0.30, "mod_decay": 0.5, "decay": 1.2, "sus_level": 0.6}
V = [("1_saved", {}, {}, {}, {}),
     ("2_amp_does_it", dict(gain=0.3, dynamics=0.5), SOFT, dict(drive=0, level=0.8, **MOVE), dict(drive=0, level=0.8)),
     ("3_note_drive", dict(gain=-0.15), SOFT, dict(drive=0.35, level=0.6, **MOVE), dict(drive=0.35, level=0.6)),
     ("4_note_drive_hot", dict(gain=0.1, dynamics=0.5), SOFT, dict(drive=0.7, level=0.6, **dict(MOVE, cutoff=0.55, **{"env>cut": 0.4})), dict(drive=0.7, level=0.6))]
o = []
for l in L:
    if l.startswith(('clip ', 'amp ', 'comp ', 'guitar ', 'lane ', 'marker ')): continue
    if l.startswith('loop '): l = 'loop 0'
    o.append(l)
    if l.startswith('inst sg_lead_short ') or l.startswith('inst sg_lead_held '):
        for i, v in enumerate(V):
            ch = v[3] if 'short' in l.split()[1] else v[4]
            p = l.split(); p[1] += f"_v{i+1}"
            p = [(k.split('=')[0] + '=' + f"{ch[k.split('=')[0]]:.5f}") if '=' in k and k.split('=')[0] in ch else k for k in p]
            o.append(' '.join(p))
t0 = (B0 - 1) * BAR; t1 = t0 + NB * BAR
for i, (name, a, c, _, _) in enumerate(V):
    sh = i * STEP * BAR - t0; tr = 18 + i
    o.append(f"marker {i * STEP * BAR:.4f} {name}"); o.append(f"track {tr} 0.744 0 name={name}")
    o.append(f"amp {tr} " + ' '.join(f"{k}={v}" for k, v in dict(amp, **{k: str(x) for k, x in a.items()}).items()))
    o.append(f"comp {tr} " + ' '.join(f"{k}={v}" for k, v in dict(comp, **{k: str(x) for k, x in c.items()}).items()))
    for l in L:
        if not l.startswith('clip '): continue
        p = l.split(); s = float(p[4])
        if int(p[3]) != 4 or not (t0 - 1e-6 <= s < t1 - 1e-6): continue
        if p[1] in ('sg_lead_short', 'sg_lead_held'): p[1] += f"_v{i+1}"
        p[3] = str(tr); p[4] = f"{s + sh:.4f}"; o.append(' '.join(p))
open(out, 'w').write('\n'.join(o) + '\n')
