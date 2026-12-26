#!/usr/bin/env python3
"""A metal voice made from the long scream: vowels to play, a choir, and words (2026-12-24).

    python3 tools/music/metal_voice.py [--force]              # samples/vocals/metal/*.wav and projects/metal_voice.sfx
                                                              # and projects/struggle/ix_finale_voices.sfx: ix_finale with the voices in it
    python3 tools/music/metal_voice.py --as speech.wav out.wav [--pitch -3]     # the scream says what a recording says

Why shifting the scream does not sing: it has hardly any pitch (a steady note explains ~30% of it) but a very steady throat
(resonances at 1.0, 1.7, 3.1, 4.8 kHz). Shifting moves the throat and there is no note to hear. So it is taken apart first:

  rasp    the scream with its own throat divided out (a flat spectrum), then tuned: its spectrum is gathered into narrow
          bands round the harmonics of A2, some round the octave below (the false folds' growl), and some left loose. A buzz
          that flutters with the scream's own loudness holds it together. rasp.wav is that, 6 s, a seamless loop, at 110 Hz,
          so a sample clip's `pitch` means what a synth clip's does.
  throat  band-passes that stay put while the rasp moves, as in vowels.py: metal_ah / oh / ee / oo are layered instruments
          (tape-pitched samples), metal_choir_ah / oh the same on choir clips, with voices and `chord`.
  words   say(): phonemes (ARPAbet, written by hand) as moving resonances, breath and bursts over the rasp, baked to a wav.
  speech  like(): the same with the resonances measured off a recording instead: a vocoder with the scream as its carrier.

samples/vocals is not tracked by git: the wavs are rebuilt by running this.
"""
import math, os, subprocess, sys
import numpy as np
from scipy.io import wavfile
HERE = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, HERE)
from sfxsong import Song

ROOT = os.path.join(HERE, "..", ".."); VOC = os.path.join(ROOT, "samples", "vocals"); OUT = os.path.join(VOC, "metal")
SCREAM = os.path.join(VOC, "107033__thebardofblasphemy__long-scream.wav")
SR, N, HOP = 44100, 1024, 128
WIN = np.sin(np.pi * (np.arange(N) + 0.5) / N) ** 2
FR = np.fft.rfftfreq(N, 1 / SR)


def load(f):
    r = subprocess.run(["ffmpeg", "-v", "error", "-i", f, "-ac", "1", "-ar", str(SR), "-f", "f32le", "-"], capture_output=True, check=True)
    return np.frombuffer(r.stdout, np.float32).astype(float)

def save(f, x, peak=0.89):
    wavfile.write(f, SR, np.round(x / np.abs(x).max() * peak * 32767).astype(np.int16))

def stft(x):
    x = np.pad(x, (N // 2, N)); k = 1 + (len(x) - N) // HOP
    return np.fft.rfft(x[np.arange(N) + HOP * np.arange(k)[:, None]] * WIN, axis=1)

def istft(S, n):
    y = np.fft.irfft(S, N, axis=1) * WIN; out = np.zeros(len(y) * HOP + N); w = out.copy()
    for i, f in enumerate(y): out[i * HOP:i * HOP + N] += f; w[i * HOP:i * HOP + N] += WIN ** 2
    return (out / np.maximum(w, 0.1))[N // 2:N // 2 + n]

def throat_of(S, quef=44):
    """each frame's spectral envelope: the slow part of its log spectrum (cepstrum up to `quef` samples: 1 ms, wider than a harmonic)"""
    c = np.fft.irfft(np.log(np.abs(S) + 1e-5), N, axis=1); q = np.minimum(np.arange(N), N - np.arange(N))
    return np.exp(np.fft.rfft(c * np.where(q < quef, 0.5 + 0.5 * np.cos(np.pi * q / quef), 0), axis=1).real)

def smooth(x, ms):
    k = np.hanning(int(SR * ms / 1000) | 1); return np.convolve(x, k / k.sum(), "same")

def rms(x): return np.sqrt(np.mean(x * x))


def make_rasp(f0=110.0, secs=6.0, buzz=1.0, tuned=0.7, under=0.25, loose=0.14):
    """-> (the tuned loop, the same scream untuned). More `buzz` a clearer note, more `loose` a hoarser one: measured, a steady
    pitch explains 0.19 of it at buzz .55 / loose .28, 0.53 as it is, 0.75 at 1.4 / .1 (a raw scream: 0.3, on no particular note)"""
    x = load(SCREAM)[int(0.3 * SR):int(4.75 * SR)]
    S = stft(x); flat = istft(S / throat_of(S), len(x)); flat /= np.maximum(np.sqrt(smooth(flat ** 2, 120)), 1e-4)
    n = int(secs * SR); f = int(0.5 * SR); up = np.sin(np.linspace(0, np.pi / 2, f))
    def join(a, b): return np.concatenate([a[:-f], a[-f:] * up[::-1] + b[:f] * up, b[f:]])
    y = join(flat, flat[int(1.1 * SR):]); y = y[:n + f]
    y = np.concatenate([y[n:n + f] * up[::-1] + y[:f] * up, y[f:n]])                       # the end runs into the start
    Y = np.fft.rfft(y); fr = np.fft.rfftfreq(n, 1 / SR)
    def comb(base, odd=False):                      # bands round the harmonics, 4 Hz wide low down, wider with height
        h = np.maximum(np.round(fr / base), 1); d = np.abs(fr - h * base); g = np.exp(-(d / (2.5 + 0.004 * fr)) ** 2)
        return g * (h % 2 == 1) if odd else g
    part = lambda g: (lambda z: z / rms(z))(np.fft.irfft(Y * g, n))
    sing, sub = part(comb(f0)), part(comb(f0 / 2, True))
    amp = np.sqrt(smooth(y ** 2, 5)); amp = np.clip(amp / amp.mean(), 0.2, 2.5)            # the scream's flutter
    t = np.arange(n) / SR; b = np.zeros(n); R = np.random.default_rng(7)
    for h in range(1, int(16000 / f0)): b += np.sin(2 * np.pi * h * f0 * t + 0.35 * h ** 0.5 * R.standard_normal())
    b *= amp; b /= rms(b)
    r = buzz * b + tuned * sing + under * sub + loose * y / rms(y)
    r = np.tanh(0.4 * r / rms(r))                    # its spikes rounded, 3 dB louder for the same peak
    return r / rms(r), y / rms(y)


# ---- words. (F1, F2, F3) of a man's vowels; a scream opens the jaw, so F1 is pushed up when they are used
V = dict(AA=(730, 1090, 2440), AE=(660, 1720, 2410), AH=(640, 1190, 2390), AO=(570, 840, 2410), EH=(530, 1840, 2480), ER=(490, 1350, 1690), IH=(390, 1990, 2550),
         IY=(280, 2290, 3010), UH=(440, 1020, 2240), UW=(310, 870, 2240), W=(300, 610, 2200), R=(320, 1060, 1400), L=(360, 1000, 2800), Y=(270, 2200, 3000),
         M=(270, 950, 2200), N=(270, 1500, 2500), NG=(270, 2000, 2700))
#         noise: (centre Hz, width in octaves, level), voiced level, seconds, where the neighbours' F2 bends toward
C = dict(S=((7000, .5, .5), 0, .13, 1700), Z=((6500, .5, .32), .35, .09, 1700), SH=((3300, .55, .6), 0, .13, 1900), F=((5000, 1.6, .2), 0, .11, 900), V=((4500, 1.6, .1), .4, .07, 900),
         TH=((6000, 1.3, .16), 0, .10, 1400), DH=((5000, 1.3, .07), .45, .05, 1400), HH=(None, 0, .08, None),
         P=((900, 1.2, .7), 0, .09, 800), T=((4300, .8, .8), 0, .09, 1800), K=((2000, .6, .8), 0, .10, 2100),
         B=((700, 1.2, .7), .12, .07, 800), D=((3800, .8, .9), .1, .08, 1800), G=((1900, .6, .8), .12, .07, 2100))
STOPS, SOFT = "P T K B D G".split(), dict(M=.42, N=.42, NG=.42, L=.7, W=.6, R=.75, Y=.65)
LEN = dict(M=.10, N=.09, NG=.11, L=.08, W=.09, R=.09, Y=.07)

def throat(F, open_=1.12):
    f1, f2, f3 = F; H = np.ones(len(FR)); fs = [(max(f1 * open_, 330), 110), (f2 * 1.04, 130), (f3 * 1.05, 190), (3500, 300), (4800, 400)]
    for f, b in fs: H = H * f * f / np.sqrt((f * f - FR ** 2) ** 2 + (b * FR) ** 2)
    return H * (1 + (FR / 900) ** 2) ** 0.62                       # a scream is bright: lift what the resonances' slopes take away

def say(rasp, loose, text, secs, pitch=0, glide=0.0, vib=0.0):
    """text: 'R AA:3 IY Z'. Consonants last as long as they do; the vowels share the rest of `secs` by their weights (:n).
    pitch: semitones from A2, or [(second, semitones), ...]"""
    ph = [(p.split(":")[0], float(p.split(":")[1]) if ":" in p else 1.0) for p in text.split()]
    size = [(C[p][2] if p in C else LEN.get(p, 0)) * (1.7 if i == len(ph) - 1 else 1) for i, (p, _) in enumerate(ph)]       # a shout leans on its last sound
    fixed = sum(size)
    share = max(0.08 * len(ph), secs - fixed) / max(1e-6, sum(w for p, w in ph if p not in C and p not in LEN))
    n = int(secs * SR); K = 1 + n // HOP + N // HOP + 2; T = np.arange(K) * HOP / SR
    segs, t = [], 0.0
    for (p, w), z in zip(ph, size):
        d = z or share * w
        segs.append((p, t, t + d)); t += d
    keys, va, na, env = [], np.zeros(K), np.zeros(K), np.zeros((K, len(FR)))            # formant points, levels, the noise's shape
    voiced = [i for i, s in enumerate(segs) if s[0] in V]
    for i, (p, a, b) in enumerate(segs):
        on = (T >= a) & (T < b)
        if p in V:
            e = min(0.03, (b - a) / 3); keys += [(a + e, V[p]), (b - e, V[p])]; va[on] = SOFT.get(p, 1)
            continue
        nz, vl, _, locus = C[p]
        near = min(voiced, key=lambda j: abs(j - i)); F = V[segs[near][0]]
        if locus:                                                    # the tongue on its way: F1 low, F2 pulled toward the consonant's place
            keys.append(((a + b) / 2, (260, 0.45 * F[1] + 0.55 * locus, F[2])))
        va[on] = vl
        if p == "HH": na[on] = 0.35; env[on] = throat(F) / 8; continue
        f, o, lv = nz; shape = np.exp(-0.5 * (np.log2(np.maximum(FR, 20) / f) / o) ** 2)
        if p in STOPS:                                               # shut, then the burst
            gap = 0.55 if vl else 0.6; x = (T - (a + gap * (b - a))) / (0.022 if vl else 0.035); hit = (x >= 0) & (x < 5); na[hit] = np.maximum(na[hit], lv * np.exp(-x[hit])); env[hit] = shape
        else: na[on] = lv; env[on] = shape
    keys.sort(key=lambda k: k[0]); kt = [k[0] for k in keys]
    k5 = np.hanning(13); k5 /= k5.sum(); sm = lambda v: np.convolve(np.pad(v, 6, "edge"), k5, "valid")
    F = np.stack([sm(np.exp(np.interp(T, kt, [math.log(k[1][j]) for k in keys]))) for j in range(3)], 1)
    H = np.stack([throat(f) for f in F]); H /= np.sqrt((H ** 2).mean(1, keepdims=True)) ** 0.8     # vowels about as loud as each other
    va = sm(va); end = np.clip((secs - T) / 0.015, 0, 1); va *= end; na *= end
    # the rasp read at the speed of the note: it has no throat of its own, so only the note moves
    ts = np.arange(n + N) / SR
    p = np.interp(ts, [q[0] for q in pitch], [q[1] for q in pitch]) if isinstance(pitch, list) else np.full(len(ts), float(pitch))
    p = p + glide * np.clip(1 - ts / 0.12, 0, 1) ** 2 + vib * np.sin(2 * np.pi * 5.6 * ts) * np.clip((ts - 0.35) / 0.4, 0, 1)
    pos = np.cumsum(2 ** (p / 12)) % len(rasp); src = np.interp(pos, np.arange(len(rasp) + 1), np.append(rasp, rasp[0]))
    R = np.random.default_rng(len(text)); breath = 0.6 * R.standard_normal(n + N) + 0.6 * np.resize(loose, n + N)
    A, B = stft(src)[:K], stft(breath)[:K]; k = min(len(A), len(B), K)
    y = istft(A[:k] * H[:k] * va[:k, None], n) + 1.6 * istft(B[:k] * env[:k] * na[:k, None], n)
    y /= np.sqrt(np.mean(y ** 2)) ; return np.tanh(0.45 * y)

def like(rasp, loose, x, pitch=None, mix=1.0):
    """the scream with the moving throat of a recording. pitch None: a flat A2"""
    S = stft(x); E = throat_of(S, 60); n = len(x); k = len(S)
    pos = (np.arange(n + 2 * N) * 2 ** ((pitch or 0) / 12)) % len(rasp); src = np.interp(pos, np.arange(len(rasp) + 1), np.append(rasp, rasp[0]))
    P = np.abs(S) ** 2; hi = P[:, FR > 3000].sum(1) / (P.sum(1) + 1e-9); u = np.clip((hi - 0.35) / 0.3, 0, 1)[:, None]         # hiss: breath instead of rasp
    A, B = stft(src)[:k], stft(np.resize(loose, n + 2 * N) + 0.5 * np.random.default_rng(3).standard_normal(n + 2 * N))[:k]
    y = istft((A * (1 - u) + B * u) * E * (1 + (FR / 2500) ** 2) ** 0.25, n); return np.tanh(0.45 * y / rms(y))


# ---- instruments
U = lambda hz: round(math.log(hz / 40) / math.log(250), 4)
#             (Hz, level): the scream's own 3.1 and 4.8 kHz stay in every vowel, they are what makes it this throat
THROATS = dict(ah=[(900, .5), (1450, .34), (3050, .3), (4800, .16)], oh=[(580, .55), (950, .36), (2900, .2), (4600, .1)],
               ee=[(400, .5), (2250, .36), (3100, .32), (4800, .18)], oo=[(380, .6), (800, .32), (2700, .13), (4400, .06)])

def layers_of(name): return [name] + [f"{name}_f{i}" for i in (2, 3, 4)]

def add_voices(s, gain=None):
    gain = gain or {}
    for v, bands in THROATS.items():
        for kind in ("metal", "metal_choir"):
            name = f"{kind}_{v}"; g = gain.get(name, 1.0)
            for l, (hz, lv) in zip(layers_of(name), bands):
                kw = dict(file="vocals/metal/rasp.wav", keyed=1, filter=1, cutoff=U(hz), resonance=0.45, filter_2=2, cutoff_2=U(hz), res_2=0.35, level=round(min(1, lv * g), 4))
                if kind == "metal": s.inst(l, "sample", loop=1, attack=0.03, release=0.15, reverb=0.2, lfo_rate=5.6, **{"lfo>pitch": 0.2}, **kw)
                else: s.inst(l, "choir", attack=0.12, release=0.5, voices=6, gather=1, drift=0.25, scatter=0.5, chord=1, wander=0, reverb=0.4, **kw)
            s.layers(*layers_of(name))

def sing(s, name, track, beat, beats, pitch, start=None, **kw):
    if name.startswith("metal_choir") is False: kw["start"] = round(s.R.random(), 3) if start is None else start      # every note another stretch of the scream
    for l in layers_of(name): s.note(l, track, beat, beats, pitch=pitch, **kw)

WORDS = {   # file: phonemes, seconds, pitch, glide in, vibrato. A diphthong goes through what lies between (rise: AA AE IH), or it reads as two vowels
    "rise": ("R AA:2 AE IH Z", 1.0, 9, -2, .15), "burn": ("B ER:3 N", 1.0, 9, -3, .2), "fall": ("F AO:3 L", 1.1, [(0, 9), (.5, 9), (1.05, -3)], 0, 0),
    "from_the_ashes": ("F R AH M DH AH AE:1.6 SH IH Z", 1.65, [(0, -3), (.55, -3), (.62, 0), (1.1, 0), (1.2, -2), (1.65, -2)], 0, 0),
    "we_rise": ("W IY:1.5 R AA:3 AE IH:1.3 Z", 2.3, [(0, 0), (.45, 0), (.55, 4), (2.3, 4)], -2, .25),
    "burn_it_down": ("B ER:1.6 N IH T D AE:1.6 AA UW:.8 N", 1.9, [(0, -3), (.6, -3), (.7, -3), (.85, 0), (1.9, -3)], -2, 0)}


def audition(gain):
    s = Song("metal_voice", bpm=132, seed=33, comment="the scream as a voice: shifted, sung, a choir, words", tracks=[(1, 0)] * 6, root=65.4064)
    add_voices(s, gain)
    riff = [(0, 1.5, -3), (1.5, 1.5, 0), (3, 2, 4), (5, 1, 2), (6, 2, 0), (8, 1.5, 5), (9.5, 1.5, 4), (11, 5, -3)]       # F# minor, F#2 up to D3
    b = 0
    s.marker(b, "1 the scream, only shifted")
    for t, d, p in riff: s.clip("scream_shifted", "sample", 0, b + t, d, file="vocals/107033__thebardofblasphemy__long-scream.wav", pitch=p, pitch_mode=1, start=0.1, loop=1, release=0.1, level=0.5, keyed=0)
    b += 18
    for v in THROATS:
        s.marker(b, f"2 sung {v}")
        for t, d, p in riff: sing(s, f"metal_{v}", 1, b + t, d, p)
        b += 18
    s.marker(b, "3 sung, vowels changing")
    for (t, d, p), v in zip(riff, "oh ah ah ee oh ah ee oh".split()): sing(s, f"metal_{v}", 1, b + t, d, p)
    b += 18
    s.marker(b, "4 choir, power chords")
    for k, (p, v) in enumerate([(-3, "ah"), (-2, "ah"), (5, "oh"), (0, "ah")]): sing(s, f"metal_choir_{v}", 2, b + 4 * k, 3.9, p)
    b += 18
    s.marker(b, "5 choir, minor and major")
    for k, (p, c, v) in enumerate([(-3, 5, "oh"), (5, 2, "ah"), (0, 2, "ah"), (-3, 5, "oo")]): sing(s, f"metal_choir_{v}", 2, b + 4 * k, 3.9, p, chord=c)
    b += 18
    for w, (_, secs, *_r) in WORDS.items():
        s.marker(b, f"6 {w}")
        beats = secs * 132 / 60
        for tr in (3, 4): s.clip(f"say_{w}", "sample", tr, b + (tr - 3) * (int(beats) + 2), beats, file=f"vocals/metal/{w}.wav", level=0.55, attack=0.003, release=0.03, keyed=0)
        b += 2 * (int(beats) + 2)
    return s


def finale(gain):
    """projects/struggle/ix_finale.sfx, read only, with a choir on track 23 and the words on 31 over its rework (from bar 18; D E A F#m)"""
    src = open(os.path.join(ROOT, "projects", "struggle", "ix_finale.sfx")).read().rstrip("\n")
    s = Song("ix_finale_voices", bpm=132, seed=34, tracks=[(1, 0)] * 32); add_voices(s, gain); B = 17 * 4
    word = lambda w, beat: s.clip(f"say_{w}", "sample", 31, B + beat, WORDS[w][1] * 132 / 60, file=f"vocals/metal/{w}.wav", level=0.6, attack=0.003, release=0.03, keyed=0)
    for bar in (0, 1, 2, 3, 4, 5, 8, 9, 10, 11, 12, 13, 14):
        sing(s, "metal_choir_" + ("ah", "ah", "oh", "ah")[bar % 4], 23, B + bar * 4, 3.9, (5, 7, 0, -3)[bar % 4])
    word("from_the_ashes", 24.25); word("we_rise", 28.25)                   # the shout is alone in the stop
    for i, w in enumerate(("burn", "burn", "rise")): word(w, 48 + 4 * i)
    word("burn_it_down", 60); word("fall", 64)
    import io
    o = io.StringIO(); s.write(o); new = [l for l in o.getvalue().splitlines() if l.split(" ")[0] in ("inst", "layers", "clip")]
    used = {l.split()[1] for l in new if l.startswith("clip")}
    new = [l for l in new if l.split()[1] in used]
    return "\n".join([src, f"track 23 {MIX[0]:.3f} 0 name=metal_choir", f"track 31 {MIX[1]:.3f} 0 name=metal_words", "eq 23 lowcut=130", "eq 31 lowcut=110 b2=2 b2f=3000 b2q=0.7", *new]) + "\n"


GAIN = dict(metal_oh=1.25, metal_oo=1.5, metal_choir_oh=1.3, metal_choir_oo=1.5)       # measured: each vowel as loud as ah
MIX = (0.8, 0.8)
# tracks: 0 shifted scream, 1 solo, 2 choir, 3 words dry, 4 words again through an amp
AMP = "amp 4 gain=0.1 tight=0.3 boost=0.3 bass=0 mid=0.2 treble=0 presence=0.4 cab=1 gate=0 level=0.6 dynamics=0 double=0\n"
NAMES = ["shifted", "solo", "choir", "words", "words_amp", "spare"]

if __name__ == "__main__":
    a = sys.argv[1:]; rasp, loose = make_rasp()
    if a and a[0] == "--as":
        save(a[2], like(rasp, loose, load(a[1]), float(a[a.index("--pitch") + 1]) if "--pitch" in a else 0)); sys.exit()
    os.makedirs(OUT, exist_ok=True); save(os.path.join(OUT, "rasp.wav"), rasp, 0.8)
    for w, args in WORDS.items(): save(os.path.join(OUT, w + ".wav"), say(rasp, loose, *args))
    f = os.path.join(ROOT, "projects", "metal_voice.sfx")
    if os.path.exists(f) and "--force" not in a: sys.exit("projects/metal_voice.sfx exists: --force to write over it")
    with open(f, "w") as o:
        audition(GAIN).write(o); o.write(AMP)
    f = os.path.join(ROOT, "projects", "struggle", "ix_finale_voices.sfx")
    if os.path.exists(f) and "--force" not in a: sys.exit("projects/struggle/ix_finale_voices.sfx exists: --force to write over it")
    open(f, "w").write(finale(GAIN))
