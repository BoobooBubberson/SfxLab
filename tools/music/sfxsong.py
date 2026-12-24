"""Tiny helper for writing SfxLab .sfx projects from Python, in beats.

    from sfxsong import Song
    s = Song("Title", bpm=120, seed=1, comment="...")
    s.clip("kick", "tones", 0, beat=0, beats=0.75, level=1, pitch=3, pitch_swp=-22, keyed=0)
    s.clip("pluck", "tones", 3, beat=1, beats=1, timbre=2, cutoff=0.28, env_cut=0.55, mod_decay=0.12)
    s.write()                  # .sfx to stdout, a summary to stderr

Instruments (2026-11-30): declare a patch once and write notes that carry only what differs. The file gets an
`inst` line and short clip lines, and opens in the lab with the instrument editable as one thing (ctrl+I):

    s.inst("pluck", "tones", timbre=1, cutoff=0.28, resonance=0.45, env_cut=0.55, mod_decay=0.12, release=0.2)
    s.note("pluck", 3, beat=1, beats=1, pitch=12)               # the instrument's sound at A3
    s.note("pluck", 3, beat=2, beats=1, pitch=15, level=0.5)    # one note softer

Every song writes `tempo <bpm> <meter>` (meter= in the constructor, "4/4" by default), so the lab shows its bars.

Pitch is semitones from A2 = 110 Hz (see README). Times are beats; the release
fades inside the clip, so give ringing notes their ring in `beats`.

Every key is checked against the PSpec tables in runtime/sfxlab/runtime/Sfx.java, per
clip type (a key another type has is still an error: the loader skips it silently), and a
value outside its slider's range is reported. Outside the repo, set SFX_JAVA or pass
--sfx-java; without either the README's key list is used.
"""
import math, os, random, re, sys

TYPES = dict(cloud=0, tones=1, noise=2, sparkle=3, pluck=4, sample=5, choir=6, partials=7, arc=8, osc=9)

KNOWN = set("""
level attack release pitch pitch_swp cutoff cutoff_swp resonance filter pan pan_swp echo drive
reverb env_curve lfo_rate lfo>pitch lfo>cut lfo>amp flange phaser phaser_rate ph_stages duck
duck_from keyed file
interval timbre detune shimmer fm_ratio fm_depth bank odd/even tilt stretch
color density ping_decay spread damp sustain pick start loop pitch_mode speed
voices gather gather_swp chord wander drift scatter sines residual purity
ring formant burst jitter misfire flicker snap divide
decay sus_level env>cut env>fm mod_decay
feedback pick_pos
filter_2 cutoff_2 res_2 cut_2_follow
wave_1 wave_2 width mix sync noise key_track legato unison phase palm_mute even_ring
""".split())
NOT_SLIDERS = {"file", "keyed"}
# Python-friendly spellings of the keys with > or / in them
ALIASES = {"lfo_pitch": "lfo>pitch", "lfo_cut": "lfo>cut", "lfo_amp": "lfo>amp", "odd_even": "odd/even",
           "env_cut": "env>cut", "env_fm": "env>fm"}

TRACKS = 32   # the most timeline tracks, 0-31 in the file (the lab numbers them from 1 and shows as many as a project uses, 12 at least; 12 until 2026-12-20)

CHORD = dict(octaves=0, power=1, major=2, unison=3, sus4=4, minor=5, harm7=6, overtones=7,
             maj7=8, penta=9, augment=10, harm11=11, tritone=12)


def _find_sfx_java():
    path = os.environ.get("SFX_JAVA")
    if "--sfx-java" in sys.argv:
        path = sys.argv[sys.argv.index("--sfx-java") + 1]
    if path:
        return path
    here = os.path.dirname(os.path.abspath(__file__))
    guess = os.path.join(here, "..", "..", "runtime", "sfxlab", "runtime", "Sfx.java")
    return guess if os.path.exists(guess) else None


def _specs(path):
    """Per clip type: {key: (min, max)}, read from the PSpec tables in Sfx.java."""
    src = open(path, encoding="utf-8").read()
    consts = {"NCHORD": len(re.findall(r'"[^"]+"', re.search(r"CHORD_NAMES = \{(.*?)\};", src, re.S).group(1))),
              "TRACKS": TRACKS, "PH_MAX": 12}
    for name, val in re.findall(r"\b(TB_HARM|PH_MAX)\s*=\s*(\d+)\b", src):   # sizes the specs use as a slider's max
        consts[name] = int(val)
    def ev(e):
        for k, v in consts.items():
            e = e.replace(k, str(v))
        return float(eval(e, {"__builtins__": {}}))
    def specs(block):
        return {n.replace(" ", "_"): (ev(a), ev(b)) for n, a, b, _ in
                re.findall(r'new PSpec\("([^"]+)",\s*([^,]+),\s*([^,]+),\s*([^)]+)\)', block)}
    common = specs(re.search(r"PSpec\[\] COMMON = \{(.*?)\};", src, re.S).group(1))
    tail = specs(re.search(r"PSpec\[\] TAIL_SPECS = \{(.*?)\};", src, re.S).group(1))
    extras = re.search(r"PSpec\[\]\[\] EXTRAS = \{(.*?)\n    \};", src, re.S).group(1)
    per = [specs(b) for b in extras.split("withLfo(")[1:]]
    if len(per) != len(TYPES):
        raise RuntimeError(f"{path}: found {len(per)} type tables, expected {len(TYPES)}")
    return [{**common, **tail, **e} for e in per]


def _allowed_keys():
    path = _find_sfx_java()
    if not path:
        return None, "README list"
    return _specs(path), os.path.relpath(path)


def cutoff_for_hz(hz):
    """The cutoff slider value u for a frequency: 40 Hz * 250^u."""
    return max(0.0, min(1.0, math.log(hz / 40.0) / math.log(250.0)))


def hz(pitch):
    return 110.0 * 2 ** (pitch / 12.0)


def ticker_pitch(bpm, per_beat=4):
    """Arc pitch whose divide=4 pulse train fires `per_beat` ticks per beat."""
    rate = bpm / 60.0 * per_beat
    return 12 * math.log2(rate * 16 / 110.0)


def _fmt(v):
    if isinstance(v, bool):
        return "1" if v else "0"
    if isinstance(v, int):
        return str(v)
    if isinstance(v, float):
        s = f"{v:.4f}".rstrip("0").rstrip(".")
        return s if s not in ("-0", "") else "0"
    return str(v)


def curve(target, depth, points, len=0, loop=False, shape="lines"):
    """A control curve (the lab's shapes panel, Y): a breakpoint shape sent to one param with a depth.
    target   a param's key ("cutoff", "pitch", "pan", "fm_depth" ...; any continuous slider), "volume" (multiplies
             the level by 1 + depth * y), "fader" (Song.lane() only: the track's volume AFTER its compressor and
             amp, times 1 + depth * y), or "c2.depth" / "c2.rate" to scale a LATER curve of the same list
    depth    what it adds to the param at y = 1, in the param's own units (cutoff: 0.125 = an octave)
    points   [(x, y), ...] with x 0..1 ascending and y -1..1
    len      seconds for one pass; 0 = the whole note (or lane)
    loop     go round (an LFO of any shape) instead of holding the last value
    shape    "lines", "smooth" or "steps"
    Pass a list of them as curves=[...] to inst() or clip(); or give one to Song.lane()."""
    if shape not in ("lines", "smooth", "steps"):
        raise ValueError(f"curve shape {shape!r}: lines, smooth or steps")
    if not 2 <= builtins_len(points) <= 32:
        raise ValueError("a curve takes 2..32 points")
    xs = [x for x, _ in points]
    if xs != sorted(xs) or xs[0] < 0 or xs[-1] > 1 or any(abs(y) > 1 for _, y in points):
        raise ValueError(f"curve points {points}: x ascending within 0..1, y within -1..1")
    flags = ("l" if loop else "") + {"lines": "", "smooth": "s", "steps": "h"}[shape] or "-"
    return f"{ALIASES.get(target, target)}/{_fmt(float(depth))}/{_fmt(float(len))}/{flags}/" + ";".join(f"{_fmt(float(x))}:{_fmt(float(y))}" for x, y in points)


builtins_len = len


def _curve_tokens(kw):
    """Takes curves=[...] out of a clip's or instrument's keys and returns its crv= tokens (with a leading space each)."""
    cs = kw.pop("curves", None) or []
    if builtins_len(cs) > 8:
        raise ValueError("a clip takes 8 curves")
    return "".join(f" crv={c}" for c in cs)


class Song:
    def __init__(self, title, bpm, seed, comment="", loop=0, tracks=None, root=110.0, meter="4/4"):
        self.title, self.bpm, self.comment, self.loop, self.root = title, bpm, comment, loop, root
        if not re.fullmatch(r"\d+/\d+", meter):
            raise ValueError(f"meter {meter!r}: write it like 4/4 or 7/8")
        self.meter = meter
        self.insts = {}                         # name -> (type, kw): `inst` lines; their notes carry overrides only
        self.kits = []                          # (name, prefix): `kit` lines, a drum kit's instruments (see layer_kit.py)
        self.layer_sets = []                    # (head, layer...): `layers` lines, instruments that play as one
        self.chokes = []                        # `choke` lines: drums whose hits cut each other (the lab trims them)
        self.spb = 60.0 / bpm
        self.R = random.Random(seed)            # seeds + musical randomness
        self.tracks = tracks or [(1.0, 0)] * 6  # (volume, mute)
        self.clips = []
        self.lanes = []                         # `lane` lines: curves in timeline time, for a track's clips
        self.warnings = set()
        self.short_env = {}                     # clip name -> worst loss (dB) from release > length
        self.max_beat = None                    # set for loops: clips are cut to end by here
        self.allowed, self.allowed_src = _allowed_keys()

    def _check(self, name, typ, kw):
        if " " in name or not name:
            raise ValueError(f"clip name {name!r}: no spaces")
        if typ not in TYPES:
            raise ValueError(f"unknown clip type {typ!r}")
        if self.allowed is None:
            bad = [k for k in kw if k not in KNOWN]
        else:
            spec = self.allowed[TYPES[typ]]
            bad = [k for k in kw if k not in spec and k not in NOT_SLIDERS]
            for k, v in kw.items():
                if k in spec and not isinstance(v, str):
                    lo, hi = spec[k]
                    if not lo - 1e-9 <= v <= hi + 1e-9:
                        self.warnings.add(f"{name}.{k}={v} outside its slider {lo:g}..{hi:g}")
        if bad:
            raise ValueError(f"{name} ({typ}): no such key(s) {bad} (checked against {self.allowed_src})")

    def inst(self, name, typ, len=None, **kw):
        """Declares an instrument: a patch its notes (note(), or clip() with the same name and type) inherit.
        `len` (seconds) is the length a pad or key plays it at in the lab's jam mode (the `len=` of its line)."""
        kw = {ALIASES.get(k, k): v for k, v in kw.items()}
        if kw.get("release") == "full":
            raise ValueError(f"inst {name}: release='full' depends on a note's length; give it per note")
        crv = _curve_tokens(kw)                 # curves=[curve(...)]: they play on every note of the instrument
        self._check(name, typ, kw)
        if len is not None:
            kw["len"] = float(len)
        self.insts[name] = (typ, kw)
        self.inst_curves = getattr(self, "inst_curves", {})
        self.inst_curves[name] = crv

    def marker(self, beat, name):
        """A named marker on the lab's timeline (no sound); spaces become underscores."""
        self.markers = getattr(self, "markers", []) + [(beat * self.spb, name.replace(" ", "_"))]

    def lane(self, track, beat, beats, crv):
        """A lane: a curve() in timeline time over beats [beat, beat + beats), for every clip on `track` (None: on
        every track) that has the param. A filter opening across a section, a fade, a swell. A curve on "fader"
        turns the track itself, after its amp: -6 dB over a section is curve("fader", -0.5, [(0, 1), (1, 1)])."""
        if track is not None and not 0 <= track < TRACKS:
            raise ValueError(f"track {track} out of 0-{TRACKS - 1}")
        if crv.split("/")[0].startswith("c") and "." in crv.split("/")[0]:
            raise ValueError("a lane moves a param or the volume, not another curve")
        self.lanes.append(("all" if track is None else str(track), beat * self.spb, beats * self.spb, crv))

    def kit(self, name, prefix):
        """Declares a drum kit: the instruments named `prefix`... (`--bank` carries the line into the bank, whose menu
        then offers the kit whole or drum by drum). The engine and the mod skip the line."""
        if " " in name or " " in prefix or not prefix:
            raise ValueError(f"kit {name!r} {prefix!r}: no spaces, and a prefix ('-' for unprefixed drums)")
        self.kits.append((name, prefix))

    def layers(self, head, *layers):
        """Declares a layered instrument: these instruments play as one, `head` leading (in the lab a note of the head
        brings the layers' notes with it; a melodic layer keeps its interval to the head). `--bank` carries the line
        into the bank. The engine and the mod skip the line: write every layer's notes, as the lab does."""
        if not layers or any(" " in n for n in (head, *layers)):
            raise ValueError(f"layers {head!r}: a head and at least one layer, no spaces")
        self.layer_sets.append((head, *layers))

    def choke(self, *drums):
        """A choke group: these drums (heads) cut each other, each hit ending where the group's next begins. The lab
        trims the notes (to their instrument's length, or the gap) whenever the project is edited."""
        self.chokes.append(drums)

    def note(self, name, track, beat, beats, seed=None, **kw):
        """A note of an instrument: kw are the note's overrides (its pitch, a level ...)."""
        if name not in self.insts:
            raise ValueError(f"note {name}: declare it first with inst()")
        self.clip(name, self.insts[name][0], track, beat, beats, seed=seed, **kw)

    def clip(self, name, typ, track, beat, beats, seed=None, **kw):
        kw = {ALIASES.get(k, k): v for k, v in kw.items()}   # env_cut= for env>cut, and so on
        if not 0 <= track < TRACKS:
            raise ValueError(f"track {track} out of 0-{TRACKS - 1}")
        while len(self.tracks) <= track:        # a track past the listed ones gets a line of its own
            self.tracks = list(self.tracks) + [(1.0, 0)]
        crv = _curve_tokens(kw)                 # curves=[curve(...)] on a whole clip (a note takes its instrument's)
        if crv and name in self.insts:
            raise ValueError(f"{name}: a note plays its instrument's curves; give curves= to inst()")
        self._check(name, typ, kw)
        if crv:
            kw["crv"] = crv
        base = self.insts[name][1] if name in self.insts and self.insts[name][0] == typ else {}
        base = {k: v for k, v in base.items() if k != "len"}
        eff = {**base, **kw}                   # what the note plays, for the checks below
        if self.max_beat is not None:          # looping projects: keep tails inside the loop
            beats = min(beats, self.max_beat - beat)
        if beats <= 0:
            raise ValueError(f"{name} at beat {beat}: non-positive length")
        # the envelope is min(t / attack, (dur - t) / release) ^ 8^env_curve: a release longer than the
        # clip means it starts already partway down its fade (peak dur/release before the curve)
        dur_s = beats * self.spb
        if kw.get("release") == "full":           # percussive: decay across the whole clip
            kw["release"] = round(max(0.0, dur_s - eff.get("attack", 0.02)), 4)
            eff["release"] = kw["release"]
        rel, att = eff.get("release", 0.25), eff.get("attack", 0.02)
        if att + rel > dur_s * 1.001:
            peak = min(1.0, dur_s / (att + rel)) ** (8 ** eff.get("env_curve", 0.0))
            self.short_env[name] = max(self.short_env.get(name, 0), -20 * math.log10(max(peak, 1e-6)))
        seed = self.R.getrandbits(63) if seed is None else seed
        self.clips.append((beat * self.spb, beats * self.spb, name, TYPES[typ], track, seed, kw))

    def auto_insts(self):
        """Makes an instrument of every clip name that has none: what all its clips say alike (every key they all
        carry with one value) goes to the `inst` line and off the notes, so the file opens in the lab with each sound
        editable as one thing (ctrl+I) and renders exactly as before. Call it last, before write()."""
        groups = {}
        for c in self.clips:
            groups.setdefault((c[2], c[3]), []).append(c)
        names = {v: k for k, v in TYPES.items()}
        for (name, t), cs in groups.items():
            if name in self.insts or any(n == name and tt != t for (n, tt) in groups):
                continue                        # declared already, or one name on two clip types: left as whole clips
            if any("crv" in c[6] for c in cs):
                continue                        # clips with their own curves stay whole clips
            first = cs[0][6]
            common = {k: v for k, v in first.items() if all(k in c[6] and c[6][k] == v for c in cs)}
            if not common:
                continue
            self.insts[name] = (names[t], common)
            for c in cs:
                for k in common:
                    del c[6][k]

    AMP_KEYS = ("gain", "tight", "boost", "bass", "mid", "treble", "presence", "cab", "gate", "level", "dynamics", "double")

    def amp(self, track, **kw):
        """A guitar amp on a track (Amp.java): every clip on it is summed into one amp and cab. Keys default to Amp's
        own; cab 0 off, 1 4x12, 2 1x12, 3 tiny. Pluck clips on the track can then use `feedback`."""
        bad = [k for k in kw if k not in self.AMP_KEYS]
        if bad:
            raise ValueError(f"amp: unknown key(s) {bad}; known: {self.AMP_KEYS}")
        if not hasattr(self, "amps"):
            self.amps = {}
        self.amps[track] = kw

    COMP_KEYS = ("thresh", "ratio", "attack", "release", "makeup")

    EQ_KEYS = ("lowcut", "low", "lowf", "b1", "b1f", "b1q", "b2", "b2f", "b2q", "high", "highf")

    def eq(self, track, **kw):
        """An equaliser on a track (Eq.java), after its compressor and amp: lowcut Hz (20: off), low / b1 / b2 / high dB (0) at
        lowf / b1f / b2f / highf Hz, and the bells' widths b1q / b2q (1; higher is narrower)."""
        bad = [k for k in kw if k not in self.EQ_KEYS]
        if bad:
            raise ValueError(f"eq: unknown key(s) {bad}; known: {self.EQ_KEYS}")
        if not hasattr(self, "eqs"):
            self.eqs = {}
        self.eqs[track] = kw

    SPACE_KEYS = ("echo_left", "echo_right", "repeats", "echo_dark", "echo_thin", "echo_level", "echo_duck",
                  "room_pre", "room_length", "room_damp", "room_thin", "room_level", "room_duck")

    def space(self, **kw):
        """The one echo and one room every clip's `echo` and `reverb` feed (Space.java). echo_left / echo_right in seconds
        (0.31, 0.37; 0.75 * self.spb is a dotted eighth), repeats 0..0.9 (0.5), echo_dark / echo_thin Hz, room_pre ms, room_length s
        (1.18), room_damp (0.3), room_thin Hz, echo_level / room_level dB, echo_duck / room_duck 0..1. Without it: the fixed ones."""
        bad = [k for k in kw if k not in self.SPACE_KEYS]
        if bad:
            raise ValueError(f"space: unknown key(s) {bad}; known: {self.SPACE_KEYS}")
        self.space_kw = kw

    MASTER_KEYS = ("glue", "ratio", "attack", "release", "volume", "warmth", "ceiling", "recovery")

    def master(self, **kw):
        """The whole mix's last stage (Master.java): glue dBFS (-12) with ratio (1: off), attack and release ms (30, 200),
        volume dB (0), warmth 0..1 (0), ceiling dBFS (-1), recovery ms (120). Without it: the old output curve."""
        bad = [k for k in kw if k not in self.MASTER_KEYS]
        if bad:
            raise ValueError(f"master: unknown key(s) {bad}; known: {self.MASTER_KEYS}")
        self.master_kw = kw

    def comp(self, track, **kw):
        """A compressor on a track (Comp.java): thresh dBFS (-24), ratio (4), attack and release ms (10, 150), makeup
        dB (6). It works on the whole track; on a track with an amp it comes before the amp (a sustain pedal)."""
        bad = [k for k in kw if k not in self.COMP_KEYS]
        if bad:
            raise ValueError(f"comp: unknown key(s) {bad}; known: {self.COMP_KEYS}")
        if not hasattr(self, "comps"):
            self.comps = {}
        self.comps[track] = kw

    GUITAR_KEYS = ("strum", "pattern", "accent", "ring", "scratch", "tuning", "legato", "anchor", "wander")

    def guitar(self, track, **kw):
        """A guitarist on a track (Guitarist.java): chords written as stacked notes are fitted to strings, strummed
        (down on the beat, up between, `strum` ms per string), and a new note on a string cuts the old one."""
        bad = [k for k in kw if k not in self.GUITAR_KEYS]
        if bad:
            raise ValueError(f"guitar: unknown key(s) {bad}; known: {self.GUITAR_KEYS}")
        if not hasattr(self, "guitars"):
            self.guitars = {}
        self.guitars[track] = kw

    def write(self, out=None):
        out = out or sys.stdout
        out.write("# SfxLab project v2: clip name type track start dur seed key=value...\n")
        out.write(f"# '{self.title}' - {self.comment}\n")
        out.write(f"loop {self.loop}\nroot {self.root:.4f}\n")
        out.write(f"tempo {_fmt(float(self.bpm))} {self.meter}\n")
        for name, prefix in self.kits:
            out.write(f"kit {name} {prefix}\n")
        for d in self.layer_sets:
            out.write("layers " + " ".join(d) + "\n")
        for g in self.chokes:
            out.write("choke " + " ".join(g) + "\n")
        for i, tr in enumerate(self.tracks):   # (volume, mute) or (volume, mute, name): the lab shows the name
            vol, mute, name = (tuple(tr) + (None,))[:3]
            out.write(f"track {i} {vol:.3f} {mute}" + (f" name={name.replace(' ', '_')}" if name else "") + "\n")
        for tr, kw in sorted(getattr(self, "amps", {}).items()):
            out.write(f"amp {tr}" + "".join(f" {k}={_fmt(v)}" for k, v in kw.items()) + "\n")
        for tr, kw in sorted(getattr(self, "eqs", {}).items()):
            out.write(f"eq {tr}" + "".join(f" {k}={_fmt(v)}" for k, v in kw.items()) + "\n")
        if getattr(self, "space_kw", None) is not None:
            out.write("space" + "".join(f" {k}={_fmt(v)}" for k, v in self.space_kw.items()) + "\n")
        if getattr(self, "master_kw", None) is not None:
            out.write("master" + "".join(f" {k}={_fmt(v)}" for k, v in self.master_kw.items()) + "\n")
        for tr, kw in sorted(getattr(self, "comps", {}).items()):
            out.write(f"comp {tr}" + "".join(f" {k}={_fmt(v)}" for k, v in kw.items()) + "\n")
        for tr, kw in sorted(getattr(self, "guitars", {}).items()):
            out.write(f"guitar {tr}" + "".join(f" {k}={_fmt(v)}" for k, v in kw.items()) + "\n")
        for tr, start, dur, crv in self.lanes:
            out.write(f"lane {tr} {start:.4f} {dur:.4f} {crv}\n")
        for t, name in getattr(self, "markers", []):
            out.write(f"marker {t:.4f} {name}\n")
        for name, (typ, kw) in self.insts.items():
            params = "".join(f" {k}={_fmt(v)}" for k, v in kw.items())
            out.write(f"inst {name} {TYPES[typ]}{params}{getattr(self, 'inst_curves', {}).get(name, '')}\n")
        for start, dur, name, t, track, seed, kw in sorted(self.clips, key=lambda c: (c[0], c[4])):
            params = " ".join(f"{k}={_fmt(v)}" for k, v in kw.items() if k != "crv")
            out.write(f"clip {name} {t} {track} {start:.4f} {dur:.4f} {seed} {params}{kw.get('crv', '')}\n")
        self.summary()

    def summary(self):
        end = max(s + d for s, d, *_ in self.clips)
        per = [0] * len(self.tracks)
        for c in self.clips:
            per[c[4]] += 1
        # peak simultaneous clips (a rough cost for live playback)
        ev = sorted([(s, 1) for s, d, *_ in self.clips] + [(s + d, -1) for s, d, *_ in self.clips])
        cur = peak = 0
        for _, e in ev:
            cur += e
            peak = max(peak, cur)
        if self.insts:
            sys.stderr.write(f"{self.title}: instruments {', '.join(self.insts)}\n")
        sys.stderr.write(f"{self.title}: {len(self.clips)} clips, {end:.1f} s, per track {per}, "
                         f"peak {peak} at once; keys checked against {self.allowed_src}\n")
        for w in sorted(self.warnings):
            sys.stderr.write(f"  warning: {w}\n")
        for n, loss in sorted(self.short_env.items()):
            if loss > 0.5:
                sys.stderr.write(f"  warning: {n}: release (or attack + release) longer than the clip; "
                                 f"it never reaches full level, up to {loss:.0f} dB down\n")
