# SfxLab

A timeline sound-effect workbench in plain Java. It began as SynthLab, a
spellcasting-audio toy, and grew into a small DAW built for game sound: synth
generators and recordings on up to 32 tracks, per-clip effects, a global musical key,
spectral (sines + residual) re-pitching of recordings, and a "forge" that
promotes a finished sound into a key-set of files for a Minecraft mod.

The design notes behind the tuning features are in
[AUDIO-MAGIC-NOTES.md](AUDIO-MAGIC-NOTES.md).

## Requirements

- Java 21 (or newer). The authoring GUI is `SfxLab.java`, run in source-file mode; the runtime it shares with the
  mod (engine, live mix, `RegulatorCore`) is in `runtime/`, which `./sfxlab` compiles into `.build/runtime.jar`
  whenever a source there changes (about a second), so there is still no build step to run by hand
- `ffmpeg` on the PATH for anything that is not a plain wav: mp3/ogg/flac samples, video reference, ogg export
- optional: Python 3 with numpy and scipy for `tools/partials.py`, the standalone prototype of the partials analysis
- more cores help: clips render in parallel (bit-identical to the single-threaded path); partials analyses are cached in `forge/.parts/`

## Run

```sh
git clone https://github.com/BoobooBubberson/SfxLab.git
cd SfxLab
./sfxlab
```

The folder holding `SfxLab.java` is the workspace: `samples/`, `projects/`,
`forge/`, `renders/` and `lab.cfg` live inside it. Set `SFXLAB_DIR` to use a
different folder; running from elsewhere without it falls back to `~/synthlab`.

Press **O** and open `projects/pyretic_synth.sfx` to see a real project. Its
samples are in the repo. The three files in `projects/examples/` are the recipes
referenced by the notes; they need library recordings that are not tracked (see
`samples/README.md`), so they load with silent clips until you supply those.

Headless, without the GUI:

```sh
# render a project to wav or ogg
./sfxlab --render projects/pyretic_synth.sfx renders/pyretic.ogg --mono --normalize [--key 7]

# promote a sound or project into a tuned key-set (residual, sines, one file per key)
./sfxlab --forge projects/pyretic_synth.sfx --name pyretic --root C2

# check the family files for format problems the lenient loader would skip (exit 1 if any)
./sfxlab --check [pyretic ...]

# bake what the mod ships for the families (default: all) into forge/baked/
./sfxlab --bake [pyretic gravitic ...] [--out dir] [--quality 5]
```

The bake writes every partials analysis the families play as a compact pair (the tracks
quantised far below hearing and deflated, `.ptk`, beside the residual as a mono ogg,
`.res.ogg`), copies the recordings their sample and choir clips play, and lists what
each family needs in `manifest.txt`. The eight family files come to about 27 MB of partials
and 5 MB of recordings, from 390 MB of raw analyses; rendered from the bake they measure
within 0.01 to 0.07 dB per band of the exact renders (0.7 dB where grains time-stretch a
residual). `tools/bench/BenchRender --baked forge/baked` renders a family from a bake.

## Layout

| path | what |
|---|---|
| `SfxLab.java` | the lab; the doc comment at the top is the full manual and key map |
| `projects/` | named `.sfx` projects (S stamps here, O opens from here); `examples/` are the notes' recipes |
| `regulator/` | one file per regulator family, `<family>.sfx`: the palette that plays through the tuning, then a `spell <id>` section per spell (recipe, lock values, binds) |
| `docs/` | the Harmonic Regulator design handover and its web prototype (the spec for the machine) |
| `samples/` | recordings; the sets the regulator families play are tracked (`pyretic/`, `gravitic/`, `luminal/`, `aqueous/`, `cryic/`, `resonant/`), see `samples/README.md` |
| `instrument-bank.sfx` | instruments shared between projects (**Q** browses and adds them, ctrl+I banks them; `./sfxlab --bank piece.sfx` banks a piece's). Seeded with the instrument sheet, the noise kit and the meows; it also holds the old clip library's sounds (glint, boom, sheen…) |
| `tools/` | `padloop.py` (a struck or bowed recording into a level, seamless loop), `bench/` (headless bench renders with measurements; `approach.py` writes an approach script from any recipe), the `partials.py` prototype and the `sfx_batch.sh` batch cleaner for raw recordings |
| `legacy/` | `SynthLab.java`, the original spellcasting playground, and its presets |
| `lab.cfg.example` | template for the git-ignored `lab.cfg` |
| `forge/`, `renders/`, `video-cache/`, `samples/.decoded/` | outputs and caches, git-ignored. `forge/.parts/` (analyses) and `samples/.decoded/` (decoded copies) are rebuilt on demand and can be emptied at any time |
| `bench.sfx`, `regulator/.working/` | the bench's autosaves (git-ignored): a scratch bench, and each family's unsaved edits |

## Working in the lab

The header comment in `SfxLab.java` documents every generator, parameter and
key. In the lab, the line at the foot of the window says what the thing under the mouse does, **F1** shows every
key and gesture (type to filter it), and **ctrl+K** finds and runs any command or instrument by name. The short version:

- the top bar's **hotbar**: nine of the project's instruments. **1..9** place one at the playhead on the selected
  track, **shift+1..9** pin the current instrument to a slot, click a slot to make it current and hear it,
  right-click to change it. Without a `hotbar` line (lab-only; the runtime skips it) the slots show the project's
  first nine instruments
- **Q** docks the instrument browser on the left: the song's instruments, then the bank's by kind (keys, guitars, strings,
  winds, voices, cats, synths, fx, drums, kits). Type to filter, click to hear, double-click / ENTER to use one
  (bank instruments come into the song), drag one onto a lane to place a note, a number key pins it to the hotbar
- the primitives (tones, osc, noise, pluck, arc, cloud, sparkle) add a fresh clip at the playhead (osc, 2026-12-19:
  two classic oscillators, saw / pulse / triangle / sine, with pulse width, hard sync and a key-tracked filter; see
  tools/music/README.md; the shapes panel, **Y**, draws its wave and spectrum); **B** binds the selected pluck or
  osc notes to the ones before them (legato; shift: a slide); a track's right-click menu adds a guitar amp, a
  guitarist or a compressor; right-click tones and
  noise for the old presets (sub, riser, downer, zap, woosh). The **file ▾** menu holds open, save, export and the
  other windows; **W** imports a recording; **A** docks the sample browser
- **SPACE** play, **ENTER** rewind, **L** loop, **P** solo-preview the selected clip
- drag clips to move or retrack, drag the right edge to resize, the left edge to trim, **X** splits at the playhead
- **C** cycles a sample clip through choir and partials; **R** pins a recording's pitch to the root, **< >** transpose the whole project
- **K** drops a marker; **V** attaches a reference video, **M** opens its monitor
- **file ▾ > earlier versions** opens an older state of the song or the workspace. Saves replace a file whole or not at
  all, and what a save replaces is kept in `.history/` (git-ignored): the last 20 of each project, family file and the
  instrument bank, and the workspace every ten minutes and whenever an open or a clear replaces it
- **S** stamps the timeline into `projects/<name>.sfx` (the workspace itself autosaves to `project.sfx`); **O** opens one; **N** clears
- **E** exports the mix (wav or ogg, mono, normalize, trim); **F** opens the forge
- **ctrl+Z / ctrl+Y** undo and redo; **G** toggles snap
- **H** switches to the bench, **J** docks the regulator panel (below)

### Shapes: envelopes, filters, curves (Y)

`Y` docks the shapes panel beside the timeline (and the bench). For the selected clip it shows:

- **the oscillators** (osc clips): two cycles of the wave, each oscillator faint and their mix bright, and the
  spectrum. Drag the wave sideways to shift oscillator 2 against oscillator 1: that is `phase`, which has no slider.
  Click `phase` above the picture (or right-click the wave) for the quarter turns, double-click the wave to type.
- **the envelope**: the level over the clip (white) and the mod envelope that drives `env→cutoff` and `env→FM`
  (blue). Drag `A` (attack), `D` (sideways: how fast the level falls after the attack; up and down: where it settles),
  `R` (release) and `M` (the mod envelope's own decay). These are the attack, release, decay time, sustain lvl and
  mod env dec sliders; a slider that does nothing at the current settings is drawn dim, and hovering any of them
  says what it does and why it is idle.
- **the filter**: the response of filter 1 and, when it is on, filter 2 (a second filter in series: a high-pass under
  a low-pass is a band with two cutoffs). Drag a dot: sideways the cutoff, up and down the resonance. The blue and grey
  ghosts are where the envelope's peak and the end of the sweep take it. `linked` makes filter 2 share filter 1's
  movement.
- **curves**: shapes you draw, each sent to one param with a depth (`+ add` picks the param). A curve lasts the
  clip's length or a time of its own, once or looping (a looping one is an LFO of any shape). A curve can also move
  the depth or the speed of a curve listed after it. On a note the curves belong to its instrument. A `~` marks the
  sliders a curve moves.
- **lanes**: the same curves in timeline time, over a stretch of one track or all of them (a filter opening across a
  section, a fade). On the timeline each is a block in a **strip** along the foot of its track: click, shift-click or
  box it, drag it (in time, to another track, together with selected clips), resize it by its ends; D repeats, X splits
  at the playhead, DEL, ctrl+C / X / V and the arrows work as on clips. A picked one opens in this panel. **shift+Y** (or a
  double-click) opens a track's strip, with overlapping curves in rows; right-click it for a new curve. Green (orange: a
  boost) is the track's fader and acts on the whole track after its amp; pink moves the notes under it. `show all` lists
  every lane; a long list scrolls. A curve can be **linked** across tracks (right-click > also on track): one time and one
  shape, a depth on each (`depth: all` moves them in proportion); a click takes all of it, **alt-click** one track's alone.
  `link the curves drawn alike` (its menu, or ctrl+K) links what an older song has as copies. A **shape** can be named
  (`name ▾`): every curve using it is redrawn together, wherever it is.

The file form (`crv=` tokens, `lane` lines) and the costs are in [tools/music/README.md](tools/music/README.md).

### Writing music

The timeline began as a one-shot editor; these make it work for a piece (details in the manual at the top of `SfxLab.java`):

- **ctrl+T** sets a tempo and meter. The ruler counts bars, bar and beat lines run down the tracks, **G** cycles the
  grid (bar, beat, 1/8, 1/8T, 1/16 ...), the arrows nudge a grid cell (shift: a bar), and changing the tempo can
  carry the clips with it. Projects written by `tools/music/sfxsong.py` carry their tempo
- **shift-drag the ruler** for a loop region (double-click it: loop that bar; **ctrl+L** clears); **ctrl+M** a metronome
- **instruments** (**Q** browses them, **ctrl+I** for their menu): a named patch whose notes are the clips that share its name. Edit a note's sliders and
  the whole instrument follows, except notes that override that param (orange dot); **shift+I** sends edits to the
  one note instead, and right-click an override to reset it or push it into the instrument. "instruments from every
  clip name" turns a scripted piece into instruments without changing a sample of it. The file keeps a
  `inst <name> <type> ...` line per instrument and short note lines; they are filled in on load, so the engine and
  the mod never see an instrument
- **layered instruments**: several instruments that play as one, like a drum and its layers: `fretless` with
  `fretless_body`, `flute` with `flute_breath`. A `layers <head> <layer> ...` line (in the bank or the project; the
  runtime skips it) declares them; a drum's layers can also come from its name (`snare_body` under `snare`). Placing
  one places every layer, a hit moves, copies and deletes as one (alt-click: a single layer), the roll shows the head's
  notes and edits each hit whole, and a melodic layer keeps its interval to the head as notes go up and down (a noise
  layer moves its filter instead). To make one: stack clips at the same time (the primitives and the hotbar land at
  the playhead), dial each in, select them, right-click > **make a layered instrument from these**. The clip you
  clicked leads; the others become `<head>_<type>` layers. **ctrl+I** fills an older song's bare notes with their
  layers or takes a layer off; save it to the bank from the instrument browser (**Q**)
- **double-click an empty track** places a note of the current instrument in that grid cell; **ctrl+↑/↓** transposes
  it (shift: an octave); notes show their note name
- the panel warns when a clip's attack + release outlast it, the reason a short hit can peak 20 dB under its level
- **big songs**: **Z** shows the whole song (again: back; **shift+Z**: the loop region or the selection); **`** folds
  the parameter panel away so the lanes take its room (again: back); **shift+`** makes
  the lanes short enough to show every track (again: full height), **alt+wheel** over the lanes sets their height
- **tracks**: a project starts with 12 and takes up to 32. Right-click a track number: **add a track**, **insert**
  one above, **move it up / down** (its name, fader, amp, compressor, guitarist and lanes go with it), remove an
  empty one
- **solo and meters**: each track's header has **M** and **S** boxes. **S** solos a track (ctrl-click: only that one; **\**
  solos the selected track, **shift+\** lets all go); a muted track can be soloed. Solo is only for listening: it isn't
  saved, and an export plays the whole song. Under the fader is the track's level after its compressor, amp, fader and
  trims (-48 to +6 dB, a tick at 0, a held peak), and the highest since play as a number. **MIX**, left of the ruler, is
  the level into the limiter (over 0 dB is SAT) and the loudness that comes out, in LUFS: the last 3 seconds / since
  play began. Click it to start the peaks and the loudness again
- **a track's equaliser**: right-click a track number > **add an equaliser**. Its curve is drawn over the track's live
  spectrum (grey before, green after): drag the low cut, the low shelf, two bells and the high shelf; the wheel sets a
  bell's width, a double-click puts a band back to flat. It comes after the track's compressor and amp, before its fader
- **echo and room**: click the **MIX** box > **echo and room…**. Echo times in notes that follow the tempo, how many repeats and
  how dark; the room's length, the wait before it, and what stays out of it; both can step back while the sound itself
  plays. Each sound's own `echo` and `reverb` sliders set how much of it goes in
- **the master stage**: click **MIX**. Without one a song goes through the output curve it always had, which distorts
  the loud moments together. With one it gets a gentle **glue** compressor (off at ratio 1), a **volume**, **warmth** (how
  much of the old curve to mix in) and a look-ahead limiter that keeps every sample under the **ceiling**. The window
  plays the master and the old curve equally loud, to compare them; `lim` beside MIX is what the limiter takes off. It
  is a `master` line in the file, and exports use it
- **trims**: a clip's level drives its track's compressor and amp, so through a hot amp it barely changes the
  loudness. To turn a section down, mark it as the loop region (or select its clips), right-click the track number
  or a clip > **turn it up / down … after its amp**, and give the dB. The trim is a block over that stretch in
  the track's curve strip, with its dB; asking again over the same stretch changes it, 0 takes it
  off. It is a lane on the track's fader, so the shapes panel's lanes list edits it like any other
- **sections**: the loop region is a stretch of the song on every track, made of the clips that start in it, and its
  curves (one reaching past the section by a bar or more is parted there, so both parts sound as they did).
  **ctrl+shift+A** selects them, **ctrl+shift+C** copies the section, **ctrl+shift+X** cuts it and closes the gap,
  **ctrl+shift+V** inserts it at the playhead with the rest of the song moving later, **ctrl+shift+D** repeats it
  after itself. Markers move along. Right-click the ruler for the same as a menu
- **selections**: drag on empty track space for a box (shift adds), shift-click for one more, **ctrl+A** / **ESC**.
  With a tempo the box snaps to the grid, takes the clips that start in it (alt: whatever it touches), reaches the
  tracks it spans even when they are scrolled out of view, and scrolls the view at the edges.
  Drag moves the group; **D** repeats it a bar on; **ctrl+C / X / V** copy, cut and paste at the playhead; **ctrl+Q**
  quantizes; sliders and **ctrl+↑/↓** act on every selected clip. Right-click a clip for humanize, scale level,
  transpose and the rest
- **ctrl+P** opens the track as a **piano roll**: click a row to place a note (drag right for its length), drag notes in
  time and pitch or by either end to resize (a selection resizes together), right-click deletes, up/down transposes;
  the cursor and a dashed ghost show what a press would do. The bar above it shades a key, switches audition (notes
  sound as you place and move them), and its view menu sets the row height (also ctrl+shift+wheel / alt+wheel) and
  whether a click or a double-click places. **`** makes the roll tall (over the parameter panel) or gives the panel
  back. With a key chosen the roll can **fold** to it: only the key's rows show (plus any row holding a note), and
  drags and up/down move by scale steps. The **chord** menu makes a click place a whole chord (triad, 7th, sus in the
  key, or a fixed shape) and stacks thirds, fifths and octaves on the selected notes
- **shift+SPACE** renders the mix in the background and plays the render: for heavy pieces that stutter live. SPACE
  keeps using it until you edit
- right-click a **track number** to name the track
- **ctrl+J** is **jam mode**: the keyboard becomes an instrument. The bottom row `Z X C V B N M , . /` is ten
  **pads** (a drum machine's: each plays an instrument, or several layered, like `snare+snare_body`), and the home row
  from `A` is a **piano keyboard** with the black keys on the row above (`A W S E D F T G Y H U J K O L P ; '`); held
  keys sustain. **shift** plays a ghost note, **- / =** move the keys an octave, **↑/↓** change their instrument.
  Click a pad to hear it, right-click it to pick what it plays or fill the pads with the bank's drum kit.
  **R records**: the loop region plays round with the click (two bars at the playhead if there is no region) and your
  hits land on the timeline, quantized to the grid (**Q** toggles), each instrument on its own track. A pass joins the
  timeline as the loop comes round, so you hear it back while you layer the next (overdub); **ctrl+Z** takes back a
  pass. While jamming the output queue is kept short for a quick response: `jam_latency_ms` in `lab.cfg` (default
  30; raise it if you see XRUN), and `jam_offset_ms` moves recorded hits earlier if they consistently land late
- **ctrl+G** is the **step grid**: the pads as rows of 1/16 cells (or the grid size, when it is a beat or finer).
  Click a cell for a hit, again to clear it; drag to paint a row, right-drag to erase; shift-click cycles a hit through
  ghost, accent and normal. Good for typing in patterns from a drum-pattern book

## The bench

The timeline crafts one-shots. The Harmonic Regulator (`docs/HARMONIC-REGULATOR.md`)
  How the families were authored (notes from oscillators and recordings as texture, the
  register plan, chord-tone voices, pacing, the measurement loop): `docs/REGULATOR-FAMILIES.md`.
needs something else: a palette of layers that all sound at once and are steered by
the machine's signals rather than by time. **H** swaps the timeline for that bench.

- Every layer is a clip with no position. Endless layers loop for ever while the
  bench plays (**SPACE**); a layer marked one-shot (right-click its row) fires on the
  lock or unlock event instead. Rows have mute / solo boxes and a level bar.
- Add layers with the palette keys, **W** import, the sample browser (**A**), or
  **shift+H** from a selected timeline clip. **DEL**, **D**, **C**, **T**, **R** work on layers.
- Right-click a slider to mark the **range** that sounded good, with a note, or to
  **bind** a signal to it. A bind sweeps linearly unless its map says otherwise:
  `steps=3` turns the sweep into a staircase, `scale=penta` (any chord name the
  cloud knows) snaps a pitch bind to the nearest degree, so a signal can step
  through a scale or through octaves instead of gliding. Marked ranges are the default bind ranges, so the
  listening notes become the machine's data. Bound params show a dot and a white
  tick at the live value.
- **J** docks the regulator panel: a slider per signal (the scrubber), a **score**
  slider, the family picker, **lock** / **unlock** buttons and the bind tables. Every
  bind and every signal has an **on** box: off keeps the row but holds it still, so a
  signal's effect is compared live instead of deleted and retyped (`off` on the bind
  line). A filter box narrows the tables by signal, layer or param, or to the selected
  layer; column headers sort; **copy** / **paste…** (ctrl+C / ctrl+V) carry bind lines
  between tables, onto another layer, or into another family. The signal sliders and
  the spell rows fold so the tables get the height. The **binds** box switches every bind and every
  spell blend off so the whole bench plays as saved. While the machine window is
  open, powered and driving, the sliders follow it and are greyed out; **P** then
  solos a layer live through its binds. Cut the machine's power, close it, or
  untick drive and the signals go back to the panel's own values, and **P** plays
  the layer exactly as authored.
- Sounds are organised by **family**, one file each: `regulator/<family>.sfx` is the
  palette that plays through the tuning, followed by a `spell <id>` section per spell,
  the roster. Pick the family in the panel. Edits autosave to the family's working copy
  (`regulator/.working/<family>.sfx`), which reopens with it, so unsaved work survives
  switching families and restarts; **S** saves the family file, **shift+O** reverts to it
  (the header marks a family with unsaved edits `*`). Each spell is a **signature**, the
  same layers at their lock values plus its one-shots, and carries its recipe
  (`recipe tier=1 X3p1r0.7 Y2p0`: axis, integer ratio, phase in quarter turns, reach
  target; `rtol=` sets the reach tolerance), which is what the machine and, later, the mod score.
  Edit it with the spell's `recipe…` button in the panel, or design the sigil on the
  machine's arms and press `→ recipe` to write it to the pinned spell; the `new spell`
  button asks for an id and a recipe, prefilled from the machine.
  Both warn when a sigil retraces itself into an open line.
- Every spell blends in by its own score signal (`score.<id>`, a slider per spell in
  the panel, with lock and unlock buttons), above 0.55. The panel stacks a bind table
  per spell under the palette's: the palette's binds shape the searching mix, a
  spell's binds move its own target values, blended in with it, and a bind on the
  reserved layer `spell` (`bind score.firebolt spell blend 0.55 1`) sets when and how
  sharply the spell comes in. Two spells scoring at once
  share the blend, so overlapping recipes are heard while authoring rather than
  discovered in the game. Pinning a spell in the machine only changes the blueprint.
- The bench view lists the palette's layers and then every spell of the family as a
  foldable group of its own layers: each row shows the spell's target level with a
  white tick where the blend sits right now, and selecting a row edits that spell's
  target values in the panel (undo covers it). A palette row's menu pushes the layer
  into a spell at its current values; a spell header's menu deletes the spell.
- A bench with no family is a scratch bench that autosaves to `bench.sfx`; **S** saves
  it as a family. **shift+S** forks the loaded family under a new name. **N** starts a fresh
  scratch bench and leaves the family on disk. `regulator/pyretic.sfx` is the worked example.
- **U** opens the machine: the regulator as the game plays it (`sfxlab.runtime.ConductedMachine`, the same
  class the mod runs), worked on the stage with the mouse the way the game's three casts work it. Hold the
  **left** button for crescendo and the **right** for diminuendo on what the pointer is over when the button goes
  down; the **middle** button, or **T**, is the toggle. On the aiming arm's crystal the two verbs set the reach
  of the component in hand; on the composite figure they wind the aim (the ratio) round the ring of stations,
  and let go inside a station's window the crystal takes it (the `on=accept` chime hook); on the component in
  hand they turn its phase. The toggle on the composite plants the component, on a planted one takes it back,
  and on the seated crystal passes the aim to the next arm; crescendo into the seated crystal while a sigil holds
  voices it. With "drive the bench" on and a crystal seated, the machine's signals replace the panel's sliders
  and every spell's match fires that spell's one-shots, so the puzzle is played and the palette answers.
  **Auto-play** conducts toward the pinned spell with the same casts on the game's own curves, with optional
  meanders and an "any spell" mode that keeps chaining locks: freeze it when the sound goes wrong, adjust the
  layers, resume. The period slider sets the tempo of the figure (3.5 s, as the game has it).

`RegulatorCore` is the machine with no Swing or Minecraft in it: crank physics, the
lever state machine, figure sampling, recipe matching with shape equivalence, the
setpoint and copy socket, and the signal contract. It lives in the shared runtime,
`runtime/sfxlab/runtime/`, beside the engine (`Engine`, `Voice`, `Clip`), the
partials model, the `.sfx` format (`SfxFormat`) and the live mix (`BenchMixer`: signals,
binds and the spell blend). None of it touches Swing, the file system or ffmpeg (hosts
install a `Samples.loader` and optionally a `Partials.source`), so the mod builds the
same sources. The web prototype in `docs/` is the core's test oracle.

`.sfx` files are plain text, one clip per line, so they diff and merge like
code and clip lines can be copied between projects by hand.

## Tests

```sh
tests/run.sh            # about 50 s; exits non-zero on any failure
```

- `CoreTest`: `RegulatorCore` on its own: shape matching, all three crank models (brake & wells, the free crank,
  the classic catching crank), levers and coupling, events, signals, the pen and the blueprint.
- `ConductedTest`: `ConductedMachine` on its own: the two verbs' curves, what moves the aim and what does not, the
  ends of the arc, and every default recipe built by the casts alone.
- `GuiCheck`: the regulator panel (binds, mutes, filter, undo) and the machine window conducted to a lock and
  voicing the crystal, by hand and by its auto-player for every spell of the family, headless.
- `ShapeCheck`: control curves, lanes, the notch and the second filter in the engine and the file format, then the
  shapes panel headless (dragging the envelope handles, the filter dots and curve points, undo, an instrument's notes
  sharing its curves); prints what curves and the second filter cost.
- `UiCheck`: the hotbar (automatic, pinned, keys, saved and re-read), the instrument browser (kinds, filter, adding
  from the bank, a drop on a lane), the key table behind the hint line, F1 and ctrl+K, and the menus' shortcut column.
- `LayerCheck`: layered instruments: the bank's and the project's `layers` lines, a layer following its head's
  pitch, the roll editing a hit whole, the jam keys, making one from stacked clips, filling layers in, taking one off.
- `MixCheck`: track solo (what is heard, that it is no edit, moves and undo), the meters on both render paths and in a
  rendered mix, the loudness against reference tones, and saves: whole or not at all, versions kept and opened.
- `EqCheck`: the track equaliser: off is bit-identical, its measured response against the drawn one, sends, both render paths, the lab.
- `SpaceCheck`: the shared echo and room: off is bit-identical, the defaults against the fixed ones, times, decay, thinning, ducking, tempo, the lab.
- `CurveCheck`: curves as blocks on the timeline: every track's fader as it was after a section is cut, moved or
  repeated, then the strips by mouse events (pick, drag with clips, resize, box, copy, split, the opened strip).
- `MasterCheck`: the master stage: off is the old curve, the limiter's ceiling without clipping, glue, warmth, exports that
  aren't late, switching and comparing while it plays, the lab.
- `MusicCheck`: the timeline's music features headless: tempo, grid and loop region; plain projects loading exactly as the
  runtime parses them; three pieces in `tests/fixtures/music/` turned into instruments and expanded back clip for clip
  (one rendered both ways, bit-identical); instrument edits reaching followers and sparing overrides; undo; the bank;
  selections, repeat, clipboard, quantize and humanize; the piano roll driven by mouse events; audition; the rendered
  playback matching the export; track names and the scale; jam mode's pads and keys, the jam engine's sustain and
  release, loop recording (quantize, tracks, passes joining at the wrap, the heard-versus-engine timing, undo by
  pass) and the step grid driven by mouse events.
- `golden.sh`: 14 reference renders (every timeline project at key 0 and +7, a mono export, and a scripted machine
  approach per family) that must stay bit-identical. After a change meant to alter the sound, listen to the new
  renders in `.build/test/renders/` and accept them with `tests/run.sh --bless`.
  They are a guard for refactors and nothing more: a red result after a deliberate change is expected.

The suite renders frozen copies of the family and project files in `tests/fixtures/`, so authoring never turns it
red; `tests/fixtures.sh` refreshes them from the last commit when you want the references to follow. The hashes are
this machine's: they depend on the local ffmpeg and on `samples/minecraft_sounds_assets/`, which git does not track.

## Contributing samples

Recordings go in a subfolder of `samples/` with a row in `samples/CREDITS.md`
naming the author, license and original title. Only files that are clear to
redistribute are committed; everything else stays local under the git-ignore
rules.

## License

The code and the in-lab synthesis are MIT (see `LICENSE`). Downloaded
recordings keep their own terms, listed per file in `samples/CREDITS.md`.
