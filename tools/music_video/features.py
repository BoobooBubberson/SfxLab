#!/usr/bin/env python3
"""What the video listens to: one curve per instrument, 60 values a second, taken from the notes of the .sfx project.

    features.py song.sfx song.wav out.npz

Rows of `F` are named in CH. `leads` holds every lead note (start, length, place 0..1 in the melody's range, 0 lead / 1 second
guitar), `hits` every heavy hit (start, strength, 0 kick / 1 snare / 2 boom, seed). `spec` is the mix's spectrum (64 bands), `nylon` one row per string, `notes` the ocarina's.
"""
import sys
import numpy as np
import scipy.io.wavfile as wavfile
from scipy.ndimage import gaussian_filter1d, maximum_filter1d

FPS = 60
BAR = 240 / 132
CH = ("kick snare hat crash tom bass bassp ember lead heavy heavyp growl wob voice ooh scream riser boom loud twin "
      "travel nyl fall twinon mel mela mel2 mela2").split()
C = {n: i for i, n in enumerate(CH)}
LAYERS = ("_pick", "_stick", "_body", "_air", "_mouth", "_teeth", "_top", "_f2", "_f3", "_click", "_crack", "_tail",
          "_beater", "_knock")


def read(path):
    out = []
    for l in open(path):
        p = l.split()
        if not p or p[0] != "clip" or p[1].endswith(LAYERS):
            continue
        kv = dict(x.split("=", 1) for x in p[7:] if "=" in x)
        out.append((p[1], int(p[3]), float(p[4]), float(p[5]), float(kv.get("pitch", 0))))
    return sorted(out, key=lambda c: c[2])


def bands(x, sr=44100):
    n = int(len(x) / sr * FPS); edges = np.geomspace(45, 11000, 65); out = np.zeros((64, n), np.float32)
    for W, lo, hi in ((4096, 0, 180), (2048, 180, 700), (1024, 700, 1e9)):
        f = np.fft.rfftfreq(W, 1 / sr); pad = np.pad(x, (W // 2, W)); win = np.hanning(W).astype(np.float32); M = np.zeros((64, len(f)), np.float32); mid = np.sqrt(edges[1:] * edges[:-1])
        for b in np.where((mid >= lo) & (mid < hi))[0]:
            w = np.maximum(0, 1 - np.abs(np.log(np.maximum(f, 1) / mid[b])) / max(np.log(edges[1] / edges[0]), np.log(1 + 1.2 * f[1] / mid[b]))); M[b] = w / w.sum()
        for i in range(0, n, 512):
            k = (np.arange(i, min(n, i + 512)) * sr / FPS).astype(int)
            out[:, i:i + len(k)] += M @ (np.abs(np.fft.rfft(np.stack([pad[q:q + W] for q in k]) * win, axis=1)).astype(np.float32).T / W * 4)
    db = 20 * np.log10(out + 1e-6); peak = gaussian_filter1d(maximum_filter1d(db, 8 * FPS, axis=1), 2 * FPS, axis=1); peak = np.maximum(peak, db.max() - 48)
    v = np.clip((db - peak + 24) / 24, 0, 1) ** 2.1; g = np.exp(-1 / (.085 * FPS))
    for i in range(1, n): v[:, i] = np.maximum(v[:, i], v[:, i - 1] * g)
    return v


def main(sfx, wav, out):
    sr, a = wavfile.read(wav)
    x = a.astype(np.float32).mean(1) / 32768
    n = int(len(x) / sr * FPS)
    t = np.arange(n) / FPS
    F = np.zeros((len(CH), n), np.float32)
    clips = read(sfx)

    def hit(ch, at, decay, amp=1.0):
        i = max(0, int(np.ceil(at * FPS - 1e-6)))
        j = min(n, i + int(decay * 7 * FPS))
        F[C[ch], i:j] = np.maximum(F[C[ch], i:j], amp * np.exp(-(t[i:j] - at) / decay))

    def hold(ch, at, dur, amp=1.0, att=0.02, rel=0.15):
        i, j = max(0, int(at * FPS)), min(n, int((at + dur + rel * 5) * FPS))
        u = t[i:j] - at
        F[C[ch], i:j] = np.maximum(F[C[ch], i:j], amp * np.clip(u / att, 0, 1) * np.exp(-np.maximum(u - dur, 0) / rel))

    lead, twin, hits, nyl, notes = [], [], [], np.zeros((29, n), np.float32), []
    for name, tr, at, d, p in clips:
        if name in ("dub_kick", "dub_snare", "boom"): hits.append((at, {"b": 1.7}.get(name[0], .8 if "kick" in name else 1.), {"dub_kick": 0, "dub_snare": 1}.get(name, 2), len(hits) * .618 % 1))
        if name in ("mk_kick", "dub_kick"): hit("kick", at, .11)
        elif name in ("mk_snare", "dub_snare"): hit("snare", at, .16)
        elif name == "studio_rim": hit("snare", at, .08, .4)
        elif "hat" in name or "ride" in name: hit("hat", at, .06, .7 if "ride" in name else 1)
        elif "crash" in name or "china" in name: hit("crash", at, .5 if "china" in name else 1.1, .6 if "china" in name else 1)
        elif name == "studio_tom": hit("tom", at, .2)
        elif name == "boom": hit("boom", at, .9)
        elif name == "fall": hit("fall", at, .9)
        elif name == "riser":
            i, j = int(at * FPS), int((at + d) * FPS)
            F[C["riser"], i:j] = np.linspace(0, 1, j - i) ** 2
        elif "long-scream" in name: hold("scream", at, d * .7, att=.3, rel=.3)
        elif tr == 15: hold("ooh", at, d, att=.4, rel=.4)
        elif tr == 14: hold("voice", at, d, att=.5, rel=.4)
        elif tr in (12,): notes.append((at, d, p, 1 if name == "ocarina" else .6))
        elif tr == 13:
            i, j = int(at * FPS), min(n, int((at + 3) * FPS))
            k = int(np.clip(round(p) + 7, 0, 28))
            nyl[k, i:j] = np.maximum(nyl[k, i:j] , np.exp(-(t[i:j] - at) / .55)); hit("nyl", at, .3)
        elif tr in (5, 21): hold("bass", at, min(d, .5), rel=.12)
        elif tr in (4, 25, 26): hold("heavy", at, min(d, .3), rel=.1)
        elif tr == 22:
            hold("growl", at, d, rel=.08)
            r = {"wob_1": 1, "wob_2": 2, "wob_3": 3, "wob_4": 4, "wob_6": 6, "wob_8": 8, "snarl": 3, "bark": 2,
                 "growl_3": 3, "growl_4": 4}[name]            # wobbles a beat
            i, j = int(at * FPS), min(n, int((at + d) * FPS))
            F[C["wob"], i:j] = .5 - .5 * np.cos(2 * np.pi * r * (t[i:j] - at) / (BAR / 4))
        if tr in (0, 2, 3) or (tr == 4 and name.startswith(("sg_lead", "heavy_gtr8_trem"))): lead.append((at, d, p))
        if tr in (1, 28, 29, 30): twin.append((at, d, p))

    def place(ns):
        """Pitch as a place 0..1 in the range the melody uses around that moment (8 s either way), so small runs still travel."""
        ns = sorted(set((round(at, 3), d, p) for at, d, p in ns)); T0 = np.array([q[0] for q in ns]); P = np.array([q[2] for q in ns])
        k = np.arange(0, n, 30); lo, hi = np.zeros(len(k)), np.zeros(len(k)); last = (0, 20)
        for j, i in enumerate(k):
            w = P[(T0 > i / FPS - 8) & (T0 < i / FPS + 8)]
            if len(w): last = np.percentile(w, 3), np.percentile(w, 97)
            m, h = sum(last) / 2, max(14, last[1] - last[0]) / 2; lo[j], hi[j] = m - h, m + h
        lo, hi = (np.interp(np.arange(n), k, gaussian_filter1d(v, 4)) for v in (lo, hi))
        return [(at, d, float(np.clip((p - lo[int(at * FPS)]) / (hi - lo)[int(at * FPS)], 0, 1))) for at, d, p in ns]

    def steps(ns, pc, ac):
        for (at, d, q), nx in zip(ns, [m[0] for m in ns[1:]] + [1e9]):
            i, j = int(np.ceil(at * FPS)), min(n, int((at + max(d, .1) + .5) * FPS), int(np.ceil(nx * FPS)) if nx > at + .015 else n)
            u = t[i:j] - at
            F[C[pc], i:j] = q; F[C[ac], i:j] = (.55 + .45 * np.exp(-u / .08)) * np.exp(-np.maximum(u - max(d, .1), 0) / .12)

    def climb(ns, fall):
        """A height that is pulled up to each note and sinks when nothing holds it: the ember."""
        goal = np.full(n, np.nan)
        for at, d, p in ns:
            goal[int(at * FPS):int((at + max(d, .12)) * FPS) + 1] = p
        y, v, o = 0.2, 0.0, np.zeros(n)
        for i in range(n):
            if np.isnan(goal[i]):
                v += (-fall * 1.0 - v * 1.2) / FPS
            else:
                v += ((goal[i] - y) * 700 - v * 42) / FPS
            y = y + v / FPS
            if y < .03: y, v = .03, abs(v) * .3
            o[i] = y
        return o

    # the ocarina is the ember's voice wherever no guitar plays
    busy = np.zeros(n, bool)
    for at, d, p in lead: busy[int((at - .1) * FPS):int((at + d + .3) * FPS)] = True
    lead_all = lead + [(at, d, p + 6) for at, d, p, _ in notes if not busy[min(n - 1, int(at * FPS))]]
    lead_all, twin = place(lead_all), place(twin)
    steps(lead_all, 'mel', 'mela'); steps(twin, 'mel2', 'mela2')
    guitars = [(at, d, q, 0) for at, d, q in lead_all if busy[min(n - 1, int(at * FPS))]] + [(at, d, q, 1) for at, d, q in twin]
    F[C["ember"]] = climb(lead_all, .55)
    F[C["twin"]] = climb(sorted(twin), .55)
    for at, d, p in lead_all: hold("lead", at, d, rel=.25)
    for at, d, p in twin: hold("twinon", at, d, rel=.5)

    # spectrum: 64 bands, 40 Hz to 12 kHz
    W, hop = 4096, sr / FPS
    edges = np.geomspace(40, 12000, 65)
    f = np.fft.rfftfreq(W, 1 / sr)
    pad = np.pad(x, (W // 2, W))
    M = np.zeros((64, len(f)), np.float32)
    mid = np.sqrt(edges[1:] * edges[:-1])
    for b in range(64):
        m = (f >= edges[b]) & (f < edges[b + 1])
        if not m.any(): m[np.argmin(abs(f - mid[b]))] = True
        M[b, m] = 1 / m.sum()
    win = np.hanning(W).astype(np.float32)
    spec = np.zeros((64, n), np.float32)
    for i in range(0, n, 512):
        k = (np.arange(i, min(n, i + 512)) * hop).astype(int)
        s = np.abs(np.fft.rfft(np.stack([pad[q:q + W] for q in k]) * win, axis=1)).astype(np.float32)
        spec[:, i:i + len(k)] = M @ s.T
    db = 20 * np.log10(spec + 1e-3) + np.linspace(-6, 12, 64)[:, None]
    top = np.percentile(db, 99.5)
    spec = np.clip((db - top + 42) / 42, 0, 1)
    spec = gaussian_filter1d(spec, .8, axis=0)
    q, h = np.concatenate([[0], np.cumsum(x.astype(np.float64) ** 2)]), sr // 20
    k = (t * sr).astype(int)
    # the ridges: left and right apart, a short window where pitch allows it, each band against its own recent peak, quick up and slow down
    ridge = np.concatenate([bands(a[:, ch].astype(np.float32) / 32768) for ch in (0, 1)])
    e = np.sqrt((q[np.minimum(k + h, len(x))] - q[np.maximum(k - h, 0)]) / (2 * h))
    F[C["loud"]] = np.clip((20 * np.log10(e + 1e-5) + 36) / 24, 0, 1)
    F[C["travel"]] = np.cumsum(.35 + .65 * F[C["loud"]] + 2.2 * F[C["kick"]]) / FPS
    # the lead as a third spectrum: 64 places from low to high, every note a round hill that swells and sinks where it stands
    hill = np.zeros((64, n), np.float32); pos = np.arange(64)
    for at, d, y in lead_all:
        i, j = int(at * FPS), min(n, int((at + max(d, .08) + .6) * FPS)); u = t[i:j] - at
        env = np.clip(u / .025, 0, 1) * (.6 + .4 * np.exp(-u / .12)) * np.exp(-np.maximum(u - max(d, .08), 0) / .085)
        hill[:, i:j] = np.maximum(hill[:, i:j], np.exp(-((pos - 5 - 53 * y) / 4.3) ** 2)[:, None] * env)
    ridge = np.concatenate([ridge, hill])
    np.savez(out, F=F, spec=spec, nylon=nyl, ridge=ridge, notes=np.array(notes, np.float32),
             leads=np.array(sorted(guitars), np.float32), hits=np.array(hits, np.float32))

    # does it line up? the audio's attack, averaged around every hit of a kind: noise cancels, a real offset does not
    hop = sr // 1000
    m = len(x) // (sr / 1000)
    at_ms = (np.arange(int(m) + 1) * sr / 1000).astype(int)
    lv = np.log(np.add.reduceat(np.abs(np.diff(x, prepend=0)), at_ms[at_ms < len(x)]) + .05)
    rise = np.maximum(lv[4:] - lv[:-4], 0)
    print(f"{n} frames, {len(clips)} notes")
    for kind in (("mk_kick",), ("dub_kick",), ("mk_snare",), ("dub_snare",)):
        w = np.array([rise[int(c[2] * 1000) - 82:int(c[2] * 1000) + 78] for c in clips if c[0] in kind and .1 < c[2] < t[-1] - .2])
        m = w.mean(0)
        print(f"  {kind[0]:10s} {len(w):4d} hits: attack at {np.argmax(m) - 80:+d} ms, {m.max() / np.median(m):.1f}x the background")


if __name__ == "__main__":
    main(*sys.argv[1:4])
