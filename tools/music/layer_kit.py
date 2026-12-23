"""Layered drum kits: every drum a stack of short layers, the way a real hit is a stack of events.

    from layer_kit import LayerKit, KITS
    kit = LayerKit(song, KITS["studio"], tracks={"kick": 0, "snare": 1})   # declares the kit's instruments
    kit.hit("kick", beat, vel=1.0); kit.hit("tom", beat, vel=0.8, tom=2); kit.hit("hat", beat, vel=0.4)

The noise kit (noise_kit.py) plays each drum as one filtered noise burst. That gets the knock right but leaves
the drums without the parts that make a kit sound like objects being hit:

- a BODY with a pitch: a kick is a ~55 Hz sine that starts higher and drops; a snare's shell rings near 190 Hz;
  a tom is a membrane, whose overtones are NOT harmonic (1, 1.59, 2.14, 2.65 ...). A tones bank with
  `stretch=-0.3` puts harmonic h at h^0.7: 1, 1.62, 2.16, 2.64, 3.09, close to a drumhead's own modes.
- a fast PITCH DROP at the strike. `pitch_swp` is linear in semitones over the whole clip, so a long body clip
  only droops; the drop is its own short clip (`kick_punch`, 50 ms) laid over the body.
- METAL that is metal: a hat or cymbal is a cluster of inharmonic partials with noise on top, not white noise.
  The 808 rings six square waves at 205-800 Hz through a high-pass; here a tones pair (saw timbre, so a dozen
  harmonics each, an un-musical interval between them) frequency-modulated at an irrational ratio.
- an EXPONENTIAL decay (`decay` with `sus_level=0`) instead of the linear release, and filters that close with
  the hit (`env>cut` with a short `mod decay`), so a hit is bright for its first milliseconds and dark after.
- VELOCITY that changes the sound, not only its level: softer hits are darker (lower cutoffs, less FM) and
  shorter, as a drum is. Ghost notes then sit behind the beat instead of being quiet copies of it.

Layer names follow the lab's pad rule: `snare_wires` layers onto the `snare` pad, so the jam pads fill with
whole drums (kick+kick_thump+kick_click ...), and the lab places, selects and edits each drum as one hit.
Each instrument carries `len=`, its jam-pad length. In the bank the kits are prefixed (studio_kick, tr_kick ...).
"""
import math
from dataclasses import dataclass, field
from sfxsong import cutoff_for_hz, curve, ALIASES


def p_hz(f):
    """The tones/noise `pitch` for a frequency (110 Hz * 2^(pitch/12))."""
    return 12 * math.log2(f / 110.0)


@dataclass
class Layer:
    suffix: str            # "" for the drum's head layer, else the `_suffix` of its instrument name
    typ: str
    len: float             # s
    p: dict
    soft: dict = field(default_factory=dict)   # what the param becomes at vel 0 (added (1 - vel) * delta)
    vel_len: float = 0.0   # how much shorter at vel 0 (fraction)

    def params(self):
        q = {ALIASES.get(k, k): v for k, v in self.p.items()}
        q.setdefault("attack", 0.001)
        q.setdefault("keyed", 0)
        q.setdefault("release", round(max(0.004, self.len - q["attack"]) if "decay" not in q else min(0.06, self.len * 0.3), 4))
        return q


def L(suffix, typ, length, soft=None, vel_len=0.0, **p):
    return Layer(suffix, typ, length, p, soft or {}, vel_len)


# ---------------------------------------------------------------------------------------------------------------
# The studio kit: an acoustic-leaning kit with electronic punch
# ---------------------------------------------------------------------------------------------------------------
TOMS = [196, 165, 131, 110, 87, 73]        # Hz, high to floor (G3 E3 C3 A2 F2 D2)

STUDIO = {
    "kick": [
        # the body: a sine (timbre 2) at ~62 Hz drooping 2.3 st as it rings, falling exponentially; FM at ratio 1
        # for its first ~12 ms gives the attack a knock of harmonics and leaves a pure sine
        L("", "tones", 0.55, soft={"fm_depth": -1.0}, vel_len=0.2,
          level=0.95, pitch=p_hz(62), pitch_swp=-2.3, timbre=2, interval=0, decay=0.16, sus_level=0,
          fm_ratio=1, fm_depth=1.5, mod_decay=0.012),
        # the drop: noise through a resonant low-pass that falls from ~3 kHz to ~90 Hz in its first 20-40 ms
        # (env>cut on a short mod decay: exponential, where `cutoff_swp` is linear over the clip). A sine drop
        # laid over the body cancels it wherever their phases cross; noise only adds.
        L("thump", "noise", 0.2, soft={"env>cut": -0.15, "resonance": -0.2},
          level=0.5, color=0.5, filter=0, cutoff=0.15, resonance=0.8, env_cut=0.45, mod_decay=0.02, decay=0.05,
          sus_level=0),
        # the beater: a few ms of high-passed noise
        L("click", "noise", 0.04, soft={"cutoff": -0.08},
          level=0.22, color=0.0, filter=2, cutoff=cutoff_for_hz(3000), decay=0.005, sus_level=0),
    ],
    "snare": [
        # the wires: noise through a high-pass at ~1.5 kHz, a fast exponential fall, a touch of room
        L("", "noise", 0.32, soft={"cutoff": 0.06, "decay": -0.03}, vel_len=0.3,
          level=0.62, color=0.15, filter=2, cutoff=cutoff_for_hz(1500), env_cut=0.08, mod_decay=0.03,
          decay=0.085, sus_level=0, reverb=0.18),
        # the shell: 190 Hz with drumhead overtones (bank, stretch -0.3), bending down a little
        L("body", "tones", 0.22, soft={"bank": -0.3},
          level=0.62, pitch=p_hz(190), pitch_swp=-1.5, timbre=2, interval=0, bank=0.8, stretch=-0.3, tilt=-0.5,
          decay=0.045, sus_level=0),
        # the stick: the noise kit's band-passed crack, short
        L("crack", "noise", 0.05, soft={"cutoff": -0.08},
          level=0.5, color=0.3, filter=1, cutoff=0.74, resonance=0.2, decay=0.012, sus_level=0),
    ],
    "hat": [
        # metal: a saw pair 6.8 st apart (540 / 800 Hz, the 808 cowbell's two) FM'd at an irrational ratio, high-passed
        L("", "tones", 0.09, soft={"cutoff": -0.05}, vel_len=0.3,
          level=0.30, pitch=p_hz(540), interval=6.8, timbre=1, fm_ratio=1.4142, fm_depth=4.5, env_fm=0,
          filter=2, cutoff=cutoff_for_hz(7000), resonance=0.25, decay=0.022, sus_level=0, pan=-0.25),
        # air on top
        L("air", "noise", 0.07, soft={"cutoff": -0.04},
          level=0.18, color=0.0, filter=2, cutoff=cutoff_for_hz(9000), decay=0.018, sus_level=0, pan=-0.25),
    ],
    "open_hat": [
        L("", "tones", 0.55, soft={"cutoff": -0.05},
          level=0.24, pitch=p_hz(540), interval=6.8, timbre=1, fm_ratio=1.4142, fm_depth=4.5, env_fm=0,
          filter=2, cutoff=cutoff_for_hz(6500), resonance=0.25, decay=0.16, sus_level=0, pan=-0.2),
        L("air", "noise", 0.5,
          level=0.14, color=0.0, filter=2, cutoff=cutoff_for_hz(8000), decay=0.14, sus_level=0, pan=-0.2),
    ],
    "pedal_hat": [   # the foot: a short chick, mostly the closing click
        L("", "tones", 0.05,
          level=0.16, pitch=p_hz(540), interval=6.8, timbre=1, fm_ratio=1.4142, fm_depth=3.0, env_fm=0,
          filter=1, cutoff=cutoff_for_hz(5000), resonance=0.35, attack=0.006, decay=0.012, sus_level=0, pan=-0.25),
    ],
    "ride": [
        # the ping: a sine bell at ~620 Hz with an inharmonic FM partner, and a long low wash under it
        L("", "tones", 1.6, soft={"fm_depth": -1.0},
          level=0.14, pitch=p_hz(620), interval=7.7, timbre=2, fm_ratio=2.76, fm_depth=2.6, env_fm=0.5,
          mod_decay=0.08, filter=2, cutoff=cutoff_for_hz(900), decay=0.55, sus_level=0, pan=0.35, reverb=0.15),
        L("wash", "tones", 1.6,
          level=0.16, pitch=p_hz(430), interval=11.3, timbre=1, fm_ratio=1.531, fm_depth=5.5, env_fm=0,
          filter=2, cutoff=cutoff_for_hz(4500), decay=0.45, sus_level=0, pan=0.35, reverb=0.15, shimmer=0.4),
        L("tick", "noise", 0.03,
          level=0.12, color=0.0, filter=1, cutoff=cutoff_for_hz(6000), resonance=0.3, decay=0.006, sus_level=0, pan=0.35),
    ],
    "crash": [
        # dense metal that darkens as it rings (env>cut on a slow mod decay), with a noise splash on top
        L("", "tones", 3.5, soft={"cutoff": -0.04},
          level=0.28, pitch=p_hz(390), interval=10.7, timbre=1, fm_ratio=1.618, fm_depth=6.5, env_fm=0.3,
          mod_decay=0.6, filter=2, cutoff=cutoff_for_hz(2500), env_cut=0.12, detune=0.6, shimmer=0.5,
          decay=0.9, sus_level=0, pan=0.25, reverb=0.35),
        L("splash", "noise", 2.0,
          level=0.22, color=0.0, filter=2, cutoff=cutoff_for_hz(5000), env_cut=0.08, mod_decay=0.25,
          decay=0.45, sus_level=0, pan=0.25, reverb=0.35),
    ],
    "tom": [
        # a drumhead: sine + stretched bank (membrane modes), the pitch bending down as the head relaxes
        L("", "tones", 0.7, soft={"bank": -0.3}, vel_len=0.25,
          level=0.75, pitch=p_hz(131), pitch_swp=-2.5, timbre=2, interval=0, bank=0.9, stretch=-0.3, tilt=-0.7,
          fm_ratio=1, fm_depth=1.2, mod_decay=0.01, decay=0.22, sus_level=0, reverb=0.2),
        L("stick", "noise", 0.04,
          level=0.25, color=0.2, filter=1, cutoff=cutoff_for_hz(2200), resonance=0.25, decay=0.008, sus_level=0),
    ],
    "clap": [
        # three hands a few ms apart: an arc firing every 9 ms (each pulse a noise burst), a band-pass on it,
        # then the room's tail
        L("", "arc", 0.034,
          level=0.75, pitch=p_hz(111), snap=0.0, burst=3.0, jitter=0.1, color=0.0, filter=1,
          cutoff=cutoff_for_hz(1300), resonance=0.25, release=0.002),
        L("tail", "noise", 0.32, soft={"decay": -0.03},
          level=0.45, color=0.1, filter=1, cutoff=cutoff_for_hz(1200), resonance=0.2, attack=0.026,
          decay=0.07, sus_level=0, reverb=0.3),
    ],
    "rim": [
        # a stick on the hoop: a 455 Hz ping (the 808 rimshot's) sharpened by FM that falls away in ~6 ms
        L("", "tones", 0.07,
          level=0.4, pitch=p_hz(455), interval=0, timbre=2, fm_ratio=3.66, fm_depth=2.5, mod_decay=0.006,
          decay=0.018, sus_level=0, pan=0.1),
        L("click", "noise", 0.02,
          level=0.25, color=0.0, filter=1, cutoff=cutoff_for_hz(3500), resonance=0.3, decay=0.004, sus_level=0, pan=0.1),
    ],
    "shaker": [
        L("", "noise", 0.09, soft={"cutoff": -0.05},
          level=0.32, color=0.0, filter=2, cutoff=cutoff_for_hz(6000), attack=0.012, decay=0.03, sus_level=0, pan=0.4),
    ],
    "cowbell": [
        # the 808 cowbell: two square-ish tones at 540 and 800 Hz, band-passed, a fast drop then a short ring
        L("", "tones", 0.35,
          level=0.22, pitch=p_hz(540), interval=6.8, timbre=1, filter=1, cutoff=cutoff_for_hz(1800), resonance=0.2,
          decay=0.025, sus_level=0.22, release=0.2, pan=0.15),
    ],
}

# ---------------------------------------------------------------------------------------------------------------
# TR: a drum machine in the 808's manner. Its circuits are the recipe: a kick that is a long sine boom, a snare of
# two sines plus noise, hats of six square waves at unrelated pitches through a high-pass, a cowbell of two of them.
# ---------------------------------------------------------------------------------------------------------------
_HAT6 = [(205.3, 304.4), (369.6, 522.7), (540.0, 800.0)]   # the 808's six oscillators, in three tones pairs


def _metal(length, level, cutoff_hz, decay, pan, attack=0.001, res=0.3):
    out = []
    for i, (a, b) in enumerate(_HAT6):
        out.append(L("" if i == 0 else "abc"[i], "tones", length, soft={"cutoff": -0.05},
                     level=level, pitch=p_hz(a), interval=12 * math.log2(b / a), timbre=1, filter=2,
                     cutoff=cutoff_for_hz(cutoff_hz), resonance=res, attack=attack, decay=decay, sus_level=0, pan=pan))
    return out


TR = {
    "kick": [
        L("", "tones", 0.9, soft={"fm_depth": -0.6}, vel_len=0.15,
          level=1.0, pitch=p_hz(50), pitch_swp=-1.5, timbre=2, interval=0, decay=0.32, sus_level=0,
          fm_ratio=1, fm_depth=0.8, mod_decay=0.008, drive=0.08),
        L("thump", "noise", 0.15, soft={"env>cut": -0.15},
          level=0.32, color=0.6, filter=0, cutoff=0.12, resonance=0.6, env_cut=0.4, mod_decay=0.03, decay=0.05,
          sus_level=0),
    ],
    "snare": [
        # two sines, 180 and 330 Hz: harmonic 2 of a tones bank lands on 330 when stretch is -0.126 (2^0.874 = 1.83)
        L("", "tones", 0.25, soft={"bank": -0.4},
          level=0.6, pitch=p_hz(180), pitch_swp=-1.0, timbre=2, interval=0, bank=1.0, stretch=-0.126, tilt=-1.0,
          decay=0.06, sus_level=0),
        L("snappy", "noise", 0.3, soft={"cutoff": 0.05, "decay": -0.03}, vel_len=0.3,
          level=0.6, color=0.0, filter=2, cutoff=cutoff_for_hz(1800), decay=0.075, sus_level=0),
    ],
    "hat": _metal(0.08, 0.3, 4500, 0.018, -0.2),
    "open_hat": _metal(0.6, 0.22, 4200, 0.18, -0.15),
    "clap": [
        L("", "arc", 0.044, level=0.8, pitch=p_hz(100), snap=0.0, burst=3.0, jitter=0.15, color=0.0, filter=1,
          cutoff=cutoff_for_hz(1100), resonance=0.3, release=0.002),
        L("tail", "noise", 0.45, soft={"decay": -0.04},
          level=0.5, color=0.05, filter=1, cutoff=cutoff_for_hz(1100), resonance=0.3, attack=0.036,
          decay=0.11, sus_level=0, reverb=0.25),
    ],
    "tom": [   # 808 toms: a sine bending down, no drumhead overtones
        L("", "tones", 0.6, vel_len=0.2,
          level=0.8, pitch=p_hz(131), pitch_swp=-3.5, timbre=2, interval=0, fm_ratio=1, fm_depth=0.6,
          mod_decay=0.008, decay=0.2, sus_level=0),
    ],
    "rim": [
        L("", "tones", 0.05, level=0.4, pitch=p_hz(455), interval=0, timbre=2, fm_ratio=3.66, fm_depth=2.0,
          mod_decay=0.005, decay=0.012, sus_level=0, filter=2, cutoff=cutoff_for_hz(300)),
    ],
    "cowbell": [
        L("", "tones", 0.4, level=0.26, pitch=p_hz(540), interval=6.8, timbre=1, filter=1,
          cutoff=cutoff_for_hz(2600), resonance=0.25, decay=0.02, sus_level=0.25, release=0.25, pan=0.15),
    ],
    "shaker": [   # the maracas: a few ms of high-passed noise
        L("", "noise", 0.04, level=0.3, color=0.0, filter=2, cutoff=cutoff_for_hz(5500), decay=0.012,
          sus_level=0, pan=0.35),
    ],
    "crash": _metal(3.0, 0.11, 3500, 0.8, 0.25, res=0.15) + [
        L("splash", "noise", 2.0, level=0.18, color=0.0, filter=2, cutoff=cutoff_for_hz(6000), decay=0.5,
          sus_level=0, pan=0.25, reverb=0.3),
    ],
}

# ---------------------------------------------------------------------------------------------------------------
# Foundry: an industrial kit for the mod's machine halls. Its drums are things in a workshop: the kick a driven
# boom with a steam hiss, the snare an anvil (a tones bank stretched UP, +0.22, the way struck metal's overtones
# spread), toms of hanging pipe, hats a valve tick and a steam vent that flutters, the clap a ratchet.
# ---------------------------------------------------------------------------------------------------------------
FOUNDRY = {
    "kick": [
        L("", "tones", 0.5, soft={"fm_depth": -1.0}, vel_len=0.2,
          level=0.8, pitch=p_hz(55), pitch_swp=-3, timbre=2, interval=0, decay=0.14, sus_level=0,
          fm_ratio=1, fm_depth=2.0, mod_decay=0.015, drive=0.35, filter=0, cutoff=cutoff_for_hz(1500)),
        L("thump", "noise", 0.18, soft={"env>cut": -0.15},
          level=0.55, color=0.4, filter=0, cutoff=0.18, resonance=0.85, env_cut=0.5, mod_decay=0.018, decay=0.05,
          sus_level=0, drive=0.3),
        L("hiss", "noise", 0.12,
          level=0.12, color=0.0, filter=2, cutoff=cutoff_for_hz(5000), attack=0.004, decay=0.03, sus_level=0),
    ],
    "snare": [
        # the anvil: a bright metal ring, gone in a quarter second
        L("", "tones", 0.4, soft={"bank": -0.4, "fm_depth": -1.0},
          level=0.42, pitch=p_hz(415), pitch_swp=-0.3, timbre=2, interval=0, bank=1.0, stretch=0.22, tilt=-0.2,
          fm_ratio=2.41, fm_depth=1.6, mod_decay=0.02, decay=0.07, sus_level=0, reverb=0.12),
        L("grit", "noise", 0.25, soft={"cutoff": 0.05}, vel_len=0.3,
          level=0.5, color=0.2, filter=1, cutoff=cutoff_for_hz(2800), resonance=0.35, decay=0.06, sus_level=0,
          drive=0.4, reverb=0.25),
        L("body", "tones", 0.15,
          level=0.5, pitch=p_hz(160), pitch_swp=-2, timbre=2, interval=0, decay=0.035, sus_level=0),
    ],
    "hat": [   # a valve tick: a high sine pinged hard by FM
        L("", "tones", 0.05, soft={"fm_depth": -1.5},
          level=0.18, pitch=p_hz(2200), interval=0, timbre=2, fm_ratio=2.41, fm_depth=3.5, env_fm=0.6,
          mod_decay=0.006, decay=0.012, sus_level=0, filter=2, cutoff=cutoff_for_hz(3000), pan=-0.3),
        L("air", "noise", 0.05,
          level=0.14, color=0.0, filter=2, cutoff=cutoff_for_hz(8000), decay=0.01, sus_level=0, pan=-0.3),
    ],
    "open_hat": [   # a steam vent: hiss with a valve's flutter (square LFO on the level), choked like a hat
        L("", "noise", 0.5,
          level=0.2, color=0.0, filter=2, cutoff=cutoff_for_hz(4500), resonance=0.3, attack=0.01, decay=0.2,
          sus_level=0, lfo_rate=19, lfo_amp=0.35, lfo_shape=2, pan=-0.2),
    ],
    "tom": [   # hanging pipe: a stretched bank (overtones spread up), long ring
        L("", "tones", 1.0, soft={"bank": -0.3}, vel_len=0.3,
          level=0.5, pitch=p_hz(131), pitch_swp=-0.4, timbre=2, interval=0, bank=0.9, stretch=0.14, tilt=-0.6,
          fm_ratio=1.41, fm_depth=1.0, mod_decay=0.01, decay=0.35, sus_level=0, reverb=0.3),
        L("stick", "noise", 0.03,
          level=0.25, color=0.0, filter=1, cutoff=cutoff_for_hz(3500), resonance=0.3, decay=0.005, sus_level=0),
    ],
    "clap": [   # a ratchet: an arc firing at random about every 15 ms, each crack a dark click
        L("", "arc", 0.12, level=0.75, pitch=p_hz(70), snap=0.6, burst=3.5, jitter=0.35, color=0.3, filter=1,
          cutoff=cutoff_for_hz(1800), resonance=0.3, decay=0.06, sus_level=0.2, reverb=0.2),
    ],
    "crash": [   # a sheet of metal shaken: dense FM, a slow wobble, a long dark tail
        L("", "tones", 3.0,
          level=0.24, pitch=p_hz(180), interval=13.3, timbre=1, fm_ratio=1.27, fm_depth=7.0, env_fm=0.4,
          mod_decay=0.5, detune=0.8, shimmer=0.7, filter=2, cutoff=cutoff_for_hz(1500), decay=0.8, sus_level=0,
          lfo_rate=5.5, lfo_cut=0.06, reverb=0.4, pan=0.25),
        L("splash", "noise", 1.5, level=0.16, color=0.1, filter=2, cutoff=cutoff_for_hz(4000), decay=0.35,
          sus_level=0, reverb=0.4, pan=0.25),
    ],
    "rim": [   # a hammer on a bolt
        L("", "tones", 0.12, level=0.35, pitch=p_hz(1250), interval=0, timbre=2, bank=0.8, stretch=0.25,
          tilt=-0.4, decay=0.03, sus_level=0, pan=0.15),
    ],
}



def _mix(kit, **gains):
    for drum, g in gains.items():
        for lay in kit[drum]:
            lay.p["level"] = round(min(1.0, lay.p["level"] * g), 3)


# Each kit's balance, set against the noise kit's (its drums relative to its kick, RMS over the audition groove,
# rendered one drum at a time: snare -4, toms -9, ride -12, hats -25 dB). The levels above are the sounds'
# own; these move whole drums.
_mix(STUDIO, kick=0.7, snare=1.22, hat=0.8, open_hat=0.8, pedal_hat=0.8, tom=0.63, ride=1.33, clap=1.95,
     shaker=1.3)
_mix(TR, kick=0.5, snare=1.64, hat=2.0, open_hat=2.0, tom=1.0, clap=2.7, shaker=4.4, rim=1.6, cowbell=1.3, crash=1.4)
_mix(FOUNDRY, kick=0.6, snare=1.1, hat=1.35, open_hat=1.2, clap=1.33)

# ---------------------------------------------------------------------------------------------------------------
# Metal (2026-12-22): two sets of hats and cymbals only, for any kit. What the older ones lack, measured against recorded
# hits: a body (1.5-4 kHz), a top that dies before the body does, and overtones that do not move together. A piece of
# metal here is up to four layers with a job and a decay each:
#   stick   a few ms of noise, broad
#   body    a tones bank stretched to h^1.3: two dozen separate modes, the ones you could hum. Rings longest
#   (head)  the shimmer: a low saw pair FM'd at an irrational ratio, a lattice of hundreds of lines. The FM depth falls
#           with the ring (env>fm, mod decay), so it thins and darkens as metal does. Never `shimmer`: it moves every
#           line at once and the cymbal wobbles
#   air     noise above 8 kHz; on the big ones it blooms (a slow attack) after the stick, then goes first
# ---------------------------------------------------------------------------------------------------------------
def _cym(length, f, iv, hp, lv, dec, pan=0.0, ratio=1.4142, fm=5.0, thin=0.5, body=None, air=None, stick=None, room=0.0, bloom=0.001, soft_cut=-0.06, res=0.05, top=4500, close=0.2):
    """lv, dec: the shimmer's level and decay. body = (level, Hz, decay, high-pass Hz), air = (level, Hz, decay, attack), stick = (level, Hz, ms).
    top: where the body stops, Hz. close: how far a low-pass falls over the shimmer (0.125 an octave), from 10 kHz"""
    rv = {"reverb": room} if room else {}
    out = [L("", "tones", length, soft={"cutoff": soft_cut, "fm_depth": -1.5}, vel_len=0.15,
             level=lv, pitch=p_hz(f), interval=iv, timbre=1, fm_ratio=ratio, fm_depth=fm, env_fm=thin, mod_decay=dec * 0.8,
             filter=2, cutoff=cutoff_for_hz(hp), resonance=res, attack=bloom, decay=dec, sus_level=0, pan=pan,
             filter_2=1, cutoff_2=1.0, curves=[curve("cutoff_2", -close, [(0, 0), (0.12, 0.3), (0.5, 0.8), (1, 1)])], **rv)]
    if body:
        out.append(L("body", "tones", length, soft={"tilt": -0.3},
                     level=body[0], pitch=p_hz(body[1]), interval=7.13, timbre=2, bank=1, stretch=0.3, tilt=0.35, filter_2=1, cutoff_2=cutoff_for_hz(top),
                     harmonics=min(24, math.ceil((top * 1.5 / body[1]) ** (1 / 1.3))),   # none past the filter: each one costs
                    
                     filter=2, cutoff=cutoff_for_hz(body[3]), decay=body[2], sus_level=0, pan=pan, **rv))
    if air:
        out.append(L("air", "noise", min(length, max(0.03, air[2] * 5 + air[3])), soft={"cutoff": -0.05},
                     level=air[0], color=0.0, filter=2, cutoff=cutoff_for_hz(air[1]), attack=air[3], decay=air[2], sus_level=0, pan=pan, **rv))
    if stick:
        out.append(L("stick", "noise", 0.03, soft={"cutoff": -0.12},
                     level=stick[0], color=0.0, filter=1, cutoff=cutoff_for_hz(stick[1]), resonance=0.05, attack=0.0005, decay=stick[2] / 1000, sus_level=0, pan=pan))
    return out


BRASS = {
    "hat": _cym(0.24, 317, 5.37, 4200, 0.30, 0.042, -0.25, body=(0.16, 410, 0.034, 1800), air=(0.16, 8500, 0.028, 0.001), stick=(0.30, 4500, 4)),
    "half_hat": _cym(0.55, 317, 5.37, 3600, 0.30, 0.11, -0.25, fm=5.5, thin=0.35, body=(0.14, 410, 0.09, 1600), air=(0.16, 8000, 0.09, 0.002), stick=(0.28, 4500, 4)),
    "open_hat": _cym(1.3, 317, 5.37, 3400, 0.28, 0.26, -0.25, fm=5.5, thin=0.35, body=(0.13, 410, 0.30, 1500), air=(0.16, 8000, 0.17, 0.003), stick=(0.28, 4500, 4)),
    "pedal_hat": _cym(0.09, 317, 5.37, 3000, 0.24, 0.014, -0.25, fm=4.0, bloom=0.005, body=(0.20, 390, 0.016, 1200), stick=(0.12, 2600, 5)),
    "ride": _cym(2.8, 263, 6.41, 2800, 0.22, 0.50, 0.35, ratio=1.618, fm=5.5, thin=0.5, body=(0.20, 335, 0.62, 900), air=(0.05, 8500, 0.16, 0.004), stick=(0.45, 5000, 5), room=0.12),
    "ride_bell": _cym(2.4, 263, 6.41, 3000, 0.13, 0.40, 0.35, ratio=1.618, fm=5.0, body=(0.42, 560, 0.55, 500), stick=(0.35, 4200, 4), room=0.12),
    "crash": _cym(5.0, 229, 5.83, 2300, 0.30, 1.00, 0.25, ratio=1.618, fm=6.5, thin=0.75, bloom=0.006, body=(0.17, 290, 1.25, 700), air=(0.24, 7500, 0.42, 0.020), stick=(0.35, 4500, 7), room=0.25),
    "dark_crash": _cym(6.0, 171, 6.71, 1300, 0.32, 1.25, -0.30, ratio=1.531, fm=5.5, thin=0.9, bloom=0.010, body=(0.12, 215, 1.60, 450), air=(0.13, 6500, 0.35, 0.030), stick=(0.25, 3200, 7), room=0.3, soft_cut=-0.04),
    "splash": _cym(1.6, 367, 5.11, 3200, 0.30, 0.30, 0.4, ratio=1.618, fm=6.0, thin=0.7, bloom=0.003, body=(0.13, 455, 0.36, 1200), air=(0.24, 8000, 0.17, 0.008), stick=(0.35, 5000, 5), room=0.2),
    # a china is a crash bent the wrong way: trashy, so its lattice goes through the drive and keeps its middle
    "china": _cym(3.2, 197, 4.27, 1500, 0.24, 0.55, -0.4, ratio=1.273, fm=7.5, thin=0.6, bloom=0.004, body=(0.15, 245, 0.65, 800), air=(0.18, 7000, 0.28, 0.012), stick=(0.35, 3500, 6), room=0.2),
}
BRASS["china"][0].p["drive"] = 0.25

NEON = {
    # hats as the reference songs have them: a peak at 4-8 kHz, a tail of about a tenth of a second, a little pitch in the noise
    "hat": _cym(0.20, 433, 6.37, 5000, 0.26, 0.034, 0.15, fm=2.6, thin=0.3, res=0.3, air=(0.30, 6500, 0.030, 0.0005), stick=(0.30, 6000, 3)),
    "open_hat": _cym(0.75, 433, 6.37, 4400, 0.24, 0.13, 0.15, fm=2.6, thin=0.2, res=0.35, air=(0.30, 6000, 0.12, 0.001), stick=(0.25, 6000, 3)),
    "tick": [L("", "tones", 0.05, soft={"fm_depth": -1.0}, level=0.4, pitch=p_hz(2450), interval=3.7, timbre=2, fm_ratio=2.618, fm_depth=2.4, env_fm=1,
               mod_decay=0.004, filter=2, cutoff=cutoff_for_hz(3000), decay=0.009, sus_level=0, pan=-0.35)],
    "ride": _cym(1.6, 466, 7.07, 4000, 0.20, 0.32, 0.3, ratio=1.531, fm=2.2, thin=0.5, res=0.2, body=(0.16, 620, 0.30, 1500), air=(0.16, 7500, 0.18, 0.001), stick=(0.30, 6000, 3)),
    "crash": _cym(3.6, 311, 6.37, 2600, 0.26, 0.70, 0.25, ratio=1.531, fm=4.0, thin=0.7, res=0.15, air=(0.36, 5500, 0.50, 0.004), stick=(0.3, 5000, 5), room=0.2),
    "shaker": [L("", "noise", 0.14, soft={"cutoff": -0.05}, level=0.4, color=0.0, filter=1, cutoff=cutoff_for_hz(6200), resonance=0.25, attack=0.022, decay=0.028, sus_level=0, pan=0.4)],
}

# against the studio kit's, RMS over the first quarter second above 700 Hz
_mix(BRASS, hat=1.6, half_hat=1.25, open_hat=1.15, pedal_hat=1.6, ride=1.2, ride_bell=0.7, dark_crash=0.95, splash=1.1, china=0.75)
_mix(NEON, hat=1.8, open_hat=1.4, ride=1.2, shaker=0.5)

KITS = {"studio": STUDIO, "tr": TR, "foundry": FOUNDRY, "brass": BRASS, "neon": NEON}

# The drums a groove names, in the lab's pad order (kick, snare, hats ...): see SfxLab.PAD_ORDER
ORDER = ["kick", "snare", "hat", "open_hat", "clap", "tom", "rim", "ride", "crash", "shaker", "cowbell", "pedal_hat"]


class LayerKit:
    """A kit's instruments in a Song, and its hits as notes. Velocity 0..1 scales level (vel^1.4), darkens
    (each layer's `soft`) and shortens (`vel_len`); `human` adds small per-hit level / pitch scatter."""

    def __init__(self, song, kit=STUDIO, tracks=None, prefix="", human=0.0, drums=None, choke=True, gain=1.0):
        self.s, self.kit, self.prefix, self.human, self.gain = song, kit, prefix, human, gain
        self.tracks = tracks or {}
        self.choke = choke
        self.open_clips = []      # open hat clips a closed hat can choke
        for d in (drums or kit):
            if d not in kit:
                continue
            for lay in kit[d]:
                q = lay.params()
                q["level"] = round(min(1.0, q["level"] * gain), 4)
                song.inst(self.name(d, lay), lay.typ, len=lay.len, **q)

    def name(self, drum, lay):
        return self.prefix + drum + ("_" + lay.suffix if lay.suffix else "")

    def track(self, drum):
        return self.tracks.get(drum, self.tracks.get("*", 0))

    def hit(self, drum, beat, vel=1.0, tom=None, length=None, **over):
        if drum not in self.kit:
            raise ValueError(f"this kit has no {drum}")
        R = self.s.R
        vel = max(0.0, min(1.2, vel))
        if self.human:
            vel *= 1 + self.human * (R.random() - 0.5) * 0.3
        if self.choke and drum in ("hat", "pedal_hat", "half_hat"):
            self._choke(beat)
        start = len(self.s.clips)
        for lay in self.kit[drum]:
            base = lay.params()
            kw = {}
            kw["level"] = round(min(1.0, base["level"] * self.gain * vel ** 1.4), 4)
            for k, dv in lay.soft.items():
                k = ALIASES.get(k, k)
                b = base.get(k, 0.0)
                if k == "fm_depth":
                    kw[k] = max(0.0, b + dv * (1 - min(vel, 1)))
                else:
                    kw[k] = b + dv * (1 - min(vel, 1))
            if drum == "tom":
                f = TOMS[(tom or 0) % len(TOMS)]
                shift = p_hz(f) - p_hz(131)
                if lay.typ == "tones":
                    kw["pitch"] = base["pitch"] + shift
                else:
                    kw["cutoff"] = min(1.0, base.get("cutoff", 1.0) + shift * math.log(2) / math.log(250) / 12)
                kw["pan"] = 0.35 - 0.14 * ((tom or 0) % 6)
            if self.human and lay.typ == "tones" and "pitch" in base:
                kw["pitch"] = kw.get("pitch", base["pitch"]) + self.human * (R.random() - 0.5) * 0.2
            n = lay.len * (1 - lay.vel_len * (1 - min(vel, 1)))
            if length is not None and lay.len >= 0.2:
                n = min(n, length)
            if "decay" in base:
                # keep the release a short fade at the clip's end
                kw["release"] = round(min(base["release"], n * 0.3), 4)
            kw.update(over)
            self.s.note(self.name(drum, lay), self.track(drum), beat, n / self.s.spb, **kw)
        if drum in ("open_hat", "half_hat"):
            self.open_clips += list(range(start, len(self.s.clips)))

    def _choke(self, beat):
        """A closed hat stops a ringing open hat: its clips end here with a 15 ms fade."""
        t = beat * self.s.spb
        keep = []
        for i in self.open_clips:
            st, dur, name, typ, tr, seed, kw = self.s.clips[i]
            if st < t < st + dur:
                nd = t - st + 0.015
                kw = dict(kw); kw["release"] = 0.015
                self.s.clips[i] = (st, nd, name, typ, tr, seed, kw)
            elif t <= st:
                keep.append(i)
        self.open_clips = keep
