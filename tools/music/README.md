# Writing music as .sfx

A handover for making music in SfxLab by writing `.sfx` files from Python scripts, as the pieces
here were (2026-11-08). The lab was built for spell sounds, but its clip types (a Tesla coil, a
choir grown from any recording, partials resynthesis, a bendable tuning) make unusual instruments.

| Script | Piece |
|---|---|
| `hymn_for_a_dead_coil.py` | D phrygian, 170 BPM, breakbeat + choir + Tesla-coil lead. `--riff pluck\|twin\|glitch\|swarm` picks the guitar (swarm the favourite, glitch close; pluck sounded 8-bit) |
| `tritave_signal.py` | alien: Bohlen-Pierce tuning (13 steps per 3:1, no octaves), 7/8, arc voice forming vowels |
| `overclock.py` | drum and bass into breakcore, F minor, 174 BPM: amen break, reese, vowel coil lead, choir gathering in the breakdown, tape-stop ending (combat) |
| `cathedral_of_rust.py` | half-time doom, D minor, 66 BPM: the D-major cello turned minor through partials `gather`, chanting coil, anvil, clockwork ticker (dread / boss) |
| `lantern_market.py` | G major in just intonation, 96 BPM swung, loops: FM kalimba, swung plucks, tuned FM toks, a 7/4 seventh on the V7 (hub / safe room) |
| `sunfall.py` | cinematic, D minor to D major, 84 BPM: a cloud Deep Note, cloud sections as string ostinato and horns, braams, taiko and timpani, the strings melting back to cloud in the bridge |
| `hoarfrost.py` | ambient exploration loop, D major pentatonic, 72 BPM, no drums: clouds gathering into and out of focus, struck singing bowl, a random-firing arc as frost crackle, blizzard wind |
| `the_coil_forgets.py` | the sad one, D minor, 56 BPM: the lament bass (D C# C B Bb A) as a ground, felt piano from tones, the coil as a voice singing sighs, cello partials, cloud strings, choir; at the end the voice misfires more each note until it stops |
| `instruments.py` | an audition sheet: 19 instruments built from the clip types (felt and electric piano, marimba, vibraphone, music box, tubular bell, pipe organ, clarinet, flute, ocarina, reed, violin, harp, koto, sitar, fretless bass, didgeridoo, wind chimes, choir), each a function to copy, levels matched to -20 dB; `--list` prints the running order |
| `envelope_ab.py` | before and after the envelope controls: felt piano, marimba, electric piano, violin, then brass, synth pluck and acid bass (new), each pair loudness-matched |
| `the_coil_remembers.py` | part II, D minor, 112 BPM (twice part I's 56, so the ground keeps its pace): the coil learns its phrase back, acid bass and synth pluck, brass stabs, the ground as a chromatic metal riff on the heavy guitar, the G major held, and the phrase part I broke off finally resolving to D. 1321 clips; renders ~1.8x real time on two cores |
| `nine_lives.py` | part III, nine variations on the coil's theme, one turn of the ground each: kitten mews answering, trip-hop with frozen-meow harmony, four on the floor with a meow solo, a double-time break with meow chords and a dead stop, the metal riff with meows in thirds and a yowl, a breakdown where a meow takes over the phrase, the ground in 7/8, everything at once, and a purr. 1791 clips, ~2x real time to render on two cores |
| `meows.py` | the cat recordings as instruments: `meow` (tape-pitched sampler), `mew` (the kitten's four, chopped), `meow_hold` (frozen to a tone), `meow_partials` (resynthesised, gathered onto chords), `meow_choir`; pitches calibrated by rendering |
| `meow_audition.py` | eight ways to play the meows, each on the coil's phrase, for comparing |
| `choir_of_claws.py` | symphonic metal, D Phrygian, 140 BPM: the gallop riff up front, cloud strings throughout (stabs, an ostinato, pads, tremolo), the noise kit, a trio of meows in close harmony on the chorus melody over the meow choir, a meow shred solo, the last chorus a half step up. 2536 clips; ~1.2x real time on two cores, the choirs the main cost |
| `skirmish.py` | 'Dusk at the Hen House', written as the mod's raid score and called hen_raid until 2026-12-08 (Ferris's own song is the raid's now, `projects/hen_raid.sfx`; this one waits for other content): E minor (the coyote howl's own E up to B), 132 BPM, a 16-bar loop of six stems (heart, drums, bass, pluck, alarm, horn) that the game mixes live by the raid's signals. Every track stands alone and stacks; nothing fades by itself. What the mod's player takes is in its docs/score.md |
| `skirmish_parts.py` | that score's other projects, each a file of its own that the mod's map names: the lull (a SECTION, a loop moved to on a bar line) and seven MOMENTS (one-shots laid over whatever plays: a wave landing, a hen taken, saved, lost, a coyote open, the raid won, lost). `--all` writes them into projects/. `skirmish.py last` writes the last wave's section |
| `hen_raid_parts.py` | the same seven moments for Ferris's own raid song (`projects/hen_raid.sfx`, written in the lab, C at 120 BPM): skirmish_parts.py's notes a major third down. `--all` writes `projects/hen_raid_<moment>.sfx` |
| `noise_kit.py` | a drum kit of noise clips only: the kick (cutoff 0.7 swept by -1; the piece uses it with resonance 0.6, brown noise, drive 0.4), snare (band-passed crack + a short closing thump), hats, ride, toms (resonant band-pass gliding onto each note), crash, swell |
| `kit_audition.py` | the kit in one groove with seven kick variants, then toms and cymbals |
| `layer_kit.py` | layered drum kits (2026-12-08): every drum a stack of short layers (body, drop, click, wires, metal ...), velocity that darkens and shortens as well as quietens, open hats choked by closed ones. Three kits: `studio`, `tr` (the 808's circuits), `foundry` (a machine hall: anvil snare, pipe toms, valve hats, steam vent, ratchet). Layer names fill the jam pads with whole drums |
| `layer_kit_audition.py` | `--ab`: one eight-bar groove five ways (noise kit, studio at full velocity, studio as written, TR, Foundry), loudness-matched; `--kits` writes `projects/kit_<name>.sfx` (the kit's instruments named `<kit>_<drum>[_<layer>]`, a `kit` line, one track per drum, the groove); `./sfxlab --bank projects/kit_<name>.sfx` puts a kit in the bank |
| `wip_song.py` | Bubby's prog song: `projects/struggle/wip.sfx` (movement I, F# phrygian on paper, hopeful in practice) plus movement II (phrygian metal riff, blast beat, acoustic) and III (the reprise: the theme home in A, both themes at once, ending on F# major). Writes `projects/struggle/wip_song.sfx`; edit `wip.sfx` and re-run |
| `vowels.py` | Sung vowels as layered instruments: solo `voice_ah` / `voice_oh` / `voice_ee` / `voice_oo` and `choir_ah` / `choir_oo`, each a harmonic buzz through fixed formant band-passes (one layer per formant). Writes the audition `projects/vowels.sfx`; `./sfxlab --bank projects/vowels.sfx` banks them with their `layers` lines. `add_voice()` / `sing()` use them from another script |
| `guitar_demo.py` | the track amp (2026-12-14/15): palm-muted E minor chugs, every hit a strummed three-string power chord, double-tracked by the amp's `double`; then a legato lick (picked notes, hammer-ons, a slide) into a held lead bent D to E that sustains on `feedback` (0.5 holds, 0.85 blooms into the octave) |
| `guitarist_demo.py` | the guitarist (2026-12-15): Em C G D written as plain stacked notes in a strum rhythm, played by a guitarist on the track (strings, down/up strums, ring, chks); `--plain` writes the same notes without one, to compare |
| `synth_guitar.py` | synth guitars (2026-12-19): electric guitar tones from `osc` clips through the track amp (`sg_rhythm`, `sg_chug`, `sg_crunch`, `sg_clean`, `sg_chorus`, `sg_lead`, `sg_scream`, `sg_fuzz`), each a layered instrument (the oscillators + a pick click). Writes the audition `projects/synth_guitar.sfx`: the pluck playing the first riff for comparison, each tone in turn, a legato lick, and the track compressor as a sustain pedal on the pluck; `add_tone()` / `play()` / `chord()` use them from another script |
| `low_end.py` | a new kick, snare and split bass for `wip_v` (2026-12-21): `projects/struggle/wip_v_mix2.sfx` from `wip_v_mix1.sfx`, and `projects/low_end_audition.sfx`, old then new. Its header has what was measured |
| `space_mix.py` | `projects/struggle/wip_v_mix3.sfx` from `wip_v_mix2.sfx` (2026-12-21): the echo and room set for the song, and `sg_lead` eased in the breakdown |
| `rolling_bass.py` | rolling basses (2026-12-21): six short pieces (`projects/roll_1_psy` .. `roll_6_fingers`), each getting its roll another way: short notes and `env>cut`, acid slides into an amp at `cab` 0, a reese under a lane-steered phaser, vowel curves, one held note cut up by lanes, and string + sine + FM knock layers. Bars 1-8 of each build the sound in steps, a marker on each. Faders in `rolling_bass_faders.json`, set by measuring stems |
| `dubstep.py` | dubstep (2026-12-24): four short tracks, `projects/dub_1_undertow` (deep, 140), `dub_2_wobble` (the wobble's speed is the riff), `dub_3_teeth` (FM growls, vowels, sync screeches), `dub_4_aurora` (melodic, 150). One instrument per wobble speed (`wob_3` = three a beat), `wob_fall` / `wob_rise` drawn by hand; sidechains are `fader` lanes a bar long. Won't write over a project without `--force`. Faders in `dubstep_faders.json`, set by measuring stems |
| `dub_metal.py` | `projects/dub_5_battering_ram.sfx` (2026-12-24): dubstep and metal as one machine, E phrygian dominant, 140 BPM. `morph()` (a guitar chord taken over by a growl with two `fader` lanes), `chop()` (a held guitar wall cut at the bass's wobble speeds, after the amp), `stop()` (the lead alone in a dead bar), `whammy()` and `bomb()` (stepped and falling `pitch` lanes). Growls from `dubstep.py`, lead / nylon / wah from `wip_ix`. Won't write over the project without `--force` |
| `ix_studies.py` | two stretches of `wip_ix` as they are, then reworked (2026-12-24): `projects/struggle/ix_handoff.sfx` (bars 142-157), `ix_finale.sfx` (193-208) and `ix_brutal.sfx` (179-184: the two heavy hits made a section, with `variant()` instruments that carry their own curves: `heavy_dive`, `heavy_sway_2`, `heavy_wow_1`, and `cut()` / `suck()` / `hand()` as fader lanes). `projects/struggle/wip_x.sfx` is the whole song with the three in their places (142-162, 181-201, 212-231); the generator refuses to overwrite it without `--force`. Tracks 0-16 are wip_ix's, new parts on 17 and up. `harmony()`: a diatonic third below, moved to a chord note where the melody rests; `twin()` copies the melody's notes, picks and hammer-ons to a second guitar; `room()`: a `fader` lane that dips the band under each drum hit. Needs wip_ix's bars where they were that day |
| `metal_voice.py` | a metal voice from the long scream (2026-12-24): its own throat divided out and the rest tuned to A2 (`samples/vocals/metal/rasp.wav`, a loop), then put through fixed formant band-passes: `metal_ah` / `oh` / `ee` / `oo` to play and `metal_choir_*` with chords; `say()` bakes words from ARPAbet phonemes; `--as speech.wav out.wav` makes the scream follow a recording. Writes `projects/metal_voice.sfx` (the audition, a marker on each) and `projects/struggle/ix_finale_voices.sfx`. The wavs are not in git: run it to rebuild them |
| `../music_video/` | the video of `projects/struggle/Bubby's Futile Struggle.sfx` (2026-12-25), drawn by shaders from the song's own notes: `make.sh` has how to run it. Its scene list is cut to that song |
| `electro_noir.py` | electro-noir instruments (2026-12-22), measured off three reference songs and rebuilt from the lab's clip types: `noir_growl`, `noir_throat`, `noir_saw`, `noir_sub`, `noir_wall`, `noir_wire`, `noir_haze`, `noir_purr`, `noir_siren`, `noir_piano`, `noir_felt`, `noir_kick`, `noir_kick_long`. From a fourth song: `noir_slide` (a slide lead with a parked wah; write its lines with `slide()`), `noir_glass`, `noir_pulse`, `noir_climb`. Writes `projects/noir_instruments.sfx` (each alone, a marker on each), `projects/noir_sketch.sfx` (F minor, 108 BPM, all together) `projects/noir_after_hours.sfx` (the second batch, with the brass and neon metal) and `projects/noir_slide_studies.sfx` (one solo as linked notes and as drawn notes with a moving wah, `bend()`); `play()` writes a note with its layers. Two things it found: a saw falls 3 dB per octave (in third-octave bands) however open its filter, so a bright bass needs a high-passed twin with noise; and `filter` counts LP 0, BP 1, HP 2 while `filter_2` counts LP 1, BP 2, HP 3 |
| `metal_audition.py` | the `brass` and `neon` kits (2026-12-22; hats and cymbals only, in `layer_kit.py`): one groove with each kit's metal in turn, then every new piece alone. Writes `projects/metal_audition.sfx`, `kit_brass.sfx`, `kit_neon.sfx`. What made the older metal weak: no body at 1.5-4 kHz, every band fading at one rate, and `shimmer`, which moves all of a tone's lines together so a cymbal wobbles. An overtone bank costs per harmonic whether or not a filter then removes it: set `harmonics` |
| `../stems.py` | splits a song into drums, bass, vocals and other (Demucs, in its own environment outside the repo): `python3 tools/stems.py "clips/song.webm"` > `clips/stems/`; `--six` adds guitar and piano |
| `phase_demo.py` | `phase`: an 808 from a square and a sine out of step and in step, clean and driven, then two saws with a lane moving the phase |
| `post_drive_demo.py` | `post_drive` against `drive` on one acid line, loudness-matched, then a reese with it rising and roll_5's rumble without and with it |
| `sfxsong.py` | the helper the three above use: `Song.clip()` in beats, keys checked per clip type against `Sfx.java`, slider ranges and short envelopes reported |
| `arrange.py` | rearrange a song by its bars (2026-12-12): sections as bar ranges (`--sections groove=3-11 ...`, or the source's own markers) played in any order (`--play "intro groove tense*3 build release"`, `name:-toms` / `name:+kick,sub` to thin a turn), written as a new project with a marker per section. For hearing a dynamic score (loops, fills, a tense section held, a release) before the mod is taught to play it |
| `probe.py` | measure recordings before using them: pitch, envelope, a timeline, section levels of a render |
| `listen.py` | look at a render: solo stems per track, RMS per track and section, spectrograms with bar lines, pitch classes per bar |

```sh
python3 tools/music/tritave_signal.py > projects/tritave_signal.sfx
JAVA_TOOL_OPTIONS=-Dsfxlab.noautosave=true ./sfxlab --render projects/tritave_signal.sfx renders/tritave.wav
```
`-Dsfxlab.noautosave=true` keeps a headless run from touching the workspace autosaves. Open the
project in the GUI with **O**.

## The file

Plain text, one item per line, `#` comments. A project is:

```
# SfxLab project v2: clip name type track start dur seed key=value...
loop 0                       # 1 = the timeline loops
root 110.0000                # the project's root in Hz (used by R / forge, not by synth pitch)
track 0 1.000 0              # track index (0-31), volume, mute (1 = muted), optional name=. Up to 32 tracks (12 until 2026-12-20); the lab shows 12, or as many as the file uses
clip kick 1 0 0.0000 0.2500 812345 level=0.8 pitch=-1 pitch_swp=-19 interval=0 timbre=0 keyed=0
```

`tempo 140 4/4` (2026-11-30) gives the lab the piece's bars: `Song` writes it for every piece (`meter=` in its
constructor, 4/4 by default). It changes nothing in the sound; clips stay in seconds.

`clip <name> <type> <track> <start s> <dur s> <seed> key=value ...`

- **name**: a label, **no spaces** (the line splits on whitespace; a space shifts every field and the load fails)
- **type**: the number of the clip type: 0 cloud, 1 tones, 2 noise, 3 sparkle, 4 pluck, 5 sample, 6 choir, 7 partials, 8 arc, 9 osc
- **track**: 0-31 in the file; the GUI numbers them from 1
- **start, dur**: seconds. **The release fades inside `dur`**: a clip is silent at start + dur, so a
  note that should ring needs the ring added to its length
- **release is the last `release` seconds of `dur`, and the envelope is `min(t/attack, (dur-t)/release)`
  raised to `8^env_curve`.** A release longer than the clip means it starts partway down its fade and never
  reaches its level: a 0.19 s snare with `release=0.45 env_curve=0.6` peaks about 26 dB down. For a hit, make
  the release the whole clip (`sfxsong`: `release="full"`) and shape it with `env_curve`. The hymn's snares
  sit ~26 dB and its kicks ~13 dB under their `level` for this reason
- **seed**: any 64-bit integer; the clip's random state (noise, voice offsets, jitter). Same seed, same sound
- **key=value**: any parameter left out takes its default, so lines only need what they change

Keys belong to a clip type: a tones clip has no `voices`, an arc no `interval`, and a key the type lacks is
skipped like a typo. Slider ranges are not enforced on load (attack 0-2 s, release 0-3 s).
Parameter keys are the slider names with spaces turned to `_`: `pitch_swp`, `env_curve`, `gather_swp`.
Some contain other characters: `lfo>pitch`, `lfo>cut`, `lfo>amp`, `odd/even` (in Python pass them as
`**{"lfo>pitch": 0.2}`). **An unknown key is skipped without a word**: the coil's vibrato was a typo
for a whole session. The scripts check every key against the `PSpec` names in
`runtime/sfxlab/runtime/Sfx.java`; copy that check into new scripts. Two keys are not sliders:
`file=` (a recording, relative to `samples/`) and `keyed=` (below).

## Instruments in the file (2026-11-30)

```
inst pluck 1 timbre=1 cutoff=0.28 resonance=0.45 env>cut=0.55 mod_decay=0.12 release=0.2
clip pluck 1 3 0.0000 0.5000 5466147605252358141 pitch=12
clip pluck 1 3 0.5000 0.5000 1202937964474309450 pitch=15 level=0.5
```

A clip whose name and type match an `inst` line is one of its notes: every key its own line leaves out comes from
the instrument (file and keyed too), not from the defaults. In the lab the instrument is edited as one thing (ctrl+I,
see the README). From Python: `s.inst(name, type, **patch)` once, then `s.note(name, track, beat, beats, **overrides)`;
a plain `s.clip()` with the instrument's name and type is a note too. `release="full"` stays per note. The runtime fills notes in (`SfxFormat.parseProjectNotes`, which the lab's every load, `--render` and the mod's score player
use); the bare `SfxFormat.parseProject` does not.

To turn an existing piece into instruments open it and use ctrl+I → "instruments from every clip name": each name
becomes an instrument whose values are the ones most of its clips share; the rest stay per note, and the piece renders
bit-identical. `./sfxlab --bank piece.sfx` copies a piece's instruments into `instrument-bank.sfx` for other projects.

## Pitch and time

- `pitch` is **semitones from A2 = 110 Hz**: 12 is A3, 24 A4 (440), -7 D2. It is continuous, so
  microtones and other tunings are just numbers (`tritave_signal.py`: a Bohlen-Pierce step is 1.463)
- on a recording (sample, choir, partials) `pitch` is a shift from the recording's own pitch, so measure
  it first (`probe.py pitch`) and shift by the difference, cents included
- an arc voice reads as its pitch with `formant=12` (the octave). At 19 the 3rd harmonic dominates and a
  sung D measures as A: fine for colour, risky for a melody
- arc `formant` does not detune the note: each pulse restarts the formant grain (FOF), so the output stays
  periodic and only the harmonics near the formant get louder. A pitch-class check of an arc lead reads
  bright harmonics (a 5th above for formant 19), not wrong notes
- resonant band-passed noise (`filter=1 resonance=0.9`) is pitched only roughly: in a short hit its peak lands
  anywhere within about ±1.5 semitones of the cutoff. For percussion that must be in key, put a short FM
  ping (tones, `fm_ratio=3`) on the note and keep the noise for the knock (`lantern_market.py drip()`)
- `pitch_swp` adds that many semitones linearly over the clip: kicks, risers, glides, tape stops
- the scripts write times in beats (or eighths) and convert to seconds in `clip()`
- `keyed`: 3 (default for synths) lets the project key (`< >`, `--key`) transpose the clip; set
  `keyed=0` on drums and on anything tempo-locked, or a transposition changes the tempo of an arc ticker

## Shared parameters (every clip type)

`level` 0-1, `attack` / `release` seconds, `pitch`, `pitch_swp`, `cutoff` 0-1 (40 Hz · 250^u: 0.5 is
630 Hz, 0.72 2.1 kHz, 1 open), `cutoff_swp`, `resonance`, `filter` 0 LP / 1 BP / 2 HP, `pan` -1..1,
`pan_swp`, `echo`, `drive` (a symmetric tanh, up to 25x: it buzzes, see below), `reverb` (a send),
`env_curve` (-1 swelling .. 1 percussive), `lfo_rate` + `lfo>pitch` / `lfo>cut` / `lfo>amp`,
`flange`, `phaser` + `phaser_rate` + `ph_stages`, and the sidechain: `duck` (depth) with
`duck_from` (the key track, **1-based**: `duck_from=1` ducks under track 0).
Every voice is high-passed at 30 Hz, so a fundamental under ~35 Hz thins out.

## The envelope as a modulator (2026-11-09)

Five shared keys, on every clip type. At their defaults a clip sounds exactly as before (the golden renders
and every music project re-render bit-identical).

| key | range | what it does |
|---|---|---|
| `decay` | 0-5 s | after the attack the level falls toward `sus_level`, exponentially with this time constant; 0 = off |
| `sus_level` | 0-1 | where the decay settles. `decay=0.3 sus_level=0.7`: an accent that settles (brass, a bowed bite) |
| `env>cut` | -1..1 | cutoff added at the envelope's peak: the filter opens with each note and closes as it fades |
| `env>fm` | 0-1 | how much tones FM depth follows the envelope. 1 (default) is the old behaviour; 0 holds it steady |
| `mod_decay` | 0-5 s | gives `env>cut` and `env>fm` their own decay from the attack, faster than the level's: the note dulls before it fades |

In Python `sfxsong` accepts `env_cut=` / `env_fm=` (and `lfo_pitch=`, `odd_even=` ...) for the keys with `>` or `/`.
Recipes, all in `envelope_ab.py`: synth pluck `timbre=1 cutoff=0.28 resonance=0.45 env>cut=0.55 mod_decay=0.12`;
acid `timbre=1 cutoff=0.18 resonance=0.8 drive=0.35 env>cut=0.5 mod_decay=0.16`; brass `timbre=1 cutoff=0.3
env>cut=0.42 decay=0.35 sus_level=0.7`; a piano's hammer `env>cut=0.3 mod_decay=0.45` with FM; a marimba's knock
`fm_ratio=4 mod_decay=0.05`. Remember `timbre=1` is the saw: a sine (2) has nothing for a filter to take away.

## The second filter, the notch, curves and lanes (2026-12-11)

All off by default: older files sound and cost exactly as before (the golden renders are bit-identical).

| key | range | what it does |
|---|---|---|
| `filter` | 0-3 | 3 is new: a notch, everything but the band at the cutoff (it runs without the filter's saturation, so it really cancels) |
| `filter_2` | 0-4 | a second filter after the first: 0 off, 1 LP, 2 BP, 3 HP, 4 notch. `filter=0 cutoff=0.6 filter_2=3 cutoff_2=0.3` is a band with an upper and a lower cutoff; two low-passes at one cutoff are a steeper slope |
| `cutoff_2`, `res_2` | 0-1 | its cutoff (the same 40 Hz .. 10 kHz scale) and resonance |
| `cut_2_follow` | 0-1 | how much of filter 1's movement (sweep, LFO, envelope) filter 2's cutoff shares; 1 = the band moves as one |

A **curve** is a breakpoint shape sent to one param with a depth, the general form of the sweeps, the LFO and
`env>cut`. In the file it is one token on a clip, `inst` or `layer` line:

    crv=target/depth/len/flags/x:y;x:y;...

`target` is a param key (any continuous slider: not the switches and counts, not the harmonic controls), `volume`
(the level is multiplied by 1 + depth·y), or `cN.depth` / `cN.rate` to scale a LATER curve of the same clip (curves
count from 1; a chain only points forward, so it cannot loop). `depth` is added at y = 1, in the param's units. `len`
is the seconds one pass takes, 0 = the whole clip. Flags: `l` loops (an LFO of any shape), `s` smooth, `h` steps, `-`
none. Points have x 0..1 ascending and y -1..1; up to 32 points, up to 8 curves a clip. An instrument's curves play
on every note of it, in the note's own time.

A **lane** is a curve in timeline time, for every clip on a track (or `all`) that has the param:

    lane <track|all> <start s> <dur s> target/depth/len/flags/points [g=<link>] [s=<shape>]

Lanes with the same `g` number are one curve on several tracks (same time and points, a depth each); lanes with the same
`s` name share their points. Both are for editing in the lab and change no sound.

The target `fader` (2026-12-20, lanes only) is the track's own volume, multiplied by 1 + depth * y **after the
track's compressor and amp**. A clip's `level` (and a `volume` curve) only drives those: a saturated amp gives back
the same loudness, a little cleaner. So a section that is too loud comes down with a fader lane, not with levels.
The lab calls a flat one a *trim* (right-click a track number or a clip: "turn it up / down … after its amp", in dB)
and writes it with 20 ms ramps inside its ends: `lane 9 149.0709 14.5655 fader/-0.29205/0/-/0:0;0.00137:1;0.99863:1;1:0`
is track 10 at -3 dB over bars 83-90.

Outside its span a lane adds nothing. In Python: `curves=[curve("cutoff", 0.5, [(0, 1), (1, 0)])]` on `inst()` or
`clip()`, and `s.lane(track, beat, beats, curve(...))`. `curves_demo.py` is a tour: a band-passed pad opened over
four bars by a lane, a pluck with a drawn filter shape, a wobble whose speed is driven by a second curve, gated
noise with a notch swept through it, and a fade on every track.

Cost (24 tones voices, measured by `tests/ShapeCheck`): three curves on every voice add about 10%; the second
filter adds about a third to a voice that switches it on. A still cutoff now costs less than before (its
coefficient is kept between samples).

## Drive after the filter: `post_drive` (2026-12-21)

Every clip type; 0 (the default) is off and bit-identical to before. The order in a clip is source > `drive` > flanger, phaser >
filter > **`post_drive`** > filter 2 > envelope. `drive` fills the whole spectrum for the filter to take away again, so it goes
from fuzzy to dull; `post_drive` distorts only what the filter let through, so a low cutoff stays full and a resonant sweep
growls. 0.1 a shade, 0.25 warm, 0.5 growling, 0.75 heavy; loudness stays within about a dB on a steady saw. Trim its fizz with
`filter_2=1`. It is ahead of the envelope, so a note's tone does not change with its level. Unlike an amp at `cab` 0 it
distorts each note alone, in stereo. On a sub or a rumble it adds the harmonics small speakers and headphones need.
Audition: `projects/post_drive_demo.sfx` (`post_drive_demo.py`).

## The clip types as instruments

| type | what it is | parameters that matter |
|---|---|---|
| 0 cloud | up to 14 oscillators; ungathered each wanders 0.35x..12x the pitch, `gather` pulls voice i onto slot i of the chord table (slots span 3-4 octaves, first voices loudest) | `voices`, `gather`/`gather_swp` (0 to 1: a Deep Note), `drift` (wander speed), `timbre` (the same three tables: 0 gritty, 1 saw, 2 sine), `chord`, `sub` (a saw an octave down). 3-4 voices on `unison` (3) are a section, each carrying its own ±0.6% detune; 14 on a chord a wide orchestral voicing; 8 on `power` with drive and an opening cutoff a braam (use `timbre=1` for a real saw). Gather reaches 1 only at the clip's end: hold the chord in a second clip |
| 1 tones | two oscillators | `interval` (semitones to the second, continuous: 19.02 is a tritave), `timbre` blends three wavetables: **0 gritty** (16 harmonics at random phases), **1 saw** (12 harmonics), **2 sine** (not 0 sine .. 2 saw, as this line said until 2026-11-09; the pieces written before then used it that way, so their "saws" are sines and their "sines" are gritty), `detune`, `shimmer`, `fm_ratio`/`fm_depth`; an additive bank: `bank`, `odd/even` (-1 odd only: hollow), `tilt`, `stretch` (bell). Kicks: `pitch=-1 pitch_swp=-19 timbre=0` (gritty: the click is in the wave) |
| 2 noise | coloured noise | `color`; with `filter=1 resonance=0.9` and the cutoff on a note it is a pitched drip (`tritave_signal.py drip()`) |
| 4 pluck | Karplus-Strong string | `damp`, `sustain`, `pick`, `interval` (a second string, summed before the drive: power chords, or -3/-4 for thirds, liked), `palm_mute` (1 kills a low E in ~0.15 s; called `mute` until 2026-12-15, a key clip lines already read as the layer mute, so it never loaded), `pick_pos` (0 off, 0.1 by the bridge: twangy, 0.5 hollow), `feedback` (with an amp on the track: up to 0.5 a held note sustains, past it the note blooms into its octave), `even_ring` (0 off: `sustain` and `damp` are losses per trip round the string, so a note's ring halves with every octave up; 1: every note rings and darkens as long as the low E does at those settings, 0.5 part of the way. For melodies and chords that overlap on an amp track, where the short high notes otherwise sink under the long low ones), `legato` (0 off: carry on the string of the pluck before it on the track, unpicked: under 0.4 a hammer-on, above a slide from the old pitch over 0.25 * legato^2 s; the note before must still be sounding or have ended under 50 ms ago, and give the legato note a short attack). Through `drive` it sounds 8-bit: put it on a track with an amp instead (see Guitar amp below) |
| 5 sample | a recording | `file`, `start` (0-1 of the file), `loop`, `pitch_mode` 0 tape (pitch = speed) / 1 keep length (granular), `speed` (keep length at `speed=0` freezes a grain: the glitch buzzsaw) |
| 6 choir | up to 14 granular copies of a recording | `voices`, `gather` (0 every voice wanders, 1 all on the chord), `gather_swp` (0 to 1 over a clip: chaos resolving into a chord), `chord` (index: 0 octaves, 1 power, 2 major, 3 unison, 4 sus4, 5 minor, 6 harm 7, 7 overtones, 8 major 7, 9 penta, 10 augment, 11 harm 11, 12 tritone), `wander` (± semitones), `drift`, `scatter`, `speed`, `start`. Expensive: keep `voices` low for live playback |
| 7 partials | sines + residual resynthesis of a recording (analysis cached in `forge/.parts/`) | `sines`, `residual`, `stretch` (h to h^(1+s)), `purity` (0 clean, 2 alien), `shimmer`, `odd/even`, `tilt`, `gather` + `chord`, `speed`, `start` |
| 8 arc | a singing Tesla coil: a pulse train at the pitch, each pulse a crack | `ring` (0 raw spark .. 1 a damped sine per pulse, a voice), `formant` (where that sine sits, semitones above the pitch: change it per note for vowels), `burst` ms, `jitter`, `misfire`, `flicker`, `snap`, `color`, `divide` (the rate is the pitch this many octaves down) |
| 9 osc | two classic oscillators into the clip's filter (2026-12-19): what a synth's front panel shows | `wave_1` / `wave_2` (0 saw, 1 pulse, 2 triangle, 3 sine; band-limited, so no chiptune edge at any pitch), `width` (the pulses' duty: 0.5 a square, 0.1 thin and nasal; harmonic n sits at sin(n·pi·width)/n, a string picked `width` of the way along), `interval` + `detune` (oscillator 2's pitch above oscillator 1: semitones, plus cents), `mix` (0 oscillator 1 alone .. 1 oscillator 2 alone), `sync` (1: oscillator 2 restarts with each cycle of oscillator 1, so `interval` moves a formant, not a pitch; listen at `mix=1` and sweep it with a curve), `noise` (white, into the filter), `key_track` (0-1: the cutoff follows the note, 1 = octave for octave, the `cutoff` slider then being the cutoff at A2; filter 2 follows too). `legato` (0 off: the note carries on from the osc note before it on the track, no new attack; under 0.4 a hammer-on or pull-off, above a slide over 0.25·legato² s), `unison` + `spread` (1-7 copies of the pair, evenly over ±`spread` cents and across left and right; as loud as one copy, and each copy costs a note). Mono and centred at unison 1. Both oscillators start in step, so every note opens the same way and `detune` is what moves them apart. `phase` (0-360 degrees, 2026-12-23; no slider: drag the wave in the shapes panel) shifts oscillator 2 against oscillator 1, or with `sync` sets where it restarts. At one pitch it decides whether shared harmonics add or cancel: a sine under a saw or a square is in step at **180** (the 808: full, rounded) and at 0 takes the fundamental away (18 dB between the two at `mix` 0.5); under a triangle 270; two saws at 180 have no fundamental. A looping curve of depth 360 on it goes round without a click. PWM is a looping curve on `width`. The shapes panel (Y) draws the wave and its spectrum |

Arc tricks used so far:
- **lead**: `ring=0.62 formant=12 burst=7 jitter=0.05 snap=0.4 flicker=0.25` (hymn), or `ring=0.88 burst=11`
  with a random formant per note and short glide clips between notes (tritave)
- **self-playing hi-hats**: fire at exactly the sixteenth rate with `divide=4`, so `pitch = 12·log2(rate·16/110)`;
  `misfire` 0.2-0.8 drops ticks at random, `keyed=0`. A `pitch_swp` of -30 slows the clock to a stop
- **riser**: `pitch_swp=24` over two bars, `jitter=0.15`

## Guitar amp (2026-12-14)

A track can have a guitar amp: `amp <track> key=value ...` in the project (0-based track; `Song.amp(track, **kw)`; in the
lab, right-click a track or a clip > add a guitar amp). Every clip on the track is summed into ONE amp, so a chord
distorts as a chord. Order: `gate` (closes once the input falls 40 dB under the last hit at 0, 12 dB at 1) > `tight`
(low cut before the clipping) > `boost` (900 Hz push) > `gain` (two clipping stages at 4x) > `bass` `mid` `treble`
`presence` > `cab` (0 off, 1 4x12, 2 1x12, 3 tiny) > `level`; `double` (0 off) double-tracks the track: every clip plays a
second take (its own seed, 3..12 ms late, a few cents off) through a second amp, the two panned this far apart, as
loud as one take. In the lab a selected clip on an amped track shows its amp as a fourth slider column (a pluck on a
track without one offers to add one there; the header's menu has the presets), so P and the amp are in one window. One amp at level 1 sits near -18 dBFS RMS whatever the
gain, so set loudness with `level`; a clip's own level only drives the amp harder (the guitar's volume knob). Its
echo and reverb sends carry the amp's sound, at the share its clips send. Clips keep their pan (the amp follows the
track's balance). A clip's `drive` still distorts it alone, before the amp: leave it at 0 on amped tracks.

What made the riff in `guitar_demo.py` sound like a guitar, measured against the old pluck + drive: the EQ around the
clipping (a 4x12's steep cut above 5 kHz, the mid scoop) rather than the clipping itself (aliasing measured negligible:
the string is already smooth); two takes panned apart; three strings strummed 4-8 ms apart; palm mutes short enough to
leave real rests (the gate cleans what rings on). Defaults are a high-gain rhythm amp; the lab's presets add lead,
crunch, fuzz and radio.

## Synth guitar (2026-12-19)

`synth_guitar.py`: guitars from `osc` clips, the recipe of the synth-guitar tutorials on the lab's parts.

- **the oscillators are the string.** A saw and a thin pulse (`width` 0.12-0.3) at one pitch, 4-7 cents apart. The
  width is the pick position; the detune is the slow movement a single static wave lacks
- **the filter and the envelope are its decay.** A string loses its top first: low-pass with `env>cut` 0.2-0.4 on a
  `mod_decay` of 0.25-0.6 s, then `decay` 1-2 s to a `sus_level` (0.3 rhythm, 0.7 lead: it never dies while held).
  `key_track` 0.6-0.8, or the high strings come out dull. A 90 ms curve on pitch (+0.18 st falling) is the pick
  pulling the string sharp
- **the pick** is a 12 ms band-passed noise layer (`<name>_pick`, 2.4 kHz). Its instrument carries `len=0.012`: in the lab a layer of
  a melodic instrument whose own length is under 0.1 s is a **strike layer** (2026-12-19). Its notes keep that length
  however long the note is placed, drawn or held (a body layer's are the head's length), and a noise strike keeps
  its filter where the instrument has it. Before, the roll stretched the pick over the whole note: hiss for as long
  as the note lasted, which through a high-gain amp buries the oscillator
- **palm mutes are their own instrument** (`sg_chug`): cutoff 260 Hz, `mod_decay` 0.02, `decay` 0.035 to nothing.
  The decay has to fall under the amp's gate within the note (27 dB at gate 0.45): at 0.085 the amp's compression
  held every chug at full level through the rest (measured: no gap at all between eighths)
- **clean means a quiet note**, not a quiet amp: `sg_clean` plays at level 0.25 into gain 0.03 (halving the level
  then drops the output 5.5 dB of the 6 a linear amp would; at level 0.8 the amp's second stage is already clipping)
- **or a gain below 0** (2026-12-20): `gain` runs -1 .. 1. From 0 up the amp is overdriven by anything played at a
  normal level (a track at -12 dBFS: 8 % distortion at gain 0, 17 % at 0.15; a square wave is 45 %), which smears
  thirds and full chords. Below 0 the input is turned down ahead of the clipping and the output back up: -1 is clean,
  -0.3 breaks up on the pick only (1.6 % at -12 dBFS, 5 % at -6), and how hard a note is played matters again. A
  cleaner tone is duller through the 4x12 (`cab` 1 cuts above 4.8 kHz to hide fizz): try `cab` 2
- **notes ringing over each other through a driven amp turn to fuzz** (2026-12-20): the amp clips their sum, and two
  notes clipped together make tones that belong to neither (a major third into gain 0.5: 13 % of the energy off both
  notes' harmonics; an arpeggio left ringing the same). Turning the notes down only trades it for a clean tone. For a
  line whose notes overlap, put the distortion on the notes: the pluck's own `drive` (0.3-0.6) clips each string
  alone, and the amp at `gain` -0.5 is then the cab and tone stack. A single note sounds and sustains as it does
  through the driven amp; overlapping notes stay as clear as clean ones (0.2 % off the harmonics). Power chords want
  the amp's own clipping. Audition: `projects/lead_drive_audition.sfx`
- **hammer-ons** (2026-12-20) strike the string with a fingertip: up to 0.6 of a pick's level, duller. Before, a legato
  note only carried the string on, so on a short-ringing string (`sustain` 0.9, no `even ring`) a legato run faded
  note by note. All of a pluck's energy is its pick (or hammer, `sustainer`, `feedback`): nothing else feeds a string
- **a held note that stays rich: the pluck's `sustainer`** (2026-12-20), not `feedback`. Feedback is one loop through
  the amp's clipping for the whole track: on a note held past a beat it hands the note to whichever harmonic the loop
  favours (2-2.6 kHz: a squeal) and the level climbs. `sustainer` is inside each string: a share of what comes round is
  clipped at the level the pick left, so the string makes up its own losses, settles there and has its top put back
  every trip. Low values lengthen the ring; from about 0.5 a note holds as long as its clip. Shape the held note with
  the envelope (`decay`, `sus level`) and the amp's `dynamics`. Audition: `projects/sustainer_audition.sfx`
- **a whistle on some notes of a pluck: `even pick`** (2026-12-21). The pick is a burst of noise, so each harmonic's
  share of it is chance: about one note in seven gets one harmonic far above its neighbours, and at 1-3 kHz on a
  long-ringing string (`sustain` 0.9, low `damp`) it rings through the note as a whistle, louder after `drive` or an
  amp. `even pick` moves every harmonic toward its fair share (0.7: the outliers gone, notes still differ a little;
  1: every note the same tone). `pick pos` decides which harmonics are loud at all: at 0.13 the 11th sits on a peak
  of its comb, as loud as the 3rd; a softer `pick` or more `damp` is what turns that region down
- **a note's level and envelope through a driven amp: `dynamics`** (2026-12-20). The clipping holds the output at one
  level, so a note half as loud comes out 1 dB quieter and a decay, or a filter closing, only cleans the tone up. At
  `dynamics` 1 the level played into the amp is put back on what comes out (half as loud in: 6 dB down out), at the
  loudness a clean amp would have; between, a share. A compressor ahead of the amp flattens the level before the amp
  ever sees it: at 4:1 `dynamics` 1 gave back 1.6 dB of 6, at 2:1 3.3, with none all 6

Measured through the same amp on the same E minor riff, in octave bands relative to each one's total: the pluck
has -25 / -19 dB in the 60 and 120 Hz bands and its weight at 1-4 kHz; `sg_rhythm` has -8 / -3.5 dB there, as the
recorded `resonant/guitar_heavy_00002` does (-13 / -2). The pluck's burst is white noise, far brighter than a saw, so
its low strings are mostly harmonics. If the synth guitar crowds a bass, raise the amp's `tight`.

No `palm_mute` (that is the string model's): palm mutes are `sg_chug`. A voice costs what a pluck does (0.0085 cores).

**Legato** (2026-12-19): an osc note with `legato` above 0 carries on from the osc note before it on its track. The
oscillators run on (no click: the two notes cross over 6 ms), the envelopes and the timed curves go on from where
that note's were (so no new attack, no pick-sharp blip, the vibrato already in), and the pitch moves at once (0.15, a
hammer-on or pull-off) or glides (0.7, a slide). The note before does not fade out first: it sounds 6 ms past its
end, so the handover is a crossfade whatever the file's four decimals did to the two times (at 140 BPM a sixteenth
is 0.1071 s and ends and starts never quite meet). Measured on a run of eighths: picked notes dip 15-20 dB at every
join, legato ones under 2.5 dB, and the largest sample step at a handover is no bigger than elsewhere in the phrase.
A layered sound's layers each carry on from their own note before (2026-12-22; until then only one layer did, and the
others attacked afresh and did not glide).

**A phrase drawn as one note** (2026-12-22): for slides, overshoots and vibrato that differ from note to note, hold one
long note and move it with a `pitch` lane, and its filter with a `cutoff` lane. A lane bends every layer on the track
alike, where a note only plays its instrument's own curves; so give the phrase a track to itself. `bend()` in
`electro_noir.py` writes both lanes from a list of notes; `projects/noir_slide_studies.sfx` compares it with linked notes.
Linked notes are easier to write and to change, and the wah can still be drawn: `wah_lane()` puts one `cutoff` lane a bar
over them (rocking on long notes, shut and open through a dive), and a wobble is a second linked note at the same pitch
with `lfo>pitch` (`settle()`). `projects/noir_wah_template.sfx` is that, four bars to loop and redraw.
A legato note has no pick: `play(..., legato=0.15)` leaves the `_pick` note out. In the lab **B** (bind) sets legato
on the selected pluck or osc notes and takes their pick layers off (shift+B: a slide; again: picked, the picks back).
A note more than 6 ms after the last one ended is a new attack, its pitch still coming from there.

**Unison**: `sg_chorus` is the clean guitar as three copies 9 cents either side. Through an amp the copies are
folded to mono (the thickness stays); without one they are spread left to right.

## Track compressor (2026-12-19)

`eq <track> lowcut=20 low=0 lowf=100 b1=0 b1f=350 b1q=1 b2=0 b2f=2500 b2q=1 high=0 highf=6000` (`Song.eq(track, **kw)`; in the
lab, right-click a track number) is a track's equaliser (Eq.java), after its compressor and amp and before its fader: a low cut
in Hz (20 off), a low shelf, two bells and a high shelf, gains in dB.

`space echo_left=0.31 echo_right=0.37 repeats=0.5 echo_dark=18000 echo_thin=20 echo_level=0 echo_duck=0 room_pre=0
room_length=1.18 room_damp=0.3 room_thin=20 room_level=0 room_duck=0` (`Song.space(**kw)`; in the lab, the MIX box) is the one
echo and one room every clip's `echo` and `reverb` feed (Space.java). Times are seconds: `0.75 * song.spb` is a dotted eighth.
Without the line: the fixed ones, as ever.

`master glue=-12 ratio=1 attack=30 release=200 volume=0 warmth=0 ceiling=-1 recovery=120` (`Song.master(**kw)`; in the lab,
click MIX) is the whole mix's last stage (Master.java): a glue compressor from `glue` dBFS (off at `ratio` 1), `volume` dB,
`warmth` 0..1 (the old output curve mixed in), and a look-ahead limiter under `ceiling` dBFS with `recovery` ms. Without
the line the mix goes through the old curve, tanh(1.1 x) * 0.85.

`comp <track> thresh=-24 ratio=4 attack=10 release=150 makeup=6` (`Song.comp(track, **kw)`; in the lab, right-click
a track > add a compressor: a small window with presets and a live reduction readout; the track shows a CMP tag).
It works on the track's summed clips, like the amp. `thresh` dBFS, `ratio`, `attack` / `release` in ms, `makeup` in
dB; a 6 dB soft knee; the level it reads is the track's peak held over 20 ms. The fader comes after it, and the echo
and reverb sends are turned down and up with the track.

On a track with an amp it comes **before** the amp: a compressor pedal. That is where it earns its keep on a guitar,
since the amp's clipping already flattens whatever comes out of it. `thresh=-36 ratio=8 attack=8 release=250` holds
a pluck up as it dies with no `feedback` at all (so no crowding between overlapping notes): four held notes into a
crunch amp fell 3-5 dB over a second plain and under 1 dB compressed (`synth_guitar.py`'s last two sections; makeup
22 there, so the pick hits the amp as hard as on the plain track). The amp's gate sees less of a fall after a
compressor: lower `gate` if rests fill in.

A note after a rest (2026-12-20): in a rest the compressor lets go, so the next note used to pass at the full makeup
until the attack caught up, as much over its settled level as the reduction it was owed (26 dB at the sustain
pedal's settings): a pop. The gain now never lags more than 6 dB (`Comp.OVER`) behind what the settings ask; the
attack time shapes those last 6 dB, so a slow attack still lets the pick stand out, by that much at most.

## What the track effects cost (2026-12-19)

`tools/bench/FxCost.java` (usage in its header; `SongCost` times clips only and does not see amps or compressors).
On Ferris's PC, in cores (1.00 = one whole core for as long as the music plays):

| | cores |
|---|---|
| an amp on a track that is playing | 0.015-0.017 |
| the same with `double` (two amps, every note twice) | 0.034-0.037 |
| a compressor | 0.003-0.004 |
| an amp or compressor on a track that has been silent for a second | about 0 (it goes to sleep; before 2026-12-19 it cost the same as a playing one) |
| one osc or pluck note, for scale | 0.006-0.009 |

So a doubled amp costs about what four or five notes do. Amps and compressors run one track after another on the
thread that mixes the block: the clip workers cannot share them out. Twelve tracks each with a compressor and a
doubled amp, all playing, is the worst there is: 0.44 of one core, the slowest block 4.6 ms of the 5.8 ms a block
lasts. `wip_song` as mixed on 2026-12-19 (5 doubled amps, 6 compressors, 4443 clips) plays at 0.12 of real time, 0.03
of that the clips; `synth_guitar` (11 amps) at 0.06. A stem the game has turned down to nothing costs nothing after a
second, amp and all.

## Guitarist (2026-12-15)

`guitar <track> key=value ...` (`Song.guitar(track, **kw)`; in the lab, right-click a track or a clip, or the amp
column's header menu > guitarist) puts a guitarist on a track. The notes stay on the timeline as written; what plays
is the guitarist's performance (runtime `Guitarist`, so the mod's score player can do the same with one call,
`Guitarist.performProject(lines, clips)`):

- every note goes on a string at a reachable fret; a chord is voiced across the strings in the shape with the least
  stretch near the hand's last position (C E G C E becomes the open C, x32010). A new note on a string cuts the old one
- `strum` (ms between strings, 5): down-strokes low string first, up-strokes high first; `pattern` 0 swings the hand
  on the track's grid (eighths, or sixteenths when chords come that close: down on the beat, up between), 1 is all
  down-strokes; `accent` how much quieter each later string is
- `ring` 0 as written, 1 every note rings until its string is played again (palm-muted notes never ring on)
- `scratch` a muted strum ("chk") where a chord lets go at least a sixteenth before the next; it mutes the chord
- `tuning` 0 standard, 1 drop D, 2 D standard, 3 drop C
- `anchor` and `wander` (2026-12-21; plucks with a `pick pos`): where the pick lands, note by note. At `anchor` 0
  the pick is at `pick pos` of whatever length of string sounds, so the same harmonics are loud on every note (at
  0.13: the 4th and the 11th). At 1 the picking hand stays put, `pick pos` of the open string from the bridge, and a
  note fretted higher is picked further along its shorter string (12th fret: twice as far), so the comb stays put in
  Hz on each string and the notes move through it. Turning it up moves the whole part's tone, so set `pick pos`
  again afterwards (lower). `wander` lets the hand drift over a few bars and land a little differently each stroke
  (1: up to half an octave of position either way; a chord's strings share the stroke). Both are for tone: they do
  not cure a whistling harmonic (`even pick` does)

Chords count as one when their notes start within 30 ms. Seven-note stacks and notes no string reaches play as written.

## Recordings measured so far

| file | what it is | to D (or A) |
|---|---|---|
| `resonant/guitar_heavy_00002.ogg` | one D power chord, rings ~2 s then silence | pitch 0 = D |
| `resonant/guitar_heavy_00003.ogg` | A power chord, 18 cents flat, darker | +5.18 to D (or -6.82, an octave under) |
| `resonant/guitar_heavy_00001_pad.ogg` | sustained D power chord, darkening over 8 s | pitch 0 = D |
| `resonant/bell_00003.ogg` | G bell (+37c) with a strong D overtone | -5.37 to D |
| `resonant/cello_00002_pad.ogg` | sustained D **major** (its F# fights minor keys; a partials `gather` could pull it to F) | |
| `resonant/cello_heavy_00001/00002_pad.ogg` | G and C# chords | |
| `vocals/ethereal_vocals.wav` | voice on E4 | -2 to D |
| `luminal/luminal__synth_vocal_base_00001.ogg` | voice on Bb3 -35c (partials cached) | -0.65 to A |
| `luminal/luminal_synth_vocal_treble_00004.ogg` | voice on C4 (partials cached) | -2.94 to A3 |

Most recorded risers peak early, not at their end (`probe.py envelope`): place them by their peak, or synthesise the riser.
Only the cleared sample sets are in git (see `samples/README.md`); the hymn also reads
`vocals/`, `machines/` and `impacts/`, which are local, so it renders with silent clips elsewhere.

## The cat recordings

`samples/cat/` holds seven Pixabay meows and their cleaned `.ogg` copies (`tools/sfx_batch.sh`: peak -1 dBFS, mono;
the quietest needed +24 dB, so `u6` carries some hum). `meows.py` knows each one's pitch *as the engine plays it*:
measured by rendering and reading the middle of the note, which moved the first estimates by +0.3 to +1.5 st
(a meow's onset glides, and the brightest harmonic often outvotes the fundamental). With the calibration a
sampler line lands within 0.16 st. Things learned:
- tape mode (the default) is the most natural: a meow shifted a few semitones still sounds like a cat. Keep shifts
  within about -6..+5 st; the meows live around Eb5-G#5 (29-35), so melodies go an octave over the coil's
- a meow is short (0.3-0.7 s): for a long note, follow the meow with `meow_hold`, the same cat frozen mid-vowel
- `u6` is "mee-ow" (up to 32.4, then steady at 29.9 from 0.55 s): held notes start in that tail (`HOLD`)
- the kitten file's four mews have their own pitches (the third is 1.9 st higher); `mew(k=)` knows them
- `meow_partials` with `speed` near 0.1 and `gather` 0.9 turns one meow into a sustained chord; `meow_choir`
  (granular copies) is a noisier wash
- from listening (Nine Lives): the meow choir is a good, odd voice, use it; frozen meows grate on held notes
  (keep them short); the close clusters of meows in thirds are the best of it
- `garage8` is "mi-ow" (27.5 up to 31.3 in 0.1 s, then 29.6): colour, not a held pitch in a chord. The steady
  ones are `kitty` and `garage1` (both within 0.15 st through a note)
- a choir clip (meow or voice) costs about ten times a cloud voice: every voice re-aligns a grain every
  25 ms by searching ~400 offsets (`Sfx.alignGrain`). Keep choir `voices` to 3-5 in long pieces
- `sigh` falls about 6 st; `meow(..., "sigh")` is tuned by where it lands, so start it before the beat it sighs onto

## Drums from layers (2026-12-08)

What the noise kit lacked, measured hit by hit: its kick fell 20 dB in 11 ms with no settled pitch, its snare had
no shell tone near 200 Hz, and its hats, ride and crash were one white-noise spectrum (centroid ~14 kHz, unmoving)
at different lengths. `layer_kit.py` builds each drum from the events a real hit is made of:

- **a body with a pitch**: kick a ~62 Hz sine (`timbre=2`, `interval=0` so it is mono) drooping 2-3 st; snare a
  190 Hz shell; toms at their notes. `decay` with `sus_level=0` gives an exponential fall (the release ramp alone
  is linear)
- **drumhead overtones**: a tones bank with `stretch=-0.3` puts harmonic h at h^0.7 (1, 1.62, 2.16, 2.64, 3.09),
  near a membrane's modes (1, 1.59, 2.14, 2.65 ...). Stretched the other way (+0.14 .. +0.25) it is struck metal:
  the Foundry's anvil and pipes. `stretch=-0.126` lands harmonic 2 on 1.83x: the 808 snare's 180 + 330 Hz
- **the drop**: `pitch_swp` is linear over the whole clip, so a body clip only droops. A second sine sweeping
  onto the body's pitch cancels it wherever their phases cross (5-14 dB dips in the first 50 ms, whatever its
  length). Noise only adds: the kick's drop is noise through a resonant low-pass (`resonance` 0.6-0.85) closed by
  `env>cut` on a short `mod decay`, an exponential sweep from ~3 kHz to ~90 Hz in 20-40 ms
- **metal**: a tones pair with `timbre=1` (12 harmonics each) at an unmusical interval, frequency-modulated at
  an irrational ratio (1.414, 1.618 ...) with `env>fm=0` for a steady depth, high-passed. The TR kit uses the
  808's own six oscillators (205/304, 370/523, 540/800 Hz) as three pairs; the saws stop near 9.6 kHz, so its
  high-pass sits at ~4.5 kHz, not the 808's 7 kHz. Tone 1 plays left and tone 2 right: cymbals get width for free
- **a clap**: an arc at ~110 Hz (`snap=0`, a noise burst per pulse) for 34-44 ms fires three or four hands; the
  tail is a separate noise layer whose `attack` waits for them
- **velocity**: each layer's `soft` dict says what a parameter becomes at velocity 0 (cutoffs down, FM down,
  `decay` shorter), `vel_len` shortens the clip; level goes as vel^1.4. A ghost note is then a different sound
- **balance**: set against the noise kit's (RMS over the groove, one drum at a time, relative to the kick): snare
  -4 to -5, toms -6 to -9, clap with the snare -12, ride -13, hats -22 to -25, shaker -28 dB. A sine-bodied kick
  carries far more RMS than the noise one, so the kicks are mixed down (`_mix` at the end of the kit table)

### Drums in the lab (2026-12-08)

The bank holds four kits: `noise` (the unprefixed kick, snare ...), `studio`, `tr` and `foundry`, declared by
`kit <name> <prefix>` lines at the top of `instrument-bank.sfx` (`-` as the prefix: the drums no other kit claims).
ctrl+I > add from the bank > a kit: the whole kit (and onto the pads), or one drum, which brings its layers. On the
timeline a drum is one thing: double-click places every layer, a click takes the whole hit, alt-click one layer.
A selected hit shows the drum strip (macros and a level per layer) in place of the sliders; a layer's name opens
its own. Each macro reads how far the drum sits from its reference, the bank's patch of the same name (a drum the
bank lacks: as the strip first showed it): the blue tick is 0, the readout gives the offset and where the drum is
now (tune: the note its first pitched layer plays; decay: the head's decay; tone: the head's cutoff). Double-click a
macro, or drag onto the tick (it is sticky), to put it back: every layer to its own reference value. Right-click: type
a value, all four back, or the whole drum back to the reference. Tune moves the pitched layers only; noise layers'
filters belong to tone. Right-click a note to **swap** its instrument (or drum) for another from the project or the bank,
everywhere or in the selection, or every drum for the same drum of a kit (a kit without that drum leaves it: `brass` and
`neon` change only the metal): the notes keep their timing, velocity
(level against the instrument's) and pitch (melody: the sounding note; drums: their tuning), and the pads follow.
`projects/hen_raid.sfx` with its noise kit swapped for each kit, measured over its loop (RMS): studio's kick and
snare land where the noise kit's were (-19 dB), hats and toms ~4 dB up; tr's kick and snare ~6 dB up. Right-click a drum note > **choke**: it cuts
itself, or joins a group whose hits cut each other (`choke hat open_hat` lines; the kit projects choke their hats,
and tr its kick, an 808's habit). A choked drum's notes play their instrument's length, trimmed where the group's
next hit begins, recomputed after every edit and saved as trimmed notes, so the mod plays them choked too. A long
kick with fast doubles (hen_raid has 39 kicks a 16th apart) otherwise stacks booms that partly cancel and push
the master into its limiter. Right-click > **move to its own track** / **spread the drums** (one track each) makes
room for `duck from` on a bass: a sub ducking under the kick alone (`duck` ~0.7) let the TR kick through hen_raid's
dense sub by 15 dB in measurements, at full sub level between kicks. hen_raid itself is spread (2026-12-08).
To make a kit of your own: name its instruments `<prefix><drum>[_<layer>]`, put `kit <name> <prefix>` in
the project (sfxsong: `song.kit(name, prefix)`) and `./sfxlab --bank` it.

### hen_raid's sub, as lines (2026-12-08)

`projects/hen_raid_sub_lines.sfx` is hen_raid with its sub's notes written out clean: the sub is two voices at once
much of the time (B1 under G2, A1 under D2, C2 under F2 ...) plus swoops and fx stabs, and its bends, octave layer,
gathered harmonics and FM make a clip's root a poor guide to what is heard. Track 11 `sub_line` is the line the ear
follows: per 16th, of the written notes sounding there (bends rounded to the semitone, swoops and fx left out), the
one Spotify's Basic Pitch transcription hears strongest in a dry render; track 12 `sub_low` is the lower voice. Both
play a plain sine (`timbre=2`, a little bank for small speakers); the original sub is muted on track 2. Transcribed
back, the clean lines' strongest note matches the original's on 85% of the pitched 16ths, and is one of its two
strongest on 97%.

## Checking a piece without ears

Measure, then listen: the numbers catch a buried kick, not a bad melody.

```sh
python3 tools/music/listen.py stems  projects/x.sfx /tmp/x              # mix.wav + one solo render per used track
python3 tools/music/listen.py report /tmp/x 1.379 intro:0:4 drop:8:16   # RMS per track x section, lows, highs, peaks
python3 tools/music/listen.py draw   /tmp/x 1.379 /tmp/x.png 4 12       # spectrograms of mix and stems, bars 4-12
python3 tools/music/listen.py chroma /tmp/x/t5.wav 1.379 8 16           # pitch classes per bar: are the chords right?
```

`chroma` smears short low notes: a 16th at 65 Hz is ten cycles long and reads a semitone either side
of itself. Check a doubtful one alone, rendered long.

The master is `tanh(1.1 x) * 0.85`: a mix that drives it squashes everything at once, so balance the
tracks (track volume is the fader) before adding level. The duck keys on the key track's level after its
fader, reaching full depth at -12 dBFS.

```sh
# solo track N (0-31): mute every other track line, render, measure per section
awk -v t=2 '/^track /{ $4 = ($2==t)?0:1 } {print}' projects/x.sfx > /tmp/solo.sfx
JAVA_TOOL_OPTIONS=-Dsfxlab.noautosave=true ./sfxlab --render /tmp/solo.sfx /tmp/solo.wav
python3 tools/music/probe.py sections /tmp/solo.wav 1.4 intro:0:4 drop:4:12
```

Rough targets from the pieces so far (RMS over a section): lead and riff -15 to -18 dB, kick about
6 dB under the riff (transients read low), beds -25 to -30, mix -12 to -17 in the loud parts; peak
under -3 dBFS stereo (the mono fold adds ~3 dB).

For live playback in the GUI, keep clip counts to a few hundred and granular voices low: the
sample-heavy hymn variants (~1100 clips, choirs of 6-10 voices) rendered at only 0.7x real time and
stuttered live; `tritave_signal` (317 clips) renders 3x faster than real time.

## Ways to vary a script

- a second random stream (`VR`) for clips only a variant adds keeps every shared layer's seeds, so
  variants differ only where they should (`hymn_for_a_dead_coil.py`, `_burn`)
- write the musical material as short lists (riff steps, melody, chords) and the arrangement as calls
- ideas not yet tried: the amp stage in the engine; the D-major cello turned minor through partials
  `gather`; binds and signals (the regulator's live controls) driving a piece; other tunings
  (7-EDO, just intonation, a scale from a bell's own partials)
