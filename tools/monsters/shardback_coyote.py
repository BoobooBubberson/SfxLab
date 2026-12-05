#!/usr/bin/env python3
"""The shardback coyote's voice: a coyote that is part rift glass.

    python3 tools/monsters/shardback_coyote.py            # writes projects/shardback_<sound>.sfx, one per sound
    python3 tools/monsters/shardback_coyote.py growl yip  # only those
    JAVA_TOOL_OPTIONS=-Dsfxlab.noautosave=true ./sfxlab --render projects/shardback_growl.sfx renders/shardback_growl.wav

The idea: every animal sound has a glass double. The real voice (coyote, wolf, dog recordings in
samples/monsters) carries the animal; under or after it the same voice comes back as partials with
`stretch` and `purity` up, so its harmonics bend off the series into something bell-like and wrong,
and the hits (bites, hurts, death) crack with crystal. The more hurt it is, the more glass shows:
the growl is mostly animal, the death is mostly glass.

One sound per moment the mod plays a sound (ShardbackCoyoteEntity), lengths fitted to its ticks:

  stalk   ambient while it prowls the ring                     (getAmbientSound, ~1.4 s)
  growl   the crouch telegraph, 14 ticks before the leap         (attack begin, crouch: 0.7 s, ends on the leap)
  snarl   the snap windup, 8 ticks, and the bite at its end      (attack begin, near: 0.4 s + bite)
  yip     the leap itself                                        (leap: was WOLF_AMBIENT)
  whine   a leap that bit nothing, spent on the ground           (leap_miss: was WOLF_WHINE)
  hurt    struck / staggered                                     (getHurtSound, stagger row default)
  howl    the raid call: the pack arriving                       (no hook yet)
  death   decohering: the voice gives up and the glass takes it  (getDeathSound)

Times are seconds (the Song runs at 60 BPM, so a beat is a second).
"""
import os, sys, zlib
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "music"))
from sfxsong import Song

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..")

# The recordings and where their usable moments are (seconds, read off spectrograms 2026-12-05)
COYOTE = ("monsters/freesound_community-coyote-barks-and-howls-79603.mp3", 44.928)
#   3.20-3.38 a short yip, 3.52-3.88 a second yip; 12.84-15.56 the cleanest, loudest howl (rising scoop, falls
#   off at 15.4 into a yelp); 41.64-44.36 a howl that ends in a yelp up and down (44.0)
WOLF = ("monsters/alice_soundz-scary-wolf-growling-224086.mp3", 36.389)
#   a continuous growl broken by inhales (dark gaps at 2.25, 4.95, 5.85, 7.7, 8.55, 13.65, 15.85, 18.8 ...)
#   and snarl bursts (bright: 3.3-3.6, 13.7-14.3, 19.55-19.95, 22.8-23.0, 27.2-27.6, 33.2-33.4)
DOGS = ("monsters/freesound_community-dogs-howling-yelping-distance-far-05-37394.mp3", 5.956)
#   0.74-2.28 a howl with a yelp onset; 4.46-5.54 a yelping cry falling to a whimper
LOWGROWL = ("monsters/low_growl_00001.ogg", 6.037)          # 0.16-4.36 a dark synthetic growl
SNARL2 = ("monsters/monster_snarl_00002.ogg", 6.037)        # 0.22-1.84 a snarl, 2.96-4.82 a brighter second
CRYSTAL = ("monsters/impact_crunch_crystal_00001.ogg", 5.016)  # 0.02-1.54 a glass crunch, the hit at the very start
HISS = ("monsters/monster_hiss_00001.ogg", 6.037)


def at(rec, t):
    """`start` for a sample clip: seconds into the recording as a share of it."""
    return round(t / rec[1], 5)


def tape(seconds, semis):
    """How long `seconds` of a recording plays at a tape shift of `semis`."""
    return seconds * 2 ** (-semis / 12)


def sample(s, name, track, t, dur, rec, from_s, **kw):
    kw.setdefault("keyed", 0)
    s.clip(name, "sample", track, t, dur, file=rec[0], start=at(rec, from_s), **kw)


def glass(s, name, track, t, dur, rec, from_s, **kw):
    """The voice's glass double: its partials, stretched off the harmonic series."""
    base = dict(sines=1.2, residual=0.0, stretch=0.11, purity=1.4, shimmer=0.6, floor=24, min_len=70, keyed=0)
    base.update(kw)
    s.clip(name, "partials", track, t, dur, file=rec[0], start=at(rec, from_s), **base)


def crack(s, name, track, t, dur=0.9, level=0.6, pitch=0.0, **kw):
    """The crystal crunch, its hit at the start."""
    kw.setdefault("release", "full")
    kw.setdefault("env_curve", 0.25)
    sample(s, name, track, t, dur, CRYSTAL, 0.0, level=level, pitch=pitch, attack=0.001, **kw)


def glints(s, name, track, t, dur, level=0.25, **kw):
    """Glass tinkle: sparkle pings, FM'd into something brittle."""
    base = dict(density=18, ping_decay=0.06, spread=1.0, range=1.6, fm_ratio=3.5, fm_depth=1.2,
                pitch=36, cutoff=1.0, attack=0.002, reverb=0.25)
    base.update(kw)
    s.clip(name, "sparkle", track, t, dur, level=level, release="full", **base)


def song(title, comment):
    return Song(title, bpm=60, seed=zlib.crc32(title.encode()), comment=comment,
                tracks=[(1.0, 0, n) for n in
                        ("voice", "voice2", "glass", "crack", "glints", "air", "sub", "", "", "", "", "")])


# ------------------------------------------------------------------------------------------------ the sounds

def stalk():
    """A low, breathy prowl: the wolf growl slowed and darkened, the glass a faint ringing under it."""
    s = song("shardback stalk", "ambient: low prowl growl with a faint glass ring")
    sample(s, "growl", 0, 0.0, 1.45, WOLF, 23.7, level=1.0, pitch=-4, attack=0.12, release=0.5,
           cutoff=0.62, reverb=0.12)
    glass(s, "ring", 2, 0.05, 1.4, WOLF, 23.7, level=0.5, pitch=-4, sines=1.0, stretch=0.14,
          purity=1.6, attack=0.3, release=0.7, cutoff=0.8, filter=2)
    s.clip("breath", "noise", 5, 0.0, 1.4, level=0.12, color=0.6, cutoff=0.55, cutoff_swp=0.1, filter=1,
           resonance=0.3, attack=0.4, release=0.8, keyed=0)
    return s


def growl():
    """The crouch: 0.7 s of rising growl that ends where the leap begins. A glass rattle gathers in it,
    so the telegraph reads even under combat noise."""
    s = song("shardback growl", "crouch telegraph, 0.7 s, rising into the leap")
    d = 0.78
    sample(s, "growl", 0, 0.0, d, WOLF, 5.0, level=0.75, pitch=-2, pitch_swp=2.5, attack=0.05, release=0.08,
           drive=0.1, cutoff=0.82)
    sample(s, "under", 6, 0.0, d, LOWGROWL, 0.6, level=0.55, pitch=-5, attack=0.15, release=0.08,
           cutoff=0.5)
    glass(s, "rattle", 2, 0.0, d, WOLF, 5.0, level=0.9, pitch=-2, pitch_swp=2.5, stretch=0.16, purity=2.0,
          residual=0.0, attack=0.45, release=0.06, env_curve=-0.3, filter=2, cutoff=0.6)
    # the shards on its back chattering: dark random ticks, thickening toward the leap
    s.clip("chatter", "arc", 4, 0.1, d - 0.1, level=0.5, pitch=40, pitch_swp=14, jitter=1.0, burst=0.6,
           color=0.15, misfire=0.5, snap=0.8, ring=0.6, formant=18, attack=0.5, release=0.05,
           env_curve=-0.4, keyed=0, filter=2, cutoff=0.7)
    return s


def snarl():
    """The snap: a short snarl drawn back for 0.4 s, then the jaws shut on a crystal click."""
    s = song("shardback snarl", "snap windup 0.4 s, then the bite")
    sample(s, "snarl", 0, 0.0, 0.48, WOLF, 13.7, level=0.85, pitch=1, attack=0.02, release=0.06,
           pitch_swp=1.5)
    sample(s, "hiss", 1, 0.0, 0.45, SNARL2, 0.25, level=0.4, pitch=3, attack=0.03, release=0.05,
           filter=2, cutoff=0.55)
    glass(s, "edge", 2, 0.05, 0.42, WOLF, 13.7, level=0.35, pitch=1, stretch=0.2, purity=2.0, residual=0.0,
          attack=0.3, release=0.04, filter=2, cutoff=0.65)
    # the bite: crystal crunch + a hard tooth click
    crack(s, "bite", 3, 0.42, dur=0.55, level=0.75, pitch=3, cutoff=0.9)
    s.clip("teeth", "tones", 3, 0.42, 0.06, level=0.5, pitch=40, timbre=2, fm_ratio=4.7, fm_depth=6,
           attack=0.001, release="full", env_curve=0.6, keyed=0)
    glints(s, "shards", 4, 0.43, 0.5, level=0.18, density=24)
    return s


def yip():
    """The leap: a sharp yip as it leaves the ground, a swish of air, glass trailing behind it."""
    s = song("shardback yip", "leap: yip, air swish, glass trail")
    # the howl's rising scoop, cut short and pitched up, is a yip; the dog's cry adds the bark in it
    sample(s, "yip", 0, 0.0, tape(0.24, 3), COYOTE, 12.97, level=1.0, pitch=3, attack=0.004, release=0.09)
    sample(s, "bark", 1, 0.0, tape(0.2, 2), DOGS, 4.62, level=0.6, pitch=2, attack=0.003, release=0.08)
    glass(s, "yip_glass", 2, 0.02, 0.5, COYOTE, 13.06, level=0.6, pitch=3, speed=0.3, stretch=0.13, purity=2.0,
          residual=0.0, attack=0.01, release=0.35, reverb=0.3)
    s.clip("swish", "noise", 5, 0.0, 0.5, level=0.12, color=0.2, filter=1, cutoff=0.55, cutoff_swp=0.3,
           resonance=0.35, attack=0.08, release=0.35, pan=-0.3, pan_swp=0.6, keyed=0)
    glints(s, "trail", 4, 0.08, 0.6, level=0.15, density=12, pan=0.2)
    return s


def whine():
    """Spent after a miss: a falling whimper, and the glass under it sighs downward too."""
    s = song("shardback whine", "leap missed: falling whimper")
    sample(s, "whine", 0, 0.0, 1.1, DOGS, 4.55, level=0.9, pitch=-3, pitch_swp=-3, attack=0.01, release=0.45,
           pitch_mode=1)
    glass(s, "sigh", 2, 0.1, 1.2, DOGS, 4.46, level=0.4, pitch=-3, pitch_swp=-5, stretch=0.12, purity=2.0,
          residual=0.0, attack=0.2, release=0.7, reverb=0.25)
    s.clip("pant", "noise", 5, 0.55, 0.6, level=0.05, color=0.4, filter=1, cutoff=0.6, resonance=0.4,
           attack=0.05, release=0.4, lfo_rate=6, lfo_amp=0.8, keyed=0)
    return s


def hurt():
    """Struck: a yelp cut short by a crack, a shard knocked loose."""
    s = song("shardback hurt", "hurt / stagger: yelp + crystal crack")
    sample(s, "yelp", 0, 0.0, tape(0.22, 5), COYOTE, 12.99, level=1.0, pitch=5, pitch_swp=-3, attack=0.002,
           release=0.08)
    sample(s, "yelp2", 1, 0.12, 0.42, DOGS, 4.66, level=0.55, pitch=1, pitch_swp=-4, attack=0.005, release=0.3)
    crack(s, "crack", 3, 0.0, dur=0.7, level=0.7, pitch=-1)
    glass(s, "ring", 2, 0.03, 0.8, COYOTE, 13.0, level=0.5, pitch=5, stretch=0.18, purity=2.0, residual=0.0,
          speed=0.4, attack=0.005, release=0.7, reverb=0.3)
    glints(s, "chips", 4, 0.02, 0.45, level=0.2, density=30)
    return s


def howl():
    """The raid call: the coyote's howl, and a beat behind it the same howl as glass, splitting into a chord
    as if the pack were one throat."""
    s = song("shardback howl", "raid call: howl with a glass echo that splits into a chord")
    sample(s, "howl", 0, 0.0, 2.8, COYOTE, 12.84, level=0.85, pitch=-2, attack=0.03, release=0.6,
           reverb=0.3)
    glass(s, "ghost", 2, 0.18, 3.2, COYOTE, 12.84, level=0.5, pitch=-2, stretch=0.1, purity=1.6,
          residual=0.1, attack=0.35, release=1.2, reverb=0.5, pan=0.25, gather=0.0)
    s.clip("pack", "choir", 1, 0.35, 3.0, file=COYOTE[0], start=at(COYOTE, 13.1), level=0.35, pitch=-2,
           voices=5, gather=0.2, gather_swp=0.7, chord=12, wander=3, drift=0.3, scatter=0.02, speed=0.8,
           attack=0.6, release=1.2, reverb=0.45, pan=-0.25, keyed=0)
    glints(s, "frost", 4, 1.2, 2.0, level=0.1, density=6, ping_decay=0.2, reverb=0.6)
    return s


def death():
    """Decohering: a last yelp, the howl starting and failing, the glass gathering it into one bell chord,
    then shattering."""
    s = song("shardback death", "decohere: yelp, failing howl, glass takes the voice and shatters")
    sample(s, "yelp", 0, 0.0, tape(0.22, 2), DOGS, 4.6, level=0.9, pitch=2, attack=0.002, release=0.1)
    sample(s, "fail", 1, 0.22, 1.2, COYOTE, 13.04, level=0.9, pitch=-2, pitch_swp=-6, attack=0.04,
           release=0.7, pitch_mode=1, cutoff=0.85, cutoff_swp=-0.3)
    # the glass takes the howl: frozen partials, pulled onto a tritone chord, stretching further
    glass(s, "takeover", 2, 0.3, 1.6, COYOTE, 13.6, level=0.8, pitch=-2, speed=0.05, stretch=0.06,
          purity=1.0, gather=0.0, chord=12, attack=0.5, release=0.25, env_curve=-0.3,
          reverb=0.4)
    s.clip("swell", "noise", 5, 0.4, 1.45, level=0.06, color=0.0, filter=2, cutoff=0.7, cutoff_swp=0.25,
           attack=1.2, release=0.1, env_curve=-0.5, keyed=0)
    # it breaks
    crack(s, "shatter", 3, 1.85, dur=1.4, level=0.85, pitch=-3, reverb=0.35)
    crack(s, "shatter_hi", 3, 1.88, dur=1.0, level=0.45, pitch=5, pan=0.4)
    glints(s, "fall", 4, 1.86, 1.5, level=0.3, density=36, ping_decay=0.12, range=2.0, reverb=0.5)
    s.clip("thud", "tones", 6, 1.85, 0.5, level=0.5, pitch=-14, pitch_swp=-8, timbre=2, attack=0.002,
           release="full", env_curve=0.4, keyed=0)
    return s


SOUNDS = dict(stalk=stalk, growl=growl, snarl=snarl, yip=yip, whine=whine, hurt=hurt, howl=howl, death=death)

if __name__ == "__main__":
    names = [a for a in sys.argv[1:] if not a.startswith("-")] or list(SOUNDS)
    for n in names:
        s = SOUNDS[n]()
        path = os.path.join(ROOT, "projects", f"shardback_{n}.sfx")
        with open(path, "w") as f:
            sys.stderr.write(f"== {path}\n")
            s.write(f)
