import javax.sound.sampled.*;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import sfxlab.runtime.*;
import sfxlab.runtime.Clip;   // over javax.sound.sampled.Clip
import static sfxlab.runtime.Sfx.*;
import static sfxlab.runtime.Samples.*;
import static sfxlab.runtime.Partials.*;
import static sfxlab.runtime.SfxFormat.*;
import static sfxlab.runtime.BenchMixer.*;

/**
 * SfxLab — SynthLab reworked into a timeline sound-effect workbench.
 *
 * The spellcasting game is gone; what remains is the sound engine, pulled
 * apart into orthogonal pieces and laid on a timeline:
 *
 *   GENERATORS (a clip is one generator playing for a span of time)
 *     cloud    the SynthLab voice cloud: N wavetable voices wandering around
 *              a chord, plus a sine sub. gather/drift/timbre are now
 *              independent knobs (timbre was derived from gather+stab+purity;
 *              drift is what stability used to hide).
 *     tones    two clean tones at an interval (the old channel B), with
 *              optional detune pair, seek-shimmer, and an FM pair (fm ratio /
 *              fm depth) for bells, metal, and robot chirps. FM depth rides
 *              the envelope, so percussive clips get the classic bright
 *              strike that mellows into the ring.
 *     noise    noise with a color knob: 0 white (hiss) → pink (wind) →
 *              1 brown (rumble). No longer welded to "purity".
 *     sparkle  the stochastic ping shower, with density/decay/spread and its
 *              own FM (each ping's brightness decays with its own ring-out).
 *     pluck    a Karplus-Strong string: a noise burst circulating in a tuned
 *              delay line — guitars, harps, koto. damp = string warmth,
 *              sustain = ring length, pick = attack brightness, interval
 *              adds a second string (root+7 = a power chord that distorts
 *              as one, which is THE overdriven-chord sound).
 *     sample   a recorded audio file (W imports it into samples/
 *              and drops a clip; anything ffmpeg can read is accepted —
 *              mp3/ogg/video files are decoded to .wav on the way in).
 *              Two pitch modes:
 *                tape      pitch = playback speed (+12 = double speed and an
 *                          octave up, like any classic sampler)
 *                keep len  granular: pitch shifts while the length stays put
 *                          (two overlapping 50 ms grains; each new grain is
 *                          slid to line up with the one still sounding, so
 *                          the crossfades don't flutter), and `speed` then
 *                          time-stretches without touching pitch — 0 freezes
 *                          the moment under the read head
 *              pitch sweeps/LFO bend it in either mode; the whole effect
 *              chain (drive, flange, filter, sends) applies as usual. Sample
 *              clips draw their waveform, so where the recording actually
 *              ends inside the clip is visible.
 *     choir    a sample turned into a voice cloud: N copies of the recording,
 *              each pitched through its own keep-len grain shifter by a
 *              ratio that (like cloud) sits somewhere random when gather is
 *              0 and on its chord slot when gather is 1 — so `gather swp`
 *              from 0 to 1 is a THX-style convergence of a real recording.
 *              wander bounds the random spread (±semitones: a shifted vocal
 *              stops sounding human past ~7), chord slots stay within an
 *              octave of the source, scatter spreads the voices' read
 *              positions across the recording so unison voices are different
 *              moments of it rather than one moment doubled, drift lets the
 *              ungathered voices keep wandering. Always loops. C converts a
 *              selected sample clip to choir (and back); the file, start and
 *              speed carry over.
 *
 *   COMMON PER-CLIP PARAMS (every clip gets its own, nothing is global)
 *     level, attack, release          envelope inside the clip
 *     pitch, pitch swp                base pitch + linear sweep over the clip
 *     cutoff, cutoff swp, resonance   per-clip state-variable filter
 *     filter                          LP / BP / HP mode
 *     pan, pan swp                    stereo placement + sweep
 *     echo                            send into the shared ping-pong delay
 *     reverb                          send into the shared room (freeverb-
 *                                     style combs+allpasses) — space & bloom
 *     drive                           waveshaping distortion ahead of the
 *                                     filter (the filter then acts as the
 *                                     cabinet) — overdrive, growl, grit
 *     flange, flange fb               swept comb filter (a few ms of delay
 *                                     mixed back in, swept by the clip's LFO:
 *                                     sine = jet whoosh, random = arc jitter;
 *                                     feedback sharpens it metallic)
 *     phaser, phaser rate, ph stages, ph pos  a chain of all-pass stages swept by their
 *                                     own slow LFO and mixed with the dry signal:
 *                                     a few moving notches — the swirl on
 *                                     magic, jets, and anything "alive" (the
 *                                     flanger is many evenly spaced notches;
 *                                     the phaser is few, unevenly spaced)
 *     duck, duck from                 sidechain: this clip's level dips by
 *                                     `duck` whenever track `duck from` gets
 *                                     loud (2 ms attack, 150 ms release) —
 *                                     a rumble that steps aside for the hit
 *                                     reads clearer and the recovery feels
 *                                     like a swell
 *     lfo rate/shape/pos, lfo>pitch/cut/amp   per-clip LFO (sine / triangle /
 *                                     square / random S&H) — vibrato, sirens,
 *                                     tremolo, filter wobble. Depths default
 *                                     to 0, i.e. off.
 *     env curve                       0 = linear ramps; positive = percussive
 *                                     (exponential-ish decay — coins, pings,
 *                                     impacts); negative = swelling
 *
 *   The old one-shot gestures are now just palette presets built from these
 *   primitives — riser = tones + pitch sweep up, zap = short gritty tones with
 *   a -54 st sweep, woosh = noise through a swept bandpass with a pan sweep —
 *   so every one of them is editable after you drop it.
 *
 * TIMELINE: 12 tracks, or as many as the project uses up to 32 (2026-12-20: right-click a track number to add one,
 * insert one above, move a track up or down whole, or remove an empty one; six full-height lanes show in the default
 * window, more in a taller one; the wheel over the
 * track numbers or PgUp / PgDn scrolls them; ` folds the parameter panel away so the lanes take its room, and back;
 * shift+` makes the lanes just short enough to show every track, and back;
 * alt+wheel over the lanes sets their height), drag clips to move (vertically to change track), drag
 * the right edge to resize. Click a track number (or its M) to mute it, S to solo it; drag the little
 * bar under the number for that track's volume (saved with the project,
 * honored by export). The playhead is the seeker: click/drag in the ruler or
 * empty track space to scrub it.
 *
 * VIDEO REFERENCE: V attaches a screen recording (anything ffmpeg reads).
 * Its frames are extracted once into video-cache/ and shown as a
 * filmstrip lane under the ruler (ctrl-drag slides it in time, negative
 * starts are fine) and in the monitor window (M), which follows the
 * playhead. [ and ] step one frame. The video's own audio track lands on
 * the last track as a reference sample clip LINKED to the picture: dragging
 * either one moves both, so they never drift apart (the video menu links or
 * unlinks any selected clip; linked clips get a blue left edge).
 *
 * CUTTING UP RECORDINGS: X splits the selected clip at the playhead — the
 * right half resumes from the right spot in the recording and any sweeps
 * stay continuous across the cut. Dragging a clip's LEFT edge trims it (the
 * audio stays put, like a DAW). Clips and the video may start before 0:
 * whatever hangs off the left is simply never heard, so a long recording can
 * be shoved left until the moment you want sits at 0.
 *
 * PARTIALS: C cycles a sample clip -> choir -> partials -> sample. A partials
 * clip is a sines + residual model of the recording: every stable sinusoid is
 * tracked through the spectrogram and replayed by an oscillator bank, and what
 * is left after notching those peaks out (noise, crackle, breath) plays as the
 * residual through the keep-len grain shifter at ratio 1. `pitch` (and the
 * global key) transposes ONLY the partials, so an arc, a hum or an ice ring
 * sings a new note while its texture stays exactly as recorded. `sines` and
 * `residual` mix the two halves; `floor` / `min len` are the analysis
 * thresholds (re-analysed in the background when changed); `speed` 0 freezes.
 * Same algorithm as tools/partials.py.
 *
 * ROOT & TUNING: a project has a root note (`root` line, default C2 =
 * 65.41 Hz, the mod's crystal degree I; ctrl+R changes it). Key 0 means "as
 * authored" and the convention is that every pitched layer is authored ON
 * the root, so the mod can transpose by (scale degree + 12·octave + cents)
 * with --key. Synth clips are absolute (pitch 0 = 110 Hz). Recordings are
 * relative to whatever they were recorded at, so the panel shows each
 * sample/choir/partials clip's estimated fundamental (from its partial
 * analysis) after the clip's pitch offset, as Hz and a note name. R moves
 * the selected clip's pitch to the nearest octave of the root; shift+R to a
 * chosen degree above it (7 = a fifth) for chord-tone layers.
 *
 * SAMPLE BROWSER: A docks a panel on the right listing everything under
 * samples with a filter box and tonal badges (share, note, length,
 * computed in the background and cached), preview / stop / play-on-select,
 * and one-click adds: as a sample clip at the playhead (double-click or
 * ENTER) or as a partials clip already tuned to the root. ESC hands the
 * keyboard back to the timeline. Its state is remembered in lab.cfg.
 *
 * HARMONIC CONTROLS (partials clips, and the tones `bank`): each tracked
 * partial knows its ratio to the recording's fundamental and whether it sits
 * on the harmonic series. `odd/even` fades one side of the series (hollow ↔
 * odd-less), `tilt` brightens or darkens by ratio, `purity` scales the
 * inharmonic partials (0 = a clean series, 2 = more alien), `stretch` warps
 * the spacing toward bells and metal, `gather` pulls every partial to the
 * nearest pitch class of `chord`, `shimmer` is a slow random detune per
 * partial. `root shift` moves the classification root by semitones when the
 * estimate picked the wrong octave or a harmonic (the value shows the note it
 * lands on); `harm tol` is how far a partial may miss an integer ratio and
 * still count (detuned unisons want 5-8 %). The residual is untouched by all
 * of them, so they only bite on tonal material (see the browser badges). A tones clip gets the same knobs
 * on an additive bank of 24 harmonics (`bank` level, 0 = the old tone), so
 * a synth bed that has run out of range can be replaced by a tone with the
 * same treatment. Everything needs the fundamental to be right: check the
 * panel readout, R pins it.
 *
 * BENCH (H): the regulator palette view, for the Harmonic Regulator's
 * sound (docs/HARMONIC-REGULATOR.md). The timeline gives way to a list of
 * LAYERS: clips with no position that all sound at once while the bench
 * plays, looping for ever; a layer marked one-shot instead fires on the
 * lock or unlock event (right-click its row). SIGNALS from the machine
 * (arm ratios / reach, radiance, consonance, tension, drive, coherence,
 * score) drive layer params through BINDS: `bind tension synth1 drive` moves
 * synth1's drive over its marked range as tension goes 0..1; `rel` binds add
 * to the layer's own value (pitch). Right-click a slider to mark the RANGE
 * that sounded good (with a note), or to bind a signal to it. A SPELL is a
 * `spell <id>` section of the family file holding the same layer ids at
 * their lock values (plus one-shots): as its score rises past 0.55 every
 * shared param blends from its searching value to the spell's, and layers
 * only the spell has fade in. Bound params are smoothed (~30 ms) so signals
 * never zipper. The regulator panel (J) docks the signal sliders (the
 * scrubber), the family picker, a score slider per spell with lock / unlock
 * buttons, and the bind tables: a table per bench (the palette's, then one
 * per spell) with an `on` box per bind and one per signal, so a bind or a
 * whole signal can be switched off and compared live instead of deleted
 * (`off` on the bind line); a filter box, sortable columns, and ctrl+C /
 * ctrl+V to carry bind lines between tables, layers and families. The
 * signal sliders and the spell rows fold. A FAMILY is one file, regulator/<family>.sfx:
 * the palette, then one section per spell. Edits to the loaded family
 * autosave to its working copy, regulator/.working/<family>.sfx, which
 * reopens with the family until S saves it into the family file (shift+S
 * saves as a new family, shift+O reverts to the saved file); a scratch
 * bench autosaves to bench.sfx and S saves it as a family. The `new spell` button adds a spell.
 * shift+H sends a timeline clip over as a layer; a layer's menu copies it back.
 *
 * MUSIC (2026-11-30): the timeline was built for one-shots; these make it usable for writing a piece.
 *   TEMPO  ctrl+T sets BPM and meter (`tempo 140 4/4` in the project; a beat is the meter's denominator note,
 *          bar 1 starts at 0 s). The ruler then counts bars and beats, bar and beat lines run down the tracks,
 *          the readouts say bar.beat.sixteenth, G cycles the grid (bar, beat, 1/8, 1/8T, 1/16, 1/16T, 1/32, off;
 *          shift+G back) and the arrows nudge by a grid cell (shift: a bar). Changing a tempo can carry the clips
 *          along so they keep their bars. Clips are still seconds in the file and the engine: without a tempo
 *          everything works in seconds exactly as before. Scripts written with tools/music/sfxsong.py carry their tempo.
 *   LOOP   shift-drag on the ruler marks a loop region (`loopr` line), double-click on the ruler loops that bar,
 *          L toggles looping, ctrl+L clears the region (L then loops the whole timeline again).
 *   CLICK  ctrl+M: a metronome in the monitor (never in an export).
 *   INSTRUMENTS  an instrument is a named patch; a clip with its name and type is one of its NOTES and plays the
 *          instrument's value of every param it doesn't override. The file holds `inst <name> <type> k=v...` and
 *          note lines carrying only what differs, filled in on load, so the engine and the mod only ever see whole
 *          clips. Slider edits on a note go to its instrument (every note following it on that param moves; notes
 *          overriding it don't) or, after shift+I or a click on the header's [edits → ...] toggle, to that note alone,
 *          which makes an override (an orange dot; the tick is the instrument's value). Right-click an overridden
 *          slider to reset it or push it into the instrument. Pitch always belongs to the note. Curves (the shapes
 *          panel, Y) go the same way: to the instrument, or after shift+I to the note alone, which then has its own
 *          (`crv=` tokens on its line, `crv=-` for none) until the panel's reset; → inst hands them to the instrument.
 *          ctrl+I is the menu: pick the current instrument, make one from the selected clip, turn every clip name
 *          of a scripted piece into instruments (the piece renders bit-identical), rename / delete, rename a clip
 *          (an instrument's name joins it), and the bank (instrument-bank.sfx: patches shared between projects;
 *          `./sfxlab --bank piece.sfx` banks a piece's). Double-click an empty track: a note of the current
 *          instrument in that grid cell, its typical length; ctrl+up / ctrl+down transpose a semitone (shift: an
 *          octave). Notes show their note name and a pitch tick.
 *   The panel warns when a clip's attack + release outlast it (it never reaches its level).
 *   BIG SONGS (2026-12-13)  Z shows the whole song in the window (Z again: the zoom before; shift+Z: the loop region
 *          or the selection), and the zoom goes out to 2 px a second. ` fits every track in the lanes' room (slim
 *          lanes: one line of number and name, no volume bar; ` again for full height), alt+wheel or ctrl+shift+wheel
 *          over the lanes sets the height (lab.cfg lane_h).
 *   SECTIONS (2026-12-13)  the loop region is also a stretch of the song on every track: a clip belongs to the
 *          section it STARTS in and moves with it whole (a crash rings on over what follows; one ringing in from the
 *          bar before is not part of it), as tools/music/arrange.py cuts. ctrl+shift+A selects the region's clips;
 *          ctrl+shift+C copies it as a section; ctrl+shift+X cuts it and closes the gap; ctrl+shift+V inserts the
 *          clipboard at the playhead, everything from there on moving later (a section of whole bars lands on a bar
 *          line; ctrl+V lays it over instead); ctrl+shift+D repeats the region after itself, the rest moving later.
 *          Markers and lanes move with the song, and a cut section's markers come back where it is inserted.
 *          Right-click the ruler (off a marker) for all of these, and to open a gap the region's length.
 *   THE BOX  with a tempo and snap on, a box's sides sit on the grid (the beat or the bar when the grid is too fine
 *          to aim at at this zoom) and it takes the clips that START in it; alt on release, or no tempo: whatever it
 *          touches. It covers the tracks it spans whether or not they are shown, the view scrolls when the drag
 *          reaches an edge, and a label reads its bars and tracks while it is drawn.
 *   SELECTING  a drag on empty track space draws a box (shift adds to the selection), shift-click adds or removes
 *          one clip, ctrl+A takes everything, ESC lets go. Dragging any selected clip moves the group (time and
 *          track); arrows, DEL, ctrl+↑↓ and sliders act on all of it (a slider sets every selected clip of the panel's
 *          type; pitch moves them all by the same interval). D on a group repeats it after itself, whole bars on with a
 *          tempo; ctrl+C / ctrl+X / ctrl+V copy, cut and paste at the playhead (exact copies, seeds included);
 *          ctrl+Q quantizes the starts to the grid. Right-click a clip: copy / paste / repeat / quantize / humanize /
 *          transpose / scale level / rename / swap the instrument / instruments / piano roll; right-click empty space: paste here.
 *   PIANO ROLL  ctrl+P (or a menu) shows one track as pitch rows; see the roll's section in the code. Click a row:
 *          a note of the track's instrument; drag it to move (time and pitch) or by either end to resize (a whole
 *          selection resizes together); right-click deletes; up / down transpose; wheel scrolls the pitches,
 *          ctrl+shift+wheel or alt+wheel makes the rows taller. The cursor and a dashed ghost show what a press
 *          would do. The bar above it picks a key to shade (`scale` line), switches the audition, sets the row
 *          height and whether a click or a double-click places. ctrl+P or ESC goes back. ` makes the roll tall
 *          (over the parameter panel) or gives the panel back. With a key chosen the roll can FOLD to it (only
 *          the key's rows; drags and up / down then move by scale steps). `chord` in the bar makes a click place a
 *          whole chord (in the key, or a fixed shape) and stacks thirds / fifths / octaves on the selected notes.
 *   AUDITION  a note sounds on its own when placed, transposed or grabbed in the roll; clicking the roll's keyboard
 *          plays its instrument at that pitch.
 *   RENDERED PLAYBACK  shift+SPACE renders the whole mix in the background (the exporter's loop) and plays it, so
 *          a heavy piece doesn't stutter; SPACE keeps playing the render until something audible is edited.
 *   TRACKS  right-click a track number: name it (`name=` on the track line), open it as a roll, select its clips.
 *   TRIMS (2026-12-20)  a clip's level goes INTO its track's compressor and amp, so on a driven amp it changes the
 *          tone more than the loudness. A trim turns a stretch of a track up or down after them: mark the stretch as the
 *          loop region (or select its clips), right-click the track number or a clip > turn it up / down, give the dB.
 *          It is a flat lane on the track's fader (`lane <track> <start> <dur> fader/...`, Curve.Lane.trim), a block
 *          in the track's curve strip with its dB; the shapes panel's lanes edit it, and any
 *          shape drawn on the `track fader` target is a fade or a swell of the whole track.
 *   CURVES ON THE TIMELINE (2026-12-24)  every lane is a block in a strip along the foot of its track: click, shift-click
 *          or box it, drag it (in time, to another track, along with selected clips), resize it by its ends; D, X, DEL,
 *          ctrl+C / X / V and the arrows work on it. A picked one opens in the shapes panel (Y). shift+Y or a double-click
 *          opens a track's strip, overlapping curves in rows. Green or orange (a boost) is the track's fader, after its
 *          amp; pink moves the notes under it. A box inside a strip takes only curves, over one track's notes only clips.
 *          A linked curve (×3) is one on several tracks, a depth on each: a click takes all of it, alt-click one track's;
 *          its menu puts it on more tracks. A named shape is drawn once for every curve that uses it. ctrl+K "link" links
 *          the curves already drawn alike at the same time.
 *          Sections carry their curves: a long one is parted at the section's ends so both parts sound as they did.
 *   SOLO, METERS (2026-12-21)  the track header has M and S boxes: S solos (ctrl-click: only that one; \ the selected
 *          track, shift+\ all off). While anything is soloed only that is heard, muted or not; it is for listening: not
 *          saved, not an edit, and an export plays the whole song. Under each fader is the track's level after its
 *          compressor, amp, fader and trims, -48 to +6 dB with a tick at 0, a held peak, and the highest since play as a
 *          number. MIX, left of the ruler, is the level into the limiter (over 0 dB is SAT) and the loudness coming out in
 *          LUFS: the last 3 s / since play began. A click on it starts the peaks and the loudness again.
 *   EQ (2026-12-21)  right-click a track number > add an equaliser: five handles over the track's live spectrum: a low cut, a
 *          low shelf, two bells (the wheel sets their width) and a high shelf (runtime Eq, `eq <track>` lines). It works
 *          after the track's compressor and amp, before its fader, and on what it sends to the echo and the room.
 *   ECHO AND ROOM (2026-12-21)  in the MIX box's window, or ctrl+K "echo": the one echo and one room every sound's `echo` and
 *          `reverb` feed (runtime Space, the `space` line): echo times in notes that follow the tempo, repeats, dark, thin,
 *          a wait, length and damping for the room, and ducking for both. Off: the fixed ones, as ever.
 *   MASTER (2026-12-21)  the MIX box opens the master stage: a glue compressor, volume, warmth and a look-ahead limiter
 *          (runtime Master, the `master` line). A project without one goes through the old tanh curve as ever. The window
 *          compares the two equally loud. With one, SAT stays dark and `lim` shows what the limiter takes off.
 *   VERSIONS (2026-12-21)  every save is written beside the file and swapped in whole, and the one it replaces is kept in
 *          .history/ (the last 20 of each project, family and the bank; the workspace every ten minutes, and whenever an
 *          open or a clear replaces it). file > earlier versions opens one under the song's own name.
 *   JAM (2026-12-07)  ctrl+J: the keyboard plays the instruments. Z X C V B N M , . / are ten pads (each an instrument
 *          or a layered set, `pads` line), A W S E D F T G Y H U J K O L P ; ' a piano keyboard for the keys instrument
 *          (`jamkeys` line; held keys sustain). R loop-records into the timeline, overdubbing pass by pass; see the
 *          jam section in the code. ctrl+G: the step grid, the pads as rows of grid cells.
 *   DRUMS (2026-12-08)  an instrument and those named it + `_something` (studio_snare, studio_snare_body ...) are one
 *          drum, as on the pads. Double-click places every layer (alt: the current layer alone); a click on any layer
 *          takes the whole hit (the drum's notes starting together), so it drags, copies, repeats and deletes as one;
 *          alt-click takes one layer and its full sliders. A selected hit shows the drum strip: level / tune / decay /
 *          tone macros over every layer, each reading how far the drum is from its reference (the bank's patch of
 *          its name; a blue tick marks it; double- or right-click goes back) and a level per layer, going to the
 *          instruments (all their notes, relative values kept) or after shift+I to this hit alone; a layer's name
 *          opens its own sliders. The bank's `kit <name> <prefix>` lines group its drums into kits: ctrl+I > add from
 *          the bank > a kit, whole (onto the pads too) or drum by drum, each with its layers; the pads' menu fills them
 *          from a kit. `./sfxlab --bank` carries a project's kit lines over (tools/music/layer_kit_audition.py --kits).
 *   SWAP (2026-12-08)  right-click a note: swap its instrument (a drum: its hits) for another, the project's or the
 *          bank's, everywhere or in the selection; or every drum for the same drum of a bank kit. Each note becomes
 *          a note of the new one at its start and track, at its velocity (level against its instrument's); melody
 *          keeps its length and sounding pitch, a drum its tuning and the new drum's own length. Pads follow.
 *          A drum's menu begins with the same drum of the other kits; the rest is by kind, drums by kit.
 *   CHOKE, TRACKS (2026-12-08)  right-click a drum note > choke: it cuts itself (a hit ends where the next begins) and
 *          cuts / is cut by other drums (`choke a b ...` lines: hat open_hat pedal_hat). After every edit a choked
 *          drum's notes take their instrument's length, trimmed at the group's next hit with a 15 ms fade, so the file
 *          itself holds the cut notes. Right-click: move every note of an instrument to its own track, or spread the
 *          drums one track each (also on a track number's menu): the track each leads stays, the rest go to empty
 *          tracks, named, at the volume they had; then a bass can duck under the kick alone (`duck from`).
 *
 * MARKERS: K drops a named marker at the playhead (shift+K removes the
 * nearest; right-click one in the ruler to delete). Clip drags snap to
 * markers, so: step to the frame where the cue happens, K, drag the clip.
 *
 * KEYS (F1 in the lab shows them all, filtered as you type; ctrl+K runs any command or adds any instrument by name;
 *      the line at the foot of the window says what the thing under the mouse does)
 *   1..9        place the hotbar slot's instrument at the playhead on the selected track (the bench: add a palette
 *               layer, 0 too); shift+1..9 pins the current instrument to the slot
 *   Q           the instrument browser: the song's and the bank's instruments, kits; type, hear, add, drag to a lane
 *   SPACE       play/pause      ENTER rewind      L loop
 *   P           preview the selected clip solo
 *   E           export the mix as .wav or .ogg, with mono (Minecraft
 *               positional sounds must be mono), normalize and trim-tail
 *               options. The folder and options are remembered in
 *               lab.cfg — point it at the mod's sounds dir once
 *   V / M       attach a video / toggle the monitor window
 *   shift+M     hear the mix in mono, as the game plays it (one positional source)
 *   [ ]         step the playhead one video frame (50 ms without a video)
 *   K           add a marker at the playhead (shift+K removes the nearest)
 *   W           import a sample file (wav/aiff, or mp3/ogg/video via ffmpeg)
 *   C           convert the selected sample clip to a choir clip, or back
 *   S           save: stamp the timeline into a named .sfx. The working
 *               timeline itself always autosaves to project.sfx, so you name
 *               a sound once it exists — not up front. Re-stamping the same
 *               name doesn't re-confirm; a new name asks before overwriting.
 *   O           open a .sfx into the workspace (ctrl+Z brings back what was
 *               on the timeline before)
 *   N           clear the workspace (undoable)
 *   H           bench view (the regulator palette); shift+H sends the selected clip there
 *   J           regulator panel: signal sliders, signature, lock / unlock, binds, ranges, notes
 *   U           the machine: conduct the regulator as the game does (hold left = crescendo, right = diminuendo,
 *               middle or T = toggle, on the stage) and hear the bench answer
 *
 * FILE FORMATS: .sfx is the lab's editable source (the workspace autosaves
 * to project.sfx; S stamps named copies); exported .wav is what the mod
 * consumes. Family files (regulator/<family>.sfx) use the same line style
 * with `layer`, `range`, `bind`, `note` and `spell` lines, which the
 * timeline parser skips. parseProject/renderWav are static and headless, so the mod's
 * build can also batch-render .sfx files via --render, or embed this class
 * and synthesize at runtime.
 *   DEL         delete clip     D duplicate       arrows nudge / change track
 *   X           split the selected clip at the playhead
 *   ctrl+Z      undo            ctrl+shift+Z / ctrl+Y  redo
 *   G           toggle snap-to-grid; with a tempo, cycle the grid (shift+G back). shift-drag inverts snap while held
 *   ctrl+T      tempo and meter            ctrl+M metronome         ctrl+L clear the loop region
 *   ctrl+I      instruments menu           shift+I note / instrument edits     ctrl+up/down transpose (shift: octave)
 *   ctrl+A / ESC  select all / none        ctrl+C ctrl+X ctrl+V  copy, cut, paste      ctrl+Q quantize
 *   ctrl+P      piano roll                 shift+SPACE  render, then play the render
 *   ctrl+J      jam mode (the letters play) ctrl+G step grid
 *   ctrl+wheel  zoom            wheel scroll              Z  the whole song (shift+Z: the region)
 *   `           fold the parameter panel away (the lanes take its room), or bring it back
 *   shift+`     every track / full-height lanes        alt+wheel  lane height
 *   ctrl+shift+A / C / X / V / D   the loop region as a section: select, copy, cut and close, insert, repeat
 *
 * Run:  ./sfxlab                from the checkout (it compiles runtime/ into .build/runtime.jar when a source
 *       there changed, then runs this file against it). The folder holding SfxLab.java
 *       is the workspace (samples/, projects/, forge/, renders/, lab.cfg live in it).
 *       $SFXLAB_DIR overrides that; ~/synthlab is the fallback when run elsewhere.
 * Headless render:  ./sfxlab --render [project.sfx] [out.wav|out.ogg] [--mono] [--normalize] [--no-trim] [--key N]
 * Headless check:   ./sfxlab --check [family ...]   format problems in the family files (exit 1 if any)
 * Headless bank:    ./sfxlab --bank piece.sfx [...]   every instrument / clip name of the pieces into instrument-bank.sfx
 *                   (with their kit and layers lines)
 * Headless bake:    ./sfxlab --bake [family ...] [--out dir] [--quality 0-10]   what the mod ships: forge/baked/
 * Headless forge:   ./sfxlab --forge <sound.ogg|project.sfx> [--name n] [--root C2] [--register nearest|0|1|2] [--keys 0,2,4,...] [--wav] [--stereo]
 */
public class SfxLab extends JPanel {

    /** The workspace: $SFXLAB_DIR if set; else the current directory when it is
     *  a checkout (SfxLab.java or lab.cfg beside it); else ~/synthlab. samples/,
     *  projects/, forge/, renders/ and lab.cfg all live inside it. */
    static final Path DIR = workspaceDir();
    static Path workspaceDir() {
        String env = System.getenv("SFXLAB_DIR");
        if (env != null && !env.isBlank()) return Paths.get(env).toAbsolutePath().normalize();
        Path cwd = Paths.get("").toAbsolutePath();
        if (Files.exists(cwd.resolve("SfxLab.java")) || Files.exists(cwd.resolve("lab.cfg"))) return cwd;
        return Paths.get(System.getProperty("user.home"), "synthlab");
    }
    static final Path PROJECT_FILE = DIR.resolve("project.sfx");
    static final Path PROJECTS_DIR = DIR.resolve("projects");   // named .sfx stamps (S) and the open dialog (O)


    /** Per-file analysis badges {f0, sines share, seconds} for a folder, computed
     *  on one low-priority thread (analysis only — nothing is kept in PARTS, so
     *  a big library doesn't pin its residuals in memory) and cached on disk. */
    static class BadgeCache {
        static final java.util.concurrent.ExecutorService SCAN = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "badge-scan"); t.setDaemon(true); t.setPriority(Thread.MIN_PRIORITY); return t; });
        final Path root;
        final Map<String, double[]> map = new java.util.concurrent.ConcurrentHashMap<>();
        volatile int gen;
        BadgeCache(Path root) { this.root = root; load(); }
        Path file() { return FORGE_DIR.resolve(".badges-" + Integer.toHexString(root.toString().hashCode()) + ".txt"); }
        void load() {
            try {
                if (!Files.exists(file())) return;
                for (String l : Files.readAllLines(file())) {
                    String[] t = l.split("\\t");
                    if (t.length < 4) continue;
                    Path f = root.resolve(t[0]);
                    if (Files.exists(f) && Files.size(f) == Long.parseLong(t[1]))
                        map.put(t[0], new double[]{Double.parseDouble(t[2]), Double.parseDouble(t[3]), t.length > 4 ? Double.parseDouble(t[4]) : 0});
                }
            } catch (Exception e) { /* badges are a convenience */ }
        }
        void save() {
            try {
                Files.createDirectories(FORGE_DIR);
                StringBuilder sb = new StringBuilder();
                for (Map.Entry<String, double[]> e : map.entrySet()) {
                    Path f = root.resolve(e.getKey());
                    if (Files.exists(f)) sb.append(String.format(Locale.ROOT, "%s\t%d\t%.3f\t%.4f\t%.3f%n", e.getKey(), Files.size(f), e.getValue()[0], e.getValue()[1], e.getValue()[2]));
                }
                Files.writeString(file(), sb.toString());
            } catch (IOException e) { /* ditto */ }
        }
        /** Analyses whatever isn't cached yet; onProgress runs on the EDT after each file. */
        void scan(List<String> files, Runnable onProgress) {
            int g = ++gen;
            SCAN.submit(() -> {
                for (String f : files) {
                    if (g != gen) return;   // a rescan superseded us
                    if (map.containsKey(f)) continue;
                    try {
                        Partials pa = analyzePartials(root.resolve(f).toString(), 14, 46);
                        map.put(f, new double[]{pa.f0, pa.share, pa.res[0].length / (double) SR});
                    } catch (Exception e) { map.put(f, new double[]{0, 0, 0}); }
                    SwingUtilities.invokeLater(onProgress);
                }
                save();
            });
        }
        /** One-off analysis for a file (cached afterwards). */
        double[] get(String f) {
            double[] b = map.get(f);
            if (b == null) {
                try { Partials pa = analyzePartials(root.resolve(f).toString(), 14, 46); b = new double[]{pa.f0, pa.share, pa.res[0].length / (double) SR}; }
                catch (Exception e) { b = new double[]{0, 0, 0}; }
                map.put(f, b);
            }
            return b;
        }
    }
    /** List cell: "share% note  dur  path", coloured by how tonal the file is. */
    static Component badgeCell(String v, double[] b, Font font, boolean sel) {
        String tag = b == null ? "" : String.format(Locale.ROOT, "%3.0f%% %-4s %4.1fs", 100 * b[1], b[0] > 0 ? noteName(b[0]).split(" ")[0] : "-", b[2]);
        JLabel l = new JLabel(String.format("%-16s %s", tag, v));
        l.setFont(font); l.setOpaque(true);
        l.setBackground(sel ? new Color(60, 70, 90) : Color.BLACK);
        l.setForeground(b == null ? Color.GRAY : b[1] >= 0.5 ? new Color(90, 255, 190) : b[1] >= 0.2 ? new Color(255, 215, 120) : new Color(170, 170, 170));
        return l;
    }
    /** Plays a wav through javax.sound, stopping `prev` first; returns the new clip. */
    static javax.sound.sampled.Clip playWav(Path wav, javax.sound.sampled.Clip prev) throws Exception {
        if (prev != null) { try { prev.stop(); prev.close(); } catch (Exception ignored) {} }
        AudioInputStream in = AudioSystem.getAudioInputStream(wav.toFile());
        javax.sound.sampled.Clip c = AudioSystem.getClip();
        c.open(in);
        c.start();
        return c;
    }

    /** The sample browser, docked on the right of the workbench (A toggles it):
     *  a filtered list of everything under samples with tonal badges,
     *  preview, and one-click adds to the timeline. */
    static class SampleBrowser extends JPanel {
        final SfxLab lab;
        final DefaultListModel<String> model = new DefaultListModel<>();
        final List<String> all = new ArrayList<>();
        final JList<String> list = new JList<>(model);
        final JTextField filter = new JTextField();
        final JLabel countL = new JLabel();
        final JCheckBox autoB = new JCheckBox("play on select", false);
        BadgeCache badges = new BadgeCache(SAMPLE_DIR);
        javax.sound.sampled.Clip player;
        final java.util.concurrent.ExecutorService bg = java.util.concurrent.Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "browser-bg"); t.setDaemon(true); return t; });

        SampleBrowser(SfxLab lab) {
            this.lab = lab;
            setLayout(new BorderLayout(4, 4));
            setPreferredSize(new Dimension(400, 100));
            setBackground(Color.BLACK);
            JPanel top = new JPanel(new BorderLayout(4, 2));
            top.add(new JLabel("samples/  "), BorderLayout.WEST);
            top.add(filter, BorderLayout.CENTER);
            top.add(countL, BorderLayout.EAST);
            add(top, BorderLayout.NORTH);
            list.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            list.setBackground(Color.BLACK);
            list.setCellRenderer((jl, v, i, sel, foc) -> badgeCell(v, badges.map.get(v), list.getFont(), sel));
            list.addListSelectionListener(e -> { if (!e.getValueIsAdjusting() && autoB.isSelected()) preview(); });
            list.addMouseListener(new MouseAdapter() { @Override public void mouseClicked(MouseEvent e) { if (e.getClickCount() == 2) addSample(); } });
            list.getInputMap().put(KeyStroke.getKeyStroke("ESCAPE"), "back");
            list.getActionMap().put("back", new AbstractAction() { public void actionPerformed(ActionEvent e) { if (lab.swapTarget != null) { lab.swapTarget = null; lab.toast("swap cancelled"); } lab.requestFocusInWindow(); } });
            list.getInputMap().put(KeyStroke.getKeyStroke("ENTER"), "add");
            list.getActionMap().put("add", new AbstractAction() { public void actionPerformed(ActionEvent e) { addSample(); } });
            list.getInputMap().put(KeyStroke.getKeyStroke("SPACE"), "play");
            list.getActionMap().put("play", new AbstractAction() { public void actionPerformed(ActionEvent e) { preview(); } });
            add(new JScrollPane(list), BorderLayout.CENTER);
            filter.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                public void insertUpdate(javax.swing.event.DocumentEvent e) { refilter(); }
                public void removeUpdate(javax.swing.event.DocumentEvent e) { refilter(); }
                public void changedUpdate(javax.swing.event.DocumentEvent e) { refilter(); }
            });
            filter.addActionListener(e -> { list.requestFocusInWindow(); if (model.size() > 0 && list.getSelectedIndex() < 0) list.setSelectedIndex(0); });
            JPanel bottom = new JPanel(new GridLayout(0, 1, 2, 2));
            JPanel row1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0)), row2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            for (Object[] b : new Object[][]{{"▶ preview", (Runnable) this::preview}, {"stop", (Runnable) this::stop}, {"add at playhead", (Runnable) this::addSample},
                                             {"add as partials", (Runnable) this::addPartials}}) {
                JButton jb = new JButton((String) b[0]);
                jb.addActionListener(e -> ((Runnable) b[1]).run());
                (b[0].equals("▶ preview") || b[0].equals("stop") ? row1 : row2).add(jb);
            }
            row1.add(autoB);
            JButton imp = new JButton("import file… (W)"), rescan = new JButton("rescan");
            imp.addActionListener(e -> { lab.importSample(); rescan(); });
            rescan.addActionListener(e -> rescan());
            row2.add(imp); row1.add(rescan);
            bottom.add(row1); bottom.add(row2);
            bottom.add(new JLabel("  dbl-click / ENTER: add · SPACE: play · ESC: back to timeline"));
            add(bottom, BorderLayout.SOUTH);
            rescan();
        }
        void rescan() {
            all.clear();
            try (var st = Files.walk(SAMPLE_DIR)) {
                st.filter(Files::isRegularFile).map(f -> SAMPLE_DIR.relativize(f).toString().replace('\\', '/'))
                  .filter(f -> !f.startsWith(".") && !f.contains("/.") && f.matches("(?i).*\\.(wav|ogg|mp3|flac|aiff?|m4a|au)$"))
                  .sorted(Comparator.comparing((String f) -> f.startsWith("_")).thenComparing(f -> f)).forEach(all::add);
            } catch (IOException e) { lab.toast("samples scan failed: " + e); }
            badges = new BadgeCache(SAMPLE_DIR);
            refilter();
        }
        void refilter() {
            String q = filter.getText().trim().toLowerCase(Locale.ROOT);
            model.clear();
            for (String f : all) if (q.isEmpty() || f.toLowerCase(Locale.ROOT).contains(q)) model.addElement(f);
            countL.setText(model.size() + (q.isEmpty() ? " files" : " / " + all.size()));
            // badge the files on screen first, then the rest of the library
            List<String> order = new ArrayList<>();
            for (int i = 0; i < model.size(); i++) order.add(model.get(i));
            for (String f : all) if (!order.contains(f)) order.add(f);
            badges.scan(order, list::repaint);
        }
        String sel() { return list.getSelectedValue(); }
        void preview() {
            String f = sel();
            if (f == null) return;
            bg.submit(() -> { try { player = playWav(decodedPath(samplePath(f)), player); } catch (Exception e) { lab.toast("preview failed: " + e); } });
        }
        void stop() { if (player != null) { try { player.stop(); player.close(); } catch (Exception ignored) {} player = null; } }
        void addSample() {
            String f = sel();
            if (f == null) return;
            Clip t = lab.swapTarget;
            if (t != null) {   // armed from a bench row's menu: this pick replaces that layer's recording
                lab.swapTarget = null;
                if (lab.benchOn && lab.bench.layers.contains(t)) { lab.swapSource(t, f); lab.requestFocusInWindow(); return; }
                lab.toast("the layer to swap is gone; " + f + " added instead");
            }
            lab.pushUndo("");
            Clip c = lab.addSampleClip(f, lab.selTrack, lab.playPos);
            if (c != null) { lab.toast(f + " on track " + (lab.selTrack + 1)); lab.requestFocusInWindow(); }
        }
        /** Adds the file as a partials clip tuned to the nearest octave of the root. */
        void addPartials() {
            String f = sel();
            if (f == null) return;
            bg.submit(() -> {
                double[] b = badges.get(f);
                double tune = 0;
                if (b[0] > 0) {
                    double target = lab.rootHz * Math.pow(2, Math.round(Math.log(b[0] / lab.rootHz) / Math.log(2)));
                    tune = 12 * Math.log(target / b[0]) / Math.log(2);
                }
                double t = tune;
                SwingUtilities.invokeLater(() -> {
                    try {
                        double dur = sample(f)[0].length / (double) SR;
                        if (!lab.benchOn) lab.pushUndo("");
                        Clip c = new Clip(forgeName(Paths.get(f).getFileName().toString()), PARTIALS, lab.selTrack, lab.playPos, dur, lab.uiRng.nextLong());
                        c.file = f; c.p[P_PITCH] = t; c.p[P_ATT] = 0.005; c.p[P_REL] = 0.05;
                        if (lab.benchOn) c.p[NCOMMON + PA_LOOP] = 1;
                        lab.place(c);
                        partials(c, false);
                        lab.toast(String.format(Locale.ROOT, "%s as partials %s, tuned %+.2f st%s", f, lab.benchOn ? "layer " + c.id : "on track " + (lab.selTrack + 1), t, b[0] > 0 ? " -> " + noteName(b[0] * Math.pow(2, t / 12)) : " (no clear pitch)"));
                        lab.requestFocusInWindow();
                    } catch (Exception e) { lab.toast("add failed: " + e); }
                });
            });
        }
    }


    /** The instrument browser (Q): the project's instruments, then the bank's by kind (keys, strings, winds, voices…,
     *  its drums and its kits). Type to filter; click (or the arrow keys) to hear one; double-click or ENTER makes it
     *  the current instrument, bringing it in from the bank first; drag one onto a lane to place a note there; a
     *  number key pins the selected one to that hotbar slot; right-click for the rest. ESC goes back to the timeline. */
    static class InstBrowser extends JPanel {
        /** A row: a section header (name null), an instrument or drum by `name`, or a whole kit (`kit`). */
        record Entry(String header, String name, String kit, String label, String detail, boolean inProject, boolean fromBank) {}
        final SfxLab lab;
        final DefaultListModel<Entry> model = new DefaultListModel<>();
        final JList<Entry> list = new JList<>(model);
        final JTextField filter = new JTextField();
        final JLabel countL = new JLabel();
        final JCheckBox autoB = new JCheckBox("play on select", true);
        LinkedHashMap<String, Clip> bank = new LinkedHashMap<>();
        String sig = "";
        static final String[] SECTIONS = {"keys", "bells and mallets", "guitars", "strings", "winds", "voices", "cats", "synths", "electro-noir", "fx and other", "drums", "kits"};

        InstBrowser(SfxLab lab) {
            this.lab = lab;
            setLayout(new BorderLayout(4, 4));
            setPreferredSize(new Dimension(250, 100));
            setBackground(Color.BLACK);
            JPanel top = new JPanel(new BorderLayout(4, 2));
            top.add(new JLabel("instruments  "), BorderLayout.WEST);
            top.add(filter, BorderLayout.CENTER);
            top.add(countL, BorderLayout.EAST);
            add(top, BorderLayout.NORTH);
            list.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            list.setBackground(Color.BLACK);
            list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            list.setCellRenderer((jl, en, i, sel, foc) -> cell(en, sel));
            list.addListSelectionListener(e -> {
                if (e.getValueIsAdjusting()) return;
                Entry en = list.getSelectedValue();
                if (en != null && en.header() != null) {   // headers aren't picks: step past them
                    int i = list.getSelectedIndex(), j = i + 1 < model.size() ? i + 1 : i - 1;
                    if (j >= 0 && j != i) list.setSelectedIndex(j);
                    return;
                }
                if (en != null && autoB.isSelected()) hear(en);
            });
            MouseAdapter ma = new MouseAdapter() {
                Entry dragging;
                @Override public void mousePressed(MouseEvent e) {
                    int i = list.locationToIndex(e.getPoint());
                    if (i < 0 || !list.getCellBounds(i, i).contains(e.getPoint())) return;
                    Entry en = model.get(i);
                    if (en.header() != null) return;
                    if (SwingUtilities.isRightMouseButton(e)) { list.setSelectedIndex(i); menu(en, e.getX(), e.getY()); return; }
                    if (e.getClickCount() == 2) { add(en); return; }
                    if (list.getSelectedIndex() == i && autoB.isSelected()) hear(en);   // a second click on the same row plays it again
                    dragging = en;
                }
                @Override public void mouseDragged(MouseEvent e) {
                    if (dragging == null || dragging.kit() != null) return;
                    Point p = SwingUtilities.convertPoint(list, e.getPoint(), lab);
                    boolean over = lab.contains(p);
                    lab.dragInst = over ? dragging.name() : null;
                    lab.dragInstAt = over ? p : null;
                    list.setCursor(Cursor.getPredefinedCursor(over ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
                    lab.repaint();
                }
                @Override public void mouseReleased(MouseEvent e) {
                    Entry en = dragging;
                    dragging = null;
                    list.setCursor(Cursor.getDefaultCursor());
                    if (en == null) return;
                    Point p = SwingUtilities.convertPoint(list, e.getPoint(), lab);
                    if (lab.dragInst != null && lab.contains(p)) lab.dropInst(en, p.x, p.y);
                    lab.dragInst = null; lab.dragInstAt = null;
                    lab.repaint();
                }
            };
            list.addMouseListener(ma);
            list.addMouseMotionListener(ma);
            list.getInputMap().put(KeyStroke.getKeyStroke("ESCAPE"), "back");
            list.getActionMap().put("back", new AbstractAction() { public void actionPerformed(ActionEvent e) { lab.requestFocusInWindow(); } });
            list.getInputMap().put(KeyStroke.getKeyStroke("ENTER"), "add");
            list.getActionMap().put("add", new AbstractAction() { public void actionPerformed(ActionEvent e) { Entry en = list.getSelectedValue(); if (en != null) add(en); } });
            list.getInputMap().put(KeyStroke.getKeyStroke("SPACE"), "play");
            list.getActionMap().put("play", new AbstractAction() { public void actionPerformed(ActionEvent e) { Entry en = list.getSelectedValue(); if (en != null) hear(en); } });
            for (int k = 0; k < HOT; k++) {   // the number keys pin the selected instrument to that slot
                final int slot = k;
                list.getInputMap().put(KeyStroke.getKeyStroke((char) ('1' + k)), "pin" + k);
                list.getActionMap().put("pin" + k, new AbstractAction() { public void actionPerformed(ActionEvent e) { Entry en = list.getSelectedValue(); if (en != null) pin(en, slot); } });
            }
            JScrollPane sp = new JScrollPane(list, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
            sp.getVerticalScrollBar().setUnitIncrement(16);
            add(sp, BorderLayout.CENTER);
            filter.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                public void insertUpdate(javax.swing.event.DocumentEvent e) { rebuild(); }
                public void removeUpdate(javax.swing.event.DocumentEvent e) { rebuild(); }
                public void changedUpdate(javax.swing.event.DocumentEvent e) { rebuild(); }
            });
            filter.addActionListener(e -> { Entry en = firstPick(); if (en != null) { list.setSelectedValue(en, true); add(en); } });
            filter.getInputMap().put(KeyStroke.getKeyStroke("ESCAPE"), "back");
            filter.getActionMap().put("back", new AbstractAction() { public void actionPerformed(ActionEvent e) { if (!filter.getText().isEmpty()) filter.setText(""); else lab.requestFocusInWindow(); } });
            filter.getInputMap().put(KeyStroke.getKeyStroke("DOWN"), "down");
            filter.getActionMap().put("down", new AbstractAction() { public void actionPerformed(ActionEvent e) { list.requestFocusInWindow(); Entry en = firstPick(); if (en != null && list.getSelectedIndex() < 0) list.setSelectedValue(en, true); } });
            filter.setToolTipText("type to filter by name or kind · ENTER: the first match · ↓: the list · ESC: clear, then back");
            JPanel bottom = new JPanel(new GridLayout(0, 1, 2, 2));
            JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            row.add(autoB);
            bottom.add(row);
            bottom.add(new JLabel(" click: hear · dbl-click / ENTER: use"));
            bottom.add(new JLabel(" drag onto a lane: place · 1-9: hotbar"));
            add(bottom, BorderLayout.SOUTH);
        }

        /** The kind of instrument a name suggests (the browser's sections). */
        static String kindOf(String name, int type) {
            String n = name.toLowerCase(Locale.ROOT);
            if (drummy(n)) return "drums";
            if (n.startsWith("noir_")) return "electro-noir";   // tools/music/electro_noir.py (noir_purr is no cat)
            if (n.matches(".*(meow|mew|purr|kitt|cat_).*")) return "cats";
            if (type == CHOIR || n.matches(".*(choir|voice|vox|ooh|aah|sing).*")) return "voices";
            if (n.matches(".*(piano|organ|rhodes|keys|clav|harpsi|celest).*")) return "keys";
            if (n.matches(".*(marimba|vibra|bell|chime|music_box|glock|xylo|kalimba|steel_drum).*")) return "bells and mallets";
            if (n.matches(".*(flute|clarinet|ocarina|reed|sax|oboe|horn|trumpet|brass|didg|whistle|pipe|bassoon|recorder).*")) return "winds";
            if (n.matches("(sg_.*|.*(guitar|gtr).*)") && !n.matches(".*bass.*")) return "guitars";   // sg_: the synth guitars (tools/music/synth_guitar.py)
            if (n.matches(".*(guitar|gtr|bass|fretless|koto|sitar|harp|violin|cello|viola|string|pluck|banjo|uke|lute|shamisen).*")) return "strings";
            if (n.matches(".*(pad|drone|sub|lead|synth|saw|square|wobble).*")) return "synths";
            return "fx and other";
        }
        /** Rebuilds the rows when the project's instruments or the hotbar changed (cheap to call from a timer). */
        void refreshIfChanged() {
            String now = lab.insts.keySet() + "|" + String.join(",", Arrays.stream(lab.hotSlots()).map(String::valueOf).toList()) + "|" + lab.curInst;
            if (!now.equals(sig)) { sig = now; rebuild(); }
        }
        void refresh() { bank = loadBank(); lab.refreshKits(); sig = ""; refreshIfChanged(); }
        /** Every row, by section: the song's instruments (a drum by its head), then the bank's by kind, its kits. */
        LinkedHashMap<String, List<Entry>> sections() {
            LinkedHashMap<String, List<Entry>> out = new LinkedHashMap<>();
            // the project's instruments (a drum by its head)
            ArrayList<Entry> mine = new ArrayList<>();
            for (String nm : lab.insts.keySet()) {
                String h = lab.drumHead(nm);
                if (h != null && !h.equals(nm)) continue;
                int layers = h != null ? drumNames(h, lab.insts.keySet()).size() : 1;
                Clip in = lab.insts.get(nm);
                mine.add(new Entry(null, nm, null, nm, layers > 1 ? (drummy(nm) ? "drum · " + layers : TYPE_NAMES[in.type] + " · " + layers + " layers") : TYPE_NAMES[in.type], false, false));
            }
            out.put("in this song", mine);
            // the bank, by kind
            LinkedHashMap<String, List<String>> kits = bankDrumsByKit(bank, bankKits());
            HashSet<String> drumLayer = new HashSet<>();
            LinkedHashMap<String, ArrayList<Entry>> by = new LinkedHashMap<>();
            for (String sec : SECTIONS) by.put(sec, new ArrayList<>());
            for (var e : kits.entrySet())
                for (String h : e.getValue()) {
                    List<String> ns = drumNames(h, bank.keySet());
                    drumLayer.addAll(ns);
                    by.get("drums").add(new Entry(null, h, null, h, (ns.size() > 1 ? ns.size() + " layers" : TYPE_NAMES[bank.get(h).type]) + (e.getKey().equals("drums") ? "" : " · " + e.getKey()), lab.insts.containsKey(h), true));
                }
            for (Clip b : bank.values()) {
                if (drumLayer.contains(b.name)) continue;
                String h = drumHead(b.name, bank.keySet());
                if (h != null && !h.equals(b.name)) continue;
                int nl = h != null ? drumNames(h, bank.keySet()).size() : 1;
                by.get(kindOf(b.name, b.type)).add(new Entry(null, b.name, null, b.name, TYPE_NAMES[b.type] + (nl > 1 ? " · " + nl + " layers" : ""), lab.insts.containsKey(b.name), true));
            }
            for (var e : kits.entrySet())
                if (!e.getValue().isEmpty())
                    by.get("kits").add(new Entry(null, null, e.getKey(), e.getKey() + (e.getKey().equals("drums") ? "" : " kit"), e.getValue().size() + " drums", false, true));
            for (var e : by.entrySet()) out.put("bank · " + e.getKey(), e.getValue());
            return out;
        }
        void rebuild() {
            Entry keep = list.getSelectedValue();
            String q = filter.getText().trim().toLowerCase(Locale.ROOT);
            model.clear();
            int n = 0, total = 0;
            for (var e : sections().entrySet()) { total += e.getValue().size(); n += section(e.getKey(), e.getValue(), q); }
            countL.setText(q.isEmpty() ? total + " " : n + "/" + total + " ");
            if (keep != null) for (int i = 0; i < model.size(); i++) {
                Entry en = model.get(i);
                if (en.header() == null && Objects.equals(en.name(), keep.name()) && Objects.equals(en.kit(), keep.kit())) { list.setSelectedIndex(i); break; }
            }
        }
        /** Adds a section's rows that match `q` (by name, or by the section's own name), under its header. */
        int section(String title, List<Entry> es, String q) {
            ArrayList<Entry> hit = new ArrayList<>();
            for (Entry e : es)
                if (q.isEmpty() || e.label().toLowerCase(Locale.ROOT).contains(q) || title.contains(q) || e.detail().toLowerCase(Locale.ROOT).contains(q)) hit.add(e);
            if (hit.isEmpty()) return 0;
            model.addElement(new Entry(title, null, null, title, "", false, false));
            for (Entry e : hit) model.addElement(e);
            return hit.size();
        }
        Entry firstPick() {
            for (int i = 0; i < model.size(); i++) if (model.get(i).header() == null) return model.get(i);
            return null;
        }
        JComponent cell(Entry en, boolean sel) {
            JLabel l = new JLabel();
            l.setOpaque(true);
            l.setFont(list.getFont());
            l.setBorder(BorderFactory.createEmptyBorder(1, en.header() != null ? 4 : 12, 1, 4));
            if (en.header() != null) {
                l.setBackground(Color.BLACK);
                l.setForeground(new Color(120, 120, 120));
                l.setText(en.header());
                l.setBorder(BorderFactory.createEmptyBorder(6, 4, 1, 4));
                return l;
            }
            String[] hs = lab.hotSlots();
            int slot = -1;
            for (int k = 0; k < HOT; k++) if (en.name() != null && en.name().equals(hs[k])) slot = k;
            boolean cur = en.name() != null && lab.curInst != null && en.name().equals(lab.swapUnit(lab.curInst));
            String mark = (en.inProject() ? "● " : "") + (slot >= 0 ? "[" + (slot + 1) + "]" : "");
            l.setText("<html>" + esc(en.label()) + " <font color='#808080'>" + esc(en.detail()) + "</font>"
                    + (mark.isEmpty() ? "" : " <font color='#6fd3a8'>" + esc(mark.trim()) + "</font>") + "</html>");
            l.setBackground(sel ? new Color(45, 70, 90) : Color.BLACK);
            l.setForeground(cur ? Color.WHITE : new Color(210, 210, 210));
            if (en.kit() != null) l.setForeground(new Color(255, 215, 120));
            return l;
        }
        static String esc(String s) { return s.replace("&", "&amp;").replace("<", "&lt;"); }

        /** The clips an entry sounds as: the project's patch when it has one, else the bank's (a drum: every layer). */
        List<Clip> sounds(Entry en) {
            if (en.name() == null) return List.of();
            boolean mine = lab.insts.containsKey(en.name());
            Map<String, Clip> src = mine ? lab.insts : bank;
            String h = mine ? lab.drumHead(en.name()) : drumHead(en.name(), bank.keySet());
            List<String> ns = h != null ? drumNames(h, src.keySet()) : List.of(en.name());
            ArrayList<Clip> out = new ArrayList<>();
            for (String n : ns) if (src.get(n) != null) out.add(src.get(n));
            return out;
        }
        void hear(Entry en) {
            if (en.kit() != null) return;
            if (lab.insts.containsKey(en.name())) { lab.auditionInst(en.name()); return; }
            ArrayList<Clip> cs = new ArrayList<>();
            for (Clip b : sounds(en)) {
                Clip c = lab.twin(b);
                c.dur = b.dur > 0 ? Math.min(b.dur, 2.5) : 0.8;
                cs.add(c);
            }
            if (cs.isEmpty()) return;
            boolean was = lab.auditionOn;
            lab.auditionOn = true;
            if (cs.size() > 1 || lab.playing) lab.auditionHit(cs); else lab.audition(cs.get(0));
            lab.auditionOn = was;
        }
        /** Makes the entry the current instrument (from the bank into the project first; a kit: the whole kit and the
         *  pads). False when nothing came of it. */
        boolean add(Entry en) {
            if (lab.benchOn) { lab.toast("instruments go on the timeline — H switches back"); return false; }
            if (en.kit() != null) { lab.kitFromBank(en.kit()); refresh(); return true; }
            if (en.name() == null) return false;
            if (lab.insts.containsKey(en.name())) {
                lab.curInst = en.name();
                lab.toast(en.name() + " — double-click a track to place it" + slotHint(en.name()));
            } else {
                List<Clip> cs = sounds(en);
                if (cs.isEmpty()) return false;
                lab.addFromBank(cs, en.name());
                if (!lab.insts.containsKey(en.name())) return false;   // cancelled
            }
            rebuild();
            lab.repaint();
            return true;
        }
        String slotHint(String n) {
            String[] hs = lab.hotSlots();
            for (int k = 0; k < HOT; k++) if (n.equals(hs[k])) return ", or " + (k + 1) + " at the playhead";
            return "";
        }
        void pin(Entry en, int slot) {
            if (en.kit() != null || en.name() == null) return;
            if (!lab.insts.containsKey(en.name()) && !add(en)) return;
            lab.pinHot(slot, en.name());
            rebuild();
            lab.repaint();
        }
        /** The song's instrument (with a drum's layers) against the bank: 0 the bank lacks it, 1 the bank holds the
         *  same patch, 2 the bank's differs. */
        int bankState(String unit) {
            List<String> ns = unitLayers(unit);
            boolean any = false, same = true;
            for (String n : ns) {
                Clip b = bank.get(n), in = lab.insts.get(n);
                if (b == null) { same = false; continue; }
                any = true;
                if (in == null || !instLine(in).equals(instLine(b))) same = false;
            }
            return !any ? 0 : same ? 1 : 2;
        }
        /** An instrument of the song and, for a drum, its layers. */
        List<String> unitLayers(String unit) {
            String h = lab.drumHead(unit);
            return h != null ? drumNames(h, lab.insts.keySet()) : List.of(unit);
        }
        void saveToBank(String unit) {
            ArrayList<Clip> cs = new ArrayList<>();
            for (String n : unitLayers(unit)) if (lab.insts.get(n) != null) cs.add(lab.insts.get(n));
            try {
                int rep = bankWrite(cs);
                List<String> ls = unitLayers(unit);
                if (ls.size() > 1 && lab.projLayerLine(unit) != null) bankLayersWrite(unit, ls.subList(1, ls.size()));
                lab.toast((rep > 0 ? "updated " : "saved ") + unit + (cs.size() > 1 ? " (" + cs.size() + " layers)" : "") + " in the bank, under " + kindOf(unit, cs.get(0).type));
            } catch (IOException e) { lab.toast("bank save failed: " + e); }
            refresh();
        }
        /** Deletes an instrument (a drum with its layers; a kit with its drums) from the bank file, after asking. Songs
         *  that use it keep their own copy. */
        void deleteFromBank(Entry en) {
            LinkedHashSet<String> names = new LinkedHashSet<>();
            String what;
            if (en.kit() != null) {
                for (String h : bankDrumsByKit(bank, bankKits()).getOrDefault(en.kit(), List.of())) names.addAll(drumNames(h, bank.keySet()));
                what = "the " + en.label() + " and its " + names.size() + " instruments";
            } else {
                String h = drumHead(en.name(), bank.keySet());
                names.addAll(h != null ? drumNames(h, bank.keySet()) : List.of(en.name()));
                what = en.name() + (names.size() > 1 ? " and its " + (names.size() - 1) + " layer" + (names.size() == 2 ? "" : "s") : "");
            }
            if (!GraphicsEnvironment.isHeadless() && JOptionPane.showConfirmDialog(this, "Delete " + what + " from " + INST_BANK.getFileName() + "?\n"
                    + "Songs that use " + (names.size() > 1 || en.kit() != null ? "them" : "it") + " keep their own copy. This can't be undone with ctrl+Z.",
                    "Delete from the bank", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
            try {
                bankDelete(names, en.kit());
                lab.toast("deleted " + what + " from the bank");
            } catch (IOException e) { lab.toast("bank delete failed: " + e); }
            refresh();
            lab.refreshKits();
        }
        void menu(Entry en, int x, int y) {
            JPopupMenu m = new JPopupMenu();
            if (en.kit() != null) {
                m.add(item("add the whole kit (and fill the pads)", () -> add(en)));
                m.addSeparator();
                m.add(item("delete the kit from the bank…", () -> deleteFromBank(en)));
                pop(m, list, x, y);
                return;
            }
            boolean mine = lab.insts.containsKey(en.name());
            m.add(item("hear it  (SPACE)", () -> hear(en)));
            m.add(item(mine ? "make it the current instrument  (ENTER)" : "add to this song  (ENTER)", () -> add(en)));
            JMenu pm = new SubMenu("pin to the hotbar");
            String[] hs = lab.hotSlots();
            for (int k = 0; k < HOT; k++) { final int slot = k; pm.add(item("slot " + (k + 1) + (hs[k] != null ? " (now " + hs[k] + ")" : "") + "  (" + (k + 1) + ")", () -> pin(en, slot))); }
            m.add(pm);
            if (!en.fromBank()) {   // a row of the song's own: the song's copy
                m.addSeparator();
                m.add(item("rename…", () -> { lab.renameInstrument(en.name()); rebuild(); }));
                int st = bankState(en.name());
                if (st == 0) m.add(item("save to the bank", () -> saveToBank(en.name())));
                else if (st == 2) m.add(item("update the bank's copy (this song's has changed)", () -> saveToBank(en.name())));
                m.add(item("remove from this song (its notes keep their sound)", () -> { lab.deleteInstrument(en.name()); rebuild(); }));
            } else {
                m.addSeparator();
                m.add(item("delete from the bank…", () -> deleteFromBank(en)));
            }
            pop(m, list, x, y);
        }
    }

    /** The forge window: a read-only mirror of the mod's sounds folder on the
     *  left, the selected sound's analysis in the middle, the promotion form
     *  on the right. Everything it does goes through forge() and is staged in
     *  forge/<name>/. */
    static class Forge extends JPanel {
        final SfxLab lab;
        JFrame frame;
        final DefaultListModel<String> model = new DefaultListModel<>();
        final List<String> all = new ArrayList<>();
        final JList<String> list = new JList<>(model);
        final JTextField filter = new JTextField(), rootF, keysF, nsF, epF, ppF;
        final JLabel folderL = new JLabel();
        final JComboBox<String> regBox = new JComboBox<>(new String[]{"nearest octave", "root (C2)", "+1 oct (C3)", "+2 oct (C4)", "+3 oct (C5)"});
        final JCheckBox oggB = new JCheckBox("ogg", true), monoB = new JCheckBox("mono", true);
        final JSpinner keySpin = new JSpinner(new SpinnerNumberModel(7, -24, 36, 1));
        final JTextArea log = new JTextArea(8, 30);
        final JButton runB = new JButton("Run promotion"), openB = new JButton("open in workbench"), tlB = new JButton("promote current timeline…");
        BadgeCache badges;
        final java.util.concurrent.ExecutorService bg = java.util.concurrent.Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "forge-bg"); t.setDaemon(true); return t; });
        String selected;            // rel path in the mirror
        Partials selPa; BufferedImage selImg; double selDur;
        javax.sound.sampled.Clip player;
        final JPanel card = new JPanel() {
            @Override protected void paintComponent(Graphics g0) {
                super.paintComponent(g0);
                Graphics2D g = (Graphics2D) g0;
                g.setColor(Color.BLACK); g.fillRect(0, 0, getWidth(), getHeight());
                g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
                if (selected == null) { g.setColor(Color.GRAY); g.drawString("select a sound on the left, or promote the current timeline", 14, 24); return; }
                g.setColor(new Color(245, 235, 215));
                g.drawString(selected, 14, 24);
                g.setColor(Color.GRAY);
                if (selPa == null) g.drawString("analysing…", 14, 44);
                else {
                    double f0 = selPa.f0;
                    g.drawString(String.format(Locale.ROOT, "%.2f s   %d partials   %.0f%% sines   fundamental %s%s", selDur, selPa.nTracks, 100 * selPa.share,
                            f0 > 0 ? String.format(Locale.ROOT, "~%.1f Hz = %s", f0, noteName(f0)) : "none",
                            f0 > 0 && selPa.share < 0.2 ? " (faint)" : ""), 14, 44);
                    double tune = tuneFor(selPa.f0);
                    if (f0 > 0) g.drawString(String.format(Locale.ROOT, "promotion tunes it %+.2f st -> %s, then bakes %d keys", tune, noteName(f0 * Math.pow(2, tune / 12)), keys().length), 14, 62);
                }
                if (selImg != null) {
                    int w = getWidth() - 28, h = Math.max(60, getHeight() - 90);
                    g.drawImage(selImg, 14, 76, w, h, null);
                    g.setColor(new Color(255, 255, 255, 90));
                    g.drawString("0–6 kHz, cyan = tracked partials", 18, 76 + h - 6);
                }
            }
        };

        Forge(SfxLab lab) {
            this.lab = lab;
            badges = new BadgeCache(lab.mirrorRoot());
            setLayout(new BorderLayout(6, 6));
            setBackground(Color.BLACK);
            // left: mirror
            JPanel left = new JPanel(new BorderLayout(4, 4));
            JPanel top = new JPanel(new BorderLayout(4, 4));
            JButton folderB = new JButton("folder…");
            folderB.addActionListener(e -> pickFolder());
            top.add(folderL, BorderLayout.CENTER); top.add(folderB, BorderLayout.EAST);
            top.add(filter, BorderLayout.SOUTH);
            left.add(top, BorderLayout.NORTH);
            list.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            list.setCellRenderer((jl, v, i, sel, foc) -> badgeCell(v, badges.map.get(v), list.getFont(), sel));
            list.setBackground(Color.BLACK);
            list.addListSelectionListener(e -> { if (!e.getValueIsAdjusting()) select(list.getSelectedValue()); });
            left.add(new JScrollPane(list), BorderLayout.CENTER);
            left.add(tlB, BorderLayout.SOUTH);
            left.setPreferredSize(new Dimension(360, 100));
            filter.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                public void insertUpdate(javax.swing.event.DocumentEvent e) { refilter(); }
                public void removeUpdate(javax.swing.event.DocumentEvent e) { refilter(); }
                public void changedUpdate(javax.swing.event.DocumentEvent e) { refilter(); }
            });
            add(left, BorderLayout.WEST);
            // middle: card + preview buttons
            JPanel mid = new JPanel(new BorderLayout(4, 4));
            mid.add(card, BorderLayout.CENTER);
            JPanel play = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
            for (String[] b : new String[][]{{"play original", "orig"}, {"sines", "sines"}, {"residual", "resid"}, {"stop", "stop"}}) {
                JButton jb = new JButton(b[0]);
                jb.addActionListener(e -> preview(b[1]));
                play.add(jb);
            }
            JButton atKey = new JButton("at key");
            atKey.addActionListener(e -> preview("key"));
            play.add(atKey); play.add(keySpin); play.add(new JLabel("st"));
            openB.addActionListener(e -> openInWorkbench());
            mid.add(play, BorderLayout.SOUTH);
            add(mid, BorderLayout.CENTER);
            // right: form + log
            JPanel form = new JPanel(new GridBagLayout());
            GridBagConstraints gc = new GridBagConstraints();
            gc.insets = new Insets(2, 4, 2, 4); gc.anchor = GridBagConstraints.WEST; gc.fill = GridBagConstraints.HORIZONTAL;
            rootF = new JTextField(noteName(lab.rootHz).split(" ")[0], 8);
            keysF = new JTextField(Arrays.toString(FORGE_KEYS).replaceAll("[\\[\\] ]", ""), 22);
            nsF = new JTextField("bubbys_world", 12); epF = new JTextField("spell_", 8); ppF = new JTextField("spells/", 8);
            int row = 0;
            for (Object[] r : new Object[][]{{"root", rootF}, {"register", regBox}, {"keys (st above root)", keysF},
                                             {"namespace", nsF}, {"event prefix", epF}, {"path prefix", ppF}}) {
                gc.gridx = 0; gc.gridy = row; gc.weightx = 0; form.add(new JLabel((String) r[0]), gc);
                gc.gridx = 1; gc.weightx = 1; form.add((Component) r[1], gc);
                row++;
            }
            JPanel fmt = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0)); fmt.add(oggB); fmt.add(monoB);
            gc.gridx = 0; gc.gridy = row; form.add(new JLabel("format"), gc); gc.gridx = 1; form.add(fmt, gc); row++;
            gc.gridx = 0; gc.gridy = row; gc.gridwidth = 2; form.add(runB, gc); row++;
            gc.gridx = 0; gc.gridy = row; gc.gridwidth = 2; form.add(openB, gc); row++;
            runB.addActionListener(e -> run());
            JPanel right = new JPanel(new BorderLayout(4, 4));
            right.add(form, BorderLayout.NORTH);
            log.setEditable(false); log.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
            log.setBackground(Color.BLACK); log.setForeground(new Color(180, 180, 180));
            right.add(new JScrollPane(log), BorderLayout.CENTER);
            right.setPreferredSize(new Dimension(400, 100));
            add(right, BorderLayout.EAST);
            tlB.addActionListener(e -> promoteTimeline());
            rootF.addActionListener(e -> card.repaint());
            regBox.addActionListener(e -> card.repaint());
            rescan();
        }

        void open() {
            if (frame == null) {
                frame = new JFrame("SfxLab forge — promote sounds for the mod");
                frame.setDefaultCloseOperation(JFrame.HIDE_ON_CLOSE);
                frame.add(this);
                frame.setSize(1400, 720);
                frame.setLocationRelativeTo(lab);
            }
            frame.setVisible(true);
            frame.toFront();
        }
        void logLine(String s) { SwingUtilities.invokeLater(() -> { log.append(s + "\n"); log.setCaretPosition(log.getDocument().getLength()); }); }
        double rootHz() { double r = parseNote(rootF.getText()); return Double.isNaN(r) || r <= 0 ? lab.rootHz : r; }
        Integer register() { int i = regBox.getSelectedIndex(); return i == 0 ? null : i - 1; }
        double tuneFor(double f0) {
            if (f0 <= 0) return 0;
            double root = rootHz();
            Integer reg = register();
            double target = reg == null ? root * Math.pow(2, Math.round(Math.log(f0 / root) / Math.log(2))) : root * Math.pow(2, reg);
            return 12 * Math.log(target / f0) / Math.log(2);
        }
        int[] keys() {
            try { return Arrays.stream(keysF.getText().split("[,\\s]+")).filter(x -> !x.isEmpty()).mapToInt(x -> Integer.parseInt(x.trim())).toArray(); }
            catch (NumberFormatException e) { logLine("bad key list, using the default pentatonic set"); return FORGE_KEYS; }
        }

        void pickFolder() {
            JFileChooser fc = new JFileChooser(lab.mirrorRoot().toFile());
            fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) { lab.forgeMirror = fc.getSelectedFile().toString(); lab.saveCfg(); rescan(); }
        }
        void rescan() {
            all.clear();
            if (lab.forgeMirror.isBlank()) {
                badges = new BadgeCache(FORGE_DIR);
                folderL.setText("(no folder yet)");
                folderL.setToolTipText("folder… picks the mod's sounds directory; remembered in lab.cfg as forge_mirror");
                logLine("no mirror folder set — folder… to pick the mod's sounds directory");
                refilter();
                return;
            }
            Path root = lab.mirrorRoot();
            badges = new BadgeCache(root);
            folderL.setText(root.getFileName() == null ? root.toString() : ".../" + root.getParent().getFileName() + "/" + root.getFileName());
            folderL.setToolTipText(root.toString());
            if (Files.isDirectory(root)) {
                try (var st = Files.walk(root)) {
                    st.filter(Files::isRegularFile).map(f -> root.relativize(f).toString().replace('\\', '/'))
                      .filter(f -> f.matches("(?i).*\\.(wav|ogg|mp3|flac|aiff?|m4a)$"))
                      .sorted(Comparator.comparing((String f) -> f.startsWith("_")).thenComparing(f -> f)).forEach(all::add);   // _originals & co. last
                } catch (IOException e) { logLine("scan failed: " + e); }
            } else logLine("mirror folder not found: " + root + "  (folder… to pick one)");
            refilter();
            badges.scan(new ArrayList<>(all), list::repaint);
        }
        void refilter() {
            String q = filter.getText().trim().toLowerCase(Locale.ROOT);
            model.clear();
            for (String f : all) if (q.isEmpty() || f.toLowerCase(Locale.ROOT).contains(q)) model.addElement(f);
        }
        void select(String rel) {
            selected = rel; selPa = null; selImg = null;
            card.repaint();
            if (rel == null) return;
            Path f = lab.mirrorRoot().resolve(rel);
            bg.submit(() -> {
                try {
                    Partials pa = partials(f.toString(), 14, 46, true);
                    BufferedImage img = spectrogram(f.toString(), pa, 900, 300);
                    SwingUtilities.invokeLater(() -> { if (rel.equals(selected)) { selPa = pa; selImg = img; selDur = pa.res[0].length / (double) SR; card.repaint(); } });
                } catch (Exception e) { logLine("analysis failed: " + e); }
            });
        }

        void stopPlayer() { if (player != null) { try { player.stop(); player.close(); } catch (Exception ignored) {} player = null; } }
        void playFile(Path wav) throws Exception { player = playWav(wav, player); }
        /** Renders the selected sound's model (or the file itself) to a temp wav and plays it. */
        void preview(String what) {
            if (what.equals("stop")) { stopPlayer(); return; }
            if (selected == null || (selPa == null && !what.equals("orig"))) return;
            Path f = lab.mirrorRoot().resolve(selected);
            bg.submit(() -> {
                try {
                    if (what.equals("orig")) { playFile(decodedPath(f)); return; }
                    double tune = tuneFor(selPa.f0), key = what.equals("key") ? ((Number) keySpin.getValue()).doubleValue() : 0;
                    Clip c = forgeClip("preview", f.toString(), selDur, tune, what.equals("resid") ? 0 : 1, what.equals("sines") ? 0 : 1);
                    double[] tv = new double[TRACKS]; Arrays.fill(tv, 1.0);
                    Path tmp = Files.createTempFile("forge-preview-", ".wav");
                    tmp.toFile().deleteOnExit();
                    renderFile(List.of(c), tv, new boolean[TRACKS], tmp, false, false, false, true, key);
                    playFile(tmp);
                    logLine(String.format(Locale.ROOT, "preview %s%s", what, what.equals("key") ? String.format(Locale.ROOT, " %+.0f st (%s)", key, noteName(rootHz() * Math.pow(2, key / 12))) : ""));
                } catch (Exception e) { logLine("preview failed: " + e); }
            });
        }

        void run() {
            if (selected == null) { logLine("select a sound first"); return; }
            Path f = lab.mirrorRoot().resolve(selected);
            runOn(f, forgeName(f.getFileName().toString()));
        }
        void runOn(Path src, String name) {
            runB.setEnabled(false);
            double root = rootHz(); Integer reg = register(); int[] keys = keys();
            boolean ogg = oggB.isSelected(), mono = monoB.isSelected();
            String ns = nsF.getText().trim(), ep = epF.getText().trim(), pp = ppF.getText().trim();
            logLine("== promoting " + src.getFileName() + " as \"" + name + "\" (root " + noteName(root) + ")");
            bg.submit(() -> {
                try { forge(src, name, root, reg, keys, ogg, mono, ns, ep, pp, this::logLine); }
                catch (Exception e) { logLine("FAILED: " + e); }
                finally { SwingUtilities.invokeLater(() -> runB.setEnabled(true)); }
            });
        }
        /** Renders what is on the workbench right now and promotes that. */
        void promoteTimeline() {
            String def = lab.lastStampName != null ? forgeName(lab.lastStampName) : "";
            String name = (String) JOptionPane.showInputDialog(this, "Promote the current timeline as (folder name under forge/):",
                    "Promote timeline", JOptionPane.PLAIN_MESSAGE, null, null, def);
            if (name == null || name.trim().isEmpty()) return;
            try {
                Files.createDirectories(FORGE_DIR);
                Path tmp = FORGE_DIR.resolve(forgeName(name) + ".timeline.sfx");
                Files.writeString(tmp, lab.projectText());
                runOn(tmp, forgeName(name));
            } catch (IOException e) { logLine("couldn't stage the timeline: " + e); }
        }
        void openInWorkbench() {
            if (selected == null) return;
            Path f = lab.mirrorRoot().resolve(selected);
            double tune = selPa != null ? tuneFor(selPa.f0) : 0;
            lab.importAsPartials(f, forgeName(f.getFileName().toString()), tune);
            Window w = SwingUtilities.getWindowAncestor(lab);
            if (w != null) w.toFront();
            lab.requestFocusInWindow();
        }
    }


    // ---- palette: presets built from the primitives above. The old gestures
    // live here now — as starting points, not hardcoded behavior.
    record Pal(String label, int type, double dur, int[] pi, double[] pv) {}
    static final Pal[] PALETTE = {
        new Pal("cloud",   CLOUD,   4.0, new int[]{P_PITCH}, new double[]{-12}),
        new Pal("tones",   TONE,    2.0, new int[]{P_PITCH}, new double[]{12}),
        new Pal("sub",     TONE,    2.0, new int[]{P_PITCH, NCOMMON, NCOMMON + 1}, new double[]{-12, 0, 2}),
        new Pal("noise",   NOISE,   1.5, new int[]{P_LEVEL, P_CUT}, new double[]{0.5, 0.7}),
        new Pal("riser",   TONE,    1.8, new int[]{P_ATT, P_REL, P_PSWP, NCOMMON + 1, NCOMMON + 2},
                                         new double[]{1.4, 0.3, 36, 1, 0.6}),
        new Pal("downer",  TONE,    1.4, new int[]{P_REL, P_PITCH, P_PSWP, NCOMMON, NCOMMON + 1, tailIdx(TONE, 5)},
                                         new double[]{0.8, 32, -30, -12, 1.3, 0.3}),
        new Pal("zap",     TONE,    0.3, new int[]{P_LEVEL, P_ATT, P_REL, P_PITCH, P_PSWP, NCOMMON + 1, tailIdx(TONE, 5)},
                                         new double[]{0.9, 0.005, 0.25, 52, -54, 0.25, 0.5}),
        new Pal("woosh",   NOISE,   1.2, new int[]{P_LEVEL, P_ATT, P_REL, P_CUT, P_CSWP, P_RES, P_MODE, P_PAN, P_PANSWP},
                                         new double[]{0.7, 0.45, 0.5, 0.28, 0.5, 0.6, 1, -0.7, 1.4}),
        new Pal("sparkle", SPARKLE, 1.6, new int[]{P_PITCH, P_REL}, new double[]{39, 0.5}),
        new Pal("pluck",   PLUCK,   1.2, new int[]{P_PITCH, P_REL}, new double[]{-5, 0.15}),
        new Pal("arc",     ARC,     1.5, new int[]{P_LEVEL, P_PITCH, P_REL}, new double[]{0.5, 15, 0.2}),
        new Pal("osc",     OSC,     1.2, new int[]{P_LEVEL, P_PITCH, P_REL, P_CUT}, new double[]{0.5, 0, 0.1, 0.7}),
    };

    Clip fromPal(Pal pal, int track, double start) {
        Clip c = new Clip(pal.label(), pal.type(), track, start, pal.dur(), uiRng.nextLong());
        for (int k = 0; k < pal.pi().length; k++) c.p[pal.pi()[k]] = pal.pv()[k];
        return c;
    }



    // ---- sample store: files from samples/, decoded once to
    // stereo floats at engine rate. A failed load caches as silence.
    static final Path SAMPLE_DIR = DIR.resolve("samples");
    static final java.util.concurrent.ConcurrentHashMap<String, Path> SAMPLE_PATHS = new java.util.concurrent.ConcurrentHashMap<>();

    /** samples/<name> — or, when that file has since been sorted into another
     *  subfolder, the first file under samples/ with the same basename, so old
     *  projects keep resolving after the library is reorganised. */
    static Path samplePath(String name) {
        Path p = SAMPLE_DIR.resolve(name);
        if (Files.exists(p)) return p;
        return SAMPLE_PATHS.computeIfAbsent(name, nm -> {
            String base = Paths.get(nm).getFileName().toString();
            try (var st = Files.walk(SAMPLE_DIR, FileVisitOption.FOLLOW_LINKS)) {   // samples/ may itself be a link (the test workspace)
                Optional<Path> hit = st.filter(f -> Files.isRegularFile(f) && f.getFileName().toString().equals(base)
                                                 && !SAMPLE_DIR.relativize(f).toString().startsWith(".decoded")).sorted().findFirst();
                if (hit.isPresent()) {
                    System.err.println("sample " + nm + " not found; using " + SAMPLE_DIR.relativize(hit.get()));
                    return hit.get();
                }
            } catch (IOException e) { /* no samples/ at all: fall through to the plain path */ }
            return p;
        });
    }

    /** The GUI's sample loader (installed into sfxlab.runtime.Samples): samples/<name>, decoded by javax.sound
     *  (ffmpeg first for anything but PCM), linearly resampled to the engine rate. */
    static float[][] decodeSample(String nm) throws Exception {
        AudioInputStream in = AudioSystem.getAudioInputStream(decodedPath(samplePath(nm)).toFile());
        AudioFormat f = in.getFormat();
        AudioFormat target = new AudioFormat(f.getSampleRate(), 16, 2, true, false);
        byte[] data = AudioSystem.getAudioInputStream(target, in).readAllBytes();
        int frames = data.length / 4;
        double ratio = f.getSampleRate() / (double) SR;
        int outN = Math.max(1, (int) (frames / ratio));
        float[][] out = new float[2][outN];
        for (int i = 0; i < outN; i++) {
            double sp = i * ratio;
            int j = Math.min(frames - 1, (int) sp);
            int j2 = Math.min(frames - 1, j + 1);
            double fr = sp - (int) sp;
            for (int ch = 0; ch < 2; ch++) {
                double a = ((short) ((data[j * 4 + ch * 2] & 0xff) | (data[j * 4 + ch * 2 + 1] << 8))) / 32768.0;
                double b = ((short) ((data[j2 * 4 + ch * 2] & 0xff) | (data[j2 * 4 + ch * 2 + 1] << 8))) / 32768.0;
                out[ch][i] = (float) (a * (1 - fr) + b * fr);
            }
        }
        return out;
    }
    static {
        Samples.loader = SfxLab::decodeSample;
        Partials.source = SfxLab::analyzeCached;
    }

    static boolean isPcmName(String nm) {
        String l = nm.toLowerCase(Locale.ROOT);
        return l.endsWith(".wav") || l.endsWith(".aif") || l.endsWith(".aiff") || l.endsWith(".au");
    }
    /** Anything javax.sound can't read (mp3, ogg, a video's audio track…) is
     *  decoded by ffmpeg into samples/.decoded/, one wav per source file: named by its folder as well as its name
     *  (two folders may hold a file of the same name), and decoded again whenever the source is newer than the
     *  copy. (Until 2026-10-01 the copy was named by the file name alone and never refreshed: a recording replaced
     *  under its old name went on playing as the old one.) */
    static Path decodedPath(Path f) throws IOException, InterruptedException {
        if (isPcmName(f.getFileName().toString())) return f;
        Path abs = f.toAbsolutePath();
        String tag = abs.getParent() == null ? ""
                   : abs.startsWith(SAMPLE_DIR) ? SAMPLE_DIR.relativize(abs.getParent()).toString().replaceAll("[^A-Za-z0-9_.-]+", "__") + "__"
                   : Integer.toHexString(abs.getParent().toString().hashCode()) + "-";   // outside samples/
        Path out = SAMPLE_DIR.resolve(".decoded").resolve(tag + f.getFileName() + ".wav");
        if (!Files.exists(out) || Files.getLastModifiedTime(out).compareTo(Files.getLastModifiedTime(f)) < 0) {
            Files.createDirectories(out.getParent());
            run("ffmpeg", "-v", "error", "-y", "-i", f.toString(), "-vn", "-ac", "2", "-ar", String.valueOf(SR),
                "-c:a", "pcm_s16le", out.toString());
        }
        return out;
    }

    // ---- ffmpeg/ffprobe: the lab shells out for anything beyond PCM wav
    static Boolean ffmpegOk;
    static boolean haveFfmpeg() {
        if (ffmpegOk == null) { try { run("ffmpeg", "-version"); ffmpegOk = true; } catch (Exception e) { ffmpegOk = false; } }
        return ffmpegOk;
    }
    static String run(String... cmd) throws IOException, InterruptedException {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes());
        int rc = p.waitFor();
        if (rc != 0) throw new IOException(cmd[0] + " failed (" + rc + "): " + out.trim());
        return out;
    }

    /** Peak envelope per PBIN samples (both channels), for drawing clip waveforms. */
    static final int PBIN = 128;
    static final java.util.concurrent.ConcurrentHashMap<String, float[]> PEAKS = new java.util.concurrent.ConcurrentHashMap<>();
    static float[] peaks(String name) {
        return PEAKS.computeIfAbsent(name, nm -> {
            float[][] s = sample(nm);
            float[] pk = new float[(s[0].length + PBIN - 1) / PBIN];
            for (int i = 0; i < s[0].length; i++) {
                float a = Math.max(Math.abs(s[0][i]), Math.abs(s[1][i]));
                if (a > pk[i / PBIN]) pk[i / PBIN] = a;
            }
            return pk;
        });
    }

    // Analyses are kept on disk (forge/.parts/, git-ignored), keyed by file, thresholds, size and mtime:
    // a 20 s recording takes ~2 s to analyse and ~7 MB to store, and a palette has half a dozen of them.
    static final Path PARTS_DIR = DIR.resolve("forge").resolve(".parts");
    static Path partsCachePath(String file, double fl, double ml) {
        try {
            Path f = samplePath(file);
            // "|2": analyses made before the decoded copies were kept fresh (see decodedPath) may be of the wrong audio
            String key = file + "|" + Math.round(fl) + "|" + Math.round(ml) + "|" + Files.size(f) + "|" + Files.getLastModifiedTime(f).toMillis() + "|2";
            String base = f.getFileName().toString().replaceAll("[^A-Za-z0-9_.-]", "_");
            return PARTS_DIR.resolve(String.format("%08x-%s.parts", key.hashCode(), base));
        } catch (Exception e) { return null; }
    }
    static Partials analyzeCached(String file, double fl, double ml) {
        Path cp = partsCachePath(file, fl, ml);
        if (cp != null && Files.exists(cp)) { try { return loadPartials(cp); } catch (Exception e) { System.err.println("partials cache read failed: " + e); } }
        Partials pa = analyzePartials(file, fl, ml);
        if (cp != null) { try { savePartials(cp, pa); } catch (Exception e) { System.err.println("partials cache write failed: " + e); } }
        return pa;
    }
    static void savePartials(Path cp, Partials pa) throws IOException {
        Files.createDirectories(cp.getParent());
        Path tmp = cp.resolveSibling(cp.getFileName() + ".tmp");
        try (DataOutputStream o = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(tmp), 1 << 16))) { Partials.write(o, pa); }
        Files.move(tmp, cp, StandardCopyOption.REPLACE_EXISTING);
    }
    static Partials loadPartials(Path cp) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(cp), 1 << 16))) { return Partials.read(in); }
    }

    // ---- FORGE: promotes a finished sound (a recording, or a workbench project
    // rendered first) into a root-tuned, keyed package for the mod, staged in
    // forge/<name>/ and never touching the source. Output:
    //   <name>_residual.ogg, <name>_sines.ogg   the two halves of the model
    //   <name>_k00.ogg …                        one per key (semitones above the root; kn05 = -5)
    //   <name>.partials.json                    the partial tracks + tuning, for a runtime resynth
    //   <name>.sounds.json                      a sounds.json fragment, ready to paste
    //   <name>.png                              spectrogram with the tracked partials
    static final Path FORGE_DIR = DIR.resolve("forge");
    static final int[] FORGE_KEYS = {0, 2, 4, 7, 9, 12, 14, 16, 19, 21, 24, 26, 28, 31, 33};   // major pentatonic, 3 octaves
    static String forgeName(String s) {
        String n = s.replaceFirst("\\.[^.]+$", "").toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_");
        return n.isEmpty() ? "sound" : n;
    }
    static String keyTag(int k) { return (k < 0 ? "kn" : "k") + String.format(Locale.ROOT, "%02d", Math.abs(k)); }
    record ForgeOut(Path dir, double f0, double share, double tune, int nTracks, double dur, List<String> files) {}

    /** The whole promotion. register: null = nearest octave of the root, else octaves above the root. */
    static ForgeOut forge(Path src, String name, double rootHz, Integer register, int[] keys, boolean ogg, boolean mono,
                          String ns, String eventPrefix, String pathPrefix, java.util.function.Consumer<String> log) throws Exception {
        Path dir = FORGE_DIR.resolve(name);
        Files.createDirectories(dir);
        Path audio = src.toAbsolutePath();
        if (src.toString().toLowerCase(Locale.ROOT).endsWith(".sfx")) {
            audio = dir.resolve(name + "_source.wav");
            double[] tv = new double[TRACKS]; Arrays.fill(tv, 1.0);
            boolean[] mu = new boolean[TRACKS];
            List<Clip> cs = parseProject(src, new boolean[1], tv, mu);
            renderFile(cs, tv, mu, audio, false, false, false, true, 0);
            log.accept("rendered project " + src.getFileName() + " -> " + audio.getFileName());
        }
        String af = audio.toString();
        Partials pa = partials(af, 14, 46, true);
        double dur = pa.res[0].length / (double) SR;
        log.accept(String.format(Locale.ROOT, "analysed: %d partials, %.0f%% sines, %.2f s", pa.nTracks, 100 * pa.share, dur));
        double tune = 0;
        if (pa.f0 > 0) {
            double target = register == null ? rootHz * Math.pow(2, Math.round(Math.log(pa.f0 / rootHz) / Math.log(2)))
                                             : rootHz * Math.pow(2, register);
            tune = Math.max(COMMON[P_PITCH].min(), Math.min(COMMON[P_PITCH].max(), 12 * Math.log(target / pa.f0) / Math.log(2)));
            log.accept(String.format(Locale.ROOT, "fundamental ~%.1f Hz (%s) -> %s: tune %+.2f st%s", pa.f0, noteName(pa.f0),
                    noteName(pa.f0 * Math.pow(2, tune / 12)), tune,
                    pa.share < 0.2 ? "   (faint pitch: " + Math.round(100 * pa.share) + "% sines)" : ""));
        } else log.accept("no partials found: the keyed files carry only the residual");
        String ext = ogg ? ".ogg" : ".wav";
        double[] tv = new double[TRACKS]; Arrays.fill(tv, 1.0);
        boolean[] mu = new boolean[TRACKS];
        List<String> files = new ArrayList<>();
        Map<String, String> keyFiles = new LinkedHashMap<>();
        for (String part : new String[]{"residual", "sines"}) {
            Clip c = forgeClip(name, af, dur, tune, part.equals("sines") ? 1 : 0, part.equals("residual") ? 1 : 0);
            String fn = name + "_" + part + ext;
            renderFile(List.of(c), tv, mu, dir.resolve(fn), ogg, mono, false, true, 0);
            files.add(fn);
        }
        for (int k : keys) {
            String fn = name + "_" + keyTag(k) + ext;
            renderFile(List.of(forgeClip(name, af, dur, tune, 1, 1)), tv, mu, dir.resolve(fn), ogg, mono, false, true, k);
            files.add(fn); keyFiles.put(keyTag(k), fn);
            log.accept("  " + fn + "   " + noteName(rootHz * Math.pow(2, k / 12.0)));
        }
        writeModel(dir.resolve(name + ".partials.json"), name, af, pa, rootHz, tune, dur, keyFiles, files.get(0), files.get(1));
        files.add(name + ".partials.json");
        writeSoundsFragment(dir.resolve(name + ".sounds.json"), ns, eventPrefix, pathPrefix, name, keyFiles);
        files.add(name + ".sounds.json");
        ImageIO.write(spectrogram(af, pa, 900, 300), "png", dir.resolve(name + ".png").toFile());
        files.add(name + ".png");
        log.accept("done -> " + dir);
        return new ForgeOut(dir, pa.f0, pa.share, tune, pa.nTracks, dur, files);
    }
    /** A unity-gain partials clip over the whole recording, pitch-keyed only. */
    static Clip forgeClip(String name, String file, double dur, double tune, double sines, double resid) {
        Clip c = new Clip(name, PARTIALS, 0, 0, dur + 0.05, 7);
        c.file = file; c.keyed = KEY_PITCH;
        c.p[P_LEVEL] = 1; c.p[P_ATT] = 0.001; c.p[P_REL] = 0.001;
        c.p[P_PITCH] = tune; c.p[NCOMMON + PA_SINES] = sines; c.p[NCOMMON + PA_RESID] = resid;
        return c;
    }
    static void writeModel(Path out, String name, String source, Partials pa, double rootHz, double tune, double dur,
                           Map<String, String> keyFiles, String resFile, String sinFile) throws IOException {
        StringBuilder sb = new StringBuilder("{\n  \"format\": \"sfxlab-partials-1\",\n");
        sb.append(String.format(Locale.ROOT, "  \"name\": \"%s\",\n  \"source\": \"%s\",\n", name, source.replace("\\", "/")));
        sb.append(String.format(Locale.ROOT, "  \"sampleRate\": %d,\n  \"window\": %d,\n  \"hop\": %d,\n  \"frames\": %d,\n  \"duration\": %.4f,\n",
                SR, PA_N, PA_HOP, pa.nFrames, dur));
        sb.append(String.format(Locale.ROOT, "  \"rootHz\": %.4f,\n  \"f0Hz\": %.3f,\n  \"tuneSemitones\": %.4f,\n  \"sinesShare\": %.4f,\n",
                rootHz, pa.f0, tune, pa.share));
        sb.append("  \"residual\": \"").append(resFile).append("\",\n  \"sines\": \"").append(sinFile).append("\",\n  \"keys\": {");
        int i = 0;
        for (Map.Entry<String, String> e : keyFiles.entrySet()) sb.append(i++ > 0 ? ", " : "").append('"').append(e.getKey()).append("\": \"").append(e.getValue()).append('"');
        sb.append("},\n  \"notes\": \"tracks are as analysed (untuned); each starts at frame `start` (= first tracked frame - 1) with a ")
          .append("zero-amplitude fade frame at both ends; freq in Hz, amp = peak amplitude of a cosine at full scale 1.0; ")
          .append("frame f sounds at f*hop/sampleRate seconds; to play at K semitones above the root use freq * 2^((tuneSemitones + K)/12) ")
          .append("and add the residual file untransposed. harm = harmonic number of the track relative to f0Hz (0 = inharmonic), ")
          .append("for per-harmonic gain / odd-even / purity controls at runtime.\",\n  \"tracks\": [\n");
        for (int k = 0; k < pa.nTracks; k++) {
            PTrack t = pa.tracks[k];
            sb.append("    {\"start\": ").append(t.start).append(", \"harm\": ").append(t.harm).append(", \"freq\": [");
            for (int j = 0; j < t.len; j++) sb.append(j > 0 ? "," : "").append(String.format(Locale.ROOT, "%.1f", t.freq[j]));
            sb.append("], \"amp\": [");
            for (int j = 0; j < t.len; j++) sb.append(j > 0 ? "," : "").append(String.format(Locale.ROOT, "%.4g", t.amp[j]));
            sb.append("]}").append(k + 1 < pa.nTracks ? ",\n" : "\n");
        }
        sb.append("  ]\n}\n");
        Files.writeString(out, sb.toString());
    }
    /** sounds.json entries in the mod's flat style: "<prefix><name>_k07": {"sounds": ["<ns>:<path><name>/<name>_k07"]}. */
    static void writeSoundsFragment(Path out, String ns, String eventPrefix, String pathPrefix, String name, Map<String, String> keyFiles) throws IOException {
        StringBuilder sb = new StringBuilder("{\n");
        List<String> tags = new ArrayList<>(List.of("residual", "sines"));
        tags.addAll(keyFiles.keySet());
        for (int i = 0; i < tags.size(); i++)
            sb.append(String.format(Locale.ROOT, "  \"%s%s_%s\": {\"sounds\": [\"%s:%s%s/%s_%s\"]}%s%n",
                    eventPrefix, name, tags.get(i), ns, pathPrefix, name, name, tags.get(i), i + 1 < tags.size() ? "," : ""));
        Files.writeString(out, sb.append("}\n").toString());
    }
    /** 0–6 kHz spectrogram of the recording with the tracked partials drawn over it. */
    static BufferedImage spectrogram(String file, Partials pa, int w, int h) {
        float[][] smp = sample(file);
        int n = smp[0].length, half = PA_N / 2, nF = Math.max(1, pa.nFrames);
        double fmax = 6000;
        double[] win = new double[PA_N], re = new double[PA_N], im = new double[PA_N];
        for (int i = 0; i < PA_N; i++) win[i] = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / PA_N);
        float[][] db = new float[w][h];
        float mx = -200;
        for (int x = 0; x < w; x++) {
            int o = (int) ((long) x * nF / w) * PA_HOP - half;
            for (int i = 0; i < PA_N; i++) { int j = o + i; re[i] = j >= 0 && j < n ? 0.5 * (smp[0][j] + smp[1][j]) * win[i] : 0; im[i] = 0; }
            fft(re, im, false);
            for (int y = 0; y < h; y++) {
                double fr = fmax * (h - 1 - y) / h, bin = fr * PA_N / SR;
                int b = Math.min(half, (int) bin);
                double m = Math.max(Math.hypot(re[b], im[b]), Math.hypot(re[Math.min(half, b + 1)], im[Math.min(half, b + 1)]));
                db[x][y] = (float) (20 * Math.log10(m + 1e-9));
                if (db[x][y] > mx) mx = db[x][y];
            }
        }
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < w; x++)
            for (int y = 0; y < h; y++) {
                double u = Math.max(0, Math.min(1, (db[x][y] - (mx - 72)) / 72));
                img.setRGB(x, y, heat(u));
            }
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(90, 255, 235, 200));
        for (PTrack t : pa.tracks) {
            int px = -1, py = -1;
            for (int j = 1; j < t.len - 1; j++) {
                int x = (int) ((long) (t.start + j) * w / nF), y = (int) (h - 1 - t.freq[j] / fmax * h);
                if (px >= 0 && y >= 0 && y < h) g.drawLine(px, py, x, y);
                px = x; py = y;
            }
        }
        g.dispose();
        return img;
    }
    static final int[][] HEAT = {{0, 0, 0}, {80, 18, 110}, {200, 60, 70}, {250, 150, 40}, {255, 240, 190}};   // black, purple, red, orange, pale yellow
    static int heat(double u) {
        double p = u * (HEAT.length - 1);
        int i = Math.min(HEAT.length - 2, (int) p);
        double f = p - i;
        int r = (int) (HEAT[i][0] + (HEAT[i + 1][0] - HEAT[i][0]) * f), g = (int) (HEAT[i][1] + (HEAT[i + 1][1] - HEAT[i][1]) * f), b = (int) (HEAT[i][2] + (HEAT[i + 1][2] - HEAT[i][2]) * f);
        return (r << 16) | (g << 8) | b;
    }
    // ---- BAKE: what the mod ships for a set of families, staged in forge/baked/ (git-ignored), never touching the sources:
    //   partials/<stem>.ptk, <stem>.res.ogg   each partials analysis the families play (Partials.writeBaked: the tracks,
    //                                          deflated, and the residual as a mono ogg; stem = Partials.bakedName)
    //   samples/<file>                         the recordings their sample and choir clips play, as they are
    //   manifest.txt                           per family: `family <id>`, then `partials <file> <floor> <min len> <stem>`
    //                                          and `sample <file>` lines
    static final Path BAKE_DIR = FORGE_DIR.resolve("baked");
    static void bake(List<String> fams, Path out, int quality, java.util.function.Consumer<String> log) throws Exception {
        Files.createDirectories(out.resolve("partials"));
        StringBuilder man = new StringBuilder("# SfxLab bake: what each family plays at runtime (sfxlab.runtime.Partials.readBaked reads the partials)\n");
        Set<String> done = new HashSet<>();
        long rawBytes = 0, bakedBytes = 0, sampleBytes = 0;
        for (String fam : fams) {
            List<String> probs = SfxFormat.validateFamily(Files.readAllLines(familyFile(fam)));
            if (!probs.isEmpty()) throw new IOException(fam + ".sfx has " + probs.size() + " format problem(s), not baked:\n  " + String.join("\n  ", probs));
        }
        for (String fam : fams) {
            Family fm = parseFamily(Files.readAllLines(familyFile(fam)));
            List<Clip> all = new ArrayList<>(fm.palette().layers);
            for (Spell sp : fm.spells()) all.addAll(sp.bench.layers);
            TreeSet<String> lines = new TreeSet<>();
            for (Clip c : all) {
                if (c.file == null) continue;
                if (c.type == PARTIALS) {
                    double fl = paFloor(c), ml = paMinLen(c);
                    String stem = Partials.bakedName(c.file, fl, ml);
                    lines.add("partials " + c.file + " " + Math.round(fl) + " " + Math.round(ml) + " " + stem);
                    if (!done.add("p:" + stem)) continue;
                    Partials pa = partials(c.file, fl, ml, true);
                    int n = pa.res[0].length;
                    float[] m = new float[n]; float peak = 0;
                    for (int i = 0; i < n; i++) { m[i] = 0.5f * (pa.res[0][i] + pa.res[1][i]); peak = Math.max(peak, Math.abs(m[i])); }
                    float g = peak > 0.99f ? peak / 0.99f : 1f;   // keep the encoder's input inside full scale; readBaked scales back
                    Path raw = Files.createTempFile("sfxlab-res", ".f32");
                    try (DataOutputStream o = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(raw), 1 << 16))) {
                        for (float x : m) o.writeInt(Integer.reverseBytes(Float.floatToIntBits(x / g)));   // f32le
                    }
                    Path ogg = out.resolve("partials").resolve(stem + ".res.ogg"), ptk = out.resolve("partials").resolve(stem + ".ptk");
                    run("ffmpeg", "-v", "error", "-y", "-f", "f32le", "-ar", String.valueOf(SR), "-ac", "1", "-i", raw.toString(),
                        "-c:a", "libvorbis", "-q:a", String.valueOf(quality), "-fflags", "+bitexact", "-flags:a", "+bitexact", ogg.toString());   // bitexact: no random stream serial, so an unchanged bake is byte-identical (no churn in the mod's history)
                    Files.delete(raw);
                    try (OutputStream o = Files.newOutputStream(ptk)) { Partials.writeBaked(o, pa, n, g); }   // m is (L + R) / 2 of the residual as the engine plays it
                    long cached = 8L * n + 20L * pa.tracks.length; for (PTrack t : pa.tracks) cached += 8L * t.len;
                    rawBytes += cached; bakedBytes += Files.size(ogg) + Files.size(ptk);
                    log.accept(String.format(Locale.ROOT, "  %-58s %6.1f MB -> %5.1f MB (%d tracks, %.1f s)", stem, cached / 1e6,
                                             (Files.size(ogg) + Files.size(ptk)) / 1e6, pa.tracks.length, n / (double) SR));
                } else if (c.type == SAMPLE || c.type == CHOIR) {
                    lines.add("sample " + c.file);
                    if (!done.add("s:" + c.file)) continue;
                    if (!c.file.toLowerCase(Locale.ROOT).endsWith(".ogg"))   // the game decodes Ogg Vorbis and nothing else (the lab reads anything ffmpeg can)
                        throw new IllegalStateException(fam + ": layer " + c.id + " plays " + c.file + ", which the game cannot read: convert it to .ogg");
                    Path dst = out.resolve("samples").resolve(c.file);
                    Files.createDirectories(dst.getParent());
                    Files.copy(samplePath(c.file), dst, StandardCopyOption.REPLACE_EXISTING);
                    sampleBytes += Files.size(dst);
                }
            }
            man.append("family ").append(fam).append('\n');
            for (String l : lines) man.append(l).append('\n');
            log.accept("family " + fam + ": " + lines.stream().filter(l -> l.startsWith("partials")).count() + " partials layers' analyses, "
                       + lines.stream().filter(l -> l.startsWith("sample")).count() + " recordings");
        }
        Files.writeString(out.resolve("manifest.txt"), man.toString());
        log.accept(String.format(Locale.ROOT, "baked into %s: partials %.1f MB (%.1f MB as analysed), recordings %.1f MB", out, bakedBytes / 1e6, rawBytes / 1e6, sampleBytes / 1e6));
    }

    static String opt(List<String> a, String k, String def) {
        int i = a.indexOf(k);
        if (i < 0 || i + 1 >= a.size()) return def;
        String v = a.get(i + 1); a.remove(i + 1); a.remove(i);
        return v;
    }




    // =====================================================================
    // Project state
    // =====================================================================
    final ArrayList<Clip> clips = new ArrayList<>();
    final Object lock = new Object();
    final boolean[] mute = new boolean[TRACKS];
    /** How many tracks the project has (2026-12-20): the lanes shown and the `track` lines written. TRACKS is the most
     *  there can be; a project starts with MIN_TRACKS and grows by the track menu's `add a track`, or when a clip lands
     *  further down (fitTracks). */
    static final int MIN_TRACKS = 12;
    int nTracks = MIN_TRACKS;
    void fitTracks() {
        int hi = nTracks;
        synchronized (lock) { for (Clip c : clips) hi = Math.max(hi, c.track + 1); }
        for (Curve.Lane l : lanes) hi = Math.max(hi, l.track + 1);
        nTracks = Math.max(MIN_TRACKS, Math.min(TRACKS, hi));
    }
    /** The fader lanes by track (Curve.faders), for the engines; rebuilt on every edit. */
    volatile Curve.Lane[][] trackFaders;
    // ---- track solo (2026-12-21): while any track is soloed only those are heard, muted or not. It is for listening: not
    // saved, not an edit, not undone, and an export plays the whole song. (`solo` below is P's one-clip preview.)
    volatile int soloMask = 0;            // bit i: track i
    int[] trackId = new int[TRACKS];      // who each track is, through moves: undoing a move keeps the solo on its track
    { for (int i = 0; i < TRACKS; i++) trackId[i] = i; }
    boolean soloed(int tr) { return (soloMask >>> tr & 1) != 0; }
    boolean heard(int tr) { int m = soloMask; return m != 0 ? (m >>> tr & 1) != 0 : !mute[tr]; }
    /** The mutes as they are heard now, solos counted. */
    boolean[] heardMute() {
        int m = soloMask;
        if (m == 0) return mute;
        boolean[] h = new boolean[TRACKS];
        for (int i = 0; i < TRACKS; i++) h[i] = (m >>> i & 1) == 0;
        return h;
    }
    /** Solo a track or let it go; `only` lets every other one go (and lets the track go when it was the only one). */
    void toggleSolo(int tr, boolean only) {
        int b = 1 << tr;
        soloMask = only ? (soloMask == b ? 0 : b) : soloMask ^ b;
        wake(1000);
        toast(soloMask == 0 ? "solo off" : "solo: " + soloNames());
    }
    String soloNames() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < TRACKS; i++) if (soloed(i)) sb.append(sb.length() > 0 ? ", " : "").append(i + 1).append(trackName[i] != null ? " " + trackName[i] : "");
        return sb.toString();
    }
    void soloSelected(boolean clear) {
        if (clear) { soloMask = 0; wake(1000); toast("solo off"); }
        else toggleSolo(inRoll() ? rollTrack : sel != null ? sel.track : selTrack, false);
    }
    final double[] trackVol = new double[TRACKS];
    /** Each track's guitar amp (Amp's settings), null where a track has none. Every engine the lab makes plays them;
     *  the sliders edit these arrays in place, so a change is heard on the next sample. */
    volatile double[][] trackAmp = new double[TRACKS][];
    volatile double[][] trackComp = new double[TRACKS][];   // each track's compressor (Comp), null where there is none
    /** Each track's guitarist (Guitarist's settings), null where a track has none: the notes as written stay on the
     *  timeline; what plays is what the guitarist makes of them (livePerf on the audio thread; a fresh one per render). */
    volatile double[][] trackGuitar = new double[TRACKS][];
    final Guitarist.Performer livePerf = new Guitarist.Performer();
    /** The clips as the tracks' guitarists play them (a fresh performer: renders and exports). */
    List<Clip> performed(List<Clip> cs) { return new Guitarist.Performer().perform(cs, copyAmps(trackGuitar), bpm, 0); }
    { Arrays.fill(trackVol, 1.0); }
    static final double TVOL_MAX = 1.25;
    final Random uiRng = new Random();

    // ---- markers (named cue points) and the video reference
    static class Marker { double t; String name; Marker(double t, String name) { this.t = t; this.name = name; } }
    final ArrayList<Marker> markers = new ArrayList<>();
    volatile VideoRef video = null;

    // ---- export settings, remembered in lab.cfg (git-ignored; see lab.cfg.example)
    static final Path CFG_FILE = DIR.resolve("lab.cfg");
    String exportDir = "renders";   // relative = inside the workspace
    String forgeMirror = "";        // the mod's sounds folder the forge panel browses; empty until picked (folder… button)
    String modDir = "";             // the mod checkout the regulator panel's "sync to mod" button syncs into; empty until picked
    Path mirrorRoot() { return DIR.resolve(forgeMirror); }
    boolean expOgg = false, expMono = false, expNorm = false, expTrim = true;
    volatile boolean monoOut;   // shift+M: hear the mix as the game plays it, one mono source ((L + R) / 2, the export's downmix); remembered in lab.cfg

    // ---- transport (UI writes, audio reads)
    volatile boolean playing = false;
    volatile boolean loopOn = false;
    volatile double seekTo = 0;          // >= 0 requests a seek
    volatile double playPos = 0;
    volatile Clip solo = null;

    // ---- UI state
    Clip sel = null;
    int selTrack = 0;
    double pps = 130, scroll = 0;
    volatile String msg = ""; volatile long msgAt = 0;
    static final int DR_NONE = 0, DR_MOVE = 1, DR_SIZE = 2, DR_SEEK = 3, DR_SLIDER = 4, DR_TVOL = 5, DR_VIDEO = 6, DR_TRIM = 7, DR_LEVEL = 8, DR_LOOP = 9, DR_BOX = 10;
    int dragMode = DR_NONE, dragParam = -1, dragTrack = -1;
    double grabOff = 0;
    boolean dirty = false;
    boolean snapOn = true;
    double keyOff = 0;   // audition transposition in semitones; not saved with the project
    volatile long clipAt;   // last time the master input went over 0 dB (header shows SAT for a second)
    volatile long xrunAt;   // last time the output buffer ran dry (header shows XRUN for a second)
    volatile long soundAt;  // last time a block left the speakers with anything in it (the scope and the readout are moving)
    volatile long wakeUntil;   // the window repaints at the full frame rate until then: see lively()
    int idleTicks;
    static final int IDLE_TICKS = 15;   // an idle window still repaints every 15th tick (2 Hz), so a change nothing announced shows within half a second

    /** Something on screen may be about to change: repaint at the full rate for the next ms. Any thread. */
    void wake(long ms) { long u = System.currentTimeMillis() + ms; if (u > wakeUntil) wakeUntil = u; }
    /** Whether anything on screen is moving, so the frame timer should repaint at its full rate. An idle window
     *  used to redraw itself 30 times a second regardless, which held most of a core (and the X server) busy. */
    boolean lively() {
        long now = System.currentTimeMillis();
        return now < wakeUntil                                    // input within the last second, or a wake()
            || playing || benchPlaying || recOn || solo != null   // the transport: playhead, readout, meters
            || audClip != null || now - soundAt < 400             // an audition, a jam hit or a fade still sounding: the scope
            || metersMoving                                       // a meter falling
            || cacheProg >= 0                                     // rendering: the progress readout
            || mix.driven                                         // the machine is writing the signals
            || now - msgAt < 3100                                 // a toast fading
            || now - clipAt < 1100 || now - xrunAt < 1100;        // SAT / XRUN in the header
    }
    double rootHz = ROOT_DEFAULT;   // key 0 = this note; saved with the project (`root` line)
    long lastEditAt = 0;
    String lastStampName = null;      // last named .sfx stamped or opened; prefills the save dialog

    // ---- undo/redo: whole-project snapshots. Continuous gestures (drags,
    // repeated nudges) coalesce into one step; structural ops always push.
    static class Snap { ArrayList<Clip> clips; double[] tvol; boolean[] mute; ArrayList<Marker> markers; VideoRef video; double vstart;
                        LinkedHashMap<String, Clip> insts; double bpm; int mnum, mden; double loopA, loopB; String[] tnames;
                        ArrayList<LinkedHashSet<String>> chokes; ArrayList<Curve.Lane> lanes; double[][] amps, guitars, comps; ArrayList<String> layerLines; int ntr; int[] ids; double[] master, space; double[][] eqs; String[] pads; String keys; }
    final ArrayDeque<Snap> undoStack = new ArrayDeque<>(), redoStack = new ArrayDeque<>();
    Snap pendingSnap = null;    // captured on mouse-press, committed on first change
    String lastOpTag = ""; long lastOpAt = 0;

    Snap snapshot() {
        Snap s = new Snap();
        s.layerLines = new ArrayList<>(projLayerLines);
        s.pads = pads.clone(); s.keys = jamKeys;
        s.chokes = new ArrayList<>();
        for (var gr : chokeGroups) s.chokes.add(new LinkedHashSet<>(gr));
        s.clips = new ArrayList<>();
        synchronized (lock) { for (Clip c : clips) s.clips.add(copyClip(c)); }
        s.tvol = trackVol.clone(); s.mute = mute.clone();
        s.amps = copyAmps(trackAmp);
        s.comps = copyAmps(trackComp);
        s.eqs = copyAmps(trackEq);
        s.master = master == null ? null : master.clone();
        s.space = space == null ? null : space.clone();
        s.guitars = copyAmps(trackGuitar);
        s.markers = new ArrayList<>();
        for (Marker m : markers) s.markers.add(new Marker(m.t, m.name));
        s.video = video; s.vstart = video != null ? video.start : 0;
        s.insts = new LinkedHashMap<>();
        for (var e : insts.entrySet()) s.insts.put(e.getKey(), copyClip(e.getValue()));
        s.bpm = bpm; s.mnum = meterNum; s.mden = meterDen; s.loopA = loopA; s.loopB = loopB;
        s.tnames = trackName.clone();
        s.lanes = new ArrayList<>(lanes);
        s.ntr = nTracks; s.ids = trackId.clone();
        return s;
    }
    void pushUndo(String tag) {
        if (benchOn) { pushBenchUndo(tag); return; }
        long now = System.currentTimeMillis();
        if (!tag.isEmpty() && tag.equals(lastOpTag) && now - lastOpAt < 1200) { lastOpAt = now; return; }
        lastOpTag = tag; lastOpAt = now;
        undoStack.push(snapshot());
        if (undoStack.size() > 100) undoStack.removeLast();
        redoStack.clear();
    }
    void commitPending() {
        if (pendingBench != null) {
            bUndo.push(pendingBench);
            if (bUndo.size() > 100) bUndo.removeLast();
            bRedo.clear();
            lastOpTag = ""; pendingBench = null;
            return;
        }
        if (pendingSnap == null) return;
        undoStack.push(pendingSnap);
        if (undoStack.size() > 100) undoStack.removeLast();
        redoStack.clear();
        lastOpTag = ""; pendingSnap = null;
    }
    void restore(Snap s) {
        synchronized (lock) {
            clips.clear();
            for (Clip c : s.clips) clips.add(copyClip(c));
        }
        System.arraycopy(s.tvol, 0, trackVol, 0, TRACKS);
        System.arraycopy(s.mute, 0, mute, 0, TRACKS);
        if (s.amps != null) trackAmp = copyAmps(s.amps);
        if (s.comps != null) trackComp = copyAmps(s.comps);
        if (s.eqs != null) trackEq = copyAmps(s.eqs);
        master = s.master == null ? null : s.master.clone();
        space = s.space == null ? null : s.space.clone();
        if (master == null) masterAB = 0;
        if (s.guitars != null) trackGuitar = copyAmps(s.guitars);
        markers.clear();
        for (Marker m : s.markers) markers.add(new Marker(m.t, m.name));
        video = s.video;
        if (video != null) video.start = s.vstart;
        insts.clear();
        for (var e : s.insts.entrySet()) insts.put(e.getKey(), copyClip(e.getValue()));
        bpm = s.bpm; meterNum = s.mnum; meterDen = s.mden; loopA = s.loopA; loopB = s.loopB;
        System.arraycopy(s.tnames, 0, trackName, 0, TRACKS);
        chokeGroups.clear();
        if (s.chokes != null) for (var gr : s.chokes) chokeGroups.add(new LinkedHashSet<>(gr));
        if (s.pads != null) { System.arraycopy(s.pads, 0, pads, 0, pads.length); jamKeys = s.keys; }   // an undone swap gives the pads back too
        if (s.layerLines != null) { projLayerLines.clear(); projLayerLines.addAll(s.layerLines); refreshLayers(); }
        lanes.clear(); if (s.lanes != null) lanes.addAll(s.lanes);
        selLanes.clear();
        nTracks = Math.max(MIN_TRACKS, s.ntr); clampTrackScroll();
        if (s.ids != null) {
            int m = 0;
            for (int i = 0; i < TRACKS; i++) if (soloed(i)) for (int j = 0; j < nTracks; j++) if (s.ids[j] == trackId[i]) m |= 1 << j;
            soloMask = m; trackId = s.ids.clone();
        }
        if (rollTrack >= nTracks) rollTrack = -1;
        selTrack = Math.min(selTrack, nTracks - 1);
        sel = null; solo = null; multi.clear();
        markEdit();
    }
    void doUndo() {
        if (benchOn) { benchUndo(); return; }
        if (undoStack.isEmpty()) { toast("nothing to undo"); return; }
        redoStack.push(snapshot());
        restore(undoStack.pop());
        lastOpTag = "";
        toast("undo");
    }
    void doRedo() {
        if (benchOn) { benchRedo(); return; }
        if (redoStack.isEmpty()) { toast("nothing to redo"); return; }
        undoStack.push(snapshot());
        restore(redoStack.pop());
        lastOpTag = "";
        toast("redo");
    }

    final float[] scopeL = new float[2048], scopeR = new float[2048];
    int scopePos = 0;

    void toast(String s) { msg = s; msgAt = System.currentTimeMillis(); }
    /** An edit that changes nothing anyone hears (the loop region, the roll's scale): saved, but a rendered mix stays valid. */
    void markQuietEdit() {
        if (benchOn) benchDirty = true; else dirty = true;
        lastEditAt = System.currentTimeMillis();
    }
    void markEdit() {
        if (!benchOn && !chokeGroups.isEmpty()) applyChokes();
        if (!benchOn) { tidyLinks(); synchronized (lock) { Curve.attach(clips, lanes); } trackFaders = Curve.faders(lanes); fitTracks(); curvesChanged(); }
        if (shapes != null) shapes.repaint();
        if (benchOn) benchDirty = true;
        else dirty = true;
        editSeq++;
        lastEditAt = System.currentTimeMillis();
    }

    // ---- the amp column (2026-12-15): a selected clip on a track with an amp shows that amp in the panel beside its own
    // sliders, so the note's P preview and the amp are in one window. A pluck clip on a track without one offers to
    // add one there. The header's menu has the presets, the full window, and removing the amp.
    static final int DR_AMP = 13;
    static final Color AMP_C = new Color(235, 150, 70);
    int ampParam = -1;
    /** The panel column the amp shows in for the selection, or -1 (none, or no room left of the scope). */
    int ampCol() {
        if (benchOn || sel == null || drumView() != null) return -1;
        if (trackAmp[sel.track] == null && sel.type != PLUCK && sel.type != OSC) return -1;
        int ns = sliderCount(sel), col = (ns + SLIDER_ROWS - 1) / SLIDER_ROWS, used = ns % SLIDER_ROWS;
        ampRow = 0;
        // a last column with only a few sliders in it (osc: 52 params, four in the fourth) has room for the amp under them
        if (used > 0 && used + Amp.SPECS.length <= SLIDER_ROWS) { col--; ampRow = used; }   // its last slider may sit one row under the column's (2026-12-20: twelve of them)
        Rectangle r = sliderRect(col * SLIDER_ROWS);
        return r.x + r.width + 8 <= getWidth() - 110 ? col : -1;
    }
    int ampRow;   // the row of the amp's header in its column (set by ampCol)
    Rectangle ampRect(int col, int k) { Rectangle r = sliderRect(col * SLIDER_ROWS); r.y += (ampRow + 1 + k) * 22; return r; }   // rows of its own: never wrapped into the next column
    Rectangle ampHeadRect(int col) { Rectangle r = sliderRect(col * SLIDER_ROWS); r.y += ampRow * 22; return new Rectangle(r.x - 92, r.y - 3, r.width + 92, r.height + 6); }
    String ampVal(int k, double v) {
        if (k == Amp.CAB) return Amp.CAB_NAMES[(int) Math.round(v)];
        if (k == Amp.DOUBLE && v <= 0) return "off";
        return fmtNum(Math.round(v * 100) / 100.0);
    }
    void paintAmpColumn(Graphics2D g) {
        int col = ampCol();
        if (col < 0) return;
        double[] a = trackAmp[sel.track];
        Rectangle h = ampHeadRect(col);
        g.setColor(AMP_C);
        if (a == null) { g.drawString("+ add a guitar amp to track " + (sel.track + 1), h.x, h.y + 13); return; }
        g.drawString("amp · track " + (sel.track + 1) + "  ▾", h.x, h.y + 13);
        for (int k = 0; k < Amp.SPECS.length; k++) {
            PSpec sp = Amp.SPECS[k];
            Rectangle r = ampRect(col, k);
            g.setColor(Color.GRAY);
            g.drawString(Amp.key(k), r.x - 92, r.y + 11);
            g.drawRect(r.x, r.y, r.width, r.height);
            double u = (a[k] - sp.min()) / (sp.max() - sp.min());
            g.setColor(new Color(AMP_C.getRed(), AMP_C.getGreen(), AMP_C.getBlue(), 170));
            g.fillRect(r.x + 1, r.y + 1, (int) (u * (r.width - 2)), r.height - 1);
            double d = sp.def();
            if (a[k] != d) {   // where the default sits: right-click goes back to it
                int xd = r.x + 1 + (int) ((d - sp.min()) / (sp.max() - sp.min()) * (r.width - 2));
                g.setColor(new Color(120, 120, 120));
                g.drawLine(xd, r.y + r.height + 1, xd, r.y + r.height + 3);
            }
            String vs = ampVal(k, a[k]);
            int vx = r.x + r.width - g.getFontMetrics().stringWidth(vs) - 4, fx = r.x + 1 + (int) (u * (r.width - 2));
            Shape sc = g.getClip();
            g.clipRect(r.x, r.y - 2, fx - r.x, r.height + 4);
            g.setColor(Color.BLACK);
            g.drawString(vs, vx, r.y + 11);
            g.setClip(sc);
            g.clipRect(fx, r.y - 2, r.x + r.width - fx + 4, r.height + 4);
            g.setColor(Color.LIGHT_GRAY);
            g.drawString(vs, vx, r.y + 11);
            g.setClip(sc);
        }
        Rectangle last = ampRect(col, Amp.SPECS.length);
        g.setColor(new Color(110, 110, 110));
        if (ampRow + 1 + Amp.SPECS.length <= SLIDER_ROWS) g.drawString("right-click: default · wheel: fine", last.x - 92, last.y + 11);
    }
    boolean ampPress(MouseEvent e, int mx, int my) {
        int col = ampCol();
        if (col < 0) return false;
        int tr = sel.track;
        if (ampHeadRect(col).contains(mx, my)) {
            if (trackAmp[tr] == null) { setAmp(tr, Amp.defaults()); return true; }
            JPopupMenu m = new JPopupMenu();
            for (Object[] pr : Amp.PRESETS)
                m.add(item("preset: " + pr[0], () -> {
                    pushUndo("");
                    double[] v = (double[]) pr[1];
                    System.arraycopy(v, 0, trackAmp[tr], 0, v.length);
                    markEdit(); repaint();
                }));
            m.addSeparator();
            m.add(item("open as a window…", () -> ampDialog(tr)));
            m.add(item((trackGuitar[tr] != null ? "guitarist on track " : "add a guitarist to track ") + (tr + 1) + "…", () -> guitarDialog(tr)));
            m.add(item("remove the amp from track " + (tr + 1), () -> setAmp(tr, null)));
            pop(m, this, mx, my);
            return true;
        }
        double[] a = trackAmp[tr];
        if (a == null) return false;
        for (int k = 0; k < Amp.SPECS.length; k++) {
            if (!grow(ampRect(col, k)).contains(mx, my)) continue;
            if (SwingUtilities.isRightMouseButton(e)) {
                if (a[k] != Amp.SPECS[k].def()) { pushUndo(""); a[k] = Amp.SPECS[k].def(); markEdit(); repaint(); }
                return true;
            }
            grabUndo();
            dragMode = DR_AMP; ampParam = k; setAmpParam(mx);
            return true;
        }
        return false;
    }
    void setAmp(int tr, double[] p) {
        pushUndo("");
        double[][] a = copyAmps(trackAmp);
        a[tr] = p;
        trackAmp = a;
        markEdit(); repaint();
    }
    void setAmpParam(int mx) {
        int col = ampCol();
        if (col < 0 || ampParam < 0 || trackAmp[sel.track] == null) return;
        PSpec sp = Amp.SPECS[ampParam];
        Rectangle r = ampRect(col, ampParam);
        double u = Math.max(0, Math.min(1, (mx - r.x) / (double) r.width));
        double v = sp.min() + u * (sp.max() - sp.min());
        if (Amp.discrete(ampParam)) v = Math.round(v);
        double[] a = trackAmp[sel.track];
        if (a[ampParam] == v) return;
        commitPending();
        a[ampParam] = v;
        markEdit(); repaint();
    }
    boolean ampWheel(MouseWheelEvent e) {
        int col = ampCol();
        if (col < 0 || trackAmp[sel.track] == null) return false;
        for (int k = 0; k < Amp.SPECS.length; k++) {
            Rectangle r = ampRect(col, k);
            if (!new Rectangle(r.x - 96, r.y - 4, r.width + 104, r.height + 8).contains(e.getX(), e.getY())) continue;
            PSpec sp = Amp.SPECS[k];
            double rot = e.getPreciseWheelRotation(), a = trackAmp[sel.track][k];
            double v = Amp.discrete(k) ? a - Math.signum(rot) : a - rot * (sp.max() - sp.min()) / (e.isShiftDown() ? 5000.0 : 500.0);
            v = Math.max(sp.min(), Math.min(sp.max(), v));
            if (v != a) { pushUndo("ampwheel:" + k); trackAmp[sel.track][k] = v; markEdit(); repaint(); }
            return true;
        }
        return false;
    }

    // ---- the guitar amp on a track (Amp, in the runtime). The dialog edits trackAmp[tr] in place: the engines read it
    // every sample, so a slider is heard as it moves. One undo step per dialog session that changes anything.
    final HashMap<Integer, JDialog> ampDialogs = new HashMap<>();
    /** A tooltip per amp slider, in Amp.SPECS order (AmpCheck holds the two the same length: one short, and the dialog
     *  could not open, so no amp could be added from the track menu, 2026-12-20). */
    static final String[] AMP_HELP = {"how hard the amp clips; below 0 is the clean half", "low cut before the clipping: tighter chugs", "a 900 Hz push into the amp",
                "", "below 0: the metal scoop", "", "upper mids after the clipping", "the speaker box", "silences the string ring between hits", "output", "0: the amp holds one level; 1: the level played into it comes back out (clip levels and envelopes are heard)", "0 off; a second take of every clip through its own amp, panned apart this far"};
    void ampDialog(int tr) {
        JDialog open = ampDialogs.get(tr);
        if (open != null && open.isDisplayable()) { open.toFront(); return; }
        JDialog dlg = new JDialog(SwingUtilities.getWindowAncestor(this), "Amp — track " + (tr + 1) + (trackName[tr] != null ? " " + trackName[tr] : ""));
        ampDialogs.put(tr, dlg);
        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        GridBagConstraints gc = new GridBagConstraints();
        gc.insets = new Insets(2, 4, 2, 4); gc.anchor = GridBagConstraints.WEST; gc.fill = GridBagConstraints.HORIZONTAL;
        JCheckBox on = new JCheckBox("amp on (every clip on the track goes into one amp and cab)", trackAmp[tr] != null);
        JComboBox<String> preset = new JComboBox<>();
        preset.addItem("preset…");
        for (Object[] pr : Amp.PRESETS) preset.addItem((String) pr[0]);
        int n = Amp.SPECS.length;
        JSlider[] sl = new JSlider[n];
        JLabel[] val = new JLabel[n];
        JComboBox<String> cab = new JComboBox<>(Amp.CAB_NAMES);
        final boolean[] undone = {false}, sync = {false};
        Runnable before = () -> { if (!undone[0]) { pushUndo(""); undone[0] = true; } };   // the state before this dialog's first change
        Runnable edited = () -> { markEdit(); repaint(); };
        Runnable fromModel = () -> {   // the controls show trackAmp[tr] (or the defaults while the amp is off)
            sync[0] = true;
            double[] a = trackAmp[tr] != null ? trackAmp[tr] : Amp.defaults();
            for (int i = 0; i < n; i++) {
                if (i == Amp.CAB) { cab.setSelectedIndex((int) Math.round(a[i])); continue; }
                PSpec sp = Amp.SPECS[i];
                sl[i].setValue((int) Math.round((a[i] - sp.min()) / (sp.max() - sp.min()) * 1000));
                val[i].setText(fmtNum(Math.round(a[i] * 100) / 100.0));
            }
            boolean live = trackAmp[tr] != null;
            for (int i = 0; i < n; i++) if (sl[i] != null) sl[i].setEnabled(live);
            cab.setEnabled(live); preset.setEnabled(live);
            sync[0] = false;
        };
        gc.gridx = 0; gc.gridy = 0; gc.gridwidth = 3; p.add(on, gc);
        gc.gridy = 1; p.add(preset, gc);
        gc.gridwidth = 1;
        String[] help = AMP_HELP;
        for (int i = 0; i < n; i++) {
            final int k = i;
            gc.gridy = i + 2; gc.gridx = 0; gc.weightx = 0;
            JLabel lb = new JLabel(Amp.key(i));
            if (!help[i].isEmpty()) lb.setToolTipText(help[i]);
            p.add(lb, gc);
            gc.gridx = 1; gc.weightx = 1;
            if (i == Amp.CAB) {
                cab.addActionListener(e -> {
                    if (sync[0] || trackAmp[tr] == null) return;
                    before.run(); trackAmp[tr][Amp.CAB] = cab.getSelectedIndex(); edited.run();
                });
                p.add(cab, gc);
                continue;
            }
            sl[i] = new JSlider(0, 1000, 0);
            sl[i].setPreferredSize(new Dimension(220, sl[i].getPreferredSize().height));
            if (!help[i].isEmpty()) sl[i].setToolTipText(help[i]);
            val[i] = new JLabel("0.00");
            val[i].setPreferredSize(new Dimension(44, 16));
            sl[i].addChangeListener(e -> {
                if (sync[0] || trackAmp[tr] == null) return;
                PSpec sp = Amp.SPECS[k];
                double v = sp.min() + (sp.max() - sp.min()) * sl[k].getValue() / 1000.0;
                before.run();
                trackAmp[tr][k] = v;
                val[k].setText(fmtNum(Math.round(v * 100) / 100.0));
                edited.run();
            });
            p.add(sl[i], gc);
            gc.gridx = 2; gc.weightx = 0;
            p.add(val[i], gc);
        }
        gc.gridy = n + 2; gc.gridx = 0; gc.gridwidth = 3;
        JLabel tip = new JLabel("<html><body style='width:300px;color:#888'>Pluck clips here can use <b>feedback</b>: up to 0.5 a held "
                + "note sustains, past 0.5 it blooms into its octave. With high gain the clips' own level only drives the amp "
                + "harder; set the loudness with <b>level</b>.</body></html>");
        p.add(tip, gc);
        on.addActionListener(e -> {
            if (sync[0]) return;
            before.run();
            double[][] a = copyAmps(trackAmp);
            a[tr] = on.isSelected() ? Amp.defaults() : null;
            trackAmp = a;
            edited.run();
            fromModel.run();
        });
        preset.addActionListener(e -> {
            if (sync[0] || preset.getSelectedIndex() <= 0 || trackAmp[tr] == null) return;
            double[] v = (double[]) Amp.PRESETS[preset.getSelectedIndex() - 1][1];
            before.run();
            System.arraycopy(v, 0, trackAmp[tr], 0, v.length);
            edited.run();
            fromModel.run();
            sync[0] = true; preset.setSelectedIndex(0); sync[0] = false;
        });
        fromModel.run();
        dlg.setContentPane(p);
        dlg.pack();
        dlg.setLocationRelativeTo(this);
        dlg.addWindowListener(new WindowAdapter() { @Override public void windowClosed(WindowEvent e) { ampDialogs.remove(tr); } });
        dlg.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        dlg.setFocusableWindowState(false);   // it never takes the keyboard: P, SPACE and every key stay with the main window
        dlg.setVisible(true);
    }

    // ---- the compressor on a track (Comp, in the runtime): a small window like the amp's. It edits trackComp[tr] in
    // place (the engines read it every sample) and shows how many dB the live engine's is taking off right now.
    final HashMap<Integer, JDialog> compDialogs = new HashMap<>();
    volatile Engine liveEng;   // the playback thread's engine, for meters
    Comp.State liveComp(int tr) { Engine e = liveEng; return e == null ? null : e.compSt[tr]; }
    static String compVal(int k, double v) {
        return switch (k) {
            case Comp.THRESH -> String.format(Locale.ROOT, "%.0f dB", v);
            case Comp.RATIO -> String.format(Locale.ROOT, "%.1f : 1", v);
            case Comp.MAKEUP -> String.format(Locale.ROOT, "+%.0f dB", v);
            default -> String.format(Locale.ROOT, v < 10 ? "%.1f ms" : "%.0f ms", v);
        };
    }
    void compDialog(int tr) {
        JDialog open = compDialogs.get(tr);
        if (open != null && open.isDisplayable()) { open.toFront(); return; }
        JDialog dlg = new JDialog(SwingUtilities.getWindowAncestor(this), "Compressor — track " + (tr + 1) + (trackName[tr] != null ? " " + trackName[tr] : ""));
        compDialogs.put(tr, dlg);
        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        GridBagConstraints gc = new GridBagConstraints();
        gc.insets = new Insets(2, 4, 2, 4); gc.anchor = GridBagConstraints.WEST; gc.fill = GridBagConstraints.HORIZONTAL;
        JCheckBox on = new JCheckBox("compressor on (the whole track, before its amp if it has one)", trackComp[tr] != null);
        JComboBox<String> preset = new JComboBox<>();
        preset.addItem("preset…");
        for (Object[] pr : Comp.PRESETS) preset.addItem((String) pr[0]);
        int n = Comp.SPECS.length;
        JSlider[] sl = new JSlider[n];
        JLabel[] val = new JLabel[n];
        JLabel meter = new JLabel("reduction: -");
        final boolean[] undone = {false}, sync = {false};
        Runnable before = () -> { if (!undone[0]) { pushUndo(""); undone[0] = true; } };
        Runnable edited = () -> { markEdit(); repaint(); };
        // attack and release are heard by ratio (1 ms to 2 is as far as 10 to 20): their sliders are logarithmic
        java.util.function.IntPredicate logK = k -> k == Comp.ATTACK || k == Comp.RELEASE;
        Runnable fromModel = () -> {
            sync[0] = true;
            double[] a = trackComp[tr] != null ? trackComp[tr] : Comp.defaults();
            for (int i = 0; i < n; i++) {
                PSpec sp = Comp.SPECS[i];
                double u = logK.test(i) ? Math.log(a[i] / sp.min()) / Math.log(sp.max() / sp.min()) : (a[i] - sp.min()) / (sp.max() - sp.min());
                sl[i].setValue((int) Math.round(u * 1000));
                val[i].setText(compVal(i, a[i]));
                sl[i].setEnabled(trackComp[tr] != null);
            }
            preset.setEnabled(trackComp[tr] != null);
            sync[0] = false;
        };
        gc.gridx = 0; gc.gridy = 0; gc.gridwidth = 3; p.add(on, gc);
        gc.gridy = 1; p.add(preset, gc);
        gc.gridwidth = 1;
        String[] help = {"the level above which it turns the track down", "how hard: 4 leaves 1 dB of every 4 over the threshold",
                "how fast it clamps down: short flattens the pick, 20-30 ms lets it through", "how fast it lets go: short brings tails up quickly (and pumps)",
                "turns the whole track back up afterwards"};
        for (int i = 0; i < n; i++) {
            final int k = i;
            gc.gridy = i + 2; gc.gridx = 0; gc.weightx = 0;
            JLabel lb = new JLabel(Comp.key(i));
            lb.setToolTipText(help[i]);
            p.add(lb, gc);
            gc.gridx = 1; gc.weightx = 1;
            sl[i] = new JSlider(0, 1000, 0);
            sl[i].setPreferredSize(new Dimension(220, sl[i].getPreferredSize().height));
            sl[i].setToolTipText(help[i]);
            val[i] = new JLabel("0");
            val[i].setPreferredSize(new Dimension(64, 16));
            sl[i].addChangeListener(e -> {
                if (sync[0] || trackComp[tr] == null) return;
                PSpec sp = Comp.SPECS[k];
                double u = sl[k].getValue() / 1000.0;
                double v = logK.test(k) ? sp.min() * Math.pow(sp.max() / sp.min(), u) : sp.min() + (sp.max() - sp.min()) * u;
                before.run();
                trackComp[tr][k] = v;
                val[k].setText(compVal(k, v));
                edited.run();
            });
            p.add(sl[i], gc);
            gc.gridx = 2; gc.weightx = 0;
            p.add(val[i], gc);
        }
        gc.gridy = n + 2; gc.gridx = 0; gc.gridwidth = 3;
        p.add(meter, gc);
        gc.gridy = n + 3;
        p.add(new JLabel("<html><body style='width:300px;color:#888'>Play the track and watch the reduction: 3 to 6 dB on the loud "
                + "notes evens a part out; 10 and more with a slow release is the sustain pedal. Before an amp it holds notes up as they "
                + "die; the amp's gate then has less of a fall to see, so lower the amp's <b>gate</b> if rests fill in.</body></html>"), gc);
        on.addActionListener(e -> {
            if (sync[0]) return;
            before.run();
            double[][] a = copyAmps(trackComp);
            a[tr] = on.isSelected() ? Comp.defaults() : null;
            trackComp = a;
            edited.run();
            fromModel.run();
        });
        preset.addActionListener(e -> {
            if (sync[0] || preset.getSelectedIndex() <= 0 || trackComp[tr] == null) return;
            double[] v = (double[]) Comp.PRESETS[preset.getSelectedIndex() - 1][1];
            before.run();
            System.arraycopy(v, 0, trackComp[tr], 0, v.length);
            edited.run();
            fromModel.run();
            sync[0] = true; preset.setSelectedIndex(0); sync[0] = false;
        });
        fromModel.run();
        final double[] hold = {0};   // the deepest reduction lately, falling back slowly: readable while notes come and go
        javax.swing.Timer tm = new javax.swing.Timer(60, e -> {
            Comp.State st = liveComp(tr);
            double gr = st != null && trackComp[tr] != null ? st.gr : 0;
            hold[0] = Math.min(gr, hold[0] + 0.4);
            meter.setText(trackComp[tr] == null ? "reduction: off" : String.format(Locale.ROOT, "reduction: %5.1f dB   (lately %.1f)", gr, hold[0]));
        });
        tm.start();
        dlg.setContentPane(p);
        dlg.pack();
        dlg.setLocationRelativeTo(this);
        dlg.addWindowListener(new WindowAdapter() { @Override public void windowClosed(WindowEvent e) { compDialogs.remove(tr); tm.stop(); } });
        dlg.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        dlg.setFocusableWindowState(false);
        dlg.setVisible(true);
    }

    // ---- the echo and the room (Space, in the runtime): one of each for the project, in one window
    volatile double[] space = null;       // null: the fixed ones every project had
    JDialog spaceDlg;
    static final String[] SPACE_LABEL = {"left", "right", "repeats", "dark above", "thin below", "level", "duck", "wait", "length", "damping", "thin below", "level", "duck"};
    static final String[] SPACE_HELP = {"when the left echo comes", "when the right echo comes; every repeat then changes sides", "how much of an echo comes back in the next",
            "each repeat loses what is above this, so echoes sink behind the sound", "...and what is below this: echoes of low notes are mud", "how loud the echo is",
            "the echo steps back while the sound itself plays and comes up in the gaps", "the gap before the room answers: 20-40 ms keeps a sound in front of its room",
            "how long the room rings", "how much faster the highs die: more is a softer, darker room", "what is below this stays out of the room: keeps the bottom clear",
            "how loud the room is", "the room steps back while the sound itself plays"};
    static final String[] LENGTH_NAMES = {"1/32", "1/16 triplet", "1/16", "1/8 triplet", "dotted 1/16", "1/8", "1/4 triplet", "dotted 1/8", "1/4", "dotted 1/4", "1/2"};
    static final double[] NOTE_Q = {1 / 8.0, 1 / 6.0, 1 / 4.0, 1 / 3.0, 3 / 8.0, 1 / 2.0, 2 / 3.0, 3 / 4.0, 1, 1.5, 2};   // in quarter notes
    double quarterS() { return beatS() * meterDen / 4.0; }
    /** Which note a time is at a tempo (seconds a quarter), or -1. */
    static int noteOf(double sec, double quarter) {
        for (int i = 0; i < NOTE_Q.length; i++) if (Math.abs(NOTE_Q[i] * quarter - sec) < 0.0004) return i;
        return -1;
    }
    /** The echo keeps its notes when the tempo changes. */
    void retimeEcho(double quarterWas) {
        double[] s = space;
        if (s == null || !(quarterWas > 0) || !hasTempo()) return;
        double[] n = s.clone();
        for (int i = Space.LEFT; i <= Space.RIGHT; i++) { int k = noteOf(s[i], quarterWas); if (k >= 0 && NOTE_Q[k] * quarterS() <= Space.SPECS[i].max()) n[i] = NOTE_Q[k] * quarterS(); }
        space = n;
    }
    void setSpace(double[] p) { pushUndo(""); space = p == null ? null : p.clone(); markEdit(); }
    static boolean spaceLog(int i) { return i <= Space.RIGHT || i == Space.DARK || i == Space.THIN || i == Space.LENGTH || i == Space.RTHIN; }
    static double spaceU(int i, double v) { PSpec s = Space.SPECS[i]; return spaceLog(i) ? Math.log(v / s.min()) / Math.log(s.max() / s.min()) : (v - s.min()) / (s.max() - s.min()); }
    static double spaceV(int i, double u) { PSpec s = Space.SPECS[i]; return spaceLog(i) ? s.min() * Math.pow(s.max() / s.min(), u) : s.min() + (s.max() - s.min()) * u; }
    String spaceVal(int i, double v) {
        return switch (i) {
            case Space.LEFT, Space.RIGHT -> { int k = hasTempo() ? noteOf(v, quarterS()) : -1; yield String.format(Locale.ROOT, "%.0f ms", v * 1000) + (k >= 0 ? " = " + LENGTH_NAMES[k] : ""); }
            case Space.DARK -> v > 17900 ? "off" : String.format(Locale.ROOT, "%.1f kHz", v / 1000);
            case Space.THIN, Space.RTHIN -> v < 20.5 ? "off" : String.format(Locale.ROOT, "%.0f Hz", v);
            case Space.ELEVEL, Space.RLEVEL -> String.format(Locale.ROOT, "%+.1f dB", v);
            case Space.PRE -> String.format(Locale.ROOT, "%.0f ms", v);
            case Space.LENGTH -> String.format(Locale.ROOT, "%.1f s", v);
            default -> String.format(Locale.ROOT, "%.0f%%", 100 * v);
        };
    }
    /** Ready-made echoes (times in quarter notes, or seconds when under 0) and rooms: the values of that half of SPECS. */
    static final Object[][] ECHOES = {
        {"as it always was", new double[]{-0.31, -0.37, 0.5, 18000, 20, 0, 0}},
        {"slap: one quick answer", new double[]{-0.095, -0.12, 0.08, 6000, 150, 0, 0}},
        {"dotted eighths: for a lead", new double[]{0.75, 0.75, 0.4, 4500, 250, -2, 0.5}},
        {"wide: eighth and quarter", new double[]{0.5, 1, 0.35, 5000, 250, -2, 0.4}},
        {"long and dark", new double[]{1, 1.5, 0.6, 2200, 300, -3, 0.6}},
    };
    static final Object[][] ROOMS = {
        {"as it always was", new double[]{0, 1.18, 0.3, 20, 0, 0}},
        {"small and tight", new double[]{5, 0.5, 0.35, 150, 0, 0}},
        {"plate: bright, for voices", new double[]{25, 1.6, 0.15, 250, -1, 0.3}},
        {"hall", new double[]{35, 2.8, 0.45, 200, -2, 0.35}},
        {"huge and dark", new double[]{60, 6, 0.65, 250, -4, 0.5}},
    };
    double[] echoPreset(int k) {
        double[] v = ((double[]) ECHOES[k][1]).clone();
        for (int i = 0; i < 2; i++) v[i] = v[i] < 0 ? -v[i] : Math.min(2, v[i] * (hasTempo() ? quarterS() : 0.5));
        return v;
    }
    void spaceDialog() {
        if (spaceDlg != null && spaceDlg.isDisplayable()) { spaceDlg.toFront(); return; }
        JDialog dlg = spaceDlg = new JDialog(SwingUtilities.getWindowAncestor(this), "Echo and room");
        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        GridBagConstraints gc = new GridBagConstraints();
        gc.insets = new Insets(2, 4, 2, 4); gc.anchor = GridBagConstraints.WEST; gc.fill = GridBagConstraints.HORIZONTAL;
        JCheckBox on = new JCheckBox("on (off: the fixed echo and room every project had)");
        int n = Space.SPECS.length;
        JSlider[] sl = new JSlider[n];
        JLabel[] val = new JLabel[n];
        JComboBox<?>[] note = new JComboBox<?>[2];
        final boolean[] undone = {false}, sync = {false};
        final double[][] shown = {null}, kept = {null}; final double[] seenQ = {0};
        Runnable fromModel = () -> {
            sync[0] = true;
            double[] m = shown[0] = space, a = m != null ? m : kept[0] != null ? kept[0] : Space.defaults();
            if (m != null) kept[0] = m;
            seenQ[0] = hasTempo() ? quarterS() : 0;
            on.setSelected(m != null);
            for (int i = 0; i < n; i++) { sl[i].setValue((int) Math.round(spaceU(i, a[i]) * 1000)); val[i].setText(spaceVal(i, a[i])); sl[i].setEnabled(m != null); }
            for (int i = 0; i < 2; i++) { note[i].setEnabled(m != null && hasTempo()); note[i].setSelectedIndex(hasTempo() ? noteOf(a[i], quarterS()) + 1 : 0); }
            sync[0] = false;
        };
        java.util.function.BiConsumer<Integer, double[]> put = (from, v) -> {   // a preset turns it on
            double[] m = (space != null ? space : kept[0] != null ? kept[0] : Space.defaults()).clone();
            System.arraycopy(v, 0, m, from, v.length);
            setSpace(m); fromModel.run(); repaint();
        };
        gc.gridx = 0; gc.gridy = 0; gc.gridwidth = 4; p.add(on, gc);
        int row = 1;
        for (int i = 0; i < n; i++) {
            final int k = i;
            if (i == 0 || i == Space.ROOM) {
                Object[][] pr = i == 0 ? ECHOES : ROOMS;
                JComboBox<String> preset = new JComboBox<>();
                preset.addItem("preset…");
                for (Object[] x : pr) preset.addItem((String) x[0]);
                preset.addActionListener(e -> {
                    int s = preset.getSelectedIndex();
                    if (sync[0] || s <= 0) return;
                    put.accept(k, k == 0 ? echoPreset(s - 1) : (double[]) pr[s - 1][1]);
                    preset.setSelectedIndex(0);
                });
                gc.gridy = row++; gc.gridx = 0; gc.gridwidth = 1; gc.weightx = 0;
                JLabel h = new JLabel(i == 0 ? "ECHO" : "ROOM"); h.setFont(h.getFont().deriveFont(Font.BOLD));
                p.add(h, gc);
                gc.gridx = 1; gc.gridwidth = 3; p.add(preset, gc);
            }
            gc.gridy = row++; gc.gridwidth = 1; gc.gridx = 0; gc.weightx = 0;
            JLabel lb = new JLabel(SPACE_LABEL[i]); lb.setToolTipText(SPACE_HELP[i]);
            p.add(lb, gc);
            gc.gridx = 1; gc.weightx = 1;
            sl[i] = new JSlider(0, 1000, 0);
            sl[i].setPreferredSize(new Dimension(220, sl[i].getPreferredSize().height));
            sl[i].setToolTipText(SPACE_HELP[i]);
            val[i] = new JLabel("0"); val[i].setPreferredSize(new Dimension(150, 16));
            sl[i].addChangeListener(e -> {
                double[] m = space;
                if (sync[0] || m == null) return;
                if (!undone[0]) { pushUndo(""); undone[0] = true; }
                m[k] = spaceV(k, sl[k].getValue() / 1000.0);
                val[k].setText(spaceVal(k, m[k]));
                if (k < 2) { sync[0] = true; note[k].setSelectedIndex(hasTempo() ? noteOf(m[k], quarterS()) + 1 : 0); sync[0] = false; }
                markEdit(); repaint();
                if (!sl[k].getValueIsAdjusting()) undone[0] = false;
            });
            p.add(sl[i], gc);
            gc.gridx = 2; gc.weightx = 0; p.add(val[i], gc);
            if (i < 2) {
                JComboBox<String> c = new JComboBox<>();
                c.addItem("free");
                for (String s : LENGTH_NAMES) c.addItem(s);
                c.setToolTipText("in time with the song; it follows the tempo (ctrl+T)");
                c.addActionListener(e -> {
                    double[] m = space; int s = c.getSelectedIndex();
                    if (sync[0] || m == null || s <= 0 || !hasTempo()) return;
                    double[] q = m.clone(); q[k] = Math.min(2, NOTE_Q[s - 1] * quarterS());
                    setSpace(q); fromModel.run(); repaint();
                });
                note[i] = c;
                gc.gridx = 3; p.add(c, gc);
            }
        }
        gc.gridx = 0; gc.gridy = row; gc.gridwidth = 4;
        p.add(new JLabel("<html><body style='width:430px;color:#888'>There is one echo and one room, and every sound chooses how much of itself goes in: "
                + "its own <b>echo</b> and <b>reverb</b> sliders. If nothing changes here, nothing is being sent.</body></html>"), gc);
        on.addActionListener(e -> { if (!sync[0]) { setSpace(on.isSelected() ? (kept[0] != null ? kept[0] : Space.defaults()) : null); fromModel.run(); repaint(); } });
        fromModel.run();
        javax.swing.Timer tm = new javax.swing.Timer(100, e -> { if (shown[0] != space || seenQ[0] != (hasTempo() ? quarterS() : 0)) fromModel.run(); });   // an undo, a new tempo
        tm.start();
        dlg.setContentPane(p);
        dlg.pack();
        dlg.setLocationRelativeTo(this);
        dlg.addWindowListener(new WindowAdapter() { @Override public void windowClosed(WindowEvent e) { spaceDlg = null; tm.stop(); } });
        dlg.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        dlg.setFocusableWindowState(false);
        dlg.setVisible(true);
    }

    // ---- the master stage (Master, in the runtime): one for the project, a small window like the compressor's
    volatile double[] master = null;      // null: the old output curve
    volatile int masterAB = 0;            // Engine.masterAB, while the window compares
    JDialog masterDlg;
    static String masterVal(int i, double v) {
        return switch (i) {
            case Master.RATIO -> v <= 1.0001 ? "off" : String.format(Locale.ROOT, "%.1f : 1", v);
            case Master.WARMTH -> String.format(Locale.ROOT, "%.0f%%", 100 * v);
            case Master.GLUE, Master.VOLUME, Master.CEIL -> String.format(Locale.ROOT, "%+.1f dB", v);
            default -> String.format(Locale.ROOT, "%.0f ms", v);
        };
    }
    static boolean masterLog(int i) { return i == Master.ATTACK || i == Master.RELEASE || i == Master.RECOVERY; }
    static final String[] MASTER_LABEL = {"glue from", "glue ratio", "glue attack", "glue release", "volume", "warmth", "ceiling", "recovery"};
    static final String[] MASTER_HELP = {"the level above which the glue turns the whole mix down", "how hard: 1 is off, 2 is gentle, 4 is a lot for a whole mix",
            "how fast it clamps down: 20-30 ms lets the drums through", "how fast it lets go: near the length of a beat it breathes with the song",
            "the whole mix's volume; it also pushes it into the limiter", "how much of the old output curve is mixed in: rounder and dirtier when loud",
            "no sample leaves above it; -1 leaves room for an ogg", "how fast the limiter lets go after a peak: short is louder, too short distorts the bass"};
    /** Turns the master on (as a preset, or the defaults) or off. */
    void setMaster(double[] p) { pushUndo(""); master = p == null ? null : p.clone(); if (p == null) masterAB = 0; markEdit(); }
    void masterDialog() {
        if (masterDlg != null && masterDlg.isDisplayable()) { masterDlg.toFront(); return; }
        JDialog dlg = masterDlg = new JDialog(SwingUtilities.getWindowAncestor(this), "Master: the whole mix");
        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        GridBagConstraints gc = new GridBagConstraints();
        gc.insets = new Insets(2, 4, 2, 4); gc.anchor = GridBagConstraints.WEST; gc.fill = GridBagConstraints.HORIZONTAL;
        JCheckBox on = new JCheckBox("master on (off: the old output curve)");
        JComboBox<String> preset = new JComboBox<>();
        preset.addItem("preset…");
        for (Object[] pr : Master.PRESETS) preset.addItem((String) pr[0]);
        int n = Master.SPECS.length;
        JSlider[] sl = new JSlider[n];
        JLabel[] val = new JLabel[n];
        JLabel meter = new JLabel("glue -     limiter -");
        meter.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        JRadioButton[] ab = {new JRadioButton("the master", true), new JRadioButton("the master, matched"), new JRadioButton("the old curve, matched")};
        final boolean[] undone = {false}, sync = {false};
        final double[][] shown = {null};
        Runnable fromModel = () -> {
            sync[0] = true;
            double[] m = shown[0] = master, a = m != null ? m : Master.defaults();
            on.setSelected(m != null);
            for (int i = 0; i < n; i++) {
                PSpec sp = Master.SPECS[i];
                double u = masterLog(i) ? Math.log(a[i] / sp.min()) / Math.log(sp.max() / sp.min()) : (a[i] - sp.min()) / (sp.max() - sp.min());
                sl[i].setValue((int) Math.round(u * 1000));
                val[i].setText(masterVal(i, a[i]));
                sl[i].setEnabled(m != null);
            }
            for (JRadioButton b : ab) b.setEnabled(m != null);
            ab[masterAB].setSelected(true);
            sync[0] = false;
        };
        gc.gridx = 0; gc.gridy = 0; gc.gridwidth = 3; p.add(on, gc);
        gc.gridy = 1; p.add(preset, gc);
        gc.gridwidth = 1;
        for (int i = 0; i < n; i++) {
            final int k = i;
            gc.gridy = i + 2; gc.gridx = 0; gc.weightx = 0;
            JLabel lb = new JLabel(MASTER_LABEL[i]);
            lb.setToolTipText(MASTER_HELP[i]);
            p.add(lb, gc);
            gc.gridx = 1; gc.weightx = 1;
            sl[i] = new JSlider(0, 1000, 0);
            sl[i].setPreferredSize(new Dimension(220, sl[i].getPreferredSize().height));
            sl[i].setToolTipText(MASTER_HELP[i]);
            val[i] = new JLabel("0");
            val[i].setPreferredSize(new Dimension(64, 16));
            sl[i].addChangeListener(e -> {
                double[] m = master;
                if (sync[0] || m == null) return;
                PSpec sp = Master.SPECS[k];
                double u = sl[k].getValue() / 1000.0;
                double v = masterLog(k) ? sp.min() * Math.pow(sp.max() / sp.min(), u) : sp.min() + (sp.max() - sp.min()) * u;
                if (!undone[0]) { pushUndo(""); undone[0] = true; }
                m[k] = v;
                val[k].setText(masterVal(k, v));
                markEdit(); repaint();
                if (!sl[k].getValueIsAdjusting()) undone[0] = false;   // each drag is its own undo step
            });
            p.add(sl[i], gc);
            gc.gridx = 2; gc.weightx = 0;
            p.add(val[i], gc);
        }
        gc.gridx = 0; gc.gridwidth = 3;
        gc.gridy = n + 2; p.add(meter, gc);
        JPanel abp = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        abp.add(new JLabel("hear"));
        ButtonGroup bg = new ButtonGroup();
        for (int i = 0; i < 3; i++) { final int k = i; bg.add(ab[i]); abp.add(ab[i]); ab[i].addActionListener(e -> { masterAB = k; repaint(); }); }
        gc.gridy = n + 3; p.add(abp, gc);
        JButton sp0 = new JButton("echo and room…"); sp0.addActionListener(e -> spaceDialog());
        gc.gridy = n + 5; p.add(sp0, gc);
        gc.gridy = n + 4;
        p.add(new JLabel("<html><body style='width:380px;color:#888'>The louder of two always seems the better one: <b>matched</b> plays the master and the "
                + "old curve equally loud, so switch between those two to judge the sound. A limiter that dips 1 to 3 dB on the loudest hits is "
                + "working; one that sits at 6 and more is squashing: turn the volume, or the track that sets it off, down.</body></html>"), gc);
        on.addActionListener(e -> { if (!sync[0]) { setMaster(on.isSelected() ? Master.defaults() : null); fromModel.run(); repaint(); } });
        preset.addActionListener(e -> {
            if (sync[0] || preset.getSelectedIndex() <= 0) return;
            setMaster((double[]) Master.PRESETS[preset.getSelectedIndex() - 1][1]);
            sync[0] = true; preset.setSelectedIndex(0); sync[0] = false;
            fromModel.run(); repaint();
        });
        fromModel.run();
        final double[] hold = {0};
        javax.swing.Timer tm = new javax.swing.Timer(60, e -> {
            if (shown[0] != master) fromModel.run();   // an undo, another project
            Engine en = liveEng; Master.State st = en == null ? null : en.masterSt;
            hold[0] = Math.min(st != null && master != null ? st.glue : 0, hold[0] + 0.2);
            meter.setText(master == null ? "glue -     limiter -" : String.format(Locale.ROOT, "glue %5.1f dB     limiter %5.1f dB now, %5.1f at most since play", hold[0], limDb(mLim), limDb(mLimMax)));
        });
        tm.start();
        dlg.setContentPane(p);
        dlg.pack();
        dlg.setLocationRelativeTo(this);
        dlg.addWindowListener(new WindowAdapter() { @Override public void windowClosed(WindowEvent e) { masterDlg = null; masterAB = 0; tm.stop(); repaint(); } });
        dlg.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        dlg.setFocusableWindowState(false);
        dlg.setVisible(true);
    }
    static double limDb(float g) { double d = 20 * Math.log10(Math.max(1e-3, g)); return d > -0.05 ? 0 : d; }

    // ---- a track's equaliser (Eq, in the runtime): its curve over the track's live spectrum, five handles to drag
    volatile double[][] trackEq = new double[TRACKS][];     // null where a track has none
    final HashMap<Integer, JDialog> eqDialogs = new HashMap<>();
    void eqDialog(int tr) {
        JDialog open = eqDialogs.get(tr);
        if (open != null && open.isDisplayable()) { open.toFront(); return; }
        JDialog dlg = new JDialog(SwingUtilities.getWindowAncestor(this), "Equaliser — track " + (tr + 1) + (trackName[tr] != null ? " " + trackName[tr] : ""));
        eqDialogs.put(tr, dlg);
        EqPane pane = new EqPane(this, tr);
        JCheckBox on = new JCheckBox("on", trackEq[tr] != null);
        on.setToolTipText("off and on again to hear what it does; its settings come back");
        on.addActionListener(e -> pane.turn(on.isSelected()));
        JButton flat = new JButton("flat");
        flat.addActionListener(e -> pane.change(Eq.defaults()));
        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
        top.add(on); top.add(flat);
        top.add(new JLabel("drag a handle · wheel: a bell's width · double-click: that band flat"));
        JPanel p = new JPanel(new BorderLayout());
        p.add(top, BorderLayout.NORTH); p.add(pane, BorderLayout.CENTER);
        javax.swing.Timer tm = new javax.swing.Timer(50, e -> { on.setSelected(trackEq[tr] != null); pane.tick(); });
        tm.start();
        dlg.setContentPane(p);
        dlg.pack();
        dlg.setLocationRelativeTo(this);
        dlg.addWindowListener(new WindowAdapter() { @Override public void windowClosed(WindowEvent e) { eqDialogs.remove(tr); tm.stop(); pane.untap(); } });
        dlg.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        dlg.setFocusableWindowState(false);
        dlg.setVisible(true);
    }
    static class EqPane extends JPanel {
        final SfxLab lab; final int tr;
        static final int N = 4096;
        static final double F0 = 25, F1 = 18000, DB = 18;
        static final String[] NAMES = {"low cut", "low shelf", "bell 1", "bell 2", "high shelf"};
        static final int[] FREQ = {Eq.CUT, Eq.LOWF, Eq.B1F, Eq.B2F, Eq.HIGHF}, GAIN = {-1, Eq.LOW, Eq.B1, Eq.B2, Eq.HIGH}, Q = {-1, -1, Eq.B1Q, Eq.B2Q, -1};
        static final Color[] COL = {new Color(150, 150, 150), new Color(240, 130, 90), new Color(240, 200, 90), new Color(110, 210, 140), new Color(110, 170, 250)};
        final double[] specIn = new double[240], specOut = new double[240];
        double[] last;                      // the settings while it is off
        int drag = -1, over = -1; boolean undone;
        Eq.State tapped;
        EqPane(SfxLab lab, int tr) {
            this.lab = lab; this.tr = tr;
            setPreferredSize(new Dimension(640, 330)); setBackground(new Color(14, 14, 16));
            Arrays.fill(specIn, -120); Arrays.fill(specOut, -120);
            MouseAdapter m = new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) {
                    drag = over = near(e.getX(), e.getY()); undone = false;
                    if (drag >= 0 && e.getClickCount() == 2) {
                        double[] p = cur().clone(), d = Eq.defaults();
                        if (drag == 0) p[Eq.CUT] = d[Eq.CUT]; else p[GAIN[drag]] = 0;
                        if (Q[drag] >= 0) p[Q[drag]] = d[Q[drag]];
                        drag = -1; change(p);
                    }
                }
                @Override public void mouseDragged(MouseEvent e) { if (drag >= 0) move(drag, e.getX(), e.getY()); }
                @Override public void mouseReleased(MouseEvent e) { drag = -1; }
                @Override public void mouseMoved(MouseEvent e) { int o = near(e.getX(), e.getY()); if (o != over) { over = o; repaint(); } }
                @Override public void mouseWheelMoved(MouseWheelEvent e) {
                    int b = near(e.getX(), e.getY()); if (b < 0 || Q[b] < 0) return;
                    double[] p = cur().clone();
                    p[Q[b]] = Math.max(0.3, Math.min(8, p[Q[b]] * Math.pow(1.12, -e.getPreciseWheelRotation())));
                    lab.pushUndo("eq q " + tr + " " + b); put(p); over = b;
                }
            };
            addMouseListener(m); addMouseMotionListener(m); addMouseWheelListener(m);
        }
        double[] cur() { double[] p = lab.trackEq[tr]; return p != null ? p : last != null ? last : Eq.defaults(); }
        void put(double[] p) { double[][] a = copyAmps(lab.trackEq); a[tr] = p; lab.trackEq = a; lab.markEdit(); lab.repaint(); repaint(); }
        void change(double[] p) { lab.pushUndo(""); put(p); }
        void turn(boolean on) {
            if (on == (lab.trackEq[tr] != null)) return;
            double[] p = cur();
            if (!on) last = p;
            change(on ? p.clone() : null);
        }
        int plotH() { return getHeight() - 22; }
        double xOf(double hz) { return getWidth() * Math.log(hz / F0) / Math.log(F1 / F0); }
        double hzOf(double x) { return F0 * Math.pow(F1 / F0, x / getWidth()); }
        double yOf(double db) { return plotH() * (0.5 - db / (2 * DB)); }
        Point handle(double[] p, int b) {
            if (b == 0) return new Point((int) Math.max(8, xOf(Math.max(F0, p[Eq.CUT]))), (int) yOf(-14));
            return new Point((int) xOf(p[FREQ[b]]), (int) yOf(p[GAIN[b]]));
        }
        int near(int x, int y) {
            double[] p = cur(); int best = -1; double bd = 18 * 18;
            for (int b = 0; b < 5; b++) { Point h = handle(p, b); double d = h.distanceSq(x, y); if (d < bd) { bd = d; best = b; } }
            return best;
        }
        void move(int b, int x, int y) {
            double[] p = cur().clone();
            PSpec f = Eq.SPECS[FREQ[b]];
            p[FREQ[b]] = b == 0 && x < 10 ? 20 : Math.max(f.min(), Math.min(f.max(), hzOf(x)));
            if (b > 0) { double db = (0.5 - y / (double) plotH()) * 2 * DB; p[GAIN[b]] = Math.abs(db) < 0.25 ? 0 : Math.max(-15, Math.min(15, db)); }
            if (!undone) { lab.pushUndo(""); undone = true; }
            put(p);
        }
        void untap() { if (tapped != null) { tapped.tapOut = null; tapped.tapIn = null; tapped = null; } }
        void tick() {
            Engine e = lab.liveEng; Eq.State s = e == null || lab.trackEq[tr] == null ? null : e.eqSt[tr];
            if (s != tapped) { untap(); tapped = s; }
            if (s != null && s.tapIn == null) { s.tapOut = new float[N]; s.tapPos = 0; s.tapIn = new float[N]; }
            boolean live = s != null && lab.playing;
            spectrum(live ? s.tapIn : null, s == null ? 0 : s.tapPos, specIn);
            spectrum(live ? s.tapOut : null, s == null ? 0 : s.tapPos, specOut);
            repaint();
        }
        /** The spectrum of a ring into third-octave-smooth columns, falling back slowly so it can be read. */
        void spectrum(float[] ring, int pos, double[] col) {
            double[] re = new double[N], im = new double[N];
            if (ring != null) for (int i = 0; i < N; i++) re[i] = ring[(pos + i) % N] * (0.5 - 0.5 * Math.cos(2 * Math.PI * i / N));
            if (ring != null) fft(re, im);
            for (int c = 0; c < col.length; c++) {
                double v = -120;
                if (ring != null) {
                    double hz = F0 * Math.pow(F1 / F0, (c + 0.5) / col.length), a = hz / 1.09 * N / SR, b = hz * 1.09 * N / SR;
                    int k0 = Math.max(1, (int) Math.round(a)), k1 = Math.min(N / 2 - 1, Math.max(k0, (int) Math.round(b)));
                    double sum = 0; for (int k = k0; k <= k1; k++) sum += re[k] * re[k] + im[k] * im[k];
                    v = 10 * Math.log10(sum / ((double) N * N) * 8 + 1e-12);
                }
                col[c] = v > col[c] ? col[c] + (v - col[c]) * 0.6 : Math.max(v, col[c] - 1.6);
            }
        }
        static void fft(double[] re, double[] im) {
            int n = re.length;
            for (int i = 1, j = 0; i < n; i++) {
                int bit = n >> 1; for (; (j & bit) != 0; bit >>= 1) j ^= bit; j ^= bit;
                if (i < j) { double t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t; }
            }
            for (int len = 2; len <= n; len <<= 1)
                for (int k = 0; k < len / 2; k++) {
                    double c = Math.cos(-2 * Math.PI * k / len), s = Math.sin(-2 * Math.PI * k / len);
                    for (int i = k; i < n; i += len) {
                        int j = i + len / 2;
                        double x = re[j] * c - im[j] * s, y = re[j] * s + im[j] * c;
                        re[j] = re[i] - x; im[j] = im[i] - y; re[i] += x; im[i] += y;
                    }
                }
        }
        void shape(Graphics2D g, double[] col, Color fill, Color edge) {
            java.awt.geom.Path2D.Double path = new java.awt.geom.Path2D.Double();
            int h = plotH(), w = getWidth();
            path.moveTo(0, h);
            for (int c = 0; c < col.length; c++) path.lineTo((c + 0.5) * w / col.length, h - Math.max(0, (col[c] + 80) / 70) * h);   // -80 .. -10 dB
            path.lineTo(w, h); path.closePath();
            if (fill != null) { g.setColor(fill); g.fill(path); }
            if (edge != null) { g.setColor(edge); g.draw(path); }
        }
        @Override protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            Graphics2D g = (Graphics2D) g0;
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth(), h = plotH(); boolean on = lab.trackEq[tr] != null; double[] p = cur();
            g.clipRect(0, 0, w, getHeight());
            shape(g, specIn, null, new Color(90, 90, 90));
            shape(g, specOut, new Color(60, 130, 110, 110), null);
            g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 10));
            for (int hz : new int[]{50, 100, 200, 500, 1000, 2000, 5000, 10000}) {
                int x = (int) xOf(hz);
                g.setColor(new Color(42, 42, 46)); g.drawLine(x, 0, x, h);
                g.setColor(Color.GRAY); g.drawString(hz >= 1000 ? hz / 1000 + "k" : "" + hz, x + 3, h - 4);
            }
            for (int db = -12; db <= 12; db += 6) {
                int y = (int) yOf(db);
                g.setColor(db == 0 ? new Color(80, 80, 84) : new Color(34, 34, 38)); g.drawLine(0, y, w, y);
                g.setColor(Color.GRAY); g.drawString((db > 0 ? "+" : "") + db, 3, y - 2);
            }
            java.awt.geom.Path2D.Double c = new java.awt.geom.Path2D.Double();
            for (int x = 0; x <= w; x += 2) { double y = yOf(Math.max(-40, Eq.response(p, hzOf(x)))); if (x == 0) c.moveTo(x, y); else c.lineTo(x, y); }
            g.setStroke(new BasicStroke(2f)); g.setColor(on ? Color.WHITE : new Color(110, 110, 110)); g.draw(c); g.setStroke(new BasicStroke(1f));
            for (int b = 0; b < 5; b++) {
                Point q = handle(p, b);
                g.setColor(COL[b]); int r = b == over || b == drag ? 8 : 6;
                g.fillOval(q.x - r, q.y - r, 2 * r, 2 * r);
                g.setColor(Color.BLACK); g.drawString(b == 0 ? "c" : "" + b, q.x - 3, q.y + 4);
            }
            g.setColor(new Color(26, 26, 28)); g.fillRect(0, h, w, getHeight() - h);
            int b = drag >= 0 ? drag : over;
            g.setColor(b >= 0 ? COL[b] : Color.GRAY);
            g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            g.drawString(b < 0 ? (on ? "grey: the track before · green: after" : "off · drag a handle to start") : text(p, b), 8, getHeight() - 7);
        }
        static String text(double[] p, int b) {
            double f = p[FREQ[b]];
            String hz = f >= 1000 ? String.format(Locale.ROOT, "%.2f kHz", f / 1000) : String.format(Locale.ROOT, "%.0f Hz", f);
            if (b == 0) return "low cut  " + (f <= 20.01 ? "off" : hz);
            return NAMES[b] + "  " + hz + String.format(Locale.ROOT, "  %+.1f dB", p[GAIN[b]]) + (Q[b] >= 0 ? String.format(Locale.ROOT, "  q %.1f", p[Q[b]]) : "");
        }
    }

    /** What a project's mix goes through besides its clips: everything a render needs from the file. */
    record Chain(double[][] amps, double[][] comps, double[][] eqs, Curve.Lane[][] faders, double[] master, double[] space) {
        static final Chain NONE = new Chain(null, null, null, null, null, null);
        static Chain of(List<String> lines) {
            return new Chain(Amp.parse(lines), Comp.parse(lines), Eq.parse(lines), Curve.faders(SfxFormat.parseLanes(lines)), Master.parse(lines), Space.parse(lines));
        }
        void into(Engine e) { e.amps = amps; e.comps = comps; e.eqs = eqs; e.faders = faders; e.master = master; e.space = space; }
    }
    /** The project's as it stands, copied: edits while a render runs don't reach it. */
    Chain chain() { return new Chain(copyAmps(trackAmp), copyAmps(trackComp), copyAmps(trackEq), trackFaders, master == null ? null : master.clone(), space == null ? null : space.clone()); }

    // ---- the guitarist on a track (Guitarist, in the runtime): a small window like the amp's, never taking the keyboard
    final HashMap<Integer, JDialog> guitarDialogs = new HashMap<>();
    void guitarDialog(int tr) {
        JDialog open = guitarDialogs.get(tr);
        if (open != null && open.isDisplayable()) { open.toFront(); return; }
        JDialog dlg = new JDialog(SwingUtilities.getWindowAncestor(this), "Guitarist — track " + (tr + 1) + (trackName[tr] != null ? " " + trackName[tr] : ""));
        guitarDialogs.put(tr, dlg);
        JPanel p = new JPanel(new GridBagLayout());
        p.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        GridBagConstraints gc = new GridBagConstraints();
        gc.insets = new Insets(2, 4, 2, 4); gc.anchor = GridBagConstraints.WEST; gc.fill = GridBagConstraints.HORIZONTAL;
        JCheckBox on = new JCheckBox("guitarist on (plays the track's notes as a guitarist would)", trackGuitar[tr] != null);
        int n = Guitarist.SPECS.length;
        JSlider[] sl = new JSlider[n];
        JLabel[] val = new JLabel[n];
        JComboBox<String> pattern = new JComboBox<>(Guitarist.PATTERN_NAMES), tuning = new JComboBox<>(Guitarist.TUNING_NAMES);
        final boolean[] undone = {false}, sync = {false};
        Runnable before = () -> { if (!undone[0]) { pushUndo(""); undone[0] = true; } };
        Runnable edited = () -> { markEdit(); repaint(); };
        String[] units = {" ms", "", "", "", "", "", " beat", "", ""};
        Runnable fromModel = () -> {
            sync[0] = true;
            double[] a = trackGuitar[tr] != null ? trackGuitar[tr] : Guitarist.defaults();
            for (int i = 0; i < n; i++) {
                if (i == Guitarist.PATTERN) { pattern.setSelectedIndex((int) Math.round(a[i])); continue; }
                if (i == Guitarist.TUNING) { tuning.setSelectedIndex((int) Math.round(a[i])); continue; }
                PSpec sp = Guitarist.SPECS[i];
                sl[i].setValue((int) Math.round((a[i] - sp.min()) / (sp.max() - sp.min()) * 1000));
                val[i].setText(fmtNum(Math.round(a[i] * 100) / 100.0) + units[i]);
            }
            boolean live = trackGuitar[tr] != null;
            for (int i = 0; i < n; i++) if (sl[i] != null) sl[i].setEnabled(live);
            pattern.setEnabled(live); tuning.setEnabled(live);
            sync[0] = false;
        };
        gc.gridx = 0; gc.gridy = 0; gc.gridwidth = 3; p.add(on, gc);
        gc.gridwidth = 1;
        String[] help = {"time between strings in a strummed chord", "pendulum: down on the beat, up between; downs: every chord a down-stroke",
                "how much quieter each string of a strum is than the one before", "0: as written; 1: notes ring until their string plays again",
                "a muted strum (chk) where a chord lets go before the next", "the open strings the notes are fitted to",
                "0: every note picked. Above: single notes this close together (0.25: sixteenths and faster) on one string are hammered on, not picked; chords, new strings and repeated notes stay picked",
                "plucks with a pick pos. 0: the pick at pick pos of the sounding string, the same harmonics loud on every note. 1: the picking hand stays put (pick pos of the open string): higher frets are picked further along the string, so the tone moves with the fret",
                "plucks with a pick pos: the picking hand drifts along the string over a few bars and lands a little differently each stroke"};
        for (int i = 0; i < n; i++) {
            final int k = i;
            gc.gridy = i + 1; gc.gridx = 0; gc.weightx = 0;
            JLabel lb = new JLabel(Guitarist.key(i));
            lb.setToolTipText(help[i]);
            p.add(lb, gc);
            gc.gridx = 1; gc.weightx = 1;
            if (Guitarist.discrete(i)) {
                JComboBox<String> cb = i == Guitarist.PATTERN ? pattern : tuning;
                cb.setToolTipText(help[i]);
                cb.addActionListener(e -> {
                    if (sync[0] || trackGuitar[tr] == null) return;
                    before.run(); trackGuitar[tr][k] = cb.getSelectedIndex(); edited.run();
                });
                p.add(cb, gc);
                continue;
            }
            sl[i] = new JSlider(0, 1000, 0);
            sl[i].setPreferredSize(new Dimension(220, sl[i].getPreferredSize().height));
            sl[i].setToolTipText(help[i]);
            val[i] = new JLabel("0");
            val[i].setPreferredSize(new Dimension(54, 16));
            sl[i].addChangeListener(e -> {
                if (sync[0] || trackGuitar[tr] == null) return;
                PSpec sp = Guitarist.SPECS[k];
                double v = sp.min() + (sp.max() - sp.min()) * sl[k].getValue() / 1000.0;
                before.run();
                trackGuitar[tr][k] = v;
                val[k].setText(fmtNum(Math.round(v * 100) / 100.0) + units[k]);
                edited.run();
            });
            p.add(sl[i], gc);
            gc.gridx = 2; gc.weightx = 0;
            p.add(val[i], gc);
        }
        gc.gridy = n + 1; gc.gridx = 0; gc.gridwidth = 3;
        p.add(new JLabel("<html><body style='width:300px;color:#888'>Write chords as stacked notes in the piano roll: the "
                + "guitarist fits them to strings, strums them, and lets a new note on a string cut the old one. The timeline "
                + "keeps the notes as you wrote them.</body></html>"), gc);
        on.addActionListener(e -> {
            if (sync[0]) return;
            before.run();
            double[][] a = copyAmps(trackGuitar);
            a[tr] = on.isSelected() ? Guitarist.defaults() : null;
            trackGuitar = a;
            edited.run();
            fromModel.run();
        });
        fromModel.run();
        dlg.setContentPane(p);
        dlg.pack();
        dlg.setLocationRelativeTo(this);
        dlg.addWindowListener(new WindowAdapter() { @Override public void windowClosed(WindowEvent e) { guitarDialogs.remove(tr); } });
        dlg.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        dlg.setFocusableWindowState(false);
        dlg.setVisible(true);
    }

    static double[][] copyAmps(double[][] a) {
        double[][] o = new double[TRACKS][];
        if (a != null) for (int i = 0; i < Math.min(TRACKS, a.length); i++) if (a[i] != null) o[i] = a[i].clone();
        return o;
    }

    String projectText() {
        StringBuilder sb = new StringBuilder("# SfxLab project v2: clip name type track start dur seed key=value...\n");
        sb.append("loop ").append(loopOn ? 1 : 0).append('\n');
        sb.append(String.format(Locale.ROOT, "root %.4f%n", rootHz));
        sb.append(musicLines());
        for (int i = 0; i < nTracks; i++)
            sb.append(String.format(Locale.ROOT, "track %d %.3f %d%s%n", i, trackVol[i], mute[i] ? 1 : 0,
                    trackName[i] != null ? " name=" + trackName[i] : ""));   // the runtime reads the first three fields only
        double[][] amps = trackAmp;
        for (int i = 0; i < TRACKS; i++) if (amps[i] != null) sb.append(Amp.line(i, amps[i]));
        double[][] cps = trackComp;
        for (int i = 0; i < TRACKS; i++) if (cps[i] != null) sb.append(Comp.line(i, cps[i]));
        double[][] eqs = trackEq;
        for (int i = 0; i < TRACKS; i++) if (eqs[i] != null) sb.append(Eq.line(i, eqs[i]));
        double[] ms = master;
        if (ms != null) sb.append(Master.line(ms));
        double[] spc = space;
        if (spc != null) sb.append(Space.line(spc));
        double[][] gts = trackGuitar;
        for (int i = 0; i < TRACKS; i++) if (gts[i] != null) sb.append(Guitarist.line(i, gts[i]));
        for (Marker m : markers) sb.append(String.format(Locale.ROOT, "marker %.4f %s%n", m.t, m.name));
        VideoRef v = video;
        if (v != null) sb.append(String.format(Locale.ROOT, "video %.4f %s%n", v.start, v.path));
        for (Curve.Lane l : lanes) sb.append(l.line());
        for (Clip in : insts.values()) sb.append(instLine(in));
        synchronized (lock) {
            for (Clip c : clips) { Clip in = instOf(c); sb.append(in != null ? noteLine(c, in) : clipLine(c)); }
        }
        return sb.toString();
    }

    /** The non-clip lines of a project: markers and the video reference
     *  (videoOut = {path, start}; path stays null when there is none). */
    static void parseExtras(Path f, List<Marker> markersOut, String[] videoOut, double[] rootOut) throws IOException {
        for (String line : Files.readAllLines(f)) {
            String[] t = line.trim().split("\\s+", 3);
            if (t.length >= 2 && t[0].equals("root")) { if (rootOut != null) rootOut[0] = Double.parseDouble(t[1]); continue; }
            if (t.length < 3) continue;
            if (t[0].equals("marker")) markersOut.add(new Marker(Double.parseDouble(t[1]), t[2]));
            else if (t[0].equals("video")) { videoOut[0] = t[2]; videoOut[1] = t[1]; }
        }
    }
    void loadExtras(Path f) throws IOException {
        ArrayList<Marker> ms = new ArrayList<>();
        String[] vid = new String[2];
        double[] rt = {ROOT_DEFAULT};
        parseExtras(f, ms, vid, rt);
        loadMusic(Files.readAllLines(f));
        lanes.clear(); lanes.addAll(SfxFormat.parseLanes(Files.readAllLines(f)));
        selLanes.clear(); openStrip = -1;
        trackFaders = Curve.faders(lanes); fitTracks(); curvesChanged(); clampTrackScroll();
        rootHz = rt[0] > 0 ? rt[0] : ROOT_DEFAULT;
        markers.clear(); markers.addAll(ms);
        if (vid[0] == null) { video = null; return; }
        double st = Double.parseDouble(vid[1]);
        VideoRef cur = video;
        if (cur != null && cur.path.toString().equals(vid[0])) { cur.start = st; return; }
        attachVideo(Paths.get(vid[0]), st, false);
    }


    // =====================================================================
    // Music: tempo, grid, loop region, metronome, instruments
    // =====================================================================
    // Everything here lives in SfxLab and the project file only. Clips stay in seconds and every note is a whole clip
    // by the time anything renders it, so the runtime (engine, format, the mod) never sees a tempo or an instrument.

    /** Tempo: `tempo <bpm> <num>/<den>` in the project; 0 bpm = none (the ruler counts seconds, G snaps to 50 ms, as
     *  always). A beat is 60/bpm s, the meter's denominator note; a bar is `num` beats, and bar 1 starts at 0 s. */
    volatile double bpm = 0;
    int meterNum = 4, meterDen = 4;
    /** The grid G cycles through, in beats: 0 = off, -1 = a bar. */
    static final double[] GRID_BEATS = {0, -1, 1, 0.5, 1.0 / 3, 0.25, 1.0 / 6, 0.125};
    int gridIdx = 5;                 // a quarter beat: 1/16 in 4/4
    double loopA = 0, loopB = 0;     // the loop region (s); loopB <= loopA = none, and L loops the whole timeline
    volatile boolean metronome = false;
    double loopAnchor = 0;
    Rectangle editTgtRect = null;   // the panel header's "edits go to" toggle, where it was last painted

    boolean hasTempo() { return bpm > 0; }
    double beatS() { return 60.0 / bpm; }
    double barS() { return beatS() * meterNum; }
    boolean loopRegion() { return loopB > loopA + 1e-6; }
    /** The grid step in seconds at a grid index (0 when off). */
    double gridS(int idx) {
        double g = GRID_BEATS[idx];
        return g == 0 ? 0 : g < 0 ? barS() : g * beatS();
    }
    /** The grid's name as a note value: with a quarter-note beat, half a beat is 1/8, a third 1/8T. */
    String gridName(int idx) {
        double g = GRID_BEATS[idx];
        if (g == 0) return "off";
        if (g < 0) return "bar";
        double d = meterDen / g;   // the note value's denominator
        if (Math.abs(d - Math.rint(d)) < 1e-9 && Integer.bitCount((int) Math.rint(d)) == 1) return "1/" + (int) Math.rint(d);
        double tr = d * 2 / 3;     // a triplet of the next value up
        return Math.abs(tr - Math.rint(tr)) < 1e-9 ? "1/" + (int) Math.rint(tr) + "T" : String.format(Locale.ROOT, "%.3g beat", g);
    }
    /** bar.beat.sixteenth, 1-based (the sixteenth is a quarter of a beat), the way a DAW counts. */
    String barBeat(double t) {
        double b = t / beatS();
        long beat = (long) Math.floor(b + 1e-6);
        int sub = (int) Math.floor((b - beat) * 4 + 1e-6);
        long bar = Math.floorDiv(beat, meterNum);
        return (bar + 1) + "." + (Math.floorMod(beat, meterNum) + 1) + "." + (sub + 1);
    }
    /** A length in beats, or bars when it is whole bars. */
    String beatsLen(double s) {
        double b = s / beatS();
        if (b >= meterNum && Math.abs(b / meterNum - Math.rint(b / meterNum)) < 1e-3)
            return fmtNum(Math.rint(b / meterNum)) + (Math.rint(b / meterNum) == 1 ? " bar" : " bars");
        return String.format(Locale.ROOT, "%s beat%s", fmtNum(Math.round(b * 1000) / 1000.0), Math.abs(b - 1) < 1e-3 ? "" : "s");
    }

    /** The project's tempo and loop region lines (absent from projects that have neither, which save as before). */
    void loadMusic(List<String> lines) {
        trackAmp = Amp.parse(lines);
        trackComp = Comp.parse(lines);
        trackEq = Eq.parse(lines);
        space = Space.parse(lines);
        master = Master.parse(lines); if (master == null) masterAB = 0;
        trackGuitar = Guitarist.parse(lines);
        nTracks = MIN_TRACKS;   // as many as the file has `track` lines for (fitTracks: and as its clips need)
        for (String line : lines) {
            String[] t = line.trim().split("\\s+");
            if (t.length > 3 && t[0].equals("track")) try { nTracks = Math.max(nTracks, Math.min(TRACKS, Integer.parseInt(t[1]) + 1)); } catch (NumberFormatException ignored) {}
        }
        bpm = 0; meterNum = 4; meterDen = 4; loopA = loopB = 0; scaleIdx = 0; scaleTonic = 9;
        Arrays.fill(trackName, null);
        Arrays.fill(pads, null); jamKeys = null; jamC = 3;
        Arrays.fill(hotbar, null); hotbarSet = false;
        projKitLines.clear();
        for (String line : lines) if (line.trim().startsWith("kit ")) projKitLines.add(line.trim());
        projLayerLines.clear();
        for (String line : lines) if (line.trim().startsWith("layers ")) projLayerLines.add(line.trim().replaceAll("\\s+", " "));
        chokeGroups.clear();
        for (String line : lines) {
            String[] t = line.trim().split("\\s+");
            if (t.length >= 2 && t[0].equals("choke")) chokeGroups.add(new LinkedHashSet<>(Arrays.asList(t).subList(1, t.length)));
        }
        refreshKits();
        for (String line : lines) {
            String[] t = line.trim().split("\\s+");
            if (t.length >= 5 && t[0].equals("track"))
                for (int j = 4; j < t.length; j++)
                    if (t[j].startsWith("name=")) try { int ti = Integer.parseInt(t[1]); if (ti >= 0 && ti < TRACKS) trackName[ti] = t[j].substring(5); } catch (NumberFormatException ignored) {}
            if (t.length >= 2 && t[0].equals("tempo")) {
                try {
                    bpm = Math.max(0, Double.parseDouble(t[1]));
                    if (t.length >= 3 && t[2].matches("\\d+/\\d+")) {
                        String[] m = t[2].split("/");
                        meterNum = Math.max(1, Integer.parseInt(m[0])); meterDen = Math.max(1, Integer.parseInt(m[1]));
                    }
                } catch (NumberFormatException ignored) {}
            } else if (t.length >= 3 && t[0].equals("scale")) {
                try { scaleTonic = Math.floorMod(Integer.parseInt(t[1]), 12); scaleIdx = Math.max(0, Arrays.asList(SCALE_NAMES).indexOf(t[2])); } catch (NumberFormatException ignored) {}
            } else if (t.length >= 2 && t[0].equals("pads")) {
                for (int j = 1; j < t.length && j <= NPADS; j++) pads[j - 1] = t[j].equals("-") ? null : t[j];
            } else if (t.length >= 2 && t[0].equals("hotbar")) {
                hotbarSet = true;
                for (int j = 1; j < t.length && j <= HOT; j++) hotbar[j - 1] = t[j].equals("-") ? null : t[j];
            } else if (t.length >= 2 && t[0].equals("jamkeys")) {
                jamKeys = t[1];
                if (t.length >= 3) try { jamC = Integer.parseInt(t[2]); } catch (NumberFormatException ignored) {}
            } else if (t.length >= 3 && t[0].equals("loopr")) {
                try { loopA = Double.parseDouble(t[1]); loopB = Double.parseDouble(t[2]); } catch (NumberFormatException ignored) {}
            }
        }
    }
    String musicLines() {
        StringBuilder sb = new StringBuilder();
        if (hasTempo()) sb.append(String.format(Locale.ROOT, "tempo %s %d/%d%n", fmtNum(Math.round(bpm * 1000) / 1000.0), meterNum, meterDen));
        if (loopRegion()) sb.append(String.format(Locale.ROOT, "loopr %.4f %.4f%n", loopA, loopB));
        if (scaleIdx != 0) sb.append("scale ").append(scaleTonic).append(' ').append(SCALE_NAMES[scaleIdx]).append('\n');
        if (Arrays.stream(pads).anyMatch(Objects::nonNull)) {
            sb.append("pads");
            for (String pd : pads) sb.append(' ').append(pd == null ? "-" : pd);
            sb.append('\n');
        }
        if (hotbarSet) {
            sb.append("hotbar");
            for (String hb : hotbar) sb.append(' ').append(hb == null ? "-" : hb);
            sb.append('\n');
        }
        if (jamKeys != null) sb.append("jamkeys ").append(jamKeys).append(' ').append(jamC).append('\n');
        for (String k : projKitLines) sb.append(k).append('\n');
        for (String k : projLayerLines) sb.append(k).append('\n');
        for (var gr : chokeGroups) sb.append("choke ").append(String.join(" ", gr)).append('\n');
        return sb.toString();
    }


    // ---- the hotbar (2026-12-15): nine slots in the top bar, each an instrument of the project (a drum: all its
    //      layers). The number keys 1-9 place the slot's instrument at the playhead on the selected track, as a
    //      double-click places the current one (in the piano roll they only make it current); shift+number pins the
    //      current instrument to that slot. A click on a slot makes it current and plays it; right-click changes it.
    //      Without a `hotbar` line (lab-only, the runtime skips it) the slots show the project's first nine instruments.
    static final int HOT = 9;
    final String[] hotbar = new String[HOT];
    boolean hotbarSet = false;
    /** What the slots hold: the pinned instruments, or the project's first nine (a drum once, by its head). */
    String[] hotSlots() {
        if (hotbarSet) return hotbar;
        String[] out = new String[HOT];
        int k = 0;
        for (String n : insts.keySet()) {
            if (k >= HOT) break;
            String h = drumHead(n);
            if (h == null || h.equals(n)) out[k++] = n;
        }
        return out;
    }
    /** Pins `unit` (null: empties the slot); the hotbar becomes explicit from then on. */
    void pinHot(int k, String unit) {
        if (!hotbarSet) { System.arraycopy(hotSlots(), 0, hotbar, 0, HOT); hotbarSet = true; }
        if (unit != null) for (int i = 0; i < HOT; i++) if (unit.equals(hotbar[i])) hotbar[i] = null;   // one slot per instrument
        hotbar[k] = unit;
        markQuietEdit();
        toast(unit == null ? "slot " + (k + 1) + " emptied" : unit + " on slot " + (k + 1) + " — " + (k + 1) + " places it at the playhead");
    }
    /** A new instrument (from the bank) takes the first free slot of a pinned hotbar; an automatic one shows it anyway. */
    void offerHot(String unit) {
        if (!hotbarSet || unit == null) return;
        for (String h : hotbar) if (unit.equals(h)) return;
        for (int i = 0; i < HOT; i++) if (hotbar[i] == null) { hotbar[i] = unit; markQuietEdit(); return; }
    }
    /** The number keys on the timeline. */
    void hotKey(int k, boolean shift) {
        if (shift) {
            String u = curInst != null && insts.containsKey(curInst) ? swapUnit(curInst) : null;
            if (u == null) toast("no current instrument to pin — click a note of one, or Q to browse the bank");
            else pinHot(k, u);
            return;
        }
        String u = hotSlots()[k];
        if (u == null) { toast("slot " + (k + 1) + " is empty — shift+" + (k + 1) + " pins the current instrument, Q browses the bank"); return; }
        if (!insts.containsKey(u)) { toast(u + " isn't in this project any more — right-click slot " + (k + 1) + " to change it"); return; }
        curInst = u;
        if (inRoll()) { toast(u + " — click in the roll to place it"); return; }
        showTrack(selTrack);
        placeNote(selTrack, playPos);
    }
    /** Plays an instrument as it would sound placed (a drum: every layer). */
    void auditionInst(String unit) {
        Clip in = insts.get(unit);
        if (in == null) return;
        String h = drumHead(unit);
        List<String> names = h == null ? List.of(unit) : drumNames(h, insts.keySet());
        ArrayList<Clip> cs = new ArrayList<>();
        for (String n : names) {
            Clip li = insts.get(n);
            Clip c = twin(li);
            Double lp = lastPitch.get(n);
            if (lp != null) c.p[P_PITCH] = lp;
            c.dur = li.dur > 0 ? Math.min(li.dur, 2.5) : 0.8;
            cs.add(c);
        }
        boolean was = auditionOn;
        auditionOn = true;
        if (cs.size() > 1 || playing) auditionHit(cs); else audition(cs.get(0));
        auditionOn = was;
    }
    /** A slot's menu: pin any of the project's instruments, empty it, or go back to the automatic hotbar. */
    void hotMenu(int k, int x, int y) {
        JPopupMenu m = new JPopupMenu();
        String cur = hotSlots()[k];
        JMenuItem hd = new JMenuItem("slot " + (k + 1) + " plays:");
        hd.setEnabled(false);
        m.add(hd);
        int shown = 0;
        for (String n : insts.keySet()) {
            String h = drumHead(n);
            if (h != null && !h.equals(n)) continue;
            int nl = h != null ? drumNames(h, insts.keySet()).size() : 1;
            JCheckBoxMenuItem it = new JCheckBoxMenuItem(n + "  (" + (nl > 1 ? (drummy(n) ? "drum" : nl + " layers") : TYPE_NAMES[insts.get(n).type]) + ")", n.equals(cur));
            it.addActionListener(ev -> pinHot(k, n));
            m.add(it);
            if (++shown >= 30) { m.add(item("more: the instrument browser…  (Q)", () -> showInstBrowser(true))); break; }
        }
        if (insts.isEmpty()) { JMenuItem e = new JMenuItem("no instruments in this project yet"); e.setEnabled(false); m.add(e); }
        m.addSeparator();
        if (curInst != null && insts.containsKey(curInst)) m.add(item("pin the current instrument (" + swapUnit(curInst) + ")  (shift+" + (k + 1) + ")", () -> pinHot(k, swapUnit(curInst))));
        if (cur != null) m.add(item("empty this slot", () -> pinHot(k, null)));
        m.add(item("add from the bank…  (Q)", () -> showInstBrowser(true)));
        if (hotbarSet) m.add(item("automatic: the project's first nine instruments", () -> { hotbarSet = false; Arrays.fill(hotbar, null); markQuietEdit(); toast("the hotbar follows the project's instruments"); }));
        pop(m, this, x, y);
    }

    // ---- the top bar on the timeline: the hotbar, the six primitives (a fresh clip of each at the playhead; tones and
    //      noise have flavours: the old palette presets) and the file menu, export and save
    static final int[] PRIMS = {1, 11, 3, 9, 10, 0, 8};                   // PALETTE indices: tones, osc, noise, pluck, arc, cloud, sparkle
    static final String[] PRIM_LABELS = {"tones", "osc", "noise", "pluck", "arc", "cloud", "spark"};
    static final int[][] FLAVOURS = {{1, 2, 4, 5, 6}, {}, {3, 7}, {}, {}, {}, {}}; // tones: sub, riser, downer, zap; noise: woosh
    Rectangle primRect(int i) {
        int x0 = actRect(0).x - 14 - PRIMS.length * 52;
        return new Rectangle(x0 + i * 52, paletteY(), 48, 24);
    }
    Rectangle hotRect(int k) {
        int x0 = 12, room = primRect(0).x - 16 - x0;
        int sw = Math.max(40, room / HOT);
        return new Rectangle(x0 + k * sw, paletteY(), sw - 4, 24);
    }
    void flavourMenu(int i, int x, int y) {
        JPopupMenu m = new JPopupMenu();
        for (int pi : FLAVOURS[i].length > 0 ? FLAVOURS[i] : new int[]{PRIMS[i]})
            m.add(item(PALETTE[pi].label() + (pi == PRIMS[i] ? "  (click)" : ""), () -> addFromPalette(pi)));
        pop(m, this, x, y);
    }
    /** A press in the top bar on the timeline; true when it took it. */
    boolean topBarPress(MouseEvent e, int mx, int my) {
        boolean right = SwingUtilities.isRightMouseButton(e);
        for (int k = 0; k < HOT; k++) {
            if (!hotRect(k).contains(mx, my)) continue;
            String u = hotSlots()[k];
            if (right || u == null) { hotMenu(k, mx, my); return true; }
            if (!insts.containsKey(u)) { toast(u + " isn't in this project any more — right-click the slot to change it"); return true; }
            curInst = u;
            auditionInst(u);
            toast(u + " — double-click a track to place it, or " + (k + 1) + " at the playhead");
            return true;
        }
        for (int i = 0; i < PRIMS.length; i++) {
            if (!primRect(i).contains(mx, my)) continue;
            if (right) flavourMenu(i, mx, my); else addFromPalette(PRIMS[i]);
            return true;
        }
        return false;
    }
    void paintTopBar(Graphics2D g) {
        g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        FontMetrics fm = g.getFontMetrics();
        String[] hs = hotSlots();
        for (int k = 0; k < HOT; k++) {
            Rectangle r = hotRect(k);
            String u = hs[k];
            Clip in = u != null ? insts.get(u) : null;
            boolean cur = u != null && curInst != null && u.equals(swapUnit(curInst));
            if (in == null) {
                g.setColor(new Color(70, 70, 70));
                g.drawRect(r.x, r.y, r.width, r.height);
                String lb = (k + 1) + (u != null ? " " + u : "");
                g.setColor(u != null ? new Color(120, 90, 90) : new Color(90, 90, 90));
                g.drawString(fitText(fm, lb, r.width - 8), r.x + 5, r.y + 16);
                continue;
            }
            Color tc = drumHead(u) != null && drummy(u) ? TYPE_COLORS[NOISE] : TYPE_COLORS[in.type];
            g.setColor(new Color(tc.getRed(), tc.getGreen(), tc.getBlue(), cur ? 90 : 34));
            g.fillRect(r.x, r.y, r.width, r.height);
            g.setColor(cur ? Color.WHITE : new Color(tc.getRed(), tc.getGreen(), tc.getBlue(), 150));
            g.drawRect(r.x, r.y, r.width, r.height);
            g.setColor(cur ? Color.WHITE : new Color(225, 225, 225));
            g.drawString(fitText(fm, (k + 1) + " " + u, r.width - 8), r.x + 5, r.y + 16);
        }
        for (int i = 0; i < PRIMS.length; i++) {
            Rectangle r = primRect(i);
            Color tc = TYPE_COLORS[PALETTE[PRIMS[i]].type()];
            g.setColor(new Color(tc.getRed(), tc.getGreen(), tc.getBlue(), 18));
            g.fillRect(r.x, r.y, r.width, r.height);
            g.setColor(new Color(tc.getRed(), tc.getGreen(), tc.getBlue(), 110));
            g.drawRect(r.x, r.y, r.width, r.height);
            String lb = PRIM_LABELS[i];
            g.drawString(lb, r.x + (r.width - fm.stringWidth(lb)) / 2 - (FLAVOURS[i].length > 0 ? 3 : 0), r.y + 16);
            if (FLAVOURS[i].length > 0) { g.fillPolygon(new int[]{r.x + r.width - 8, r.x + r.width - 3, r.x + r.width - 5}, new int[]{r.y + 18, r.y + 18, r.y + 21}, 3); }
        }
    }
    /** `s` cut to fit `w` pixels, ending in … when it had to be cut. */
    static String fitText(FontMetrics fm, String s, int w) {
        if (fm.stringWidth(s) <= w) return s;
        while (s.length() > 1 && fm.stringWidth(s + "…") > w) s = s.substring(0, s.length() - 1);
        return s + "…";
    }
    /** The top bar's tooltips (null elsewhere). */
    String topBarTip(int mx, int my) {
        if (benchOn || inRoll() || jamOn || my < paletteY() || my > paletteY() + 24) return null;
        String[] hs = hotSlots();
        for (int k = 0; k < HOT; k++) if (hotRect(k).contains(mx, my))
            return hs[k] == null ? "slot " + (k + 1) + ": empty · shift+" + (k + 1) + " pins the current instrument · right-click: pick one"
                    : "<html><b>" + hs[k] + "</b> (slot " + (k + 1) + ")<br>" + (k + 1) + ": place it at the playhead on the selected track<br>click: make it current and hear it · right-click: change the slot<br>shift+" + (k + 1) + ": pin the current instrument here</html>";
        for (int i = 0; i < PRIMS.length; i++) if (primRect(i).contains(mx, my))
            return "a new " + TYPE_NAMES[PALETTE[PRIMS[i]].type()] + " clip at the playhead" + (FLAVOURS[i].length > 0 ? " · right-click: flavours (" + String.join(", ", Arrays.stream(FLAVOURS[i]).skip(1).mapToObj(pi -> PALETTE[pi].label()).toList()) + ")" : "");
        String[] tips = {"open, save as, the forge, video, and the other windows", "render the timeline to a .wav (E)", "stamp the workspace to a named .sfx (S)"};
        for (int i = 0; i < ACTIONS.length; i++) if (actRect(i).contains(mx, my)) return tips[i];
        return null;
    }
    void showFileMenu() {
        JPopupMenu m = new JPopupMenu();
        m.add(item("open a project…  (O)", this::openProject));
        m.add(item("save as…  (S)", this::stampProject));
        m.add(item("earlier versions…", this::versionsDialog));
        m.add(item("export .wav…  (E)", this::exportWav));
        m.add(item("clear the workspace  (N)", this::clearWorkspace));
        m.addSeparator();
        m.add(item("import a recording…  (W)", this::importSample));
        m.add(item("sample browser  (A)", this::toggleBrowser));
        m.add(item("instrument browser  (Q)", () -> showInstBrowser(true)));
        m.add(item("instruments menu  (ctrl+I)", () -> showInstrumentMenu(this, actRect(0).x, paletteY() + 26)));
        m.addSeparator();
        m.add(item("video…  (V)", this::showVideoMenu));
        m.add(item("forge: promote sounds for the mod  (F)", this::showForge));
        m.add(item("bench: the regulator palette  (H)", this::toggleBench));
        m.add(item("the machine  (U)", this::showMachine));
        m.add(item("shapes panel  (Y)", this::toggleShapes));
        m.add(item("monitor window  (M)", this::toggleMonitor));
        m.addSeparator();
        m.add(item("every key and gesture  (F1)", this::toggleKeySheet));
        m.add(item("search commands and instruments  (ctrl+K)", this::showSearch));
        pop(m, this, actRect(0).x, paletteY() + 26);
    }


    // =====================================================================
    // Keys and help (2026-12-15): one table of every binding and gesture. It feeds the hint line at the bottom of
    // the window (what the thing under the mouse does), the F1 sheet (all of it, filtered as you type) and the
    // ctrl+K search (every entry that can run, plus the instruments). handleKey and buildMouse still do the work:
    // keep this table in step with them.
    // =====================================================================
    /** A binding: the mode it works in (tl: the timeline, also under the roll and the step grid; roll; steps; jam;
     *  bench; any), its F1 group, the keys or gesture, what it does, and the command when it is one ctrl+K can run. */
    record KeyHelp(String mode, String group, String keys, String what, Runnable run) {}
    List<KeyHelp> keyTable;
    List<KeyHelp> keyTable() {
        if (keyTable != null) return keyTable;
        ArrayList<KeyHelp> k = new ArrayList<>();
        java.util.function.BiConsumer<String[], Runnable> add = (a, r) -> k.add(new KeyHelp(a[0], a[1], a[2], a[3], r));
        // the timeline
        add.accept(new String[]{"tl", "play", "SPACE", "play / pause"}, this::togglePlay);
        add.accept(new String[]{"tl", "play", "shift+SPACE", "render the mix, then play it (heavy pieces)"}, this::renderThenPlay);
        add.accept(new String[]{"tl", "play", "ENTER", "stop and rewind"}, () -> { playing = false; solo = null; seekTo = 0; });
        add.accept(new String[]{"tl", "play", "L", "loop on / off"}, () -> { loopOn = !loopOn; toast(loopOn ? "loop on" : "loop off"); });
        add.accept(new String[]{"tl", "play", "ctrl+L", "clear the loop region"}, () -> { loopA = loopB = 0; markQuietEdit(); toast("loop region cleared"); });
        add.accept(new String[]{"tl", "play", "shift-drag ruler", "set the loop region"}, null);
        add.accept(new String[]{"tl", "play", "dbl-click ruler", "loop the bar under the click"}, null);
        add.accept(new String[]{"tl", "play", "P", "play the selection solo"}, this::previewSel);
        add.accept(new String[]{"tl", "play", "ctrl+M", "metronome (never in an export)"}, () -> { if (hasTempo()) { metronome = !metronome; toast(metronome ? "metronome on" : "metronome off"); } else toast("the metronome needs a tempo — ctrl+T"); });
        add.accept(new String[]{"any", "play", "shift+M", "mono: the mix as the game plays it"}, () -> { monoOut = !monoOut; saveCfg(); toast(monoOut ? "mono" : "stereo"); });
        add.accept(new String[]{"tl", "add", "1 - 9", "place the hotbar slot's instrument at the playhead"}, null);
        add.accept(new String[]{"tl", "add", "shift+1 - 9", "pin the current instrument to that slot"}, null);
        add.accept(new String[]{"tl", "add", "Q", "instrument browser: the song's and the bank's"}, this::toggleInstBrowser);
        add.accept(new String[]{"tl", "add", "ctrl+I", "instruments menu: make, rename, bank"}, () -> showInstrumentMenu(this, 14, panelY() + 20));
        add.accept(new String[]{"tl", "add", "shift+I", "slider edits go to the note / its instrument"}, this::toggleEditTarget);
        add.accept(new String[]{"tl", "add", "dbl-click a lane", "a note of the current instrument (alt: one layer)"}, null);
        add.accept(new String[]{"tl", "add", "click a primitive", "a new clip at the playhead (r-click: flavours)"}, null);
        add.accept(new String[]{"any", "add", "W", "import a recording"}, this::importSample);
        add.accept(new String[]{"any", "add", "A", "sample browser"}, this::toggleBrowser);
        add.accept(new String[]{"any", "add", "C", "recording as sample / choir / partials"}, this::toggleChoir);
        add.accept(new String[]{"tl", "edit", "X", "split at the playhead"}, this::splitSel);
        add.accept(new String[]{"tl", "edit", "D", "duplicate (a group: repeat after itself)"}, this::repeatSel);
        add.accept(new String[]{"tl", "edit", "DEL", "delete"}, this::deleteGroup);
        add.accept(new String[]{"tl", "edit", "ctrl+C  ctrl+X", "copy, cut"}, () -> copySel(false));
        add.accept(new String[]{"tl", "edit", "ctrl+V", "paste at the playhead"}, () -> paste(playPos));
        add.accept(new String[]{"tl", "edit", "ctrl+shift+V", "insert-paste: the rest of the song moves later"}, () -> insertPaste(playPos));
        add.accept(new String[]{"tl", "edit", "← →", "nudge a grid cell or 10 ms (shift: a bar, 100 ms)"}, null);
        add.accept(new String[]{"tl", "edit", "↑ ↓", "move to the track above / below"}, null);
        add.accept(new String[]{"tl", "edit", "ctrl+↑ ↓", "transpose a semitone (shift: an octave)"}, null);
        add.accept(new String[]{"tl", "edit", "ctrl+Q", "quantize to the grid"}, this::quantizeSel);
        add.accept(new String[]{"tl", "edit", "humanize", "loosen timing and level (clip menu)"}, this::humanizeSel);
        add.accept(new String[]{"any", "edit", "T", "key-tracking: cycle"}, this::cycleKeyed);
        add.accept(new String[]{"any", "edit", "R", "tune to the root"}, () -> tuneSel(0));
        add.accept(new String[]{"any", "edit", "shift+R", "tune to a degree…"}, this::tuneDialog);
        add.accept(new String[]{"any", "edit", "ctrl+R", "set the project root…"}, this::rootDialog);
        add.accept(new String[]{"any", "edit", "< >   ?", "key ±1 semitone, back to 0"}, null);
        add.accept(new String[]{"any", "edit", "ctrl+Z", "undo"}, this::doUndo);
        add.accept(new String[]{"any", "edit", "ctrl+Y  ctrl+shift+Z", "redo"}, this::doRedo);
        add.accept(new String[]{"tl", "select", "click  shift-click", "select, add / remove"}, null);
        add.accept(new String[]{"tl", "select", "drag empty space", "box select (shift adds)"}, null);
        add.accept(new String[]{"tl", "select", "alt-click", "one layer of a drum hit"}, null);
        add.accept(new String[]{"tl", "select", "ctrl+A", "select all"}, this::selectAll);
        add.accept(new String[]{"tl", "select", "ESC", "select none (again: leave the roll / grid)"}, this::clearSelection);
        add.accept(new String[]{"tl", "song", "ctrl+shift+A", "select the loop region's clips"}, this::selectRegion);
        add.accept(new String[]{"tl", "song", "ctrl+shift+C", "copy the region"}, () -> copyRegion(false));
        add.accept(new String[]{"tl", "song", "ctrl+shift+X", "cut the region and close the gap"}, () -> copyRegion(true));
        add.accept(new String[]{"tl", "song", "ctrl+shift+D", "repeat the region"}, this::repeatRegion);
        add.accept(new String[]{"tl", "song", "r-click ruler", "the region menu"}, null);
        add.accept(new String[]{"tl", "song", "K", "marker at the playhead (shift: remove nearest)"}, this::addMarker);
        add.accept(new String[]{"tl", "music", "ctrl+T", "tempo and meter…"}, this::tempoDialog);
        add.accept(new String[]{"tl", "music", "G", "grid step (shift: back)"}, () -> cycleGrid(false));
        add.accept(new String[]{"tl", "music", "ctrl+P", "piano roll of the track"}, this::toggleRoll);
        add.accept(new String[]{"tl", "music", "B", "bind the selected notes to the ones before: legato (shift: a slide)"}, () -> toggleLegato(false));
        add.accept(new String[]{"tl", "music", "ctrl+G", "step grid"}, this::toggleSteps);
        add.accept(new String[]{"tl", "music", "ctrl+J", "jam mode: the letters play"}, this::toggleJam);
        add.accept(new String[]{"tl", "view", "Z", "the whole song (shift: the region)"}, () -> zoomFit(false));
        add.accept(new String[]{"tl", "view", "= -   ctrl+wheel", "zoom"}, null);
        add.accept(new String[]{"tl", "view", "wheel", "scroll (over the numbers: tracks)"}, null);
        add.accept(new String[]{"tl", "view", "`", "fold the parameter panel: the lanes take its room"}, this::toggleParamFold);
        add.accept(new String[]{"tl", "view", "shift+`", "every track / full-height lanes"}, this::toggleFitLanes);
        add.accept(new String[]{"tl", "song", "", "add a track"}, this::addTrack);
        add.accept(new String[]{"tl", "song", "", "insert a track above the selected one"}, () -> insertTrack(selTrack));
        add.accept(new String[]{"tl", "song", "", "move the selected track up"}, () -> swapTracks(selTrack, selTrack - 1));
        add.accept(new String[]{"tl", "song", "", "move the selected track down"}, () -> swapTracks(selTrack, selTrack + 1));
        add.accept(new String[]{"tl", "song", "", "trim: turn the track up / down over the region or the selection, after its amp…"}, () -> trimDialog(sel != null ? sel.track : selTrack, sel));
        add.accept(new String[]{"tl", "view", "alt+wheel", "lane height"}, null);
        add.accept(new String[]{"tl", "view", "PgUp PgDn", "scroll the tracks"}, null);
        add.accept(new String[]{"tl", "view", "V   [ ]", "attach a video, step a frame"}, this::attachVideoDialog);
        add.accept(new String[]{"tl", "view", "ctrl-drag video", "slide it against the timeline"}, null);
        add.accept(new String[]{"tl", "mouse", "drag a clip", "move (up / down: track)"}, null);
        add.accept(new String[]{"tl", "mouse", "clip edges", "left: trim · right: resize"}, null);
        add.accept(new String[]{"tl", "mouse", "shift-drag", "the other snap"}, null);
        add.accept(new String[]{"tl", "song", "\\", "solo the track, or let it go"}, () -> soloSelected(false));
        add.accept(new String[]{"tl", "song", "shift+\\", "every solo off"}, () -> soloSelected(true));
        add.accept(new String[]{"tl", "mouse", "track number, M", "click: mute · the bar: volume"}, null);
        add.accept(new String[]{"tl", "mouse", "track S", "click: solo · ctrl-click: only this one"}, null);
        add.accept(new String[]{"tl", "song", "", "equaliser on the selected track…"}, () -> eqDialog(sel != null ? sel.track : selTrack));
        add.accept(new String[]{"tl", "song", "", "echo and room: times in notes, length, thinning, ducking…"}, this::spaceDialog);
        add.accept(new String[]{"tl", "song", "", "the master stage: volume, glue, warmth, limiter…"}, this::masterDialog);
        add.accept(new String[]{"tl", "mouse", "MIX", "click: the master stage"}, null);
        add.accept(new String[]{"tl", "mouse", "MIX meter", "click: start its peaks and loudness again"}, null);
        add.accept(new String[]{"tl", "mouse", "r-click", "clip, lane, track, ruler and marker menus"}, null);
        add.accept(new String[]{"any", "mouse", "slider", "drag · wheel: fine · dbl-click: type"}, null);
        add.accept(new String[]{"any", "mouse", "r-click slider", "type a value, reset, push to the instrument"}, null);
        add.accept(new String[]{"tl", "files", "S", "save as: stamp the workspace to a .sfx"}, this::stampProject);
        add.accept(new String[]{"tl", "files", "", "earlier versions of this song and the workspace…"}, this::versionsDialog);
        add.accept(new String[]{"tl", "files", "O", "open a project"}, this::openProject);
        add.accept(new String[]{"tl", "files", "N", "clear the workspace (ctrl+Z undoes)"}, this::clearWorkspace);
        add.accept(new String[]{"tl", "files", "E", "export a .wav"}, this::exportWav);
        add.accept(new String[]{"any", "files", "F", "forge: promote sounds for the mod"}, this::showForge);
        add.accept(new String[]{"any", "windows", "H", "bench / timeline (shift+H: send the clip)"}, this::toggleBench);
        add.accept(new String[]{"any", "windows", "U", "the machine"}, this::showMachine);
        add.accept(new String[]{"any", "windows", "Y", "shapes panel"}, this::toggleShapes);
        add.accept(new String[]{"tl", "view", "shift+Y", "open / close the selected track's curve strip"}, () -> toggleStrip(selTrack));
        add.accept(new String[]{"tl", "song", "", "link the curves drawn alike on several tracks"}, this::linkAlike);
        add.accept(new String[]{"tl", "windows", "M", "monitor window"}, this::toggleMonitor);
        add.accept(new String[]{"any", "windows", "F1", "this sheet"}, this::toggleKeySheet);
        add.accept(new String[]{"any", "windows", "ctrl+K", "search commands and instruments"}, this::showSearch);
        // the piano roll
        add.accept(new String[]{"roll", "piano roll", "click an empty row", "a note (drag right: its length)"}, null);
        add.accept(new String[]{"roll", "piano roll", "drag a note", "move in time and pitch"}, null);
        add.accept(new String[]{"roll", "piano roll", "a note's ends", "resize (the whole selection)"}, null);
        add.accept(new String[]{"roll", "piano roll", "r-click a note", "delete it"}, null);
        add.accept(new String[]{"roll", "piano roll", "shift-click / -drag", "select"}, null);
        add.accept(new String[]{"roll", "piano roll", "↑ ↓", "transpose (shift: an octave)"}, null);
        add.accept(new String[]{"roll", "piano roll", "wheel  shift+wheel", "scroll pitch, scroll time"}, null);
        add.accept(new String[]{"roll", "piano roll", "alt+wheel", "row height"}, null);
        add.accept(new String[]{"roll", "piano roll", "`", "the roll over the panel / back"}, null);
        add.accept(new String[]{"roll", "piano roll", "1 - 9", "make a hotbar instrument the roll's"}, null);
        add.accept(new String[]{"roll", "piano roll", "ESC ESC", "leave the roll"}, null);
        // the step grid
        add.accept(new String[]{"steps", "step grid", "click a cell", "hit / clear (drag paints)"}, null);
        add.accept(new String[]{"steps", "step grid", "r-click drag", "erase"}, null);
        add.accept(new String[]{"steps", "step grid", "shift-click", "ghost → accent → normal"}, null);
        add.accept(new String[]{"steps", "step grid", "row name", "click: hear · r-click: pick"}, null);
        add.accept(new String[]{"steps", "step grid", "", "match the rows to the song's drums"}, this::matchPads);
        add.accept(new String[]{"steps", "step grid", "G   ctrl+G", "step size, leave"}, null);
        // jam mode
        add.accept(new String[]{"jam", "jam", "Z X C V B N M , . /", "the pads"}, null);
        add.accept(new String[]{"jam", "jam", "A W S E D F T G …", "the keys (held keys sustain)"}, null);
        add.accept(new String[]{"jam", "jam", "shift   - =", "ghost note, octave down / up"}, null);
        add.accept(new String[]{"jam", "jam", "↑ ↓", "the keys' instrument"}, null);
        add.accept(new String[]{"jam", "jam", "R", "record round the loop region"}, null);
        add.accept(new String[]{"jam", "jam", "Q box", "quantize / free (click: step)"}, null);
        add.accept(new String[]{"jam", "jam", "ctrl+Z", "take back the last pass"}, null);
        add.accept(new String[]{"jam", "jam", "click / r-click a pad", "hear it / what it plays, a kit"}, null);
        add.accept(new String[]{"jam", "jam", "SPACE   ESC", "play, leave"}, null);
        add.accept(new String[]{"jam", "jam", "lab.cfg", "jam_latency_ms, jam_offset_ms: timing"}, null);
        // the bench
        add.accept(new String[]{"bench", "bench", "click a row", "select (M / S boxes: mute / solo)"}, null);
        add.accept(new String[]{"bench", "bench", "r-click a row", "id, endless / one-shot, fire, swap, remove"}, null);
        add.accept(new String[]{"bench", "bench", "1 - 9  0", "add a synth layer"}, null);
        add.accept(new String[]{"bench", "bench", "SPACE   ENTER", "play the bench, stop"}, this::toggleBenchPlay);
        add.accept(new String[]{"bench", "bench", "P", "solo / fire the layer"}, this::previewSel);
        add.accept(new String[]{"bench", "bench", "D   DEL   ↑ ↓", "duplicate, remove, select"}, null);
        add.accept(new String[]{"bench", "bench", "J", "regulator panel: signals, binds, events"}, this::toggleBenchPanel);
        add.accept(new String[]{"bench", "bench", "S   shift+S", "save the family, save as"}, this::saveFamily);
        add.accept(new String[]{"bench", "bench", "O   shift+O", "open a family, revert"}, this::openBench);
        add.accept(new String[]{"bench", "bench", "N", "scratch bench"}, this::clearBench);
        add.accept(new String[]{"bench", "bench", "new spell", "a spell section in the family"}, this::newSpell);
        keyTable = k;
        return k;
    }
    /** The mode the lab is in, as the table names them. */
    String keyMode() { return benchOn ? "bench" : jamOn ? "jam" : inSteps() ? "steps" : inRoll() ? "roll" : "tl"; }
    boolean modeHas(KeyHelp b) {
        String m = keyMode();
        if (b.mode().equals("any") || b.mode().equals(m)) return true;
        return b.mode().equals("tl") && (m.equals("roll") || m.equals("steps"));
    }

    // ---- the hint line: one line at the foot of the window for what the mouse is over (or the mode), and the toasts
    int mouseX = -1, mouseY = -1;
    String hintLine() {
        if (jamOn && !benchOn) return "jam · pads Z X C V B N M , . / · keys A W S E D F … (held: sustain) · shift: ghost · - = octave · R record · SPACE play · ESC leave";
        if (benchOn) return "bench · click a row: select · r-click: its menu · 1-9 0 add a layer · SPACE play · P fire · J regulator panel · H timeline";
        int mx = mouseX, my = mouseY;
        boolean top = my >= paletteY() && my < paletteY() + 24;
        if (top && !inRoll()) {
            for (int k = 0; k < HOT; k++) if (hotRect(k).contains(mx, my)) return "hotbar · click: make it current and hear it · " + (k + 1) + ": place it at the playhead · shift+" + (k + 1) + ": pin the current one · r-click: change";
            for (int i = 0; i < PRIMS.length; i++) if (primRect(i).contains(mx, my)) return "a new " + PRIM_LABELS[i] + " clip at the playhead on the selected track" + (FLAVOURS[i].length > 0 ? " · r-click: flavours" : "");
        }
        if (inSteps()) return "steps · click a cell: hit / clear · drag paints · r-click drag erases · shift-click: ghost → accent → normal · row name: hear · G step · ctrl+G leaves";
        if (inRoll() && my >= tracksY() && my < tracksY() + rollH())
            return "roll · click: a note (drag: its length) · drag a note: move · its ends: resize · r-click: delete · shift: select · ↑↓ transpose · ` taller · ESC leaves";
        if (my >= rulerY() && my < videoY() && mx < tlX() - 4) return masterBox().contains(mx, my) ? "the master stage: volume, glue, warmth, limiter · click opens it (r-click anywhere here too)" : "the mix · its level into the limiter and highest peak · lim: what the master's limiter takes off · LUFS: the last 3 s / since play · click: start again · MIX: the master";
        if (my >= rulerY() && my < videoY()) return "ruler · click / drag: scrub · shift-drag: loop region · dbl-click: loop the bar · r-click: region menu, delete a marker";
        if (!inRoll() && my >= tracksY() && my < tracksY() + tracksH()) {
            int tr = trackAt(my);
            if (mx < tlX()) return "track " + (tr + 1) + " · M / number: mute · S: solo (ctrl: only this) · bar: volume · under it: level, 0 dB at the tick, its peak in dB · r-click: menu · wheel: scroll";
            if (tr < nTracks && stripOn(tr) && my >= stripY(tr)) return laneAt(mx, my) != null ? "curve · drag: move (up / down: track) · edges: resize · alt: this track's alone · dbl-click: open the strip · X split · D repeat · r-click: menu"
                    : "curves of track " + (tr + 1) + " · drag: box select curves · dbl-click: " + (openStrip == tr ? "close" : "open") + " the strip (shift+Y) · r-click: a new curve, paste";
            Clip hit = null;
            synchronized (lock) { for (Clip c : clips) if (c.track == tr && clipRect(c).contains(mx, my)) hit = c; }
            if (hit != null) return "clip · drag: move (up / down: track) · edges: trim / resize · shift-drag: other snap · alt-click: one layer · r-click: menu · P plays";
            return "lane · dbl-click: a note of " + (curInst != null ? curInst : "the current instrument") + " · drag: box select · r-click: paste, piano roll, instruments";
        }
        if (my >= panelY() && sel != null) return "slider · drag · wheel: fine · dbl-click: type a value · r-click: type, reset, push to the instrument · hover: what it does";
        if (sel == null && !laneSel().isEmpty()) return curves(laneSel().size()) + " selected · D repeat · X split at the playhead · ctrl+C copy · ← → nudge · ↑↓ track · DEL delete";
        if (sel != null) return "selected · D duplicate · X split · ctrl+C copy · ← → nudge · ctrl+↑↓ transpose · DEL delete · P play";
        return "1-9 the hotbar · Q instruments · SPACE play · ctrl+P piano roll · ctrl+G step grid · ctrl+J jam";
    }
    void paintHintBar(Graphics2D g, int w, int h) {
        int y = h - 18;
        g.setColor(Color.BLACK);
        g.fillRect(0, y, w, 18);
        g.setColor(new Color(45, 45, 45));
        g.drawLine(8, y, w - 8, y);
        g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        FontMetrics fm = g.getFontMetrics();
        String right = "F1 keys · ctrl+K search";
        int rw = fm.stringWidth(right);
        g.setColor(new Color(95, 95, 95));
        g.drawString(right, w - rw - 14, h - 5);
        long dt = System.currentTimeMillis() - msgAt;
        int room = w - rw - 14 - 14 - 20;
        if (!msg.isEmpty() && dt < 3500) {
            float a = dt < 2800 ? 1f : (3500 - dt) / 700f;
            g.setColor(new Color(255, 235, 130, (int) (255 * Math.max(0, a))));
            g.drawString(fitText(fm, msg, room), 14, h - 5);
        } else {
            g.setColor(new Color(130, 130, 130));
            g.drawString(fitText(fm, hintLine(), room), 14, h - 5);
        }
    }

    // ---- the F1 sheet: every binding, grouped, the current mode's groups first; typing filters it
    boolean keySheetOn = false;
    String keySheetQ = "";
    int keySheetScroll = 0;
    void toggleKeySheet() { keySheetOn = !keySheetOn; searchOn = false; keySheetQ = ""; keySheetScroll = 0; repaint(); }
    /** Keys while the sheet is up: typing filters, BACKSPACE takes a letter back, ESC / F1 close it. */
    void keySheetKey(KeyEvent e) {
        int kc = e.getKeyCode();
        if (kc == KeyEvent.VK_ESCAPE || kc == KeyEvent.VK_F1) { if (kc == KeyEvent.VK_ESCAPE && !keySheetQ.isEmpty()) keySheetQ = ""; else keySheetOn = false; }
        else if (kc == KeyEvent.VK_BACK_SPACE) { if (!keySheetQ.isEmpty()) keySheetQ = keySheetQ.substring(0, keySheetQ.length() - 1); }
        else if (kc == KeyEvent.VK_DOWN || kc == KeyEvent.VK_PAGE_DOWN) keySheetScroll++;
        else if (kc == KeyEvent.VK_UP || kc == KeyEvent.VK_PAGE_UP) keySheetScroll = Math.max(0, keySheetScroll - 1);
        else {
            char ch = e.getKeyChar();
            if (ch != KeyEvent.CHAR_UNDEFINED && ch >= ' ' && !e.isControlDown()) keySheetQ += Character.toLowerCase(ch);
        }
        keySheetScroll = 0;
        repaint();
    }
    static final String[] SHEET_GROUPS = {"play", "add", "edit", "select", "song", "music", "view", "mouse", "files", "windows", "piano roll", "step grid", "jam", "bench"};
    void paintKeySheet(Graphics2D g, int w, int h) {
        g.setColor(new Color(6, 6, 6, 248));
        g.fillRect(0, 0, w, h);
        int x0 = 24, y0 = 26;
        g.setFont(new Font(Font.MONOSPACED, Font.BOLD, 13));
        g.setColor(new Color(90, 255, 190));
        String mode = switch (keyMode()) { case "bench" -> "the bench"; case "jam" -> "jam mode"; case "steps" -> "the step grid"; case "roll" -> "the piano roll"; default -> "the timeline"; };
        g.drawString("keys and gestures — in " + mode + " first", x0, y0);
        g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        g.setColor(new Color(255, 235, 130));
        g.drawString("filter: " + keySheetQ + "▏", x0 + 440, y0);
        g.setColor(Color.GRAY);
        String foot = "type to filter · BACKSPACE · ESC clears, then closes · F1 closes · ctrl+K runs commands by name";
        g.drawString(foot, x0, h - 10);
        // the lines: the current mode's groups first, then the rest dimmed
        record Line(String head, KeyHelp b, boolean live) {}
        ArrayList<Line> lines = new ArrayList<>();
        String q = keySheetQ.trim();
        for (int pass = 0; pass < 2; pass++)
            for (String gr : SHEET_GROUPS) {
                ArrayList<KeyHelp> in = new ArrayList<>();
                for (KeyHelp b : keyTable())
                    if (b.group().equals(gr) && modeHas(b) == (pass == 0)
                            && (q.isEmpty() || (b.keys() + " " + b.what() + " " + b.group()).toLowerCase(Locale.ROOT).contains(q))) in.add(b);
                if (in.isEmpty()) continue;
                if (pass == 1 && q.isEmpty()) { lines.add(new Line(gr + " · " + in.size() + " more (type to see them)", null, false)); continue; }
                lines.add(new Line(gr + (pass == 1 ? "  (elsewhere)" : ""), null, pass == 0));
                for (KeyHelp b : in) lines.add(new Line(null, b, pass == 0));
            }
        int lh = 15, top = y0 + 22, rows = Math.max(4, (h - 30 - top) / lh);
        int maxCols = Math.max(1, Math.min(4, (w - 2 * x0) / 370)), cols = 1;
        while (cols < maxCols && lines.size() > cols * rows) cols++;   // as few columns as hold it: the rest is width for the text
        cols = Math.max(cols, Math.min(2, maxCols));
        int cw = (w - 2 * x0) / cols;
        g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
        FontMetrics fm = g.getFontMetrics();
        int skip = Math.min(keySheetScroll * rows, Math.max(0, lines.size() - 1));
        for (int i = skip; i < lines.size(); i++) {
            int slot = i - skip, c = slot / rows, r = slot % rows;
            if (c >= cols) { g.setColor(Color.GRAY); g.drawString("… more: ↓ or narrow the filter", w - 260, h - 10); break; }
            if (r == 0 && lines.get(i).head() == null && i > skip) { /* a column carried over from a group: fine */ }
            int x = x0 + c * cw, y = top + r * lh;
            Line ln = lines.get(i);
            if (ln.head() != null) {
                g.setColor(ln.live() ? new Color(90, 255, 190) : new Color(70, 120, 100));
                g.drawString(ln.head(), x, y);
                continue;
            }
            g.setColor(ln.live() ? new Color(255, 215, 120) : new Color(120, 105, 75));
            String ks = fitText(fm, ln.b().keys(), 146);
            g.drawString(ks, x + 8, y);
            g.setColor(ln.live() ? new Color(210, 210, 210) : new Color(105, 105, 105));
            g.drawString(fitText(fm, ln.b().what(), cw - 170), x + 160, y);
        }
        if (lines.isEmpty()) { g.setColor(Color.GRAY); g.drawString("nothing matches \"" + q + "\"", x0, top); }
    }

    // ---- ctrl+K: search every command and instrument by name, drawn over the lab like the F1 sheet (no window of its
    //      own, so no focus to lose): type, ↑↓ to choose, ENTER (or a click) runs it, ESC closes
    record SearchHit(String label, String detail, Runnable run) {}
    boolean searchOn = false;
    String searchQ = "";
    int searchSel = 0;
    List<SearchHit> searchAll = List.of(), searchHits = List.of();
    static final int SEARCH_ROWS = 16;
    void showSearch() {
        ArrayList<SearchHit> all = new ArrayList<>();
        for (KeyHelp b : keyTable()) if (b.run() != null && modeHas(b)) all.add(new SearchHit(b.what(), b.keys(), b.run()));
        for (KeyHelp b : keyTable()) if (b.run() != null && !modeHas(b) && !b.mode().equals("bench") && !benchOn) all.add(new SearchHit(b.what(), b.keys() + " · " + b.group(), b.run()));
        if (!benchOn) {
            for (int i = 0; i < PRIMS.length; i++)
                for (int pi : FLAVOURS[i].length > 0 ? FLAVOURS[i] : new int[]{PRIMS[i]}) {
                    final int fp = pi;
                    all.add(new SearchHit("new " + PALETTE[pi].label() + " clip", "at the playhead", () -> addFromPalette(fp)));
                }
            if (instBrowser == null) instBrowser = new InstBrowser(this);
            instBrowser.refresh();
            for (InstBrowser.Entry en : instBrowser.sections().values().stream().flatMap(List::stream).toList()) {
                String where = en.kit() != null ? "kit · bank" : insts.containsKey(en.name()) ? "in this song" : "bank · " + InstBrowser.kindOf(en.name(), en.detail().contains("layers") ? NOISE : TONE);
                all.add(new SearchHit((en.kit() != null ? "kit " : "instrument ") + en.label(), en.detail() + " · " + where, () -> instBrowser.add(en)));
            }
        }
        searchAll = all;
        searchQ = "";
        searchOn = true;
        keySheetOn = false;
        searchFilter();
        requestFocusInWindow();
        repaint();
    }
    void searchFilter() {
        String[] ws = searchQ.trim().toLowerCase(Locale.ROOT).split("\\s+");
        ArrayList<SearchHit> starts = new ArrayList<>(), rest = new ArrayList<>();
        for (SearchHit hh : searchAll) {
            String hay = (hh.label() + " " + hh.detail()).toLowerCase(Locale.ROOT);
            boolean ok = true;
            for (String wd : ws) if (!wd.isEmpty() && !hay.contains(wd)) { ok = false; break; }
            if (!ok) continue;
            String lb = hh.label().toLowerCase(Locale.ROOT);
            if (!ws[0].isEmpty() && (lb.startsWith(ws[0]) || lb.contains(" " + ws[0]) || lb.contains("_" + ws[0]))) starts.add(hh); else rest.add(hh);
        }
        starts.addAll(rest);
        searchHits = starts;
        searchSel = 0;
    }
    void runSearch(int i) {
        if (i < 0 || i >= searchHits.size()) return;
        SearchHit hh = searchHits.get(i);
        searchOn = false;
        repaint();
        SwingUtilities.invokeLater(hh.run());
    }
    /** Keys while the search is up: typing narrows it, ↑↓ choose, ENTER runs, BACKSPACE, ESC closes. */
    void searchKey(KeyEvent e) {
        int kc = e.getKeyCode();
        if (kc == KeyEvent.VK_ESCAPE) { if (!searchQ.isEmpty()) { searchQ = ""; searchFilter(); } else searchOn = false; }
        else if (kc == KeyEvent.VK_ENTER) { runSearch(searchSel); return; }
        else if (kc == KeyEvent.VK_DOWN) searchSel = Math.min(searchHits.size() - 1, searchSel + 1);
        else if (kc == KeyEvent.VK_UP) searchSel = Math.max(0, searchSel - 1);
        else if (kc == KeyEvent.VK_PAGE_DOWN) searchSel = Math.min(searchHits.size() - 1, searchSel + SEARCH_ROWS);
        else if (kc == KeyEvent.VK_PAGE_UP) searchSel = Math.max(0, searchSel - SEARCH_ROWS);
        else if (kc == KeyEvent.VK_BACK_SPACE) { if (!searchQ.isEmpty()) { searchQ = searchQ.substring(0, searchQ.length() - 1); searchFilter(); } }
        else if (e.isControlDown() && kc == KeyEvent.VK_K) searchOn = false;
        else {
            char ch = e.getKeyChar();
            if (ch != KeyEvent.CHAR_UNDEFINED && ch >= ' ' && !e.isControlDown() && !e.isAltDown()) { searchQ += ch; searchFilter(); }
        }
        repaint();
    }
    Rectangle searchBox() { int bw = Math.min(640, getWidth() - 40); return new Rectangle((getWidth() - bw) / 2, 66, bw, 52 + SEARCH_ROWS * 18); }
    int searchFirst() { return Math.max(0, Math.min(searchSel - SEARCH_ROWS / 2, searchHits.size() - SEARCH_ROWS)); }
    /** A press while the search is up: a row runs, anywhere else closes it. */
    void searchPress(int mx, int my) {
        Rectangle b = searchBox();
        int row = (my - (b.y + 34)) / 18;
        if (b.contains(mx, my) && my >= b.y + 34 && row >= 0 && row < SEARCH_ROWS) { runSearch(searchFirst() + row); return; }
        searchOn = false;
        repaint();
    }
    void paintSearch(Graphics2D g) {
        Rectangle b = searchBox();
        g.setColor(new Color(0, 0, 0, 120));
        g.fillRect(0, 0, getWidth(), getHeight());
        g.setColor(new Color(16, 16, 16));
        g.fillRect(b.x, b.y, b.width, b.height);
        g.setColor(new Color(90, 90, 90));
        g.drawRect(b.x, b.y, b.width, b.height);
        g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 14));
        g.setColor(new Color(255, 235, 130));
        g.drawString("⌕ " + searchQ + "▏", b.x + 10, b.y + 21);
        g.setColor(new Color(60, 60, 60));
        g.drawLine(b.x + 6, b.y + 30, b.x + b.width - 6, b.y + 30);
        g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        FontMetrics fm = g.getFontMetrics();
        int first = searchFirst();
        for (int r = 0; r < SEARCH_ROWS && first + r < searchHits.size(); r++) {
            SearchHit hh = searchHits.get(first + r);
            int y = b.y + 34 + r * 18;
            if (first + r == searchSel) { g.setColor(new Color(45, 70, 90)); g.fillRect(b.x + 2, y, b.width - 3, 18); }
            g.setColor(new Color(225, 225, 225));
            String lb = fitText(fm, hh.label(), b.width - 30);
            g.drawString(lb, b.x + 12, y + 13);
            g.setColor(new Color(128, 128, 128));
            int dx = b.x + 12 + fm.stringWidth(lb) + 14;
            g.drawString(fitText(fm, hh.detail(), b.x + b.width - 10 - dx), dx, y + 13);
        }
        g.setColor(Color.GRAY);
        String foot = searchHits.isEmpty() ? "nothing matches — BACKSPACE" : (searchSel + 1) + " of " + searchHits.size() + " · ↑↓ · ENTER or click runs it · ESC closes";
        g.drawString(foot, b.x + 12, b.y + b.height - 6);
    }

    /** ctrl+T: the tempo and meter. Changing a tempo can carry the clips along, so they stay on their beats. */
    void tempoDialog() {
        JTextField bf = new JTextField(hasTempo() ? fmtNum(Math.round(bpm * 1000) / 1000.0) : "120", 8);
        JTextField mf = new JTextField(meterNum + "/" + meterDen, 8);
        JCheckBox carry = new JCheckBox("move the clips with the beat (they keep their bars)", hasTempo());
        carry.setEnabled(hasTempo());
        JPanel p = new JPanel(new GridLayout(0, 1, 2, 2));
        p.add(new JLabel("tempo in BPM (empty or 0: none, the ruler counts seconds)")); p.add(bf);
        p.add(new JLabel("meter (beats per bar / the beat's note value)")); p.add(mf);
        p.add(carry);
        if (JOptionPane.showConfirmDialog(this, p, "Tempo", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        double nb;
        int num, den;
        try {
            nb = bf.getText().isBlank() ? 0 : Double.parseDouble(bf.getText().trim());
            String[] m = mf.getText().trim().split("/");
            num = Integer.parseInt(m[0].trim()); den = m.length > 1 ? Integer.parseInt(m[1].trim()) : 4;
            if (nb < 0 || nb > 999 || num < 1 || num > 32 || den < 1 || den > 64) throw new NumberFormatException();
        } catch (Exception ex) { toast("couldn't read that tempo / meter"); return; }
        setTempo(nb, num, den, carry.isSelected() && carry.isEnabled());
    }
    void setTempo(double nb, int num, int den, boolean carry) {
        pushUndo("");
        if (carry && hasTempo() && nb > 0 && Math.abs(nb - bpm) > 1e-9) {
            double k = bpm / nb;   // new seconds per old second
            synchronized (lock) { for (Clip c : clips) if (!c.vlink) { c.start *= k; c.dur *= k; } }
            for (Marker m : markers) m.t *= k;
            loopA *= k; loopB *= k;
            lastNoteLen.replaceAll((nm, v) -> v * k);
        }
        double quarterWas = hasTempo() ? quarterS() : 0;
        bpm = nb; meterNum = num; meterDen = den;
        retimeEcho(quarterWas);
        markEdit();
        toast(hasTempo() ? String.format(Locale.ROOT, "tempo %s BPM, %d/%d · grid %s (G cycles)", fmtNum(nb), num, den, gridName(gridIdx)) : "no tempo: the ruler counts seconds");
    }

    /** G: with a tempo it cycles the grid (shift goes back), without one it toggles the 50 ms snap. */
    void cycleGrid(boolean back) {
        if (!hasTempo()) { snapOn = !snapOn; toast(snapOn ? "snap on (50 ms grid) — ctrl+T sets a tempo for a musical grid" : "snap off"); return; }
        int n = GRID_BEATS.length;
        gridIdx = Math.floorMod(gridIdx + (back ? -1 : 1), n);
        snapOn = gridIdx != 0;
        toast("grid " + gridName(gridIdx) + (snapOn ? "" : "  (shift-drag snaps to 1/" + (meterDen * 4) + ")"));
    }

    /** Sets the loop region from the ruler (shift-drag) and switches looping on. */
    void setLoopRegion(double a, double b) {
        loopA = Math.min(a, b); loopB = Math.max(a, b);
        if (loopRegion()) {
            loopOn = true;
            toast(hasTempo() ? "loop " + barBeat(loopA) + " – " + barBeat(loopB) + " (" + beatsLen(loopB - loopA) + ") · L toggles · ctrl+L clears"
                             : String.format(Locale.ROOT, "loop %.2fs – %.2fs · L toggles · ctrl+L clears", loopA, loopB));
        }
        markQuietEdit();
    }
    /** The step a loop edge snaps to: the grid when it is on, else the beat (50 ms without a tempo). */
    double loopSnap(double t) {
        double g = hasTempo() ? (snapOn && gridS(gridIdx) > 0 ? gridS(gridIdx) : beatS()) : 0.05;
        return Math.max(0, Math.round(t / g) * g);
    }

    /** One block's metronome click into the output (never into an export): a short pitched blip on every beat,
     *  higher on the downbeat. t0 is the engine time of the block's first sample. */
    void addClick(double t0, double[] l, double[] r, int n) {
        double bs = 60.0 / bpm;
        for (int i = 0; i < n; i++) {
            double tt = t0 + i / (double) SR;
            if (tt < 0) continue;
            long beat = (long) Math.floor(tt / bs);
            double since = tt - beat * bs;
            if (since > 0.04) continue;
            double f = Math.floorMod(beat, meterNum) == 0 ? 1760 : 1320;
            double v = 0.22 * Math.sin(2 * Math.PI * f * since) * Math.exp(-since / 0.007);
            l[i] += v; r[i] += v;
        }
    }

    // ---- instruments
    /** Instruments: named patches. A timeline clip whose name and type match an instrument is one of its NOTES: it
     *  plays the instrument's value for every param it does not override. In the file an `inst <name> <type> k=v...`
     *  line holds the whole patch and a note's clip line carries only what differs from it (its pitch, its level, a
     *  longer release ...), so a file reads like a score. On load every note is filled in from its instrument, so the
     *  engine and everything else that reads the clip list only ever see whole clips. Editing a note's slider while
     *  edits go to the instrument (shift+I flips it) moves the instrument and every note that does not override that
     *  param; otherwise the note alone takes it, and it becomes an override. Pitch always belongs to the note. A clip
     *  joins an instrument by taking its name (and leaves by being renamed), so splits, duplicates and scripts that
     *  name their clips all keep working. */
    final LinkedHashMap<String, Clip> insts = new LinkedHashMap<>();
    boolean editInst = true;         // a note's slider edits go to its instrument (shift+I: to the note alone)
    String curInst = null;           // what double-clicking an empty track places
    final HashMap<String, Double> lastNoteLen = new HashMap<>();   // per instrument: the length its notes were last stretched to (s)
    final HashMap<String, Double> lastPitch = new HashMap<>();   // per instrument: where its last note sat
    static final Path INST_BANK = DIR.resolve("instrument-bank.sfx");

    Clip instOf(Clip c) {
        if (c == null || benchOn) return null;
        Clip in = insts.get(c.name);
        return in != null && in.type == c.type ? in : null;
    }
    static boolean sameVal(double a, double b) { return Math.abs(a - b) < 5e-6; }   // the file keeps 5 decimals
    boolean overrides(Clip c, Clip in, int i) { return !sameVal(c.p[i], in.p[i]); }
    List<Clip> notesOf(Clip in) {
        ArrayList<Clip> out = new ArrayList<>();
        synchronized (lock) { for (Clip c : clips) if (c.type == in.type && c.name.equals(in.name)) out.add(c); }
        return out;
    }

    // parseInsts and fillNotes are the runtime's (SfxFormat): the mod's score player fills notes in the same way
    static String instLine(Clip in) {
        StringBuilder sb = new StringBuilder("inst ").append(in.name).append(' ').append(in.type);
        for (int i = 0; i < in.p.length; i++) sb.append(String.format(Locale.ROOT, " %s=%.5f", key(in.type, i), in.p[i]));
        if (in.file != null) sb.append(" file=").append(in.file);
        sb.append(" keyed=").append(in.keyed);
        if (in.dur > 0) sb.append(String.format(Locale.ROOT, " len=%.4f", in.dur));
        sb.append(SfxFormat.curveTokens(in));
        return sb.append('\n').toString();
    }
    /** A note's clip line: only what differs from its instrument. */
    static String noteLine(Clip c, Clip in) {
        StringBuilder sb = new StringBuilder(String.format(Locale.ROOT, "clip %s %d %d %.4f %.4f %d", c.name, c.type, c.track, c.start, c.dur, c.seed));
        for (int i = 0; i < c.p.length; i++)
            if (!sameVal(c.p[i], in.p[i])) sb.append(String.format(Locale.ROOT, " %s=%.5f", key(c.type, i), c.p[i]));
        if (c.file != null && !c.file.equals(in.file)) sb.append(" file=").append(c.file);
        if (c.vlink) sb.append(" vlink=1");
        if (c.keyed != in.keyed) sb.append(" keyed=").append(c.keyed);
        if (!SfxFormat.sameCurves(c.curves, in.curves)) sb.append(c.curves == null || c.curves.length == 0 ? " crv=-" : SfxFormat.curveTokens(c));   // normally the instrument's own; a note with its own keeps them on its line (`crv=-`: none)
        return sb.append('\n').toString();
    }

    /** A new template for the clips called `name` of a type: each param takes the value most of them share, so the
     *  fewest notes need an override (ties go to the first clip's value). */
    Clip templateFrom(String name, int type, Clip fallback) {
        List<Clip> cs = new ArrayList<>();
        synchronized (lock) { for (Clip c : clips) if (c.type == type && c.name.equals(name)) cs.add(c); }
        if (cs.isEmpty()) cs.add(fallback);
        return templateOf(cs, name, type);
    }
    static Clip templateOf(List<Clip> cs, String name, int type) {
        Clip t = new Clip(name, type, 0, 0, 1, 0);
        for (int i = 0; i < t.p.length; i++) {
            HashMap<Long, Integer> votes = new HashMap<>();
            long best = 0; int bn = -1;
            for (Clip c : cs) {
                long q = Math.round(c.p[i] * 1e5);
                int n = votes.merge(q, 1, Integer::sum);
                if (n > bn) { bn = n; best = q; }
            }
            t.p[i] = best / 1e5;
            for (Clip c : cs) if (Math.round(c.p[i] * 1e5) == best) { t.p[i] = c.p[i]; break; }   // keep the exact value
        }
        HashMap<String, Integer> fv = new HashMap<>(); HashMap<Integer, Integer> kv = new HashMap<>();
        for (Clip c : cs) { fv.merge(String.valueOf(c.file), 1, Integer::sum); kv.merge(c.keyed, 1, Integer::sum); }
        String f = Collections.max(fv.entrySet(), Map.Entry.comparingByValue()).getKey();
        t.file = f.equals("null") ? null : f;
        t.keyed = Collections.max(kv.entrySet(), Map.Entry.comparingByValue()).getKey();
        double[] ds = cs.stream().mapToDouble(c -> c.dur).sorted().toArray();
        t.dur = ds[ds.length / 2];   // the typical note length: what placing a note starts from
        int most = 0;   // the curves most of them play, as for a param (ties: the first clip's)
        HashMap<String, Integer> cvs = new HashMap<>();
        for (Clip c : cs) cvs.merge(SfxFormat.curveTokens(c), 1, Integer::sum);
        for (Clip c : cs) { int n = cvs.get(SfxFormat.curveTokens(c)); if (n > most) { most = n; t.curves = c.curves; } }
        return t;
    }
    /** How many param values the notes of `in` inherit, and how many they override (pitch left out). */
    int[] inheritStats(Clip in) {
        int inh = 0, own = 0;
        for (Clip c : notesOf(in))
            for (int i = 0; i < c.p.length; i++) if (i != P_PITCH) { if (overrides(c, in, i)) own++; else inh++; }
        return new int[]{inh, own};
    }

    /** Slider edits on the selected clip all land here. On a note whose edits go to the instrument, the instrument
     *  takes the value, and so does every note that was following it on that param (the followers are found once per
     *  run of edits to one param, so a drag sweeping a discrete param across another note's override can't capture
     *  it); the selected note takes it too. Pitch always stays the note's. */
    volatile long editSeq = 0;
    long followSeq = -1;
    String followKey = null;
    final ArrayList<Clip> followers = new ArrayList<>();
    void writeParam(Clip c, int i, double val) {
        Clip in = instOf(c);
        if (in == null || !editInst || i == P_PITCH) {
            // every selected clip of this type takes it; pitch moves them all by the same interval, keeping a chord a chord
            double d = val - c.p[i];
            for (Clip x : selection())
                if (x != c && x.type == c.type) {
                    PSpec ps = spec(x.type, i);
                    x.p[i] = i == P_PITCH ? Math.max(ps.min(), Math.min(ps.max(), x.p[i] + d)) : val;
                }
            c.p[i] = val; markEdit(); return;
        }
        String fk = in.name + "/" + in.type + "/" + i;
        if (!fk.equals(followKey) || followSeq != editSeq) {
            followers.clear();
            for (Clip n : notesOf(in)) if (!overrides(n, in, i)) followers.add(n);
            followKey = fk;
        }
        in.p[i] = val;
        for (Clip n : followers) n.p[i] = val;
        c.p[i] = val;
        markEdit();
        followSeq = editSeq;
    }
    /** Right-click on an overridden slider: the note goes back to the instrument's value. */
    void resetToInst(Clip c, int i) {
        Clip in = instOf(c);
        if (in == null) return;
        pushUndo("");
        c.p[i] = in.p[i];
        markEdit();
    }
    /** Right-click on an overridden slider: the instrument takes the note's value, and every note following it. */
    void pushToInst(Clip c, int i) {
        Clip in = instOf(c);
        if (in == null) return;
        pushUndo("");
        double old = in.p[i], v = c.p[i];
        for (Clip n : notesOf(in)) if (sameVal(n.p[i], old)) n.p[i] = v;
        in.p[i] = v;
        markEdit();
    }
    void toggleEditTarget() {
        editInst = !editInst;
        Clip in = instOf(sel);
        toast(editInst ? "slider edits on a note go to its instrument" + (in != null ? " (" + in.name + ", " + notesOf(in).size() + " notes)" : "")
                       : "slider edits go to the selected note alone");
    }

    /** Makes (or remakes) an instrument out of every clip called `name` of `type`: the clips become its notes. */
    Clip makeInstrument(String name, int type, Clip fallback) {
        Clip t = templateFrom(name, type, fallback);
        insts.put(name, t);
        curInst = name;
        return t;
    }
    /** "new instrument from the selected clip": asks a name (the clip's, by default); the clip and every clip already
     *  called that (of its type) become the instrument's notes. */
    void newInstrumentFromSel() {
        if (sel == null) { toast("select a clip first: its sound becomes the instrument"); return; }
        String nm = (String) JOptionPane.showInputDialog(this, "Instrument name (no spaces). Every " + TYPE_NAMES[sel.type]
                + " clip with this name becomes one of its notes:", "New instrument", JOptionPane.PLAIN_MESSAGE, null, null, sel.name);
        if (nm == null) return;
        nm = nm.trim().replaceAll("\\s+", "_");
        if (nm.isEmpty()) return;
        Clip ex = insts.get(nm);
        if (ex != null && ex.type != sel.type && JOptionPane.showConfirmDialog(this, "\"" + nm + "\" is a " + TYPE_NAMES[ex.type]
                + " instrument — replace it?", "New instrument", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        pushUndo("");
        sel.name = nm;
        Clip t = makeInstrument(nm, sel.type, sel);
        markEdit();
        int[] st = inheritStats(t);
        toast(String.format(Locale.ROOT, "instrument %s: %d note%s, %d values shared, %d overridden", nm, notesOf(t).size(),
                notesOf(t).size() == 1 ? "" : "s", st[0], st[1]));
    }
    /** "instruments from every clip name": what turns a scripted piece into an editable one. Every name with at least
     *  two clips (of its most common type) that is not an instrument yet becomes one. */
    void instrumentsFromNames() {
        LinkedHashMap<String, HashMap<Integer, Integer>> groups = new LinkedHashMap<>();
        synchronized (lock) { for (Clip c : clips) groups.computeIfAbsent(c.name, k -> new HashMap<>()).merge(c.type, 1, Integer::sum); }
        pushUndo("");
        String keepCur = curInst;
        int made = 0, notes = 0, inh = 0, own = 0;
        for (var e : groups.entrySet()) {
            if (insts.containsKey(e.getKey())) continue;
            var top = Collections.max(e.getValue().entrySet(), Map.Entry.comparingByValue());
            if (top.getValue() < 2) continue;
            Clip t = makeInstrument(e.getKey(), top.getKey(), null);
            made++; notes += top.getValue();
            int[] st = inheritStats(t); inh += st[0]; own += st[1];
        }
        curInst = keepCur != null ? keepCur : instOf(sel) != null ? sel.name : curInst;
        markEdit();
        toast(made == 0 ? "no clip name has two clips that aren't an instrument already"
                : String.format(Locale.ROOT, "%d instruments over %d notes: %d values now shared, %d stay per note", made, notes, inh, own));
    }
    void renameInstrument(String old) {
        Clip in = insts.get(old);
        if (in == null) return;
        String nm = (String) JOptionPane.showInputDialog(this, "Rename instrument " + old + " (and its notes) to:", "Rename",
                JOptionPane.PLAIN_MESSAGE, null, null, old);
        if (nm == null) return;
        nm = nm.trim().replaceAll("\\s+", "_");
        if (nm.isEmpty() || nm.equals(old)) return;
        if (insts.containsKey(nm)) { toast(nm + " is already an instrument"); return; }
        pushUndo("");
        for (Clip c : notesOf(in)) c.name = nm;
        LinkedHashMap<String, Clip> re = new LinkedHashMap<>();
        for (var e : insts.entrySet()) re.put(e.getKey().equals(old) ? nm : e.getKey(), e.getValue());
        in.name = nm;
        insts.clear(); insts.putAll(re);
        if (old.equals(curInst)) curInst = nm;
        markEdit();
        toast("renamed " + old + " → " + nm);
    }
    void deleteInstrument(String name) {
        Clip in = insts.get(name);
        if (in == null) return;
        pushUndo("");
        insts.remove(name);
        if (name.equals(curInst)) curInst = null;
        markEdit();
        toast("instrument " + name + " removed — its " + notesOf(in).size() + " clips keep their sound as plain clips");
    }
    /** Renames the selected clip: taking an instrument's name makes it a note of it (it keeps its own sound, which
     *  becomes overrides), any other name lets it go. */
    void renameSel() {
        if (sel == null) { toast("select a clip first"); return; }
        String nm = (String) JOptionPane.showInputDialog(this, "Name (no spaces). An instrument's name makes the clip one of its notes:",
                "Rename clip", JOptionPane.PLAIN_MESSAGE, null, null, sel.name);
        if (nm == null) return;
        nm = nm.trim().replaceAll("\\s+", "_");
        if (nm.isEmpty() || nm.equals(sel.name)) return;
        pushUndo("");
        sel.name = nm;
        markEdit();
        Clip in = instOf(sel);
        toast(in != null ? sel.name + " is now a note of the instrument" : "renamed to " + nm);
    }

    /** Double-click on an empty track: a note of the current instrument there, on the grid; for a layered drum a note
     *  of every layer (alt: the current layer alone). */
    void placeNote(int track, double t) { placeNote(track, t, false); }
    void placeNote(int track, double t, boolean single) {
        Clip in = curInst != null ? insts.get(curInst) : null;
        if (in == null) { toast(insts.isEmpty() ? "no instruments yet — select a clip and ctrl+I to make one" : "ctrl+I: pick the instrument to place"); return; }
        double g = gridS(gridIdx) > 0 && snapOn && hasTempo() ? gridS(gridIdx) : !hasTempo() && snapOn ? 0.05 : 0;
        if (g > 0) t = Math.floor(t / g + 1e-6) * g;   // the cell the click is in
        String h = single ? null : drumHead(in.name);
        List<String> names = h == null ? List.of(in.name) : drumNames(h, insts.keySet());
        pushUndo("");
        ArrayList<Clip> made = new ArrayList<>();
        boolean melodic = h != null && !drummy(h);   // a melodic instrument's layers follow its head, not their own last notes
        for (String nm : names) {
            Clip li = insts.get(nm);
            Double ll = lastNoteLen.get(melodic ? h : nm);
            Clip lenIn = melodic ? insts.get(h) : li;   // a melodic instrument's notes are its head's length (a strike layer: its own)
            double len = ll != null ? ll : lenIn.dur > 0 ? lenIn.dur : hasTempo() ? beatS() : 0.5;
            if (melodic) len = layerLen(li, len);
            Clip c = new Clip(li.name, li.type, track, t, len, uiRng.nextLong());
            System.arraycopy(li.p, 0, c.p, 0, li.p.length);
            c.file = li.file; c.keyed = li.keyed; c.curves = li.curves;
            Double lp = lastPitch.get(melodic ? h : nm);
            if (lp != null) { if (!melodic) c.p[P_PITCH] = lp; else if (!(c.type == NOISE && strikeInst(li))) followHead(c, li, insts.get(h), lp); }
            synchronized (lock) { clips.add(c); }
            made.add(c);
        }
        sel = made.get(0); selTrack = track; multi.clear();
        if (made.size() > 1) multi.addAll(made);
        markEdit();
        if (made.size() > 1) auditionHit(made); else audition(sel);
        String at = hasTempo() ? barBeat(t) : String.format(Locale.ROOT, "%.2fs", t);
        toast(made.size() > 1 ? String.format(Locale.ROOT, "%s (%d layers) at %s · it moves as one · alt-click a layer for it alone", h, made.size(), at)
                : String.format(Locale.ROOT, "%s %s at %s · ctrl+↑↓ transposes (shift: octave)", in.name, noteLabel(sel), at));
    }
    /** ctrl+up / ctrl+down: the selected clip a semitone (shift: an octave) up or down. */
    void transposeSel(double st) {
        if (sel == null) { toast("select a clip first"); return; }
        List<Clip> g = selection();
        pushUndo("transpose");
        for (Clip c : g) {
            PSpec s = spec(c.type, P_PITCH);
            c.p[P_PITCH] = Math.max(s.min(), Math.min(s.max(), c.p[P_PITCH] + st));
        }
        if (instOf(sel) != null) lastPitch.put(sel.name, sel.p[P_PITCH]);
        markEdit();
        if (g.size() == 1) audition(sel);
        toast(g.size() > 1 ? String.format(Locale.ROOT, "%d clips %+.0f st", g.size(), st) : sel.name + " " + noteLabel(sel));
    }
    /** The note a clip plays: a name for synths, the shift for recordings (whose pitch is relative). */
    String noteLabel(Clip c) {
        double v = c.p[P_PITCH];
        if (c.type == SAMPLE || c.type == CHOIR || c.type == PARTIALS) {
            double hz = c.file != null && PARTS.get(partKey(c)) != null ? clipHz(c) : 0;   // never starts an analysis from a repaint
            return hz > 0 ? noteName(hz).split(" ")[0] : String.format(Locale.ROOT, "%+.1f st", v);
        }
        return noteName(110 * Math.pow(2, v / 12)).split(" ")[0];
    }

    // ---- the instrument bank: instrument-bank.sfx in the workspace, `inst` lines shared between projects
    static LinkedHashMap<String, Clip> loadBank() {
        try { return Files.exists(INST_BANK) ? parseInsts(Files.readAllLines(INST_BANK)) : new LinkedHashMap<>(); }
        catch (IOException e) { return new LinkedHashMap<>(); }
    }
    void bankInstrument(String name) {
        Clip in = insts.get(name);
        if (in == null) return;
        try { toast((bankWrite(List.of(in)) > 0 ? "updated " : "banked ") + name + " in " + INST_BANK.getFileName()); }
        catch (IOException e) { toast("bank failed: " + e); }
    }
    /** Adds instruments to the bank file, replacing any of the same name; returns how many replaced one. */
    static int bankWrite(List<Clip> ins) throws IOException {
        List<String> lines = Files.exists(INST_BANK) ? new ArrayList<>(Files.readAllLines(INST_BANK))
                : new ArrayList<>(List.of("# SfxLab instrument bank: inst name type key=value... (ctrl+I adds them to a project; ./sfxlab --bank piece.sfx banks a piece's)"));
        int replaced = 0;
        for (Clip in : ins) {
            if (lines.removeIf(l -> { String[] t = l.trim().split("\\s+"); return t.length > 1 && t[0].equals("inst") && t[1].equals(in.name); })) replaced++;
            lines.add(instLine(in).stripTrailing());
        }
        saveVersioned(INST_BANK, String.join("\n", lines) + "\n");
        return replaced;
    }
    /** Puts a `layers` line in the bank (after its comment and kit lines), replacing any for the same head. */
    static void bankLayersWrite(String head, List<String> layers) throws IOException {
        if (!Files.exists(INST_BANK)) return;
        List<String> lines = new ArrayList<>(Files.readAllLines(INST_BANK));
        lines.removeIf(l -> { String[] t = l.trim().split("\\s+"); return t.length > 1 && t[0].equals("layers") && t[1].equals(head); });
        if (!layers.isEmpty()) {
            int at = 0;
            while (at < lines.size() && (lines.get(at).startsWith("#") || lines.get(at).startsWith("kit ") || lines.get(at).startsWith("layers "))) at++;
            lines.add(at, "layers " + head + " " + String.join(" ", layers));
        }
        saveVersioned(INST_BANK, String.join("\n", lines) + "\n");
    }
    /** Takes instruments (their `layers` lines too, and a kit's line, when `kit` isn't null) out of the bank file. */
    static void bankDelete(Collection<String> names, String kit) throws IOException {
        if (!Files.exists(INST_BANK)) return;
        List<String> lines = new ArrayList<>(Files.readAllLines(INST_BANK));
        lines.removeIf(l -> {
            String[] t = l.trim().split("\\s+");
            return t.length > 1 && ((t[0].equals("inst") || t[0].equals("layers")) && names.contains(t[1]) || kit != null && t[0].equals("kit") && t[1].equals(kit));
        });
        saveVersioned(INST_BANK, String.join("\n", lines) + "\n");
    }
    /** Puts `kit` lines in the bank (after its comment lines), replacing any of the same name. */
    static void bankKitsWrite(List<String[]> kits) throws IOException {
        if (kits.isEmpty() || !Files.exists(INST_BANK)) return;
        List<String> lines = new ArrayList<>(Files.readAllLines(INST_BANK));
        for (String[] k : kits) {
            lines.removeIf(l -> { String[] t = l.trim().split("\\s+"); return t.length > 1 && t[0].equals("kit") && t[1].equals(k[0]); });
            int at = 0;
            while (at < lines.size() && (lines.get(at).startsWith("#") || lines.get(at).startsWith("kit "))) at++;
            lines.add(at, "kit " + k[0] + " " + k[1]);
        }
        saveVersioned(INST_BANK, String.join("\n", lines) + "\n");
    }
    /** --bank: every instrument of each project (its `inst` lines, and every clip name of it: its most common type,
     *  each param the value most of those clips share) into the bank. */
    static void bankProjects(List<String> files) throws IOException {
        for (String fn : files) {
            List<String> lines = Files.readAllLines(Paths.get(fn));
            LinkedHashMap<String, Clip> ins = new LinkedHashMap<>();
            List<Clip> cs = parseProject(lines, new boolean[1], null, null, ins);
            LinkedHashMap<String, HashMap<Integer, List<Clip>>> groups = new LinkedHashMap<>();
            for (Clip c : cs) groups.computeIfAbsent(c.name, k -> new HashMap<>()).computeIfAbsent(c.type, k -> new ArrayList<>()).add(c);
            ArrayList<Clip> out = new ArrayList<>(ins.values());
            for (var e : groups.entrySet()) {
                if (ins.containsKey(e.getKey())) continue;
                List<Clip> top = Collections.max(e.getValue().values(), Comparator.comparingInt(List::size));
                out.add(templateOf(top, e.getKey(), top.get(0).type));
            }
            int rep = bankWrite(out);
            bankKitsWrite(parseKits(lines));
            for (String l : lines) {   // layered instruments: their `layers` lines come along (2026-12-18)
                String[] t = l.trim().split("\\s+");
                if (t.length > 2 && t[0].equals("layers")) bankLayersWrite(t[1], Arrays.asList(t).subList(2, t.length));
            }
            System.out.printf(Locale.ROOT, "%s: %d instruments into %s (%d replaced one of the same name)%n", fn, out.size(), INST_BANK, rep);
        }
    }
    void addFromBank(Clip b) { addFromBank(List.of(b), b.name); }
    /** Instruments from the bank into the project (a drum: its head and layers); `cur` becomes the current one. */
    void addFromBank(List<Clip> bs, String cur) {
        List<String> ex = bs.stream().map(b -> b.name).filter(insts::containsKey).toList();
        if (!ex.isEmpty() && !GraphicsEnvironment.isHeadless() && JOptionPane.showConfirmDialog(this, (ex.size() == 1 ? "The project already has an instrument called " + ex.get(0)
                : "The project already has " + ex.size() + " of these (" + String.join(", ", ex) + ")")
                + ". Replace with the bank's? Notes keep their overrides.", "From the bank", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        pushUndo("");
        for (Clip b : bs) {
            Clip old = insts.get(b.name), t = copyClip(b);
            if (old != null && old.type == t.type)   // notes following the old patch follow the new one
                for (Clip c : notesOf(old)) {
                    for (int i = 0; i < c.p.length; i++) if (i != P_PITCH && sameVal(c.p[i], old.p[i])) c.p[i] = t.p[i];
                    if (SfxFormat.sameCurves(c.curves, old.curves)) c.curves = t.curves;
                }
            insts.put(t.name, t);
        }
        curInst = cur;
        for (String[] d : bankLayers())   // a layered instrument from the bank brings its `layers` line along
            if (bs.stream().anyMatch(b -> b.name.equals(d[0])) && projLayerLine(d[0]) == null && Arrays.stream(d).allMatch(insts::containsKey))
                setProjLayers(d[0], Arrays.asList(d).subList(1, d.length));
        offerHot(swapUnit(cur));
        markEdit();
        toast(bs.size() == 1 ? cur + " added — double-click an empty track to place a note"
                : cur + " added with " + (bs.size() - 1) + " layer" + (bs.size() == 2 ? "" : "s") + " — double-click an empty track to place the drum");
    }


    // ---- making layered instruments by hand: stack clips at one time (the primitives and the hotbar both land at the
    //      playhead), dial each in, select them all, right-click > "make a layered instrument from these". The clip you
    //      clicked leads (its instrument, or a new one you name, is the head); each other clip becomes a layer named
    //      after the head (head_pluck, head_noise, ...) unless it is already an instrument's note, and the project gets a
    //      `layers` line. "give every note its layers" fills the head's other notes in; "take a layer off" undoes one.
    /** Whether the selection could become one layered instrument: two or more clips starting together. */
    boolean layerable(List<Clip> g) {
        if (g.size() < 2 || sel == null) return false;
        for (Clip c : g) if (Math.abs(c.start - sel.start) > 1e-4) return false;
        String u = instOf(sel) != null ? swapUnit(sel.name) : null;
        return u == null || g.stream().anyMatch(c -> instOf(c) == null || !u.equals(swapUnit(c.name)));
    }
    void makeLayeredFromSel() {
        List<Clip> g = new ArrayList<>(selection());
        if (!layerable(g)) { toast("select two or more clips that start together (alt-click a drum's layer to take one alone)"); return; }
        Clip lead = sel;
        String head = instOf(lead) != null ? swapUnit(lead.name) : null;
        if (head == null) {
            String nm = GraphicsEnvironment.isHeadless() ? lead.name : (String) JOptionPane.showInputDialog(this,
                    "Name the layered instrument (no spaces). The clip you clicked leads; the others become its layers:",
                    "Layered instrument", JOptionPane.PLAIN_MESSAGE, null, null, lead.name);
            if (nm == null) return;
            nm = nm.trim().replaceAll("\\s+", "_");
            if (nm.isEmpty()) return;
            if (insts.containsKey(nm)) { toast(nm + " is already an instrument — pick another name (or make the lead one of its notes first)"); return; }
            head = nm;
        }
        pushUndo("");
        if (instOf(lead) == null) { lead.name = head; makeInstrument(head, lead.type, lead); }
        ArrayList<String> layers = new ArrayList<>(unitNames(head, insts.keySet()).subList(1, unitNames(head, insts.keySet()).size()));
        for (Clip o : g) {
            if (o == lead) continue;
            Clip oi = instOf(o);
            if (oi != null && head.equals(swapUnit(o.name))) continue;   // already one of its layers
            String ln;
            if (oi != null && !LAYER_HEADS.contains(oi.name) && drumHead(oi.name) == null) ln = oi.name;   // an instrument of its own joins as a layer
            else {
                String base = head + "_" + TYPE_NAMES[o.type].replaceAll("\\s+", "_");
                ln = base;
                for (int k = 2; insts.containsKey(ln) || layers.contains(ln); k++) ln = base + k;
                o.name = ln;
                makeInstrument(ln, o.type, o);
            }
            if (!layers.contains(ln) && !ln.equals(head)) layers.add(ln);
        }
        setProjLayers(head, layers);
        curInst = head;
        multi.clear(); multi.addAll(hitOf(lead)); sel = lead;
        offerHot(head);
        markEdit();
        toast(head + " is layered: " + String.join(" + ", unitNames(head, insts.keySet())) + " · its notes place every layer · save it to the bank from Q");
    }
    /** Fills in the layers of every note of `head` that stands alone. */
    void fillLayers(String head) {
        ArrayList<Clip> add = new ArrayList<>();
        synchronized (lock) {
            for (Clip c : clips) if (c.name.equals(head) && instOf(c) != null && hitOf(c).size() < unitNames(head, insts.keySet()).size()) {
                HashSet<String> have = new HashSet<>();
                for (Clip x : hitOf(c)) have.add(x.name);
                for (Clip l : layersFor(c)) if (!have.contains(l.name)) add.add(l);
            }
        }
        if (add.isEmpty()) { toast("every " + head + " note already has its layers"); return; }
        pushUndo("");
        synchronized (lock) { clips.addAll(add); }
        markEdit();
        toast(add.size() + " layer notes added under " + head + "'s notes");
    }
    /** Takes `layer` off `head`: it is an instrument of its own again, its notes stay where they are. */
    void unlayer(String head, String layer) {
        List<String> ns = new ArrayList<>(unitNames(head, insts.keySet()));
        ns.remove(head); ns.remove(layer);
        pushUndo("");
        setProjLayers(head, ns);   // the project's line overrides the bank's
        markEdit();
        toast(layer + " is its own instrument again");
    }
    /** ctrl+I: the instrument menu. */
    void showInstrumentMenu(Component at, int x, int y) { pop(instrumentMenu(), at, x, y); }
    JPopupMenu instrumentMenu() {
        JPopupMenu m = new JPopupMenu();
        Clip si = instOf(sel);
        if (insts.isEmpty()) { JMenuItem none = new JMenuItem("no instruments in this project yet"); none.setEnabled(false); m.add(none); }
        java.util.function.Function<String, JMenuItem> row = nm -> {
            Clip in = insts.get(nm);
            int n = notesOf(in).size();
            String dh = drumHead(in.name);
            boolean layer = dh != null && !dh.equals(in.name), drum = dh != null && !layer && drumNames(dh, insts.keySet()).size() > 1;
            JCheckBoxMenuItem it = new JCheckBoxMenuItem(String.format(Locale.ROOT, "%s%s  (%s%s · %d note%s)", layer ? "   + " : "", in.name,
                    drum ? "drum · " : "", TYPE_NAMES[in.type], n, n == 1 ? "" : "s"), in.name.equals(curInst));
            it.addActionListener(ev -> { curInst = in.name; toast(in.name + ": double-click an empty track to place a note"); });
            return it;
        };
        if (insts.size() <= MENU_FLAT) for (String n : insts.keySet()) m.add(row.apply(n));
        else {   // a big song: whole instruments by kind, their layers in a menu of their own
            List<String> heads = units(insts);
            kindMenus(m::add, heads, insts, row, curInst == null || !insts.containsKey(curInst) ? null : swapUnit(curInst));
            JMenu lm = new SubMenu("a single layer");
            LinkedHashMap<String, List<JMenu>> groups = new LinkedHashMap<>();
            for (String h : heads) {
                List<String> ls = unitNames(h, insts.keySet()).stream().filter(n -> !n.equals(h)).toList();
                if (ls.isEmpty()) continue;
                JMenu hm = new SubMenu(h);
                for (String n : ls) hm.add(row.apply(n));
                String g = drummy(h) ? kitLabel(kitOf(h)) : InstBrowser.kindOf(h, insts.get(h).type);
                groups.computeIfAbsent(g, x -> new ArrayList<>()).add(hm);
            }
            if (groups.values().stream().mapToInt(List::size).sum() <= MENU_FLAT) groups.values().forEach(g -> g.forEach(lm::add));
            else for (var g : groups.entrySet()) { JMenu gm = new SubMenu(g.getKey()); g.getValue().forEach(gm::add); lm.add(gm); }
            if (lm.getItemCount() > 0) m.add(lm);
        }
        m.addSeparator();
        m.add(item("new instrument from the selected clip…", this::newInstrumentFromSel));
        m.add(item("instruments from every clip name (a scripted piece → editable)", this::instrumentsFromNames));
        m.add(item("rename the selected clip… (an instrument's name joins it)", this::renameSel));
        String target = si != null ? si.name : curInst;
        if (target != null && insts.containsKey(target)) {
            m.addSeparator();
            m.add(item("rename instrument " + target + "…", () -> renameInstrument(target)));
            m.add(item("delete instrument " + target + " (its notes keep their sound)", () -> deleteInstrument(target)));
            m.add(item("save " + target + " to the bank (" + INST_BANK.getFileName() + ")", () -> bankInstrument(target)));
            String tu = swapUnit(target);
            if (layered(tu) && !drummy(tu)) {
                m.add(item("give every " + tu + " note all its layers", () -> fillLayers(tu)));
                JMenu off = new SubMenu("take a layer off " + tu);
                for (String ln : unitNames(tu, insts.keySet())) if (!ln.equals(tu)) off.add(item(ln, () -> unlayer(tu, ln)));
                m.add(off);
            }
        }
        m.add(item("add from the bank…  (Q)", () -> showInstBrowser(true)));
        int un = unusedUnits().size();
        if (un > 0) m.add(item("remove the " + un + " with no notes in the song…", this::removeUnusedAsk));
        m.addSeparator();
        JCheckBoxMenuItem tg = new JCheckBoxMenuItem("slider edits on a note go to its instrument (shift+I)", editInst);
        tg.addActionListener(ev -> toggleEditTarget());
        m.add(tg);
        JCheckBoxMenuItem au = new JCheckBoxMenuItem("hear notes as they are placed and transposed", auditionOn);
        au.addActionListener(ev -> auditionOn = !auditionOn);
        m.add(au);
        return m;
    }
    // ---- rendered playback: a heavy piece (hundreds of clips, choirs) can stutter live. shift+SPACE renders the whole
    // mix in the background with the exporter's own loop, then plays it; SPACE keeps playing the render until anything
    // is edited (editSeq moves on every edit, a mute or a fader included) or the key changes, then it is live again.
    volatile float[] cache = null;
    volatile long cacheSeq = -1;
    volatile int cacheSolo = 0;          // the solos it was rendered with
    volatile float[] cachePk = null, renderPk = null;   // the meters of a render: per block, every track's peak and the mix's
    volatile double cacheKey = 0, cacheProg = -1;
    volatile boolean cacheCancel = false;
    boolean cacheValid() { float[] c = cache; return c != null && cacheSeq == editSeq && cacheKey == keyOff && cacheSolo == soloMask && masterAB == 0; }
    /** The mix as the exporter renders it, interleaved stereo floats from 0 s; null when cancelled. */
    float[] renderMix(List<Clip> cs, double[] tvol, boolean[] mu, double key) {
        double end = timelineEnd(cs) + Space.tail(space);
        int total = (int) (end * SR);
        double[] ms = master == null ? null : master.clone();
        float[] mix = new float[total * 2], pk = new float[(total / BLOCK + 1) * PK_ROW];
        Engine e = new Engine();
        e.key = key;
        e.amps = copyAmps(trackAmp);
        e.comps = copyAmps(trackComp);
        e.eqs = copyAmps(trackEq);
        e.faders = trackFaders;
        e.master = ms;
        e.space = space == null ? null : space.clone();
        int late = e.latency();   // the limiter's look-ahead: taken off, so the render lies where the song does
        cs = performed(cs);
        for (Clip c : cs) if (c.type == PARTIALS && c.file != null) partials(c, true);
        double[] bl = new double[BLOCK], br = new double[BLOCK];
        for (int i = 0; i < total + late; i += BLOCK) {
            if (cacheCancel) return null;
            if ((i & 1023) == 0) e.voices.keySet().removeIf(c -> e.t < c.start || e.t >= c.end() + 0.01);
            int n = Math.min(BLOCK, total + late - i);
            e.renderBlock(cs, null, mu, tvol, bl, br, n);
            for (int k = 0; k < n; k++) { int o = i + k - late; if (o >= 0) { mix[o * 2] = (float) bl[k]; mix[o * 2 + 1] = (float) br[k]; } }
            if (i / BLOCK * PK_ROW + PK_ROW > pk.length) break;
            int pi = i / BLOCK * PK_ROW;
            for (int k = 0; k < TRACKS; k++) { pk[pi + k] = (float) e.trackPeak[k]; e.trackPeak[k] = 0; }
            pk[pi + TRACKS] = (float) e.inPeak; e.inPeak = 0;
            pk[pi + TRACKS + 1] = e.masterSt != null ? (float) e.masterSt.limMin : 1; if (e.masterSt != null) e.masterSt.limMin = 1;
            cacheProg = i / (double) total;
        }
        renderPk = pk;
        return mix;
    }
    void renderThenPlay() {
        if (benchOn) return;
        if (cacheProg >= 0) { cacheCancel = true; return; }
        if (cacheValid()) { togglePlay(); return; }
        List<Clip> cs = new ArrayList<>();
        synchronized (lock) { for (Clip c : clips) cs.add(copyClip(c)); }
        double[] tv = trackVol.clone(); boolean[] mu = heardMute().clone();
        double key = keyOff; long seq = editSeq; int sm = soloMask;
        playing = false; cacheCancel = false; cacheProg = 0;
        Thread th = new Thread(() -> {
            float[] buf = null;
            try { buf = renderMix(cs, tv, mu, key); }
            catch (Exception ex) { System.err.println("render failed: " + ex); }
            finally { cacheProg = -1; }
            final float[] fb = buf;
            SwingUtilities.invokeLater(() -> {
                if (fb == null) { toast(cacheCancel ? "render cancelled" : "render failed"); return; }
                if (editSeq != seq) { toast("edited while it rendered — shift+SPACE renders again"); return; }
                cachePk = renderPk; cache = fb; cacheSeq = seq; cacheKey = key; cacheSolo = sm;
                toast("rendered: SPACE plays the render until you edit (then it plays live again)");
                if (!playing) togglePlay();
            });
        }, "render-playback");
        th.setDaemon(true); th.setPriority(Thread.NORM_PRIORITY - 1);
        th.start();
        toast("rendering the mix for smooth playback… shift+SPACE cancels");
    }

    // ---- audition: hear a note as it is placed, transposed or clicked in the piano roll, without the transport
    volatile Clip audClip = null;
    volatile long audGen = 0;
    boolean auditionOn = true;
    void audition(Clip c) {
        if (!auditionOn || c == null || benchOn) return;
        Clip a = twin(c);
        a.start = 0; a.dur = Math.min(c.dur, 2.5);   // on its own track: its amp, compressor and equaliser are how it sounds (until 2026-12-21 it was put on the first track, and heard through that one's)
        audClip = a; audGen++;
    }

    // ---- arrangement: selections of many clips
    /** The selection: `sel` is the clip the panel shows; `multi` holds the rest of a group and counts only while it
     *  contains `sel`, so code that simply sets `sel` (everything written before groups existed) can never leave a
     *  stale group behind. shift-click adds or removes a clip, a drag on empty track space draws a box (shift adds to
     *  the selection), ctrl+A takes everything, ESC lets go. */
    final LinkedHashSet<Clip> multi = new LinkedHashSet<>();
    int boxX0 = -1, boxY0, boxX1, boxY1;
    boolean boxAdd, boxTouch;        // shift on the press adds to the selection; alt on the release takes whatever the box touches
    double boxT0; int boxTr0, boxOff; // where the box began, as a time and a place in a lane, so it holds its corner while the view scrolls under it
    int boxTick;
    HashMap<Clip, double[]> groupFrom = null;   // a group drag: each clip's start and track when it began
    Clip groupLead;
    final ArrayList<Clip> clipboard = new ArrayList<>();

    List<Clip> selection() {
        if (sel == null) return List.of();
        if (benchOn || multi.size() < 2 || !multi.contains(sel)) return List.of(sel);
        synchronized (lock) { return clips.stream().filter(multi::contains).toList(); }   // in the timeline's own order
    }
    void adoptSel() { if (multi.isEmpty() || !multi.contains(sel)) { multi.clear(); if (sel != null) multi.add(sel); } }
    void toggleInSelection(Clip c) {
        adoptSel();
        if (multi.remove(c)) sel = multi.isEmpty() ? null : multi.iterator().next();
        else { multi.add(c); sel = c; }
        if (sel != null) selTrack = sel.track;
        toast(selection().size() + " selected");
    }
    void selectAll() {
        synchronized (lock) { multi.clear(); multi.addAll(clips); sel = clips.isEmpty() ? null : clips.get(0); }
        selectLanes(inRoll() || inSteps() ? List.of() : lanes);
        toast(selection().size() + " clips" + andCurves(selLanes.size()) + " selected");
    }
    void clearSelection() { sel = null; multi.clear(); selLanes.clear(); laneAlone = false; }
    /** The step a box's sides snap to: the grid, or the beat or the bar when the grid's cells are too fine to aim at
     *  at this zoom. 0: no snapping (no tempo, or snap off). */
    double boxGrid() {
        if (!hasTempo() || !snapOn) return 0;
        double g = gridS(gridIdx);
        if (g <= 0) return 0;
        if (g * pps < 8) g = Math.max(g, beatS());
        if (g * pps < 8) g = barS();
        return g;
    }
    /** The box as times and tracks: {t0, t1, first track, last track}. With a tempo its sides sit on the grid. */
    double[] boxSpan() {
        int xa = Math.min(boxX0, boxX1), xb = Math.max(boxX0, boxX1), ya = Math.min(boxY0, boxY1), yb = Math.max(boxY0, boxY1);
        double t0 = tOfRaw(xa), t1 = tOfRaw(xb), g = boxGrid();
        if (g > 0) { t0 = Math.round(t0 / g) * g; t1 = Math.round(t1 / g) * g; if (t1 <= t0) t1 = t0 + g; }
        return new double[]{t0, t1, Math.max(0, trackAt(ya)), Math.min(nTracks - 1, trackAt(yb))};
    }
    /** With a tempo a box takes the clips that START inside it, so a crash ringing in from the bar before stays out
     *  and a section comes away whole (the rule tools/music/arrange.py cuts by); alt, or no tempo: whatever it touches. */
    boolean boxByStart() { return hasTempo() && !boxTouch; }
    /** The box's fixed corner, back into pixels at the view's scroll now. */
    void boxSync() {
        boxX0 = xOf(boxT0);
        boxY0 = laneY(boxTr0) + boxOff;
    }
    /** While a box is being drawn with the pointer at (or past) an edge of the lanes, the view scrolls under it:
     *  called by the frame timer, since a pointer held still sends no events. */
    void boxAutoScroll() {
        if (dragMode != DR_BOX) return;
        int right = getWidth() - 12, top = tracksY(), bot = tracksY() + tracksH();
        boolean moved = false;
        if (boxX1 > right - 16) { scroll += Math.min(60, 8 + (boxX1 - right + 16) / 2) / pps; moved = true; }
        else if (boxX1 < tlX() + 16 && scroll > 0) { scroll = Math.max(0, scroll - Math.min(60, 8 + (tlX() + 16 - boxX1) / 2) / pps); moved = true; }
        if (++boxTick % 4 == 0) {   // a lane at a time, a few a second
            int before = trackScroll;
            if (boxY1 > bot - 6) scrollTracks(1); else if (boxY1 < top + 6) scrollTracks(-1);
            moved |= before != trackScroll;
        }
        if (boxY1 > bot - 6 || boxY1 < top + 6) wake(200);
        if (moved) { boxSync(); wake(200); }
    }
    /** Releasing a selection box: the clips in it (see boxByStart) on the tracks it covers, shown or not. */
    void selectBox() {
        double[] b = boxSpan();
        double t0 = b[0], t1 = b[1];
        int tr0 = (int) b[2], tr1 = (int) b[3];
        boolean byStart = boxByStart();
        int what = boxTakes();
        ArrayList<Curve.Lane> ls = new ArrayList<>(boxAdd ? laneSel() : List.of());
        if (boxAdd) adoptSel(); else multi.clear();
        Clip first = null;
        if (what != BOX_CLIPS) for (Curve.Lane l : lanes) {
            double a = laneAnchor(l);
            if ((l.track < 0 ? tr0 == 0 && tr1 == nTracks - 1 : l.track >= tr0 && l.track <= tr1) && (byStart ? a >= t0 - 1e-6 && a < t1 - 1e-6 : l.start < t1 && l.end() > t0)) ls.add(l);
        }
        if (what != BOX_CURVES) synchronized (lock) {
            for (Clip c : clips)
                if (c.track >= tr0 && c.track <= tr1 && (byStart ? c.start >= t0 - 1e-6 && c.start < t1 - 1e-6 : c.start < t1 && c.end() > t0)) { multi.add(c); if (first == null) first = c; }
        }
        if (sel == null || !multi.contains(sel)) sel = first;
        if (sel != null) selTrack = sel.track;
        if (what == BOX_CURVES) ls = new ArrayList<>(withLinked(ls));   // a linked curve comes with all its tracks; boxed with clips, only what is in the box
        selectLanes(ls);
        toast(sel == null && ls.isEmpty() ? "nothing in the box" : (sel == null ? curves(ls.size()) : selection().size() + andCurves(ls.size())) + " selected · drag moves them all · D repeats · ctrl+C copies · right-click for more");
    }
    void grabGroup(Clip lead) {
        List<Clip> g = selection();
        laneFrom = grabbedLanes();
        if (g.size() < 2 && laneFrom.isEmpty()) { groupFrom = null; return; }
        groupFrom = new HashMap<>();
        for (Clip c : g) groupFrom.put(c, new double[]{c.start, c.track});
        groupLead = lead;
    }
    void moveGroup(double leadStart, int leadTrack) {
        double[] l = groupFrom.get(groupLead);
        if (l != null) moveAll(leadStart - l[0], leadTrack - (int) l[1]);
    }
    /** The grabbed clips and curves, dt later and dtr tracks down from where they were grabbed. */
    void moveAll(double dt, int dtr) {
        int lo = nTracks, hi = -1;
        if (groupFrom != null) for (double[] f : groupFrom.values()) { lo = Math.min(lo, (int) f[1]); hi = Math.max(hi, (int) f[1]); }
        for (var f : laneFrom.entrySet()) if (f.getValue().track >= 0) { lo = Math.min(lo, f.getValue().track); hi = Math.max(hi, f.getValue().track); }
        dtr = hi < 0 ? 0 : Math.max(-lo, Math.min(nTracks - 1 - hi, dtr));   // the group keeps its shape at the edges
        if (groupFrom != null) for (var e : groupFrom.entrySet()) { e.getKey().start = e.getValue()[0] + dt; e.getKey().track = (int) e.getValue()[1] + dtr; }
        for (var f : laneFrom.entrySet()) { Curve.Lane l = f.getValue(); setLane(f.getKey(), moved(l, dt, l.track < 0 ? -1 : l.track + dtr)); }
    }
    /** How far a repeat (D on a group) moves: whole bars covering the starts plus a grid cell, so one bar of a
     *  pattern lands on the next bar whatever its notes ring into. Without a tempo: right after the group's end. */
    double repeatOffset(List<Clip> g) {
        double a = Double.MAX_VALUE, b = -Double.MAX_VALUE, e = -Double.MAX_VALUE;
        for (Clip c : g) { a = Math.min(a, c.start); b = Math.max(b, c.start); e = Math.max(e, c.end()); }
        if (!hasTempo()) return e - a;
        double cell = gridIdx != 0 ? gridS(gridIdx) : beatS() / 4;
        return Math.max(1, Math.ceil((b - a + cell - 1e-9) / barS())) * barS();
    }
    static Clip twin(Clip c) {   // an exact copy: same seed, so a repeated bar sounds the same
        Clip n = new Clip(c.name, c.type, c.track, c.start, c.dur, c.seed);
        System.arraycopy(c.p, 0, n.p, 0, c.p.length);
        n.file = c.file; n.keyed = c.keyed; n.curves = c.curves;
        return n;
    }
    List<Clip> addCopies(List<Clip> src, double dt) {
        ArrayList<Clip> out = new ArrayList<>();
        for (Clip c : src) { Clip n = twin(c); n.start += dt; out.add(n); }
        synchronized (lock) { clips.addAll(out); }
        multi.clear(); multi.addAll(out);
        sel = out.isEmpty() ? null : out.get(0);
        return out;
    }
    void repeatSel() {
        List<Clip> g = selection();
        List<Curve.Lane> ls = List.copyOf(laneSel());
        if (g.size() < 2 && ls.isEmpty()) { dupSel(); return; }
        pushUndo("");
        double off = copyOffset(g, ls);
        addCopies(g, off); addLaneCopies(ls, off);
        markEdit();
        toast((g.isEmpty() ? curves(ls.size()) : g.size() + " clips" + andCurves(ls.size())) + " repeated " + (hasTempo() ? beatsLen(off) : String.format(Locale.ROOT, "%.2fs", off)) + " later — D again for the next");
    }
    void deleteGroup() {
        List<Clip> g = selection();
        List<Curve.Lane> ls = List.copyOf(laneSel());
        if (g.size() < 2 && ls.isEmpty()) { deleteSel(); return; }
        pushUndo("");
        synchronized (lock) { clips.removeAll(new HashSet<>(g)); }
        lanes.removeAll(new HashSet<>(ls));
        clearSelection();
        markEdit();
        toast((g.isEmpty() ? curves(ls.size()) : g.size() + " clips" + andCurves(ls.size())) + " deleted");
    }
    // ---- sections: the loop region (shift-drag the ruler) as a stretch of the song on every track. A clip belongs to
    // the section it STARTS in and moves with it whole, ringing on over whatever follows, as tools/music/arrange.py cuts.
    boolean clipRegion;              // the clipboard holds a section: it pastes by the region's start, and knows its length
    double clipT0, clipLen;
    final ArrayList<Marker> clipMarkers = new ArrayList<>();   // the section's markers, their times from its start
    boolean needRegion() {
        if (!loopRegion()) toast("no region — shift-drag the ruler (or double-click a bar) to mark one");
        return loopRegion();
    }
    List<Clip> regionClips() {
        synchronized (lock) { return clips.stream().filter(c -> c.start >= loopA - 1e-6 && c.start < loopB - 1e-6).toList(); }
    }
    String spanName(double a, double b) {
        return hasTempo() ? barBeat(a) + " – " + barBeat(b) + " (" + beatsLen(b - a) + ")" : String.format(Locale.ROOT, "%.2fs – %.2fs", a, b);
    }
    /** ctrl+shift+A: every clip that starts in the region, on every track, shown or not. */
    void selectRegion() {
        if (!needRegion()) return;
        List<Clip> g = regionClips();
        multi.clear(); multi.addAll(g);
        sel = g.isEmpty() ? null : g.get(0);
        if (sel != null) selTrack = sel.track;
        selectLanes(lanes.stream().filter(l -> inRegion(l, loopA, loopB)).toList());
        toast(g.isEmpty() && selLanes.isEmpty() ? "no clip starts in the region" : g.size() + " clips" + andCurves(selLanes.size()) + " in " + spanName(loopA, loopB) + " · every track · drag moves them · ctrl+shift+C / X: the section");
    }
    /** Everything from a time on moves by dt: the clips starting there or later, the markers, the lanes. */
    void ripple(double from, double dt) {
        synchronized (lock) { for (Clip c : clips) if (c.start >= from - 1e-6) c.start += dt; }
        for (Marker m : markers) if (m.t >= from - 1e-6) m.t += dt;
        for (int i = 0; i < lanes.size(); i++) {
            Curve.Lane l = lanes.get(i);
            if (laneAnchor(l) >= from - 1e-6) setLane(i, moved(l, dt, l.track));
        }
    }
    /** ctrl+shift+C: the region to the clipboard as a section. ctrl+shift+X: and out of the song, everything after
     *  it moving up to close the gap (its markers go with it, and come back where it is inserted). */
    void copyRegion(boolean cut) {
        if (!needRegion()) return;
        List<Clip> g = regionClips();
        double a = loopA, b = loopB;
        clipboard.clear();
        for (Clip c : g) clipboard.add(twin(c));
        clipLanes.clear(); clipLanes.addAll(regionLanes(a, b));
        clipRegion = true; clipT0 = a; clipLen = b - a;
        clipMarkers.clear();
        for (Marker m : markers) if (m.t >= a - 1e-6 && m.t < b - 1e-6) clipMarkers.add(new Marker(m.t - a, m.name));
        if (cut) {
            pushUndo("");
            synchronized (lock) { clips.removeAll(new HashSet<>(g)); }
            markers.removeIf(m -> m.t >= a - 1e-6 && m.t < b - 1e-6);
            closeTime(a, b);
            clearSelection();
            loopA = loopB = 0;
            seekTo = a;
            markEdit();
        }
        toast((cut ? "cut " : "copied ") + spanName(a, b) + ", " + g.size() + " clips" + andCurves(clipLanes.size()) + (cut ? " · the rest moved up" : "")
                + " — ctrl+shift+V inserts it at the playhead (ctrl+V lays it over)");
    }
    /** Where a paste lands: a section of whole bars on a bar line, anything else on the grid. */
    double pasteSnap(double t) {
        double g = hasTempo() ? (snapOn && gridIdx != 0 ? gridS(gridIdx) : beatS() / 4) : snapOn ? 0.05 : 0;
        if (clipRegion && hasTempo() && Math.abs(clipLen / barS() - Math.rint(clipLen / barS())) < 1e-6) g = barS();
        return g > 0 ? Math.round(t / g) * g : t;
    }
    /** ctrl+shift+V: the clipboard goes in at t and everything from there on moves later by its length (a section's
     *  own; a plain copy's whole bars). The region then sits on what was inserted. */
    void insertPaste(double t) {
        if (clipEmpty()) { toast("the clipboard is empty — ctrl+shift+C copies the region, ctrl+C the selection"); return; }
        double a = clipRegion ? clipT0 : clipStart();
        double len = clipRegion ? clipLen : copyOffset(clipboard, clipLanes);
        t = pasteSnap(t);
        pushUndo("");
        openTime(t, len);
        List<Clip> out = addCopies(clipboard, t - a); addLaneCopies(clipLanes, t - a);
        if (clipRegion) for (Marker m : clipMarkers) {
            if (markers.stream().noneMatch(x -> x.name.equals(m.name))) markers.add(new Marker(t + m.t, m.name));   // a second copy doesn't double a section's name
        }
        markers.sort(Comparator.comparingDouble(m -> m.t));
        loopA = t; loopB = t + len;
        markEdit();
        toast("inserted " + out.size() + " clips" + andCurves(clipLanes.size()) + " at " + (hasTempo() ? barBeat(t) : String.format(Locale.ROOT, "%.2fs", t)) + " · the rest moved "
                + (hasTempo() ? beatsLen(len) : String.format(Locale.ROOT, "%.2fs", len)) + " later");
    }
    /** ctrl+shift+D: a copy of the region inserted right after it, the rest of the song moving later. The region
     *  moves onto the copy, so the keys again make a third. */
    void repeatRegion() {
        if (!needRegion()) return;
        List<Clip> g = regionClips();
        double a = loopA, b = loopB;
        pushUndo("");
        List<Curve.Lane> ls = repeatLanes(a, b);
        addCopies(g, b - a); addLaneCopies(ls, b - a);
        loopA = b; loopB = b + (b - a);
        markEdit();
        toast(spanName(a, b) + " repeated after itself · the rest moved later · ctrl+shift+D again for another");
    }
    /** Empty bars the region's length, opened at its start: everything from there on moves later. */
    void openGap() {
        if (!needRegion()) return;
        pushUndo("");
        openTime(loopA, loopB - loopA);
        clearSelection();
        markEdit();
        toast("a gap of " + (hasTempo() ? beatsLen(loopB - loopA) : String.format(Locale.ROOT, "%.2fs", loopB - loopA)) + " opened at " + (hasTempo() ? barBeat(loopA) : String.format(Locale.ROOT, "%.2fs", loopA)));
    }
    /** Right-click the ruler (off a marker): the region as a section, and what the clipboard can do here. */
    void regionMenu(int x, int y) {
        JPopupMenu m = new JPopupMenu();
        double at = pasteSnap(tOf(x));
        String here = hasTempo() ? barBeat(at) : String.format(Locale.ROOT, "%.2fs", at);
        if (loopRegion()) {
            String rn = spanName(loopA, loopB);
            m.add(item("select the clips in " + rn + ", every track  (ctrl+shift+A)", this::selectRegion));
            m.add(item("copy it as a section  (ctrl+shift+C)", () -> copyRegion(false)));
            m.add(item("cut it and close the gap  (ctrl+shift+X)", () -> copyRegion(true)));
            m.add(item("repeat it: a copy inserted after it  (ctrl+shift+D)", this::repeatRegion));
            m.add(item("open a gap its length at its start", this::openGap));
            m.add(item("zoom to it  (shift+Z)", () -> zoomFit(true)));
            m.add(item("clear the region  (ctrl+L)", () -> { loopA = loopB = 0; markQuietEdit(); }));
        } else {
            JMenuItem hint = new JMenuItem("shift-drag the ruler to mark a region: then select, copy, cut or repeat it as a section");
            hint.setEnabled(false);
            m.add(hint);
        }
        if (!clipEmpty()) {
            m.addSeparator();
            m.add(item("insert the " + (clipRegion ? "copied section" : "copied clips") + " at " + here + ", the rest moving later  (ctrl+shift+V at the playhead)", () -> insertPaste(at)));
            m.add(item("paste over at " + here + "  (ctrl+V at the playhead)", () -> paste(at)));
        }
        m.addSeparator();
        m.add(item("the whole song in the window  (Z)", () -> zoomFit(false)));
        pop(m, this, x, y);
    }
    void copySel(boolean cut) {
        List<Clip> g = selection();
        List<Curve.Lane> ls = List.copyOf(laneSel());
        if (g.isEmpty() && ls.isEmpty()) { toast("nothing selected"); return; }
        clipLanes.clear(); clipLanes.addAll(ls);
        clipRegion = false; clipMarkers.clear();
        clipboard.clear();
        for (Clip c : g) clipboard.add(twin(c));
        if (cut) { pushUndo(""); synchronized (lock) { clips.removeAll(new HashSet<>(g)); } lanes.removeAll(new HashSet<>(ls)); clearSelection(); markEdit(); }
        toast((cut ? "cut " : "copied ") + (g.isEmpty() ? curves(ls.size()) : g.size() + " clip" + (g.size() == 1 ? "" : "s") + andCurves(ls.size())) + " — ctrl+V pastes at the playhead");
    }
    /** Pastes the clipboard so its first clip lands on t (on the grid), each clip on its own track. */
    void paste(double t) {
        if (clipEmpty()) { toast("the clipboard is empty — ctrl+C copies the selection"); return; }
        double a = clipRegion ? clipT0 : clipStart();   // a section keeps its place against its own start
        t = pasteSnap(t);
        pushUndo("");
        List<Clip> out = addCopies(clipboard, t - a); addLaneCopies(clipLanes, t - a);
        markEdit();
        toast("pasted " + (out.isEmpty() ? curves(clipLanes.size()) : out.size() + andCurves(clipLanes.size())) + " at " + (hasTempo() ? barBeat(t) : String.format(Locale.ROOT, "%.2fs", t)));
    }
    /** ctrl+Q: every selected clip's start onto the nearest grid line. */
    void quantizeSel() {
        List<Clip> g = selection();
        if (g.isEmpty()) { toast("select clips to quantize"); return; }
        double step = hasTempo() ? (gridIdx != 0 ? gridS(gridIdx) : beatS() / 4) : 0.05;
        pushUndo("");
        int moved = 0;
        for (Clip c : g) { double q = Math.round(c.start / step) * step; if (Math.abs(q - c.start) > 1e-9) { c.start = q; moved++; } }
        markEdit();
        toast(moved + " of " + g.size() + " moved onto the " + (hasTempo() ? gridName(gridIdx == 0 ? 5 : gridIdx) : "50 ms") + " grid");
    }
    void humanizeSel() {
        List<Clip> g = selection();
        if (g.isEmpty()) { toast("select clips to humanize"); return; }
        JTextField tf = new JTextField("8", 6), lf = new JTextField("6", 6);
        JPanel p = new JPanel(new GridLayout(0, 1, 2, 2));
        p.add(new JLabel("timing: up to ± this many ms")); p.add(tf);
        p.add(new JLabel("level: up to ± this many %")); p.add(lf);
        if (JOptionPane.showConfirmDialog(this, p, "Humanize " + g.size() + " clips", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        try { humanize(g, Double.parseDouble(tf.getText().trim()) / 1000, Double.parseDouble(lf.getText().trim()) / 100); }
        catch (NumberFormatException ex) { toast("couldn't read those numbers"); }
    }
    void humanize(List<Clip> g, double dtMax, double dlMax) {
        pushUndo("");
        for (Clip c : g) {
            c.start += (uiRng.nextDouble() * 2 - 1) * dtMax;
            c.p[P_LEVEL] = Math.max(0, Math.min(1, c.p[P_LEVEL] * (1 + (uiRng.nextDouble() * 2 - 1) * dlMax)));
        }
        markEdit();
        toast("humanized " + g.size() + " clips");
    }
    void numberDialog(String title, String prompt, String def, java.util.function.DoubleConsumer then) {
        String in = (String) JOptionPane.showInputDialog(this, prompt, title, JOptionPane.PLAIN_MESSAGE, null, null, def);
        if (in == null) return;
        try { then.accept(Double.parseDouble(in.trim())); } catch (NumberFormatException ex) { toast("couldn't read \"" + in + "\""); }
    }
    void scaleLevels(List<Clip> g, double pct) {
        pushUndo("");
        for (Clip c : g) c.p[P_LEVEL] = Math.max(0, Math.min(1, c.p[P_LEVEL] * pct / 100));
        markEdit();
        toast(g.size() + " clips at " + fmtNum(pct) + " % level");
    }
    /** Right-click on a clip (or on empty track space: clip == null). */
    void clipMenu(Clip clip, int x, int y) { pop(clipMenuOf(clip, x, y), this, x, y); }
    JPopupMenu clipMenuOf(Clip clip, int x, int y) {
        JPopupMenu m = new JPopupMenu();
        double at = tOf(x);
        if (clip == null) {
            m.add(item("paste here  (ctrl+V pastes at the playhead)", () -> paste(at)));
            if (!clipEmpty()) m.add(item("insert here, the rest of the song moving later  (ctrl+shift+V at the playhead)", () -> insertPaste(at)));
            if (loopRegion()) m.add(item("select the region's clips, every track  (ctrl+shift+A)", this::selectRegion));
            m.add(item("select all  (ctrl+A)", this::selectAll));
            int trk = Math.max(0, Math.min(nTracks - 1, trackAt(y)));
            if (curInst != null) m.add(item("place a " + curInst + " note here  (double-click)", () -> placeNote(trk, at)));
            m.add(item("open track " + (trk + 1) + " as a piano roll  (ctrl+P)", () -> { sel = null; selTrack = trk; toggleRoll(); }));
            m.addSeparator();
            m.add(item("instruments…  (Q)", () -> showInstBrowser(true)));
            m.add(item("track " + (trk + 1) + " settings: amp, guitarist, name…", () -> trackMenu(trk, x, y)));
            return m;
        }
        List<Clip> g = selection();
        String n = g.size() > 1 ? g.size() + " clips" : clip.name;
        m.add(item("play " + n + "  (P)", this::previewSel));
        m.addSeparator();
        m.add(item("copy  (ctrl+C)", () -> copySel(false)));
        m.add(item("cut  (ctrl+X)", () -> copySel(true)));
        m.add(item("paste at the playhead  (ctrl+V)", () -> paste(playPos)));
        m.add(item(g.size() > 1 ? "repeat after itself  (D)" : "duplicate  (D)", this::repeatSel));
        m.add(item("delete  (DEL)", this::deleteGroup));
        m.addSeparator();
        JMenu ad = new SubMenu("timing, pitch and level");
        ad.add(item("quantize to the grid  (ctrl+Q)", this::quantizeSel));
        ad.add(item("humanize…", this::humanizeSel));
        ad.add(item("transpose…  (ctrl+↑↓)", () -> numberDialog("Transpose", "Semitones (negative is down):", "12", v -> transposeSel(v))));
        ad.add(item("scale level…", () -> numberDialog("Scale level", "Percent of each clip's level (50 halves it):", "80", v -> scaleLevels(selection(), v))));
        ad.add(item("turn the track up / down here, after its amp…", () -> trimDialog(clip.track, clip)));
        m.add(ad);
        JMenu in = new SubMenu("name and instrument");
        in.add(item("rename…", this::renameSel));
        in.add(item("new instrument from this clip…", this::newInstrumentFromSel));
        if (layerable(g)) in.add(item("make a layered instrument from these " + g.size() + "…", this::makeLayeredFromSel));
        in.add(item("instruments…  (Q)", () -> showInstBrowser(true)));
        m.add(in);
        if (instOf(clip) != null) {
            m.addSeparator();
            addSwapMenus(m, clip);
            boolean drum = drummy(swapUnit(clip.name));
            JMenu dm = new SubMenu(drum ? "choke and tracks" : "tracks");
            addChokeMenu(dm, clip);
            addTrackMenus(dm, clip);
            if (dm.getItemCount() == 1) m.add(dm.getItem(0)); else if (dm.getItemCount() > 1) m.add(dm);
        }
        m.addSeparator();
        m.add(item("open track " + (clip.track + 1) + " as a piano roll  (ctrl+P)", () -> { sel = clip; toggleRoll(); }));
        return m;
    }

    // ---- tracks: names (`name=` on the track line, which the runtime's parser never reads) and the header menu
    final String[] trackName = new String[TRACKS];
    void trackMenu(int tr, int x, int y) {
        JPopupMenu m = new JPopupMenu();
        m.add(item("name track " + (tr + 1) + "…", () -> {
            String nm = (String) JOptionPane.showInputDialog(this, "Track " + (tr + 1) + " name (empty clears):", "Track name",
                    JOptionPane.PLAIN_MESSAGE, null, null, trackName[tr] != null ? trackName[tr] : "");
            if (nm == null) return;
            nm = nm.trim().replaceAll("\\s+", "_");
            pushUndo("");
            trackName[tr] = nm.isEmpty() ? null : nm;
            markQuietEdit();
        }));
        m.add(item("open as a piano roll  (ctrl+P)", () -> { sel = null; selTrack = tr; toggleRoll(); }));
        m.addSeparator();
        m.add(item("select every clip on it", () -> {
            multi.clear(); sel = null;
            synchronized (lock) { for (Clip c : clips) if (c.track == tr) { multi.add(c); if (sel == null) sel = c; } }
            toast(selection().size() + " selected");
        }));
        m.add(item(mute[tr] ? "unmute" : "mute", () -> { pushUndo(""); mute[tr] = !mute[tr]; markEdit(); }));
        m.add(item(soloed(tr) ? "solo off" : "solo  (\\)", () -> toggleSolo(tr, false)));
        m.add(item("solo only this one", () -> { soloMask = 0; toggleSolo(tr, true); }));
        m.add(item("spread the drums: one track each", this::spreadDrums));
        m.addSeparator();
        m.add(item((trackAmp[tr] != null ? "guitar amp on" : "add a guitar amp") + "…", () -> ampDialog(tr)));
        m.add(item((trackGuitar[tr] != null ? "guitarist on" : "add a guitarist") + "…", () -> guitarDialog(tr)));
        m.add(item((trackEq[tr] != null ? "equaliser on" : "add an equaliser") + "…", () -> eqDialog(tr)));
        m.add(item((trackComp[tr] != null ? "compressor on" : "add a compressor") + "…", () -> compDialog(tr)));
        m.addSeparator();
        double[] sp = trimSpan(tr, null);
        m.add(item(sp != null ? "turn it up / down over " + spanName(sp[0], sp[1]) + ", after its amp…" : "turn a stretch up / down after its amp: mark a region (shift-drag the ruler) or select its clips first", () -> trimDialog(tr, null)));
        long nTrim = lanes.stream().filter(l -> l.track == tr && l.curve.isFader()).count();
        m.add(item(openStrip == tr ? "close its curves  (shift+Y)" : "open its curves  (shift+Y)", () -> toggleStrip(tr)));
        m.add(newCurveMenu(tr, loopRegion() ? loopA : playPos));
        if (nTrim > 0) m.add(item("clear its " + nTrim + (nTrim == 1 ? " fader curve" : " fader curves"), () -> { pushUndo(""); lanes.removeIf(l -> l.track == tr && l.curve.isFader()); markEdit(); }));
        m.addSeparator();
        if (tr > 0) m.add(item("move it up  (with its name, fader, amp, compressor, guitarist, lanes)", () -> swapTracks(tr, tr - 1)));
        if (tr < nTracks - 1) m.add(item("move it down", () -> swapTracks(tr, tr + 1)));
        m.add(item("insert a track above it", () -> insertTrack(tr)));
        m.add(item("add a track at the bottom  (" + nTracks + " of " + TRACKS + ")", this::addTrack));
        m.add(item("remove it  (empty tracks only)", () -> removeTrack(tr)));
        pop(m, this, x, y);
    }

    // ---- more tracks, and tracks that move whole (2026-12-20)
    /** Track i becomes track to[i] (a permutation of all TRACKS), with everything that is the track's: its clips, name,
     *  fader, mute, amp, compressor, guitarist, lanes, and the `duck from` of anything that listened to it. */
    void mapTracks(int[] to) {
        synchronized (lock) { for (Clip c : clips) { c.track = to[c.track]; mapDuck(c, to); } }
        for (Clip in : insts.values()) mapDuck(in, to);
        double[] tv = trackVol.clone(); boolean[] mu = mute.clone(); String[] tn = trackName.clone();
        double[][] am = trackAmp, cm = trackComp, gt = trackGuitar, qm = trackEq, nqm = new double[TRACKS][], nam = new double[TRACKS][], ncm = new double[TRACKS][], ngt = new double[TRACKS][];
        for (int i = 0; i < TRACKS; i++) {
            trackVol[to[i]] = tv[i]; mute[to[i]] = mu[i]; trackName[to[i]] = tn[i];
            nam[to[i]] = am[i]; ncm[to[i]] = cm[i]; nqm[to[i]] = qm[i]; ngt[to[i]] = gt[i];
        }
        trackAmp = nam; trackComp = ncm; trackEq = nqm; trackGuitar = ngt;
        int sm = 0; int[] id = new int[TRACKS];
        for (int i = 0; i < TRACKS; i++) { id[to[i]] = trackId[i]; if (soloed(i)) sm |= 1 << to[i]; }
        trackId = id; soloMask = sm;
        for (int i = 0; i < lanes.size(); i++) { Curve.Lane l = lanes.get(i); if (l.track >= 0 && to[l.track] != l.track) setLane(i, moved(l, 0, to[l.track])); }
        if (openStrip >= 0) openStrip = to[openStrip];
        if (rollTrack >= 0) rollTrack = to[rollTrack];
        selTrack = to[Math.max(0, Math.min(TRACKS - 1, selTrack))];
        for (var dm : List.of(ampDialogs, compDialogs, eqDialogs, guitarDialogs)) for (JDialog d : new ArrayList<>(dm.values())) d.dispose();   // each was opened on a track number
    }
    static void mapDuck(Clip c, int[] to) {
        int di = c.p.length - N_TAIL + 10, from = (int) Math.round(c.p[di]);
        if (from >= 1 && from <= TRACKS) c.p[di] = to[from - 1] + 1;
    }
    boolean trackEmpty(int tr) { synchronized (lock) { return clips.stream().noneMatch(c -> c.track == tr); } }
    void swapTracks(int a, int b) {
        if (a < 0 || b < 0 || a >= nTracks || b >= nTracks || a == b) return;
        pushUndo("");
        int[] to = new int[TRACKS];
        for (int i = 0; i < TRACKS; i++) to[i] = i;
        to[a] = b; to[b] = a;
        mapTracks(to);
        showTrack(b);
        markEdit();
    }
    void addTrack() {
        if (nTracks >= TRACKS) { toast("a project takes " + TRACKS + " tracks"); return; }
        pushUndo("");
        nTracks++;
        showTrack(nTracks - 1);
        markQuietEdit();
        toast(nTracks + " tracks");
    }
    /** A new empty track at `at`; that track and those below it move down one. */
    void insertTrack(int at) {
        if (nTracks >= TRACKS) { toast("a project takes " + TRACKS + " tracks"); return; }
        pushUndo("");
        int[] to = new int[TRACKS];
        for (int i = 0; i < TRACKS; i++) to[i] = i < at ? i : i < nTracks ? i + 1 : i == nTracks ? at : i;   // the first unused track comes up to `at`
        nTracks++;
        mapTracks(to);
        trackVol[at] = 1; mute[at] = false; trackName[at] = null;
        showTrack(at);
        markEdit();
        toast("track " + (at + 1) + " is new · " + nTracks + " tracks");
    }
    /** Takes an empty track out: those below it move up one, and its amp, compressor, guitarist and lanes go with it. */
    void removeTrack(int tr) {
        if (!trackEmpty(tr)) { toast("track " + (tr + 1) + " still holds clips: move or delete them first"); return; }
        pushUndo("");
        lanes.removeIf(l -> l.track == tr);
        if (openStrip == tr) openStrip = -1;
        trackAmp[tr] = null; trackComp[tr] = null; trackEq[tr] = null; trackGuitar[tr] = null; trackName[tr] = null; trackVol[tr] = 1; mute[tr] = false; soloMask &= ~(1 << tr);
        int[] to = new int[TRACKS];
        for (int i = 0; i < TRACKS; i++) to[i] = i < tr ? i : i == tr ? nTracks - 1 : i < nTracks ? i - 1 : i;
        mapTracks(to);
        if (nTracks > MIN_TRACKS) nTracks--;
        clampTrackScroll();
        markEdit();
        toast("track " + (tr + 1) + " removed · " + nTracks + " tracks");
    }

    // ---- trims (2026-12-20): a stretch of a track turned up or down AFTER its compressor and amp. A clip's level only
    //      drives those (a saturated amp gives back the same loudness), so a section that is too loud used to need a
    //      track and an amp of its own. A trim is a flat fader lane (Curve.Lane.trim) over the stretch.
    static boolean isTrim(Curve.Lane l) {
        Curve u = l.curve;
        return u.isFader() && !u.loop && u.x.length == 4 && u.y[0] == 0 && u.y[1] == 1 && u.y[2] == 1 && u.y[3] == 0;
    }
    /** The stretch a trim of track `tr` would cover: the selected clips' on that track (from `clip`'s selection when
     *  given, and more than that one note), else the loop region, else the one clip; null when there is nothing to go by. */
    double[] trimSpan(int tr, Clip clip) {
        List<Clip> g = selection().stream().filter(c -> c.track == tr).toList();
        if (g.size() > 1 || (g.size() == 1 && !loopRegion())) {
            double a = Double.MAX_VALUE, b = -Double.MAX_VALUE;
            for (Clip c : g) { a = Math.min(a, c.start); b = Math.max(b, c.end()); }
            if (hasTempo() && g.size() > 1) { double bs = barS(); a = Math.floor(a / bs + 1e-6) * bs; b = Math.ceil(b / bs - 1e-6) * bs; }   // whole bars: a section's ringing last note is in
            return new double[]{Math.max(0, a), b};
        }
        if (loopRegion()) return new double[]{loopA, loopB};
        return clip != null ? new double[]{clip.start, clip.end()} : null;
    }
    Curve.Lane trimAt(int tr, double a, double b) {
        for (Curve.Lane l : lanes) if (l.track == tr && isTrim(l) && Math.abs(l.end() - b) < 0.005 && Math.abs(l.start - a) < 0.03) return l;
        return null;
    }
    void trimDialog(int tr, Clip clip) {
        double[] sp = trimSpan(tr, clip);
        if (sp == null) { toast("mark a region (shift-drag the ruler) or select the clips to turn down, then ask again"); return; }
        Curve.Lane old = trimAt(tr, sp[0], sp[1]);
        numberDialog("Trim track " + (tr + 1) + (trackName[tr] != null ? " · " + trackName[tr] : ""),
                "dB over " + spanName(sp[0], sp[1]) + ", after the track's compressor and amp\n(negative is quieter, -6 halves it; 0 takes the trim off):",
                old != null ? fmtNum(Math.rint(old.trimDb() * 10) / 10) : "-3", v -> setTrim(tr, sp[0], sp[1], v));
    }
    /** Turns track `tr` by `db` from a to b (replacing a trim already over that stretch; 0 dB removes it). */
    void setTrim(int tr, double a, double b, double db) {
        if (b - a < 0.05) return;
        db = Math.max(-60, Math.min(12, db));
        pushUndo("");
        Curve.Lane old = trimAt(tr, a, b);
        if (old != null) lanes.remove(old);
        double st = Math.max(0, a - 0.02);   // the ramp sits before the first note
        if (Math.abs(db) > 0.01) lanes.add(Curve.Lane.trim(tr, st, b - st, db));
        markEdit();
        toast(Math.abs(db) > 0.01 ? String.format(Locale.ROOT, "track %d %+.1f dB over %s, after its amp · the shapes panel's lanes edit it", tr + 1, db, spanName(a, b)) : "trim off");
    }

    // ---- curves on the timeline (2026-12-24): every lane is a block in a strip along the foot of its track, picked, dragged,
    //      resized, copied and boxed like a clip, alone or with clips. The strip is thin; opened (shift+Y, a double-click) it
    //      takes the room of a track or two and lays overlapping curves out in rows. A fader curve acts on the whole track
    //      while it lasts (green; a boost orange), any other on the notes under it (pink). A Lane never changes: an edit puts
    //      a new one in its place (setLane), and the selection follows it.
    final LinkedHashSet<Curve.Lane> selLanes = new LinkedHashSet<>();   // read it through laneSel()
    final ArrayList<Curve.Lane> clipLanes = new ArrayList<>();          // the clipboard's curves, beside `clipboard`
    Clip laneKey; int laneKeyN;     // the clip selection the picked curves belong to (keyLanes)
    LinkedHashMap<Integer, Curve.Lane> laneFrom = new LinkedHashMap<>();   // a drag: the curves by index, as they were grabbed
    Curve.Lane laneLead;            // the one under the mouse, as it was grabbed
    static final int DR_CMOVE = 14, DR_CSIZE = 15, DR_CSIZEL = 16;
    static final int BOX_BOTH = 0, BOX_CLIPS = 1, BOX_CURVES = 2;
    static final double LEAD = 0.03;   // a curve may start this much ahead of the grid line it belongs to (a trim's ramp is 0.02 s)
    int openStrip = -1, stripRows = 1, stripTracks = 1, stripMask;      // the open strip's track, its rows, the tracks' room it takes; which tracks have curves
    final IdentityHashMap<Curve.Lane, Integer> stripRow = new IdentityHashMap<>();

    static String curves(int n) { return n + (n == 1 ? " curve" : " curves"); }
    static String andCurves(int n) { return n == 0 ? "" : " and " + curves(n); }
    int clipSelN() { return multi.size() < 2 ? 0 : multi.size(); }
    void keyLanes() { laneKey = sel; laneKeyN = clipSelN(); }
    /** The picked curves. Much code selects clips without knowing of curves: once the clip selection is not the one they
     *  were picked with, they are let go, so DEL never takes a curve picked long ago. None in the roll, the grid, the bench. */
    Set<Curve.Lane> laneSel() {
        if (benchOn || inRoll() || inSteps()) return Set.of();
        if (!selLanes.isEmpty() && (laneKey != sel || laneKeyN != clipSelN())) { selLanes.clear(); laneAlone = false; }
        return selLanes;
    }
    void selectLanes(Collection<Curve.Lane> ls) {
        List<Curve.Lane> l = List.copyOf(ls);
        selLanes.clear(); selLanes.addAll(l); keyLanes(); laneAlone = false;
        if (sel == null && !l.isEmpty() && shapes != null) shapes.showLane(l.get(0));
    }
    void setLane(int i, Curve.Lane nu) { Curve.Lane old = lanes.set(i, nu); if (selLanes.remove(old)) selLanes.add(nu); }
    static Curve.Lane moved(Curve.Lane l, double dt, int track) { return l.at(track, l.start + dt, l.dur); }
    LinkedHashMap<Integer, Curve.Lane> grabbedLanes() {
        LinkedHashMap<Integer, Curve.Lane> m = new LinkedHashMap<>();
        Set<Curve.Lane> ls = laneSel();
        if (!ls.isEmpty()) for (int i = 0; i < lanes.size(); i++) if (ls.contains(lanes.get(i))) m.put(i, lanes.get(i));
        return m;
    }

    // ---- where a curve belongs, and cutting one in time
    /** The time a curve belongs to: its start, or the sixteenth just after it when it only leads into that (a trim's ramp). */
    double laneAnchor(Curve.Lane l) {
        if (!hasTempo()) return isTrim(l) && l.start > 0 ? l.start + 0.02 : l.start;
        double g = beatS() / 4, n = Math.ceil(l.start / g - 1e-4) * g;
        return n - l.start <= LEAD ? n : l.start;
    }
    boolean inRegion(Curve.Lane l, double a, double b) { double t = laneAnchor(l); return t >= a - 1e-6 && t < b - 1e-6; }
    static boolean wholeLoops(Curve.Lane l, double dt) { Curve u = l.curve; double n = dt / u.len; return u.loop && u.len > 0 && Math.abs(n - Math.rint(n)) < 2e-3; }
    static Curve.Lane trimOf(Curve.Lane l, double a, double b) { return Curve.Lane.trim(l.track, a, b - a, l.trimDb()).linked(l.group); }
    /** A curve through points at timeline times (thinned to what a curve holds). */
    static Curve.Lane through(Curve.Lane l, ArrayList<double[]> p) {
        while (p.size() > Curve.MAX_POINTS) p.remove(p.size() / 2);
        double a = p.get(0)[0], d = Math.max(0.001, p.get(p.size() - 1)[0] - a);
        double[] x = new double[p.size()], y = new double[p.size()];
        for (int i = 0; i < x.length; i++) { x[i] = (p.get(i)[0] - a) / d; y[i] = p.get(i)[1]; }
        return new Curve.Lane(l.track, a, d, l.curve.withLen(0).withLoop(false).withPoints(x, y), l.group, null);   // drawn anew: not its shape's any more
    }
    /** The part of a curve from a to b, sounding as it did there: a loop keeps its phase, a shape its place. A gain cut
     *  off its unity gets a 20 ms ramp (ahead of a, inside b), so nothing clicks. */
    static Curve.Lane slice(Curve.Lane l, double a, double b) {
        a = Math.max(a, l.start); b = Math.min(b, l.end());
        boolean cutA = a > l.start + 1e-6, cutB = b < l.end() - 1e-6;
        if (!cutA && !cutB) return l;
        if (isTrim(l)) return trimOf(l, cutA ? Math.max(0, a - 0.02) : a, b);
        Curve u = l.curve;
        double span = u.len > 0 ? u.len : l.dur;
        if (u.loop) {
            double ph = (a - l.start) / span; ph -= Math.floor(ph);
            u = u.withLen(span);
            if (ph > 2e-3 && ph < 1 - 2e-3) {   // starting inside a pass: the pass is turned round to begin there
                ArrayList<double[]> p = new ArrayList<>();
                p.add(new double[]{0, u.at(ph)});
                for (int i = 0; i < u.x.length; i++) if (u.x[i] > ph) p.add(new double[]{u.x[i] - ph, u.y[i]});
                for (int i = 0; i < u.x.length; i++) if (u.x[i] < ph) p.add(new double[]{u.x[i] + 1 - ph, u.y[i]});
                p.add(new double[]{1, u.at(ph)});
                u = through(l, p).curve.withLen(span).withLoop(true);
            }
            return new Curve.Lane(l.track, a, b - a, u, l.group, drawnAlike(u, l.curve) ? l.shape : null);
        }
        ArrayList<double[]> p = new ArrayList<>();
        double ya = u.at(u.phase((a - l.start) / span)), yb = u.at(u.phase((b - l.start) / span));
        boolean gain = (u.isFader() || u.isVolume()) && u.interp != Curve.HOLD && b - a > 0.05;
        if (cutA && gain && Math.abs(ya) > 0.02 && a > 0.02) p.add(new double[]{a - 0.02, 0});
        p.add(new double[]{a, ya});
        boolean ramp = cutB && gain && Math.abs(yb) > 0.02;
        double last = ramp ? b - 0.02 : b;
        for (int i = 0; i < u.x.length; i++) { double t = l.start + u.x[i] * span; if (t > a + 1e-9 && t < last - 1e-9) p.add(new double[]{t, u.y[i]}); }
        if (ramp) p.add(new double[]{last, u.at(u.phase((last - l.start) / span))});
        p.add(new double[]{b, ramp ? 0 : yb});
        return through(l, p);
    }
    /** A curve that began before a, with a..b taken out of the song: the shape's two sides meet at a. */
    static List<Curve.Lane> without(Curve.Lane l, double a, double b) {
        if (l.end() <= b + LEAD) return List.of(slice(l, l.start, a));
        if (isTrim(l)) return List.of(trimOf(l, l.start, l.end() - (b - a)));
        Curve u = l.curve;
        if (wholeLoops(l, b - a)) return List.of(l.at(l.track, l.start, l.dur - (b - a)));
        if (u.loop) return List.of(slice(l, l.start, a), moved(slice(l, b, l.end()), a - b, l.track));
        double span = u.len > 0 ? u.len : l.dur;
        ArrayList<double[]> p = new ArrayList<>();
        for (int i = 0; i < u.x.length; i++) { double t = l.start + u.x[i] * span; if (t < a - 1e-9) p.add(new double[]{t, u.y[i]}); }
        p.add(new double[]{a, u.at(u.phase((a - l.start) / span))});
        p.add(new double[]{a, u.at(u.phase((b - l.start) / span))});
        for (int i = 0; i < u.x.length; i++) { double t = l.start + u.x[i] * span; if (t > b + 1e-9 && t < l.end() - 1e-9) p.add(new double[]{t - (b - a), u.y[i]}); }
        p.add(new double[]{l.end() - (b - a), u.at(u.phase((l.end() - l.start) / span))});
        return List.of(through(l, p));
    }
    /** Began before the section and reaches into it. */
    boolean spans(Curve.Lane l, double a) { return laneAnchor(l) < a - 1e-6 && l.end() > a + LEAD; }
    /** A curve that starts in a section ending at b goes with it whole when it only rings on past it, under a bar (as a
     *  crash does); one that goes on for longer is the following bars' too (a trim over twenty), and is parted at b. */
    boolean tail(Curve.Lane l, double b) { return l.end() < b + (hasTempo() ? barS() : 2) - LEAD; }
    /** A section's curves: those that start in it, and the part over it of any that began before or go on long after. */
    List<Curve.Lane> regionLanes(double a, double b) {
        ArrayList<Curve.Lane> out = new ArrayList<>();
        for (Curve.Lane l : lanes) if (inRegion(l, a, b)) out.add(tail(l, b) ? l : slice(l, a, b)); else if (spans(l, a)) out.add(slice(l, a, b));
        return out;
    }
    void replaceLanes(java.util.function.Function<Curve.Lane, List<Curve.Lane>> f) {
        ArrayList<Curve.Lane> out = new ArrayList<>();
        for (Curve.Lane l : lanes) out.addAll(f.apply(l));
        lanes.clear(); lanes.addAll(out); selLanes.clear();
    }
    /** What regionLanes took, out of the song, and everything after it moved up to close the gap. */
    void closeTime(double a, double b) {
        ArrayList<Curve.Lane> later = new ArrayList<>();
        replaceLanes(l -> {
            if (!inRegion(l, a, b)) return spans(l, a) ? without(l, a, b) : List.of(l);
            if (!tail(l, b)) later.add(moved(slice(l, b, l.end()), a - b, l.track));
            return List.of();
        });
        ripple(b, a - b);
        lanes.addAll(later);
    }
    /** Room for dt at t: everything from there on moves later, and a curve across t is parted there, so what goes in
     *  plays under its own curves only. */
    void openTime(double t, double dt) {
        ArrayList<Curve.Lane> later = new ArrayList<>();
        replaceLanes(l -> { if (!spans(l, t)) return List.of(l); later.add(moved(slice(l, t, l.end()), dt, l.track)); return List.of(slice(l, l.start, t)); });
        ripple(t, dt);
        lanes.addAll(later);
    }
    /** Moves everything from b on later by the region's length, and gives the curves for a copy of a..b put in at b. One that covers the region and more grows over the copy instead when
     *  that is the same thing (a trim, whole loops); any other is parted at b. */
    List<Curve.Lane> repeatLanes(double a, double b) {
        ArrayList<Curve.Lane> copy = new ArrayList<>(), later = new ArrayList<>();
        double dt = b - a;
        replaceLanes(l -> {
            boolean in = inRegion(l, a, b);
            if (in && tail(l, b)) { copy.add(l); return List.of(l); }
            if (!in && !spans(l, a)) return List.of(l);
            boolean covers = l.end() > b - LEAD && laneAnchor(l) < a + 1e-6;
            if (covers && isTrim(l)) return List.of(trimOf(l, l.start, l.end() + dt));
            if (covers && wholeLoops(l, dt)) return List.of(l.at(l.track, l.start, l.dur + dt));
            copy.add(slice(l, a, b));
            if (l.end() <= b + LEAD) return List.of(l);
            later.add(moved(slice(l, b, l.end()), dt, l.track));
            return List.of(slice(l, l.start, b));
        });
        ripple(b, dt);
        lanes.addAll(later);
        return copy;
    }
    boolean clipEmpty() { return clipboard.isEmpty() && clipLanes.isEmpty(); }
    double clipStart() { return Math.min(clipboard.stream().mapToDouble(c -> c.start).min().orElse(1e9), clipLanes.stream().mapToDouble(this::laneAnchor).min().orElse(1e9)); }
    /** How far D moves a copy: clips by whole bars (repeatOffset), far enough for the curves with them; curves alone right
     *  after themselves, on the sixteenths. */
    double copyOffset(List<Clip> g, Collection<Curve.Lane> ls) {
        if (ls.isEmpty()) return repeatOffset(g);
        double a = ls.stream().mapToDouble(this::laneAnchor).min().orElse(0), len = ls.stream().mapToDouble(Curve.Lane::end).max().orElse(0) - a;
        double cell = !hasTempo() ? 0 : g.isEmpty() ? beatS() / 4 : barS();
        if (cell > 0) len = Math.max(1, Math.ceil(len / cell - 1e-3)) * cell;
        return g.isEmpty() ? len : Math.max(len, repeatOffset(g));
    }
    /** Copies dt later, picked together with whatever clips are selected (call it after addCopies). */
    void addLaneCopies(Collection<Curve.Lane> src, double dt) {
        HashMap<Integer, Integer> ids = new HashMap<>(); int[] next = {newLink()};   // the copies are linked among themselves
        List<Curve.Lane> out = src.stream().map(l -> moved(l, dt, l.track).linked(l.group == 0 ? 0 : ids.computeIfAbsent(l.group, g -> next[0]++))).toList();
        lanes.addAll(out);
        selectLanes(out);
    }
    /** X with only curves picked: each parted at the playhead. */
    void splitLanes(double t) {
        List<Curve.Lane> ls = laneSel().stream().filter(l -> t > l.start + 0.05 && t < l.end() - 0.05).toList();
        if (ls.isEmpty()) { toast("put the playhead inside the curve to split it"); return; }
        pushUndo("");
        ArrayList<Curve.Lane> right = new ArrayList<>();
        for (Curve.Lane l : ls) { lanes.set(lanes.indexOf(l), slice(l, l.start, t)); right.add(slice(l, t, l.end())); }
        lanes.addAll(right); selectLanes(right);
        markEdit();
        toast(curves(ls.size()) + " split — the right " + (ls.size() == 1 ? "half is" : "halves are") + " picked");
    }

    // ---- links and shapes (2026-12-24). A link (Lane.group, `g=` in the file): one curve on several tracks, the same time
    //      and shape with a depth of its own on each. A click picks all of it and an edit reaches all of it; alt-click takes
    //      one track's alone. A shape name (Lane.shape, `s=`): curves drawn from one shape wherever they are; redraw one and
    //      all follow, as notes follow an instrument. Both are kept honest after every edit (tidyLinks): what no longer
    //      stands together or is drawn alike is no longer linked.
    boolean laneAlone;              // picked with alt: edits reach this one curve, and it leaves its link and its shape
    boolean depthAll;               // the shapes panel's depth moves every track of a linked curve, in proportion
    HashMap<Integer, Double> depthFrom;   // while it is dragged: the linked depths by track as they were, so a pass through 0 loses nothing
    void grabDepths(int k) { depthFrom = new HashMap<>(); for (Curve.Lane m : linked(lanes.get(k))) depthFrom.put(m.track, m.curve.depth); }
    static boolean drawnAlike(Curve a, Curve b) {
        if (a.x.length != b.x.length || a.interp != b.interp) return false;
        for (int i = 0; i < a.x.length; i++) if (Math.abs(a.x[i] - b.x[i]) > 1e-4 || Math.abs(a.y[i] - b.y[i]) > 1e-4) return false;
        return true;
    }
    /** The same curve but for its track and depth. */
    static boolean sameButDepth(Curve.Lane a, Curve.Lane b) {
        return Math.abs(a.start - b.start) < 2e-4 && Math.abs(a.dur - b.dur) < 2e-4 && a.curve.target.equals(b.curve.target) && a.curve.loop == b.curve.loop
            && Math.abs(a.curve.len - b.curve.len) < 1e-4 && drawnAlike(a.curve, b.curve);
    }
    int newLink() { int n = 0; for (Curve.Lane l : lanes) n = Math.max(n, l.group); return n + 1; }
    /** The curve and those linked to it, itself first. */
    List<Curve.Lane> linked(Curve.Lane l) {
        ArrayList<Curve.Lane> out = new ArrayList<>(List.of(l));
        if (l.group > 0) for (Curve.Lane k : lanes) if (k != l && k.group == l.group) out.add(k);
        return out;
    }
    List<Curve.Lane> withLinked(Collection<Curve.Lane> ls) {
        LinkedHashSet<Curve.Lane> out = new LinkedHashSet<>();
        for (Curve.Lane l : ls) out.addAll(linked(l));
        return List.copyOf(out);
    }
    void tidyLinks() {
        HashMap<String, Curve.Lane> shape = new HashMap<>();
        TreeMap<Integer, ArrayList<ArrayList<Integer>>> by = new TreeMap<>();
        for (int i = 0; i < lanes.size(); i++) {
            Curve.Lane l = lanes.get(i);
            if (l.shape != null) { Curve.Lane f = shape.putIfAbsent(l.shape, l); if (f != null && !drawnAlike(f.curve, l.curve)) setLane(i, l = l.named(null)); }
            if (l.group <= 0) continue;
            ArrayList<ArrayList<Integer>> parts = by.computeIfAbsent(l.group, k -> new ArrayList<>());
            ArrayList<Integer> in = null;
            for (ArrayList<Integer> p : parts) if (sameButDepth(lanes.get(p.get(0)), l)) { in = p; break; }
            if (in == null) parts.add(in = new ArrayList<>());
            final int tr = l.track;
            if (in.stream().anyMatch(k -> lanes.get(k).track == tr)) setLane(i, l.linked(0)); else in.add(i);
        }
        if (by.isEmpty()) return;
        int next = by.lastKey() + 1;
        for (var e : by.entrySet()) {
            ArrayList<Integer> most = e.getValue().get(0);
            for (ArrayList<Integer> p : e.getValue()) if (p.size() > most.size()) most = p;
            for (ArrayList<Integer> p : e.getValue()) {
                int id = p.size() < 2 ? 0 : p == most ? e.getKey() : next++;
                for (int i : p) if (lanes.get(i).group != id) setLane(i, lanes.get(i).linked(id));
            }
        }
    }
    /** An edit from the shapes panel to curve k: to its links with it, each at its own depth, and a redrawn shape to every
     *  curve of its name. Picked with alt: to that one, which leaves both. */
    void editLane(int k, Curve nu) {
        Curve.Lane l = lanes.get(k);
        Curve old = l.curve;
        boolean redrawn = !drawnAlike(old, nu), moves = !old.target.equals(nu.target);
        if (laneAlone) { setLane(k, (redrawn ? l.named(null) : l).with(nu)); return; }
        if (!redrawn && !moves && old.len == nu.len && old.loop == nu.loop) {   // only its depth
            double was = depthFrom != null ? depthFrom.getOrDefault(l.track, 0.0) : old.depth;
            if (depthAll && was != 0) for (Curve.Lane m : linked(l)) if (m != l) {
                double d = (depthFrom != null ? depthFrom.getOrDefault(m.track, 0.0) : m.curve.depth) * nu.depth / was;
                setLane(lanes.indexOf(m), m.with(m.curve.withDepth(nu.isFader() || nu.isVolume() ? Math.max(-1, Math.min(4, d)) : d)));
            }
            setLane(k, l.with(nu));
            return;
        }
        for (Curve.Lane m : linked(l)) setLane(lanes.indexOf(m), m.with(m == l || moves ? nu : nu.withDepth(m.curve.depth)));
        if (redrawn && l.shape != null) for (int i = 0; i < lanes.size(); i++) {
            Curve.Lane m = lanes.get(i);
            if (l.shape.equals(m.shape)) setLane(i, m.with(m.curve.withPoints(nu.x, nu.y).withInterp(nu.interp)));
        }
    }
    long shapeUses(String name) { return lanes.stream().filter(l -> name.equals(l.shape)).count(); }
    /** Names a curve's shape (or renames it, everywhere): its links and every unnamed curve drawn the same take the name. */
    boolean nameShape(Curve.Lane l, String name) {
        name = name.trim().replaceAll("\\s+", "_");
        if (name.isEmpty() || name.equals(l.shape)) return false;
        if (isTrim(l)) { toast("a trim is only a level: it has no shape to name"); return false; }
        if (shapeUses(name) > 0) { toast("there is a shape called " + name + " already: pick it from the list to use it here"); return false; }
        pushUndo("");
        for (int i = 0; i < lanes.size(); i++) {
            Curve.Lane m = lanes.get(i);
            if (l.shape != null ? l.shape.equals(m.shape) : m == l || m.shape == null && drawnAlike(m.curve, l.curve)) setLane(i, m.named(name));
        }
        markEdit();
        toast(name + ": " + curves((int) shapeUses(name)) + " drawn from it · redraw one and all follow · alt-click one to change it alone");
        return true;
    }
    /** The picked curves take a shape of the song, each at its own depth, loop and time. */
    void useShape(String name) {
        Curve.Lane from = lanes.stream().filter(l -> name.equals(l.shape)).findFirst().orElse(null);
        List<Curve.Lane> ls = laneSel().stream().filter(l -> !isTrim(l)).toList();
        if (from == null || ls.isEmpty()) { toast("pick curves on the timeline to give them a shape (a trim is only a level)"); return; }
        pushUndo("");
        for (Curve.Lane l : ls) setLane(lanes.indexOf(l), l.with(l.curve.withPoints(from.curve.x, from.curve.y).withInterp(from.curve.interp)).named(name));
        markEdit();
        toast(curves(ls.size()) + " drawn from " + name);
    }
    void dropShape() {
        List<Curve.Lane> ls = List.copyOf(laneSel());
        pushUndo("");
        for (Curve.Lane l : ls) setLane(lanes.indexOf(l), l.named(null));
        markEdit();
        toast(curves(ls.size()) + " on " + (ls.size() == 1 ? "its" : "their") + " own shape now");
    }
    /** The curve on one more track, linked; or off that track when it is there already. */
    void linkTrack(Curve.Lane l, int tr) {
        if (l.track < 0 || l.track == tr) return;
        pushUndo("");
        Curve.Lane there = linked(l).stream().filter(k -> k.track == tr).findFirst().orElse(null);
        if (there != null) { lanes.remove(there); selLanes.remove(there); markEdit(); toast("off track " + (tr + 1)); return; }
        if (l.group == 0) { Curve.Lane g = l.linked(newLink()); setLane(lanes.indexOf(l), g); l = g; }
        lanes.add(moved(l, 0, tr));
        sel = null; multi.clear(); selectLanes(linked(l));
        markEdit();
        toast("on track " + (tr + 1) + " too, linked · each track keeps its own depth");
    }
    void unlinkSel() {
        List<Curve.Lane> ls = List.copyOf(laneSel());
        pushUndo("");
        for (Curve.Lane l : ls) setLane(lanes.indexOf(l), l.linked(0));
        markEdit();
        toast(curves(ls.size()) + " each on its own again");
    }
    /** The unlinked curves standing at the same time and drawn alike on different tracks, as one link each. */
    List<List<Curve.Lane>> alike() {
        ArrayList<List<Curve.Lane>> out = new ArrayList<>();
        for (Curve.Lane l : lanes) {
            if (l.group > 0 || l.track < 0) continue;
            List<Curve.Lane> in = null;
            for (List<Curve.Lane> p : out) if (sameButDepth(p.get(0), l) && p.stream().noneMatch(k -> k.track == l.track)) { in = p; break; }
            if (in == null) out.add(in = new ArrayList<>());
            in.add(l);
        }
        out.removeIf(p -> p.size() < 2);
        return out;
    }
    void linkAlike() {
        List<List<Curve.Lane>> ps = alike();
        if (ps.isEmpty()) { toast("no unlinked curves at the same time and drawn alike on several tracks"); return; }
        pushUndo("");
        int id = newLink(), n = 0;
        for (List<Curve.Lane> p : ps) { for (Curve.Lane l : p) { setLane(lanes.indexOf(l), l.linked(id)); n++; } id++; }
        selectLanes(withLinked(List.copyOf(laneSel())));
        markEdit();
        toast(n + " curves are now " + ps.size() + " linked ones · a click picks one on all its tracks, alt-click on a single track");
    }
    JMenu shapeMenu(Curve.Lane l) {
        JMenu m = new SubMenu(l.shape != null ? "shape: " + l.shape + "  (" + curves((int) shapeUses(l.shape)) + ")" : "shape");
        m.add(item(l.shape != null ? "rename it…" : "name it…  (every curve drawn the same shares it)", () -> {
            String in = (String) JOptionPane.showInputDialog(this, "The shape's name:", "Shape", JOptionPane.PLAIN_MESSAGE, null, null, l.shape != null ? l.shape : "");
            if (in != null && lanes.contains(l)) nameShape(l, in);
        }));
        if (l.shape != null) {
            m.add(item("pick every curve drawn from it", () -> { sel = null; multi.clear(); selectLanes(lanes.stream().filter(k -> l.shape.equals(k.shape)).toList()); toast(curves(selLanes.size()) + " picked"); }));
            m.add(item("let the picked ones go their own way", this::dropShape));
        }
        TreeSet<String> names = new TreeSet<>();
        for (Curve.Lane k : lanes) if (k.shape != null && !k.shape.equals(l.shape)) names.add(k.shape);
        if (!names.isEmpty()) m.addSeparator();
        for (String n : names) m.add(item("use " + n + "  (" + shapeUses(n) + ")", () -> useShape(n)));
        return m;
    }

    // ---- the strip
    boolean stripsShown() { return !benchOn && !inRoll() && !inSteps(); }
    boolean stripOn(int tr) { return tr >= 0 && stripsShown() && ((stripMask >>> tr & 1) != 0 || tr == openStrip); }
    int stripH() { return slimLanes() ? Math.max(5, laneH * 2 / 5) : Math.max(13, Math.min(26, laneH * 4 / 11)); }   // 16 of a full lane's 44
    int stripY(int tr) { return laneY(tr) + trackH() - stripH(); }
    int stripBottom(int tr) { return laneY(tr) + trackH() * (1 + (tr == openStrip ? stripRoom(trackScroll) : 0)); }
    /** How many tracks' room the open strip takes when scrolled to s: less when its track is near the bottom. */
    int stripRoom(int s) {
        int full = lanesRoom() / trackH();
        return openStrip < s || openStrip < 0 || openStrip >= s + full || !stripsShown() ? 0 : Math.max(0, Math.min(stripTracks, full - 1 - (openStrip - s)));
    }
    boolean curveDragging() { return dragMode == DR_CMOVE || dragMode == DR_CSIZE || dragMode == DR_CSIZEL || dragMode == DR_MOVE; }
    /** Which tracks have curves, and the open strip's rows (the first free one, in order of time). */
    void curvesChanged() {
        int m = 0;
        for (Curve.Lane l : lanes) m |= l.track < 0 ? -1 : 1 << l.track;
        stripMask = m;
        if (openStrip >= nTracks) openStrip = -1;
        stripRow.clear();
        if (openStrip < 0) return;
        ArrayList<Double> ends = new ArrayList<>();
        for (Curve.Lane l : lanes.stream().filter(l -> l.track < 0 || l.track == openStrip).sorted(Comparator.comparingDouble((Curve.Lane l) -> l.start).thenComparingDouble(l -> -l.dur)).toList()) {
            int r = 0;
            while (r < ends.size() && ends.get(r) > l.start + LEAD) r++;
            if (r == ends.size()) ends.add(l.end()); else ends.set(r, l.end());
            stripRow.put(l, r);
        }
        stripRows = Math.max(1, ends.size());
        if (!curveDragging()) stripTracks = Math.max(1, Math.min(Math.max(1, 110 / trackH()), (int) Math.ceil((stripRows * 20 + 2 - stripH()) / (double) trackH())));   // the tracks below hold still while something is dragged
    }
    void toggleStrip(int tr) {
        if (!stripsShown()) { toast("the curve strips are on the timeline's tracks"); return; }
        openStrip = openStrip == tr || tr < 0 || tr >= nTracks ? -1 : tr;
        curvesChanged();
        if (openStrip >= 0) { showTrack(tr); while (trackScroll < tr && stripRoom(trackScroll) < stripTracks) trackScroll++; selTrack = tr; }
        clampTrackScroll();
        toast(openStrip < 0 ? "curve strip closed" : "curves of track " + (tr + 1) + (trackName[tr] != null ? " · " + trackName[tr] : "") + " · shift+Y closes the strip");
        repaint();
    }
    Rectangle laneRect(Curve.Lane l, int tr) {
        int x = xOf(l.start), w = Math.max(3, xOf(l.end()) - x), y = stripY(tr), h = stripBottom(tr) - y - 1;
        if (tr != openStrip) return new Rectangle(x, y, w, h);
        double rh = Math.min(26, h / (double) stripRows);
        int r = stripRow.getOrDefault(l, 0), y0 = y + (int) (r * rh), y1 = y + (int) ((r + 1) * rh);
        return new Rectangle(x, y0, w, Math.max(3, y1 - y0 - 1));
    }
    /** The curve under the mouse: the shortest there, which is the one drawn on top. */
    Curve.Lane laneAt(int mx, int my) {
        if (!stripsShown() || mx < tlX() || my < tracksY() || my >= tracksY() + tracksH()) return null;
        int tr = trackAt(my);
        if (tr >= nTracks || !stripOn(tr) || my < stripY(tr)) return null;
        Curve.Lane hit = null;
        for (Curve.Lane l : lanes) if ((l.track < 0 || l.track == tr) && laneRect(l, tr).contains(mx, my) && (hit == null || l.dur < hit.dur)) hit = l;
        return hit;
    }
    /** What a box takes: inside one track's strip only curves, over one track's notes only clips, else both. */
    int boxTakes() {
        int a = Math.min(boxY0, boxY1), b = Math.max(boxY0, boxY1), ta = trackAt(a), tb = trackAt(b);
        if (ta != tb || !stripOn(ta)) return BOX_BOTH;
        return a >= stripY(ta) ? BOX_CURVES : b < stripY(ta) ? BOX_CLIPS : BOX_BOTH;
    }
    /** A press in a track's strip. False: on nothing, and it goes on as a press on empty track space (scrub, box). */
    boolean curvePress(MouseEvent e, int tr, int mx, int my) {
        Curve.Lane l = laneAt(mx, my);
        boolean right = SwingUtilities.isRightMouseButton(e);
        if (l == null) {
            if (right) { curveMenu(null, tr, mx, my); return true; }
            if (e.getClickCount() == 2) { toggleStrip(tr); return true; }
            return false;
        }
        Set<Curve.Lane> ls = laneSel();
        if (e.isShiftDown() && !right) {
            ArrayList<Curve.Lane> nw = new ArrayList<>(ls);
            List<Curve.Lane> all = e.isAltDown() ? List.of(l) : linked(l);
            if (nw.contains(l)) nw.removeAll(all); else { nw.removeAll(all); nw.addAll(0, all); }
            selectLanes(nw);
            toast((sel == null ? "" : selection().size() + " selected and ") + curves(nw.size()));
            return true;
        }
        boolean alone = e.isAltDown() && !right;
        if (alone || laneAlone || !ls.contains(l)) { sel = null; multi.clear(); selectLanes(alone ? List.of(l) : linked(l)); laneAlone = alone; }
        else if (shapes != null && sel == null) shapes.cur = lanes.indexOf(l);
        selTrack = tr;
        if (right) { curveMenu(l, tr, mx, my); return true; }
        if (e.getClickCount() == 2) { if (openStrip != tr) toggleStrip(tr); showShapes(true); return true; }
        pendingSnap = snapshot();
        Rectangle r = laneRect(l, tr);
        int edge = r.width >= 18 ? 6 : r.width >= 12 ? 3 : 0;
        dragMode = mx >= r.x + r.width - edge ? DR_CSIZE : mx < r.x + edge ? DR_CSIZEL : DR_CMOVE;
        laneLead = l; laneFrom = grabbedLanes(); grabOff = tOfRaw(mx); dragTrack = tr;
        groupFrom = null;
        if (sel != null) { groupFrom = new HashMap<>(); for (Clip c : selection()) groupFrom.put(c, new double[]{c.start, c.track}); }
        return true;
    }
    /** Dragging a block moves everything picked; an edge resizes that one curve. What snaps is the time the curve belongs
     *  to (laneAnchor), so a trim goes on starting its ramp just ahead of the line. */
    void curveDrag(MouseEvent e, int mx, int my) {
        Curve.Lane l = laneLead;
        if (l == null) return;
        double an = laneAnchor(l), d = tOfRaw(mx) - grabOff;
        if (dragMode == DR_CMOVE) {
            int nt = Math.max(0, Math.min(nTracks - 1, trackAt(my)));
            if (!laneShown(nt)) showTrack(nt);
            double dt = Math.abs(d * pps) < 3 && pendingSnap != null ? 0 : snap(an + d, e) - an;
            if (dt == 0 && nt == dragTrack && pendingSnap != null) return;   // a click that shook: nothing moved yet
            commitPending();
            moveAll(dt, nt - dragTrack);
            markEdit();
            return;
        }
        if (Math.abs(d * pps) < 3 && pendingSnap != null) return;
        commitPending();
        double a = l.start, b = l.end();
        if (dragMode == DR_CSIZE) b = Math.max(a + 0.05, snap(b + d, e)); else a = Math.min(b - 0.05, snap(an + d, e) - (an - l.start));
        for (var f : laneFrom.entrySet()) {   // it, and its links with it
            Curve.Lane k = f.getValue();
            if (k == l || l.group > 0 && k.group == l.group) setLane(f.getKey(), isTrim(k) ? trimOf(k, a, b) : k.at(k.track, a, b - a));
        }
        markEdit();
    }
    /** Brings a curve picked in the shapes panel's list into view. */
    void revealLane(Curve.Lane l) {
        if (l.track >= 0) { selTrack = l.track; showTrack(l.track); }
        double wide = (getWidth() - 12 - tlX()) / pps;
        if (l.end() < scroll || l.start > scroll + wide) scroll = Math.max(0, l.start - wide * 0.2);
        repaint();
    }
    void newCurve(int tr, double at, String target) {
        double a, b;
        if (loopRegion() && at >= loopA - 1e-6 && at < loopB) { a = loopA; b = loopB; }
        else if (hasTempo()) { a = Math.floor(at / barS() + 1e-6) * barS(); b = a + barS(); }
        else { a = at; b = at + 1; }
        Curve u = new Curve(target, 0.5, 0, false, Curve.LINEAR, new double[]{0, 1}, new double[]{0, 1});
        if (u.isFader() || u.isVolume()) u = u.withDepth(-1).withPoints(new double[]{0, 1}, new double[]{1, 0});   // a fade in
        else for (int t = 0; t < TYPE_NAMES.length; t++) if (u.paramIdx(t) >= 0) { PSpec s = spec(t, u.paramIdx(t)); u = u.withDepth((s.max() - s.min()) * 0.25); break; }
        pushUndo("");
        Curve.Lane l = new Curve.Lane(tr, a, b - a, u);
        lanes.add(l);
        sel = null; multi.clear(); selectLanes(List.of(l)); selTrack = tr;
        markEdit();
        toast("a curve on track " + (tr + 1) + " over " + spanName(a, b) + " · the shapes panel (Y) edits its shape");
    }
    JMenu newCurveMenu(int tr, double at) {
        JMenu m = new SubMenu("new curve on track " + (tr + 1) + (loopRegion() && at >= loopA - 1e-6 && at < loopB ? " over the region" : hasTempo() ? " over a bar" : ""));
        m.add(item("track fader  (the whole track, after its amp)", () -> newCurve(tr, at, Curve.FADER)));
        m.add(item("volume  (the notes' level, into its amp)", () -> newCurve(tr, at, Curve.VOLUME)));
        m.add(item("cutoff", () -> newCurve(tr, at, "cutoff")));
        m.add(item("pitch", () -> newCurve(tr, at, "pitch")));
        m.add(item("pan", () -> newCurve(tr, at, "pan")));
        return m;   // any other param: the shapes panel's `moves`
    }
    void curveMenu(Curve.Lane l, int tr, int x, int y) { pop(curveMenuOf(l, tr, x), this, x, y); }
    JPopupMenu curveMenuOf(Curve.Lane l, int tr, int x) {
        JPopupMenu m = new JPopupMenu();
        double at = tOf(x);
        if (l != null) {
            String n = laneSel().size() + selection().size() > 1 ? "all picked" : "it";
            m.add(item("edit its shape  (Y)", () -> showShapes(true)));
            if (isTrim(l)) m.add(item("set its level…  (" + String.format(Locale.ROOT, "%+.1f dB", l.trimDb()) + ")", () -> numberDialog("Trim", "dB, after the track's compressor and amp:", fmtNum(Math.rint(l.trimDb() * 10) / 10), v -> {
                int i = lanes.indexOf(l);
                if (i < 0) return;
                pushUndo(""); setLane(i, Curve.Lane.trim(l.track, l.start, l.dur, Math.max(-60, Math.min(12, v))).linked(l.group)); markEdit();
            })));
            m.addSeparator();
            m.add(item("copy " + n + "  (ctrl+C)", () -> copySel(false)));
            m.add(item("cut " + n + "  (ctrl+X)", () -> copySel(true)));
            m.add(item("repeat " + n + " after itself  (D)", this::repeatSel));
            if (sel == null) m.add(item("split " + n + " at the playhead  (X)", this::splitSel));
            m.add(item("delete " + n + "  (DEL)", this::deleteGroup));
            m.addSeparator();
            if (l.track >= 0) {
                List<Curve.Lane> links = linked(l);
                JMenu on = new SubMenu(links.size() > 1 ? "on " + links.size() + " tracks, linked" : "also on track");
                for (int t = 0; t < nTracks; t++) {
                    final int tt = t;
                    if (t != l.track) on.add(item((links.stream().anyMatch(k -> k.track == tt) ? "✓ " : "   ") + (t + 1) + (trackName[t] != null ? "  " + trackName[t] : ""), () -> { if (lanes.contains(l)) linkTrack(l, tt); }));
                }
                m.add(on);
            }
            if (laneSel().stream().anyMatch(k -> k.group > 0)) m.add(item("unlink " + n, this::unlinkSel));
            if (!isTrim(l)) m.add(shapeMenu(l));
            m.addSeparator();
        } else {
            m.add(newCurveMenu(tr, at));
            if (!clipEmpty()) m.add(item("paste here  (ctrl+V pastes at the playhead)", () -> paste(at)));
            m.addSeparator();
        }
        int al = alike().size();
        if (al > 0) m.add(item("link the curves drawn alike on several tracks, whole song  (" + al + ")", this::linkAlike));
        m.add(item(openStrip == tr ? "close the strip  (shift+Y)" : "open the strip  (shift+Y)", () -> toggleStrip(tr)));
        return m;
    }
    String laneTip(Curve.Lane l) {
        Curve u = l.curve;
        String how = isTrim(l) ? String.format(Locale.ROOT, "%+.1f dB", l.trimDb()) : String.format(Locale.ROOT, "depth %+.3f", u.depth) + (u.loop ? ", looping" : "");
        return "<html><b>" + ShapePanel.targetName(u) + "</b> " + how + "<br>" + spanName(laneAnchor(l), l.end()) + "<br>" + (u.isFader() ? "the whole track, after its amp" : "the notes under it")
             + (l.shape != null ? "<br>shape " + l.shape + ", " + curves((int) shapeUses(l.shape)) : "") + (l.group > 0 ? "<br>linked: track" + linked(l).stream().sorted(Comparator.comparingInt(k -> k.track)).map(k -> " " + (k.track + 1) + (trackName[k.track] != null ? " " + trackName[k.track] : "")).collect(java.util.stream.Collectors.joining(",")) + "<br>alt-click: this track's alone" : "") + "</html>";
    }
    static final Color FADC = new Color(90, 200, 160), BOOSTC = new Color(240, 170, 70), PARC = new Color(255, 120, 220);
    void paintCurves(Graphics2D g, int w) {
        Set<Curve.Lane> ls = laneSel();
        List<Curve.Lane> byLen = lanes.stream().sorted(Comparator.comparingDouble((Curve.Lane l) -> -l.dur)).toList();   // the short ones over the long ones
        for (int tr = trackScroll; tr < trackScroll + visTracks(); tr++) {
            if (!stripOn(tr)) continue;
            int y = stripY(tr);
            g.setColor(new Color(9, 11, 13)); g.fillRect(tlX(), y - 1, w - 12 - tlX(), stripBottom(tr) - y + 1);
            g.setColor(new Color(42, 46, 50)); g.fillRect(tlX(), y - 1, w - 12 - tlX(), 1);
            for (Curve.Lane l : byLen) if (l.track < 0 || l.track == tr) paintCurve(g, l, tr, w, ls.contains(l));
        }
        g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
    }
    void paintCurve(Graphics2D g, Curve.Lane l, int tr, int w, boolean picked) {
        Rectangle r = laneRect(l, tr);
        int xa = Math.max(tlX(), r.x), xb = Math.min(w - 12, r.x + r.width);
        if (xb <= xa) return;
        Curve u = l.curve;
        boolean gain = u.isFader() || u.isVolume(), open = tr == openStrip;
        double top = 1;   // a gain's block is full at the loudest it gets, unity or more
        if (gain) for (double yv : u.y) top = Math.max(top, 1 + u.depth * yv);
        Color c = !u.isFader() ? PARC : top > 1.001 ? BOOSTC : FADC;
        g.setColor(new Color(c.getRed() / 7, c.getGreen() / 7, c.getBlue() / 7)); g.fillRect(xa, r.y, xb - xa, r.height);
        int alpha = picked ? 235 : heard(tr) ? 150 : 60;
        g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), alpha));
        double sg = Math.signum(u.depth);
        int px = -1, py = 0;
        for (int x = xa; x < xb; x++) {
            double rel = Math.max(0, tOfRaw(x) - l.start), v = u.at(u.phase(rel / (u.len > 0 ? u.len : l.dur)));
            if (gain) { int h = (int) Math.round(Math.max(0, 1 + u.depth * v) / top * r.height); g.fillRect(x, r.y + r.height - h, 1, h); }
            else { int h = (int) Math.round(v * sg * (r.height / 2.0)), m = r.y + r.height / 2; g.fillRect(x, h >= 0 ? m - h : m, 1, Math.max(1, Math.abs(h))); }
        }
        g.setColor(picked ? Color.WHITE : new Color(c.getRed(), c.getGreen(), c.getBlue(), 200));
        if (picked || open) g.drawRect(xa, r.y, xb - xa - 1, r.height - 1); else { g.fillRect(xa, r.y, 1, r.height); g.fillRect(xb - 1, r.y, 1, r.height); }
        String tag = isTrim(l) ? String.format(Locale.ROOT, "%+.1f dB", l.trimDb()) : l.shape != null ? l.shape : open ? ShapePanel.targetName(u) : null;
        if (l.group > 0) { int k = (int) lanes.stream().filter(m -> m.group == l.group).count(); tag = (tag == null ? "" : tag + " ") + "×" + k; }
        if (tag != null && r.height >= 9) {
            g.setFont(new Font(Font.MONOSPACED, Font.BOLD, r.height >= 13 ? 10 : 9));
            int tw = g.getFontMetrics().stringWidth(tag) + 6, th = Math.min(r.height - 1, 11);
            // a bare count never covers a short curve's shape
            if (xb - xa > (tag.startsWith("×") ? 3 * tw : tw + 6)) { g.setColor(new Color(10, 10, 10, 220)); g.fillRect(xa + 1, r.y + 1, tw, th - 1); g.setColor(c); g.drawString(tag, xa + 4, r.y + th - 2); }
        }
        if (!picked) return;   // a picked one is also drawn over its track's notes, at full height: a gain's middle is unity
        g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 230));
        int ly = laneY(tr), lh = trackH() - stripH();
        for (int x = xa; x < xb; x += 2) {
            double rel = Math.max(0, tOfRaw(x) - l.start), v = u.at(u.phase(rel / (u.len > 0 ? u.len : l.dur)));
            if (gain) v = Math.max(-1, Math.min(1, u.depth * v));
            int yy = ly + lh / 2 - (int) Math.round(v * (lh / 2 - 4));
            if (px >= 0) g.drawLine(px, py, x, yy);
            px = x; py = yy;
        }
    }

    // ---- the piano roll
    /** ctrl+P opens one track as a piano roll in place of the tracks: pitch runs up (rows a semitone apart, keys and
     *  note names in the gutter, the chosen key's scale shaded), time runs across on the timeline's own ruler, grid,
     *  zoom and loop. Click on an empty row: a note of the roll's instrument there (drag right to set its length);
     *  drag a note to move it in time and pitch, either end to resize (the ends are generous, a near miss still takes
     *  the note, and the whole selection resizes with it); right-click a note deletes it; shift-click and shift-drag
     *  select; up / down transpose (shift: an octave); wheel scrolls the pitches, shift+wheel the time, ctrl+shift+wheel
     *  or alt+wheel sets the row height. The cursor shows what a press would do, and a dashed ghost what a click
     *  would place; with double-click placing (the view menu) a single click on empty space only deselects (a drag boxes).
     *  ` (or the view menu) lets the roll run down over the parameter panel. Folded to the key (key or view menu) only
     *  the key's rows show, plus any row that holds a note, and moves go by rows. The chord menu makes a click place a
     *  chord and stacks intervals on the selection.
     *  Notes sound as they are placed or grabbed (audition). Recording-based notes sit where their analysis hears them.
     *  The scale is the project's `scale <tonic 0-11> <name>` line, chosen from the bar above the roll. */
    int rollTrack = -1;
    double rollTop = 30;                  // the pitch of the top row (semitones from A2)
    int rowH = 14;                        // a row's height in pixels (ROW_MIN..ROW_MAX): ctrl+shift+wheel, alt+wheel or the bar; lab.cfg roll_row_h
    static final int ROW_MIN = 7, ROW_MAX = 30;
    boolean rollDbl;                      // notes are placed by a double-click (a single click on empty space deselects / boxes); lab.cfg roll_place
    boolean rollTall = true;              // the roll takes the parameter panel's space too (` or the view menu); lab.cfg roll_tall
    boolean rollFold;                     // only the key's rows are shown (and any others that hold notes); lab.cfg roll_fold
    Set<Integer> foldUsed = Set.of();     // while folded: the pitches this track's notes sit on (their rows stay)
    int chordIdx = 0;                     // what a click places: one note (0) or a chord built up from it
    static final String[] CHORD_NAMES = {"off", "triad", "7th", "sus2", "sus4", "major", "minor", "dim", "maj7", "min7", "dom7", "5th", "octave"};
    static final int CHORD_KEYED = 4;     // 1..4 count steps of the key (so they follow it up the scale); the rest are semitones
    static final int[][] CHORD_STEPS = {{0}, {0, 2, 4}, {0, 2, 4, 6}, {0, 1, 4}, {0, 3, 4}, {0, 4, 7}, {0, 3, 7}, {0, 3, 6}, {0, 4, 7, 11}, {0, 3, 7, 10}, {0, 4, 7, 10}, {0, 7}, {0, 12}};
    static final int[][] CHORD_KEYLESS = {{0, 4, 7}, {0, 4, 7, 11}, {0, 2, 7}, {0, 5, 7}};   // what 1..4 mean without a seven-note key
    int hoverX = -1, hoverY = -1;         // the pointer over the roll (-1: elsewhere): its row lights up, and a ghost shows what a click would place
    Clip hoverNote;                       // the note a press there would take
    int rollZone;                         // ...and by what: 0 its body (move), 1 its end, -1 its start; set by rollHit
    static final String[] SCALE_NAMES = {"off", "major", "minor", "dorian", "phrygian", "harmonic_minor", "penta_major", "penta_minor", "blues"};
    static final int[][] SCALES = {{}, {0, 2, 4, 5, 7, 9, 11}, {0, 2, 3, 5, 7, 8, 10}, {0, 2, 3, 5, 7, 9, 10}, {0, 1, 3, 5, 7, 8, 10},
            {0, 2, 3, 5, 7, 8, 11}, {0, 2, 4, 7, 9}, {0, 3, 5, 7, 10}, {0, 3, 5, 6, 7, 10}};
    int scaleIdx = 0, scaleTonic = 9;     // 9 = A (pitch classes from C)
    HashMap<Clip, double[]> rollFrom = null;   // a roll drag: each grabbed note's start, pitch and length at the press
    int rollGrabY;
    Clip rollLead;
    static final int DR_RMOVE = 21, DR_RSIZE = 22, DR_RBOX = 23, DR_RSIZEL = 24;

    boolean inRoll() { return rollTrack >= 0 && !benchOn; }
    /** Where a clip's pitch param 0 sounds, in semitones from A2: 0 for synths; for a recording, from its analysis. */
    double pitchOffset(Clip c) {
        if (!(c.type == SAMPLE || c.type == CHOIR || c.type == PARTIALS) || c.file == null) return 0;
        double hz = clipHz(c);   // starts the (cached) analysis the first time
        return hz > 0 ? 12 * Math.log(hz / 110) / Math.log(2) - c.p[P_PITCH] : 0;
    }
    double rollPitch(Clip c) { return c.p[P_PITCH] + pitchOffset(c); }
    int rowY(double pitch) {
        if (!folded()) return tracksY() + (int) Math.round((rollTop - pitch) * rowH);
        int p = (int) Math.round(pitch), top = (int) rollTop, k = 0;
        if (p <= top) { for (int q = top; q > p; q--) if (rowShown(q)) k++; }
        else for (int q = top + 1; q <= p; q++) if (rowShown(q)) k--;
        return tracksY() + k * rowH;
    }
    double pitchAt(int y) {
        int k = Math.floorDiv(y - tracksY(), rowH);
        if (!folded()) return rollTop - k;
        int f = (int) rollTop;
        while (!rowShown(f)) f--;
        return stepRows(f, -k);
    }
    int rollH() { return tracksH(); }
    boolean rollTallOn() { return inRoll() && rollTall && !jamOn; }
    // ---- folding: with a key chosen, the roll can show only its rows, so a scale is adjacent rows and a triad every other one
    boolean folded() { return rollFold && scaleIdx != 0; }
    boolean rowShown(int p) { return !folded() || inScale(p) || foldUsed.contains(p); }
    /** The pitch `n` shown rows above `p` (below for n < 0). */
    int stepRows(int p, int n) {
        if (!folded()) return p + n;
        int d = n > 0 ? 1 : -1;
        while (n != 0) { p += d; if (rowShown(p)) n -= d; }
        return p;
    }
    /** The pitch `n` notes of the key above `p` (any semitone without a key). */
    int scaleStep(int p, int n) {
        int d = n > 0 ? 1 : -1;
        while (n != 0) { p += d; if (inScale(p)) n -= d; }
        return p;
    }
    boolean diatonic() { return scaleIdx != 0 && SCALES[scaleIdx].length == 7; }
    void foldRows() {
        if (!folded()) { foldUsed = Set.of(); return; }
        HashSet<Integer> u = new HashSet<>();
        for (Clip c : rollNotes()) u.add((int) Math.round(rollPitch(c)));
        foldUsed = u;
    }
    /** Scrolls so this pitch sits mid-roll. */
    void rollCentre(double pitch) {
        foldRows();
        int p = (int) Math.round(pitch);
        while (!rowShown(p)) p--;
        rollTop = Math.max(-30, Math.min(84, stepRows(p, rollH() / (2 * rowH))));
    }
    /** A change to how the rows are laid out (fold, key, tall), keeping what was mid-roll there. */
    void rollView(Runnable change) {
        if (!inRoll()) { change.run(); return; }
        double p = pitchAt(tracksY() + rollH() / 2);
        change.run();
        rollCentre(p);
    }
    /** The pitches a click on `root` places: the root alone, or the chosen chord (in the key for the first four). */
    int[] chordPitches(int root) {
        int[] st = CHORD_STEPS[chordIdx], out = new int[st.length];
        boolean keyed = chordIdx >= 1 && chordIdx <= CHORD_KEYED;
        if (keyed && !diatonic()) { st = CHORD_KEYLESS[chordIdx - 1]; keyed = false; }
        for (int i = 0; i < st.length; i++) out[i] = keyed ? scaleStep(root, st[i]) : root + st[i];
        return out;
    }
    static String midiName(double pitch) {   // semitones from A2 (MIDI 45)
        int m = (int) Math.round(pitch) + 45;
        return NOTE_NAMES[Math.floorMod(m, 12)] + (Math.floorDiv(m, 12) - 1);
    }
    boolean inScale(double pitch) {
        if (scaleIdx == 0) return true;
        int pc = Math.floorMod((int) Math.round(pitch) + 9 - scaleTonic, 12);   // A2 is pitch class 9
        for (int k : SCALES[scaleIdx]) if (k == pc) return true;
        return false;
    }
    /** The notes the roll shows: the track's, a layered hit by its head's note alone (its layers ride along). */
    List<Clip> rollNotes() {
        ArrayList<Clip> out = new ArrayList<>();
        HashSet<String> heads = new HashSet<>();
        synchronized (lock) {
            for (Clip c : clips) if (c.track == rollTrack && instOf(c) != null && LAYER_HEADS.contains(c.name)) heads.add(c.name + "@" + Math.round(c.start * 1e4));
            for (Clip c : clips) {
                if (c.track != rollTrack) continue;
                String h = instOf(c) != null && !drummy(c.name) ? drumHead(c.name) : null;
                if (h != null && !h.equals(c.name) && heads.contains(h + "@" + Math.round(c.start * 1e4))) continue;
                out.add(c);
            }
        }
        return out;
    }
    /** What a click on an empty row places: the current instrument, else the instrument (or the selected clip) on this track. */
    Clip rollTemplate() {
        Clip t = rollTemplate0();
        String h = t != null && insts.get(t.name) == t ? drumHead(t.name) : null;
        return h != null && !h.equals(t.name) && insts.get(h) != null ? insts.get(h) : t;
    }
    Clip rollTemplate0() {
        Clip si = sel != null && sel.track == rollTrack ? instOf(sel) : null;
        if (si != null) return si;                                   // the note in hand
        HashMap<Clip, Integer> on = new HashMap<>();
        for (Clip c : rollNotes()) { Clip in = instOf(c); if (in != null) on.merge(in, 1, Integer::sum); }
        Clip cur = curInst != null ? insts.get(curInst) : null;
        if (cur != null && (on.isEmpty() || on.containsKey(cur))) return cur;   // the current instrument, if it lives here
        if (!on.isEmpty()) return Collections.max(on.entrySet(), Map.Entry.comparingByValue()).getKey();   // the track's own
        if (cur != null) return cur;
        return sel != null && sel.track == rollTrack ? sel : null;
    }
    void toggleRoll() {
        if (benchOn) { toast("the piano roll is a timeline view — H switches back"); return; }
        if (inRoll()) { rollTrack = -1; rollHover(-1, -1); toast("timeline"); return; }
        stepsOn = false;
        rollTrack = sel != null ? sel.track : selTrack;
        List<Clip> ns = rollNotes();
        if (!ns.isEmpty()) {   // centre the notes
            double lo = Double.MAX_VALUE, hi = -Double.MAX_VALUE;
            for (Clip c : ns) { double p = rollPitch(c); lo = Math.min(lo, p); hi = Math.max(hi, p); }
            rollCentre((lo + hi) / 2);
        } else { Clip t = rollTemplate(); rollCentre(t != null ? t.p[P_PITCH] + pitchOffset(t) : 12); }
        Clip t = rollTemplate();
        toast("piano roll: track " + (rollTrack + 1) + (t != null ? " · click a row to place " + t.name : " · ctrl+I: pick an instrument to place") + " · ctrl+P / ESC leaves");
    }

    void rollPress(MouseEvent e, int mx, int my) {
        if (mx < tlX()) {   // the keyboard: hear the roll's instrument at that pitch
            Clip t = rollTemplate();
            if (t != null) { Clip a = twin(t); a.p[P_PITCH] = pitchAt(my) - pitchOffset(t); a.dur = t.dur > 0 ? Math.min(t.dur, 1.5) : 0.6; audition(a); }
            return;
        }
        foldRows();
        Clip hit = rollHit(mx, my);
        int zone = rollZone;
        if (hit != null) {
            List<Clip> whole = hitOf(hit);   // a layered note: its layers with it
            if (SwingUtilities.isRightMouseButton(e)) {
                pushUndo("");
                synchronized (lock) { clips.removeAll(whole); }
                multi.removeAll(whole);
                if (sel != null && whole.contains(sel)) sel = null;
                markEdit();
                return;
            }
            if (e.isShiftDown()) { toggleHit(whole, hit); return; }
            if (!(selection().size() > 1 && selection().contains(hit))) { multi.clear(); if (whole.size() > 1) multi.addAll(whole); }
            sel = hit;
            if (instOf(hit) != null) { curInst = hit.name; lastPitch.put(hit.name, hit.p[P_PITCH]); }
            audition(hit);
            pendingSnap = snapshot();
            rollLead = hit;
            rollFrom = new HashMap<>();
            for (Clip c : selection()) rollFrom.put(c, new double[]{c.start, c.p[P_PITCH], c.dur});
            if (zone != 0) { dragMode = zone > 0 ? DR_RSIZE : DR_RSIZEL; return; }
            dragMode = DR_RMOVE; grabOff = tOfRaw(mx) - hit.start; rollGrabY = my;
            return;
        }
        if (SwingUtilities.isRightMouseButton(e)) return;
        if (e.isShiftDown() || (rollDbl && e.getClickCount() < 2)) {   // a box; without shift it starts from nothing selected
            if (!e.isShiftDown()) clearSelection();
            dragMode = DR_RBOX; boxX0 = boxX1 = mx; boxY0 = boxY1 = my; boxAdd = true; return;
        }
        Clip t = rollTemplate();
        if (t == null) { toast("nothing to place: ctrl+I picks an instrument (or select a clip on this track)"); return; }
        pushUndo("");
        PSpec ps = spec(t.type, P_PITCH);
        double off = pitchOffset(t), at = rollCellT(mx), len = rollNewLen(t);
        ArrayList<Clip> made = new ArrayList<>();
        for (int cp : chordPitches((int) pitchAt(my))) {
            if (!made.isEmpty() && (cp - off < ps.min() || cp - off > ps.max())) continue;   // a chord note past the instrument's range
            Clip c = twin(t);
            c.seed = uiRng.nextLong(); c.track = rollTrack; c.start = at; c.dur = len;
            c.p[P_PITCH] = Math.max(ps.min(), Math.min(ps.max(), cp - off));
            made.add(c);
            made.addAll(layersFor(c));   // a layered instrument: every layer, at its interval
        }
        Clip c = made.get(0);
        synchronized (lock) { clips.addAll(made); }
        multi.clear(); sel = c;
        if (made.size() > 1) multi.addAll(made);
        if (instOf(c) != null) lastPitch.put(c.name, c.p[P_PITCH]);
        markEdit();
        if (made.size() > 1) auditionHit(made); else audition(c);
        rollLead = c; rollFrom = new HashMap<>();
        for (Clip m : made) rollFrom.put(m, new double[]{m.start, m.p[P_PITCH], m.dur});
        dragMode = DR_RSIZE; pendingSnap = null;   // a drag right sets its length
    }
    /** Copies of the selected notes `n` steps of the key above them (keyed), or `n` semitones; the copies join the
     *  selection, so a third and then another third makes triads. */
    void stackSel(boolean keyed, int n) {
        List<Clip> src = selection().stream().filter(c -> c.track == rollTrack).toList();
        if (!inRoll() || src.isEmpty()) { toast("select the notes to stack on first"); return; }
        ArrayList<Clip> made = new ArrayList<>();
        List<Clip> all = rollNotes();
        for (Clip c : src) {
            double off = pitchOffset(c);
            int from = (int) Math.round(c.p[P_PITCH] + off);
            double np = (keyed ? scaleStep(from, n) : from + n) - off;
            PSpec ps = spec(c.type, P_PITCH);
            if (np < ps.min() || np > ps.max()) continue;
            if (all.stream().anyMatch(o -> o.name.equals(c.name) && Math.abs(o.start - c.start) < 1e-6 && Math.abs(o.p[P_PITCH] - np) < 0.01)) continue;   // already there
            Clip m = twin(c);
            m.seed = uiRng.nextLong(); m.p[P_PITCH] = np;
            made.add(m);
        }
        if (made.isEmpty()) { toast("nothing to add: those notes are already there (or out of the instrument's range)"); return; }
        pushUndo("stack");
        synchronized (lock) { clips.addAll(made); }
        adoptSel(); multi.addAll(made);
        markEdit();
        auditionHit(made);
        toast(made.size() + (made.size() == 1 ? " note" : " notes") + " stacked");
    }
    /** Up / down while folded: the selection moves by rows, so it stays in the key. */
    void rollStepSel(int n) {
        if (sel == null) { toast("select a clip first"); return; }
        foldRows();
        List<Clip> g = selection();
        pushUndo("transpose");
        for (Clip c : g) {
            PSpec ps = spec(c.type, P_PITCH);
            double off = pitchOffset(c);
            c.p[P_PITCH] = Math.max(ps.min(), Math.min(ps.max(), stepRows((int) Math.round(c.p[P_PITCH] + off), n) - off));
        }
        if (instOf(sel) != null) lastPitch.put(sel.name, sel.p[P_PITCH]);
        markEdit();
        if (g.size() == 1) audition(sel);
    }
    /** Where a note placed at this x starts: the start of its grid cell. */
    double rollCellT(int mx) {
        double at = tOf(mx), g = snapOn && hasTempo() && gridIdx != 0 ? gridS(gridIdx) : snapOn && !hasTempo() ? 0.05 : 0;
        return g > 0 ? Math.floor(at / g + 1e-6) * g : at;
    }
    /** A new note's length: the last one given to this instrument, else its own, else a beat. */
    double rollNewLen(Clip t) {
        Double ll = lastNoteLen.get(t.name);
        return ll != null ? ll : t.dur > 0 ? t.dur : hasTempo() ? beatS() : 0.5;
    }
    /** The note a press at (mx, my) takes, and by what (rollZone). The ends are generous: a quarter of the note (3 to 8 px)
     *  inside, and a near miss of up to 4 px off either end in its row still takes it rather than placing another. A
     *  note under 16 px wide has no start handle: its body moves it. */
    Clip rollHit(int mx, int my) {
        rollZone = 0;
        Clip hit = null;
        List<Clip> ns = rollNotes();
        for (Clip c : ns) { Rectangle r = rollRect(c); if (mx >= r.x && mx < r.x + r.width && my >= r.y && my < r.y + rowH) hit = c; }   // the last drawn is on top
        if (hit != null) {
            Rectangle r = rollRect(hit);
            int edge = Math.max(3, Math.min(8, r.width / 4));
            if (mx >= r.x + r.width - edge) rollZone = 1;
            else if (r.width >= 16 && mx < r.x + edge) rollZone = -1;
            return hit;
        }
        int best = 5;
        for (Clip c : ns) {
            Rectangle r = rollRect(c);
            if (my < r.y || my >= r.y + rowH) continue;
            int d = mx < r.x ? r.x - mx : mx - (r.x + r.width - 1);
            if (d < best) { best = d; hit = c; rollZone = mx >= r.x ? 1 : r.width >= 16 ? -1 : 0; }
        }
        return hit;
    }
    /** The pointer moved (no button down): the cursor says what a press would do, the row under it lights up. */
    void rollHover(int mx, int my) {
        boolean in = inRoll() && my >= tracksY() && my < tracksY() + rollH() && mx >= 0;
        if (in) foldRows();
        Clip h = in && mx >= tlX() ? rollHit(mx, my) : null;
        int cur = h == null ? Cursor.DEFAULT_CURSOR : rollZone > 0 ? Cursor.E_RESIZE_CURSOR : rollZone < 0 ? Cursor.W_RESIZE_CURSOR : Cursor.MOVE_CURSOR;
        if (getCursor().getType() != cur) setCursor(Cursor.getPredefinedCursor(cur));
        int hx = in ? mx : -1, hy = in ? my : -1;
        if (hx != hoverX || hy != hoverY || h != hoverNote) { hoverX = hx; hoverY = hy; hoverNote = h; repaint(); }
    }
    /** The row height, keeping the pitch at `anchorY` where it is. */
    void setRowH(int h, int anchorY) {
        h = Math.max(ROW_MIN, Math.min(ROW_MAX, h));
        if (h == rowH) return;
        int p = (int) pitchAt(anchorY);
        rowH = h;
        rollTop = Math.max(-30, Math.min(84, stepRows(p, Math.floorDiv(anchorY - tracksY(), rowH))));
        saveCfg();
    }
    void rollDrag(MouseEvent e, int mx, int my) {
        switch (dragMode) {
            case DR_RMOVE -> {
                if (rollFrom == null || sel == null) return;
                commitPending();
                double[] l = rollFrom.get(rollLead);
                if (l == null) return;
                double dt = snap(tOfRaw(mx) - grabOff, e) - l[0];
                int dp = (int) Math.round((rollGrabY - my) / (double) rowH);
                boolean moved = false;
                for (var en : rollFrom.entrySet()) {
                    Clip c = en.getKey();
                    PSpec ps = spec(c.type, P_PITCH);
                    double off = folded() ? pitchOffset(c) : 0;   // folded: by rows, so every note stays in the key
                    double np = Math.max(ps.min(), Math.min(ps.max(), folded() ? stepRows((int) Math.round(en.getValue()[1] + off), dp) - off : en.getValue()[1] + dp));
                    if (np != c.p[P_PITCH] && c == rollLead) moved = true;
                    c.start = en.getValue()[0] + dt; c.p[P_PITCH] = np;
                }
                if (moved) audition(rollLead);
                if (instOf(rollLead) != null) lastPitch.put(rollLead.name, rollLead.p[P_PITCH]);
                markEdit();
            }
            case DR_RSIZE, DR_RSIZEL -> {   // the grabbed note's end (or start) follows the pointer; the rest of the selection changes by as much
                double[] l = rollFrom != null ? rollFrom.get(rollLead) : null;
                if (l == null) return;
                commitPending();
                double cell = hasTempo() ? (gridIdx != 0 ? gridS(gridIdx) : beatS() / 4) : 0.05, min = Math.min(cell, 0.05);
                if (dragMode == DR_RSIZE) {
                    double d = Math.max(min, snap(tOfRaw(mx), e) - l[0]) - l[2];
                    for (var en : rollFrom.entrySet()) {
                        double nd = Math.max(min, en.getValue()[2] + d);
                        en.getKey().dur = strike(en.getKey()) ? layerLen(instOf(en.getKey()), Math.max(min, l[2] + d)) : nd;
                    }
                } else {
                    double d = Math.min(l[2] - min, snap(tOfRaw(mx), e) - l[0]);   // the end stays put
                    for (var en : rollFrom.entrySet()) {
                        double[] v = en.getValue();
                        double dd = Math.max(-v[0], Math.min(v[2] - min, d));
                        en.getKey().start = v[0] + dd;
                        en.getKey().dur = strike(en.getKey()) ? layerLen(instOf(en.getKey()), l[2] - d) : v[2] - dd;
                    }
                }
                if (instOf(rollLead) != null) lastNoteLen.put(rollLead.name, rollLead.dur);
                markEdit();
            }
            case DR_RBOX -> { boxX1 = mx; boxY1 = my; }
        }
    }
    void rollRelease() {
        if (dragMode == DR_RBOX) {
            int xa = Math.min(boxX0, boxX1), xb = Math.max(boxX0, boxX1), ya = Math.min(boxY0, boxY1), yb = Math.max(boxY0, boxY1);
            adoptSel();
            Rectangle box = new Rectangle(xa, ya, Math.max(1, xb - xa), Math.max(1, yb - ya));
            for (Clip c : rollNotes()) if (rollRect(c).intersects(box)) { multi.addAll(hitOf(c)); if (sel == null) sel = c; }
            if (!selection().isEmpty()) toast(selection().size() + " selected");
        }
        rollFrom = null;
    }
    Rectangle rollRect(Clip c) {
        int x = xOf(c.start), x2 = xOf(c.end());
        return new Rectangle(x, rowY(rollPitch(c)), Math.max(4, x2 - x), rowH - 1);
    }
    void paintRoll(Graphics2D g, int w) {
        int y0 = tracksY(), h = rollH();
        Shape c0 = g.getClip();
        g.clipRect(0, y0, w - 12, h);
        int fs = Math.max(9, Math.min(11, rowH - 3)), base = (rowH + fs - 2) / 2;   // the label font, and its baseline within a row
        Font small = new Font(Font.MONOSPACED, Font.PLAIN, fs);
        double hoverP = hoverY >= 0 ? pitchAt(hoverY) : Double.NaN;
        if (dragMode != DR_RMOVE) foldRows();   // a note dragged off an odd row keeps that row until it is let go
        boolean fold = folded();
        for (int k = 0, p = (int) pitchAt(y0); k * rowH < h + rowH; k++, p = stepRows(p, -1)) {   // the rows and the keyboard
            int y = y0 + k * rowH, pc = Math.floorMod(p + 9, 12);
            boolean black = pc == 1 || pc == 3 || pc == 6 || pc == 8 || pc == 10, tonic = scaleIdx != 0 && pc == scaleTonic, hov = p == hoverP;
            g.setColor(tonic ? new Color(40, 34, 22) : fold ? (!inScale(p) ? new Color(30, 15, 15) : black ? new Color(14, 14, 16) : new Color(22, 22, 26))   // folded: every row is in the key but a note's odd one
                     : scaleIdx != 0 && inScale(p) ? new Color(26, 26, 30) : black ? new Color(12, 12, 12) : new Color(19, 19, 19));
            g.fillRect(tlX(), y, w - 12 - tlX(), rowH);
            if (hov) { g.setColor(new Color(255, 255, 255, 16)); g.fillRect(tlX(), y, w - 12 - tlX(), rowH); }
            else if (rowH >= 11) { g.setColor(new Color(255, 255, 255, 7)); g.drawLine(tlX(), y + rowH - 1, w - 12, y + rowH - 1); }
            g.setColor(hov ? new Color(90, 255, 190) : black ? new Color(30, 30, 30) : new Color(200, 200, 200));
            g.fillRect(4, y, tlX() - 8, rowH - 1);
            if (pc == 0 || tonic) { g.setColor(new Color(255, 255, 255, 30)); g.drawLine(tlX(), y + rowH - 1, w - 12, y + rowH - 1); }
            if (pc == 0 || tonic || hov || rowH >= 11) {   // every key is named once the rows are tall enough to read
                g.setFont(small);
                g.setColor(hov ? Color.BLACK : tonic ? new Color(150, 100, 20) : black ? new Color(120, 120, 120) : pc == 0 ? Color.DARK_GRAY : new Color(110, 110, 110));
                g.drawString(midiName(p), 6, y + base);
                g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
            }
        }
        paintGridLines(g, w);
        g.clipRect(tlX(), y0, w - 12 - tlX(), h);
        Set<Clip> selSet = new HashSet<>(selection());
        for (Clip c : rollNotes()) {
            Rectangle r = rollRect(c);
            if (r.x + r.width < tlX() || r.x > w - 12) continue;
            Color tc = TYPE_COLORS[c.type];
            boolean s = selSet.contains(c);
            g.setColor(new Color(tc.getRed(), tc.getGreen(), tc.getBlue(), s ? 230 : !heard(c.track) ? 60 : 170));
            g.fillRect(r.x, r.y, r.width, r.height);
            g.setColor(s ? Color.WHITE : tc.darker());
            g.drawRect(r.x, r.y, r.width, r.height);
            if (c == hoverNote && dragMode == DR_NONE && rollZone != 0 && r.width >= 8) {   // the end a press would take
                g.setColor(new Color(255, 255, 255, 200));
                g.fillRect(rollZone > 0 ? r.x + r.width - 2 : r.x, r.y, 3, r.height + 1);
            }
            if (r.width > 40) {
                g.setFont(small);
                g.setColor(Color.BLACK);
                g.drawString(midiName(rollPitch(c)), r.x + 3, r.y + base);
                g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
            }
        }
        Clip gt = dragMode == DR_NONE && !rollDbl && hoverNote == null && hoverX >= tlX() ? rollTemplate() : null;
        if (gt != null) {   // a ghost of what a click here would place
            double at = rollCellT(hoverX);
            int gx = xOf(at), gw = Math.max(4, xOf(at + rollNewLen(gt)) - gx);
            Color tc = TYPE_COLORS[gt.type];
            Stroke st0 = g.getStroke();
            for (int gp : chordPitches((int) pitchAt(hoverY))) {
                int gy = rowY(gp);
                g.setStroke(st0);
                g.setColor(new Color(tc.getRed(), tc.getGreen(), tc.getBlue(), 45)); g.fillRect(gx, gy, gw, rowH - 1);
                g.setStroke(new BasicStroke(1, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[]{3, 3}, 0));
                g.setColor(new Color(tc.getRed(), tc.getGreen(), tc.getBlue(), 190)); g.drawRect(gx, gy, gw, rowH - 1);
                if (chordIdx != 0 && gw > 30) { g.setFont(small); g.drawString(midiName(gp), gx + 3, gy + base); g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13)); }
            }
            g.setStroke(st0);
        }
        if (dragMode == DR_RBOX) {
            g.setColor(new Color(255, 255, 255, 140));
            g.drawRect(Math.min(boxX0, boxX1), Math.min(boxY0, boxY1), Math.abs(boxX1 - boxX0), Math.abs(boxY1 - boxY0));
        }
        g.setClip(c0);
    }
    /** The bar above the roll (in place of the palette): back to the timeline, the track, the key, the audition, the
     *  chord a click places (and stacking on the selection), the view (row height, fold to the key, tall roll, click
     *  or double-click). Each is as wide as its label, to stay clear of the buttons on the right. */
    String[] rollBarLabels() {
        Clip t = rollTemplate();
        String tr = "track " + (rollTrack + 1) + (trackName[rollTrack] != null ? " " + trackName[rollTrack] : "") + (t != null ? " · places " + t.name : " · nothing to place");
        if (tr.length() > 30) tr = tr.substring(0, 29) + "…";
        return new String[]{"◀ timeline", tr,
                "key: " + (scaleIdx == 0 ? "off" : NOTE_NAMES[scaleTonic] + " " + SCALE_NAMES[scaleIdx].replace('_', ' ')) + (folded() ? " · folded" : "") + " ▾",
                "hear: " + (auditionOn ? "on" : "off"), "chord: " + CHORD_NAMES[chordIdx] + " ▾", "view ▾"};
    }
    Rectangle[] rollBar() {
        String[] lb = rollBarLabels();
        Rectangle[] rs = new Rectangle[lb.length];
        int x = 12;
        for (int i = 0; i < lb.length; i++) { int bw = (int) Math.ceil(lb[i].length() * 7.3) + 16; rs[i] = new Rectangle(x, paletteY(), bw, 24); x += bw + 6; }
        return rs;
    }
    void paintRollBar(Graphics2D g) {
        String[] lb = rollBarLabels();
        Rectangle[] rs = rollBar();
        g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        for (int i = 0; i < rs.length; i++) {
            Rectangle r = rs[i];
            boolean lit = i == 4 && chordIdx != 0;
            g.setColor(lit ? new Color(30, 60, 50) : new Color(40, 40, 40)); g.fillRect(r.x, r.y, r.width, r.height);
            g.setColor(new Color(90, 255, 190, lit ? 255 : 150)); g.drawRect(r.x, r.y, r.width, r.height);
            g.setColor(Color.LIGHT_GRAY);
            g.drawString(lb[i], r.x + 8, r.y + 16);
        }
        g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
    }
    JMenuItem dimItem(String s) { JMenuItem it = new JMenuItem(s); it.setEnabled(false); return it; }
    void setRollTall(boolean on) { rollView(() -> rollTall = on); saveCfg(); }
    void setRollFold(boolean on) {
        if (on && scaleIdx == 0) { toast("fold needs a key: pick one from the key menu first"); return; }
        rollView(() -> rollFold = on); saveCfg();
        if (on) toast("folded to " + NOTE_NAMES[scaleTonic] + " " + SCALE_NAMES[scaleIdx].replace('_', ' ') + ": only its rows (and any that hold notes) · up / down move by rows");
    }
    boolean rollBarClick(int mx, int my) {
        Rectangle[] rs = rollBar();
        if (rs[0].contains(mx, my)) { toggleRoll(); return true; }
        if (rs[1].contains(mx, my)) { showInstrumentMenu(this, rs[1].x, rs[1].y + 26); return true; }
        if (rs[2].contains(mx, my)) {
            JPopupMenu m = new JPopupMenu();
            JMenu tn = new SubMenu("tonic: " + NOTE_NAMES[scaleTonic]);
            for (int k = 0; k < 12; k++) { int fk = k; tn.add(item(NOTE_NAMES[k], () -> rollView(() -> { scaleTonic = fk; if (scaleIdx == 0) scaleIdx = 2; markQuietEdit(); }))); }
            m.add(tn);
            for (int k = 0; k < SCALE_NAMES.length; k++) { int fk = k; m.add(item(SCALE_NAMES[k].replace('_', ' '), () -> rollView(() -> { scaleIdx = fk; markQuietEdit(); }))); }
            m.addSeparator();
            m.add(item((folded() ? "● " : "") + "fold to the key: show only its rows", () -> setRollFold(!rollFold)));
            pop(m, this, rs[2].x, rs[2].y + 26);
            return true;
        }
        if (rs[3].contains(mx, my)) { auditionOn = !auditionOn; return true; }
        if (rs[4].contains(mx, my)) {
            JPopupMenu m = new JPopupMenu();
            boolean dia = diatonic();
            m.add(dimItem("a click places…"));
            m.add(item((chordIdx == 0 ? "● " : "") + "one note", () -> chordIdx = 0));
            for (int k = 1; k < CHORD_NAMES.length; k++) {
                int fk = k;
                if (k == 1) m.add(dimItem(dia ? "in the key (the chord changes with the note it stands on)" : "no seven-note key chosen: these are the major-key shapes"));
                if (k == CHORD_KEYED + 1) m.add(dimItem("fixed shapes"));
                m.add(item((chordIdx == k ? "● " : "") + CHORD_NAMES[k], () -> chordIdx = fk));
            }
            m.addSeparator();
            JMenu st = new SubMenu("stack on the selected notes");
            if (dia) {
                st.add(item("a third above, in the key", () -> stackSel(true, 2)));
                st.add(item("a third below, in the key", () -> stackSel(true, -2)));
                st.add(item("a fifth above, in the key", () -> stackSel(true, 4)));
                st.add(item("a sixth above, in the key", () -> stackSel(true, 5)));
                st.addSeparator();
            }
            st.add(item("a minor third above  (+3)", () -> stackSel(false, 3)));
            st.add(item("a major third above  (+4)", () -> stackSel(false, 4)));
            st.add(item("a fifth above  (+7)", () -> stackSel(false, 7)));
            st.add(item("an octave above", () -> stackSel(false, 12)));
            st.add(item("an octave below", () -> stackSel(false, -12)));
            m.add(st);
            pop(m, this, rs[4].x, rs[4].y + 26);
            return true;
        }
        if (rs[5].contains(mx, my)) {
            JPopupMenu m = new JPopupMenu();
            int mid = tracksY() + rollH() / 2;
            m.add(item((rollTall ? "● " : "") + "tall roll: over the parameter panel  (`)", () -> setRollTall(!rollTall)));
            m.add(item((folded() ? "● " : "") + "fold to the key: show only its rows", () -> setRollFold(!rollFold)));
            m.addSeparator();
            for (int[] o : new int[][]{{9, 0}, {12, 1}, {14, 2}, {18, 3}, {24, 4}}) {
                String nm = new String[]{"compact", "small", "medium", "tall", "taller"}[o[1]];
                m.add(item((o[0] == rowH ? "● " : "") + "rows: " + nm + "  (" + o[0] + " px)", () -> setRowH(o[0], mid)));
            }
            m.add(dimItem("ctrl+shift+wheel or alt+wheel over the roll: any height"));
            m.addSeparator();
            m.add(item((!rollDbl ? "● " : "") + "a click on an empty row places", () -> { rollDbl = false; saveCfg(); }));
            m.add(item((rollDbl ? "● " : "") + "a double-click places (a click deselects, a drag boxes)", () -> { rollDbl = true; saveCfg(); }));
            pop(m, this, rs[5].x, rs[5].y + 26);
            return true;
        }
        return false;
    }


    // ---- jam mode (ctrl+J): the computer keyboard as an instrument, and loop recording
    /** ctrl+J turns the keyboard into an instrument. The bottom row Z X C V B N M , . / is ten PADS: each plays one
     *  instrument (or several layered, `snare+snare_body`) at its own pitch and length, like a drum machine's pads.
     *  The home row from A is a piano keyboard (A = C, W = C#, S = D ... K = the next C, on up to '), with the black
     *  keys on the row above, playing the KEYS instrument; a key sounds as long as it is held. shift plays a ghost
     *  note (quiet), - and = move the keys an octave, up / down change their instrument. Click a pad to hear it,
     *  right-click it (or click the keys box) to pick what it plays (a drum comes whole, with its layers; a drum of
     *  the bank joins the project), layer more on it, or fill the pads with the bank's drum kit. A pad's hit lands
     *  on one track, every layer of it. Pads start out holding the project's drum-like instruments (an instrument named another's name plus
     *  `_something`, snare_body, layers onto that one's pad); the `pads` and `jamkeys` lines keep the choice.
     *  R RECORDS: the loop region plays round (a 2-bar region is made at the playhead if there is none, and the
     *  metronome comes on) and every hit lands on the timeline, on its instrument's track (the one already holding most
     *  of its notes, else the first empty one), its start on the grid when Q has quantize on. A pass's notes join the
     *  timeline as the loop comes round, so they play back from the next pass while you add more (overdub); ctrl+Z
     *  takes back one pass at a time. R again, SPACE or ESC stops. A hit lands where you HEARD the loop when you
     *  pressed it: the audio thread measures the output queue each block and the key event's own time is carried from
     *  there. While jamming the queue is kept short (jam_latency_ms in lab.cfg, default 30; raise it if you get XRUNs),
     *  and jam_offset_ms moves recorded hits earlier for a sound card that adds its own delay.
     *  Linux repeats a held key as release + press pairs with the same time stamp; a release waits 25 ms for its twin
     *  before it counts, so a held key sustains. */
    static final int NPADS = 10;
    static final int[] PAD_KEYS = {KeyEvent.VK_Z, KeyEvent.VK_X, KeyEvent.VK_C, KeyEvent.VK_V, KeyEvent.VK_B, KeyEvent.VK_N, KeyEvent.VK_M,
                                   KeyEvent.VK_COMMA, KeyEvent.VK_PERIOD, KeyEvent.VK_SLASH};
    static final String PAD_CHARS = "ZXCVBNM,./";
    /** Musical typing, in semitones above the keys' C. */
    static final int[] PIANO_KEYS = {KeyEvent.VK_A, KeyEvent.VK_W, KeyEvent.VK_S, KeyEvent.VK_E, KeyEvent.VK_D, KeyEvent.VK_F, KeyEvent.VK_T,
                                     KeyEvent.VK_G, KeyEvent.VK_Y, KeyEvent.VK_H, KeyEvent.VK_U, KeyEvent.VK_J, KeyEvent.VK_K, KeyEvent.VK_O,
                                     KeyEvent.VK_L, KeyEvent.VK_P, KeyEvent.VK_SEMICOLON, KeyEvent.VK_QUOTE};
    /** A drum's name: one of these at the start of the name or of a word in it (open_hat, kick2, big_tom; not marimba); or a
     *  kit's splash, china or tick (brass_splash; a sound just called "tick" stays what it was). */
    static final java.util.regex.Pattern DRUMMY = java.util.regex.Pattern.compile(
            "(?i)(^|[_\\-\\s0-9])(kick|snare|hat|hihat|hh|clap|tom|rim|crash|ride|cym|shaker|perc|drum|cowbell|tamb|conga|bongo|clave|snap|808|909)|_(splash|china|tick)(_|$)");
    static boolean drummy(String name) { return DRUMMY.matcher(name).find(); }
    static final String[] PAD_ORDER = {"kick", "snare", "clap", "rim", "hat", "tom", "perc", "crash", "ride", "cym"};
    static final double GHOST = 0.45, ACCENT = 1.35;
    final String[] pads = new String[NPADS];   // what each pad plays: instrument names joined by '+'; null = nothing
    String jamKeys = null;                     // what the piano keys play (the same form)
    int jamC = 3;                              // the keys' C (key A), in semitones from A2: 3 = C3
    boolean jamOn = false, recQuant = true;
    volatile boolean recOn = false;
    int recCount = 0;
    int jamLatMs = 30, jamOffMs = 0;           // lab.cfg: jam_latency_ms, jam_offset_ms
    final long[] padFlash = new long[NPADS];
    long keysFlash = 0;
    final HashSet<Integer> keysDown = new HashSet<>();               // keys held now (a repeat's press is not a new hit)
    final HashMap<Integer, Long> relPending = new HashMap<>();       // releases waiting to see whether they were a repeat
    final HashMap<Integer, List<Clip>> heldLive = new HashMap<>();    // a held piano key: the clips it is sounding
    final HashMap<Integer, List<Clip>> heldRec = new HashMap<>();     // ... the notes it is recording
    final HashMap<Integer, Long> heldWhen = new HashMap<>();          // ... and when it went down (event time, ms)
    /** A hit for the audio thread: it starts the clip on the jam engine's clock; a held one sustains until released. */
    record JamHit(Clip c, boolean hold) {}
    final java.util.concurrent.ConcurrentLinkedQueue<JamHit> jamQ = new java.util.concurrent.ConcurrentLinkedQueue<>();
    final java.util.concurrent.ConcurrentLinkedQueue<Clip> jamRelQ = new java.util.concurrent.ConcurrentLinkedQueue<>();
    volatile double heardPos = 0;     // the timeline position leaving the speakers, as the audio thread last measured it
    volatile long heardAt = 0;        // ... and when (ms)
    volatile long passSeq = 0;        // loop wraps so far
    long undoPass = -1;               // the pass the last recording undo step was taken for
    /** A recorded note waiting for the loop to come round (guarded by `lock`); waits > 0 lets that many wraps go by. */
    static final class Pending { final Clip c; int waits; Pending(Clip c, int w) { this.c = c; waits = w; } }
    final ArrayList<Pending> pending = new ArrayList<>();

    List<Clip> specInsts(String spec) {
        ArrayList<Clip> out = new ArrayList<>();
        if (spec == null) return out;
        for (String n : spec.split("\\+")) { Clip in = insts.get(n); if (in != null) out.add(in); }
        return out;
    }
    static String specLabel(String spec) { return spec == null ? "—" : spec.replace("+", " + "); }
    static int padRank(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        for (int k = 0; k < PAD_ORDER.length; k++) if (n.contains(PAD_ORDER[k])) return k;
        return PAD_ORDER.length;
    }
    /** Empty pads take the project's drum-like instruments (kick, snare, hats ... first); one named another's name
     *  plus `_something` layers onto that one's pad. Does nothing when any pad is already set. */
    void autoPads() {
        for (String p : pads) if (p != null) return;
        padsFrom(insts.keySet());
    }
    /** The pads from the drums among `names` (instruments of the project), ranked kick, snare, hats ... */
    void padsFrom(Collection<String> names) {
        ArrayList<String> drums = new ArrayList<>();
        for (String n : names) if (drummy(n) && insts.containsKey(n)) drums.add(n);
        ArrayList<String> heads = new ArrayList<>();
        for (String n : drums) {
            boolean layer = false;
            for (String h : drums) if (!h.equals(n) && n.startsWith(h + "_")) { layer = true; break; }
            if (!layer) heads.add(n);
        }
        heads.sort(Comparator.comparingInt(SfxLab::padRank));   // stable: the project's order within a rank
        for (int i = 0; i < Math.min(NPADS, heads.size()); i++) {
            StringBuilder sb = new StringBuilder(heads.get(i));
            for (String n : drums) if (n.startsWith(heads.get(i) + "_")) sb.append('+').append(n);
            pads[i] = sb.toString();
        }
    }
    /** The keys play the current instrument if it isn't a drum, else the project's first that isn't. */
    void autoKeys() {
        if (jamKeys != null && !specInsts(jamKeys).isEmpty()) return;
        jamKeys = null;
        String cu = curInst != null && insts.containsKey(curInst) ? swapUnit(curInst) : null;
        if (cu != null && !drummy(cu)) jamKeys = String.join("+", unitNames(cu, insts.keySet()));
        else for (String n : insts.keySet()) if (!drummy(n) && n.equals(swapUnit(n))) { jamKeys = String.join("+", unitNames(n, insts.keySet())); break; }
        centerKeys();
    }
    /** The keys' C: the C at or just below the instrument's own pitch, so the home row plays in its register. */
    void centerKeys() {
        List<Clip> ls = specInsts(jamKeys);
        if (ls.isEmpty()) return;
        Clip in = ls.get(0);
        Double lp = lastPitch.get(in.name);
        double p = (lp != null ? lp : in.p[P_PITCH]) + pitchOffset(in);
        jamC = 3 + 12 * (int) Math.floor((p - 3) / 12.0);
    }
    /** The bank's drum instruments into the project (those it lacks), and the pads refilled from them: one kit's (the
     *  bank's `kit` lines name them), or with none named the first kit, or every drum when the bank declares no kits. */
    void kitFromBank() { kitFromBank(null); }
    void kitFromBank(String kit) {
        LinkedHashMap<String, Clip> bank = loadBank();
        LinkedHashMap<String, List<String>> kits = bankDrumsByKit(bank, bankKits());
        List<String> heads = kit != null && kits.containsKey(kit) ? kits.get(kit) : kits.isEmpty() ? List.of() : kits.values().iterator().next();
        String kn = kit != null ? kit : kits.isEmpty() ? "" : kits.keySet().iterator().next();
        pushUndo("");
        int added = 0;
        ArrayList<String> names = new ArrayList<>();
        for (String h : heads) names.addAll(drumNames(h, bank.keySet()));
        for (String n : names) if (!insts.containsKey(n)) { insts.put(n, copyClip(bank.get(n))); added++; }
        Arrays.fill(pads, null);
        padsFrom(names);
        refreshKits();
        markEdit();
        int n = 0;
        for (String p : pads) if (p != null) n++;
        toast(n == 0 ? INST_BANK.getFileName() + " has no drum instruments"
                : added + " drum instruments added from the bank" + (kn.equals("drums") ? "" : " (" + kn + " kit)") + " · " + n + " pads filled");
    }

    // ---- drums (2026-12-08): an instrument and the instruments named it + "_something" (snare, snare_body, snare_crack:
    //      its layers) are one DRUM, as on the pads. Placing one places every layer; clicking one of a hit takes the
    //      whole hit (the notes of one drum starting together), so it moves, copies and deletes as one; alt-click takes
    //      a single layer. A selected hit shows the drum strip in the panel: macros over every layer and a level per
    //      layer; a layer's name opens its own sliders. Nothing new in the file: a hit is only its notes' names and start.
    // ---- layered instruments (2026-12-15): `layers <head> <layer> ...` lines, in the bank and in a project (lab-only: the
    //      runtime skips them), make any instruments one, the way a drum's are by name: fretless with fretless_body, a
    //      flute with its breath. Everything a drum's layers do, these do (placing, hits that move as one, the strip,
    //      swaps), and a melodic one's layers keep their interval to the head as it is played up and down: the roll
    //      shows the head's notes and edits each hit whole. The lines of the bank and of the open project together
    //      say what is layered (the project's win); adding a layered instrument from the bank copies its line in.
    /** layer -> head, from the bank's `layers` lines and the open project's. */
    static final java.util.concurrent.ConcurrentHashMap<String, String> LAYER_HEAD = new java.util.concurrent.ConcurrentHashMap<>();
    static final Set<String> LAYER_HEADS = java.util.concurrent.ConcurrentHashMap.newKeySet();
    final ArrayList<String> projLayerLines = new ArrayList<>();
    /** The `layers` lines of a file: {head, layer, layer...} each. */
    static List<String[]> parseLayers(List<String> lines) {
        ArrayList<String[]> out = new ArrayList<>();
        for (String l : lines) {   // `layers head -`: a project saying the bank's layering of head doesn't apply here
            String[] t = l.trim().split("\\s+");
            if (t.length >= 3 && t[0].equals("layers")) out.add(Arrays.stream(t).skip(1).filter(x -> !x.equals("-")).toArray(String[]::new));
        }
        return out;
    }
    static List<String[]> bankLayers() {
        try { return Files.exists(INST_BANK) ? parseLayers(Files.readAllLines(INST_BANK)) : List.of(); }
        catch (IOException e) { return List.of(); }
    }
    void refreshLayers() {
        LAYER_HEAD.clear(); LAYER_HEADS.clear();
        List<String[]> proj = parseLayers(projLayerLines);
        Set<String> mine = new HashSet<>();
        for (String[] d : proj) mine.add(d[0]);
        ArrayList<String[]> all = new ArrayList<>();
        for (String[] d : bankLayers()) if (!mine.contains(d[0])) all.add(d);   // the project's line for a head wins
        all.addAll(proj);
        for (String[] d : all) for (int i = 1; i < d.length; i++) LAYER_HEAD.put(d[i], d[0]);
        LAYER_HEADS.addAll(LAYER_HEAD.values());
    }
    /** The project's `layers` line for `head` (null: none). */
    String projLayerLine(String head) {
        for (String l : projLayerLines) { String[] t = l.split("\\s+"); if (t.length >= 2 && t[1].equals(head)) return l; }
        return null;
    }
    /** Declares `head` layered with `layers` in the project (replacing its line; none left: the line goes). */
    void setProjLayers(String head, List<String> layers) {
        projLayerLines.removeIf(l -> { String[] t = l.split("\\s+"); return t.length >= 2 && t[1].equals(head); });
        if (!layers.isEmpty()) projLayerLines.add("layers " + head + " " + String.join(" ", layers));
        else if (bankLayers().stream().anyMatch(d -> d[0].equals(head))) projLayerLines.add("layers " + head + " -");   // unlayered here, whatever the bank says
        refreshLayers();
    }
    /** A unit that sounds as several instruments: a layered drum, or any declared layering. */
    boolean layered(String unit) { return unit != null && drumNames(unit, insts.keySet()).size() > 1; }
    /** A melodic layer's note `c` (of instrument `li`) placed against a head note at `headPitch`: the layer keeps its
     *  interval to the head instrument (a noise layer moves its filter by as much, the way a swap tunes noise). */
    static void followHead(Clip c, Clip li, Clip headIn, double headPitch) {
        double d = headPitch - headIn.p[P_PITCH];
        if (c != null && li == headIn) { c.p[P_PITCH] = headPitch; return; }
        if (c.type == NOISE) c.p[P_CUT] = Math.max(0, Math.min(1, li.p[P_CUT] + d * KEY_U));
        else { PSpec ps = spec(c.type, P_PITCH); c.p[P_PITCH] = Math.max(ps.min(), Math.min(ps.max(), li.p[P_PITCH] + d)); }
    }
    /** Strike layers (2026-12-19): a melodic instrument's layer whose own length (its instrument's `len`) is under
     *  STRIKE_S is the strike that starts the note, not part of its body: a pick's click, a hammer's knock, a breath's
     *  chiff. Its notes keep that length whatever the head's (never longer than the head's), where a body layer's
     *  are as long as the head's. Before, a guitar's 12 ms pick was stretched over the whole note: noise for as long
     *  as the note was held. Drums are as they were: every layer of a drum keeps its own length already. */
    static final double STRIKE_S = 0.1;
    boolean strikeInst(Clip in) {
        if (in == null || in.dur <= 0 || in.dur >= STRIKE_S || insts.get(in.name) != in) return false;
        String h = drumHead(in.name);
        return h != null && !h.equals(in.name) && !drummy(h);
    }
    boolean strike(Clip note) { return strikeInst(instOf(note)); }
    /** The length of a layer's note under a head note of `headLen`. */
    double layerLen(Clip li, double headLen) { return strikeInst(li) ? Math.min(li.dur, headLen) : headLen; }
    /** B (bind): the selected pluck and osc notes become legato (each carries on from the note before it: a hammer-on or
     *  pull-off; shift: a slide), or plain again when they all are that already. A legato note is not picked, so a
     *  layered instrument's strike layers (the pick) leave those notes, and come back with the picking. */
    void toggleLegato(boolean slide) {
        if (benchOn) return;
        ArrayList<Clip> notes = new ArrayList<>();
        for (Clip c : selection()) if ((c.type == PLUCK || c.type == OSC) && !strike(c)) notes.add(c);
        if (notes.isEmpty()) { toast("legato: select pluck or osc notes first (each will carry on from the note before it)"); return; }
        double to = slide ? 0.7 : 0.15;
        boolean all = true;
        for (Clip c : notes) { double v = c.p[idxOf(c.type, "legato")]; if (slide ? v < 0.4 : v <= 0 || v >= 0.4) all = false; }
        if (all) to = 0;
        pushUndo("");   // every press its own step: picks leave and come back
        int picks = 0;
        for (Clip c : notes) {
            c.p[idxOf(c.type, "legato")] = to;
            List<Clip> hit = hitOf(c);
            if (to > 0) {
                List<Clip> st = hit.stream().filter(this::strike).toList();
                if (!st.isEmpty()) { synchronized (lock) { clips.removeAll(st); } multi.removeAll(st); picks += st.size(); }
            } else if (hit.stream().noneMatch(this::strike) && c.name.equals(drumHead(c.name))) {
                Set<String> have = new HashSet<>();
                for (Clip x : hit) have.add(x.name);
                List<Clip> back = layersFor(c).stream().filter(x -> strike(x) && !have.contains(x.name)).toList();
                if (!back.isEmpty()) { synchronized (lock) { clips.addAll(back); } if (multi.contains(c) || selection().size() > 1) multi.addAll(back); picks += back.size(); }
            }
        }
        markEdit();
        toast(to == 0 ? notes.size() + (notes.size() == 1 ? " note" : " notes") + " picked again" + (picks > 0 ? " (pick layers back)" : "")
                      : notes.size() + (notes.size() == 1 ? " note" : " notes") + (slide ? " slide" : " legato") + " from the note before"
                        + (picks > 0 ? " · their pick layers are off" : "") + " · B again: picked");
    }
    /** The layer notes for a head note just made (its unit's other instruments, same start, track and length). */
    List<Clip> layersFor(Clip headNote) {
        String h = drumHead(headNote.name);
        if (h == null || !h.equals(headNote.name)) return List.of();
        Clip hi = insts.get(h);
        ArrayList<Clip> out = new ArrayList<>();
        for (String nm : drumNames(h, insts.keySet())) {
            if (nm.equals(h)) continue;
            Clip li = insts.get(nm);
            Clip c = twin(li);
            c.seed = uiRng.nextLong(); c.track = headNote.track; c.start = headNote.start;
            c.dur = drummy(h) && li.dur > 0 ? li.dur : layerLen(li, headNote.dur);
            if (!(c.type == NOISE && strikeInst(li))) followHead(c, li, hi, headNote.p[P_PITCH]);   // a noise strike (a pick's click) is the same on every note
            out.add(c);
        }
        return out;
    }

    /** The head of the unit `name` belongs to among `names`: its declared head (`layers` lines), else for a drum the
     *  shortest drum-like name there that is `name` or begins it followed by '_'. Null for a name that is neither (or
     *  isn't among `names`). Named for the drums it began with; it serves every layered instrument. */
    static String drumHead(String name, Collection<String> names) {
        if (name == null) return null;
        String lh = LAYER_HEAD.get(name);
        if (lh != null && names.contains(lh) && names.contains(name)) return lh;
        if (LAYER_HEADS.contains(name) && names.contains(name)) return name;
        if (!drummy(name)) return null;
        String best = null;
        for (String n : names)
            if ((name.equals(n) || name.startsWith(n + "_")) && drummy(n) && (best == null || n.length() < best.length())) best = n;
        return best;
    }
    String drumHead(String name) { return drumHead(name, insts.keySet()); }
    /** A drum's instrument names: the head, then its layers in `names`' order. */
    static List<String> drumNames(String head, Collection<String> names) {
        ArrayList<String> out = new ArrayList<>();
        if (head == null) return out;
        out.add(head);
        for (String n : names) if (!n.equals(head) && head.equals(drumHead(n, names))) out.add(n);
        return out;
    }
    /** The hit `c` is part of: the notes of its drum (any track) that start with it, head first; just `c` when it is no
     *  layered drum's note. */
    List<Clip> hitOf(Clip c) {
        if (c == null) return List.of();
        String h = benchOn || instOf(c) == null ? null : drumHead(c.name);
        List<String> order = h == null ? List.of() : drumNames(h, insts.keySet());
        if (order.size() < 2) return List.of(c);
        if (!drummy(h)) return voicedHit(c, h, order);
        ArrayList<Clip> out = new ArrayList<>();
        synchronized (lock) {
            for (Clip x : clips)
                if (Math.abs(x.start - c.start) < 1e-4 && order.contains(x.name) && instOf(x) != null) out.add(x);
        }
        out.sort(Comparator.comparingInt(x -> order.indexOf(x.name)));
        return out;
    }
    /** A layered melodic instrument's note (2026-12-19): one head note and the layer notes that go with it, on its
     *  track. Several of them can start together (a chord): each is its own note, where a drum's layers starting
     *  together are one hit. A pitched layer goes with the head it sits at its interval from; an unpitched one (a
     *  pick's click) with the heads in order, one each, a strike passing over legato heads (they are not picked). */
    List<Clip> voicedHit(Clip c, String h, List<String> order) {
        ArrayList<Clip> heads = new ArrayList<>(), rest = new ArrayList<>();
        synchronized (lock) {
            for (Clip x : clips)
                if (x.track == c.track && Math.abs(x.start - c.start) < 1e-4 && order.contains(x.name) && instOf(x) != null) (x.name.equals(h) ? heads : rest).add(x);
        }
        if (heads.isEmpty()) return List.of(c);
        if (heads.size() == 1) { rest.sort(Comparator.comparingInt(x -> order.indexOf(x.name))); heads.addAll(rest); return heads.contains(c) ? heads : List.of(c); }
        Clip hi = insts.get(h);
        IdentityHashMap<Clip, Clip> headOf = new IdentityHashMap<>();
        for (String ln : order) {
            if (ln.equals(h)) continue;
            Clip li = insts.get(ln);
            List<Clip> ls = rest.stream().filter(x -> x.name.equals(ln)).toList();
            if (ls.isEmpty()) continue;
            ArrayList<Clip> free = new ArrayList<>(heads);
            if (strikeInst(li)) {
                int lg = idxOf(hi.type, "legato");
                List<Clip> picked = lg < 0 ? free : free.stream().filter(x -> x.p[lg] <= 0).toList();
                if (picked.size() >= ls.size()) free = new ArrayList<>(picked);
            }
            for (Clip l : ls) {
                if (free.isEmpty()) break;
                Clip to = free.get(0);
                if (l.type != NOISE) {
                    double want = l.p[P_PITCH] - li.p[P_PITCH] + hi.p[P_PITCH];
                    for (Clip f : free) if (Math.abs(f.p[P_PITCH] - want) < Math.abs(to.p[P_PITCH] - want) - 1e-9) to = f;
                }
                headOf.put(l, to); free.remove(to);
            }
        }
        Clip mine = c.name.equals(h) ? c : headOf.get(c);
        if (mine == null) return List.of(c);   // a layer note more than there are heads
        ArrayList<Clip> out = new ArrayList<>();
        out.add(mine);
        for (Clip l : rest) if (headOf.get(l) == mine) out.add(l);
        out.sort(Comparator.comparingInt(x -> order.indexOf(x.name)));
        return out;
    }
    /** The hit the panel shows as a drum strip: the selection when it is exactly one layered hit. */
    List<Clip> drumView() {
        if (benchOn || sel == null) return null;
        List<Clip> s = selection();
        if (s.size() < 2) return null;
        List<Clip> h = hitOf(sel);
        return h.size() == s.size() && new HashSet<>(h).containsAll(s) ? h : null;
    }
    /** shift-click on a hit: the whole hit joins or leaves the selection. */
    void toggleHit(List<Clip> hit, Clip c) {
        if (hit.size() < 2) { toggleInSelection(c); return; }
        adoptSel();
        if (multi.contains(c)) { multi.removeAll(hit); sel = multi.isEmpty() ? null : multi.iterator().next(); }
        else { multi.addAll(hit); sel = c; }
        if (sel != null) selTrack = sel.track;
        toast(selection().size() + " selected");
    }
    /** Hear several notes at once (a drum's layers), through jam mode's engine, which always runs. */
    void auditionHit(List<Clip> cs) {
        if (!auditionOn || benchOn || playing) return;
        for (Clip c : cs) jamQ.add(new JamHit(twin(c), false));
    }

    // ---- choke (2026-12-08): drums that cut each other, as a drum machine's choke groups. A `choke a b ...` line names
    //      drums (heads) whose hits end where the next hit of any of them begins: `choke kick` for a long kick that
    //      shouldn't ring under the next one, `choke hat open_hat pedal_hat` for hats. After every edit a choked drum's
    //      notes play their instrument's length (len), cut short at the group's next hit with a quick fade; so the file
    //      holds the cut lengths and the mod, which knows nothing of chokes, plays them choked too.
    final ArrayList<LinkedHashSet<String>> chokeGroups = new ArrayList<>();
    static final double CHOKE_FADE = 0.015;   // s: the release of a cut note
    LinkedHashSet<String> chokeGroupOf(String head) {
        for (var gr : chokeGroups) if (gr.contains(head)) return gr;
        return null;
    }
    void applyChokes() {
        synchronized (lock) {
            for (var gr : chokeGroups) {
                ArrayList<Clip> ns = new ArrayList<>();
                TreeSet<Double> starts = new TreeSet<>();
                for (Clip c : clips) {
                    Clip in = instOf(c);
                    if (in == null) continue;
                    String h = drumHead(c.name);
                    if (h != null && gr.contains(h)) { ns.add(c); starts.add(c.start); }
                }
                for (Clip c : ns) {
                    Clip in = instOf(c);
                    if (in.dur <= 0) continue;   // no length of its own to come back to
                    Double nx = starts.higher(c.start + 1e-6);
                    double gap = nx == null ? Double.MAX_VALUE : nx - c.start;
                    if (gap < in.dur - 1e-6) { c.dur = Math.max(0.005, gap); c.p[P_REL] = Math.min(in.p[P_REL], CHOKE_FADE); }
                    else { c.dur = in.dur; if (sameVal(c.p[P_REL], Math.min(in.p[P_REL], CHOKE_FADE))) c.p[P_REL] = in.p[P_REL]; }
                }
            }
        }
    }
    /** `head` choking itself on or off (off also takes it out of a group with others). */
    void toggleSelfChoke(String head) {
        pushUndo("");
        LinkedHashSet<String> gr = chokeGroupOf(head);
        if (gr != null) {
            gr.remove(head);
            if (gr.isEmpty()) chokeGroups.remove(gr);
            unchoke(head);
            toast(head + " rings out again");
        } else {
            chokeGroups.add(new LinkedHashSet<>(List.of(head)));
            toast(head + " chokes: each hit ends where the next begins");
        }
        markEdit();
    }
    /** `other` into or out of `head`'s choke group. */
    void toggleChokeWith(String head, String other) {
        pushUndo("");
        LinkedHashSet<String> gr = chokeGroupOf(head), og = chokeGroupOf(other);
        if (gr != null && gr == og) {
            gr.remove(other);
            unchoke(other);
            toast(other + " no longer chokes with " + head);
        } else {
            if (og != null) { og.remove(other); if (og.isEmpty()) chokeGroups.remove(og); }
            if (gr == null) { gr = new LinkedHashSet<>(List.of(head)); chokeGroups.add(gr); }
            gr.add(other);
            toast(String.join(", ", gr) + " choke each other");
        }
        markEdit();
    }
    /** A drum leaving the chokes: its notes back to their instrument's length and release. */
    void unchoke(String head) {
        synchronized (lock) {
            for (Clip c : clips) {
                Clip in = instOf(c);
                if (in == null || !head.equals(drumHead(c.name)) || in.dur <= 0) continue;
                c.dur = in.dur;
                if (sameVal(c.p[P_REL], Math.min(in.p[P_REL], CHOKE_FADE))) c.p[P_REL] = in.p[P_REL];
            }
        }
    }
    void addChokeMenu(JMenu m, Clip clip) {
        String h = instOf(clip) != null ? drumHead(clip.name) : null;
        if (h == null || !drummy(h)) return;
        JMenu cm = new SubMenu("choke");
        LinkedHashSet<String> gr = chokeGroupOf(h);
        JCheckBoxMenuItem self = new JCheckBoxMenuItem(shortDrum(h) + " cuts itself: a hit ends where the next begins", gr != null);
        self.addActionListener(ev -> toggleSelfChoke(h));
        cm.add(self);
        cm.addSeparator();
        JMenuItem hd = new JMenuItem("cuts and is cut by:"); hd.setEnabled(false); cm.add(hd);
        List<String> others = units(insts).stream().filter(n -> drummy(n) && !n.equals(h)).toList();
        java.util.function.Function<String, JMenuItem> row = n -> {
            JCheckBoxMenuItem it = new JCheckBoxMenuItem(shortDrum(n), gr != null && gr.contains(n));
            it.addActionListener(ev -> toggleChokeWith(h, n));
            return it;
        };
        if (others.size() <= MENU_FLAT) for (String n : others) cm.add(row.apply(n));
        else {   // several kits in the song: its own kit's drums here, the rest by theirs
            String mine = kitOf(h);
            LinkedHashMap<String, JMenu> by = new LinkedHashMap<>();
            for (String n : others) {
                String k = kitOf(n);
                if (k.equals(mine)) cm.add(row.apply(n)); else by.computeIfAbsent(k, x -> new SubMenu(kitLabel(x))).add(row.apply(n));
            }
            by.values().forEach(cm::add);
        }
        m.add(cm);
    }

    // ---- drums on their own tracks (2026-12-08)
    /** The tracks a unit's notes sit on, most first. */
    int homeTrack(String unit) {
        int[] n = new int[TRACKS];
        for (Clip c : unitNotes(unit, null)) if (c.name.equals(unit) || !drummy(unit)) n[c.track]++;
        int best = -1;
        for (int i = 0; i < TRACKS; i++) if (n[i] > 0 && (best < 0 || n[i] > n[best])) best = i;
        return best;
    }
    int firstEmptyTrack(Set<Integer> taken) {
        boolean[] used = new boolean[TRACKS];
        synchronized (lock) { for (Clip c : clips) used[c.track] = true; }
        for (int i = 0; i < TRACKS; i++) if (!used[i] && !taken.contains(i)) return i;
        return -1;
    }
    /** Every note of a unit (a drum: all its layers) onto track `tr`, named after it, at the volume of the track
     *  most of them came from. No undo step of its own. */
    void moveUnit(String unit, int tr) {
        int from = homeTrack(unit);
        for (Clip c : unitNotes(unit, null)) c.track = tr;
        if (from >= 0 && from != tr) { trackVol[tr] = trackVol[from]; mute[tr] = mute[from]; }
        trackName[tr] = drummy(unit) ? shortDrum(unit) : unit;
    }
    void moveUnitToOwnTrack(String unit) {
        int tr = firstEmptyTrack(Set.of());
        if (tr < 0) { toast("no empty track left"); return; }
        pushUndo("");
        moveUnit(unit, tr);
        markEdit();
        toast("every " + unit + " on track " + (tr + 1));
    }
    /** One track per drum: on a track several units share, the one with the most hits stays; every other drum moves to
     *  the track most of its hits are on if it leads there, else to an empty one. Other instruments stay put. */
    void spreadDrums() {
        LinkedHashMap<String, int[]> count = new LinkedHashMap<>();   // unit -> hits per track
        synchronized (lock) {
            for (Clip c : clips) {
                if (instOf(c) == null) continue;
                String u = swapUnit(c.name);
                if (drummy(u) && !c.name.equals(u)) continue;   // a layer: its head counts the hit
                count.computeIfAbsent(u, k -> new int[TRACKS])[c.track]++;
            }
        }
        String[] lead = new String[TRACKS];
        for (int t = 0; t < TRACKS; t++)
            for (var e : count.entrySet()) if (e.getValue()[t] > 0 && (lead[t] == null || e.getValue()[t] > count.get(lead[t])[t])) lead[t] = e.getKey();
        HashSet<Integer> taken = new HashSet<>();
        LinkedHashMap<String, Integer> home = new LinkedHashMap<>();
        ArrayList<String> drums = new ArrayList<>(count.keySet().stream().filter(SfxLab::drummy).toList());
        drums.sort(Comparator.comparingInt(SfxLab::padRank));
        for (String u : drums) {
            int best = -1;
            for (int t = 0; t < TRACKS; t++) if (u.equals(lead[t]) && (best < 0 || count.get(u)[t] > count.get(u)[best])) best = t;
            if (best >= 0) { home.put(u, best); taken.add(best); }
        }
        int moved = 0;
        pushUndo("");
        for (String u : drums) {
            if (!home.containsKey(u)) {
                int t = firstEmptyTrack(taken);
                if (t < 0) { toast("ran out of empty tracks at " + u); break; }
                home.put(u, t); taken.add(t);
            }
            int t = home.get(u);
            boolean already = true;
            for (Clip c : unitNotes(u, null)) if (c.track != t) { already = false; break; }
            moveUnit(u, t);
            if (!already) moved++;
        }
        markEdit();
        toast(moved == 0 ? "every drum already has its own track" : moved + " drum" + (moved == 1 ? "" : "s") + " moved: one track each (names on the tracks)");
    }
    void addTrackMenus(JMenu m, Clip clip) {
        if (instOf(clip) == null) return;
        String u = swapUnit(clip.name);
        boolean shared;
        synchronized (lock) { shared = clips.stream().anyMatch(c -> c.track == clip.track && !u.equals(swapUnit(c.name))); }
        if (shared) m.add(item("move every " + u + " to its own track", () -> moveUnitToOwnTrack(u)));
        if (drummy(u)) m.add(item("spread the drums: one track each", this::spreadDrums));
    }

    // ---- swapping instruments (2026-12-08): a written part played by another instrument or drum. Each note of the
    //      old one (each hit, for a drum) becomes a note (a hit, every layer) of the new one at its start, on its track,
    //      at its velocity (its level against its instrument's). Melody keeps its length and its sounding pitch; a drum
    //      for a drum keeps its tuning against the instrument (a noise layer's filter counting as its pitch), while a
    //      new drum plays its own length. Pads that played the old one play the new one. The old instruments stay,
    //      so a swap back is another swap (or ctrl+Z).
    /** What a name swaps as: a drum's head, or the instrument itself. */
    String swapUnit(String name) { String h = drumHead(name); return h != null ? h : name; }
    List<String> unitNames(String unit, Collection<String> names) {
        return names.contains(unit) && unit.equals(drumHead(unit, names)) ? drumNames(unit, names) : List.of(unit);
    }
    /** The notes a swap of `unit` takes: in `scope` (null: the whole timeline). */
    List<Clip> unitNotes(String unit, Collection<Clip> scope) {
        List<String> ns = unitNames(unit, insts.keySet());
        ArrayList<Clip> out = new ArrayList<>();
        synchronized (lock) {
            Collection<Clip> live = scope != null ? new HashSet<>(clips) : null;
            for (Clip c : scope != null ? scope : clips) if (ns.contains(c.name) && instOf(c) != null && (live == null || live.contains(c))) out.add(c);
        }
        return out;
    }
    /** How a note sits against its instrument in pitch: semitones off its pitch (a noise clip: off its cutoff). */
    static double tuneOff(Clip c, Clip in) { return c.type == NOISE ? (c.p[P_CUT] - in.p[P_CUT]) / KEY_U : c.p[P_PITCH] - in.p[P_PITCH]; }
    /** Brings `unit`'s instruments in from the bank when the project lacks them; false when neither has it. */
    boolean ensureUnit(String unit, LinkedHashMap<String, Clip> bank) {
        if (insts.containsKey(unit)) return true;
        if (bank == null || !bank.containsKey(unit)) return false;
        for (String n : unitNames(unit, bank.keySet())) if (!insts.containsKey(n)) insts.put(n, copyClip(bank.get(n)));
        return true;
    }
    /** Swaps `from`'s notes in `scope` (null: all) for `to` (in the project, else brought from `bank`); no undo step of
     *  its own. Returns the new notes. */
    List<Clip> swapUnit(String from, String to, Collection<Clip> scope, LinkedHashMap<String, Clip> bank) {
        ArrayList<Clip> made = new ArrayList<>();
        if (from.equals(to) || !ensureUnit(to, bank)) return made;
        List<Clip> olds = unitNotes(from, scope);
        if (olds.isEmpty()) return made;
        List<String> toNames = unitNames(to, insts.keySet());
        boolean drums = drummy(from) && drummy(to);
        // the old notes by hit: a layered drum's notes starting together, the head's (or the first layer's) leading;
        // anything else note by note (a chord stays a chord)
        boolean layered = unitNames(from, insts.keySet()).size() > 1;
        LinkedHashMap<Object, List<Clip>> hits = new LinkedHashMap<>();
        // a layered melodic instrument (a guitar and its pick): each head note is a hit, its layers going with it
        boolean voiced = layered && !drummy(from);
        Set<String> headAt = new HashSet<>();
        if (voiced) for (Clip c : olds) if (c.name.equals(from)) headAt.add(c.track + "@" + Math.round(c.start * 1e4));
        for (Clip c : olds.stream().sorted(Comparator.comparingDouble(c -> c.start)).toList()) {
            if (voiced && !c.name.equals(from) && headAt.contains(c.track + "@" + Math.round(c.start * 1e4))) continue;
            hits.computeIfAbsent(layered && !voiced ? (Object) Math.round(c.start * 1e4) : c, k -> new ArrayList<>()).add(c);
        }
        Clip toHead = insts.get(to);
        for (List<Clip> h : hits.values()) {
            Clip lead = h.stream().filter(c -> c.name.equals(from)).findFirst().orElse(h.get(0)), lin = instOf(lead);
            double vel = lin != null && lin.p[P_LEVEL] > 1e-6 ? lead.p[P_LEVEL] / lin.p[P_LEVEL] : 1;
            double tune = lin != null ? tuneOff(lead, lin) : 0;
            double sounding = lead.p[P_PITCH] + (lin != null ? pitchOffset(lin) : 0);
            for (String nm : toNames) {
                Clip li = insts.get(nm);
                double len = drummy(to) && li.dur > 0 ? li.dur : layerLen(li, lead.dur);   // a strike layer (a pick) keeps its own length
                Clip c = new Clip(li.name, li.type, lead.track, lead.start, len, uiRng.nextLong());
                System.arraycopy(li.p, 0, c.p, 0, li.p.length);
                c.file = li.file; c.keyed = li.keyed; c.curves = li.curves;
                c.p[P_LEVEL] = Math.max(0, Math.min(1, li.p[P_LEVEL] * vel));
                PSpec ps = spec(c.type, P_PITCH);
                if (drums) {
                    if (c.type == NOISE) c.p[P_CUT] = Math.max(0, Math.min(1, li.p[P_CUT] + tune * KEY_U));
                    else c.p[P_PITCH] = Math.max(ps.min(), Math.min(ps.max(), li.p[P_PITCH] + tune));
                } else if (c.type != NOISE) {   // the same sounding note; a layer keeps its interval to the new head
                    double rel = li.p[P_PITCH] - toHead.p[P_PITCH];
                    c.p[P_PITCH] = Math.max(ps.min(), Math.min(ps.max(), sounding - pitchOffset(toHead) + rel));
                }
                made.add(c);
            }
        }
        synchronized (lock) { clips.removeAll(olds); clips.addAll(made); }
        multi.removeAll(olds);
        if (olds.contains(sel)) sel = null;
        // pads and keys that played the old one play the new one
        String spec = String.join("+", toNames);
        if (unitNotes(from, null).isEmpty()) {   // all of them went: its pad goes with them, unless the new one has a row already
            for (int i = 0; i < pads.length; i++) if (from.equals(padHead(i))) pads[i] = padOf(to) >= 0 ? null : spec;
            if (jamKeys != null && jamKeys.split("\\+")[0].equals(from)) jamKeys = spec;
        } else if (drums) seatDrum(to);          // some stay (a swap of the selection): the old one keeps its pad, the new one takes a free one
        return made;
    }
    /** The swap a menu picks: one undo step, the new notes selected. */
    void doSwap(String from, String to, Collection<Clip> scope) {
        int n = unitNotes(from, scope).size();
        pushUndo("");
        List<Clip> made = swapUnit(from, to, scope, loadBank());
        if (made.isEmpty()) { toast("nothing to swap"); return; }
        multi.clear(); multi.addAll(made); sel = made.get(0); selTrack = sel.track;
        curInst = to;
        markEdit();
        toast(String.format(Locale.ROOT, "%d %s note%s → %d %s note%s · ctrl+Z swaps back", n, from, n == 1 ? "" : "s", made.size(), to, made.size() == 1 ? "" : "s"));
    }
    /** Every drum in `scope` (null: all) for the same drum of a bank kit: kick for its kick, open_hat for its open_hat ... */
    void swapKit(String kit, Collection<Clip> scope) {
        LinkedHashMap<String, Clip> bank = loadBank();
        List<String> kitHeads = bankDrumsByKit(bank, bankKits()).getOrDefault(kit, List.of());
        HashMap<String, String> byShort = new HashMap<>();
        for (String h : kitHeads) byShort.put(shortDrum(h), h);
        LinkedHashSet<String> froms = new LinkedHashSet<>();
        synchronized (lock) { for (Clip c : scope != null ? scope : clips) { String h = instOf(c) != null ? drumHead(c.name) : null; if (h != null) froms.add(h); } }
        pushUndo("");
        ArrayList<Clip> made = new ArrayList<>();
        ArrayList<String> kept = new ArrayList<>();
        int swapped = 0;
        for (String f : froms) {
            String to = byShort.get(shortDrum(f));
            if (to == null) { if (!kitHeads.contains(f)) kept.add(f); continue; }
            if (to.equals(f)) continue;
            List<Clip> m = swapUnit(f, to, scope, bank);
            if (!m.isEmpty()) { made.addAll(m); swapped++; }
        }
        if (made.isEmpty()) { toast(kept.isEmpty() ? "no drums to swap" : "the " + kit + " kit has none of " + String.join(", ", kept)); return; }
        multi.clear(); multi.addAll(made); sel = made.get(0); selTrack = sel.track;
        markEdit();
        toast(String.format(Locale.ROOT, "%d drum%s swapped for the %s kit's%s · ctrl+Z swaps back", swapped, swapped == 1 ? "" : "s", kit,
                kept.isEmpty() ? "" : " · it has no " + String.join(", ", kept) + ": kept"));
    }
    /** The swap menus for a clip: its instrument (or drum) for another, everywhere or in the selection; the drums for a kit. */
    void addSwapMenus(JPopupMenu m, Clip clip) {
        if (instOf(clip) == null) return;
        String from = swapUnit(clip.name);
        List<Clip> g = selection();
        boolean part = g.size() > hitOf(clip).size();
        List<Clip> scope = part ? new ArrayList<>(g) : null;
        LinkedHashMap<String, Clip> bank = loadBank();
        refreshKits();
        int n = unitNotes(from, scope).size(), all = unitNotes(from, null).size();
        if (part) m.add(swapTargets("swap the selected " + from + " (" + n + " notes) for", from, scope, bank));
        m.add(swapTargets("swap every " + from + " (" + all + " notes) for", from, null, bank));
        LinkedHashMap<String, List<String>> kits = bankDrumsByKit(bank, bankKits());
        if (drumHead(clip.name) != null && drummy(drumHead(clip.name)) && !kits.isEmpty()) {
            JMenu km = new SubMenu("swap " + (part ? "the selected" : "every") + " drum for a kit's");
            for (String k : kits.keySet()) km.add(item(kitLabel(k), () -> swapKit(k, scope)));
            m.add(km);
        }
    }
    /** What `from`'s notes can be swapped for: for a drum the same drum of every other kit first, then the song's
     *  instruments, then the bank by kind, its drums by kit (2026-12-22: it was two flat lists, the bank's under the
     *  song's, and both had grown past the screen). Whole instruments only: a layer comes with its head. */
    JMenu swapTargets(String title, String from, List<Clip> scope, LinkedHashMap<String, Clip> bank) {
        JMenu sm = new SubMenu(title);
        LinkedHashMap<String, List<String>> kits = bankDrumsByKit(bank, bankKits());
        if (drummy(from)) {
            ArrayList<JMenuItem> same = new ArrayList<>();
            for (var e : kits.entrySet()) for (String h : e.getValue())
                if (!h.equals(from) && shortDrum(h).equals(shortDrum(from))) same.add(item(kitLabel(e.getKey()) + "'s " + shortDrum(h), () -> doSwap(from, h, scope)));
            if (!same.isEmpty()) { sm.add(menuHead("the same drum from another kit")); same.forEach(sm::add); sm.addSeparator(); }
        }
        List<String> song = units(insts).stream().filter(n -> !n.equals(from)).toList();
        java.util.function.Function<String, JMenuItem> mine = n -> item(unitLabel(n, insts), () -> doSwap(from, n, scope));
        if (song.isEmpty()) sm.add(menuHead("no other instrument in the song"));
        else if (song.size() <= 6) { sm.add(menuHead("in this song")); for (String n : song) sm.add(mine.apply(n)); }
        else { JMenu in = new SubMenu("in this song  (" + song.size() + ")"); byKind(in::add, song, insts, mine, null); sm.add(in); }
        sm.addSeparator();
        sm.add(menuHead("from the bank"));
        JMenu dm = new SubMenu("drums");
        for (var e : kits.entrySet()) {
            JMenu km = new SubMenu(kitLabel(e.getKey()));
            for (String h : e.getValue()) {
                int k = drumNames(h, bank.keySet()).size();
                if (!h.equals(from)) km.add(item(shortDrum(h) + (k > 1 ? "  (" + k + " layers)" : ""), () -> doSwap(from, h, scope)));
            }
            if (km.getItemCount() > 0) dm.add(km);
        }
        if (dm.getItemCount() > 0) sm.add(dm);
        kindMenus(sm::add, units(bank).stream().filter(n -> !drummy(n) && !n.equals(from)).toList(), bank, n -> item(unitLabel(n, bank), () -> doSwap(from, n, scope)), null);
        return sm;
    }

    // ---- long lists of instruments in menus (2026-12-22): by the browser's kinds, each a submenu
    static final int MENU_FLAT = 16;     // up to this many names stay one flat list
    static JMenuItem menuHead(String label) { JMenuItem h = new JMenuItem(label); h.setEnabled(false); return h; }
    /** The declared kit a drum's name belongs to ("other drums": none's). */
    String kitOf(String n) {
        String best = null, plain = "other drums"; int len = 0;
        for (String[] k : kitDecl) if (k[1].equals("-")) plain = k[0]; else if (n.startsWith(k[1]) && k[1].length() > len) { best = k[0]; len = k[1].length(); }
        return best != null ? best : plain;
    }
    static String kitLabel(String kit) { return kit + (kit.endsWith("drums") ? "" : " kit"); }
    /** The whole instruments among `from`: a drum's or a layered instrument's head, not its layers. */
    static List<String> units(Map<String, Clip> from) {
        return from.keySet().stream().filter(n -> { String h = drumHead(n, from.keySet()); return h == null || h.equals(n); }).toList();
    }
    static String unitLabel(String n, Map<String, Clip> from) {
        int k = drumHead(n, from.keySet()) != null ? drumNames(n, from.keySet()).size() : 1;
        return n + (k > 1 ? "  (" + k + " layers)" : "  (" + TYPE_NAMES[from.get(n).type] + ")");
    }
    void byKind(java.util.function.Consumer<JMenuItem> to, List<String> names, Map<String, Clip> from, java.util.function.Function<String, JMenuItem> mk, String cur) {
        if (names.size() <= MENU_FLAT) for (String n : names) to.accept(mk.apply(n)); else kindMenus(to, names, from, mk, cur);
    }
    /** One submenu per kind of instrument in `names`; the one holding `cur` is marked. */
    void kindMenus(java.util.function.Consumer<JMenuItem> to, List<String> names, Map<String, Clip> from, java.util.function.Function<String, JMenuItem> mk, String cur) {
        for (String kind : InstBrowser.SECTIONS) {
            List<String> ns = names.stream().filter(n -> InstBrowser.kindOf(n, from.get(n).type).equals(kind)).toList();
            if (ns.isEmpty()) continue;
            JMenu km = new SubMenu(kind + "  (" + ns.size() + ")" + (cur != null && ns.contains(cur) ? "  ✓" : ""));
            if (kind.equals("drums") && ns.size() > MENU_FLAT) {   // several kits: a menu each
                LinkedHashMap<String, JMenu> by = new LinkedHashMap<>();
                for (String n : ns) by.computeIfAbsent(kitOf(n), k -> new SubMenu(kitLabel(k) + (cur != null && kitOf(cur).equals(k) && ns.contains(cur) ? "  ✓" : ""))).add(mk.apply(n));
                by.values().forEach(km::add);
            } else for (String n : ns) km.add(mk.apply(n));
            to.accept(km);
        }
    }

    // kits: `kit <name> <prefix>` lines in the bank (and in a kit's project, which --bank carries over) group drums
    final ArrayList<String> projKitLines = new ArrayList<>();
    final ArrayList<String[]> kitDecl = new ArrayList<>();   // the bank's kits, then the project's: {name, prefix}
    static List<String[]> parseKits(List<String> lines) {
        ArrayList<String[]> out = new ArrayList<>();
        for (String l : lines) { String[] t = l.trim().split("\\s+"); if (t.length >= 3 && t[0].equals("kit")) out.add(new String[]{t[1], t[2]}); }
        return out;
    }
    static List<String[]> bankKits() {
        try { return Files.exists(INST_BANK) ? parseKits(Files.readAllLines(INST_BANK)) : List.of(); }
        catch (IOException e) { return List.of(); }
    }
    void refreshKits() { kitDecl.clear(); kitDecl.addAll(bankKits()); kitDecl.addAll(parseKits(projKitLines)); refreshLayers(); }
    /** A drum's name without its kit's prefix (studio_snare → snare), for the pads and the strip. */
    String shortDrum(String n) {
        String best = "";
        for (String[] k : kitDecl) { String p = k[1]; if (!p.equals("-") && n.startsWith(p) && n.length() > p.length() && p.length() > best.length()) best = p; }
        return n.substring(best.length());
    }
    /** The bank's drums (heads) by kit: each declared kit takes the heads beginning with its prefix ('-': the heads no
     *  other kit's prefix claims), in the bank's order; drums no kit claims make "other drums". A bank with no `kit`
     *  lines has one kit, "drums", of them all. */
    static LinkedHashMap<String, List<String>> bankDrumsByKit(LinkedHashMap<String, Clip> bank, List<String[]> kits) {
        Set<String> names = bank.keySet();
        List<String> heads = names.stream().filter(n -> drummy(n) && n.equals(drumHead(n, names))).toList();
        LinkedHashMap<String, List<String>> out = new LinkedHashMap<>();
        if (kits.isEmpty()) { if (!heads.isEmpty()) out.put("drums", heads); return out; }
        HashSet<String> claimed = new HashSet<>();
        for (String[] k : kits) {
            List<String> ks = heads.stream().filter(h -> k[1].equals("-")
                    ? kits.stream().noneMatch(o -> !o[1].equals("-") && h.startsWith(o[1])) : h.startsWith(k[1])).toList();
            out.put(k[0], ks);
            claimed.addAll(ks);
        }
        List<String> rest = heads.stream().filter(h -> !claimed.contains(h)).toList();
        if (!rest.isEmpty()) out.put("other drums", rest);   // a bank whose kit lines don't cover every drum
        return out;
    }

    // the drum strip: macros (col 0) move every layer of the hit at once; each layer's level (col 1). A macro shows
    // where the drum sits against its REFERENCE, the bank's patch of the same name (or, for a drum the bank lacks, the
    // patch as the strip first showed it this session): 0 is the reference, the bar runs from there, and a right-click
    // takes it back. What it reads is the median over the layers (a layer pinned at a limit, a low-pass already open,
    // doesn't hide the rest). Like every slider, edits go to the instruments (all their notes, relative values kept:
    // accents stay accents, toms stay apart) or, after shift+I, to this hit alone, and then the reading is the hit's.
    static final int DR_DRUM = 11;
    static final String[] MACROS = {"level", "tune", "decay", "tone"};
    static final double[][] MACRO_RANGE = {{-18, 12}, {-12, 12}, {-2, 2}, {-0.3, 0.3}};
    int drumGrab = -1;                      // what a strip drag moves: a macro 0..3, or 100 + j: layer j's level
    double drumVal = 0, drumOff0 = 0;       // a macro's offset while dragged, and where it was when grabbed
    double[] perLayer = null;               // a reset's own delta for each grabbed instrument (else one delta for all)
    List<Clip> drumHitGrab = List.of();
    record DSnap(Clip in, double[] inP, double inDur, List<Clip> notes, List<double[]> noteP, double[] noteDur) {}
    final ArrayList<DSnap> drumSnap = new ArrayList<>();
    final HashMap<String, Clip> drumRefSeen = new HashMap<>();   // the reference of drums the bank doesn't have
    LinkedHashMap<String, Clip> bankCache = null;
    long bankStamp = -1;
    Rectangle drumRect(int col, int row) { return sliderRect(col * SLIDER_ROWS + row); }
    Rectangle drumNameRect(int j) { Rectangle r = drumRect(1, j); return new Rectangle(r.x - 92, r.y - 3, 88, r.height + 6); }
    static Rectangle grow(Rectangle r) { return new Rectangle(r.x - 4, r.y - 5, r.width + 8, r.height + 10); }

    /** The bank, re-read only when its file changes (the strip asks every frame). */
    LinkedHashMap<String, Clip> bankNow() {
        long t;
        try { t = Files.exists(INST_BANK) ? Files.getLastModifiedTime(INST_BANK).toMillis() : 0; } catch (IOException e) { t = 0; }
        if (bankCache == null || t != bankStamp) { bankCache = loadBank(); bankStamp = t; }
        return bankCache;
    }
    /** A layer's reference patch: the bank's of its name and type, else the instrument as the strip first saw it. */
    Clip drumRef(Clip in) {
        Clip b = bankNow().get(in.name);
        if (b != null && b.type == in.type) return b;
        return drumRefSeen.computeIfAbsent(in.name, k -> copyClip(in));
    }
    boolean refFromBank(Clip in) { Clip b = bankNow().get(in.name); return b != null && b.type == in.type; }
    /** One layer's reading for macro k: what its values (`v`, an instrument's or a note's) are off its reference. */
    static double macroOf(int k, Clip c, double[] v, Clip ref) {
        double[] r = ref.p;
        return switch (k) {
            case 0 -> v[P_LEVEL] > 1e-6 && r[P_LEVEL] > 1e-6 ? 20 * Math.log10(v[P_LEVEL] / r[P_LEVEL]) : Double.NaN;
            case 1 -> c.type == NOISE ? Double.NaN : v[P_PITCH] - r[P_PITCH];   // noise has no pitch: tone is its filter
            case 2 -> {
                int di = idxOf(c.type, "decay");
                double a = di >= 0 && r[di] > 1e-4 ? v[di] : v[P_REL], b = di >= 0 && r[di] > 1e-4 ? r[di] : r[P_REL];
                yield a > 1e-6 && b > 1e-6 ? Math.log(a / b) / Math.log(2) : Double.NaN;
            }
            case 3 -> v[P_CUT] - r[P_CUT];
            default -> Double.NaN;
        };
    }
    /** Macro k's reading for a hit: the median over its layers (instruments, or with edits to this hit the notes). */
    double macroNow(int k, List<Clip> hit) {
        ArrayList<Double> vs = new ArrayList<>();
        for (Clip c : hit) {
            Clip in = instOf(c);
            if (in == null) continue;
            double v = macroOf(k, c, editInst ? in.p : c.p, drumRef(in));
            if (!Double.isNaN(v)) vs.add(v);
        }
        if (vs.isEmpty()) return 0;
        Collections.sort(vs);
        int n = vs.size();
        double m = n % 2 == 1 ? vs.get(n / 2) : (vs.get(n / 2 - 1) + vs.get(n / 2)) / 2;
        return Math.abs(m) < 1e-9 ? 0 : m;
    }
    /** A macro's reading as text, with where the drum's head now is in absolute terms. */
    String macroText(int k, double v, List<Clip> hit) {
        Clip h = hit.get(0), hi = instOf(h);
        double[] p = editInst && hi != null ? hi.p : h.p;
        return switch (k) {
            case 0 -> String.format(Locale.ROOT, "%+.1f dB", v);
            case 1 -> {   // with the note the first pitched layer now plays
                Clip t = hit.stream().filter(c -> c.type != NOISE).findFirst().orElse(null);
                if (t == null) yield "— noise: tone";
                Clip ti = instOf(t);
                double tp = (editInst && ti != null ? ti.p : t.p)[P_PITCH];
                yield String.format(Locale.ROOT, "%+.1f st %s", v, noteName(110 * Math.pow(2, tp / 12)).split(" ")[0]);
            }
            case 2 -> {
                int di = idxOf(h.type, "decay");
                double d = di >= 0 && p[di] > 1e-4 ? p[di] : p[P_REL];
                yield String.format(Locale.ROOT, "×%.2f %.0fms", Math.pow(2, v), d * 1000);
            }
            default -> {
                double hz = 40 * Math.pow(250, p[P_CUT]);
                yield String.format(Locale.ROOT, "%+.2f %s", v, hz >= 1000 ? String.format(Locale.ROOT, "%.1fkHz", hz / 1000) : String.format(Locale.ROOT, "%.0fHz", hz));
            }
        };
    }

    void drumPress(MouseEvent e, int mx, int my, List<Clip> hit) {
        if (editTgtRect != null && editTgtRect.contains(mx, my)) { toggleEditTarget(); return; }
        boolean right = SwingUtilities.isRightMouseButton(e);
        for (int j = 0; j < hit.size(); j++) {
            if (drumNameRect(j).contains(mx, my)) {   // that layer alone, with its full sliders
                multi.clear(); sel = hit.get(j); selTrack = sel.track; curInst = sel.name;
                toast(sel.name + " alone: its own sliders · click the hit on the timeline to take it whole again");
                return;
            }
            if (grow(drumRect(1, j)).contains(mx, my)) {
                if (right) { layerMenu(hit, j, mx, my); return; }
                grabDrum(hit, 100 + j); dragDrum(mx); return;
            }
        }
        for (int k = 0; k < MACROS.length; k++)
            if (grow(drumRect(0, k)).contains(mx, my)) {
                if (right) { macroMenu(hit, k, mx, my); return; }
                if (e.getClickCount() >= 2) { setMacro(hit, k, 0); return; }   // double-click: back to the reference
                if (k == 1 && hit.stream().allMatch(c -> c.type == NOISE)) { toast("an all-noise drum has no pitch: tone moves its filters"); return; }
                grabDrum(hit, k); dragDrum(mx); return;
            }
        if (right && grow(drumRect(0, MACROS.length)).union(grow(drumRect(0, MACROS.length + 1))).contains(mx, my)) macroMenu(hit, -1, mx, my);
    }
    void macroMenu(List<Clip> hit, int k, int x, int y) {
        JPopupMenu m = new JPopupMenu();
        Clip in0 = instOf(hit.get(0));
        String ref = in0 != null && refFromBank(in0) ? "the bank's " + drumHead(hit.get(0).name) : "how it was first shown";
        if (k >= 0) {
            m.add(item(MACROS[k] + " back to 0 (" + ref + ")  · double-click", () -> setMacro(hit, k, 0)));
            m.add(item("type " + MACROS[k] + "…", () -> numberDialog(MACROS[k], switch (k) {
                case 0 -> "dB against " + ref + ":"; case 1 -> "semitones against " + ref + ":";
                case 2 -> "decay as a multiple of " + ref + "'s (2 doubles it):"; default -> "cutoff offset against " + ref + " (-0.3 .. 0.3):";
            }, k == 2 ? fmtNum(Math.pow(2, macroNow(k, hit))) : fmtNum(Math.round(macroNow(k, hit) * 100) / 100.0),
                    v -> setMacro(hit, k, k == 2 ? Math.log(Math.max(1e-3, v)) / Math.log(2) : v))));
            m.addSeparator();
        }
        m.add(item("all four macros back to 0", () -> { for (int i = 0; i < MACROS.length; i++) setMacro(hit, i, 0); }));
        if (editInst) m.add(item("the whole drum back to " + ref + " (every layer, every slider)", () -> restoreDrum(hit)));
        pop(m, this, x, y);
    }
    void layerMenu(List<Clip> hit, int j, int x, int y) {
        Clip in = instOf(hit.get(j));
        if (in == null) return;
        JPopupMenu m = new JPopupMenu();
        Clip r = drumRef(in);
        m.add(item(String.format(Locale.ROOT, "level back to %.2f (%s)", r.p[P_LEVEL], refFromBank(in) ? "the bank's" : "as first shown"), () -> {
            grabDrum(hit, 100 + j);
            Rectangle rr = drumRect(1, j);
            dragDrum(rr.x + (int) Math.round(r.p[P_LEVEL] * rr.width));
            releaseDrum(); dragMode = DR_NONE;
        }));
        pop(m, this, x, y);
    }
    /** Macro k to an offset from the reference, as one undo step (a drag that lands exactly there). */
    void setMacro(List<Clip> hit, int k, double target) {
        grabDrum(hit, k);
        moveMacro(target);
        releaseDrum(); dragMode = DR_NONE;
    }
    /** Every layer's instrument back to its reference patch, every param; the notes keep their own offsets (level as a
     *  ratio, pitch as an interval) and follow wherever they followed. */
    void restoreDrum(List<Clip> hit) {
        pushUndo("");
        LinkedHashSet<Clip> ins = new LinkedHashSet<>();
        for (Clip c : hit) { Clip in = instOf(c); if (in != null) ins.add(in); }
        for (Clip in : ins) {
            Clip ref = drumRef(in);
            for (Clip n : notesOf(in)) {
                if (SfxFormat.sameCurves(n.curves, in.curves)) n.curves = ref.curves;
                for (int i = 0; i < n.p.length; i++) {
                    if (i == P_LEVEL) n.p[i] = in.p[i] > 1e-6 ? Math.min(1, n.p[i] * ref.p[i] / in.p[i]) : ref.p[i];
                    else if (i == P_PITCH) n.p[i] += ref.p[i] - in.p[i];
                    else if (sameVal(n.p[i], in.p[i])) n.p[i] = ref.p[i];
                }
            }
            System.arraycopy(ref.p, 0, in.p, 0, in.p.length);
            in.curves = ref.curves;
            if (ref.dur > 0) in.dur = ref.dur;
        }
        markEdit();
        auditionHit(hit);
        toast(drumHead(hit.get(0).name) + " is its reference sound again · ctrl+Z undoes");
    }
    void grabDrum(List<Clip> hit, int what) {
        grabUndo();
        drumGrab = what; drumHitGrab = hit; dragMode = DR_DRUM;
        drumOff0 = what < 100 ? macroNow(what, hit) : 0;
        drumVal = drumOff0;
        drumSnap.clear();
        LinkedHashSet<Clip> ins = new LinkedHashSet<>();
        for (int j = 0; j < hit.size(); j++) {
            if (what >= 100 && j != what - 100) continue;
            Clip in = instOf(hit.get(j));
            if (in != null) ins.add(in);
        }
        for (Clip in : ins) {
            List<Clip> ns = notesOf(in);
            ArrayList<double[]> np = new ArrayList<>();
            double[] nd = new double[ns.size()];
            for (int i = 0; i < ns.size(); i++) { np.add(ns.get(i).p.clone()); nd[i] = ns.get(i).dur; }
            drumSnap.add(new DSnap(in, in.p.clone(), in.dur, ns, np, nd));
        }
    }
    void dragDrum(int mx) {
        if (drumGrab < 0) return;
        Rectangle r = drumGrab >= 100 ? drumRect(1, drumGrab - 100) : drumRect(0, drumGrab);
        double u = Math.max(0, Math.min(1, (mx - r.x) / (double) r.width));
        if (drumGrab >= 100) { applyStrip(u, 0); return; }
        double[] rg = MACRO_RANGE[drumGrab];
        moveMacro(rg[0] + (rg[1] - rg[0]) * u);
    }
    /** The grabbed macro to an offset from the reference: every layer moves by the difference from where it was. */
    void moveMacro(double target) {
        double[] rg = MACRO_RANGE[drumGrab];
        if (Math.abs(target) < 0.03 * (rg[1] - rg[0])) target = 0;   // the reference tick is sticky
        drumVal = target;
        if (target != 0) { applyStrip(0, target - drumOff0); return; }
        // at 0 each layer goes to its own reference value, so a layer pinned at a limit on the way comes back too
        perLayer = new double[drumSnap.size()];
        for (int i = 0; i < drumSnap.size(); i++) {
            DSnap d = drumSnap.get(i);
            Clip hn = drumHitGrab.stream().filter(c -> c.name.equals(d.in().name)).findFirst().orElse(null);
            double v = macroOf(drumGrab, d.in(), editInst || hn == null ? d.inP() : hn.p, drumRef(d.in()));
            perLayer[i] = Double.isNaN(v) ? 0 : -v;
        }
        applyStrip(0, 0);
        perLayer = null;
    }
    /** The grabbed strip control applied from the values at the grab: a layer level `u`, or a macro moved by `delta`. */
    void applyStrip(double u, double delta) {
        commitPending();
        HashSet<Clip> inHit = new HashSet<>(drumHitGrab);
        for (int di = 0; di < drumSnap.size(); di++) {
            DSnap d = drumSnap.get(di);
            if (perLayer != null) delta = perLayer[di];
            if (editInst) applyDrum(d.in(), d.inP(), u, delta);
            if (editInst && drumGrab == 2 && d.inDur() > 0) d.in().dur = d.inDur() * Math.pow(2, delta);
            for (int i = 0; i < d.notes().size(); i++) {
                Clip n = d.notes().get(i);
                boolean mine = inHit.contains(n);
                if (!editInst && !mine) continue;
                if (drumGrab >= 100) {   // the layer's level: the instrument takes it and its notes keep their ratio to it
                    double b = d.noteP().get(i)[P_LEVEL], ib = d.inP()[P_LEVEL];
                    n.p[P_LEVEL] = !editInst || ib < 1e-6 ? u : Math.min(1, b * u / ib);
                } else applyDrum(n, d.noteP().get(i), u, delta);
                if (drumGrab == 2) {
                    n.dur = Math.max(0.005, d.noteDur()[i] * Math.pow(2, delta));
                    if (mine) lastNoteLen.put(n.name, n.dur);
                }
            }
        }
        markEdit();
    }
    /** A strip edit on one clip (an instrument or a note) from its values when the drag began. */
    void applyDrum(Clip c, double[] b, double u, double v) {
        if (drumGrab >= 100) { c.p[P_LEVEL] = u; return; }
        switch (drumGrab) {
            case 0 -> c.p[P_LEVEL] = Math.max(0, Math.min(1, b[P_LEVEL] * Math.pow(10, v / 20)));
            case 1 -> {   // tune: the pitched layers (noise layers keep their filters: those are tone's)
                if (c.type != NOISE) { PSpec ps = spec(c.type, P_PITCH); c.p[P_PITCH] = Math.max(ps.min(), Math.min(ps.max(), b[P_PITCH] + v)); }
            }
            case 2 -> {   // decay: the decay stage when the layer has one, else its release (the clip lengths follow)
                double f = Math.pow(2, v);
                int di = idxOf(c.type, "decay");
                if (di >= 0 && b[di] > 1e-4) c.p[di] = Math.min(spec(c.type, di).max(), b[di] * f);
                else c.p[P_REL] = Math.min(spec(c.type, P_REL).max(), b[P_REL] * f);
            }
            case 3 -> c.p[P_CUT] = Math.max(0, Math.min(1, b[P_CUT] + v));
            default -> { }
        }
    }
    void releaseDrum() {
        if (drumGrab >= 0 && !drumSnap.isEmpty()) auditionHit(drumHitGrab);
        drumGrab = -1; drumVal = 0; drumSnap.clear();
    }
    void paintDrumStrip(Graphics2D g, List<Clip> hit) {
        Clip head = hit.get(0);
        g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        FontMetrics fm = g.getFontMetrics();
        String hn = drumHead(head.name);
        String where = hasTempo() ? "at " + barBeat(head.start) : String.format(Locale.ROOT, "at %.2fs", head.start);
        String title = String.format(Locale.ROOT, "%s  %s · %d layers · track %d · %s   ", hn, drummy(hn) ? "drum hit" : "layered note", hit.size(), head.track + 1, where);
        int x = 14;
        g.setColor(TYPE_COLORS[head.type]);
        g.drawString(title, x, panelY() + 16);
        x += fm.stringWidth(title);
        String tgt = editInst ? "[ edits → the instruments, every hit ]" : "[ edits → this hit only ]";
        g.setColor(editInst ? new Color(255, 200, 120) : new Color(255, 140, 60));
        g.drawString(tgt, x, panelY() + 16);
        editTgtRect = new Rectangle(x - 2, panelY() + 3, fm.stringWidth(tgt) + 4, 17);
        g.setColor(Color.GRAY);
        g.drawString("  shift+I flips", x + fm.stringWidth(tgt), panelY() + 16);
        // macros: the offset from the reference, a tick at 0
        Clip hin = instOf(head);
        String ref = hin != null && refFromBank(hin) ? "the bank's " + shortDrum(hn) : hn + " as first shown";
        for (int k = 0; k < MACROS.length; k++) {
            Rectangle r = drumRect(0, k);
            double[] rg = MACRO_RANGE[k];
            boolean on = dragMode == DR_DRUM && drumGrab == k;
            double v = on ? drumVal : macroNow(k, hit), vc = Math.max(rg[0], Math.min(rg[1], v));
            int x0 = r.x + 1 + (int) ((0 - rg[0]) / (rg[1] - rg[0]) * (r.width - 2)), xv = r.x + 1 + (int) ((vc - rg[0]) / (rg[1] - rg[0]) * (r.width - 2));
            boolean moved = Math.abs(v) > (k == 0 ? 0.05 : k == 1 ? 0.05 : k == 2 ? 0.01 : 0.004);
            g.setColor(moved ? new Color(255, 200, 120) : Color.GRAY);
            g.drawString(MACROS[k], r.x - 92, r.y + 11);
            if (moved) g.fillOval(r.x - 9, r.y + 4, 5, 5);
            g.setColor(Color.GRAY);
            g.drawRect(r.x, r.y, r.width, r.height);
            g.setColor(new Color(255, 200, 120, 150));
            g.fillRect(Math.min(x0, xv), r.y + 1, Math.max(1, Math.abs(xv - x0)), r.height - 1);
            g.setColor(new Color(120, 200, 255));
            g.drawLine(x0, r.y - 3, x0, r.y + r.height + 3);   // the reference
            String vs = macroText(k, v, hit);
            int vx = r.x + r.width - fm.stringWidth(vs) - 4, fa = Math.min(x0, xv), fb = Math.max(x0, xv) + 1;
            Shape sc = g.getClip();
            g.clipRect(fa, r.y - 2, fb - fa, r.height + 4);
            g.setColor(Color.BLACK);
            g.drawString(vs, vx, r.y + 11);
            g.setClip(sc);
            java.awt.geom.Area rest = new java.awt.geom.Area(new Rectangle(r.x - 2, r.y - 2, r.width + 8, r.height + 4));
            rest.subtract(new java.awt.geom.Area(new Rectangle(fa, r.y - 2, fb - fa, r.height + 4)));
            g.clip(rest);
            g.setColor(Color.LIGHT_GRAY);
            g.drawString(vs, vx, r.y + 11);
            g.setClip(sc);
        }
        g.setColor(new Color(110, 110, 110));
        Rectangle m4 = drumRect(0, MACROS.length);
        g.drawString("blue tick = 0: " + ref, m4.x - 92, m4.y + 11);
        g.drawString("dbl-click: back to it", m4.x - 92, m4.y + 33);
        g.drawString("r-click: type, reset all", m4.x - 92, m4.y + 55);
        // layers
        for (int j = 0; j < hit.size(); j++) {
            Clip c = hit.get(j);
            Rectangle r = drumRect(1, j), nr = drumNameRect(j);
            Color tc = TYPE_COLORS[c.type];
            String nm = j == 0 ? shortDrum(c.name) : c.name.startsWith(hn + "_") ? "+" + c.name.substring(hn.length() + 1) : c.name;
            g.setColor(tc);
            Shape c0 = g.getClip();
            g.clipRect(nr.x, nr.y - 4, nr.width, nr.height + 8);
            g.drawString(nm, nr.x, r.y + 11);
            g.setClip(c0);
            g.setColor(new Color(tc.getRed(), tc.getGreen(), tc.getBlue(), 90));
            g.drawLine(nr.x, r.y + 14, nr.x + Math.min(nr.width - 4, fm.stringWidth(nm)), r.y + 14);
            g.setColor(Color.GRAY);
            g.drawRect(r.x, r.y, r.width, r.height);
            double u = Math.max(0, Math.min(1, c.p[P_LEVEL]));
            g.setColor(new Color(tc.getRed(), tc.getGreen(), tc.getBlue(), 170));
            g.fillRect(r.x + 1, r.y + 1, (int) (u * (r.width - 2)), r.height - 1);
            Clip in = instOf(c);
            if (in != null && overrides(c, in, P_LEVEL)) {
                g.setColor(new Color(255, 160, 60));
                g.fillOval(r.x - 9, r.y + 4, 5, 5);
                int xi = r.x + 1 + (int) (Math.max(0, Math.min(1, in.p[P_LEVEL])) * (r.width - 2));
                g.drawLine(xi, r.y - 2, xi, r.y + r.height + 2);
            }
            String vs = String.format(Locale.ROOT, "%s %.2f", TYPE_NAMES[c.type], c.p[P_LEVEL]);
            int vx = r.x + r.width - fm.stringWidth(vs) - 4, fx = r.x + 1 + (int) (u * (r.width - 2));
            Shape sc = g.getClip();
            g.clipRect(r.x, r.y - 2, fx - r.x, r.height + 4);
            g.setColor(Color.BLACK);
            g.drawString(vs, vx, r.y + 11);
            g.setClip(sc);
            g.clipRect(fx, r.y - 2, r.x + r.width - fx + 4, r.height + 4);
            g.setColor(Color.LIGHT_GRAY);
            g.drawString(vs, vx, r.y + 11);
            g.setClip(sc);
        }
        g.setColor(new Color(110, 110, 110));
        Rectangle l0 = drumRect(1, hit.size());
        g.drawString("level per layer · click a name:", l0.x - 92, l0.y + 11);
        g.drawString("its own sliders (alt-click", l0.x - 92, l0.y + 33);
        g.drawString("a layer on the timeline too)", l0.x - 92, l0.y + 55);
    }

    void setSpec(int pad, String spec) {
        pushUndo("");
        if (pad < 0) { jamKeys = spec; centerKeys(); toast("the keys play " + specLabel(spec) + " · A = " + midiName(jamC)); }
        else { pads[pad] = spec; toast("pad " + PAD_CHARS.charAt(pad) + " plays " + specLabel(spec)); }
        markQuietEdit();
    }
    /** What a pad holds to play the whole of `unit`: its head and every layer, head first. */
    String unitSpec(String unit) { return String.join("+", unitNames(unit, insts.keySet())); }
    /** A pad takes a drum of the bank: its instruments join the project (those it lacks) and the pad plays them all. */
    void padFromBank(int pad, String head, LinkedHashMap<String, Clip> bank) {
        pushUndo("");
        if (!ensureUnit(head, bank)) { toast(head + " is not in the bank"); return; }
        for (String n : unitNames(head, bank.keySet())) if (!insts.containsKey(n)) insts.put(n, copyClip(bank.get(n)));   // a layer the project lacked
        refreshKits();
        offerHot(head);
        pads[pad] = unitSpec(head);
        markEdit();
        toast("pad " + PAD_CHARS.charAt(pad) + " plays " + specLabel(pads[pad]));
    }
    /** A pad's menu (pad -1: the keys): the instrument it plays (a drum whole, with its layers), a drum from the bank,
     *  a swap of the notes already written, layers on top, a single layer alone, the bank's kit. */
    void padMenu(int pad, int x, int y) { pop(padMenuOf(pad, x, y), this, x, y); }
    JPopupMenu padMenuOf(int pad, int x, int y) {
        String cur = pad < 0 ? jamKeys : pads[pad];
        JPopupMenu m = new JPopupMenu();
        JMenuItem hd = new JMenuItem(pad < 0 ? "the keys (A … ') play:" : "pad " + PAD_CHARS.charAt(pad) + " plays:");
        hd.setEnabled(false);
        m.add(hd);
        if (insts.isEmpty()) { JMenuItem e = new JMenuItem("no instruments in this project yet"); e.setEnabled(false); m.add(e); }
        List<String> layers = cur == null ? List.of() : Arrays.asList(cur.split("\\+"));
        // whole instruments: a drum (or any layered instrument) is one entry and comes with every layer
        JMenu one = new SubMenu("a single layer on its own");
        for (String n : insts.keySet()) {
            if (!n.equals(swapUnit(n))) { one.add(item(n + "  (" + TYPE_NAMES[insts.get(n).type] + ")", () -> setSpec(pad, n))); continue; }
            String sp = unitSpec(n);
            int k = sp.split("\\+").length;
            if (k > 1) one.add(item(n + "  (" + TYPE_NAMES[insts.get(n).type] + ", without its layers)", () -> setSpec(pad, n)));
        }
        byKind(m::add, units(insts), insts, n -> {
            JCheckBoxMenuItem it = new JCheckBoxMenuItem(unitLabel(n, insts), unitSpec(n).equals(cur));
            it.addActionListener(ev -> setSpec(pad, unitSpec(n)));
            return it;
        }, cur == null ? null : swapUnit(layers.get(0)));
        LinkedHashMap<String, Clip> bank = loadBank();
        LinkedHashMap<String, List<String>> bkits = bankDrumsByKit(bank, bankKits());
        if (pad >= 0 && !bkits.isEmpty()) {   // a drum straight from the bank: it joins the project, layers and all
            JMenu bm = new SubMenu("a drum from the bank");
            for (var e : bkits.entrySet()) {
                JMenu km = new SubMenu(e.getKey() + (e.getKey().endsWith("drums") ? "" : " kit"));
                for (String h : e.getValue()) {
                    int k = drumNames(h, bank.keySet()).size();
                    km.add(item(shortDrum(h) + (k > 1 ? "  (" + k + " layers)" : "") + (insts.containsKey(h) ? "  · in the project" : ""), () -> padFromBank(pad, h, bank)));
                }
                bm.add(km);
            }
            m.add(bm);
        }
        if (cur != null) {
            String from = swapUnit(layers.get(0));
            int notes = unitNotes(from, null).size();
            if (pad >= 0 && notes > 0) m.add(swapTargets("swap every " + from + " already written (" + notes + " notes) for", from, null, bank));
            m.addSeparator();
            JMenu lay = new SubMenu("layer on top of " + specLabel(cur));
            byKind(lay::add, insts.keySet().stream().filter(n -> !layers.contains(n)).toList(), insts, n -> item(n, () -> setSpec(pad, cur + "+" + n)), null);
            m.add(lay);
            if (layers.size() > 1) {
                JMenu rm = new SubMenu("take a layer off");
                for (String n : layers) rm.add(item(n, () -> setSpec(pad, String.join("+", layers.stream().filter(s -> !s.equals(n)).toList()))));
                m.add(rm);
            }
            if (pad >= 0) m.add(item("empty this pad", () -> setSpec(pad, null)));
        }
        if (one.getItemCount() > 0) m.add(one);
        m.addSeparator();
        if (!drumsInSong().isEmpty()) m.add(item("match the rows to the song's drums, in the tracks' order", this::matchPads));
        if (bkits.size() <= 1) m.add(item("fill the pads with the bank's drum kit (replaces them)", this::kitFromBank));
        else {
            JMenu fk = new SubMenu("fill the pads with a kit from the bank (replaces them)");
            for (var e : bkits.entrySet()) fk.add(item(e.getKey() + " kit  (" + e.getValue().size() + " drums)", () -> kitFromBank(e.getKey())));
            m.add(fk);
        }
        m.add(item("add instruments from the bank…  (ctrl+I)", () -> showInstrumentMenu(this, x, y)));
        return m;
    }

    void toggleJam() {
        if (benchOn) { toast("jam mode plays the timeline's instruments — H switches back"); return; }
        if (jamOn) {
            stopRec();
            releaseAllKeys();
            jamOn = false;
            toast("jam mode off — the keys are shortcuts again");
            return;
        }
        autoPads(); autoKeys();
        jamOn = true;
        keysDown.clear(); relPending.clear();
        int n = 0;
        for (String p : pads) if (p != null) n++;
        toast(n == 0 && jamKeys == null ? "jam mode · no instruments yet: r-click a pad → fill the pads with the bank's drum kit"
                : "jam mode · pads Z X C V B N M , . / · keys A–' · shift: ghost · R records · ESC leaves");
    }

    /** One note of an instrument for a hit: its pitch, its length, ghosted or not. */
    Clip jamNote(Clip in, double pitch, double len, boolean ghost) {
        Clip c = twin(in);
        c.seed = uiRng.nextLong(); c.start = 0; c.dur = len; c.track = 0;
        PSpec ps = spec(c.type, P_PITCH);
        c.p[P_PITCH] = Math.max(ps.min(), Math.min(ps.max(), pitch));
        if (ghost) c.p[P_LEVEL] = c.p[P_LEVEL] * GHOST;
        return c;
    }
    /** A pad note's length and pitch: what its notes were last stretched / tuned to, else the instrument's own. */
    double padLen(Clip in) { Double ll = lastNoteLen.get(in.name); return ll != null ? ll : in.dur > 0 ? in.dur : hasTempo() ? beatS() / 2 : 0.25; }
    double padPitch(Clip in) { Double lp = lastPitch.get(in.name); return lp != null ? lp : in.p[P_PITCH]; }
    boolean recording() { return recOn && playing && !benchOn; }

    void hitPad(int i, boolean ghost, long when) {
        List<Clip> ls = specInsts(pads[i]);
        if (ls.isEmpty()) { toast("pad " + PAD_CHARS.charAt(i) + " plays nothing yet — right-click it in the bar above to pick an instrument"); return; }
        padFlash[i] = System.currentTimeMillis();
        double at = recording() ? recTime(when) : 0;
        int tr = recording() ? padTrack(ls) : 0;
        for (Clip in : ls) {
            Clip c = jamNote(in, padPitch(in), padLen(in), ghost);
            jamQ.add(new JamHit(c, false));
            if (recording()) record(twin(c), at, tr);
        }
    }
    void keyDown(int kc, int semi, boolean ghost, long when) {
        List<Clip> ls = specInsts(jamKeys);
        if (ls.isEmpty()) { toast("the keys play nothing yet — ↑ ↓ or click the keys box above to pick an instrument"); return; }
        keysFlash = System.currentTimeMillis();
        Clip lead = ls.get(0);
        double shift = jamC + semi - (lead.p[P_PITCH] + pitchOffset(lead));   // every layer moves by the same interval
        double at = recording() ? recTime(when) : 0;
        int tr = recording() ? padTrack(ls) : 0;
        ArrayList<Clip> live = new ArrayList<>(), rec = new ArrayList<>();
        for (Clip in : ls) {
            if (strikeInst(in)) {   // a strike layer sounds its own length, however long the key is held
                Clip c = jamNote(in, in.p[P_PITCH] + shift, in.dur, ghost);
                jamQ.add(new JamHit(c, false));
                if (recording()) record(twin(c), at, tr);
                continue;
            }
            Clip c = jamNote(in, in.p[P_PITCH] + shift, Math.max(padLen(in), 0.3), ghost);
            jamQ.add(new JamHit(c, true));
            live.add(c);
            if (recording()) rec.add(record(twin(c), at, tr));
        }
        heldLive.put(kc, live);
        if (!rec.isEmpty()) { heldRec.put(kc, rec); heldWhen.put(kc, when); }
    }
    /** A key let go: its sound releases, and a note it was recording gets the length it was held (plus the release). */
    void releaseKey(int kc, long when) {
        keysDown.remove(kc);
        List<Clip> live = heldLive.remove(kc);
        if (live != null) jamRelQ.addAll(live);
        List<Clip> rec = heldRec.remove(kc);
        Long w0 = heldWhen.remove(kc);
        if (rec != null && w0 != null) {
            double held = Math.max(0.02, (when - w0) / 1000.0);
            for (Clip c : rec) c.dur = held + Math.max(0.01, c.p[P_REL]);
            markEdit();
        }
    }
    void releaseAllKeys() {
        long now = System.currentTimeMillis();
        for (Integer k : new ArrayList<>(keysDown)) releaseKey(k, now);
        for (Integer k : new ArrayList<>(heldLive.keySet())) releaseKey(k, now);
        keysDown.clear(); relPending.clear();
    }
    void handleKeyRelease(KeyEvent e) {
        int kc = e.getKeyCode();
        if (!keysDown.contains(kc)) return;
        relPending.put(kc, e.getWhen());
        javax.swing.Timer t = new javax.swing.Timer(25, ev -> { Long w = relPending.remove(kc); if (w != null) releaseKey(kc, w); });
        t.setRepeats(false);
        t.start();
    }

    /** Where the listener was in the timeline when a key event happened: the audio thread's last measurement carried
     *  forward to the event's time, less the offset, folded into the loop region (the engine wraps before the ear). */
    double recTime(long when) {
        double t = heardPos + (when - heardAt) / 1000.0 - jamOffMs / 1000.0;
        if (loopRegion()) {
            double len = loopB - loopA;
            while (t < loopA) t += len;
            while (t >= loopB) t -= len;
        }
        return Math.max(0, t);
    }
    /** The step a recording quantizes to and the step grid shows: the grid when it is a beat or finer, else 1/16. */
    double stepS() { return !hasTempo() ? 0.125 : gridIdx >= 2 ? gridS(gridIdx) : beatS() / 4; }
    /** A hit for the timeline: onto the grid (if quantizing), onto its instrument's track, and into the pass waiting
     *  for the loop to come round. The first hit of a pass takes an undo step, so ctrl+Z takes back a pass. */
    Clip record(Clip c, double t) { return record(c, t, -1); }
    /** ... onto track `tr` (a pad's or the keys' hit: every layer on one track); -1: its instrument's own. */
    Clip record(Clip c, double t, int tr) {
        int waits = 0;
        if (recQuant && hasTempo()) {
            double q = stepS(), base = loopRegion() ? loopA : 0;
            t = base + Math.round((t - base) / q) * q;
            if (loopRegion() && t >= loopB - 1e-9) {   // just ahead of the downbeat: it belongs to the top of the loop
                t = loopA;
                // the engine runs ahead of the ear: if it hasn't wrapped yet, the coming wrap would play this note a few
                // ms after the hit you just heard; let that pass go by
                if (playPos > loopA + (loopB - loopA) / 2) waits = 1;
            }
        }
        c.start = t;
        c.track = tr >= 0 ? tr : trackFor(c.name);
        if (undoPass != passSeq) { pushUndo(""); undoPass = passSeq; }
        synchronized (lock) { pending.add(new Pending(c, waits)); }
        recCount++;
        markEdit();
        return c;
    }
    /** Where an instrument's notes go: the track already holding most of them, else the first empty track. */
    int trackFor(String name) {
        String h = drumHead(name);
        if (h != null && !h.equals(name)) {   // a drum's layer goes where its head's notes are
            boolean any;
            synchronized (lock) { any = clips.stream().anyMatch(c -> c.name.equals(h)) || pending.stream().anyMatch(p -> p.c.name.equals(h)); }
            if (any) name = h;
        }
        int[] n = new int[TRACKS];
        boolean[] used = new boolean[TRACKS];
        synchronized (lock) {
            for (Clip c : clips) { used[c.track] = true; if (c.name.equals(name)) n[c.track]++; }
            for (Pending p : pending) { used[p.c.track] = true; if (p.c.name.equals(name)) n[p.c.track]++; }
        }
        int best = -1;
        for (int i = 0; i < TRACKS; i++) if (n[i] > 0 && (best < 0 || n[i] > n[best])) best = i;
        if (best >= 0) return best;
        for (int i = 0; i < TRACKS; i++) if (!used[i]) return i;
        return selTrack;
    }
    /** Where a hit of a pad (or the keys) goes, every layer of it on ONE track whatever order the pad lists them in:
     *  the track holding most of its first instrument's notes, else most of any of its instruments', else where
     *  trackFor sends the first (its head's track, or the first empty one). */
    int padTrack(List<Clip> ls) {
        Set<String> all = new HashSet<>();
        for (Clip in : ls) all.add(in.name);
        for (Set<String> want : List.of(Set.of(ls.get(0).name), all)) {
            int[] n = new int[TRACKS];
            synchronized (lock) {
                for (Clip c : clips) if (want.contains(c.name)) n[c.track]++;
                for (Pending p : pending) if (want.contains(p.c.name)) n[p.c.track]++;
            }
            int best = -1;
            for (int i = 0; i < TRACKS; i++) if (n[i] > 0 && (best < 0 || n[i] > n[best])) best = i;
            if (best >= 0) return best;
        }
        return trackFor(ls.get(0).name);
    }
    /** The audio thread, as the loop wraps (under `lock`): the waiting notes join the timeline. */
    boolean commitPass() {
        boolean any = false;
        for (Iterator<Pending> it = pending.iterator(); it.hasNext(); ) {
            Pending p = it.next();
            if (p.waits-- > 0) continue;
            clips.add(p.c); it.remove(); any = true;
        }
        return any;
    }
    /** Not recording and not looping any more: whatever still waits joins now. */
    void flushPending() {
        if (recording() || (playing && loopOn)) return;
        int n;
        synchronized (lock) { n = pending.size(); for (Pending p : pending) clips.add(p.c); pending.clear(); }
        if (n > 0) markEdit();
    }
    List<Clip> pendingClips() {
        synchronized (lock) { ArrayList<Clip> out = new ArrayList<>(); for (Pending p : pending) out.add(p.c); return out; }
    }
    void startRec() {
        if (!hasTempo()) { toast("recording needs a tempo (ctrl+T), so the loop and the grid are bars"); return; }
        if (!loopRegion()) {
            double b0 = Math.floor(playPos / barS() + 1e-9) * barS();
            setLoopRegion(b0, b0 + 2 * barS());
        }
        loopOn = true;
        boolean click = !metronome;
        metronome = true;
        recOn = true; recCount = 0; undoPass = -1;
        if (!playing || playPos < loopA || playPos >= loopB) { seekTo = loopA; playing = true; }
        toast("● recording " + barBeat(loopA) + " – " + barBeat(loopB) + " (" + beatsLen(loopB - loopA) + ")" + (click ? " · click on (ctrl+M)" : "")
              + " · quantize " + (recQuant ? gridName(stepIdx()) : "off") + " · R stops");
    }
    void stopRec() {
        if (!recOn) return;
        long now = System.currentTimeMillis();
        for (Integer k : new ArrayList<>(heldRec.keySet())) {   // held keys finish their notes now
            List<Clip> rec = heldRec.remove(k);
            Long w0 = heldWhen.remove(k);
            if (rec != null && w0 != null) for (Clip c : rec) c.dur = Math.max(0.02, (now - w0) / 1000.0) + Math.max(0.01, c.p[P_REL]);
        }
        recOn = false;
        flushPending();
        toast("recording stopped · " + recCount + " note" + (recCount == 1 ? "" : "s") + " this take · ctrl+Z takes back the last pass");
    }
    /** The grid index the step size corresponds to (for its name). */
    int stepIdx() { return gridIdx >= 2 ? gridIdx : 5; }
    void cycleKeys(int d) {
        ArrayList<String> ns = new ArrayList<>(insts.keySet().stream().filter(n -> n.equals(swapUnit(n))).toList());   // layers come with their head
        if (ns.isEmpty()) { toast("no instruments yet — ctrl+I adds some from the bank"); return; }
        String head = jamKeys != null ? swapUnit(jamKeys.split("\\+")[0]) : null;
        int i = head != null ? ns.indexOf(head) : -1;
        i = Math.floorMod(i + d, ns.size());
        releaseHeldKeys();
        jamKeys = unitSpec(ns.get(i));
        centerKeys();
        markQuietEdit();
        toast("the keys play " + specLabel(jamKeys) + " · A = " + midiName(jamC) + " · - = octave");
    }
    void shiftKeys(int d) {
        releaseHeldKeys();
        jamC = Math.max(-33, Math.min(63, jamC + d));
        markQuietEdit();
        toast("A = " + midiName(jamC));
    }
    void releaseHeldKeys() {
        long now = System.currentTimeMillis();
        for (Integer k : new ArrayList<>(heldLive.keySet())) releaseKey(k, now);
    }
    static final Set<Integer> CTRL_THROUGH = Set.of(KeyEvent.VK_Z, KeyEvent.VK_Y, KeyEvent.VK_M, KeyEvent.VK_T, KeyEvent.VK_I, KeyEvent.VK_A,
            KeyEvent.VK_C, KeyEvent.VK_V, KeyEvent.VK_X, KeyEvent.VK_Q, KeyEvent.VK_L, KeyEvent.VK_P, KeyEvent.VK_UP, KeyEvent.VK_DOWN, KeyEvent.VK_CONTROL);
    /** Jam mode's keys; false lets the key through to the ordinary bindings (ctrl shortcuts, ENTER, page keys). */
    boolean jamKey(KeyEvent e) {
        int kc = e.getKeyCode();
        if (e.isAltDown() || e.isMetaDown()) return true;
        if (e.isControlDown()) return !CTRL_THROUGH.contains(kc);   // the timeline's real ctrl shortcuts (undo, click, tempo ...)
        if (kc == KeyEvent.VK_ENTER || kc == KeyEvent.VK_PAGE_UP || kc == KeyEvent.VK_PAGE_DOWN || kc == KeyEvent.VK_SHIFT) return false;
        if (relPending.remove(kc) != null) return true;   // Linux's auto-repeat: a release and a press with no gap; still held
        if (!keysDown.add(kc)) return true;               // the OS repeating a held key
        boolean shift = e.isShiftDown();
        long when = e.getWhen();
        for (int i = 0; i < NPADS; i++) if (PAD_KEYS[i] == kc) { hitPad(i, shift, when); return true; }
        for (int i = 0; i < PIANO_KEYS.length; i++) if (PIANO_KEYS[i] == kc) { keyDown(kc, i, shift, when); return true; }
        switch (kc) {
            case KeyEvent.VK_ESCAPE -> toggleJam();
            case KeyEvent.VK_SPACE -> { if (shift) { keysDown.remove(kc); return false; } if (recOn) stopRec(); togglePlay(); }
            case KeyEvent.VK_R -> { if (recOn) stopRec(); else startRec(); }
            case KeyEvent.VK_Q -> { recQuant = !recQuant; toast(recQuant ? "recording quantizes to " + gridName(stepIdx()) + " (G-size: the grid box above)" : "recording keeps your timing as played"); }
            case KeyEvent.VK_MINUS -> shiftKeys(-12);
            case KeyEvent.VK_EQUALS -> shiftKeys(12);
            case KeyEvent.VK_UP -> cycleKeys(-1);
            case KeyEvent.VK_DOWN -> cycleKeys(1);
            default -> { }
        }
        return true;
    }

    /** The bar above the tracks in jam mode (in place of the palette and the buttons). */
    Rectangle padRect(int i) { return new Rectangle(12 + i * 58, paletteY(), 55, 24); }
    Rectangle[] jamBar() {
        int x = 12 + NPADS * 58 + 4;
        return new Rectangle[]{new Rectangle(x, paletteY(), 214, 24), new Rectangle(x + 220, paletteY(), 74, 24),
                               new Rectangle(x + 300, paletteY(), 96, 24), new Rectangle(x + 402, paletteY(), 104, 24)};
    }
    void paintJamBar(Graphics2D g, int w) {
        long now = System.currentTimeMillis();
        g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
        for (int i = 0; i < NPADS; i++) {
            Rectangle r = padRect(i);
            List<Clip> ls = specInsts(pads[i]);
            Color tc = ls.isEmpty() ? Color.DARK_GRAY : TYPE_COLORS[ls.get(0).type];
            long dt = now - padFlash[i];
            int fl = dt < 160 ? (int) (150 * (1 - dt / 160.0)) : 0;
            g.setColor(new Color(tc.getRed(), tc.getGreen(), tc.getBlue(), 26 + fl));
            g.fillRect(r.x, r.y, r.width, r.height);
            g.setColor(new Color(tc.getRed(), tc.getGreen(), tc.getBlue(), ls.isEmpty() ? 90 : 170));
            g.drawRect(r.x, r.y, r.width, r.height);
            String nm = ls.isEmpty() ? "·" : shortDrum(ls.get(0).name) + (ls.size() > 1 ? "+" : "");
            String lb = PAD_CHARS.charAt(i) + " " + (nm.length() > 6 ? nm.substring(0, 5) + "…" : nm);
            g.setColor(ls.isEmpty() ? Color.GRAY : Color.LIGHT_GRAY);
            Shape pc0 = g.getClip();
            g.clipRect(r.x + 1, r.y, r.width - 2, r.height);
            g.drawString(lb, r.x + 4, r.y + 16);
            g.setClip(pc0);
        }
        Rectangle[] rs = jamBar();
        String[] lb = {"♪ keys: " + (jamKeys == null ? "— (click)" : specLabel(jamKeys)) + " · A=" + midiName(jamC),
                       recOn ? "● REC " + recCount : "○ rec R",
                       "Q " + (recQuant ? "grid " + gridName(stepIdx()) : "free"),
                       "◀ leave (ESC)"};
        for (int i = 0; i < rs.length; i++) {
            Rectangle r = rs[i];
            boolean flash = i == 0 && now - keysFlash < 160;
            g.setColor(i == 1 && recOn ? new Color(110, 20, 20) : flash ? new Color(60, 70, 66) : new Color(40, 40, 40));
            g.fillRect(r.x, r.y, r.width, r.height);
            g.setColor(i == 1 && recOn ? new Color(255, 90, 90) : new Color(90, 255, 190, 150));
            g.drawRect(r.x, r.y, r.width, r.height);
            g.setColor(i == 1 && recOn ? Color.WHITE : Color.LIGHT_GRAY);
            Shape c0 = g.getClip();
            g.clipRect(r.x, r.y, r.width, r.height);
            g.drawString(lb[i], r.x + 6, r.y + 16);
            g.setClip(c0);
        }
        g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
    }
    boolean jamBarClick(MouseEvent e, int mx, int my) {
        for (int i = 0; i < NPADS; i++)
            if (padRect(i).contains(mx, my)) {
                if (SwingUtilities.isRightMouseButton(e) || specInsts(pads[i]).isEmpty()) padMenu(i, mx, my);
                else hitPad(i, e.isShiftDown(), e.getWhen());
                return true;
            }
        Rectangle[] rs = jamBar();
        if (rs[0].contains(mx, my)) { padMenu(-1, rs[0].x, rs[0].y + 26); return true; }
        if (rs[1].contains(mx, my)) { if (recOn) stopRec(); else startRec(); return true; }
        if (rs[2].contains(mx, my)) {
            if (SwingUtilities.isRightMouseButton(e)) { recQuant = !recQuant; return true; }
            if (!recQuant) { recQuant = true; return true; }
            if (hasTempo()) { gridIdx = gridIdx < 2 || gridIdx >= GRID_BEATS.length - 1 ? 2 : gridIdx + 1; snapOn = true; toast("quantize / step " + gridName(gridIdx) + " · r-click: free timing"); }
            return true;
        }
        if (rs[3].contains(mx, my)) { toggleJam(); return true; }
        return my >= paletteY() && my < paletteY() + 24;   // the rest of the bar does nothing (the buttons are hidden)
    }

    // ---- the step grid (ctrl+G): the pads as rows of cells, a drum machine's view of the timeline
    /** ctrl+G shows the pads as rows in place of the tracks, time across on the timeline's own ruler, zoom and loop;
     *  each cell is a step of the grid (G; finer than a beat, else 1/16). Click a cell: a hit of the pad's instrument(s)
     *  on its track, at the instrument's length and pitch; click a hit: it goes. Drag paints (or erases) along a row
     *  and across rows. shift-click a hit cycles it normal → ghost → accent (when the level has room) → normal. A row's name:
     *  click to hear it, right-click to pick what it plays. A cell shows any note of the pad's first instrument that
     *  starts in it, whatever track it is on; notes waiting to join from a recording show dim. A hit goes to ONE
     *  track, all its layers (padTrack), and erasing or ghosting a cell takes the whole hit, also layers the pad
     *  doesn't list (wholeHits). */
    boolean stepsOn = false;
    static final int DR_STEP = 31;
    int stepPaint = 0, stepRow = -1;
    long stepCell = Long.MIN_VALUE;
    boolean inSteps() { return stepsOn && !benchOn && !inRoll(); }
    int stepRowH() { return Math.max(16, tracksH() / NPADS); }
    void toggleSteps() {
        if (benchOn) { toast("the step grid is a timeline view — H switches back"); return; }
        if (inSteps()) { stepsOn = false; toast("timeline"); return; }
        rollTrack = -1;
        autoPads();
        int lost = seatDrums();
        stepsOn = true;
        toast(!hasTempo() ? "the step grid needs a tempo — ctrl+T"
                : lost > 0 ? lost + (lost == 1 ? " drum with hits has" : " drums with hits have") + " no row: every pad is taken · r-click a row name: match the rows to the song's drums"
                : "step grid · click a cell: hit / clear · drag paints · shift-click: ghost / accent · r-click a row name: its instrument · ctrl+G leaves");
    }
    // The rows are the pads, a list of their own beside the timeline. What keeps the two together (2026-12-22, a song
    // whose kick and snare had left the grid): a drum with hits and no pad takes a free one when the grid opens, a swap of
    // some of a drum's hits leaves its pad alone, undo carries the pads, and matchPads() makes the rows the song's drums.
    /** The drum (or instrument) a pad's first name belongs to; null: an empty pad. */
    String padHead(int i) { return pads[i] == null ? null : swapUnit(pads[i].split("\\+")[0]); }
    int padOf(String unit) { for (int i = 0; i < pads.length; i++) if (unit.equals(padHead(i))) return i; return -1; }
    /** A pad for `unit` if it has none and one is free. False when it is left without. */
    boolean seatDrum(String unit) {
        if (padOf(unit) >= 0) return true;
        for (int i = 0; i < pads.length; i++) if (pads[i] == null) { pads[i] = unitSpec(unit); return true; }
        return false;
    }
    /** The song's drums that have hits, as the timeline shows them: by the track most of theirs are on, then kick, snare … */
    List<String> drumsInSong() {
        LinkedHashMap<String, int[]> n = new LinkedHashMap<>();
        HashMap<String, String> unit = new HashMap<>();
        synchronized (lock) {
            for (Clip c : clips) if (instOf(c) != null) {
                String u = unit.computeIfAbsent(c.name, this::swapUnit);
                if (drummy(u)) n.computeIfAbsent(u, k -> new int[TRACKS])[c.track]++;
            }
        }
        ArrayList<String> out = new ArrayList<>(n.keySet());
        out.sort(Comparator.comparingInt((String u) -> topTrack(n.get(u))).thenComparingInt(SfxLab::padRank));
        return out;
    }
    static int topTrack(int[] n) { int b = -1; for (int i = 0; i < n.length; i++) if (n[i] > 0 && (b < 0 || n[i] > n[b])) b = i; return b; }
    /** Every drum with hits onto a pad while there are free ones; how many are left without. */
    int seatDrums() {
        int lost = 0; String was = Arrays.toString(pads);
        for (String u : drumsInSong()) if (!seatDrum(u)) lost++;
        if (!was.equals(Arrays.toString(pads))) markQuietEdit();
        return lost;
    }
    /** The rows (the pads) become the song's drums in the timeline's order; pads whose drum has no hits go. A pad that
     *  already plays one of them keeps what it was given (layers added or left out). */
    void matchPads() {
        List<String> ds = drumsInSong();
        if (ds.isEmpty()) { toast("no drums with hits in this song"); return; }
        pushUndo("");
        String[] old = pads.clone();
        int[] at = ds.stream().mapToInt(this::padOf).toArray();
        Arrays.fill(pads, null);
        for (int i = 0; i < Math.min(NPADS, ds.size()); i++) pads[i] = at[i] >= 0 ? old[at[i]] : unitSpec(ds.get(i));
        markQuietEdit();
        toast(ds.size() > NPADS ? "the first " + NPADS + " of the song's " + ds.size() + " drums are the rows" : "the rows are the song's " + ds.size() + " drums, in the tracks' order");
    }

    /** The whole instruments none of whose names has a clip in the song. */
    List<String> unusedUnits() {
        HashSet<String> used = new HashSet<>();
        synchronized (lock) { for (Clip c : clips) used.add(c.name); }
        return units(insts).stream().filter(u -> unitNames(u, insts.keySet()).stream().noneMatch(used::contains)).toList();
    }
    /** Of `units`, those whose sound the bank does not hold as it stands here: removed, only undo brings them back. */
    List<String> onlyHere(List<String> units, Map<String, Clip> bank) {
        return units.stream().filter(u -> unitNames(u, insts.keySet()).stream().anyMatch(n -> {
            Clip a = insts.get(n), b = bank.get(n);
            if (b == null || b.type != a.type || !Objects.equals(a.file, b.file) || !SfxFormat.sameCurves(a.curves, b.curves)) return true;
            for (int i = 0; i < a.p.length; i++) if (!sameVal(a.p[i], b.p[i])) return true;
            return false;
        })).toList();
    }
    void removeUnusedAsk() {
        List<String> us = unusedUnits();
        if (us.isEmpty()) { toast("every instrument in this song has notes"); return; }
        List<String> only = onlyHere(us, loadBank());
        String msg = "Remove " + us.size() + " instrument" + (us.size() == 1 ? "" : "s") + " with no notes?\n\n" + wrapNames(us)
                   + (only.isEmpty() ? "" : "\n\nThe bank does not have these as they are here (save them first if you want to keep them):\n" + wrapNames(only));
        if (JOptionPane.showConfirmDialog(this, msg, "Unused instruments", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) removeUnits(us);
    }
    static String wrapNames(List<String> ns) {
        StringBuilder sb = new StringBuilder(); int col = 0;
        for (String n : ns) { if (col > 0) { sb.append(", "); col += 2; } if (col > 70) { sb.append('\n'); col = 0; } sb.append(n); col += n.length(); }
        return sb.toString();
    }
    /** Takes whole instruments out of the song: pads, hotbar slots, chokes and `layers` lines that named them too. */
    void removeUnits(List<String> us) {
        pushUndo("");
        HashSet<String> gone = new HashSet<>();
        for (String u : us) gone.addAll(unitNames(u, insts.keySet()));
        for (int i = 0; i < pads.length; i++) if (pads[i] != null && Arrays.stream(pads[i].split("\\+")).allMatch(gone::contains)) pads[i] = null;
        if (jamKeys != null && Arrays.stream(jamKeys.split("\\+")).allMatch(gone::contains)) jamKeys = null;
        for (int i = 0; i < HOT; i++) if (hotbar[i] != null && gone.contains(hotbar[i])) hotbar[i] = null;
        for (var gr : chokeGroups) gr.removeAll(gone);
        chokeGroups.removeIf(Set::isEmpty);
        projLayerLines.removeIf(l -> { String[] t = l.split("\\s+"); return t.length >= 2 && gone.contains(t[1]); });
        insts.keySet().removeAll(gone);
        if (curInst != null && gone.contains(curInst)) curInst = null;
        refreshLayers();
        markEdit();
        toast(us.size() + " unused instrument" + (us.size() == 1 ? "" : "s") + " removed · ctrl+Z brings them back");
    }
    List<Clip> cellNotes(List<Clip> ls, double t, double step) {
        ArrayList<Clip> out = new ArrayList<>();
        synchronized (lock) {
            for (Clip c : clips)
                if (c.start >= t - 1e-6 && c.start < t + step - 1e-6)
                    for (Clip in : ls) if (c.type == in.type && c.name.equals(in.name)) { out.add(c); break; }
        }
        return out;
    }
    /** A cell's notes with the rest of their hits: a head's note brings the layers that start with it, also the ones
     *  the pad doesn't list (a pad holding the head alone still erases and ghosts the whole drum). A lone layer's
     *  note stays alone, so a pad of one layer edits just that layer. */
    List<Clip> wholeHits(List<Clip> here) {
        LinkedHashSet<Clip> out = new LinkedHashSet<>(here);
        for (Clip c : here) if (c.name.equals(drumHead(c.name))) out.addAll(hitOf(c));
        return new ArrayList<>(out);
    }
    void stepsPress(MouseEvent e, int mx, int my) {
        int row = (my - tracksY()) / stepRowH();
        if (row < 0 || row >= NPADS) return;
        List<Clip> ls = specInsts(pads[row]);
        if (mx < tlX() || ls.isEmpty()) {
            if (SwingUtilities.isRightMouseButton(e) || ls.isEmpty()) padMenu(row, mx, my);
            else hitPad(row, e.isShiftDown(), e.getWhen());
            return;
        }
        if (!hasTempo()) { toast("the step grid needs a tempo — ctrl+T"); return; }
        double step = stepS();
        long k = (long) Math.floor(tOf(mx) / step + 1e-9);
        List<Clip> here = cellNotes(ls, k * step, step);
        pushUndo("");
        if (e.isShiftDown() && !here.isEmpty()) { cycleAccent(wholeHits(here)); return; }
        stepPaint = here.isEmpty() && !SwingUtilities.isRightMouseButton(e) ? 1 : -1;
        stepRow = row; stepCell = k;
        applyStep(row, k);
        dragMode = DR_STEP;
    }
    void stepsDrag(int mx, int my) {
        int row = Math.max(0, Math.min(NPADS - 1, (my - tracksY()) / stepRowH()));
        long k = (long) Math.floor(tOf(mx) / stepS() + 1e-9);
        if (k == stepCell && row == stepRow) return;
        if (row == stepRow)   // along a row: every cell passed over, however fast the mouse moved
            for (long j = Math.min(stepCell, k); j <= Math.max(stepCell, k); j++) applyStep(row, j);
        else applyStep(row, k);
        stepCell = k; stepRow = row;
    }
    /** One cell under the paint stroke: a hit added (the cell was empty) or every hit in it removed. */
    void applyStep(int row, long k) {
        List<Clip> ls = specInsts(pads[row]);
        if (ls.isEmpty()) return;
        double step = stepS(), t = k * step;
        List<Clip> here = cellNotes(ls, t, step);
        if (stepPaint < 0) {
            if (here.isEmpty()) return;
            here = wholeHits(here);
            synchronized (lock) { clips.removeAll(here); }
            multi.removeAll(here);
            if (here.contains(sel)) sel = null;
            markEdit();
        } else if (here.isEmpty()) {
            int tr = padTrack(ls);
            for (Clip in : ls) {
                Clip c = jamNote(in, padPitch(in), padLen(in), false);
                c.start = t;
                c.track = tr;
                synchronized (lock) { clips.add(c); }
                if (auditionOn && !playing) jamQ.add(new JamHit(twin(c), false));
            }
            padFlash[row] = System.currentTimeMillis();
            markEdit();
        }
    }
    /** shift-click on a hit: normal → ghost → accent (skipped when the instrument is already at full level) → normal. */
    void cycleAccent(List<Clip> here) {
        Clip lead = here.get(0), in = instOf(lead);
        double base = in != null ? in.p[P_LEVEL] : lead.p[P_LEVEL];
        double r = base > 1e-6 ? lead.p[P_LEVEL] / base : 1;
        int state = r < 0.7 ? 1 : r > 1.03 ? 2 : 0;            // 0 normal, 1 ghost, 2 accent
        double f = state == 0 ? GHOST : state == 1 && base < 0.97 ? ACCENT : 1;
        for (Clip c : here) {
            Clip ci = instOf(c);
            double b = ci != null ? ci.p[P_LEVEL] : c.p[P_LEVEL];
            c.p[P_LEVEL] = Math.min(1, b * f);
        }
        markEdit();
        if (auditionOn && !playing) for (Clip c : here) jamQ.add(new JamHit(twin(c), false));
        toast(f == GHOST ? "ghost" : f == ACCENT ? "accent" : "normal");
    }
    void paintSteps(Graphics2D g, int w) {
        int y0 = tracksY(), rh = stepRowH(), x1 = w - 12, hh = NPADS * rh;
        Shape c0 = g.getClip();
        g.clipRect(0, y0, x1, Math.max(hh, tracksH()));
        long now = System.currentTimeMillis();
        // each row's hits by cell: the lead instrument's notes (and the waiting ones, dim)
        double step = stepS();
        ArrayList<HashMap<Long, Clip>> hits = new ArrayList<>(), waiting = new ArrayList<>();
        HashMap<String, Integer> rowOf = new HashMap<>();
        List<List<Clip>> rowInsts = new ArrayList<>();
        for (int i = 0; i < NPADS; i++) {
            hits.add(new HashMap<>()); waiting.add(new HashMap<>());
            List<Clip> ls = specInsts(pads[i]);
            rowInsts.add(ls);
            if (!ls.isEmpty()) rowOf.putIfAbsent(ls.get(0).name + "/" + ls.get(0).type, i);
        }
        List<Clip> shown;
        synchronized (lock) { shown = new ArrayList<>(clips); }
        int[][] onTrack = new int[NPADS][TRACKS];
        for (Clip c : shown) { Integer r = rowOf.get(c.name + "/" + c.type); if (r != null) onTrack[r][c.track]++; if (r != null) hits.get(r).put((long) Math.floor(c.start / step + 1e-6), c); }
        for (Clip c : pendingClips()) { Integer r = rowOf.get(c.name + "/" + c.type); if (r != null) waiting.get(r).put((long) Math.floor(c.start / step + 1e-6), c); }
        g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 10));
        for (int i = 0; i < NPADS; i++) {
            int y = y0 + i * rh;
            List<Clip> ls = rowInsts.get(i);
            g.setColor(i % 2 == 0 ? new Color(14, 14, 14) : new Color(19, 19, 19));
            g.fillRect(tlX(), y, x1 - tlX(), rh);
            long dt = now - padFlash[i];
            g.setColor(dt < 160 ? new Color(90, 255, 190, (int) (40 + 100 * (1 - dt / 160.0))) : new Color(28, 28, 28));
            g.fillRect(2, y + 1, tlX() - 6, rh - 2);
            String nm = ls.isEmpty() ? "·" : shortDrum(ls.get(0).name) + (ls.size() > 1 ? "+" : "");
            g.setColor(ls.isEmpty() ? Color.GRAY : Color.LIGHT_GRAY);
            g.drawString(PAD_CHARS.charAt(i) + " " + (nm.length() > 16 ? nm.substring(0, 15) + "…" : nm), 5, y + rh / 2 + 4);
            int tr = topTrack(onTrack[i]);
            if (!ls.isEmpty()) {   // the timeline track its hits are on (+: and others), or that it has none
                int others = 0; for (int k = 0; k < TRACKS; k++) if (k != tr && onTrack[i][k] > 0) others++;
                String tn = tr < 0 ? "no hits" : "tr" + (tr + 1) + (others > 0 ? "+" : "");
                g.setColor(new Color(105, 105, 105));
                g.drawString(tn, tlX() - 8 - g.getFontMetrics().stringWidth(tn), y + rh / 2 + 4);
            }
        }
        if (!hasTempo()) {
            g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
            g.setColor(Color.GRAY);
            g.drawString("the step grid counts steps of a beat — ctrl+T sets a tempo", tlX() + 20, y0 + 30);
            g.setClip(c0);
            return;
        }
        if (step * pps < 4) {
            g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
            g.setColor(Color.GRAY);
            g.drawString("zoomed out too far to show " + gridName(stepIdx()) + " steps — ctrl+wheel zooms in", tlX() + 20, y0 + 30);
        } else {
            g.clipRect(tlX(), y0, x1 - tlX(), hh);
            double bs = beatS();
            for (long k = (long) Math.floor(scroll / step); ; k++) {
                double t = k * step;
                int x = xOf(t), xn = xOf(t + step);
                if (x > x1) break;
                long beat = (long) Math.floor(t / bs + 1e-6);
                boolean alt = Math.floorMod(beat, 2) == 1;
                int cw = Math.max(1, xn - x - 2);
                for (int i = 0; i < NPADS; i++) {
                    List<Clip> ls = rowInsts.get(i);
                    if (ls.isEmpty()) continue;
                    int y = y0 + i * rh;
                    Clip hc = hits.get(i).get(k), wc = waiting.get(i).get(k);
                    Color tc = TYPE_COLORS[ls.get(0).type];
                    if (hc != null) {
                        double base = ls.get(0).p[P_LEVEL], r = base > 1e-6 ? hc.p[P_LEVEL] / base : 1;
                        int a = r < 0.7 ? 85 : r > 1.03 ? 255 : 190;
                        g.setColor(new Color(tc.getRed(), tc.getGreen(), tc.getBlue(), a));
                        g.fillRect(x + 1, y + 2, cw, rh - 4);
                        if (r > 1.03) { g.setColor(Color.WHITE); g.drawRect(x + 1, y + 2, cw - 1, rh - 5); }
                    } else if (wc != null) {
                        g.setColor(new Color(tc.getRed(), tc.getGreen(), tc.getBlue(), 70));
                        g.fillRect(x + 1, y + 2, cw, rh - 4);
                    } else {
                        g.setColor(alt ? new Color(34, 34, 34) : new Color(44, 44, 44));
                        g.fillRect(x + 1, y + 2, cw, rh - 4);
                    }
                }
            }
            // bars: a brighter line at each bar's start
            for (long b = (long) Math.floor(scroll / barS()); ; b++) {
                int x = xOf(b * barS());
                if (x > x1) break;
                if (x < tlX()) continue;
                g.setColor(new Color(255, 255, 255, 70));
                g.drawLine(x, y0, x, y0 + hh);
            }
        }
        g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        g.setClip(c0);
    }

    // ---- painting
    /** The ruler with a tempo: bar numbers on the bar lines (every 2nd, 4th ... when zoomed out), beat ticks, and
     *  bar.beat labels once the beats are wide enough to read. */
    void paintBeatRuler(Graphics2D g, int w) {
        double bs = beatS(), bpx = bs * pps, barPx = barS() * pps;
        int every = 1;
        while (every * barPx < 36) every *= 2;
        long step = bpx < 8 ? meterNum : 1;   // zoomed far out: only the bar lines
        for (long b = Math.floorDiv((long) Math.floor(scroll / bs), step) * step; ; b += step) {
            boolean down = Math.floorMod(b, meterNum) == 0;
            int x = xOf(b * bs);
            if (x > w - 12) break;
            if (x < tlX()) continue;
            long bar = Math.floorDiv(b, meterNum);
            if (down) {
                g.setColor(new Color(110, 110, 110));
                g.drawLine(x, rulerY() + 2, x, rulerY() + 14);
                if (bar % every == 0) { g.setColor(Color.LIGHT_GRAY); g.drawString(String.valueOf(bar + 1), x + 3, rulerY() + 12); }
            } else {
                g.setColor(new Color(70, 70, 70));
                g.drawLine(x, rulerY() + 8, x, rulerY() + 14);
                if (bpx >= 34) { g.setColor(new Color(100, 100, 100)); g.drawString((bar + 1) + "." + (Math.floorMod(b, meterNum) + 1), x + 3, rulerY() + 12); }
            }
        }
    }
    /** Bar, beat and grid lines across the tracks (drawn over the track backgrounds, under the clips). */
    void paintGridLines(Graphics2D g, int w) {
        if (!hasTempo()) return;
        int y0 = tracksY(), y1 = tracksY() + tracksH();
        double gs = snapOn ? gridS(gridIdx) : 0;
        if (gs > 0 && gs < beatS() - 1e-9 && gs * pps >= 7) {
            g.setColor(new Color(255, 255, 255, 10));
            for (long k = (long) Math.floor(scroll / gs); ; k++) {
                int x = xOf(k * gs);
                if (x > w - 12) break;
                if (x >= tlX()) g.drawLine(x, y0, x, y1);
            }
        }
        double bs = beatS();
        boolean beats = bs * pps >= 8;
        int everyBar = 1;
        while (everyBar * barS() * pps < 9) everyBar *= 2;   // zoomed far out: every 2nd, 4th ... bar line, as the ruler numbers them
        for (long b = (long) Math.floor(scroll / bs); ; b++) {
            boolean down = Math.floorMod(b, meterNum) == 0;
            if (!down && !beats) continue;
            if (down && Math.floorMod(Math.floorDiv(b, meterNum), everyBar) != 0) continue;
            int x = xOf(b * bs);
            if (x > w - 12) break;
            if (x < tlX()) continue;
            g.setColor(down ? new Color(255, 255, 255, 46) : new Color(255, 255, 255, 20));
            g.drawLine(x, y0, x, y1);
        }
    }
    /** The loop region: a band on the ruler, edges down the tracks; dim while looping is off. */
    void paintLoopBand(Graphics2D g, int w) {
        if (!loopRegion() && dragMode != DR_LOOP) return;
        int xa = Math.max(tlX(), xOf(loopA)), xb = Math.min(w - 12, xOf(loopB));
        if (xb <= xa) return;
        int al = loopOn ? 1 : 0;
        g.setColor(new Color(120, 200, 255, al == 1 ? 55 : 22));
        g.fillRect(xa, rulerY(), xb - xa, 6);
        g.setColor(new Color(120, 200, 255, al == 1 ? 200 : 90));
        g.drawLine(xa, rulerY(), xb, rulerY());
        g.setColor(new Color(120, 200, 255, al == 1 ? 70 : 30));
        if (xOf(loopA) >= tlX()) g.drawLine(xOf(loopA), rulerY(), xOf(loopA), tracksY() + tracksH());
        if (xOf(loopB) <= w - 12) g.drawLine(xOf(loopB), rulerY(), xOf(loopB), tracksY() + tracksH());
    }
    /** The parameter panel's first line for a timeline clip; for a note, which instrument and where edits go. */
    /** How far under its level a clip peaks when attack + release outrun it (the envelope is
     *  min(t / attack, (dur - t) / release) ^ 8^env_curve); 0 when it reaches full level. */
    static double shortEnvDb(Clip c) {
        double ar = c.p[P_ATT] + c.p[P_REL];
        if (ar <= c.dur * 1.001 || c.dur <= 0) return 0;
        double peak = Math.pow(Math.min(1, c.dur / ar), Math.pow(8, c.p[idxOf(c.type, "env_curve")]));
        return -20 * Math.log10(Math.max(peak, 1e-6));
    }
    void paintTimelineHeader(Graphics2D g, String pinfo) {
        double sdb = shortEnvDb(sel);
        if (sdb > 0.5) {   // the trap the music notes keep warning about: say it where it happens
            Font f0 = g.getFont();
            g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            g.setColor(new Color(255, 150, 60));
            g.drawString(String.format(Locale.ROOT, "attack + release (%.2fs) outlast the clip (%.2fs): it peaks %.0f dB under its level — lengthen it or shorten the release",
                    sel.p[P_ATT] + sel.p[P_REL], sel.dur, sdb), 14, panelY() + 384);
            g.setFont(f0);
            g.setColor(TYPE_COLORS[sel.type]);
        }
        String where = hasTempo() ? String.format(Locale.ROOT, "at %s  len %s", barBeat(sel.start), beatsLen(sel.dur))
                                  : String.format(Locale.ROOT, "start %.2fs   dur %.2fs", sel.start, sel.dur);
        Clip in = instOf(sel);
        editTgtRect = null;
        int ns = selection().size();
        String grp = ns > 1 ? "[" + ns + " selected] " : "";
        if (in == null) {
            g.drawString(String.format(Locale.ROOT, "%s%s  (%s)   track %d   %s%s%s   key: %s   —  %s", grp,
                    sel.name, TYPE_NAMES[sel.type], sel.track + 1, where, sel.vlink ? "   linked to video" : "", pinfo, KEY_NAMES[sel.keyed],
                    ns > 1 ? "sliders set every selected " + TYPE_NAMES[sel.type] + " clip" : "P previews solo"), 14, panelY() + 16);
            return;
        }
        int own = 0;
        for (int i = 0; i < sel.p.length; i++) if (i != P_PITCH && overrides(sel, in, i)) own++;
        String head = grp + String.format(Locale.ROOT, "%s %s  (%s note · %d in all · %d own value%s)   track %d   %s%s   ",
                sel.name, noteLabel(sel), TYPE_NAMES[sel.type], notesOf(in).size(), own, own == 1 ? "" : "s", sel.track + 1, where,
                sampled(sel) ? pinfo : "");
        String tgt = editInst ? "[ edits → instrument " + in.name + " ]" : "[ edits → this note only ]";
        FontMetrics fm = g.getFontMetrics();
        int x = 14;
        g.drawString(head, x, panelY() + 16);
        x += fm.stringWidth(head);
        g.setColor(editInst ? new Color(255, 200, 120) : new Color(255, 140, 60));
        g.drawString(tgt, x, panelY() + 16);
        editTgtRect = new Rectangle(x - 2, panelY() + 3, fm.stringWidth(tgt) + 4, 17);
        g.setColor(Color.GRAY);
        int hx = x + fm.stringWidth(tgt);
        g.drawString(fitText(fm, "  shift+I flips · orange dot: this note's own value", getWidth() - 14 - hx), hx, panelY() + 16);
    }

    /** Right-click on a slider on the timeline: a note's override can be reset or pushed into its instrument. */
    void timelineSliderMenu(int i, int x, int y) {
        Clip in = instOf(sel);
        if (in == null || i == P_PITCH || !overrides(sel, in, i)) { typeParam(i); return; }
        JPopupMenu m = new JPopupMenu();
        String nm = spec(sel.type, i).name();
        Clip tmp = copyClip(sel); tmp.p[i] = in.p[i];
        m.add(item("type a value…", () -> typeParam(i)));
        m.add(item("reset " + nm + " to the instrument's (" + fmtVal(tmp, i) + ")", () -> resetToInst(sel, i)));
        m.add(item("push " + nm + " = " + fmtVal(sel, i) + " into " + in.name + " (every note following it)", () -> pushToInst(sel, i)));
        pop(m, this, x, y);
    }


    // =====================================================================
    // The bench: a regulator palette (H switches the workbench to it).
    // Layers are clips with no timeline position: every endless layer sounds
    // continuously while the bench plays, one-shot layers fire on the lock /
    // unlock events. Signals from the machine (HARMONIC-REGULATOR.md §4) drive
    // layer params through binds; a signature (a saved layer set for one spell)
    // blends in as the score rises. Bench files use the .sfx line style:
    //   layer id name type dur seed key=value...     dur 0 = endless
    //   range id param lo hi [note...]               the span that sounded good
    //   bind signal id|* param [lo hi] [rel]         rel = added to the layer's own value
    //   palette projects/x.sfx                       (signatures) the palette they belong to
    //   note free text
    // The timeline parser skips all of these, and old clip lines never carry
    // the new tokens, so both directions stay compatible.
    // =====================================================================
    static final Path BENCH_FILE = DIR.resolve("bench.sfx");   // the bench autosaves here, like project.sfx
    static final Path REG_DIR = DIR.resolve("regulator");      // regulator/<family>.sfx: the palette, then one `spell <id>` section per spell (its recipe, lock values, binds)
    static final Path WORKING_DIR = REG_DIR.resolve(".working"); // regulator/.working/<family>.sfx: a loaded family's autosaved working copy (git-ignored); S writes the family file
    static Path workingFile(String fam) { return WORKING_DIR.resolve(fam + ".sfx"); }
    String savedText;               // the loaded family as its file holds it (familyText's form), to tell unsaved edits apart
    volatile boolean unsaved;       // the working copy differs from the family file: the header says so, S saves, shift+O reverts


    /** How the machine derives a signal (RegulatorCore.computeSignals / orbSignals / evalOnce), for the panel's tooltips.
     *  "Engaged" = a motion switched on with some reach and a ratio above idle. */
    static String sigHelp(String sig) {
        if (sig.startsWith("score.")) return "<b>" + sig + "</b>  0..1 \u2014 how well the machine matches spell " + sig.substring(6) + "'s recipe: each recipe component takes its best "
                + "engaged motion on the same axis, scored e^(\u22125\u00b7|ratio \u2212 n|), halved on the wrong phase, \u00d70.7 when the reach is off by more than rtol; "
                + "averaged over the components, then \u00d70.6 per extra motion the recipe has no use for.<br>The spell's signature blends in by smoothstep(0.55, 1) of this, unless a "
                + "<i>blend</i> row in its table says otherwise.";
        String arm = sig.length() > 4 && sig.startsWith("arm") ? sig.substring(3, 4) : null;
        if (arm != null && sig.endsWith(".ratio")) return "<b>" + sig + "</b>  0..8 \u2014 the ratio (turns per receiver cycle) of arm " + arm + "'s engaged motion with the largest reach; 0 with none. "
                + "Bind <i>" + sig.replace(".ratio", ".pitch") + "</i> instead for the same thing as semitones folded into one octave (12\u00b7log2 ratio, 0..12).";
        if (arm != null && sig.endsWith(".pitch")) return "<b>" + sig + "</b>  0..12 st \u2014 arm " + arm + "'s ratio as semitones folded into one octave: 12\u00b7log2(arm" + arm + ".ratio) mod 12, so ratios 1, 2, 4, 8 all give 0, 3 and 6 give 7.02, 5 gives 3.86. "
                + "0 while the arm is silent. No slider: scrub arm" + arm + ".ratio.";
        if (arm != null && sig.endsWith(".reach")) return "<b>" + sig + "</b>  0..1 \u2014 the summed reach (amplitude) of arm " + arm + "'s engaged motions, clamped.";
        return switch (sig) {
            case "radiance" -> "<b>radiance</b>  0..1 \u2014 the total reach of the engaged motions on the Z axis, clamped: the pylons rising = power radiating.";
            case "consonance" -> "<b>consonance</b>  0..1 \u2014 how simple the ratios between engaged motions are: each pair's ratios rounded to integers and reduced to a:b, scored 2/(a+b), averaged over the pairs. "
                    + "1:1 and 1:2 score 1 and 0.67, 2:3 0.4, 5:7 0.17. One engaged motion alone counts 1, none 0.";
            case "tension" -> "<b>tension</b>  0..1 \u2014 the highest engaged ratio / 8.";
            case "drive" -> "<b>drive</b>  0..1 \u2014 the crank's ratio / 8: how hard the machine is being turned, whatever is engaged.";
            case "coherence" -> "<b>coherence</b>  0..1 \u2014 how close the engaged ratios sit to whole numbers: e^(\u22128\u00b7|r \u2212 round r|) averaged over them (0 with none). "
                    + "Dead on = 1, a tenth off = 0.45, a quarter off = 0.14. The figure closes as this rises.";
            case "score" -> "<b>score</b>  0..1 \u2014 the pinned (target) recipe's match, as for score.&lt;spell&gt;. Above 0.55 the lock mix starts blending in; 1 locks.";
            case "orb.speed" -> "<b>orb.speed</b>  0..1 \u2014 the pen's speed over the sum of every engaged motion's peak speed, so 1 means every motion pulling the same way at once; 60 ms envelope.";
            case "orb.accel" -> "<b>orb.accel</b>  0..1 \u2014 the pen's acceleration over the sum of every motion's peak acceleration; 60 ms envelope. Spikes at the turns of the figure.";
            case "orb.curl" -> "<b>orb.curl</b>  0..1 \u2014 the curvature of the loop the pen is drawing right now, \u00d7 the figure's extent / 4: a full-size circle 0.25, a loop a quarter that size 1, a straight run 0; 60 ms envelope.";
            case "orb.radius" -> "<b>orb.radius</b>  0..1 \u2014 the orb's distance from the receiver over the figure's extent; 60 ms envelope. Breathes once per receiver cycle for most figures.";
            case "stir" -> "<b>stir</b>  0..1 \u2014 0 with every arm at rest, 1 once any engaged motion turns at \u00d70.5 or faster, whatever the crank does; 150 ms envelope. "
                    + "<i>bind stir bed level 0.6 0</i> is a bed that plays at rest and drops out as soon as the arms move.";
            case "tone.root", "tone.third", "tone.fifth", "tone.seventh" -> "<b>" + sig + "</b>  0..1 \u2014 arm-agnostic: how much reach sits on this chord tone of the harmonic series (root 0, third 3.86, fifth 7.02, seventh 9.69 st). "
                    + "Every engaged motion's ratio becomes a pitch class; \u221areach \u00b7 e^(\u22122\u00b7semitones off) is summed over them, clamped (\u221a so a quarter-reach tone still sings at half). "
                    + "At the integers 2/4/8 are root, 3/6 fifth, 5 third, 7 seventh; a ratio gliding 1 \u2192 2 lights root, third, fifth, seventh, root in turn.";
            case "stack" -> "<b>stack</b>  0..1 \u2014 engaged motions / 6, clamped: how full the machine is (a tier-III recipe's six motions = 1). "
                    + "A headroom hook: <i>bind stack bed level 0 -0.12 rel</i> steps a bed back as the chord fills.";
            case "fit" -> "<b>fit</b>  0..1 \u2014 the reach hint for the whole figure. The machine takes the family's recipe whose stations (axis and ratio, nothing else) best match "
                    + "what is planted, and averages e^(\u22126\u00b7|reach \u2212 target|) over the motions on that recipe's stations. 0 when no station matches. "
                    + "It is an average: in a six-motion recipe one wrong reach moves it little. For the reach being set, bind <b>hand.fit</b>.";
            case "hand.fit" -> "<b>hand.fit</b>  0..1 \u2014 the reach hint for the component in hand alone (the conducted machine's selected one), against the same best-matching recipe: "
                    + "e^(\u22126\u00b7|reach \u2212 target|) for its station; 0 with nothing in hand, or when that recipe has no such station. With few motions planted the guess at the recipe "
                    + "can be wrong; it comes true as the figure fills in. Bind it as a highlight (<i>bind hand.fit root level 0 0.05 rel</i>): at 0 it should add nothing.";
            default -> "<b>" + sig + "</b>";
        };
    }
    /** A tooltip that stays up until the mouse leaves the component (the dismiss delay is global, so it is raised only while over it). */
    static void holdTip(JComponent c) {
        c.addMouseListener(new MouseAdapter() {
            int dismiss;
            public void mouseEntered(MouseEvent e) { dismiss = ToolTipManager.sharedInstance().getDismissDelay(); ToolTipManager.sharedInstance().setDismissDelay(Integer.MAX_VALUE); }
            public void mouseExited(MouseEvent e) { ToolTipManager.sharedInstance().setDismissDelay(dismiss); }
        });
    }
    /** What the bind tables' columns take, for their header tooltips (BCOLS order). */
    static String bindColHelp(String col) {
        return switch (col) {
            case "#" -> "the row's place in the list: the family file's order, and the number a bound slider shows. Click to sort back into file order.";
            case "on" -> "off: the row stays in the table but contributes nothing \u2014 for A/B comparison. Written as `off` on the line.";
            case "signal" -> "what drives the row (hover a row for how the machine derives it). arm{n}.pitch is arm{n}.ratio as semitones in one octave; score.&lt;spell&gt; is that spell's recipe match.";
            case "layer" -> "the layer id the row moves, or * for every layer on the bench that has the param.";
            case "param" -> "the param's key as the slider names it (spaces as _). A spell's table also takes <i>blend</i> on the spell's own row: its blend-in curve.";
            case "lo", "hi" -> "the param's value at signal 0 (lo) and at signal 1 (hi); lo above hi runs it downhill. <i>auto</i> (or blank): the layer's marked range, else the full spec range "
                    + "(rel: 0 .. the spec's width). Absolute rows replace the slider's saved value; rel rows add to it \u2014 rows on one param are summed.";
            case "rel" -> "ticked: the row's value is added to the saved slider value (or to an absolute row's value) instead of replacing it. Pitch rows default to rel, in semitones.";
            case "map" -> "<html>reshapes the value before it lands. Blank: a straight line lo \u2192 hi.<br><b>steps=N</b>: quantised to N steps across lo..hi (steps=1 is a hard gate at the half-way point).<br>"
                    + "<b>scale=&lt;chord&gt;</b>: the value, taken as semitones, snaps to that chord's nearest degree in any octave \u2014 one of: "
                    + String.join(", ", CHORD_NAMES).replace(' ', '_') + "<br>(both are written the same way on the bind line).</html>";
            default -> col;
        };
    }



    /** One-time: a family kept the old way, regulator/<f>/<f>.sfx plus spells/*.sfx, becomes the single regulator/<f>.sfx
     *  (the old files go once the new one re-reads with the same spells and layers). */
    static void migrateFamilies() {
        if (!Files.isDirectory(REG_DIR)) return;
        try (var st = Files.list(REG_DIR)) {
            for (Path d : st.filter(Files::isDirectory).toList()) {
                String n = d.getFileName().toString();
                Path pal = d.resolve(n + ".sfx"), out = REG_DIR.resolve(n + ".sfx");
                if (!Files.exists(pal) || Files.exists(out)) continue;
                try {
                    Bench b = parseBench(Files.readAllLines(pal));
                    ArrayList<Spell> sps = new ArrayList<>(); ArrayList<Path> used = new ArrayList<>(List.of(pal));
                    if (Files.isDirectory(d.resolve("spells"))) try (var ss = Files.list(d.resolve("spells"))) {
                        for (Path p : ss.filter(f -> f.getFileName().toString().endsWith(".sfx")).sorted().toList()) {
                            sps.add(makeSpell(p.getFileName().toString().replaceFirst("\\.sfx$", ""), parseBench(Files.readAllLines(p))));
                            used.add(p);
                        }
                    }
                    String text = SfxFormat.familyText(b, sps, b.root);
                    Family chk = parseFamily(Arrays.asList(text.split("\n")));
                    if (chk.spells().size() != sps.size() || chk.palette().layers.size() != b.layers.size()) throw new IOException("re-read mismatch");
                    for (int i = 0; i < sps.size(); i++) if (chk.spells().get(i).bench.layers.size() != sps.get(i).bench.layers.size()) throw new IOException("re-read mismatch in spell " + sps.get(i).id);
                    safeWrite(out, text);
                    for (Path p : used) Files.delete(p);
                    try { Files.deleteIfExists(d.resolve("spells")); Files.delete(d); } catch (IOException ignored) {}   // only if nothing else is in there
                    System.err.println("migrated family " + n + ": " + used.size() + " files → regulator/" + n + ".sfx");
                } catch (Exception e) { System.err.println("family " + n + " not migrated: " + e); }
            }
        } catch (IOException ignored) {}
    }

    // ---- bench state (UI writes, audio reads)
    boolean benchOn;                        // the workbench shows the bench instead of the timeline (H); remembered in lab.cfg
    String benchName;                       // workspace-relative file the bench was opened from / stamped to
    volatile boolean benchPlaying;
    volatile String family;                                  // the loaded family (regulator/<family>.sfx), remembered in lab.cfg
    int familyGen;                                           // bumped when the family or its spells change (the panel and machine rebuild)
    boolean benchDirty;
    int benchScroll, benchGen;              // benchGen: bumped on structural changes so the panel knows to rebuild its lists
    /** A bench undo snapshot: the family text (palette and spells: spell layers are edited in the same view) and which family. */
    static class BenchSnap { String family, text; }
    final ArrayDeque<BenchSnap> bUndo = new ArrayDeque<>(), bRedo = new ArrayDeque<>();
    BenchSnap pendingBench;
    final HashSet<String> collapsed = new HashSet<>();     // spell groups folded in the bench view
    Spell selSpell;                                        // the spell whose layer is selected (null: a palette layer)
    static final int ROW_LAYER = 0, ROW_SPELL = 1, ROW_SPELL_LAYER = 2;
    record BenchRow(int kind, Clip clip, Spell spell) {}
    /** What the bench view lists: the palette's layers, then each spell of the family as a group of its own layers
     *  (the spell that is itself open on the bench is not repeated). */
    java.util.List<BenchRow> benchRows() {
        ArrayList<BenchRow> out = new ArrayList<>();
        for (Clip c : bench.layers) out.add(new BenchRow(ROW_LAYER, c, null));
        for (Spell sp : mix.spells) {
            out.add(new BenchRow(ROW_SPELL, null, sp));
            if (!collapsed.contains(sp.id)) for (Clip c : sp.bench.layers) out.add(new BenchRow(ROW_SPELL_LAYER, c, sp));
        }
        return out;
    }
    BenchSnap benchSnap() { BenchSnap b = new BenchSnap(); b.family = family; b.text = familyText(); return b; }
    String familyText() { return SfxFormat.familyText(bench, mix.spells, rootHz); }
    /** A spell changed: the working copy autosaves (spells live in the family's file). */
    void markSpellDirty(Spell sp) { benchDirty = true; benchGen++; lastEditAt = System.currentTimeMillis(); }
    BenchPanel bpanel; boolean bpanelOn;    // the docked regulator panel (J); remembered in lab.cfg
    String panelFold = "";                  // the panel's folded sections ("signals", "spells"), remembered in lab.cfg
    double[] sigHold; HashMap<String, Double> scoreHold;   // the panel's own values from before the machine took the signals over
    /** The machine takes the signals and spell scores (its core writes them every frame while it drives) or gives them
     *  back: the panel's values from before it took over return, so nothing the machine last wrote keeps blending the
     *  layers behind the panel's sliders once drive is unticked or the window is closed. */
    void setSigDriven(boolean on) {
        if (on == mix.driven) return;
        if (on) { sigHold = sigVal.clone(); scoreHold = new HashMap<>(spellScore); }
        else {
            if (sigHold != null) System.arraycopy(sigHold, 0, sigVal, 0, sigVal.length);
            if (scoreHold != null) { spellScore.keySet().retainAll(scoreHold.keySet()); spellScore.putAll(scoreHold); }
            sigHold = null; scoreHold = null;
        }
        mix.driven = on; benchGen++;
        if (bpanel != null) bpanel.pull();
    }
    // ---- the live mix (sfxlab.runtime.BenchMixer: signals, binds, the spell blend, fired one-shots); the mod runs the same class
    final BenchMixer mix = new BenchMixer(lock);
    final Bench bench = mix.bench;
    final double[] sigVal = mix.sigVal;
    final java.util.concurrent.ConcurrentHashMap<String, Double> spellScore = mix.spellScore;
    final java.util.Set<String> mutedSigs = mix.mutedSigs;
    final java.util.concurrent.ConcurrentLinkedQueue<Clip> fireQ = mix.fireQ;
    final ArrayList<Clip> transients = mix.transients;
    boolean bindLive(Bind b) { return mix.bindLive(b); }
    double signal(String name) { return mix.signal(name); }
    double signalMax(String name) { return mix.signalMax(name); }
    double signalNorm(String name) { return mix.signalNorm(name); }
    /** The bindable signal names: the contract plus one score per spell of the family. */
    java.util.List<String> signalChoices() {
        ArrayList<String> out = new ArrayList<>(Arrays.asList(SIGNAL_CHOICES));
        for (Spell sp : mix.spells) out.add("score." + sp.id);
        return out;
    }
    double blendW() { return mix.blendW(); }
    void benchLive(double now, List<Clip> out) { mix.live(now, out); }
    Bind blendBind(Spell sp) { return mix.blendBind(sp); }
    double spellWeight(Spell sp) { return mix.spellWeight(sp); }
    void applyBinds(List<Bind> bs, Clip c, double[] m) { mix.applyBinds(bs, c, m); }
    double[] bindRange(Bind b, Clip c, int pi) { return mix.bindRange(b, c, pi); }
    double bindTerm(Bind b, Clip c, int pi) { return mix.bindTerm(b, c, pi); }
    /** `lo + w·sig` with the zeros dropped, for the bind tooltips. */
    static String bindExpr(double lo, double hi, String sig) {
        String w = fmtNum5(hi - lo);
        if (w.startsWith("-")) w = "(" + w.replace("-", "\u2212") + ")";
        String t = w.equals("0") ? "" : w.equals("1") ? sig : w + "\u00b7" + sig;
        if (lo == 0) return t.isEmpty() ? "0" : t;
        return fmtNum5(lo) + (t.isEmpty() ? "" : " + " + t);
    }
    /** The algebra behind a bind row, for the table's tooltip: this row's term, then the whole sum on its param
     *  (rows added; one absolute row replaces the saved value, rel rows ride on top) and the value that gives right now. */
    String bindTip(Bench target, Bind b) {
        Clip c = b.layer.equals("*") ? (sel != null && sel.id != null ? target.byId(sel.id) : null) : target.byId(b.layer);
        if (c == null && b.layer.equals("*")) for (Clip l : target.layers) if (idxOf(l.type, b.param) >= 0) { c = l; break; }
        if (c == null) return "<html>no layer " + b.layer + " on this bench</html>";
        int pi = idxOf(c.type, b.param);
        if (pi < 0) return "<html>" + c.id + " has no param " + b.param + "</html>";
        double[] lh = bindRange(b, c, pi);
        String saved = fmtNum5(c.p[pi]), tgt = c.id + "." + b.param;
        StringBuilder sb = new StringBuilder("<html><b>row " + (target.binds.indexOf(b) + 1) + "</b>   " + tgt + (b.layer.equals("*") ? "   (every layer; the numbers here are " + c.id + "'s)" : "") + "<br>");
        sb.append(b.rel ? "adds   " + bindExpr(lh[0], lh[1], b.sig) + "   on top of the saved " + saved + " (or of an absolute row's value)"
                        : "sets   " + bindExpr(lh[0], lh[1], b.sig) + "   \u2192 " + fmtNum5(lh[0]) + " at " + b.sig + " 0, " + fmtNum5(lh[1]) + " at " + b.sig + " 1; the saved " + saved + " drops out");
        if (b.auto()) sb.append("<br>lo / hi auto: " + (c.range != null && c.range.get(pi) != null ? "the marked range" : b.rel ? "0 .. the spec's width" : "the spec range"));
        if (b.steps > 0) sb.append("<br>then snapped to " + b.steps + " steps");
        if (b.scale != null) sb.append("<br>then snapped to the " + b.scale.replace('_', ' ') + " scale");
        if (!bindLive(b)) sb.append("<br><i>off" + (b.mute ? "" : " (its signal is muted)") + ": contributes nothing</i>");
        // the sum on this param: every live row that touches it
        ArrayList<Bind> rows = new ArrayList<>();
        for (Bind o : target.binds) if ((o.layer.equals("*") || o.layer.equals(c.id)) && o.param.equals(b.param) && bindLive(o)) rows.add(o);
        int nAbs = 0; for (Bind o : rows) if (!o.rel) nAbs++;
        ArrayList<String> terms = new ArrayList<>();
        if (nAbs != 1) terms.add(saved);   // one absolute row cancels the saved value and leads instead
        StringBuilder sig = new StringBuilder();
        double now = c.p[pi];
        for (Bind o : rows) {
            double[] r = bindRange(o, c, pi);
            String e = bindExpr(r[0], r[1], o.sig) + " <font color=#808080>[" + (target.binds.indexOf(o) + 1) + "]</font>";
            if (o.rel) terms.add(e); else if (nAbs > 1) terms.add("(" + e + " \u2212 " + saved + ")"); else terms.add(0, e);
            now += bindTerm(o, c, pi);
            if (sig.length() > 0) sig.append(", ");
            sig.append(o.sig).append(' ').append(fmtNum5(signal(o.sig)));
        }
        PSpec ps = spec(c.type, pi);
        sb.append("<br><br>" + tgt + " = " + String.join(" + ", terms));
        if (nAbs > 1) sb.append("<br><b>" + nAbs + " absolute rows: each subtracts the saved value, so the slider comes back in with a minus sign \u2014 keep one absolute row, make the others rel</b>");
        sb.append("<br>right now: " + fmtNum5(Math.max(ps.min(), Math.min(ps.max(), now))) + (rows.isEmpty() ? "" : "   with " + sig) + "   (clamped to " + fmtNum(ps.min()) + " .. " + fmtNum(ps.max()) + ")");
        sb.append("<br><br><div width=520>" + sigHelp(b.sig) + "</div>");
        return sb.append("</html>").toString();
    }
    double[] spellBindMod(Spell sp, Clip s) { return mix.spellBindMod(sp, s); }
    /** Solo a layer: a palette layer with the searching mix's binds, or a spell's layer alone at its target values. */
    void toggleSolo(Clip c, Spell sp) {
        if (mix.solo == c && benchPlaying) { mix.solo = null; mix.soloSpell = null; toast("solo off"); return; }   // a stopped bench: P plays it again
        mix.solo = c; mix.soloSpell = sp;
        if (!benchPlaying) toggleBenchPlay();
        List<Bind> bs; synchronized (lock) { bs = new ArrayList<>(sp != null ? sp.bench.binds : bench.binds); }
        toast((sp != null ? "spell " + sp.id + " · " : "") + c.id + " solo, " + (mix.driven ? "live through its binds (the machine drives the signals)" : "as authored" + (sp != null ? " for the spell" : ""))
              + " (P or the S box clears)" + (mix.driven ? bindNote(bs, c) : ""));
    }
    /** Why a soloed layer sounds the way it does: the binds that touch it, each with what its signal holds right now,
     *  and a warning when they pin its level at 0 (a bound level at a signal that sits at 0 is silence, not a bug). */
    String bindNote(List<Bind> bs, Clip c) {
        if (!mix.bindsOn) return "";
        StringBuilder sb = new StringBuilder();
        for (Bind b : bs) {
            if (!(b.layer.equals("*") || b.layer.equals(c.id)) || idxOf(c.type, b.param) < 0) continue;
            sb.append(sb.length() == 0 ? "   binds: " : ", ").append(b.param).append(" ← ").append(b.sig).append(String.format(Locale.ROOT, " (%.2f)", signal(b.sig)));
        }
        if (sb.length() == 0) return "";
        double[] m = new double[c.p.length];
        applyBinds(bs, c, m);
        if (c.p[P_LEVEL] + m[P_LEVEL] < 0.01) sb.append("  — its level is held at 0 right now; cut the machine's power to hear it as authored");
        return sb.toString();
    }
    /** ENTER / the machine's Cut power: the bench stops and rewinds and the solo is dropped, so the next P means "hear this one". */
    void stopBench() { benchPlaying = false; seekTo = 0; mix.solo = null; mix.soloSpell = null; }
    /** Fires a one-shot layer: a copy, so a layer can overlap itself. Your own fires (P, the panel's buttons) wake a
     *  stopped bench where it stands, no rewind. Returns false when the shot was dropped instead. */
    boolean fire(Clip c) { return fire(c, true); }
    /** With wake off (the machine's events) a stopped bench stays stopped and the shot is dropped: the machine
     *  never restarts playback behind your back, and no shots pile up to fire the next time you press SPACE. */
    boolean fire(Clip c, boolean wake) {
        if (!benchPlaying) { if (!wake) return false; benchPlaying = true; }
        mix.fire(c);
        return true;
    }
    /** The lock / unlock event: every one-shot layer marked for it fires (the bench's own and the picked signature's). */
    void fireEvent(int on) { fireEvent(on, true, true); }
    /** The lock / unlock event for the bench's own layers (the palette's, or the spell being edited). */
    void fireEvent(int on, boolean setScore, boolean wake) {
        int n = 0;
        List<Clip> ls;
        synchronized (lock) { ls = new ArrayList<>(bench.layers); }
        for (Clip c : ls) if (c.on == on && fire(c, wake)) n++;
        if (setScore) { if (on == ON_LOCK) setSignal(SIG_SCORE, 1); else if (sigVal[SIG_SCORE] > 0.5) setSignal(SIG_SCORE, 0.5); }
        toast(ON_NAMES[on] + (n > 0 ? ": " + n + " one-shot" + (n > 1 ? "s" : "") + " fired" : " — no bench layer is set to fire on it"));
    }
    /** A spell's own event: its one-shots marked for it fire. */
    int fireSpell(String id, int on) { return fireSpell(id, on, true); }
    int fireSpell(String id, int on, boolean wake) {
        int n = 0;
        for (Spell sp : mix.spells) if (sp.id.equals(id)) for (Clip c : sp.bench.layers) if (c.on == on && fire(c, wake)) n++;
        return n;
    }

    // ---- families: regulator/<family>.sfx holds the palette and, as `spell <id>` sections, the roster; the loaded one's edits autosave to its working copy until S
    static java.util.List<String> familyNames() {
        ArrayList<String> out = new ArrayList<>();
        try (var st = Files.list(REG_DIR)) {
            st.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().endsWith(".sfx")).map(p -> p.getFileName().toString().replaceFirst("\\.sfx$", "")).sorted().forEach(out::add);
        } catch (IOException ignored) {}
        return out;
    }
    static Path familyFile(String name) { return REG_DIR.resolve(name + ".sfx"); }
    /** The family a file is, when it sits in regulator/ as <family>.sfx; else null. */
    static String familyOf(Path f) {
        Path p = f.toAbsolutePath().normalize().getParent(); String n = f.getFileName().toString();
        return p != null && p.equals(REG_DIR.toAbsolutePath().normalize()) && n.endsWith(".sfx") ? n.substring(0, n.length() - 4) : null;
    }
    /** Loads a family onto the bench: its palette and its spells, from its file, or from its working copy when that holds
     *  unsaved edits (they survive switching families and restarts). null detaches: the bench stays, spells go, autosave
     *  returns to bench.sfx. */
    void loadFamily(String name) { loadFamily(name, true); }
    void loadFamily(String name, boolean restore) {
        if (name == null || name.isEmpty()) { family = null; unsaved = false; savedText = null; setSpells(new ArrayList<>()); benchName = null; markEdit(); saveCfg(); return; }
        Path f = familyFile(name);
        try {
            Family fm = parseFamily(Files.readAllLines(f));
            pushBenchUndo("");
            benchPlaying = false;
            family = name;
            installBench(fm.palette());
            if (benchOn && fm.palette().root > 0) rootHz = fm.palette().root;
            sel = null; selSpell = null;
            setSpells(fm.spells());
            benchName = relPath(f); benchDirty = false;
            savedText = familyText(); unsaved = false;
            Path w = workingFile(name);
            if (restore && Files.exists(w)) {
                Family wf = parseFamily(Files.readAllLines(w));
                double wRoot = benchOn && wf.palette().root > 0 ? wf.palette().root : rootHz;
                if (!SfxFormat.familyText(wf.palette(), wf.spells(), wRoot).equals(savedText)) {
                    installBench(wf.palette()); rootHz = wRoot; setSpells(wf.spells());
                    unsaved = true;
                    toast("opened " + name + " with its unsaved edits (" + bench.layers.size() + " layers, " + mix.spells.size() + " spells) — S saves them to " + relPath(f) + ", shift+O reverts to the saved file");
                    reportProblems(name, Files.readAllLines(w));
                    saveCfg();
                    return;
                }
            }
            toast("opened " + relPath(f) + " (" + bench.layers.size() + " layers, " + bench.binds.size() + " binds, " + mix.spells.size() + " spell" + (mix.spells.size() == 1 ? "" : "s") + ") — edits autosave to a working copy, S saves the family");
            reportProblems(name, Files.readAllLines(f));
        } catch (Exception e) { toast("family " + name + " failed: " + e); }
        saveCfg();
    }
    /** A family file's format problems (SfxFormat.validateFamily), which the lenient loader would otherwise skip in silence:
     *  listed on the console, counted in a toast. The mod refuses a family that has any. */
    void reportProblems(String name, List<String> lines) {
        List<String> probs = SfxFormat.validateFamily(lines);
        if (probs.isEmpty()) return;
        System.err.println(name + ".sfx: " + probs.size() + " format problem" + (probs.size() == 1 ? "" : "s") + ":");
        for (String p : probs) System.err.println("  " + p);
        toast(name + ".sfx has " + probs.size() + " format problem" + (probs.size() == 1 ? "" : "s") + " the mod would refuse — the first: " + probs.get(0) + " (all: ./sfxlab --check " + name + ")");
    }
    /** S with a family loaded: the working state becomes the family file. */
    void saveFamily() {
        if (family == null) { saveFamilyAs(); return; }
        try {
            String txt = familyText();
            Files.createDirectories(REG_DIR);
            saveVersioned(familyFile(family), txt);
            savedText = txt; unsaved = false; benchDirty = false;
            Files.deleteIfExists(workingFile(family));
            toast("saved " + relPath(familyFile(family)));
        } catch (Exception e) { toast("save failed: " + e); }
    }
    /** shift+O: drop the unsaved edits and reload the family file (undo can still bring them back this session). */
    void revertFamily() {
        if (family == null) { toast("no family loaded"); return; }
        if (!unsaved && !benchDirty) { toast(family + " has no unsaved edits"); return; }
        if (!java.awt.GraphicsEnvironment.isHeadless() && JOptionPane.showConfirmDialog(this, "Drop the unsaved edits to " + family + " and reload " + relPath(familyFile(family)) + "?",
                "Revert family", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        try { Files.deleteIfExists(workingFile(family)); } catch (IOException ignored) {}
        loadFamily(family, false);
        toast("reverted " + family + " to " + relPath(familyFile(family)) + " (ctrl+Z brings the edits back)");
    }
    void setSpells(java.util.List<Spell> out) {
        mix.spells = out;
        if (mix.soloSpell != null) { mix.solo = null; mix.soloSpell = null; }
        spellScore.keySet().removeIf(k -> out.stream().noneMatch(sp -> sp.id.equals(k)));
        familyGen++; benchGen++;
        primeFamily();
    }
    /** Families primed this session (Engine.prime: analyses and recordings loaded, the JIT warmed on every layer's path). */
    final Set<String> primed = java.util.concurrent.ConcurrentHashMap.newKeySet();
    /** Once per family per session, in the background: pay every layer's first-use cost before the first lock does,
     *  which otherwise stalls the audio thread (the stutter as a spell first locks on). */
    void primeFamily() {
        String f = family;
        if (f == null || Boolean.getBoolean("sfxlab.noprime") || !primed.add(f)) return;
        ArrayList<Clip> all;
        synchronized (lock) { all = new ArrayList<>(bench.layers); }
        for (Spell sp : mix.spells) all.addAll(sp.bench.layers);
        Thread t = new Thread(() -> {
            try { Engine.prime(all, 0.5); }
            catch (Exception e) { System.err.println("priming " + f + " failed: " + e); }
        }, "prime-" + f);
        t.setDaemon(true); t.setPriority(Thread.NORM_PRIORITY - 1);
        t.start();
    }
    /** The family's recipes for the machine (spells with a recipe line); the prototype's roster when there are none. */
    RegulatorCore.Recipe[] familyRecipes() {
        ArrayList<RegulatorCore.Recipe> out = new ArrayList<>();
        for (Spell sp : mix.spells) if (sp.recipe != null) out.add(sp.recipe);
        return out.isEmpty() ? RegulatorCore.DEFAULT_RECIPES : out.toArray(new RegulatorCore.Recipe[0]);
    }
    Spell spell(String id) { for (Spell sp : mix.spells) if (sp.id.equals(id)) return sp; return null; }
    /** The recipe's text form without the keyword: "tier=1 [secret=1] X3p1 Y2p0@0.35 ...". */
    static String recipeText(Bench b) { return b.comps == null ? "" : recipeLine(b).substring(7); }
    /** Parses recipe text; null when it holds no motions. */
    static Bench parseRecipe(String text) {
        if (text == null || text.isBlank()) return null;
        Bench b = parseBench(List.of("recipe " + text.trim().replaceFirst("^recipe\\s+", "")));
        return b.comps != null && b.comps.length > 0 ? b : null;
    }
    /** Sets a spell's recipe; the working copy autosaves and the machine re-reads the roster. */
    boolean setSpellRecipe(Spell sp, String text) {
        Bench r = parseRecipe(text);
        if (r == null) { toast("recipe: tier=N [secret=1] then motions like X3p1 or Y5p2@0.35 (axis, integer ratio, phase in quarters, blueprint amplitude)"); return false; }
        pushUndo("");
        Bench b = sp.bench;
        b.comps = r.comps; b.tier = r.tier; b.secret = r.secret; b.rtol = r.rtol;
        sp.recipe = new RegulatorCore.Recipe(sp.id, sp.name, b.tier, "", b.secret, b.comps); sp.recipe.rtol = b.rtol;
        markSpellDirty(sp); familyGen++;
        String prob = recipeProblem(r);
        toast(sp.id + " recipe: " + recipeLine(r).substring(7) + (prob != null ? "   — WARNING, unbuildable: " + prob : RegulatorCore.degenerate(sp.recipe) ? "   — WARNING: this trace retraces itself into an open line (reads poorly as a sigil)" : ""));
        return true;
    }
    void recipeDialog(Spell sp, String prefill) {
        String in = (String) JOptionPane.showInputDialog(this,
                "Recipe of " + sp.name + " (tier=N [secret=1] [rtol=0.1], then motions like X3p1r0.7: axis, integer ratio, phase in quarters, reach target):",
                "Recipe", JOptionPane.PLAIN_MESSAGE, null, null, prefill != null ? prefill : recipeText(sp.bench));
        if (in != null) setSpellRecipe(sp, in);
    }
    void setSignal(int i, double v) { sigVal[i] = Math.max(0, Math.min(SIG_MAX[i], v)); if (bpanel != null) bpanel.pull(); }

    // ---- layer management
    String newLayerId(String base) {
        String b = base.replaceAll("^.*/", "").replaceAll("\\.[^.]+$", "").replaceAll("[^A-Za-z0-9_]+", "").toLowerCase(Locale.ROOT);
        if (b.isEmpty()) b = "layer";
        if (b.length() > 16) b = b.substring(0, 16);
        String id = b; int n = 2;
        while (bench.byId(id) != null) id = b + n++;
        return id;
    }
    /** Adds any clip to the bench as a layer: endless unless it already carries on=. */
    Clip addLayer(Clip c) {
        pushUndo("");
        c.track = 0; c.start = 0; c.vlink = false;
        if (c.id == null || bench.byId(c.id) != null) c.id = newLayerId(c.id != null ? c.id : c.name);
        if (c.on == ON_NONE) c.dur = ENDLESS;
        if (c.type == SAMPLE && c.on == ON_NONE) c.p[NCOMMON] = 1;   // an endless sample layer loops
        synchronized (lock) { bench.layers.add(c); }
        sel = c; benchGen++; markEdit();
        return c;
    }
    /** In bench mode a new clip becomes a layer; on the timeline it lands as usual. */
    void place(Clip c) {
        if (benchOn) addLayer(c);
        else { synchronized (lock) { clips.add(c); } sel = c; markEdit(); }
    }
    void removeLayer(Clip c) {
        pushUndo("");
        synchronized (lock) { bench.layers.remove(c); }
        if (sel == c) sel = null;
        if (mix.solo == c) mix.solo = null;
        benchGen++; markEdit();
    }
    /** How long a layer plays once: the recording's length at its rate, else 1.5 s. */
    void setLayerOn(Clip c, int on) {
        pushUndo("");
        c.on = on;
        c.dur = on == ON_NONE ? ENDLESS : (c.dur >= ENDLESS / 2 ? naturalDur(c) : c.dur);
        if (on == ON_NONE && c.type == SAMPLE) c.p[NCOMMON] = 1;
        benchGen++; markEdit();
    }
    void renameLayer(Clip c) {
        String in = (String) JOptionPane.showInputDialog(this, "Layer id (binds and signatures refer to it):", "Rename layer", JOptionPane.PLAIN_MESSAGE, null, null, c.id);
        if (in == null) return;
        String id = in.trim().replaceAll("[^A-Za-z0-9_]+", "");
        if (id.isEmpty() || id.equals(c.id)) return;
        if (bench.byId(id) != null) { toast("id " + id + " is taken"); return; }
        pushUndo("");
        for (Bind b : bench.binds) if (b.layer.equals(c.id)) b.layer = id;
        c.id = id; benchGen++; markEdit();
    }
    /** A layer the sample browser's next pick swaps into (armed from the row menu); null = the browser adds as usual. */
    Clip swapTarget;
    /** The layer plays samples/<f> from now on, keeping its id, type, saved values, ranges, notes and binds. A spell's copy of
     *  the layer (same id and type, same old file) follows, so the spell blends the same recording. Partials re-analyse. */
    void swapSource(Clip c, String f) {
        if (c.type != SAMPLE && c.type != CHOIR && c.type != PARTIALS) { toast(c.id + " is a " + TYPE_NAMES[c.type] + " layer: no recording to swap"); return; }
        if (f.equals(c.file)) { toast(c.id + " already plays " + f); return; }
        float[][] smp = sample(f);
        if (smp[0].length <= 1) { toast("couldn't decode " + f); return; }
        pushUndo("");
        String old = c.file, name = f.replaceFirst("\\.[^.]+$", "");
        ArrayList<Spell> followed = new ArrayList<>();
        synchronized (lock) {
            c.file = f; c.name = name; c.pa = null; c.paFloor = Long.MIN_VALUE; c.paRetry = 0;
            for (Spell sp : mix.spells) {
                Clip sc = sp.bench.byId(c.id);
                if (sc == null || sc == c || sc.type != c.type || !Objects.equals(sc.file, old)) continue;
                sc.file = f; sc.name = name; sc.pa = null; sc.paFloor = Long.MIN_VALUE; sc.paRetry = 0;
                followed.add(sp);
            }
        }
        for (Spell sp : followed) markSpellDirty(sp);
        if (c.type == PARTIALS) partials(c, false);
        benchGen++; markEdit();
        double dur = smp[0].length / (double) SR;
        toast(String.format(Locale.ROOT, "%s now plays %s (%.2fs), was %s \u2014 id, values and binds kept%s%s%s", c.id, f, dur, old,
                c.on != ON_NONE ? String.format(Locale.ROOT, "; one-shot length stays %.2fs", c.dur) : "",
                (c.keyed & KEY_PITCH) != 0 ? "; R retunes it to the root" : "",
                followed.isEmpty() ? "" : "; followed in spell " + followed.stream().map(sp -> sp.id).collect(java.util.stream.Collectors.joining(", "))));
    }
    void setRange(Clip c, int pi, double lo, double hi) {
        pushUndo("");
        if (c.range == null) c.range = new HashMap<>();
        double[] r = c.range.get(pi);
        if (Double.isNaN(lo)) lo = r != null ? r[0] : spec(c.type, pi).min();
        if (Double.isNaN(hi)) hi = r != null ? r[1] : spec(c.type, pi).max();
        c.range.put(pi, new double[]{Math.min(lo, hi), Math.max(lo, hi)});
        benchGen++; markEdit();
    }
    void clearRange(Clip c, int pi) {
        pushUndo("");
        if (c.range != null) c.range.remove(pi);
        if (c.rnote != null) c.rnote.remove(pi);
        benchGen++; markEdit();
    }
    /** Adds a bind to the palette, or to the selected spell when one of its layers is selected. */
    void addBind(String sg, String layer, String pname) {
        pushUndo("");
        boolean rel = pname.equals("pitch");   // pitch rides on the layer's own tuning; everything else targets absolute knob positions
        Bench target = selSpell != null && sel != null && selSpell.bench.layers.contains(sel) ? selSpell.bench : bench;
        synchronized (lock) { target.binds.add(new Bind(sg, layer, pname, rel ? 0 : Double.NaN, rel ? 12 : Double.NaN, rel)); }
        benchGen++;
        if (target == bench) markEdit(); else markSpellDirty(selSpell);
        toast((target == bench ? "" : "spell " + selSpell.id + ": ") + "bind " + sg + " → " + layer + "." + pname + (rel ? " (+0..12 st)" : " (marked range, else full range — edit in the panel)"));
    }
    void removeBind(Bind b) {
        pushUndo("");
        synchronized (lock) { if (!bench.binds.remove(b)) for (Spell sp : mix.spells) if (sp.bench.binds.remove(b)) markSpellDirty(sp); }
        benchGen++; markEdit();
    }
    /** The binds on a param: the palette's for a palette layer, the spell's for a spell's layer. */
    List<Bind> bindsOn(Clip c, int pi) {
        ArrayList<Bind> out = new ArrayList<>();
        String k = key(c.type, pi);
        for (Bind b : bindSrc(c).binds) if (b.param.equals(k) && (b.layer.equals("*") || b.layer.equals(c.id))) out.add(b);
        return out;
    }
    /** The table a layer's binds live in: the spell's for a spell's own layer, else the palette's. */
    Bench bindSrc(Clip c) { return selSpell != null && c != null && selSpell.bench.layers.contains(c) ? selSpell.bench : bench; }
    /** The rows of the bind table driving a param, as the panel numbers them: "3", "2,5", a * after a row that binds every layer. */
    String bindRows(Clip c, int pi) {
        List<Bind> all = bindSrc(c).binds;
        StringBuilder sb = new StringBuilder();
        for (Bind b : bindsOn(c, pi)) { if (sb.length() > 0) sb.append(','); sb.append(all.indexOf(b) + 1); if (b.layer.equals("*")) sb.append('*'); }
        return sb.toString();
    }
    /** shift+H: the selected timeline clip joins the bench. Loops become beds; anything else a lock one-shot. */
    void sendSelToBench() {
        if (sel == null) { toast("select a clip first"); return; }
        Clip c = copyClip(sel);
        c.id = null;
        boolean bed = c.type == CLOUD || c.type == TONE || c.type == NOISE || c.type == CHOIR || c.type == ARC || (sampled(c) && looping(c));
        c.on = bed ? ON_NONE : ON_LOCK;
        boolean was = benchOn;
        benchOn = true;
        addLayer(c);
        benchOn = was;
        toast(c.id + " added to the bench as " + (bed ? "an endless layer" : "a one-shot on lock") + (was ? "" : " (H shows the bench)"));
    }
    /** A layer goes back to the timeline as a clip at the playhead. */
    void layerToTimeline(Clip c) {
        Clip n = copyClip(c);
        n.id = null; n.on = ON_NONE; n.lmute = false; n.range = null; n.rnote = null;
        n.track = selTrack; n.start = playPos;
        if (n.dur >= ENDLESS / 2) n.dur = sampled(c) ? naturalDur(c) : 4.0;
        boolean was = benchOn;
        benchOn = false;
        pushUndo("");
        synchronized (lock) { clips.add(n); }
        benchOn = was;
        markEdit();
        toast(c.id + " copied to the timeline at the playhead (H shows it)");
    }

    // ---- bench files: the autosave keeps a loaded family's working copy in regulator/.working/ (S writes the family
    // file), and a scratch bench in bench.sfx
    void saveBench(boolean quiet) {
        try {
            if (family != null) {
                String txt = familyText();
                unsaved = !txt.equals(savedText);
                Path w = workingFile(family);
                if (unsaved) { Files.createDirectories(WORKING_DIR); safeWrite(w, txt); }
                else Files.deleteIfExists(w);   // edited back to the saved state
            } else safeWrite(BENCH_FILE, benchText(bench, rootHz));
            benchDirty = false;
            if (!quiet) toast(family != null ? "working copy saved (S writes " + relPath(familyFile(family)) + ")" : "saved " + relPath(BENCH_FILE));
        } catch (Exception e) { toast("bench save failed: " + e); }
    }
    void installBench(Bench b) {
        synchronized (lock) {
            bench.layers.clear(); bench.layers.addAll(b.layers);
            bench.binds.clear(); bench.binds.addAll(b.binds);
        }
        bench.notes.clear(); bench.notes.addAll(b.notes);
        bench.comments.clear(); bench.comments.addAll(b.comments);
        bench.palette = b.palette;
        bench.name = null; bench.comps = null;   // the palette carries no recipe: spells do
        mix.solo = null; mix.soloSpell = null; benchScroll = 0; benchGen++;
    }
    String relPath(Path f) {
        try { return DIR.relativize(f.toAbsolutePath().normalize()).toString().replace('\\', '/'); }
        catch (Exception e) { return f.toString(); }
    }
    /** A scratch bench from any bench file (a family file from elsewhere keeps its spells): no family, autosaves to bench.sfx. */
    void loadBenchFile(Path f) {
        try {
            Family fm = parseFamily(Files.readAllLines(f));
            pushBenchUndo("");
            benchPlaying = false;
            family = null;
            installBench(fm.palette());
            rootHz = fm.palette().root > 0 ? fm.palette().root : ROOT_DEFAULT;
            sel = null; selSpell = null;
            setSpells(fm.spells());
            benchName = f.equals(BENCH_FILE) ? null : relPath(f);
            markEdit(); saveCfg();
            toast("opened " + f.getFileName() + " as a scratch bench (" + bench.layers.size() + " layers, " + bench.binds.size() + " binds" + (mix.spells.isEmpty() ? "" : ", " + mix.spells.size() + " spells") + ") — S saves it as a family");
        } catch (Exception e) { toast("open failed: " + e); }
    }
    void openBench() {
        JFileChooser fc = new JFileChooser((Files.isDirectory(REG_DIR) ? REG_DIR : PROJECTS_DIR).toFile());
        fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("bench files: a family (regulator/<family>.sfx) or a scratch bench", "sfx"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        Path f = fc.getSelectedFile().toPath().toAbsolutePath().normalize();
        String fam = familyOf(f);
        if (fam != null) loadFamily(fam); else loadBenchFile(f);
    }
    /** shift+S on the bench (S with no family): the bench and its spells become the family regulator/<name>.sfx, naming a
     *  scratch bench or forking the loaded family under a new name. */
    void saveFamilyAs() {
        String name = (String) JOptionPane.showInputDialog(this,
                "Save the bench and its spells as a family (regulator/<name>.sfx):" + (family != null ? "\nA new name forks " + family + " (its own file stays as last saved)." : ""),
                "Save family", JOptionPane.PLAIN_MESSAGE, null, null, family != null ? family : "");
        if (name == null) return;
        name = name.trim().replaceFirst("\\.sfx$", "").replaceAll("[^A-Za-z0-9_-]+", "_");
        if (name.isEmpty()) return;
        Path f = familyFile(name);
        if (Files.exists(f) && !name.equals(family) && JOptionPane.showConfirmDialog(this,
                "family " + name + " exists — overwrite it?", "Save family", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION)
            return;
        try {
            Files.createDirectories(REG_DIR);
            String old = family;
            family = name;
            String txt = familyText();
            saveVersioned(f, txt);
            savedText = txt; unsaved = false;
            if (old != null) Files.deleteIfExists(workingFile(old));   // its edits went into the new family
            Files.deleteIfExists(workingFile(name));
            benchName = relPath(f); benchDirty = false; familyGen++; benchGen++;
            saveCfg();
            toast("saved " + relPath(f) + " — edits autosave to a working copy, S saves again");
        } catch (Exception e) { toast("save failed: " + e); }
    }
    /** The `new spell` button: a spell joins the loaded family with its recipe (prefilled from the machine's sigil when one is
     *  on the arms) and, if asked, every palette layer at its current values as the lock targets. */
    void newSpell() {
        if (family == null) { toast("save the bench as a family first (S) — spells live in the family file"); return; }
        String pre = machine != null && machine.frame != null && machine.frame.isVisible() ? machine.currentSigil() : "tier=1 ";
        JTextField idF = new JTextField("", 14), rcF = new JTextField(pre, 28);
        JCheckBox allC = new JCheckBox("start with every palette layer at its current values", false);
        JPanel p = new JPanel(new GridLayout(0, 2, 4, 4));
        p.add(new JLabel("id (e.g. fire_bolt)")); p.add(idF);
        p.add(new JLabel("recipe: tier=N [secret=1] [rtol=0.1] X3p1r0.7 Y2p0 …")); p.add(rcF);
        p.add(new JLabel("")); p.add(allC);
        if (JOptionPane.showConfirmDialog(this, p, "New spell of " + family, JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        String id = idF.getText().trim().replaceAll("[^A-Za-z0-9_-]+", "_").toLowerCase(Locale.ROOT);
        if (id.isEmpty()) { toast("a spell needs an id"); return; }
        if (spell(id) != null) { toast("spell " + id + " exists — its recipe… button edits the recipe"); return; }
        Bench r = parseRecipe(rcF.getText());
        pushUndo("");
        Bench b = new Bench();
        if (r != null) { b.comps = r.comps; b.tier = r.tier; b.secret = r.secret; b.rtol = r.rtol; }
        if (allC.isSelected()) for (Clip c : bench.layers) { Clip n = copyClip(c); n.lmute = false; n.range = null; n.rnote = null; b.layers.add(n); }
        Spell sp = makeSpell(id, b);
        ArrayList<Spell> out = new ArrayList<>(mix.spells); out.add(sp); setSpells(out);
        markSpellDirty(sp);
        String prob = recipeProblem(b);
        toast("spell " + id + " added to " + family
                + (sp.recipe == null ? " — no recipe yet, so the machine cannot score it (recipe… sets one)" : prob != null ? "   — WARNING, unbuildable: " + prob : RegulatorCore.degenerate(sp.recipe) ? "   — WARNING: this trace retraces itself into an open line" : "")
                + "; a palette row's menu pushes layers into it");
    }
    void deleteSpell(Spell sp) {
        if (JOptionPane.showConfirmDialog(this, "Delete spell " + sp.id + " from " + family + "? (ctrl+Z undoes)", "Delete spell", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        pushUndo("");
        ArrayList<Spell> out = new ArrayList<>(mix.spells); out.remove(sp); setSpells(out);
        if (selSpell == sp) { sel = null; selSpell = null; }
        collapsed.remove(sp.id);
        markSpellDirty(sp);
        toast("spell " + sp.id + " deleted");
    }
    /** N: a fresh scratch bench. The loaded family is left as it is on disk; the panel brings it back. */
    void clearBench() {
        pushBenchUndo("");
        benchPlaying = false;
        String was = family;
        family = null; setSpells(new ArrayList<>());
        installBench(new Bench());
        sel = null; selSpell = null; benchName = null;
        markEdit(); saveCfg();
        toast("scratch bench" + (was != null ? " — family " + was + " is untouched, pick it in the panel to come back" : "") + " (ctrl+Z undoes)");
    }

    // ---- bench undo (whole-bench text snapshots; pushUndo / commitPending route here in bench mode)
    void pushBenchUndo(String tag) {
        long now = System.currentTimeMillis();
        if (!tag.isEmpty() && tag.equals(lastOpTag) && now - lastOpAt < 1200) { lastOpAt = now; return; }
        lastOpTag = tag; lastOpAt = now;
        bUndo.push(benchSnap());
        if (bUndo.size() > 100) bUndo.removeLast();
        bRedo.clear();
    }
    void restoreBench(BenchSnap snap) {
        Family fm = parseFamily(Arrays.asList(snap.text.split("\n")));
        String selId = sel != null ? sel.id : null, selSp = selSpell != null ? selSpell.id : null;
        family = snap.family;
        installBench(fm.palette());
        setSpells(fm.spells());
        Spell sp = selSp != null ? spell(selSp) : null;
        selSpell = sp; sel = sp != null ? sp.bench.byId(selId) : bench.byId(selId);
        if (sel == null) selSpell = null;
        markEdit(); saveCfg();
    }
    void benchUndo() {
        if (bUndo.isEmpty()) { toast("nothing to undo"); return; }
        bRedo.push(benchSnap());
        restoreBench(bUndo.pop());
        lastOpTag = "";
        toast("undo");
    }
    void benchRedo() {
        if (bRedo.isEmpty()) { toast("nothing to redo"); return; }
        bUndo.push(benchSnap());
        restoreBench(bRedo.pop());
        lastOpTag = "";
        toast("redo");
    }
    /** Mouse-press bookkeeping for a drag: the undo snapshot is taken now, committed on the first change. */
    void grabUndo() { if (benchOn) pendingBench = benchSnap(); else pendingSnap = snapshot(); }

    // ---- bench UI: the layer rows take the timeline's place
    static final String[] BENCH_ACTIONS = {"open", "save as", "new spell", "panel", "browser", "timeline"};
    String[] actions() { return benchOn ? BENCH_ACTIONS : ACTIONS; }
    int benchRowH() { return 26; }
    int benchRowsY() { return rulerY() + 26; }
    int benchRowsN() { return Math.max(1, (panelY() - 8 - benchRowsY()) / benchRowH()); }
    Rectangle benchRowRect(int i) { return new Rectangle(8, benchRowsY() + (i - benchScroll) * benchRowH(), getWidth() - 20, benchRowH() - 2); }
    Rectangle levelRect(int i) { Rectangle r = benchRowRect(i); return new Rectangle(r.x + r.width - 400, r.y + 8, 110, 9); }

    void toggleBench() {
        rollTrack = -1;
        benchOn = !benchOn;
        playing = false; benchPlaying = false; solo = null; mix.solo = null; sel = null;
        dragMode = DR_NONE;
        saveCfg();
        toast(benchOn ? "bench: layers sound together; signals drive them — J opens the regulator panel, H returns to the timeline"
                      : "timeline");
    }
    void toggleBenchPlay() {
        if (!benchPlaying) { seekTo = 0; benchPlaying = true; }
        else benchPlaying = false;
    }
    void selectLayer(int d) {
        java.util.List<BenchRow> rows = benchRows();
        if (rows.isEmpty()) return;
        int i = -1;
        for (int k = 0; k < rows.size(); k++) if (rows.get(k).clip() == sel && sel != null) { i = k; break; }
        do { i = Math.max(0, Math.min(rows.size() - 1, i + (d == 0 ? 1 : d))); } while (rows.get(i).kind() == ROW_SPELL && i > 0 && i < rows.size() - 1);
        if (rows.get(i).kind() == ROW_SPELL) return;
        sel = rows.get(i).clip(); selSpell = rows.get(i).spell();
        if (i < benchScroll) benchScroll = i;
        if (i >= benchScroll + benchRowsN()) benchScroll = i - benchRowsN() + 1;
    }
    /** A palette layer's live level (its own), or where the blend currently sits for a spell's layer of the same id. */
    Clip liveRef(Clip c, Spell sp) { if (sp == null) return c; Clip pal = bench.byId(c.id); return pal != null && pal.type == c.type ? pal : c; }

    void paintBench(Graphics2D g, int w) {
        int y0 = rulerY();
        g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        g.setColor(new Color(245, 235, 215));
        int n = bench.layers.size();
        java.util.List<BenchRow> rows = benchRows();
        g.drawString(String.format(Locale.ROOT, "BENCH  %s   %d layer%s   %s   score %.2f → blend %.0f%%   family %s",
                benchName != null ? benchName + (benchDirty ? " *" : "") : "(scratch bench)", n, n == 1 ? "" : "s", benchPlaying ? "▶" : "‖",
                sigVal[SIG_SCORE], 100 * blendW(), family != null ? family + " (" + mix.spells.size() + " spell" + (mix.spells.size() == 1 ? "" : "s") + ", autosaves)" : "none — S saves the bench as one"), tlX() - 40, y0 + 14);
        g.setColor(new Color(60, 60, 60));
        g.drawLine(8, y0 + 20, w - 12, y0 + 20);
        g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        if (rows.isEmpty()) {
            g.setColor(Color.GRAY);
            g.drawString("no layers yet — 1-9/0 add a synth layer, W imports a recording, A opens the sample browser (its adds land here),", 20, benchRowsY() + 20);
            g.drawString("shift+H sends the selected timeline clip over. Every layer sounds at once while the bench plays (SPACE).", 20, benchRowsY() + 38);
            return;
        }
        int vis = benchRowsN(), total = rows.size();
        benchScroll = Math.max(0, Math.min(benchScroll, Math.max(0, total - vis)));
        Shape clip0 = g.getClip();
        g.clipRect(0, benchRowsY() - 2, w, vis * benchRowH() + 4);
        for (int i = benchScroll; i < Math.min(total, benchScroll + vis); i++) {
            BenchRow row = rows.get(i);
            Rectangle r = benchRowRect(i);
            if (row.kind() == ROW_SPELL) {   // a spell's group header: click folds it
                Spell sp = row.spell();
                g.setColor(new Color(28, 24, 18));
                g.fillRect(r.x, r.y, r.width, r.height);
                g.setColor(new Color(255, 214, 110));
                g.drawString((collapsed.contains(sp.id) ? "▸ " : "▾ ") + "spell " + sp.id, r.x + 8, r.y + 17);
                g.setColor(new Color(170, 150, 110));
                g.drawString(String.format(Locale.ROOT, "%-22s score %.2f → blend %3.0f%%   %d layer%s%s%s", sp.name.length() > 22 ? sp.name.substring(0, 21) + "…" : sp.name,
                        spellScore.getOrDefault(sp.id, 0.0), 100 * sp.w, sp.bench.layers.size(), sp.bench.layers.size() == 1 ? "" : "s",
                        sp.recipe == null ? "   no recipe" : "", "") + (blendBind(sp) != null ? "   blend: " + blendBind(sp).sig + " " + (blendBind(sp).auto() ? "0.55..1" : fmtNum5(blendBind(sp).lo) + ".." + fmtNum5(blendBind(sp).hi)) + (blendBind(sp).map().isEmpty() ? "" : " " + blendBind(sp).map()) : ""), r.x + 8 + 27 * 7, r.y + 17);
                continue;
            }
            Clip c = row.clip(); Spell sp = row.spell();
            boolean spellRow = row.kind() == ROW_SPELL_LAYER;
            int x0 = r.x + (spellRow ? 20 : 0);
            boolean isSel = c == sel, muted = mix.solo != null ? mix.solo != c : c.lmute;
            g.setColor(isSel ? new Color(42, 42, 42) : spellRow ? (i % 2 == 0 ? new Color(20, 18, 14) : new Color(26, 23, 18)) : i % 2 == 0 ? new Color(16, 16, 16) : new Color(23, 23, 23));
            g.fillRect(r.x, r.y, r.width, r.height);
            // mute box (and solo, palette rows only)
            g.setColor(c.lmute ? new Color(180, 60, 60) : new Color(60, 60, 60));
            if (c.lmute) g.fillRect(x0 + 4, r.y + 5, 14, 14); else g.drawRect(x0 + 4, r.y + 5, 14, 14);
            g.setColor(c.lmute ? Color.WHITE : Color.GRAY);
            g.drawString("M", x0 + 7, r.y + 17);
            {
                boolean so = mix.solo == c;
                g.setColor(so ? new Color(90, 200, 160) : new Color(60, 60, 60));
                if (so) g.fillRect(x0 + 24, r.y + 5, 14, 14); else g.drawRect(x0 + 24, r.y + 5, 14, 14);
                g.setColor(so ? Color.BLACK : Color.GRAY);
                g.drawString("S", x0 + 28, r.y + 17);
            }
            Color tc = TYPE_COLORS[c.type];
            g.setColor(new Color(tc.getRed(), tc.getGreen(), tc.getBlue(), muted ? 90 : 220));
            g.fillRect(x0 + 46, r.y + 5, 6, 14);
            g.setColor(isSel ? Color.WHITE : muted ? Color.GRAY : Color.LIGHT_GRAY);
            g.drawString(String.format(Locale.ROOT, "%-14s", c.id.length() > 14 ? c.id.substring(0, 14) : c.id), x0 + 60, r.y + 17);
            g.setColor(muted ? new Color(90, 90, 90) : Color.GRAY);
            String nm = c.name.length() > 28 ? c.name.substring(0, 27) + "…" : c.name;
            g.drawString(String.format(Locale.ROOT, "%-29s %-8s", nm, TYPE_NAMES[c.type]), x0 + 60 + 15 * 7, r.y + 17);
            // level bar: the layer's own (target) level, and a white tick where the sound is right now
            Rectangle lr = levelRect(i);
            g.setColor(new Color(70, 70, 70));
            g.drawRect(lr.x, lr.y, lr.width, lr.height);
            double lmax = spec(c.type, P_LEVEL).max();
            g.setColor(new Color(tc.getRed(), tc.getGreen(), tc.getBlue(), muted ? 60 : 170));
            g.fillRect(lr.x + 1, lr.y + 1, (int) (Math.min(1, c.p[P_LEVEL] / lmax) * (lr.width - 1)), lr.height - 1);
            Clip ref = liveRef(c, sp);
            double[] m = ref.mod;
            if (m != null && benchPlaying && !muted) {
                int lx = lr.x + 1 + (int) (Math.max(0, Math.min(1, (ref.p[P_LEVEL] + m[P_LEVEL]) / lmax)) * (lr.width - 2));
                g.setColor(Color.WHITE);
                g.drawLine(lx, lr.y - 2, lx, lr.y + lr.height + 2);
            }
            g.setColor(Color.GRAY);
            g.drawString(spellRow ? "target" : "level", lr.x - 46, r.y + 17);
            // right: what the layer is and what moves it
            String tag = c.on != ON_NONE ? String.format(Locale.ROOT, "on %s %.2fs", ON_NAMES[c.on], c.dur) : "endless";
            g.setColor(c.on != ON_NONE ? new Color(255, 200, 120) : new Color(120, 120, 120));
            g.drawString(tag, lr.x + lr.width + 14, r.y + 17);
            g.setColor(new Color(120, 120, 120));
            if (spellRow) g.drawString(bench.byId(c.id) != null ? "shared with the palette" : "this spell only", lr.x + lr.width + 14 + 16 * 7, r.y + 17);
            else {
                int nb = 0, nr = c.range != null ? c.range.size() : 0;
                for (Bind b : bench.binds) if (b.layer.equals("*") || b.layer.equals(c.id)) nb++;
                g.drawString((nb > 0 ? nb + " bind" + (nb > 1 ? "s" : "") : "") + (nr > 0 ? (nb > 0 ? " · " : "") + nr + " range" + (nr > 1 ? "s" : "") : ""),
                        lr.x + lr.width + 14 + 16 * 7, r.y + 17);
            }
        }
        g.setClip(clip0);
        if (total > vis) {
            g.setColor(Color.GRAY);
            g.drawString(String.format(Locale.ROOT, "↕ %d-%d of %d (wheel scrolls)", benchScroll + 1, Math.min(total, benchScroll + vis), total), w - 12 - 30 * 7, y0 + 14);
        }
    }

    void benchClick(MouseEvent e) {
        int mx = e.getX(), my = e.getY();
        if (my < benchRowsY()) return;
        java.util.List<BenchRow> rows = benchRows();
        int row = (my - benchRowsY()) / benchRowH() + benchScroll;
        if (row < 0 || row >= rows.size() || row - benchScroll >= benchRowsN()) { if (!SwingUtilities.isRightMouseButton(e)) { sel = null; selSpell = null; } return; }
        BenchRow br = rows.get(row);
        Rectangle r = benchRowRect(row);
        if (br.kind() == ROW_SPELL) {
            if (SwingUtilities.isRightMouseButton(e)) { spellMenu(br.spell(), mx, my); return; }
            if (!collapsed.remove(br.spell().id)) collapsed.add(br.spell().id);
            return;
        }
        Clip c = br.clip(); Spell sp = br.spell();
        int x0 = r.x + (sp != null ? 20 : 0);
        if (SwingUtilities.isRightMouseButton(e)) { sel = c; selSpell = sp; if (sp != null) spellLayerMenu(c, sp, mx, my); else layerMenu(c, mx, my); return; }
        if (mx >= x0 + 4 && mx < x0 + 18) { if (sp == null) { pushUndo(""); c.lmute = !c.lmute; markEdit(); } else { pushUndo(""); c.lmute = !c.lmute; markSpellDirty(sp); } return; }
        if (mx >= x0 + 24 && mx < x0 + 38) { toggleSolo(c, sp); return; }
        sel = c; selSpell = sp;
        Rectangle lr = levelRect(row);
        if (new Rectangle(lr.x - 2, lr.y - 5, lr.width + 4, lr.height + 10).contains(mx, my)) {
            grabUndo(); dragMode = DR_LEVEL; setLevel(mx); return;
        }
        if (e.getClickCount() >= 2 && sp == null) renameLayer(c);
    }
    /** The spell group's menu: fold, recipe, and bringing palette layers in. */
    void spellMenu(Spell sp, int mx, int my) {
        JPopupMenu m = new JPopupMenu();
        m.add(item(collapsed.contains(sp.id) ? "expand" : "fold", () -> { if (!collapsed.remove(sp.id)) collapsed.add(sp.id); }));
        m.add(item("recipe…  (" + recipeText(sp.bench) + ")", () -> recipeDialog(sp, null)));
        m.add(item("lock  (score → 1, fires its on=lock one-shots)", () -> { spellScore.put(sp.id, 1.0); fireSpell(sp.id, ON_LOCK); if (bpanel != null) bpanel.pull(); }));
        m.addSeparator();
        JMenu add = new SubMenu("add a palette layer at its current values");
        for (Clip pc : bench.layers) add.add(item(pc.id + (sp.bench.byId(pc.id) != null ? "  (replace)" : ""), () -> addLayerToSpell(pc, sp)));
        m.add(add);
        m.addSeparator();
        m.add(item("delete spell " + sp.id + "…", () -> deleteSpell(sp)));
        pop(m, this, mx, my);
    }
    /** Copies a palette layer into a spell as its target values (replacing the spell's layer of that id). */
    void addLayerToSpell(Clip pc, Spell sp) {
        pushUndo("");
        Clip n = copyClip(pc); n.lmute = false; n.range = null; n.rnote = null;
        Clip old = sp.bench.byId(pc.id);
        if (old != null) sp.bench.layers.set(sp.bench.layers.indexOf(old), n); else sp.bench.layers.add(n);
        markSpellDirty(sp);
        toast(pc.id + " → " + sp.id + " at its current values");
    }
    void spellLayerMenu(Clip c, Spell sp, int mx, int my) {
        JPopupMenu m = new JPopupMenu();
        Clip pal = bench.byId(c.id);
        if (pal != null && pal.type == c.type) m.add(item("take the palette's current values", () -> { pushUndo(""); System.arraycopy(pal.p, 0, c.p, 0, c.p.length); markSpellDirty(sp); }));
        m.addSeparator();
        for (int on = 0; on < ON_NAMES.length; on++) {
            final int o = on;
            JCheckBoxMenuItem it = new JCheckBoxMenuItem(on == ON_NONE ? "endless layer (a bed)" : "one-shot, fires on " + ON_NAMES[on], c.on == on);
            it.addActionListener(e -> { if (c.on != o) { pushUndo(""); c.on = o; c.dur = o == ON_NONE ? ENDLESS : (c.dur >= ENDLESS / 2 ? naturalDur(c) : c.dur); markSpellDirty(sp); } });
            m.add(it);
        }
        m.addSeparator();
        m.add(item("remove from " + sp.id + "  (DEL)", () -> removeSpellLayer(c, sp)));
        pop(m, this, mx, my);
    }
    void removeSpellLayer(Clip c, Spell sp) {
        pushUndo("");
        sp.bench.layers.remove(c);
        if (sel == c) { sel = null; selSpell = null; }
        if (mix.solo == c) { mix.solo = null; mix.soloSpell = null; }
        markSpellDirty(sp);
    }
    void setLevel(int mx) {
        if (sel == null) return;
        java.util.List<BenchRow> rows = benchRows();
        int row = -1;
        for (int k = 0; k < rows.size(); k++) if (rows.get(k).clip() == sel) { row = k; break; }
        if (row < 0) return;
        Rectangle lr = levelRect(row);
        double u = Math.max(0, Math.min(1, (mx - lr.x) / (double) lr.width));
        double v = Math.round(u * spec(sel.type, P_LEVEL).max() * 200) / 200.0;
        if (sel.p[P_LEVEL] == v) return;
        commitPending();
        sel.p[P_LEVEL] = v;
        markEdit();
    }
    /** A menu entry. A label ending in two spaces and a parenthesised shortcut ("copy  (ctrl+C)") shows the shortcut
     *  in a column of its own on the right, the way menus show accelerators. */
    static JMenuItem item(String label, Runnable r) {
        java.util.regex.Matcher mt = HINTED.matcher(label);
        JMenuItem m = mt.matches() ? new HintItem(mt.group(1), mt.group(2)) : new JMenuItem(label);
        m.addActionListener(e -> r.run());
        return m;
    }
    static final java.util.regex.Pattern HINTED = java.util.regex.Pattern.compile("(.*\\S)\\s{2,}\\(([^()]+)\\)");
    /** A menu item with a grey hint (its shortcut) right-aligned after the label. */
    static class HintItem extends JMenuItem {
        final String hint;
        HintItem(String label, String hint) { super(label); this.hint = hint; }
        @Override public Dimension getPreferredSize() {
            Dimension d = super.getPreferredSize();
            return new Dimension(d.width + getFontMetrics(getFont()).stringWidth(hint) + 28, d.height);
        }
        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            g.setFont(getFont());
            FontMetrics fm = g.getFontMetrics();
            g.setColor(isArmed() ? getForeground() : Color.GRAY);
            ((Graphics2D) g).setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.drawString(hint, getWidth() - fm.stringWidth(hint) - 10, (getHeight() + fm.getAscent() - fm.getDescent()) / 2);
        }
    }

    // ---- menu placement: every popup opens through pop(), and every submenu is a SubMenu, so a menu stays inside the
    //      lab's window when it fits there (and on the monitor the click was on when it doesn't): near an edge it opens
    //      up or to the left instead of spilling onto the next screen.
    /** The area a menu should keep to: the window the menu chain started from, cut to the screen holding `at`; the
     *  whole screen when the menu is bigger than the window. */
    static Rectangle menuArea(Component c, Point at, Dimension d) {
        Rectangle scr = null;
        for (GraphicsDevice gd : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
            GraphicsConfiguration gc = gd.getDefaultConfiguration();
            if (gc.getBounds().contains(at)) {
                Insets in = Toolkit.getDefaultToolkit().getScreenInsets(gc);
                Rectangle b = gc.getBounds();
                scr = new Rectangle(b.x + in.left, b.y + in.top, b.width - in.left - in.right, b.height - in.top - in.bottom);
                break;
            }
        }
        if (scr == null) scr = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        Component root = c;
        while (root != null) {   // a submenu's popup: follow the chain back to the component the first menu opened on
            JPopupMenu pm = (JPopupMenu) SwingUtilities.getAncestorOfClass(JPopupMenu.class, root);
            if (root instanceof JPopupMenu jp) pm = jp;
            if (pm == null || pm.getInvoker() == null) break;
            root = pm.getInvoker();
        }
        Window w = root != null ? SwingUtilities.getWindowAncestor(root) : null;
        if (w != null && w.isShowing()) {
            Rectangle win = w.getBounds().intersection(scr);
            if (d.width <= win.width && d.height <= win.height) return win;
        }
        return scr;
    }
    /** Folds what a menu has past `max` pixels of height into a "more" submenu at its end (which folds again when it
     *  opens, if it must): whatever a list grows to, every entry can be reached. True when it had to. */
    static boolean fit(JPopupMenu m, int max) {
        if (m.getPreferredSize().height <= max || m.getComponentCount() < 4) return false;
        ArrayList<Component> tail = new ArrayList<>();
        JMenu more = new SubMenu("more");
        m.add(more);
        while (m.getPreferredSize().height > max && m.getComponentCount() > 3) {
            Component last = m.getComponent(m.getComponentCount() - 2);
            m.remove(last);
            tail.add(0, last);
        }
        for (Component x : tail) more.getPopupMenu().add(x);
        return true;
    }
    /** Shows a popup menu at (x, y) on `c`, kept inside menuArea: flipped left / up when it would run off it. */
    static void pop(JPopupMenu m, Component c, int x, int y) {
        if (GraphicsEnvironment.isHeadless() || !c.isShowing()) { m.show(c, x, y); return; }
        Dimension d = m.getPreferredSize();
        Point p = new Point(x, y);
        SwingUtilities.convertPointToScreen(p, c);
        Rectangle a = menuArea(c, p, d);
        if (fit(m, a.height)) { d = m.getPreferredSize(); a = menuArea(c, p, d); }
        int sx = p.x, sy = p.y;
        if (sx + d.width > a.x + a.width) sx = p.x - d.width;
        if (sy + d.height > a.y + a.height) sy = p.y - d.height;
        sx = Math.max(a.x, Math.min(sx, a.x + a.width - d.width));
        sy = Math.max(a.y, Math.min(sy, a.y + a.height - d.height));
        Point q = new Point(sx, sy);
        SwingUtilities.convertPointFromScreen(q, c);
        m.show(c, q.x, q.y);
    }
    /** A submenu that opens inside menuArea: to the left of its parent when there is no room on the right, and slid up
     *  rather than off the bottom. */
    static class SubMenu extends JMenu {
        SubMenu(String label) { super(label); }
        @Override public void setPopupMenuVisible(boolean b) {
            if (b && !GraphicsEnvironment.isHeadless() && isShowing()) {
                Point s = getLocationOnScreen();
                fit(getPopupMenu(), menuArea(this, new Point(s.x + getWidth() / 2, s.y + getHeight() / 2), getPopupMenu().getPreferredSize()).height);
            }
            super.setPopupMenuVisible(b);
        }
        @Override protected Point getPopupMenuOrigin() {
            Point o = super.getPopupMenuOrigin();
            if (GraphicsEnvironment.isHeadless() || !isShowing()) return o;
            Dimension d = getPopupMenu().getPreferredSize();
            Point s = getLocationOnScreen();
            Rectangle a = menuArea(this, new Point(s.x + getWidth() / 2, s.y + getHeight() / 2), d);
            int x = s.x + o.x, y = s.y + o.y;
            if (x + d.width > a.x + a.width) x = s.x - d.width;   // the left side of the parent menu
            if (x < a.x) x = s.x + getWidth();
            x = Math.max(a.x, Math.min(x, a.x + a.width - d.width));
            y = Math.max(a.y, Math.min(y, a.y + a.height - d.height));
            return new Point(x - s.x, y - s.y);
        }
    }
    void layerMenu(Clip c, int mx, int my) {
        JPopupMenu m = new JPopupMenu();
        m.add(item("rename id…  (" + c.id + ")", () -> renameLayer(c)));
        m.addSeparator();
        for (int on = 0; on < ON_NAMES.length; on++) {
            final int o = on;
            JCheckBoxMenuItem it = new JCheckBoxMenuItem(on == ON_NONE ? "endless layer (a bed)" : "one-shot, fires on " + ON_NAMES[on] + (on == ON_ACCEPT ? " (the crystal takes a latched motion: the chime)" : ""), c.on == on);
            it.addActionListener(e -> { if (c.on != o) setLayerOn(c, o); });
            m.add(it);
        }
        if (c.on != ON_NONE) {
            m.add(item(String.format(Locale.ROOT, "one-shot length…  (%.2fs)", c.dur), () -> {
                String in = (String) JOptionPane.showInputDialog(this, "Seconds this one-shot plays:", "Length", JOptionPane.PLAIN_MESSAGE, null, null, String.format(Locale.ROOT, "%.2f", c.dur));
                if (in == null) return;
                try { double d = Double.parseDouble(in.trim()); if (d > 0.01) { pushUndo(""); c.dur = d; markEdit(); } } catch (NumberFormatException ex) { toast("couldn't parse \"" + in + "\""); }
            }));
            m.add(item("fire it now  (P)", () -> fire(c)));
        }
        m.addSeparator();
        m.add(item("duplicate  (D)", () -> { sel = c; dupSel(); }));
        m.add(item("copy to the timeline at the playhead", () -> layerToTimeline(c)));
        if (c.type == SAMPLE || c.type == CHOIR || c.type == PARTIALS) {
            String pick = browserOn && browser != null ? browser.sel() : null;
            if (pick != null && !pick.equals(c.file)) m.add(item("swap source with " + pick + "  (the browser's pick)", () -> swapSource(c, pick)));
            m.add(item("swap source\u2026  (then dbl-click / ENTER a sample in the browser)", () -> {
                swapTarget = c;
                showBrowser(true);
                toast("pick a recording for " + c.id + " in the browser: dbl-click / ENTER swaps it in, keeping the id, values and binds (ESC cancels)");
            }));
        }
        if (!mix.spells.isEmpty()) {
            JMenu add = new SubMenu("add to a spell at these values");
            for (Spell sp : mix.spells) add.add(item(sp.id + (sp.bench.byId(c.id) != null ? "  (replace)" : ""), () -> addLayerToSpell(c, sp)));
            m.add(add);
        }
        m.add(item("remove  (DEL)", () -> removeLayer(c)));
        pop(m, this, mx, my);
    }
    /** Right-click on a slider in bench mode: value, range notes and binds for that param. */
    void sliderMenu(int i, int mx, int my) {
        Clip c = sel;
        if (c == null) return;
        PSpec s = spec(c.type, i);
        String pname = key(c.type, i);
        double[] r = c.range != null ? c.range.get(i) : null;
        JPopupMenu m = new JPopupMenu();
        m.add(item("type value…", () -> typeParam(i)));
        m.addSeparator();
        m.add(item(String.format(Locale.ROOT, "range low = here (%s)%s", fmtVal(c, i), r != null ? "   now " + fmtNum5(r[0]) : ""), () -> setRange(c, i, c.p[i], Double.NaN)));
        m.add(item(String.format(Locale.ROOT, "range high = here (%s)%s", fmtVal(c, i), r != null ? "   now " + fmtNum5(r[1]) : ""), () -> setRange(c, i, Double.NaN, c.p[i])));
        m.add(item("type range…", () -> {
            String in = (String) JOptionPane.showInputDialog(this, s.name() + " range that sounds good: low high  (spec " + fmtNum(s.min()) + " .. " + fmtNum(s.max()) + ")",
                    "Range", JOptionPane.PLAIN_MESSAGE, null, null, r != null ? fmtNum5(r[0]) + " " + fmtNum5(r[1]) : fmtNum(s.min()) + " " + fmtNum(s.max()));
            if (in == null) return;
            String[] t = in.trim().split("[\\s,]+");
            try { setRange(c, i, Double.parseDouble(t[0]), Double.parseDouble(t[t.length > 1 ? 1 : 0])); }
            catch (Exception ex) { toast("couldn't parse \"" + in + "\" — type two numbers"); }
        }));
        m.add(item("note…" + (c.rnote != null && c.rnote.get(i) != null ? "  (" + c.rnote.get(i) + ")" : ""), () -> {
            String in = (String) JOptionPane.showInputDialog(this, "Note on " + c.id + "." + s.name() + " (what this range does, what to avoid):", "Note", JOptionPane.PLAIN_MESSAGE, null, null,
                    c.rnote != null && c.rnote.get(i) != null ? c.rnote.get(i) : "");
            if (in == null) return;
            pushUndo("");
            if (c.range == null || !c.range.containsKey(i)) setRange(c, i, s.min(), s.max());
            if (c.rnote == null) c.rnote = new HashMap<>();
            if (in.isBlank()) c.rnote.remove(i); else c.rnote.put(i, in.trim());
            benchGen++; markEdit();
        }));
        if (r != null) m.add(item("clear range", () -> clearRange(c, i)));
        m.addSeparator();
        JMenu bm = new SubMenu("bind a signal to " + c.id + "." + s.name());
        for (String sg : signalChoices()) bm.add(item(sg, () -> addBind(sg, c.id, pname)));
        m.add(bm);
        JMenu bAll = new SubMenu("bind a signal to every layer's " + s.name());
        for (String sg : signalChoices()) bAll.add(item(sg, () -> addBind(sg, "*", pname)));
        m.add(bAll);
        for (Bind b : bindsOn(c, i)) m.add(item("remove bind " + b.sig + " → " + b.layer + "." + b.param, () -> removeBind(b)));
        pop(m, this, mx, my);
    }

    void showBenchPanel(boolean on) {
        if (frame == null) return;
        if (bpanel == null) bpanel = new BenchPanel(this);
        if (on == bpanelOn && on == (bpanel.getParent() != null)) return;
        dock(bpanel, on);
        bpanelOn = on;
        saveCfg();
        if (!on) requestFocusInWindow();
    }
    void toggleBenchPanel() { showBenchPanel(!bpanelOn); }

    // ---- the machine window (U): the regulator as the game plays it (sfxlab.runtime.ConductedMachine), driving the bench
    Machine machine;
    void showMachine() {
        if (machine == null) machine = new Machine(this);
        machine.open();
    }

    /** The regulator machine, conducted: the same {@link ConductedMachine} the game runs, worked on the stage with
     *  the mouse the way the game's three casts work it. Hold the left button for crescendo and the right for
     *  diminuendo on what the pointer is over when the button goes down (the thread stays on it until the button
     *  comes up); the middle button, or T, is the toggle.
     *  <pre>
     *    the aiming arm's crystal   crescendo / diminuendo: the reach of the component in hand
     *    the composite figure       crescendo / diminuendo: the aim, and so the ratio;  toggle: plant the component
     *    the component in hand      crescendo / diminuendo: its phase
     *    a planted component        toggle: take it back in hand
     *    the seated crystal         toggle: the next arm aims;  crescendo while a sigil holds: voice it
     *  </pre>
     *  While "drive the bench" is on and the receiver is powered, the core's signals replace the panel's sliders
     *  every frame and its events fire the bench's one-shots; unpowered or closed, the panel's own values come
     *  back and a solo (P) is the authored layer. */
    static class Machine extends JPanel {
        final SfxLab lab;
        ConductedMachine cm;
        RegulatorCore core;                 // cm.core
        RegulatorCore.Recipe pinned;        // the blueprint shown, and what auto-play goes for; the machine itself is free
        int seenFamily = -1;
        final JPanel tg = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        final ButtonGroup tgGroup = new ButtonGroup();
        final Autopilot auto = new Autopilot(System.nanoTime());
        final JToggleButton autoB = new JToggleButton("▶ auto-play"), pauseB = new JToggleButton("freeze");
        final JSlider speedS = new JSlider(5, 40, 10);
        final JCheckBox mistakesB = new JCheckBox("mistakes", true), anyB = new JCheckBox("any spell", false);
        final JSlider snapS = new JSlider(2, 30, 10), periodS = new JSlider(10, 80, (int) Math.round(RegulatorCore.DRAW_PERIOD * 10));
        final JLabel snapL = new JLabel(), periodL = new JLabel();
        JFrame frame;
        final Stage stage = new Stage();
        final JToggleButton power = new JToggleButton("Seat crystal");
        final JCheckBox driveB = new JCheckBox("drive the bench", true), valsB = new JCheckBox("show values");
        final JComboBox<String> viewBox = new JComboBox<>(new String[]{"orbit", "front", "top"});
        final java.util.List<JToggleButton> targetB = new ArrayList<>();
        final JTextArea status = new JTextArea(2, 30);
        final JTextArea vals = new JTextArea(8, 30);
        String flash; long flashUntil;
        long lastNs; double flashV; int frameNo, voicedCount;
        double yaw, elev = 0.5, dYaw, dElev, ext = 1, turn;

        // ---- the hand: what the thread is on
        enum On { ARM, COMPOSITE, COMPONENT, CRYSTAL }
        record Pick(On on, int axis, int slot, double x, double y, double r, boolean selected) {}
        final java.util.List<Pick> picks = new ArrayList<>();
        Pick thread; boolean threadRising, threadVoiced; double threadHeld;
        final Point mouse = new Point(-1, -1);

        Machine(SfxLab lab) {
            this.lab = lab;
            setLayout(new BorderLayout(6, 6));
            setBackground(Color.BLACK);
            add(stage, BorderLayout.CENTER);
            JPanel ctl = new JPanel(); ctl.setLayout(new BoxLayout(ctl, BoxLayout.Y_AXIS));
            ctl.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
            Font mono = new Font(Font.MONOSPACED, Font.PLAIN, 12);
            rebuildCore();
            ctl.add(tg);
            JPanel pw = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
            power.addActionListener(e -> {
                core.power(power.isSelected());
                if (!power.isSelected()) { endThread(); cm.clear(); }
                if (driveB.isSelected() && lab.benchOn) { if (power.isSelected()) { if (!lab.benchPlaying) lab.toggleBenchPlay(); } else lab.stopBench(); }
                power.setText(power.isSelected() ? "Take crystal" : "Seat crystal");
            });
            pw.add(power); pw.add(new JLabel("view")); pw.add(viewBox);
            ctl.add(pw);
            ctl.add(section("the casts — on the stage, as in the game"));
            JTextArea help = new JTextArea(
                    "hold LEFT  = crescendo     hold RIGHT = diminuendo\n"
                  + "MIDDLE click, or T  = toggle\n\n"
                  + "aiming arm's crystal   cresc / dim: reach\n"
                  + "composite figure       cresc / dim: the aim (ratio)\n"
                  + "                       toggle: plant\n"
                  + "component in hand      cresc / dim: phase\n"
                  + "planted component      toggle: take it back\n"
                  + "seated crystal         toggle: next arm aims\n"
                  + "                       cresc at a lock: voice");
            help.setFont(mono); help.setEditable(false); help.setOpaque(false); help.setFocusable(false);
            help.setMaximumSize(new Dimension(380, 170));
            ctl.add(help);
            JPanel cmRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
            snapS.setPreferredSize(new Dimension(110, 20));
            snapS.setToolTipText("the acceptance window, the same at every ratio: let go inside it and the crystal takes the motion onto the integer. The difficulty scaler");
            snapS.addChangeListener(e -> { core.snapTol = snapS.getValue() / 100.0; snapLabel(); });
            cmRow.add(new JLabel("acceptance")); cmRow.add(snapS); cmRow.add(snapL);
            ctl.add(cmRow);
            JPanel pr = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
            periodS.setPreferredSize(new Dimension(110, 20));
            periodS.setToolTipText("the receiver's period: how long the figure takes to go round once. The tempo of everything; the ratios, the wells and the levels of the signals do not change with it");
            periodS.addChangeListener(e -> { core.setDrawPeriod(periodS.getValue() / 10.0); snapLabel(); });
            pr.add(new JLabel("period")); pr.add(periodS); pr.add(periodL);
            ctl.add(pr);
            snapLabel();
            ctl.add(section("the sigil"));
            JPanel rs = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
            JButton recipeB = new JButton("→ recipe");
            recipeB.setToolTipText("write the components on the machine (rounded to their stations) as the pinned spell's recipe");
            recipeB.addActionListener(e -> captureRecipe());
            JButton clearB = new JButton("clear");
            clearB.setToolTipText("a fresh machine: every component gone, the aim at rest");
            clearB.addActionListener(e -> { endThread(); cm.clear(); });
            rs.add(recipeB); rs.add(clearB); rs.add(driveB); rs.add(valsB);
            ctl.add(rs);
            ctl.add(section("auto-play — a player conducts toward the pinned spell"));
            JPanel ap = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
            autoB.addActionListener(e -> { if (autoB.isSelected()) { if (!power.isSelected()) power.doClick(); auto.start(); } else { auto.stop(); } });
            pauseB.setToolTipText("stop the machine's time: the figure and auto-play hold still, the signals stay put, and the layers can be tuned against this exact moment");
            pauseB.addActionListener(e -> auto.paused = pauseB.isSelected());
            speedS.setPreferredSize(new Dimension(90, 20)); speedS.setToolTipText("the player's hands, ×0.5 .. ×4");
            speedS.addChangeListener(e -> auto.speed = speedS.getValue() / 10.0);
            mistakesB.setToolTipText("meander now and then: settle on the next station first, hear it, and come back");
            anyB.setToolTipText("after each voicing, pin a random spell of the family and go for that one");
            mistakesB.addActionListener(e -> auto.mistakes = mistakesB.isSelected());
            anyB.addActionListener(e -> auto.anySpell = anyB.isSelected());
            ap.add(autoB); ap.add(pauseB); ap.add(new JLabel("speed")); ap.add(speedS);
            ctl.add(ap);
            JPanel ap2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
            ap2.add(mistakesB); ap2.add(anyB);
            ctl.add(ap2);
            status.setFont(new Font(Font.SANS_SERIF, Font.ITALIC, 13));
            status.setEditable(false); status.setLineWrap(true); status.setWrapStyleWord(true); status.setOpaque(false);
            status.setMaximumSize(new Dimension(380, 40));
            ctl.add(status);
            vals.setFont(mono); vals.setEditable(false);
            JScrollPane vs = new JScrollPane(vals); vs.setPreferredSize(new Dimension(360, 220));
            ctl.add(vs);
            ctl.add(Box.createVerticalGlue());
            for (Component k : ctl.getComponents()) if (k instanceof JComponent jc) jc.setAlignmentX(LEFT_ALIGNMENT);
            tg.setLayout(new GridLayout(0, 2, 4, 2));   // the blueprints two to a row: the panel stays narrow and the stage gets the window
            ctl.setPreferredSize(new Dimension(400, 700));
            add(ctl, BorderLayout.EAST);
            new javax.swing.Timer(33, e -> { if (frame != null) frameTick(); }).start();   // only once it is a window: a headless test steps it itself
        }
        /** The components on the machine as recipe text: integer ratios, phases, and the reaches as targets. */
        String currentSigil() {
            java.util.List<RegulatorCore.Eng> eng = core.engaged();
            StringBuilder sb = new StringBuilder("tier=" + (pinned != null ? pinned.tier : 1));
            if (pinned != null && pinned.secret) sb.append(" secret=1");
            for (RegulatorCore.Eng e : eng) {
                double amp = Math.max(0.05, Math.min(1, Math.round(e.amp() * 20) / 20.0));   // the reach target, to 0.05
                sb.append(' ').append("XYZ".charAt(e.axis())).append((int) Math.max(1, Math.round(e.r()))).append('p').append(e.ph()).append(amp != 1 ? "r" + fmtNum5(amp) : "");
            }
            return sb.toString();
        }
        void captureRecipe() {
            if (pinned == null) return;
            Spell sp = lab.spell(pinned.id);
            if (sp == null) { lab.toast("the pinned blueprint is not a spell of the loaded family (pick the family in the panel, J)"); return; }
            if (core.engaged().isEmpty()) { lab.toast("nothing on the machine — build the components first"); return; }
            String text = currentSigil();
            Bench r = parseRecipe(text);
            RegulatorCore.Recipe probe = new RegulatorCore.Recipe(sp.id, sp.name, r.tier, "", r.secret, r.comps);
            String prob = recipeProblem(r);
            String warn = prob != null ? "\n\nWARNING, unbuildable: " + prob : RegulatorCore.degenerate(probe) ? "\n\nWARNING: this trace retraces itself into an open line; it will read poorly as a sigil." : "";
            if (JOptionPane.showConfirmDialog(this, "Make this the recipe of " + sp.name + "?\n\n" + text + warn + "\n\n(the file keeps its layers; the machine scores the new sigil from now on)",
                    "Recipe", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
            lab.setSpellRecipe(sp, text);
        }
        void snapLabel() {
            snapL.setText(String.format(Locale.ROOT, "±%.2f of a ratio", core.acceptWindow(1)));
            periodL.setText(String.format(Locale.ROOT, "%.1f s", core.drawPeriod));
        }
        static JLabel section(String t) { JLabel l = new JLabel(t); l.setForeground(Color.GRAY); l.setBorder(BorderFactory.createEmptyBorder(6, 2, 0, 2)); return l; }
        void open() {
            if (frame == null) {
                frame = new JFrame("Harmonic Regulator — the machine");
                frame.setDefaultCloseOperation(JFrame.HIDE_ON_CLOSE);
                frame.addWindowListener(new WindowAdapter() { @Override public void windowClosing(WindowEvent e) { closed(); } });
                frame.add(this);
                frame.setSize(1180, 860);
                frame.setLocationByPlatform(true);
            }
            frame.setVisible(true); frame.toFront();
        }
        /** The window is closed: the session is over. Auto-play stops, the crystal comes out (the machine is cleared),
         *  the bench stops playing and the panel's sliders own the signals again, so reopening starts clean. */
        void closed() {
            auto.stop(); autoB.setSelected(false);
            auto.paused = false; pauseB.setSelected(false);
            endThread();
            if (power.isSelected()) power.doClick();
            if (lab.benchPlaying) lab.stopBench();
            lab.setSigDriven(false);
            lastNs = 0;
        }
        void notify(String m) { notify(m, 3.5); }
        void notify(String m, double sec) { flash = m; flashUntil = System.currentTimeMillis() + (long) (sec * 1000); }
        void pin(RegulatorCore.Recipe r) {
            pinned = r;
            for (JToggleButton b : targetB) if (b.isSelected() != (b.getClientProperty("recipe") == r)) b.setSelected(b.getClientProperty("recipe") == r);
            stage.repaint();
        }
        /** The machine follows the loaded family's roster (spell files with a recipe line); the blueprint buttons follow it. */
        void rebuildCore() {
            seenFamily = lab.familyGen;
            boolean wasOn = core != null && core.powered;
            endThread();
            cm = new ConductedMachine(lab.familyRecipes(), RegulatorCore.SLOTS, RegulatorCore.AXES);
            core = cm.core;
            core.power(wasOn);
            core.snapTol = snapS.getValue() / 100.0;
            core.setDrawPeriod(periodS.getValue() / 10.0);
            auto.stop(); autoB.setSelected(false);
            for (JToggleButton b : targetB) tgGroup.remove(b);
            targetB.clear(); tg.removeAll();
            pinned = null;
            for (RegulatorCore.Recipe r : core.recipes) {
                if (r.secret) continue;
                JToggleButton b = new JToggleButton(r.name + " " + new String[]{"", "I", "II", "III"}[r.tier]);
                b.putClientProperty("recipe", r);
                b.addActionListener(e -> pin(r));
                tgGroup.add(b); tg.add(b); targetB.add(b);
                if (pinned == null) pinned = r;
            }
            if (!targetB.isEmpty()) targetB.get(0).setSelected(true);
            tg.revalidate(); tg.repaint();
        }

        // ---- the casts
        /** A channel begins on what the pointer is over: the thread stays there until {@link #endThread}. */
        void beginThread(Pick p, boolean rising) {
            endThread();
            if (p == null || !core.powered || auto.on) return;
            if (p.on() == On.COMPOSITE && !cm.takeSelected()) return;
            thread = p; threadRising = rising; threadHeld = 0; threadVoiced = false;
        }
        void endThread() {
            if (thread != null) {
                if (thread.on() == On.COMPOSITE) cm.letGo();
                if (thread.on() == On.ARM) cm.reachLetGo();
                if (thread.on() == On.COMPONENT) cm.phaseLetGo();
            }
            thread = null;
        }
        /** A frame of the channel in hand, on the verbs' shipped curves. */
        void cast(double dt) {
            if (thread == null) return;
            threadHeld += dt;
            ConductedMachine.Verb v = threadRising ? ConductedMachine.CRESCENDO : ConductedMachine.DIMINUENDO;
            switch (thread.on()) {
                case COMPOSITE -> cm.push(v.aim(threadHeld, dt));
                case ARM -> cm.reach(v.reach(threadHeld, dt));
                case COMPONENT -> cm.phase(v.phase(threadHeld, dt));
                case CRYSTAL -> { if (threadRising && !threadVoiced && core.matched != null && threadHeld >= ConductedMachine.VOICE_SECONDS) { threadVoiced = true; voice(); } }
            }
        }
        /** One press of the toggle on what the pointer is over. */
        void toggle(Pick p) {
            if (!core.powered || auto.on) return;
            if (p == null) { notify("The toggle found nothing to press.", 1.5); return; }
            switch (p.on()) {
                case CRYSTAL -> { cm.nextAxis(); notify(RegulatorCore.AXIS[cm.selectedAxis()] + " aims.", 1.5); }
                case COMPOSITE -> notify(cm.plant() ? "Planted." : "Nothing in hand to plant: give the aiming arm's crystal some reach first.", 2.5);
                case COMPONENT -> { cm.select(p.axis(), p.slot()); notify("Taken back in hand.", 1.5); }
                default -> notify("The toggle does nothing there.", 1.5);
            }
        }
        /** Crescendo into the seated crystal while a sigil holds: the crystal is written and a fresh one seated. */
        boolean voice() {
            java.util.List<RegulatorCore.Snap> snap = core.voice();
            if (snap == null) return false;
            cm.clear();
            voicedCount++;
            flashV = 1;
            notify(core.lastVoiced.name + " voiced. A fresh crystal is in the socket.");
            return true;
        }
        /** What a press at this point lands on: for a channel the aiming arm's crystal, the composite, the component in
         *  hand or the seated crystal; for the toggle the seated crystal, the composite or a planted component. */
        Pick pickAt(Point at, boolean forToggle) {
            Pick best = null; double bestD = 1;
            for (Pick p : picks) {
                if (forToggle ? p.on() == On.ARM || (p.on() == On.COMPONENT && p.selected()) : p.on() == On.COMPONENT && !p.selected()) continue;
                double d = Math.hypot(at.x - p.x(), at.y - p.y()) / p.r();
                if (d < bestD) { bestD = d; best = p; }
            }
            return best;
        }

        void frameTick() {
            if (frame != null && !frame.isVisible()) { lastNs = 0; endThread(); lab.setSigDriven(false); return; }   // closed: nothing runs, the panel's sliders are free again
            long now = System.nanoTime();
            double dt = lastNs == 0 ? 1 / 60.0 : Math.min(0.05, (now - lastNs) / 1e9);
            lastNs = now;
            if (lab.familyGen != seenFamily) rebuildCore();
            step(dt);
        }
        /** One frame of machine time: the hand's cast (or the auto-player's), the machine, the hand-off to the bench. Tests call this with fixed dt. */
        void step(double dt) {
            // frozen: no machine time passes (the figure, auto-play), so the signals hold still and the layers can be
            // adjusted against exactly the state that was playing
            if (!auto.paused) {
                if (auto.on) auto.advance(dt * auto.speed); else cast(dt);
                cm.tick(dt);
            }
            flashV = Math.max(0, flashV - dt * 1.2);
            frameNo++;
            boolean driving = driveB.isSelected() && core.powered;   // an unpowered machine writes nothing: the signals are the panel's again
            lab.setSigDriven(driving);
            if (driving) {   // only while driving: with drive off the panel's sliders own the scores and signals
                for (RegulatorCore.Recipe r : core.recipes) lab.spellScore.put(r.id, core.eval.get(r.id).score);
                for (int i = 0; i < RegulatorCore.SIGNALS.length; i++) { int k = sigIdx(RegulatorCore.SIGNALS[i]); if (k >= 0) lab.sigVal[k] = core.signals[i]; }
                if (lab.bpanel != null && lab.bpanelOn && frameNo % 3 == 0) lab.bpanel.pull();   // 10 Hz is plenty for twelve sliders
            }
            for (String ev : core.events()) {
                if (ev.equals("lock")) { if (driving) lab.fireEvent(ON_LOCK, false, false); }
                else if (ev.equals("unlock")) { if (driving) lab.fireEvent(ON_UNLOCK, false, false); }
                else if (ev.startsWith("match:")) { if (driving) lab.fireSpell(ev.substring(6), ON_LOCK, false); }
                else if (ev.startsWith("unmatch:")) { if (driving) lab.fireSpell(ev.substring(8), ON_UNLOCK, false); }
                else if (ev.startsWith("discover:")) notify("Something answered that no blueprint shows: " + core.recipe(ev.substring(9)).name + ".");
                else if (ev.startsWith("accept:")) { if (driving) lab.fireEvent(ON_ACCEPT, false, false); notify("The crystal takes ×" + ev.substring(ev.lastIndexOf(':') + 1) + ".", 1.8); }
            }
            // status line
            String m;
            if (auto.paused) m = "FROZEN — the machine's time is stopped; tune the layers, then unfreeze." + (auto.on ? "   (auto: " + auto.doing + ")" : "");
            else if (auto.on) m = "auto: " + auto.doing;
            else if (System.currentTimeMillis() < flashUntil) m = flash;
            else if (!core.powered) m = "Seat a crystal to begin.";
            else if (core.matched != null) m = "The sigil holds: " + core.matched.name + ". Crescendo into the seated crystal writes it.";
            else if (thread != null) m = (threadRising ? "crescendo" : "diminuendo") + " on " + switch (thread.on()) { case ARM -> "the reach"; case COMPOSITE -> "the aim"; case COMPONENT -> "the phase"; case CRYSTAL -> "the seated crystal"; };
            else if (!cm.selectedExists()) m = RegulatorCore.AXIS[cm.selectedAxis()] + " aims. Crescendo on its crystal gives a component reach; on the composite, winds the aim.";
            else if (core.acceptable(cm.aim()) > 0 && cm.motion(cm.selectedAxis(), cm.selectedSlot()).drv) m = "Within reach of ×" + core.acceptable(cm.aim()) + ": the crystal is taking it.";
            else if (core.targetEval.score > 0.7) m = "Close. Watch the figure slow.";
            else m = " ";
            if (!status.getText().equals(m)) status.setText(m);
            if (valsB.isSelected() && frameNo % 4 == 0) {
                StringBuilder sb = new StringBuilder(String.format(Locale.ROOT, "aim ×%.3f   %s aims (slot %d)   reach %.2f%n", cm.aim(), RegulatorCore.AXIS[cm.selectedAxis()], cm.selectedSlot() + 1, cm.selectedReach()));
                for (int a = 0; a < RegulatorCore.AXES; a++) for (int s = 0; s < cm.slots(); s++) {
                    RegulatorCore.Motion mo = cm.motion(a, s);
                    if (mo.eng) sb.append(String.format(Locale.ROOT, "%s%s %d  ×%.3f  φ%.2f  reach %.2f%s%n", a == cm.selectedAxis() && s == cm.selectedSlot() ? "▸" : " ", RegulatorCore.AXIS[a], s + 1, mo.r, cm.phaseAngle(a, s), mo.amp, mo.drv ? "  (in hand)" : ""));
                }
                sb.append('\n');
                for (RegulatorCore.Recipe r : core.recipes) sb.append(String.format(Locale.ROOT, "%-14s %.3f%s%n", r.name, core.eval.get(r.id).score, core.eval.get(r.id).exact ? "  ✓" : ""));
                sb.append('\n');
                for (int i = 0; i < RegulatorCore.SIGNALS.length; i++) sb.append(String.format(Locale.ROOT, "%-12s %.3f%n", RegulatorCore.SIGNALS[i], core.signals[i]));
                for (int a = 0; a < 3; a++) sb.append(String.format(Locale.ROOT, "arm%d.pitch   %.2f st%n", a + 1, core.pitch(a)));
                if (!vals.getText().contentEquals(sb)) vals.setText(sb.toString());
            } else if (!valsB.isSelected() && !vals.getText().isEmpty()) vals.setText("");
            stage.repaint();
        }

        /** The auto-player: conducts the machine toward the pinned spell with the game's own casts, on the verbs' shipped
         *  curves (reach on the aiming arm, the aim wound past its station and damped back, the phase turned, planted),
         *  in a random order of components, so the soundscape can be listened to as it will be played. */
        class Autopilot {
            Random rng;
            boolean on, paused, mistakes = true, anySpell; double speed = 1;
            String doing = "";
            interface Move { boolean run(double dt); }   // true once it is done
            record Step(String what, Move move, double timeout) {}
            final ArrayDeque<Step> plan = new ArrayDeque<>();
            Step cur; double elapsed;
            Autopilot(long seed) { rng = new Random(seed); }
            void start() { on = true; paused = false; plan.clear(); cur = null; endThread(); cm.clear(); planTarget(); }
            void stop() { on = false; plan.clear(); cur = null; doing = ""; if (cm != null) { cm.letGo(); cm.reachLetGo(); cm.phaseLetGo(); } }
            double between(double a, double b) { return a + rng.nextDouble() * (b - a); }
            Step wait(String what, double sec) { double[] t = {0}; return new Step(what, dt -> (t[0] += dt) >= sec, sec + 1); }
            Step once(String what, double pause, Runnable r) { double[] t = {0}; return new Step(what, dt -> { if ((t[0] += dt) < pause) return false; r.run(); return true; }, pause + 1); }
            void planTarget() {
                if (anySpell) {
                    ArrayList<RegulatorCore.Recipe> rs = new ArrayList<>();
                    for (RegulatorCore.Recipe r : core.recipes) if (!r.secret) rs.add(r);
                    if (!rs.isEmpty()) pin(rs.get(rng.nextInt(rs.size())));
                }
                RegulatorCore.Recipe rec = pinned;
                if (rec == null) { on = false; return; }
                java.util.List<RegulatorCore.Comp> comps = new ArrayList<>(Arrays.asList(rec.comps));
                Collections.shuffle(comps, rng);
                for (RegulatorCore.Comp c : comps) planComponent(c);
                plan.add(wait("holding the lock, listening", between(3, 6)));
                plan.add(once("crescendo into the crystal", 0.5, () -> { if (!voice()) cm.clear(); planTarget(); }));
            }
            void planComponent(RegulatorCore.Comp c) {
                String ax = RegulatorCore.AXIS[c.axis()];
                // the toggle at the socket until this component's arm aims
                double[] t = {0};
                plan.add(new Step("the toggle at the socket: " + ax + " aims", dt -> {
                    if ((t[0] += dt) < 0.45) return false;
                    if (cm.selectedAxis() == c.axis()) return true;
                    cm.nextAxis(); t[0] = 0;
                    return false;
                }, 8));
                // reach: crescendo past it, diminuendo back
                double want = c.amp(), over = Math.min(1, want + between(0.04, 0.2));
                double[] h = {0};
                plan.add(new Step("reach: crescendo on " + ax + "'s crystal", dt -> { h[0] += dt; cm.reach(ConductedMachine.CRESCENDO.reach(h[0], dt)); return cm.selectedReach() >= over - 1e-9; }, 8));
                double[] h2 = {0};
                plan.add(new Step(String.format(Locale.ROOT, "reach %.2f: diminuendo back, watching the orb", want), dt -> {
                    if (cm.selectedReach() <= want + 0.02) { cm.reachLetGo(); return true; }   // the well lands it on the tenth
                    h2[0] += dt;
                    cm.reach(Math.max(want - cm.selectedReach(), ConductedMachine.DIMINUENDO.reach(h2[0], dt)));
                    return false;
                }, 8));
                // the aim: sometimes the next station first, heard and left
                if (mistakes && rng.nextDouble() < 0.3 && c.n() < 7) {
                    plan.add(new Step("winding the aim", aimTo(c.n() + 1), 30));
                    plan.add(wait("that's ×" + (c.n() + 1) + " — listening, then back", between(0.8, 2.2)));
                }
                plan.add(new Step("the aim to ×" + c.n() + ": past it, and back into its window", aimTo(c.n()), 30));
                // the phase, turned on the component's own figure
                double[] h3 = {0}; boolean[] let = {false};
                plan.add(new Step("phase: turning the component", dt -> {
                    double at = cm.phaseAngle(cm.selectedAxis(), cm.selectedSlot()), gap = ((c.phase() - at) % 4 + 4) % 4;
                    if (!let[0]) {
                        if (gap < 0.3 || gap > 3.7) { cm.phaseLetGo(); let[0] = true; return false; }
                        h3[0] += dt; cm.phase(ConductedMachine.CRESCENDO.phase(h3[0], dt));
                        return false;
                    }
                    return gap < 1e-6 || gap > 4 - 1e-6;
                }, 10));
                if (rng.nextDouble() < 0.5) plan.add(wait("listening", between(0.5, 1.5)));
                plan.add(once("the toggle on the composite: planted", between(0.3, 0.7), cm::plant));
            }
            /** The aim to station n the way a hand does it: crescendo past, diminuendo back into the window, let go, and
             *  wait for the crystal to take it; round again if it slipped through. */
            Move aimTo(int n) {
                int[] st = {0}; double[] h = {0};
                double over = mistakes ? between(0.12, 0.4) : 0.12;
                return dt -> {
                    double a = cm.aim(), w = core.acceptWindow(n);
                    RegulatorCore.Motion m = cm.motion(cm.selectedAxis(), cm.selectedSlot());
                    switch (st[0]) {
                        case 0 -> {   // take the aim in hand, unless it already stands on the station
                            if (m.eng && !m.drv && m.r == n) return true;
                            if (!cm.takeSelected()) return false;
                            h[0] = 0; st[0] = a < n + 0.6 * w ? 1 : 2;
                        }
                        case 1 -> {   // crescendo, past it
                            h[0] += dt; cm.push(ConductedMachine.CRESCENDO.aim(h[0], dt));
                            if (cm.aim() >= Math.min(ConductedMachine.AIM_MAX, n + over)) { st[0] = 2; h[0] = 0; }
                        }
                        case 2 -> {   // diminuendo, back into the window
                            if (a < n - w) { st[0] = 1; h[0] = 0; }
                            else if (a <= n + 0.6 * w) { cm.letGo(); st[0] = 3; h[0] = 0; }
                            else { h[0] += dt; cm.push(Math.max(n + 0.3 * w - a, ConductedMachine.DIMINUENDO.aim(h[0], dt))); }
                        }
                        default -> {   // hands off: the crystal draws it in and takes it
                            h[0] += dt;
                            if (m.eng && !m.drv && m.r == n) return true;
                            if (core.acceptable(cm.aim()) != n || h[0] > 8) st[0] = 0;
                        }
                    }
                    return false;
                };
            }
            void advance(double dt) {
                if (cur == null) { cur = plan.poll(); if (cur == null) { on = false; doing = ""; return; } elapsed = 0; doing = cur.what(); }
                elapsed += dt;
                if (cur.move().run(dt) || elapsed > cur.timeout()) { if (elapsed > cur.timeout()) { cm.letGo(); cm.reachLetGo(); cm.phaseLetGo(); } cur = null; }
            }
        }

        /** The stage: the composite figure over the seated crystal, the three arms, the ring of stations with the
         *  components turning at them, and the blueprint strip under it. Figure axes: X right, Y up, Z toward the
         *  conductor (the viewer, in the orbit and front views). */
        class Stage extends JPanel {
            final double[] pt = new double[3];
            static final int TRAIL = 8000;                       // the pen sub-sampled at 480 a second: room for two cycles of an 8 s period
            final double[][] trail = new double[TRAIL][3]; final double[] trailAt = new double[TRAIL]; int trailN, trailPos; double trailTau = -1;
            Point dragAt; double dragYaw, dragElev;
            /** In stage units (the stage's short side is about five): the composite's radius, the ring of stations, a
             *  component's size per unit of reach, and how far under the composite the crystal sits. */
            static final double FIG = 0.7, RING = 1.9, COMP = 0.34, FLOOR = -1.35;
            static final Color PALE = new Color(255, 247, 224), WARM = new Color(255, 150, 70), GOLD = new Color(255, 214, 110);
            Stage() {
                setBackground(new Color(19, 14, 12));
                setFocusable(true);
                MouseAdapter m = new MouseAdapter() {
                    @Override public void mousePressed(MouseEvent e) {
                        requestFocusInWindow();
                        mouse.setLocation(e.getPoint());
                        if (SwingUtilities.isMiddleMouseButton(e)) { toggle(pickAt(e.getPoint(), true)); return; }
                        Pick p = pickAt(e.getPoint(), false);
                        if (p != null) beginThread(p, SwingUtilities.isLeftMouseButton(e));
                        else if (viewBox.getSelectedIndex() == 0) { dragAt = e.getPoint(); dragYaw = dYaw; dragElev = dElev; }
                    }
                    @Override public void mouseDragged(MouseEvent e) {
                        mouse.setLocation(e.getPoint());
                        if (dragAt != null) { dYaw = dragYaw + (e.getX() - dragAt.x) * 0.01; dElev = Math.max(-0.45, Math.min(1.0, dragElev + (e.getY() - dragAt.y) * 0.01)); }
                    }
                    @Override public void mouseMoved(MouseEvent e) { mouse.setLocation(e.getPoint()); }
                    @Override public void mouseReleased(MouseEvent e) { dragAt = null; endThread(); }
                };
                addMouseListener(m); addMouseMotionListener(m);
                addKeyListener(new KeyAdapter() { @Override public void keyPressed(KeyEvent e) { if (e.getKeyCode() == KeyEvent.VK_T) toggle(pickAt(mouse, true)); } });
            }
            /** Stage units to the screen: {x, y, depth, scale}. Elevation 0 looks from the front, a quarter turn from above. */
            double[] proj(double x, double y, double z, double R, int W, int H) {
                double cy = Math.cos(yaw), sy = Math.sin(yaw), ce = Math.cos(elev), se = Math.sin(elev);
                double x1 = x * cy + z * sy, z1 = -x * sy + z * cy;
                double up = y * ce - z1 * se, depth = -(z1 * ce + y * se);
                double k = 3.4 / (3.4 + depth * 0.35);
                return new double[]{W / 2.0 + x1 * R * k, H * 0.42 - up * R * k, depth, k};
            }
            /** Where a ratio's station lies: round the machine from the conductor's side, 45° a unit. */
            void station(double ratio, double[] out) {
                double a = Math.toRadians(45 * ratio);
                out[0] = -RING * Math.sin(a); out[1] = 0; out[2] = RING * Math.cos(a);
            }
            @Override protected void paintComponent(Graphics g0) {
                super.paintComponent(g0);
                Graphics2D g = (Graphics2D) g0;
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int BP = 150, W = getWidth(), H = getHeight() - BP;
                int view = viewBox.getSelectedIndex();
                double tY = view == 0 ? dYaw : 0, tE = view == 0 ? 0.5 + dElev : view == 1 ? 0 : Math.PI / 2 - 0.001;
                yaw += (tY - yaw) * 0.12; elev += (tE - elev) * 0.12;
                double R = Math.min(W, H) * 0.2;
                ext += (core.extent() - ext) * 0.05;
                boolean hold = core.matched != null;
                picks.clear();
                Font small = new Font(Font.MONOSPACED, Font.PLAIN, 11);
                g.setFont(small);

                // the seated crystal, under the composite
                double[] C = proj(0, FLOOR, 0, R, W, H);
                int cx = (int) C[0], cy = (int) C[1], cs = (int) (R * 0.16 * C[3]);
                float pulse = core.powered ? (float) (0.5 + 0.25 * Math.sin(core.tau * 2)) : 0.12f;
                g.setColor(new Color(255, 210, 150, (int) (255 * (0.3 + pulse * 0.45))));
                g.fillPolygon(new int[]{cx, cx + (int) (cs * 0.7), cx + (int) (cs * 0.7), cx, cx - (int) (cs * 0.7), cx - (int) (cs * 0.7)},
                              new int[]{cy - (int) (cs * 1.6), cy - cs / 2, cy + cs / 2, cy + (int) (cs * 1.6), cy + cs / 2, cy - cs / 2}, 6);
                picks.add(new Pick(On.CRYSTAL, -1, -1, cx, cy, cs * 1.9 + 6, false));
                if (!core.powered) {
                    g.setColor(new Color(233, 220, 196, 140)); g.setFont(new Font(Font.SERIF, Font.ITALIC, 20));
                    String t = "The socket is empty."; g.drawString(t, W / 2 - g.getFontMetrics().stringWidth(t) / 2, (int) (H * 0.42));
                    blueprint(g, W, H, BP);
                    return;
                }
                int aiming = cm.selectedAxis(), selSlot = cm.selectedSlot();
                double aim = cm.aim();

                // the stations
                int near = core.acceptable(aim);
                for (int n = 1; n <= 7; n++) {
                    station(n, pt);
                    double[] S = proj(pt[0], pt[1], pt[2], R, W, H);
                    int r = n == near ? 5 : 3;
                    g.setColor(n == near ? new Color(255, 194, 122, 220) : new Color(184, 140, 78, 110));
                    g.fillOval((int) S[0] - r, (int) S[1] - r, 2 * r, 2 * r);
                    g.setColor(new Color(184, 140, 78, 120));
                    g.drawString("×" + n, (int) S[0] + 8, (int) S[1] + 14);
                }

                // the components, grouped by ratio: each group one figure at its station, with its own orb
                boolean[] drawn = new boolean[RegulatorCore.SLOTS * 3];
                int[] ga = new int[drawn.length], gs = new int[drawn.length];
                for (int s0 = 0; s0 < RegulatorCore.SLOTS; s0++) for (int a0 = 0; a0 < RegulatorCore.AXES; a0++) {
                    RegulatorCore.Motion lead = core.comps[s0][a0];
                    if (drawn[s0 * 3 + a0] || !lead.eng || lead.amp <= RegulatorCore.ENGAGE_AMP) continue;
                    int n = 0; boolean inHand = false; double size = 0;
                    for (int s = 0; s < RegulatorCore.SLOTS; s++) for (int a = 0; a < RegulatorCore.AXES; a++) {
                        RegulatorCore.Motion mo = core.comps[s][a];
                        if (drawn[s * 3 + a] || !mo.eng || mo.amp <= RegulatorCore.ENGAGE_AMP || Math.abs(mo.r - lead.r) > 0.02) continue;
                        drawn[s * 3 + a] = true; ga[n] = a; gs[n++] = s; size = Math.max(size, mo.amp);
                        if (a == aiming && s == selSlot) inHand = true;
                    }
                    station(lead.r, pt);
                    double sx = pt[0], sy = pt[1], sz = pt[2], grow = Math.min(1, lead.r / 0.6);
                    Color col = inHand ? PALE : WARM;
                    java.awt.geom.Path2D.Float ring = new java.awt.geom.Path2D.Float();
                    for (int i = 0; i <= 48; i++) {
                        double th = 2 * Math.PI * i / 48, x = 0, y = 0, z = 0;
                        for (int k = 0; k < n; k++) {
                            RegulatorCore.Motion mo = core.comps[gs[k]][ga[k]];
                            double v = mo.amp * grow * Math.sin(th + (mo.osc - lead.osc) + cm.phaseAngle(ga[k], gs[k]) * Math.PI / 2);
                            if (ga[k] == 0) x += v; else if (ga[k] == 1) y += v; else z += v;
                        }
                        double[] q = proj(sx + x * COMP, sy + y * COMP, sz + z * COMP, R, W, H);
                        if (i == 0) ring.moveTo(q[0], q[1]); else ring.lineTo(q[0], q[1]);
                    }
                    g.setColor(new Color(col.getRed(), col.getGreen(), col.getBlue(), inHand ? 150 : 100));
                    g.setStroke(new BasicStroke(inHand ? 1.8f : 1.2f)); g.draw(ring);
                    double x = 0, y = 0, z = 0;
                    for (int k = 0; k < n; k++) { double v = cm.swing(ga[k], gs[k], core.tau); if (ga[k] == 0) x += v; else if (ga[k] == 1) y += v; else z += v; }
                    double[] q = proj(sx + x * COMP, sy + y * COMP, sz + z * COMP, R, W, H), S = proj(sx, sy, sz, R, W, H);
                    g.setColor(new Color(col.getRed(), col.getGreen(), col.getBlue(), 70)); g.fillOval((int) q[0] - 8, (int) q[1] - 8, 16, 16);
                    g.setColor(new Color(255, 245, 225, 235)); g.fillOval((int) q[0] - 3, (int) q[1] - 3, 7, 7);
                    for (int k = 0; k < n; k++) picks.add(new Pick(On.COMPONENT, ga[k], gs[k], S[0], S[1], Math.max(18, size * COMP * R * S[3] + 10), ga[k] == aiming && gs[k] == selSlot));
                }

                // the arms: the array turns with the aim; the aiming arm faces out to its station, the others the composite
                double want = 45 * aim - aiming * 120, d = want - turn;
                d -= 360 * Math.round(d / 360);
                turn += d * 0.15;
                for (int i = 0; i < 3; i++) {
                    double th = Math.toRadians(turn + i * 120), ux = -Math.sin(th), uz = Math.cos(th);
                    boolean aims = i == aiming;
                    double[] B = proj(ux * 0.85, FLOOR, uz * 0.85, R, W, H), E = proj(ux * 1.2, FLOOR + 0.6, uz * 1.2, R, W, H);
                    double hr = aims ? 1.1 : 0.75, hy = FLOOR + (aims ? 1.2 : 1.05);
                    double[] Hd = proj(ux * hr, hy, uz * hr, R, W, H);
                    boolean carries = false;
                    for (int s = 0; s < cm.slots(); s++) { RegulatorCore.Motion mo = cm.motion(i, s); if (mo.eng && mo.amp > RegulatorCore.ENGAGE_AMP) carries = true; }
                    g.setColor(aims ? new Color(230, 189, 124, 225) : new Color(184, 140, 78, 140));
                    g.setStroke(new BasicStroke(aims ? 3f : 2.2f));
                    g.drawLine((int) B[0], (int) B[1], (int) E[0], (int) E[1]);
                    g.drawLine((int) E[0], (int) E[1], (int) Hd[0], (int) Hd[1]);
                    int hx = (int) Hd[0], hY = (int) Hd[1], s = (int) (9 * Hd[3]);
                    if (aims) {   // its beam, out to what it is building
                        station(aim, pt);
                        double v = cm.selectedExists() ? cm.swing(aiming, selSlot, core.tau) * COMP : 0;
                        double[] T = proj(pt[0] + (aiming == 0 ? v : 0), pt[1] + (aiming == 1 ? v : 0), pt[2] + (aiming == 2 ? v : 0), R, W, H);
                        g.setColor(new Color(255, 247, 224, cm.selectedExists() ? 70 : 28)); g.setStroke(new BasicStroke(1.2f));
                        g.drawLine(hx, hY, (int) T[0], (int) T[1]);
                        g.setColor(new Color(255, 220, 160, 60)); g.fillOval(hx - s - 5, hY - s - 5, 2 * s + 10, 2 * s + 10);
                        picks.add(new Pick(On.ARM, i, selSlot, hx, hY, s + 12, true));
                    }
                    g.setColor(aims || carries ? new Color(255, 194, 122) : new Color(107, 82, 56));
                    g.fillPolygon(new int[]{hx, hx + s / 2, hx, hx - s / 2}, new int[]{hY - s, hY, hY + s, hY}, 4);
                    g.setColor(new Color(184, 140, 78, 150)); g.setFont(small);
                    g.drawString(RegulatorCore.AXIS[i], (int) B[0] - 3, (int) B[1] + 15);
                }

                // the composite: the pen's path sub-sampled into a ring of positions that fade with age. Integer ratios
                // retrace one figure; a detuned motion precesses it, slowing as it is tuned in.
                double u = FIG / ext;
                if (trailTau < 0 || core.tau < trailTau) { trailTau = core.tau; trailN = 0; trailPos = 0; }
                int sub = Math.max(1, Math.min(64, (int) Math.ceil((core.tau - trailTau) * 480)));
                for (int k = 1; k <= sub; k++) {
                    double at = trailTau + (core.tau - trailTau) * k / sub;
                    core.pen(at, pt);
                    double[] t3 = trail[trailPos]; t3[0] = pt[0]; t3[1] = pt[1]; t3[2] = pt[2]; trailAt[trailPos] = at;
                    trailPos = (trailPos + 1) % TRAIL; trailN = Math.min(TRAIL, trailN + 1);
                }
                trailTau = core.tau;
                int NB = 8;
                java.awt.geom.Path2D.Float[] paths = new java.awt.geom.Path2D.Float[NB];
                double[] prev = null, head = null;
                double span = 2 * core.drawPeriod;   // two of the receiver's cycles
                for (int i = 0; i < trailN; i++) {
                    int idx = (trailPos - trailN + i + TRAIL) % TRAIL;
                    double age = (core.tau - trailAt[idx]) / span;
                    if (age > 1) continue;
                    double[] t3 = trail[idx];
                    double[] q = proj(t3[0] * u, t3[1] * u, t3[2] * u, R, W, H);
                    if (prev != null) {
                        int b = Math.max(0, Math.min(NB - 1, (int) ((1 - age) * NB)));   // age bucket: 0 oldest, NB-1 newest
                        if (paths[b] == null) paths[b] = new java.awt.geom.Path2D.Float();
                        paths[b].moveTo(prev[0], prev[1]); paths[b].lineTo(q[0], q[1]);
                    }
                    prev = q; head = q;
                }
                for (int pass = 0; pass < 2; pass++) {
                    g.setStroke(new BasicStroke((float) (pass == 1 ? 1.5 + flashV * 2 : 6 + flashV * 8), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    for (int b = 0; b < NB; b++) {
                        if (paths[b] == null) continue;
                        double fresh = (b + 0.5) / NB;   // 1 = freshest
                        Color c = hold ? GOLD : WARM;
                        double al = (pass == 1 ? 0.95 : 0.09) * fresh * fresh * (hold ? 1.1 : 1);
                        g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), (int) (255 * Math.min(1, al))));
                        g.draw(paths[b]);
                    }
                }
                double[] O = proj(0, 0, 0, R, W, H);
                if (head == null) head = O;
                int ox = (int) head[0], oy = (int) head[1];
                g.setColor(new Color(255, 200, 120, 70)); g.fillOval(ox - 11, oy - 11, 22, 22);
                g.setColor(new Color(255, 240, 210, 235)); g.fillOval(ox - 5, oy - 5, 10, 10);
                picks.add(new Pick(On.COMPOSITE, -1, -1, O[0], O[1], Math.max(34, FIG * R * O[3] + 8), false));
                if (flashV > 0) { g.setColor(new Color(255, 200, 140, (int) (flashV * 64))); g.fillRect(0, 0, W, H); }

                // what is on the machine, in words: every component counts toward a match, wherever it stands
                g.setFont(small);
                int line = 0;
                for (int a = 0; a < RegulatorCore.AXES; a++) for (int s = 0; s < cm.slots(); s++) {
                    RegulatorCore.Motion mo = cm.motion(a, s);
                    if (!mo.eng || mo.amp <= RegulatorCore.ENGAGE_AMP) continue;
                    boolean sel = a == aiming && s == selSlot, onStation = mo.r == Math.rint(mo.r) && mo.r >= 1;
                    g.setColor(sel ? new Color(255, 247, 224, 220) : onStation ? new Color(230, 190, 124, 190) : new Color(230, 120, 90, 210));
                    g.drawString(String.format(Locale.ROOT, "%s %s ×%.2f  φ%s  reach %.2f%s", sel ? "▸" : " ", RegulatorCore.AXIS[a], mo.r, RegulatorCore.PHASE[mo.ph], mo.amp,
                            mo.r <= RegulatorCore.ENGAGE_R ? "   (at rest: not in the sum)" : onStation ? "" : "   (off its station)"), 10, 18 + 14 * line++);
                }
                if (line == 0) { g.setColor(new Color(184, 140, 78, 150)); g.drawString("nothing on the machine", 10, 18); line = 1; }
                g.setColor(hold ? GOLD : new Color(184, 140, 78, 170));
                g.drawString(hold ? "holds: " + core.matched.name : core.best != null && !core.engaged().isEmpty() ? String.format(Locale.ROOT, "nearest: %s  %.0f%%", core.best.name, 100 * core.targetEval.score) : "", 10, 22 + 14 * line);

                // the thread, from the pointer to what it is on
                if (thread != null) {
                    double tx = thread.x(), ty = thread.y();
                    for (Pick p : picks) if (p.on() == thread.on() && p.axis() == thread.axis() && p.slot() == thread.slot()) { tx = p.x(); ty = p.y(); }
                    if (thread.on() == On.COMPOSITE) { tx = ox; ty = oy; }
                    g.setColor(new Color(255, 247, 224, threadRising ? 200 : 110));
                    g.setStroke(new BasicStroke(threadRising ? 1.8f : 1.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1, new float[]{6, 5}, (float) ((((threadRising ? -1 : 1) * core.tau * 40) % 11 + 11) % 11)));   // the dashes run toward the machine for crescendo, back for diminuendo; a dash phase may not be negative
                    g.drawLine(mouse.x, mouse.y, (int) tx, (int) ty);
                }
                blueprint(g, W, H, BP);
            }
            // the blueprint strip: front (X right, Y up) and top (X right, +Z toward the bottom); static per pinned
            // recipe and size, so it is drawn once into an image
            void blueprint(Graphics2D g, int W, int H, int BP) {
                if (pinned == null) return;
                if (bpImg == null || bpRec != pinned || bpImg.getWidth() != W || bpImg.getHeight() != BP) {
                    bpImg = new BufferedImage(Math.max(1, W), BP, BufferedImage.TYPE_INT_RGB);
                    Graphics2D gi = bpImg.createGraphics();
                    gi.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    gi.translate(0, -H);
                    paintBlueprint(gi, W, H, BP);
                    gi.dispose();
                    bpRec = pinned;
                }
                g.drawImage(bpImg, 0, H, null);
            }
            BufferedImage bpImg; RegulatorCore.Recipe bpRec;
            void paintBlueprint(Graphics2D g, int W, int H, int BP) {
                int by = H;
                g.setColor(new Color(24, 34, 48)); g.fillRect(0, by, W, BP);
                g.setColor(new Color(214, 230, 245, 20));
                for (int x = 0; x < W; x += 12) g.drawLine(x, by, x, by + BP);
                for (int y = by; y < by + BP; y += 12) g.drawLine(0, y, W, y);
                RegulatorCore.Recipe rec = pinned;
                double E = RegulatorCore.extent(rec);
                int pw = Math.min(W / 2, 2 * BP);
                int ox0 = W / 2 - pw;
                g.setFont(new Font(Font.SERIF, Font.ITALIC, 13));
                int inner = BP - 22;   // a caption row on top, the panes under it
                for (int k = 0; k < 2; k++) {
                    double[][] bp = RegulatorCore.blueprint(rec, k);
                    int ox = ox0 + pw * k + pw / 2, oy = by + 22 + inner / 2;
                    double uu = Math.min(pw, inner) * 0.40 / E;
                    g.setColor(new Color(214, 230, 245, 64));
                    g.drawLine(ox - (int) (uu * E), oy, ox + (int) (uu * E), oy); g.drawLine(ox, oy - (int) (uu * E), ox, oy + (int) (uu * E));
                    g.setColor(new Color(222, 236, 250, 140)); g.setStroke(new BasicStroke(0.8f));
                    for (int i = 1; i < bp.length; i++)
                        g.drawLine((int) Math.round(ox + bp[i - 1][0] * uu), (int) Math.round(oy - bp[i - 1][1] * uu), (int) Math.round(ox + bp[i][0] * uu), (int) Math.round(oy - bp[i][1] * uu));
                    g.setColor(new Color(214, 230, 245, 150)); g.drawString(k == 0 ? "front" : "top", ox0 + pw * k + 6, by + BP - 6);
                }
                g.setColor(new Color(214, 230, 245, 200));
                StringBuilder parts = new StringBuilder();
                for (RegulatorCore.Comp c : rec.comps) parts.append("  ").append(RegulatorCore.AXIS[c.axis()]).append(" ×").append(c.n()).append(" φ").append(RegulatorCore.PHASE[c.phase()]).append(c.amp() != 1 ? String.format(Locale.ROOT, " reach %.2f", c.amp()) : "");
                g.drawString(rec.name + " — tier " + new String[]{"", "I", "II", "III"}[rec.tier] + ":" + parts + "   (front: X right, Y up · top: X right, +Z down)", 8, by + 15);
            }
        }
    }

    /** The docked regulator panel: signal sliders (the scrubber), the signature
     *  picker with the lock / unlock events, the bind table, the marked ranges
     *  and the bench's free notes. */
    static class BenchPanel extends JPanel {
        final SfxLab lab;
        final JSlider[] sl = new JSlider[SIGNALS.length];
        final JLabel[] sv = new JLabel[SIGNALS.length];
        final JComboBox<String> famBox = new JComboBox<>();
        final JPanel spellsP = new JPanel(new GridBagLayout());
        final ArrayList<Object[]> spellRows = new ArrayList<>();   // {Spell, JSlider, JLabel}
        int seenFamily = -1;
        final JCheckBox bindsB = new JCheckBox("binds", true);
        final JLabel drivenL = new JLabel(" ");
        JPanel bindsBox, spellBindsBox;
        JTable paletteTable;
        final ArrayList<BindModel> bindModels = new ArrayList<>();
        /** One table's model: the binds of a bench (the palette's, or a spell's, whose edits mark that spell dirty). */
        class BindModel extends javax.swing.table.AbstractTableModel {
            final Bench target; final Spell sp;
            final javax.swing.table.TableRowSorter<BindModel> sorter;
            BindModel(Bench target, Spell sp) { this.target = target; this.sp = sp; sorter = new javax.swing.table.TableRowSorter<>(this); }   // after target: the sorter reads the row count at once
            void edited() { if (sp == null) lab.markEdit(); else lab.markSpellDirty(sp); }
            public int getRowCount() { return target.binds.size(); }
            public int getColumnCount() { return BCOLS.length; }
            public String getColumnName(int c) { return BCOLS[c]; }
            public Class<?> getColumnClass(int c) { return c == 0 ? Integer.class : c == 1 || c == 7 ? Boolean.class : String.class; }
            public boolean isCellEditable(int r, int c) { return c != 0; }
            public Object getValueAt(int r, int c) {
                if (r >= target.binds.size()) return c == 0 ? 0 : c == 1 || c == 7 ? Boolean.FALSE : "";
                Bind b = target.binds.get(r);
                return switch (c) {
                    case 0 -> r + 1;
                    case 1 -> !b.mute;
                    case 2 -> b.sig; case 3 -> b.layer; case 4 -> b.param;
                    case 5 -> b.auto() ? "auto" : fmtNum5(b.lo); case 6 -> b.auto() ? "auto" : fmtNum5(b.hi);
                    case 8 -> b.map();
                    default -> b.rel;
                };
            }
            public void setValueAt(Object v, int r, int c) {
                if (r >= target.binds.size() || c == 0) return;
                Bind b = target.binds.get(r);
                lab.pushUndo("");
                try {
                    switch (c) {
                        case 1 -> b.mute = !Boolean.TRUE.equals(v);
                        case 2 -> b.sig = v.toString().trim();
                        case 3 -> b.layer = v.toString().trim();
                        case 4 -> b.param = v.toString().trim().replace(' ', '_');
                        case 5, 6 -> {
                            String t = v.toString().trim().toLowerCase(Locale.ROOT);
                            if (t.isEmpty() || t.equals("auto")) { b.lo = Double.NaN; b.hi = Double.NaN; }
                            else {
                                if (b.auto()) { Clip lc = target.byId(b.layer); int pi = lc != null ? idxOf(lc.type, b.param) : -1; PSpec ps = pi >= 0 ? spec(lc.type, pi) : new PSpec("", 0, 1, 0); b.lo = ps.min(); b.hi = ps.max(); }
                                if (c == 5) b.lo = Double.parseDouble(t); else b.hi = Double.parseDouble(t);
                            }
                        }
                        case 8 -> { if (!b.setMap(v.toString())) lab.toast("map: steps=N or scale=<chord name: " + String.join(", ", CHORD_NAMES).replace(' ', '_') + ">"); }
                        default -> b.rel = Boolean.TRUE.equals(v);
                    }
                } catch (NumberFormatException ex) { lab.toast("couldn't parse \"" + v + "\""); }
                edited();
                fireTableRowsUpdated(r, r);
            }
        }
        /** A vertical stack that takes the scroll pane's width, so tables fit and titles truncate instead of widening it. */
        static class VBox extends JPanel implements Scrollable {
            public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
            public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 16; }
            public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return 120; }
            public boolean getScrollableTracksViewportWidth() { return true; }
            public boolean getScrollableTracksViewportHeight() { return false; }
        }
        /** A titled bind table with its add / remove buttons, for the palette or one spell. */
        JPanel bindSection(String title, Bench target, Spell sp) {
            BindModel model = new BindModel(target, sp);
            bindModels.add(model);
            JTable table = new JTable(model) {
                public String getToolTipText(MouseEvent e) {   // the row's algebra: its term, the sum on its param, the value right now
                    int r = rowAtPoint(e.getPoint()); if (r < 0) return null;
                    int mr = convertRowIndexToModel(r);
                    return mr < target.binds.size() ? lab.bindTip(target, target.binds.get(mr)) : null;
                }
            };
            ToolTipManager.sharedInstance().registerComponent(table);
            table.setTableHeader(new javax.swing.table.JTableHeader(table.getColumnModel()) {
                public String getToolTipText(MouseEvent e) {   // what each column takes
                    int c = columnAtPoint(e.getPoint()); if (c < 0) return null;
                    String h = bindColHelp(BCOLS[table.convertColumnIndexToModel(c)]);
                    return h.startsWith("<html>") ? h : "<html><div width=420>" + h + "</div></html>";
                }
            });
            ToolTipManager.sharedInstance().registerComponent(table.getTableHeader());
            holdTip(table); holdTip(table.getTableHeader());   // the algebra and the column help stay up until the mouse leaves
            if (sp == null) paletteTable = table;
            table.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            int[] widths = {24, 26, 84, 74, 74, 46, 46, 28, 64};
            for (int i = 0; i < widths.length; i++) table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
            table.setRowSorter(model.sorter);   // click a header to sort; the filter box above the tables narrows the rows
            model.sorter.setRowFilter(rowFilter());
            table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke("ESCAPE"), "back");
            table.getActionMap().put("back", new AbstractAction() { public void actionPerformed(ActionEvent e) { lab.requestFocusInWindow(); } });
            table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_C, InputEvent.CTRL_DOWN_MASK), "copyBinds");
            table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(KeyEvent.VK_V, InputEvent.CTRL_DOWN_MASK), "pasteBinds");
            table.getActionMap().put("copyBinds", new AbstractAction() { public void actionPerformed(ActionEvent e) { copyBinds(table, model); } });
            table.getActionMap().put("pasteBinds", new AbstractAction() { public void actionPerformed(ActionEvent e) { pasteBinds(target, sp); } });
            JPanel sec = new JPanel(new BorderLayout(2, 2));
            sec.setBorder(BorderFactory.createEmptyBorder(6, 0, 2, 0));
            JLabel head = new JLabel(title);
            if (sp != null) head.setForeground(new Color(150, 110, 30));
            sec.add(head, BorderLayout.NORTH);
            JPanel body = new JPanel(new BorderLayout());
            body.add(table.getTableHeader(), BorderLayout.NORTH);
            body.add(table, BorderLayout.CENTER);
            sec.add(body, BorderLayout.CENTER);
            JPanel bb = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            JButton addB = new JButton("+ bind…"), remB = new JButton("− remove"), copyB = new JButton("copy"), pasteB = new JButton("paste…");
            for (JButton b : new JButton[]{addB, remB, copyB, pasteB}) b.setMargin(new Insets(0, 4, 0, 4));
            copyB.setToolTipText("the selected rows (none: the whole table) as bind lines on the clipboard (ctrl+C) — paste into another table, family or text editor");
            pasteB.setToolTipText("bind lines from the clipboard into this table, retargeted to a layer if you like (ctrl+V)");
            addB.addActionListener(e -> addBindDialog(target, sp));
            remB.addActionListener(e -> {
                ArrayList<Bind> del = new ArrayList<>();
                for (int r : table.getSelectedRows()) { int mr = table.convertRowIndexToModel(r); if (mr < target.binds.size()) del.add(target.binds.get(mr)); }
                if (del.isEmpty()) return;
                lab.pushUndo("");
                synchronized (lab.lock) { target.binds.removeAll(del); }
                model.edited(); lab.benchGen++;
            });
            copyB.addActionListener(e -> copyBinds(table, model));
            pasteB.addActionListener(e -> pasteBinds(target, sp));
            bb.add(addB); bb.add(remB); bb.add(copyB); bb.add(pasteB);
            sec.add(bb, BorderLayout.SOUTH);
            sec.setMaximumSize(new Dimension(Integer.MAX_VALUE, sec.getPreferredSize().height + 400));
            return sec;
        }
        boolean refreshing; int seenGen = -1;
        static final String[] BCOLS = {"#", "on", "signal", "layer", "param", "lo", "hi", "rel", "map"};   // #: the row's place in the list (the family file's order; bound sliders show it)
        final JTextField filterF = new JTextField(10);
        final JCheckBox selOnlyC = new JCheckBox("selected layer");
        Clip filterSel;   // the layer the filter last followed
        /** The rows to show: matching the filter text (signal, layer or param) and, if ticked, the selected layer's. */
        RowFilter<BindModel, Integer> rowFilter() {
            return new RowFilter<>() {
                public boolean include(Entry<? extends BindModel, ? extends Integer> e) {
                    List<Bind> bs = e.getModel().target.binds;
                    int r = e.getIdentifier();
                    if (r >= bs.size()) return true;
                    Bind b = bs.get(r);
                    String q = filterF.getText().trim().toLowerCase(Locale.ROOT);
                    if (selOnlyC.isSelected() && lab.sel != null && lab.sel.id != null && !(b.layer.equals("*") || b.layer.equals(lab.sel.id))) return false;
                    return q.isEmpty() || b.sig.toLowerCase(Locale.ROOT).contains(q) || b.layer.toLowerCase(Locale.ROOT).contains(q) || b.param.toLowerCase(Locale.ROOT).contains(q);
                }
            };
        }
        void refilter() { for (BindModel m : bindModels) m.sorter.setRowFilter(rowFilter()); }
        /** The selected rows (none: every row) as bind lines on the clipboard. */
        void copyBinds(JTable table, BindModel model) {
            StringBuilder sb = new StringBuilder(); int n = 0;
            int[] rows = table.getSelectedRows();
            if (rows.length == 0) rows = java.util.stream.IntStream.range(0, table.getRowCount()).toArray();
            for (int r : rows) { int mr = table.convertRowIndexToModel(r); if (mr < model.target.binds.size()) { sb.append(model.target.binds.get(mr).line()).append('\n'); n++; } }
            if (n == 0) { lab.toast("no binds to copy"); return; }
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(sb.toString()), null);
            lab.toast(n + " bind line" + (n == 1 ? "" : "s") + " copied — paste… into another table (or a family file)");
        }
        /** Bind lines from the clipboard join a table, all retargeted to one layer if asked (a sample swap, a transfer between families). */
        void pasteBinds(Bench target, Spell sp) {
            String text;
            try { text = (String) Toolkit.getDefaultToolkit().getSystemClipboard().getData(java.awt.datatransfer.DataFlavor.stringFlavor); }
            catch (Exception e) { lab.toast("clipboard has no text"); return; }
            List<Bind> in = parseBench(Arrays.asList(text.split("\n"))).binds;
            if (in.isEmpty()) { lab.toast("clipboard has no bind lines (bind <signal> <layer> <param> …)"); return; }
            List<Clip> ls; synchronized (lab.lock) { ls = new ArrayList<>(target.layers); }
            JComboBox<String> layC = new JComboBox<>();
            layC.addItem("as written");
            layC.addItem("*");
            for (Clip c : ls) layC.addItem(c.id);
            if (lab.sel != null && lab.sel.id != null && target.byId(lab.sel.id) != null) layC.setSelectedItem(lab.sel.id);
            JPanel p = new JPanel(new BorderLayout(4, 4));
            StringBuilder pv = new StringBuilder("<html>");
            for (int i = 0; i < Math.min(8, in.size()); i++) pv.append(in.get(i).line().substring(5)).append("<br>");
            if (in.size() > 8) pv.append("… ").append(in.size() - 8).append(" more");
            p.add(new JLabel(pv.append("</html>").toString()), BorderLayout.NORTH);
            JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            row.add(new JLabel("layer for all of them:")); row.add(layC);
            p.add(row, BorderLayout.SOUTH);
            if (JOptionPane.showConfirmDialog(this, p, "Paste " + in.size() + " bind" + (in.size() == 1 ? "" : "s") + (sp == null ? " into the palette" : " into spell " + sp.id), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
            String lay = (String) layC.getSelectedItem();
            lab.pushUndo("");
            synchronized (lab.lock) { for (Bind b : in) { if (!"as written".equals(lay)) b.layer = lay; target.binds.add(b); } }
            lab.benchGen++;
            if (sp == null) lab.markEdit(); else lab.markSpellDirty(sp);
            lab.toast(in.size() + " bind" + (in.size() == 1 ? "" : "s") + " pasted" + ("as written".equals(lay) ? "" : " onto " + lay));
        }

        BenchPanel(SfxLab lab) {
            this.lab = lab;
            setLayout(new BorderLayout(4, 4));
            setPreferredSize(new Dimension(600, 100));   // wide enough for the signal readouts and a spell's recipe line
            setBackground(Color.BLACK);
            Font mono = new Font(Font.MONOSPACED, Font.PLAIN, 12);

            JPanel top = new JPanel(new GridBagLayout());
            GridBagConstraints gc = new GridBagConstraints();
            gc.insets = new Insets(1, 4, 1, 4); gc.anchor = GridBagConstraints.WEST; gc.fill = GridBagConstraints.HORIZONTAL;
            gc.gridy = 0; gc.gridx = 0; gc.gridwidth = 3;
            JPanel sigRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            sigRow.add(new JLabel("family"));
            famBox.setFont(mono);
            famBox.setToolTipText("regulator/<family>.sfx: the palette and its spells, loaded onto the bench; edits autosave to a working copy (regulator/.working/) until S saves the family");
            famBox.addActionListener(e -> { if (!refreshing) { String f = (String) famBox.getSelectedItem(); if (f != null && !f.equals(lab.family)) lab.loadFamily(f.equals("(none)") ? null : f); } });
            sigRow.add(famBox);
            JButton lockB = new JButton("bench lock"), unlockB = new JButton("bench unlock"), rescanB = new JButton("↻"), syncB = new JButton("sync to mod");
            syncB.setToolTipText("<html><div width=420>run the mod's sync: checks the SAVED family files, bakes what they play, and copies the runtime, the families and the bake into the mod. "
                    + "Edits not yet saved with S are not synced and are left as they are. Nothing is committed; relaunch the game to hear it.</div></html>");
            syncB.addActionListener(e -> lab.syncToMod());
            bindsB.setToolTipText("off: every layer plays its saved params — no signal moves anything and no spell blends in — for auditioning a layer on its own");
            bindsB.addActionListener(e -> { lab.mix.bindsOn = bindsB.isSelected(); lab.toast(lab.mix.bindsOn ? "binds on: signals move bound params, spells blend in by their scores" : "binds off: layers play as saved, no blend (solo / mute to audition)"); });
            lockB.setToolTipText("the lock event for the layers on the bench: score → 1, fires their on=lock one-shots (each spell has its own buttons below)");
            unlockB.setToolTipText("the unlock event for the layers on the bench: fires their on=unlock one-shots");
            lockB.addActionListener(e -> lab.fireEvent(ON_LOCK));
            unlockB.addActionListener(e -> lab.fireEvent(ON_UNLOCK));
            rescanB.setToolTipText("rescan regulator/ and reload the family from disk");
            rescanB.addActionListener(e -> { rescanFamilies(); if (lab.family != null) lab.loadFamily(lab.family); });
            for (AbstractButton b : new AbstractButton[]{lockB, unlockB, rescanB, bindsB, syncB}) b.setFocusable(false);   // a click here must not take P / SPACE away from the bench
            sigRow.add(lockB); sigRow.add(unlockB); sigRow.add(rescanB); sigRow.add(bindsB);
            top.add(sigRow, gc);
            // fold buttons: the signal sliders and the spell rows each fold away so the bind tables get the height
            gc.gridy = 1;
            JPanel foldRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            JPanel sigGrid = new JPanel(new GridBagLayout());
            JToggleButton sigT = new JToggleButton("signals", !lab.panelFold.contains("signals")), spT = new JToggleButton("spells", !lab.panelFold.contains("spells"));
            for (JToggleButton t : new JToggleButton[]{sigT, spT}) { t.setMargin(new Insets(0, 4, 0, 4)); t.setFocusable(false); t.setFont(mono); }
            sigT.setToolTipText("show / fold the signal sliders (the scrubber)");
            spT.setToolTipText("show / fold the spells' score sliders and buttons");
            Runnable fold = () -> {
                sigGrid.setVisible(sigT.isSelected()); spellsP.setVisible(spT.isSelected());
                sigT.setText((sigT.isSelected() ? "▾ " : "▸ ") + "signals"); spT.setText((spT.isSelected() ? "▾ " : "▸ ") + "spells");
                lab.panelFold = (sigT.isSelected() ? "" : "signals,") + (spT.isSelected() ? "" : "spells");
                top.revalidate(); top.repaint();
            };
            sigT.addActionListener(e -> { fold.run(); lab.saveCfg(); }); spT.addActionListener(e -> { fold.run(); lab.saveCfg(); });
            foldRow.add(sigT); foldRow.add(spT);
            syncB.setMargin(new Insets(0, 6, 0, 6));
            foldRow.add(syncB);   // here, not on the family row: that row is full, and a narrow panel clipped the button away
            JLabel muteHint = new JLabel("box off: its binds hold still (A/B)"); muteHint.setForeground(Color.GRAY);
            foldRow.add(muteHint);
            top.add(foldRow, gc);
            gc.gridy = 2;
            top.add(sigGrid, gc);
            gc.gridy = 98; gc.gridwidth = 3;
            top.add(spellsP, gc);
            gc.gridy = 99;
            drivenL.setForeground(new Color(200, 120, 40));
            top.add(drivenL, gc);
            gc.gridwidth = 1;
            for (int i = 0; i < SIGNALS.length; i++) {
                final int k = i;
                gc.gridy = i + 1;
                gc.gridx = 0; gc.weightx = 0;
                sigGrid.add(sigLabel(SIGNALS[i], mono), gc);
                gc.gridx = 1; gc.weightx = 1;
                sl[i] = new JSlider(0, 1000, 0);
                sl[i].addChangeListener(e -> { if (!refreshing) { lab.sigVal[k] = sl[k].getValue() / 1000.0 * SIG_MAX[k]; label(k); } });
                sl[i].setToolTipText("<html><div width=520>" + sigHelp(SIGNALS[i]) + "<br><i>scrub it by hand here; with the machine driving the bench it follows the machine</i></div></html>"); holdTip(sl[i]);
                sigGrid.add(sl[i], gc);
                gc.gridx = 2; gc.weightx = 0;
                sv[i] = new JLabel(); sv[i].setFont(mono); sv[i].setPreferredSize(new Dimension(190, 16));
                sv[i].setToolTipText("<html><div width=520>" + sigHelp(SIGNALS[i]) + "</div></html>"); holdTip(sv[i]);
                sigGrid.add(sv[i], gc);
                label(i);
            }
            fold.run();
            add(top, BorderLayout.NORTH);

            // binds: the palette's table (the searching mix), then one table per spell (its lock mix), stacked
            bindsBox = new VBox(); bindsBox.setLayout(new BoxLayout(bindsBox, BoxLayout.Y_AXIS));
            bindsBox.setToolTipText("signal → layer.param over lo..hi (auto = the marked range) · map: steps=N or scale=penta · on: off keeps the row but stops it moving anything");
            JPanel filterRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
            filterRow.add(new JLabel("filter"));
            filterF.setFont(mono);
            filterF.setToolTipText("show only binds whose signal, layer or param contains this (e.g. orb, cutoff, seventh)");
            filterF.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                public void insertUpdate(javax.swing.event.DocumentEvent e) { refilter(); }
                public void removeUpdate(javax.swing.event.DocumentEvent e) { refilter(); }
                public void changedUpdate(javax.swing.event.DocumentEvent e) { refilter(); }
            });
            filterF.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke("ESCAPE"), "back");
            filterF.getActionMap().put("back", new AbstractAction() { public void actionPerformed(ActionEvent e) { lab.requestFocusInWindow(); } });
            selOnlyC.setFocusable(false);
            selOnlyC.setToolTipText("show only the binds on the layer selected on the bench (and the * ones)");
            selOnlyC.addActionListener(e -> refilter());
            filterRow.add(filterF); filterRow.add(selOnlyC);
            filterRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 26));
            bindsBox.add(filterRow);
            bindsBox.add(bindSection("palette binds — the searching mix", lab.bench, null));
            spellBindsBox = new JPanel(); spellBindsBox.setLayout(new BoxLayout(spellBindsBox, BoxLayout.Y_AXIS));
            bindsBox.add(spellBindsBox);
            bindsBox.add(Box.createVerticalGlue());
            JScrollPane bsp = new JScrollPane(bindsBox); bsp.getVerticalScrollBar().setUnitIncrement(16);
            add(bsp, BorderLayout.CENTER);
            add(new JLabel("  ESC: back to the bench · click a column header to sort · ctrl+C / ctrl+V copy and paste bind lines · white tick: the live value"), BorderLayout.SOUTH);
            for (JComponent c : new JComponent[]{famBox}) {
                c.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke("ESCAPE"), "back");
                c.getActionMap().put("back", new AbstractAction() { public void actionPerformed(ActionEvent e) { lab.requestFocusInWindow(); } });
            }
            rescanFamilies();
            refresh();
            new javax.swing.Timer(200, e -> {
                if (lab.benchGen != seenGen) refresh();
                if (lab.familyGen != seenFamily) rebuildSpells();
                for (Object[] r : spellRows) {
                    Spell sp = (Spell) r[0];
                    ((JLabel) r[2]).setText(String.format(Locale.ROOT, "%.2f  blend %.0f%%", lab.spellScore.getOrDefault(sp.id, 0.0), 100 * sp.w));
                }
                boolean drv = lab.mix.driven;
                if (sl[0].isEnabled() == drv) {
                    for (JSlider s : sl) s.setEnabled(!drv);
                    for (Object[] r : spellRows) ((JSlider) r[1]).setEnabled(!drv);
                    drivenL.setText(drv ? "signals driven by the machine (U) — cut its power, untick 'drive the bench', or close it to use these" : " ");
                }
                for (int i = 0; i < 3; i++) label(i);   // ratio rows show the derived pitch
                label(SIG_SCORE);
                if (selOnlyC.isSelected() && lab.sel != filterSel) { filterSel = lab.sel; refilter(); }
            }).start();
        }
        /** A signal's name with its on / off box: off holds every bind on that signal still (session only, not saved). */
        JPanel sigLabel(String sig, Font mono) {
            JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
            JCheckBox on = new JCheckBox("", !lab.mutedSigs.contains(sig));
            on.setMargin(new Insets(0, 0, 0, 0)); on.setFocusable(false);
            on.setToolTipText("on: binds on " + sig + " move their params · off: they hold still, so the signal's effect can be compared live");
            JLabel nm = new JLabel(sig); nm.setFont(mono);
            nm.setToolTipText("<html><div width=520>" + sigHelp(sig) + "</div></html>"); holdTip(nm);
            nm.setForeground(on.isSelected() ? UIManager.getColor("Label.foreground") : Color.GRAY);
            on.addActionListener(e -> { if (on.isSelected()) lab.mutedSigs.remove(sig); else lab.mutedSigs.add(sig); nm.setForeground(on.isSelected() ? UIManager.getColor("Label.foreground") : Color.GRAY); lab.benchGen++; });
            p.add(on); p.add(nm);
            return p;
        }
        void label(int i) {
            double v = lab.sigVal[i];
            String s = String.format(Locale.ROOT, "%.2f", v);
            if (i < 3) { double st = lab.signal(SIGNALS[i].replace(".ratio", ".pitch")); s += v > 0.05 ? String.format(Locale.ROOT, "  pitch %.2f st", st) : "  (off)"; }
            if (i == SIG_SCORE) s += "  (the pinned spell's)";
            sv[i].setText(s);
        }
        /** One score slider per spell of the family, with its own lock / unlock buttons. */
        void rebuildSpells() {
            refreshing = true;
            seenFamily = lab.familyGen;
            spellsP.removeAll(); spellRows.clear();
            GridBagConstraints gc = new GridBagConstraints();
            gc.insets = new Insets(1, 4, 1, 4); gc.anchor = GridBagConstraints.WEST; gc.fill = GridBagConstraints.HORIZONTAL;
            Font mono = new Font(Font.MONOSPACED, Font.PLAIN, 12);
            int row = 0;
            for (Spell sp : lab.mix.spells) {
                // row 1: score.<id>  [slider]  value · row 2: what it is, and its buttons
                gc.gridy = row++; gc.gridwidth = 1;
                gc.gridx = 0; gc.weightx = 0;
                spellsP.add(sigLabel("score." + sp.id, mono), gc);
                gc.gridx = 1; gc.weightx = 1;
                JSlider s = new JSlider(0, 1000, (int) Math.round(lab.spellScore.getOrDefault(sp.id, 0.0) * 1000));
                s.setEnabled(!lab.mix.driven);
                s.setToolTipText("<html><div width=520>" + sigHelp("score." + sp.id) + "</div></html>"); holdTip(s);
                s.addChangeListener(e -> { if (!refreshing) lab.spellScore.put(sp.id, s.getValue() / 1000.0); });
                spellsP.add(s, gc);
                gc.gridx = 2; gc.weightx = 0;
                JLabel v = new JLabel(); v.setFont(mono); v.setPreferredSize(new Dimension(190, 16));
                spellsP.add(v, gc);
                gc.gridy = row++; gc.gridx = 0; gc.gridwidth = 3;
                JPanel under = new JPanel(new FlowLayout(FlowLayout.LEFT, 3, 0));
                String prob = sp.recipe != null ? recipeProblem(sp.bench) : null;
                String full = sp.recipe == null ? "no recipe — the machine cannot score it" : "tier " + sp.recipe.tier + (sp.recipe.secret ? " secret" : "") + "  " + recipeText(sp.bench).replaceFirst("^tier=\\d( secret=1)? ", "") + (prob != null ? "  ⚠" : "");
                JLabel what = new JLabel(full.length() > 40 ? full.substring(0, 39) + "…" : full);   // a tier-III recipe is long: the tooltip has all of it, so the row never widens the panel
                what.setFont(mono); what.setForeground(sp.recipe == null || prob != null ? new Color(200, 120, 40) : Color.GRAY);
                what.setToolTipText(sp.name + " · " + full + (prob != null ? " · unbuildable: " + prob : ""));
                JButton lk = new JButton("lock"), ul = new JButton("unlock"), rc = new JButton("recipe…");
                for (JButton b : new JButton[]{lk, ul, rc}) { b.setMargin(new Insets(0, 4, 0, 4)); b.setFont(mono); b.setFocusable(false); }
                rc.addActionListener(e -> lab.recipeDialog(sp, null));
                lk.addActionListener(e -> { lab.spellScore.put(sp.id, 1.0); s.setValue(1000); int n = lab.fireSpell(sp.id, ON_LOCK); lab.toast(sp.id + " lock: " + n + " one-shot" + (n == 1 ? "" : "s")); });
                ul.addActionListener(e -> { lab.spellScore.put(sp.id, 0.5); s.setValue(500); int n = lab.fireSpell(sp.id, ON_UNLOCK); lab.toast(sp.id + " unlock: " + n + " one-shot" + (n == 1 ? "" : "s")); });
                under.add(Box.createHorizontalStrut(14)); under.add(lk); under.add(ul); under.add(rc); under.add(what);
                spellsP.add(under, gc);
                spellRows.add(new Object[]{sp, s, v});
            }
            if (lab.mix.spells.isEmpty()) { gc.gridy = 0; gc.gridx = 0; gc.gridwidth = 3; JLabel l = new JLabel(lab.family == null ? "no family loaded — pick one above, or S saves the bench as a new one" : "no spells in " + lab.family + " yet — the new spell button adds one"); l.setForeground(Color.GRAY); spellsP.add(l, gc); }
            spellsP.revalidate(); spellsP.repaint();
            if (spellBindsBox != null) {
                bindModels.removeIf(m -> m.sp != null);
                spellBindsBox.removeAll();
                for (Spell sp : lab.mix.spells) spellBindsBox.add(bindSection("spell " + sp.id + " binds — its lock mix", sp.bench, sp));
                bindsBox.invalidate(); bindsBox.revalidate(); bindsBox.repaint();
            }
            refreshing = false;
        }
        /** The lab moved a signal (lock / unlock): the sliders follow. */
        void pull() {
            refreshing = true;
            for (int i = 0; i < SIGNALS.length; i++) { sl[i].setValue((int) Math.round(lab.sigVal[i] / SIG_MAX[i] * 1000)); label(i); }
            for (Object[] r : spellRows) ((JSlider) r[1]).setValue((int) Math.round(lab.spellScore.getOrDefault(((Spell) r[0]).id, 0.0) * 1000));
            refreshing = false;
        }
        void rescanFamilies() {
            refreshing = true;
            famBox.removeAllItems();
            famBox.addItem("(none)");
            for (String f : familyNames()) famBox.addItem(f);
            famBox.setSelectedItem(lab.family != null ? lab.family : "(none)");
            refreshing = false;
        }
        void refresh() {
            refreshing = true;
            seenGen = lab.benchGen;
            for (BindModel m : bindModels) { m.fireTableDataChanged(); m.sorter.setRowFilter(rowFilter()); }
            if (lab.family != null && !lab.family.equals(famBox.getSelectedItem())) rescanFamilies();
            refreshing = false;
        }
        void addBindDialog(Bench target, Spell sp) {
            List<Clip> ls;
            synchronized (lab.lock) { ls = new ArrayList<>(target.layers); }
            if (ls.isEmpty()) { lab.toast("add a layer first"); return; }
            JComboBox<String> sigC = new JComboBox<>(lab.signalChoices().toArray(new String[0]));
            JComboBox<String> layC = new JComboBox<>();
            layC.addItem("*");
            for (Clip c : ls) layC.addItem(c.id);
            if (sp != null) layC.addItem(SPELL_LAYER);   // the spell itself: `blend`, its weight curve
            if (lab.sel != null && lab.sel.id != null) layC.setSelectedItem(lab.sel.id);
            JTextField loF = new JTextField("auto", 6), hiF = new JTextField("auto", 6), mapF = new JTextField("", 12);
            JCheckBox relC = new JCheckBox("rel (added to the layer's own value)");
            JComboBox<String> parC = new JComboBox<>();
            Runnable fillParams = () -> {
                parC.removeAllItems();
                String lid = (String) layC.getSelectedItem();
                if (SPELL_LAYER.equals(lid)) { parC.addItem(BLEND_PARAM); loF.setText("0.55"); hiF.setText("1"); return; }
                Clip c = target.byId(lid);
                if (c == null) c = ls.get(0);
                for (int i = 0; i < c.p.length; i++) parC.addItem(key(c.type, i));
            };
            fillParams.run();
            layC.addActionListener(e -> fillParams.run());
            parC.addActionListener(e -> { boolean pitch = "pitch".equals(parC.getSelectedItem()); relC.setSelected(pitch); if (pitch) { loF.setText("0"); hiF.setText("12"); } });
            JPanel p = new JPanel(new GridLayout(0, 2, 4, 4));
            p.add(new JLabel("signal")); p.add(sigC);
            p.add(new JLabel("layer (* = all)")); p.add(layC);
            p.add(new JLabel("param")); p.add(parC);
            p.add(new JLabel("lo (auto = marked range)")); p.add(loF);
            p.add(new JLabel("hi")); p.add(hiF);
            p.add(new JLabel("")); p.add(relC);
            mapF.setToolTipText(bindColHelp("map"));
            loF.setToolTipText("<html><div width=420>" + bindColHelp("lo") + "</div></html>"); hiF.setToolTipText(loF.getToolTipText());
            relC.setToolTipText("<html><div width=420>" + bindColHelp("rel") + "</div></html>");
            sigC.setToolTipText("<html><div width=420>" + bindColHelp("signal") + "</div></html>");
            sigC.addActionListener(e -> { Object v = sigC.getSelectedItem(); if (v != null) sigC.setToolTipText("<html><div width=520>" + sigHelp(v.toString()) + "</div></html>"); });
            for (JComponent f : new JComponent[]{mapF, loF, hiF, relC, sigC}) holdTip(f);
            p.add(new JLabel("map: steps=N or scale=name")); p.add(mapF);
            if (JOptionPane.showConfirmDialog(this, p, sp == null ? "Add bind (palette)" : "Add bind (spell " + sp.id + ")", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
            try {
                String lo = loF.getText().trim().toLowerCase(Locale.ROOT), hi = hiF.getText().trim().toLowerCase(Locale.ROOT);
                boolean auto = lo.isEmpty() || lo.equals("auto") || hi.isEmpty() || hi.equals("auto");
                lab.pushUndo("");
                Bind nb = new Bind((String) sigC.getSelectedItem(), (String) layC.getSelectedItem(), (String) parC.getSelectedItem(),
                        auto ? Double.NaN : Double.parseDouble(lo), auto ? Double.NaN : Double.parseDouble(hi), relC.isSelected());
                if (!nb.setMap(mapF.getText())) { lab.toast("map: steps=N or scale=<" + String.join(", ", CHORD_NAMES).replace(' ', '_') + ">"); return; }
                synchronized (lab.lock) { target.binds.add(nb); }
                lab.benchGen++;
                if (sp == null) lab.markEdit(); else lab.markSpellDirty(sp);
            } catch (NumberFormatException ex) { lab.toast("couldn't parse the range"); }
        }
    }

    /** W: bring a recorded audio file in as a clip. The file lands in
     *  samples/ so projects stay portable; anything ffmpeg can
     *  read is accepted (non-PCM files are decoded to .wav on the way in). */
    void importSample() {
        JFileChooser fc = new JFileChooser(DIR.toFile());
        fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter(
                "audio / video files", "wav", "aiff", "aif", "au", "mp3", "ogg", "flac", "m4a", "opus",
                "mp4", "mkv", "webm", "mov"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        Path src = fc.getSelectedFile().toPath();
        try {
            Files.createDirectories(SAMPLE_DIR);
            String fname = src.getFileName().toString().replace(' ', '-');
            if (!isPcmName(fname)) {
                if (!haveFfmpeg()) { toast("ffmpeg not found — needed for non-wav files (sudo apt install ffmpeg)"); return; }
                fname = fname.replaceFirst("\\.[^.]+$", "") + ".wav";
                Path dst = SAMPLE_DIR.resolve(fname);
                if (!Files.exists(dst))
                    run("ffmpeg", "-v", "error", "-y", "-i", src.toString(), "-vn", "-ac", "2", "-ar", String.valueOf(SR),
                        "-c:a", "pcm_s16le", dst.toString());
            } else {
                Path dst = SAMPLE_DIR.resolve(fname);
                if (!Files.exists(dst)) Files.copy(src, dst);
            }
            addSampleClip(fname, selTrack, playPos);
        } catch (Exception e) { toast("import failed: " + e); }
    }

    /** Drops a clip playing samples/<fname> at `start`; null if it won't decode. */
    Clip addSampleClip(String fname, int track, double start) {
        float[][] smp = sample(fname);
        if (smp[0].length <= 1) { toast("couldn't decode " + fname); return null; }
        double dur = smp[0].length / (double) SR;
        Clip c = new Clip(fname.replaceFirst("\\.[^.]+$", ""), SAMPLE, track, start, dur, uiRng.nextLong());
        c.file = fname;
        c.p[P_ATT] = 0.002;
        c.p[P_REL] = 0.02;   // near-zero fades: let the recording speak
        if (benchOn) {
            addLayer(c);
            toast(String.format(Locale.ROOT, "sample %s (%.2fs) is layer %s — right-click its row to make it a one-shot", fname, dur, c.id));
            return c;
        }
        pushUndo("");
        synchronized (lock) { clips.add(c); }
        sel = c;
        markEdit();
        toast(String.format(Locale.ROOT, "sample %s (%.2fs) at %.2fs on track %d", fname, dur, start, track + 1));
        return c;
    }

    // =====================================================================
    // Video reference: a screen recording laid on the timeline so sounds
    // can be timed to what's on screen. ffmpeg extracts its frames once into
    // video-cache/<name>-<hash>/ as JPEGs (≤ 30 fps, 640 px wide,
    // first VIDEO_MAX_SECS seconds); the filmstrip lane and the monitor
    // window decode them on demand.
    // =====================================================================
    static final Path VIDEO_CACHE = DIR.resolve("video-cache");
    static final int VIDEO_MAX_SECS = 300, VIDEO_H = 62, THUMB_H = 54;

    static class VideoRef {
        final Path path;
        volatile double start;
        volatile double fps = 30;
        volatile int frames = 0;
        volatile String status = "preparing…";
        volatile Path dir;
        int thumbW = 96;
        final LinkedHashMap<Integer, BufferedImage> cache = new LinkedHashMap<>(64, 0.75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<Integer, BufferedImage> e) { return size() > 48; }
        };
        final HashMap<Integer, BufferedImage> thumbs = new HashMap<>();
        VideoRef(Path path, double start) { this.path = path; this.start = start; }
        double dur() { return frames / fps; }
        int frameAt(double t) { return (int) Math.floor((t - start) * fps + 1e-6); }
        synchronized BufferedImage frame(int i) {
            if (i < 0 || i >= frames || dir == null) return null;
            BufferedImage im = cache.get(i);
            if (im == null) {
                try { im = ImageIO.read(dir.resolve(String.format("f%05d.jpg", i + 1)).toFile()); }
                catch (IOException e) { return null; }
                if (im == null) return null;
                cache.put(i, im);
                thumbW = Math.max(16, THUMB_H * im.getWidth() / im.getHeight());
            }
            return im;
        }
        synchronized BufferedImage thumb(int i) {
            BufferedImage t = thumbs.get(i);
            if (t == null) {
                BufferedImage im = frame(i);
                if (im == null) return null;
                t = new BufferedImage(thumbW, THUMB_H, BufferedImage.TYPE_INT_RGB);
                Graphics2D g = t.createGraphics();
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(im, 0, 0, thumbW, THUMB_H, null);
                g.dispose();
                thumbs.put(i, t);
            }
            return t;
        }
    }

    /** V: attach a video at the playhead. Its audio track (if any) is dropped
     *  on the last track as a reference clip. */
    void attachVideoDialog() {
        if (!haveFfmpeg()) { toast("ffmpeg not found — needed for video (sudo apt install ffmpeg)"); return; }
        JFileChooser fc = new JFileChooser(video != null && video.path.getParent() != null
                ? video.path.getParent().toFile() : DIR.toFile());
        fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter(
                "video files", "mp4", "mkv", "webm", "mov", "avi", "gif"));
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        pushUndo("");
        attachVideo(fc.getSelectedFile().toPath(), playPos, true);
        markEdit();
        showMonitor(true);
    }

    void attachVideo(Path path, double start, boolean addRefAudio) {
        VideoRef v = new VideoRef(path, start);
        video = v;
        new Thread(() -> prepareVideo(v, addRefAudio), "video-prep").start();
    }

    void prepareVideo(VideoRef v, boolean addRefAudio) {
        try {
            if (!Files.exists(v.path)) { v.status = "file not found"; toast("video not found: " + v.path); return; }
            if (!haveFfmpeg()) { v.status = "ffmpeg not found"; toast("ffmpeg not found — needed for video"); return; }
            String base = v.path.getFileName().toString().replaceFirst("\\.[^.]+$", "").replace(' ', '-');
            int hash = Objects.hash(v.path.toAbsolutePath().toString(), Files.size(v.path),
                                    Files.getLastModifiedTime(v.path).toMillis());
            Path dir = VIDEO_CACHE.resolve(base + "-" + Integer.toHexString(hash));
            Path meta = dir.resolve("meta.txt");
            if (!Files.exists(meta)) {
                v.status = "extracting frames…";
                toast("extracting video frames (first time only)…");
                Files.createDirectories(dir);
                double fps = 30;
                try {   // keep the native rate up to 30 fps; faster recordings are thinned
                    String[] r = run("ffprobe", "-v", "error", "-select_streams", "v:0", "-show_entries",
                            "stream=r_frame_rate", "-of", "csv=p=0", v.path.toString()).trim().split("/");
                    double nat = r.length == 2 ? Double.parseDouble(r[0]) / Double.parseDouble(r[1]) : Double.parseDouble(r[0]);
                    if (nat > 1 && nat < 30) fps = nat;
                } catch (Exception ignore) {}
                String fpsStr = String.format(Locale.ROOT, "%.3f", fps);
                run("ffmpeg", "-v", "error", "-y", "-i", v.path.toString(), "-t", String.valueOf(VIDEO_MAX_SECS),
                    "-vf", "fps=" + fpsStr + ",scale=640:-2", "-q:v", "4", dir.resolve("f%05d.jpg").toString());
                int n;
                try (var st = Files.list(dir)) { n = (int) st.filter(p -> p.getFileName().toString().endsWith(".jpg")).count(); }
                if (n == 0) throw new IOException("no frames extracted");
                Files.writeString(meta, fpsStr + " " + n + "\n");
            }
            String[] m = Files.readString(meta).trim().split("\\s+");
            v.fps = Double.parseDouble(m[0]); v.frames = Integer.parseInt(m[1]); v.dir = dir; v.status = null;
            toast(String.format(Locale.ROOT, "video ready: %.1fs at %.2f fps — M opens the monitor, [ ] step frames", v.dur(), v.fps));
            if (addRefAudio) {
                Path wav = SAMPLE_DIR.resolve(base + "-ref.wav");
                if (!Files.exists(wav)) {
                    Files.createDirectories(SAMPLE_DIR);
                    try {
                        run("ffmpeg", "-v", "error", "-y", "-i", v.path.toString(), "-vn", "-t", String.valueOf(VIDEO_MAX_SECS),
                            "-ac", "2", "-ar", String.valueOf(SR), "-c:a", "pcm_s16le", wav.toString());
                    } catch (Exception noAudio) { Files.deleteIfExists(wav); }
                }
                if (Files.exists(wav)) {
                    String fn = wav.getFileName().toString();
                    SwingUtilities.invokeLater(() -> {
                        Clip c = addSampleClip(fn, nTracks - 1, v.start);
                        if (c != null) {
                            c.vlink = true;
                            showTrack(c.track);
                            toast("video's audio on track " + nTracks + ", linked to the picture — mute it (click the "
                                    + nTracks + ") or delete it");
                        }
                    });
                }
            }
        } catch (Exception e) {
            v.status = "failed: " + e.getMessage();
            toast("video failed: " + e.getMessage());
        }
    }

    void showVideoMenu() {
        JPopupMenu m = new JPopupMenu();
        JMenuItem att = new JMenuItem(video == null ? "attach video…  (V)" : "replace video…  (V)");
        att.addActionListener(ev -> attachVideoDialog());
        m.add(att);
        if (video != null) {
            JMenuItem mon = new JMenuItem("monitor window  (M)");
            mon.addActionListener(ev -> showMonitor(true));
            JMenuItem here = new JMenuItem("start the video at the playhead");
            here.addActionListener(ev -> { pushUndo(""); moveVideoBy(playPos - video.start); markEdit(); });
            JMenuItem off = new JMenuItem("type the video start…");
            off.addActionListener(ev -> {
                String in = (String) JOptionPane.showInputDialog(this,
                        "Video starts at (seconds; negative = the recording began before 0):",
                        "Video start", JOptionPane.PLAIN_MESSAGE, null, null, String.format(Locale.ROOT, "%.3f", video.start));
                if (in == null) return;
                try { pushUndo(""); moveVideoBy(Double.parseDouble(in.trim()) - video.start); markEdit(); }
                catch (NumberFormatException ex) { toast("couldn't parse \"" + in + "\""); }
            });
            JMenuItem rm = new JMenuItem("remove video");
            rm.addActionListener(ev -> { pushUndo(""); video = null; markEdit(); toast("video removed (ctrl+Z undoes)"); });
            m.add(mon); m.add(here); m.add(off);
            if (sel != null) {
                JMenuItem ln = new JMenuItem((sel.vlink ? "unlink \"" : "link \"") + sel.name + "\" " + (sel.vlink ? "from" : "to") + " the video");
                ln.addActionListener(ev -> {
                    pushUndo(""); sel.vlink = !sel.vlink; markEdit();
                    toast(sel.vlink ? sel.name + " now moves with the video" : sel.name + " unlinked");
                });
                m.add(ln);
            }
            m.addSeparator(); m.add(rm);
        }
        pop(m, this, actRect(0).x, paletteY() + 26);
    }

    /** Moves the video and every clip linked to it by delta seconds. */
    void moveVideoBy(double delta) {
        VideoRef v = video;
        if (v != null) v.start += delta;
        synchronized (lock) { for (Clip c : clips) if (c.vlink) c.start += delta; }
    }

    /** How much of a sample clip's recording (as a fraction of its length)
     *  plays in the first `lt` seconds of the clip. Tape mode integrates the
     *  pitch sweep; LFO wobble is ignored. Negative lt extrapolates backwards. */
    static double srcConsumed(Clip c, double lt) {
        int n = sample(c.file)[0].length;
        double speed = c.p[speedIdx(c.type)];
        if (keepLen(c)) return lt * SR * speed / n;
        int steps = 400;
        double dt = lt / steps, acc = 0;
        for (int i = 0; i < steps; i++) {
            double prog = (i + 0.5) * dt / c.dur;
            acc += Math.pow(2, (c.p[P_PITCH] + c.p[P_PSWP] * prog) / 12.0) * speed * dt;
        }
        return acc * SR / n;
    }

    /** Re-bases a linear sweep so that a clip cut at `frac` of its length keeps
     *  the same value curve: the left part gets the first frac of the sweep,
     *  the right part starts where the sweep had got to and finishes it. */
    static void splitSweep(Clip left, Clip right, int base, int swp, double frac, double fracLeft) {
        double s = left.p[swp];
        right.p[base] = left.p[base] + s * frac;
        right.p[swp] = s * (1 - frac);
        left.p[swp] = s * fracLeft;   // fracLeft > frac: the left keeps its slope over its crossfade tail
    }

    static final double XFADE = 0.005;   // crossfade length at a split
    /** X: split the selected clip at the playhead. */
    void splitSel() {
        if (sel == null && !laneSel().isEmpty()) { splitLanes(playPos); return; }
        if (sel == null) { toast("select a clip first"); return; }
        double t = playPos;
        if (t <= sel.start + 0.01 || t >= sel.end() - 0.01) { toast("put the playhead inside the clip to split it"); return; }
        pushUndo("");
        Clip a = sel, b = copyClip(a);
        double frac = (t - a.start) / a.dur, fracL = (t - a.start + XFADE) / a.dur;
        if (sampled(a)) {
            int si = startIdx(a.type);
            double st = a.p[si] + srcConsumed(a, t - a.start);
            b.p[si] = looping(a) ? st - Math.floor(st) : Math.min(1, st);
        }
        splitSweep(a, b, P_PITCH, P_PSWP, frac, fracL);
        splitSweep(a, b, P_CUT, P_CSWP, frac, fracL);
        splitSweep(a, b, P_PAN, P_PANSWP, frac, fracL);
        if (a.type == CLOUD) splitSweep(a, b, NCOMMON + 1, NCOMMON + 6, frac, fracL);
        if (a.type == CHOIR) splitSweep(a, b, NCOMMON + CH_GATHER, NCOMMON + CH_GSWP, frac, fracL);
        b.start = t; b.dur = a.end() - t;
        a.dur = t - a.start + XFADE;                 // the halves overlap by XFADE: the left's
        a.p[P_REL] = XFADE;                          // fade-out and the right's fade-in sum to 1,
        b.p[P_ATT] = XFADE;                          // so the cut is a crossfade, not a notch
        synchronized (lock) { clips.add(b); }
        sel = b;
        markEdit();
        toast(String.format(Locale.ROOT, "split at %.2fs — the right half is selected", t));
    }

    /** Left-edge trim to a new start time: the clip shrinks or grows from the
     *  left while its content stays put (sample position and sweeps re-based). */
    void trimStart(Clip c, double newStart) {
        newStart = Math.min(newStart, c.end() - 0.05);
        double delta = newStart - c.start;
        if (Math.abs(delta) < 1e-9) return;
        double frac = delta / c.dur;
        if (sampled(c)) {
            int si = startIdx(c.type);
            double st = c.p[si] + srcConsumed(c, delta);
            c.p[si] = looping(c) ? st - Math.floor(st) : Math.max(0, Math.min(1, st));
        }
        int[][] sweeps = {{P_PITCH, P_PSWP}, {P_CUT, P_CSWP}, {P_PAN, P_PANSWP}};
        for (int[] sw : sweeps) { c.p[sw[0]] += c.p[sw[1]] * frac; c.p[sw[1]] *= (1 - frac); }
        if (c.type == CLOUD) { c.p[NCOMMON + 1] += c.p[NCOMMON + 6] * frac; c.p[NCOMMON + 6] *= (1 - frac); }
        if (c.type == CHOIR) { c.p[NCOMMON + CH_GATHER] += c.p[NCOMMON + CH_GSWP] * frac; c.p[NCOMMON + CH_GSWP] *= (1 - frac); }
        c.start = newStart; c.dur -= delta;
    }

    // ---- monitor: a separate window showing the frame under the playhead
    JFrame monitor;
    void showMonitor(boolean show) {
        if (monitor == null) {
            JPanel pnl = new JPanel() {
                @Override protected void paintComponent(Graphics g0) {
                    super.paintComponent(g0);
                    paintMonitor((Graphics2D) g0, getWidth(), getHeight());
                }
            };
            pnl.setBackground(Color.BLACK);
            pnl.setPreferredSize(new Dimension(640, 396));
            pnl.setFocusable(true);
            pnl.addKeyListener(new KeyAdapter() {
                @Override public void keyPressed(KeyEvent e) { handleKey(e); }
                @Override public void keyReleased(KeyEvent e) { handleKeyRelease(e); }
            });
            pnl.addMouseListener(new MouseAdapter() { @Override public void mousePressed(MouseEvent e) { pnl.requestFocusInWindow(); } });
            monitor = new JFrame("SfxLab — video monitor");
            monitor.setDefaultCloseOperation(WindowConstants.HIDE_ON_CLOSE);
            monitor.add(pnl);
            monitor.pack();
            Window top = SwingUtilities.getWindowAncestor(this);
            if (top != null) monitor.setLocation(top.getX() + top.getWidth() - monitor.getWidth() - 20, top.getY() + 60);
        }
        monitor.setVisible(show);
        if (show) monitor.toFront();
    }
    void toggleMonitor() { showMonitor(monitor == null || !monitor.isVisible()); }

    void paintMonitor(Graphics2D g, int w, int h) {
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        VideoRef v = video;
        if (v == null) { g.setColor(Color.GRAY); g.drawString("no video — V attaches one", 14, 24); return; }
        int idx = v.frameAt(playPos);
        BufferedImage im = v.frame(idx);
        int ih = h - 22;
        if (im != null) {
            double sc = Math.min(w / (double) im.getWidth(), ih / (double) im.getHeight());
            int dw = (int) (im.getWidth() * sc), dh = (int) (im.getHeight() * sc);
            g.drawImage(im, (w - dw) / 2, (ih - dh) / 2, dw, dh, null);
        } else {
            g.setColor(Color.GRAY);
            String s = v.status != null ? v.status
                     : idx < 0 ? String.format(Locale.ROOT, "video starts at %.2fs", v.start) : "past the end of the video";
            g.drawString(s, (w - g.getFontMetrics().stringWidth(s)) / 2, ih / 2);
        }
        g.setColor(new Color(90, 255, 190));
        String tc = String.format(Locale.ROOT, "%7.3fs   frame %d / %d   video %.3fs", playPos, idx, v.frames, playPos - v.start);
        g.drawString(tc, 10, h - 7);
        g.setColor(Color.GRAY);
        String hint = "SPACE play · [ ] step · K marker";
        int hw = g.getFontMetrics().stringWidth(hint);
        if (w - hw - 10 > g.getFontMetrics().stringWidth(tc) + 30) g.drawString(hint, w - hw - 10, h - 7);
    }

    /** [ / ]: move the playhead one video frame (50 ms when there's no video). */
    void stepFrame(int d) {
        VideoRef v = video;
        playing = false; solo = null;
        if (v != null && v.frames > 0) {
            int idx = v.frameAt(playPos) + d;
            seekTo = Math.max(0, v.start + idx / v.fps);
        } else seekTo = Math.max(0, playPos + d * 0.05);
    }

    // ---- markers
    void addMarker() {
        String name = (String) JOptionPane.showInputDialog(this, String.format(Locale.ROOT, "Marker name at %.3fs:", playPos),
                "Add marker", JOptionPane.PLAIN_MESSAGE, null, null, "m" + (markers.size() + 1));
        if (name == null) return;
        name = name.trim().replace(' ', '-');
        if (name.isEmpty()) name = "m" + (markers.size() + 1);
        pushUndo("");
        markers.add(new Marker(playPos, name));
        markers.sort(Comparator.comparingDouble(m -> m.t));
        markEdit();
        toast("marker " + name + " — clip drags snap to it");
    }

    Marker nearestMarker(double t, double maxDist) {
        Marker best = null;
        for (Marker m : markers)
            if (Math.abs(m.t - t) <= maxDist && (best == null || Math.abs(m.t - t) < Math.abs(best.t - t))) best = m;
        return best;
    }

    void removeMarker(Marker m) {
        if (m == null) { toast("no marker there"); return; }
        pushUndo("");
        markers.remove(m);
        markEdit();
        toast("removed marker " + m.name);
    }

    // ---- sync to mod: the mod's own tools/sync_sfxlab.sh, run from here (the regulator panel's button). It checks the
    // saved family files, bakes what they play, and copies the runtime, the families and the bake into the mod. What
    // is synced is what is SAVED: edits still in a family's working copy (not yet S) stay there, untouched. Nothing
    // is committed in either repository, and the game reads the result at its next launch.
    static final String SYNC_SCRIPT = "tools/sync_sfxlab.sh";
    boolean syncing;
    /** The mod checkout: the remembered one, else one found above the forge's mirror folder, else asked for. */
    Path findMod() {
        if (!modDir.isEmpty() && Files.exists(Paths.get(modDir).resolve(SYNC_SCRIPT))) return Paths.get(modDir);
        if (!forgeMirror.isEmpty()) for (Path p = Paths.get(forgeMirror).toAbsolutePath(); p != null; p = p.getParent()) if (Files.exists(p.resolve(SYNC_SCRIPT))) return p;
        JFileChooser fc = new JFileChooser(DIR.getParent() != null ? DIR.getParent().toFile() : DIR.toFile());
        fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        fc.setDialogTitle("The mod's folder (the one holding " + SYNC_SCRIPT + ")");
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return null;
        Path p = fc.getSelectedFile().toPath();
        if (!Files.exists(p.resolve(SYNC_SCRIPT))) { toast("no " + SYNC_SCRIPT + " in " + p); return null; }
        return p;
    }
    void syncToMod() {
        if (syncing) { toast("a sync is already running"); return; }
        Path mod = findMod();
        if (mod == null) return;
        if (!mod.toString().equals(modDir)) { modDir = mod.toString(); saveCfg(); }
        JTextArea out = new JTextArea(22, 100);
        out.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12)); out.setEditable(false);
        JDialog dlg = new JDialog(SwingUtilities.getWindowAncestor(this), "Sync to mod — " + mod);
        dlg.add(new JScrollPane(out)); dlg.pack(); dlg.setLocationRelativeTo(this); dlg.setVisible(true);
        out.append("syncing what is saved (S) in " + DIR + "\ninto " + mod + "\n\n");
        syncing = true;
        Thread t = new Thread(() -> {
            String verdict;
            try {
                ProcessBuilder pb = new ProcessBuilder("bash", SYNC_SCRIPT).directory(mod.toFile()).redirectErrorStream(true);
                pb.environment().put("SFXLAB_SRC", DIR.toAbsolutePath().toString());
                Process p = pb.start();
                try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                    for (String l; (l = r.readLine()) != null; ) { String line = l; SwingUtilities.invokeLater(() -> { out.append(line + "\n"); out.setCaretPosition(out.getDocument().getLength()); }); }
                }
                int code = p.waitFor();
                verdict = code == 0 ? "\nSYNCED. Nothing was committed in either repository; the game picks this up at its next launch.\n"
                                    : "\nNOT SYNCED (exit " + code + "): the lines above say why. The mod is as it was unless the copying had begun.\n";
            } catch (Exception e) { verdict = "\nNOT SYNCED: " + e + "\n"; }
            String v = verdict;
            SwingUtilities.invokeLater(() -> { out.append(v); out.setCaretPosition(out.getDocument().getLength()); syncing = false; });
        }, "sync-to-mod");
        t.setDaemon(true); t.start();
    }

    // ---- lab.cfg: export settings
    void loadCfg() {
        try {
            if (!Files.exists(CFG_FILE)) return;
            for (String l : Files.readAllLines(CFG_FILE)) {
                int eq = l.indexOf('=');
                if (eq < 0) continue;
                String k = l.substring(0, eq).trim(), v = l.substring(eq + 1).trim();
                switch (k) {
                    case "export_dir" -> exportDir = v;
                    case "forge_mirror" -> forgeMirror = v;
                    case "mod_dir" -> modDir = v;
                    case "browser" -> browserOn = v.equals("1");
                    case "inst_browser" -> instBrowserOn = v.equals("1");
                    case "bench" -> benchOn = v.equals("1");
                    case "bpanel" -> bpanelOn = v.equals("1");
                    case "shapes" -> shapesOn = v.equals("1");
                    case "bench_name" -> benchName = v.isEmpty() ? null : v;
                    case "family" -> family = v.isEmpty() ? null : v;
                    case "bpanel_fold" -> panelFold = v;
                    case "export_ogg" -> expOgg = v.equals("1");
                    case "export_mono" -> expMono = v.equals("1");
                    case "export_norm" -> expNorm = v.equals("1");
                    case "export_trim" -> expTrim = v.equals("1");
                    case "mono_out" -> monoOut = v.equals("1");
                    case "roll_row_h" -> { try { rowH = Math.max(ROW_MIN, Math.min(ROW_MAX, Integer.parseInt(v))); } catch (NumberFormatException ignored) {} }
                    case "lane_h" -> { try { laneH = Math.max(LANE_MIN, Math.min(LANE_MAX, Integer.parseInt(v))); } catch (NumberFormatException ignored) {} }
                    case "roll_place" -> rollDbl = v.equals("2");
                    case "roll_tall" -> rollTall = v.equals("1");
                    case "param_fold" -> paramFold = v.equals("1");
                    case "roll_fold" -> rollFold = v.equals("1");
                    case "jam_latency_ms" -> { try { jamLatMs = Math.max(6, Integer.parseInt(v)); } catch (NumberFormatException ignored) {} }
                    case "jam_offset_ms" -> { try { jamOffMs = Integer.parseInt(v); } catch (NumberFormatException ignored) {} }
                }
            }
        } catch (Exception e) { System.err.println("cfg load failed: " + e); }
    }
    void saveCfg() {
        try {
            Files.createDirectories(DIR);
            safeWrite(CFG_FILE, String.format("export_dir=%s%nexport_ogg=%d%nexport_mono=%d%nexport_norm=%d%nexport_trim=%d%nforge_mirror=%s%nbrowser=%d%nbench=%d%nbpanel=%d%nbench_name=%s%nfamily=%s%nbpanel_fold=%s%nmono_out=%d%nmod_dir=%s%njam_latency_ms=%d%njam_offset_ms=%d%nshapes=%d%nroll_row_h=%d%nroll_place=%d%nroll_tall=%d%nroll_fold=%d%nlane_h=%d%ninst_browser=%d%nparam_fold=%d%n",
                    exportDir, expOgg ? 1 : 0, expMono ? 1 : 0, expNorm ? 1 : 0, expTrim ? 1 : 0, forgeMirror, browserOn ? 1 : 0,
                    benchOn ? 1 : 0, bpanelOn ? 1 : 0, benchName != null ? benchName : "", family != null ? family : "", panelFold, monoOut ? 1 : 0, modDir, jamLatMs, jamOffMs, shapesOn ? 1 : 0, rowH, rollDbl ? 2 : 1, rollTall ? 1 : 0, rollFold ? 1 : 0, laneH, instBrowserOn ? 1 : 0, paramFold ? 1 : 0));
        } catch (IOException e) { toast("cfg save failed: " + e); }
    }

    // ---- safer saves (2026-12-21). A save used to write straight over the old file: a crash or a full disk part way
    // left half a song. Now the text goes to a temporary file beside it, is flushed to the disk, and takes the old
    // file's place in one step. The file it replaces is kept under .history/<path>/<when it was saved>.sfx, the last
    // KEEP_VERSIONS of each: every save of a project (S), a family and the instrument bank; the workspace's autosave
    // keeps one every WS_GAP_MS at most, and always the one an open or a clear is about to replace.
    static final Path HISTORY_DIR = DIR.resolve(".history");
    static final int KEEP_VERSIONS = 20;
    static final long WS_GAP_MS = 10 * 60 * 1000;
    static final java.time.format.DateTimeFormatter VERSION_NAME = java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS", Locale.ROOT);
    boolean wsKeep = false;        // the next autosave replaces another piece of work: keep it whatever the gap
    long wsSeq = -1;               // editSeq when the workspace was last opened or cleared: unchanged, there is nothing of its own to keep

    static void safeWrite(Path f, String text) throws IOException { safeWrite(f, text.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
    static void safeWrite(Path f, byte[] data) throws IOException {
        Path t = Files.exists(f) ? f.toRealPath() : f.toAbsolutePath();   // through a link, to the file itself
        Path tmp = t.resolveSibling("." + t.getFileName() + ".tmp");
        try {
            try (var ch = java.nio.channels.FileChannel.open(tmp, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
                var bb = java.nio.ByteBuffer.wrap(data);
                while (bb.hasRemaining()) ch.write(bb);
                ch.force(true);
            }
            try { Files.move(tmp, t, StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException e) { Files.move(tmp, t, StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(tmp); }
    }
    /** A deliberate save: the version it replaces is kept. */
    static void saveVersioned(Path f, String text) throws IOException { keepVersion(f, text, 0); safeWrite(f, text); }
    static Path versionsDir(Path f) {
        Path a = f.toAbsolutePath().normalize(), d = DIR.toAbsolutePath().normalize();
        String rel = (a.startsWith(d) ? d.relativize(a) : a.getFileName()).toString();
        return HISTORY_DIR.resolve(rel.replaceFirst("\\.sfx$", ""));
    }
    /** A file's kept versions, oldest first. */
    static List<Path> versions(Path f) throws IOException {
        Path d = versionsDir(f);
        if (!Files.isDirectory(d)) return new ArrayList<>();
        try (var st = Files.list(d)) {
            return new ArrayList<>(st.filter(p -> p.getFileName().toString().matches("\\d{8}-\\d{6}-\\d{3}\\.sfx")).sorted().toList());
        }
    }
    /** Copies f as it is on disk into its history before `next` replaces it. Nothing to do when they are the same, or when
     *  the newest version kept is less than gapMs older than f. Never stops a save: a history that can't be written is logged. */
    static void keepVersion(Path f, String next, long gapMs) {
        try {
            if (!Files.exists(f)) return;
            byte[] old = Files.readAllBytes(f);
            if (old.length == 0 || Arrays.equals(old, next.getBytes(java.nio.charset.StandardCharsets.UTF_8))) return;
            var when = Files.getLastModifiedTime(f);
            List<Path> vs = versions(f);
            if (!vs.isEmpty()) {
                Path last = vs.get(vs.size() - 1);
                if (gapMs > 0 && when.toMillis() - Files.getLastModifiedTime(last).toMillis() < gapMs) return;
                if (Arrays.equals(old, Files.readAllBytes(last))) return;
            }
            Path d = versionsDir(f);
            Files.createDirectories(d);
            Path v;
            for (long ms = when.toMillis(); Files.exists(v = d.resolve(VERSION_NAME.format(java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault())) + ".sfx")); ms++) {}
            safeWrite(v, old);
            Files.setLastModifiedTime(v, when);
            vs.add(v);
            Collections.sort(vs);
            for (int i = 0; i < vs.size() - KEEP_VERSIONS; i++) Files.deleteIfExists(vs.get(i));
        } catch (Exception e) { System.err.println("no version kept of " + f + ": " + e); }
    }
    /** An open or a clear is about to replace the workspace: if it was edited since the last one, its last state is kept. */
    void keepWorkspace() {
        if (Boolean.getBoolean("sfxlab.noautosave") || editSeq == wsSeq) return;
        if (dirty) saveProject(true);
        wsKeep = true;
    }
    /** What "earlier versions" offers: this song's and the workspace's, newest first. */
    List<Path> versionList() throws IOException {
        List<Path> out = versions(PROJECT_FILE);
        if (lastStampName != null) out.addAll(versions(PROJECTS_DIR.resolve(lastStampName)));
        out.sort(Comparator.comparing((Path p) -> p.getFileName().toString()).reversed());
        return out;
    }
    static String versionLabel(Path v) {
        try {
            long clips; try (var ls = Files.lines(v)) { clips = ls.filter(l -> l.startsWith("clip ")).count(); }
            String from = v.getParent().equals(versionsDir(PROJECT_FILE)) ? "workspace autosave" : v.getParent().getFileName().toString();
            return String.format(Locale.ROOT, "%-18s %-28s %6d clips", java.time.format.DateTimeFormatter.ofPattern("EEE d MMM  HH:mm", Locale.ROOT)
                    .format(Files.getLastModifiedTime(v).toInstant().atZone(java.time.ZoneId.systemDefault())), from, clips);
        } catch (Exception e) { return v.getFileName().toString(); }
    }
    /** Opens a kept version as the song it was: S saves it back under the song's name (the one it replaces is kept in turn). */
    void loadVersion(Path v) {
        String name = lastStampName; long q = editSeq;
        loadProjectFile(v);
        if (editSeq == q) return;   // it didn't open; the toast says why
        lastStampName = name;
        toast("opened the version of " + versionLabel(v).trim().replaceAll("\\s+", " ") + " · ctrl+Z goes back · S saves it");
    }
    void versionsDialog() {
        try {
            List<Path> vs = versionList();
            if (vs.isEmpty()) { toast("no earlier versions yet: each save (S) keeps the one it replaces"); return; }
            JList<String> li = new JList<>(vs.stream().map(SfxLab::versionLabel).toArray(String[]::new));
            li.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            li.setSelectionMode(ListSelectionModel.SINGLE_SELECTION); li.setSelectedIndex(0); li.setVisibleRowCount(16);
            if (JOptionPane.showConfirmDialog(this, new JScrollPane(li), "Open an earlier version", JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION || li.getSelectedIndex() < 0) return;
            loadVersion(vs.get(li.getSelectedIndex()));
        } catch (IOException e) { toast("couldn't list the versions: " + e); }
    }

    /** Autosave of the workspace — always project.sfx, never a named stamp. */
    void saveProject(boolean quiet) {
        try {
            Files.createDirectories(DIR);
            String txt = projectText();
            keepVersion(PROJECT_FILE, txt, wsKeep ? 0 : WS_GAP_MS);
            safeWrite(PROJECT_FILE, txt);
            wsKeep = false;
            dirty = false;
            if (!quiet) toast("workspace autosaved — S stamps it to a named .sfx");
        } catch (Exception e) { toast("save failed: " + e); }
    }

    /** S: the one save. Stamps the current timeline into a named .sfx copy. */
    void stampProject() {
        String def = lastStampName != null ? lastStampName.replaceFirst("\\.sfx$", "") : "";
        String name = (String) JOptionPane.showInputDialog(this, "Save timeline as (in projects/):",
                "Save", JOptionPane.PLAIN_MESSAGE, null, null, def);
        if (name == null) return;
        name = name.trim();
        if (name.isEmpty()) return;
        if (!name.toLowerCase(Locale.ROOT).endsWith(".sfx")) name += ".sfx";
        if (name.equals(PROJECT_FILE.getFileName().toString())) {
            toast("that's the workspace file — pick another name");
            return;
        }
        Path f = PROJECTS_DIR.resolve(name);
        // re-stamping the last-used name is plain "save"; a different existing
        // name is a real overwrite and asks first
        if (Files.exists(f) && !name.equals(lastStampName) && JOptionPane.showConfirmDialog(this,
                name + " exists — overwrite?", "Save", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION)
            return;
        try {
            Files.createDirectories(PROJECTS_DIR);
            saveVersioned(f, projectText());
            lastStampName = name;
            toast("saved " + name);
        } catch (Exception e) { toast("save failed: " + e); }
    }

    /** Loads a .sfx into the workspace. The named file itself is never edited
     *  in place — S re-stamps it. Undoable, so ctrl+Z restores the old timeline. */
    void loadProjectFile(Path f) {
        try {
            boolean[] lp = new boolean[1];
            double[] tv = new double[TRACKS];
            Arrays.fill(tv, 1.0);
            boolean[] mu = new boolean[TRACKS];
            LinkedHashMap<String, Clip> in = new LinkedHashMap<>();
            List<Clip> cs = parseProject(Files.readAllLines(f), lp, tv, mu, in);
            keepWorkspace();
            pushUndo("");
            playing = false; solo = null; soloMask = 0;
            synchronized (lock) { clips.clear(); clips.addAll(cs); }
            insts.clear(); insts.putAll(in);
            drumRefSeen.clear();
            curInst = insts.isEmpty() ? null : insts.keySet().iterator().next();
            System.arraycopy(tv, 0, trackVol, 0, TRACKS);
            System.arraycopy(mu, 0, mute, 0, TRACKS);
            loopOn = lp[0];
            loadExtras(f);
            sel = null; seekTo = 0;
            String fn = f.getFileName().toString();
            if (!fn.equals(PROJECT_FILE.getFileName().toString())) lastStampName = fn;
            markEdit(); wsSeq = editSeq;
            toast("opened " + fn + " into the workspace (" + cs.size() + " clips)");
        } catch (Exception e) { toast("open failed: " + e); }
    }

    void openProject() {
        JFileChooser fc = new JFileChooser((Files.isDirectory(PROJECTS_DIR) ? PROJECTS_DIR : DIR).toFile());
        fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("SfxLab projects (*.sfx)", "sfx"));
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION)
            loadProjectFile(fc.getSelectedFile().toPath());
    }

    /** N: clear the workspace for the next sound. Undoable, so no confirm nag. */
    void clearWorkspace() {
        keepWorkspace();
        pushUndo("");
        playing = false; solo = null; soloMask = 0;
        synchronized (lock) { clips.clear(); }
        Arrays.fill(trackVol, 1.0);
        Arrays.fill(mute, false);
        trackAmp = new double[TRACKS][];
        trackComp = new double[TRACKS][];
        trackEq = new double[TRACKS][];
        master = null; masterAB = 0; space = null;
        trackGuitar = new double[TRACKS][];
        markers.clear(); video = null;
        loopOn = false; sel = null; seekTo = 0;
        rootHz = ROOT_DEFAULT;
        bpm = 0; meterNum = 4; meterDen = 4; loopA = loopB = 0;
        insts.clear(); curInst = null; lastPitch.clear(); lastNoteLen.clear(); drumRefSeen.clear();
        Arrays.fill(trackName, null); rollTrack = -1; scaleIdx = 0;
        Arrays.fill(pads, null); jamKeys = null; jamC = 3; projKitLines.clear(); projLayerLines.clear(); refreshLayers(); chokeGroups.clear();
        Arrays.fill(hotbar, null); hotbarSet = false;
        lanes.clear(); selLanes.clear(); openStrip = -1;
        nTracks = MIN_TRACKS; trackScroll = 0; selTrack = Math.min(selTrack, nTracks - 1);
        lastStampName = null;
        markEdit(); wsSeq = editSeq;
        toast("workspace cleared (ctrl+Z undoes)");
    }

    /** Every project load goes through here: the runtime's parser, then each note filled in from its instrument. */
    static List<Clip> parseProject(Path f, boolean[] loopOut, double[] tvolOut, boolean[] muteOut) throws IOException {
        return parseProject(Files.readAllLines(f), loopOut, tvolOut, muteOut, null);
    }
    static List<Clip> parseProject(List<String> lines, boolean[] loopOut, double[] tvolOut, boolean[] muteOut, Map<String, Clip> instsOut) {
        return SfxFormat.parseProjectNotes(lines, loopOut, tvolOut, muteOut, instsOut);
    }

    /** A small starter arrangement so an empty install makes a sound: a spell impact. */
    void demoProject() {
        Clip pad = addPal(0, 4, 0.0); pad.dur = 2.6; pad.p[P_ECHO] = 0.4; pad.p[P_REL] = 1.2; pad.p[P_LEVEL] = 0.5;
        addPal(7, 0, 0.0);                                        // woosh in
        addPal(6, 1, 0.85);                                       // zap at the impact
        Clip spk = addPal(8, 2, 0.9); spk.p[P_ECHO] = 0.3;        // sparkle shower
        Clip dwn = addPal(5, 3, 0.95); dwn.p[P_LEVEL] = 0.5;      // downer tail
        toast("demo project — SPACE plays it");
    }
    Clip addPal(int palIdx, int track, double start) {
        Clip c = fromPal(PALETTE[palIdx], track, start);
        synchronized (lock) { clips.add(c); }
        return c;
    }

    // ---- meters (2026-12-21). The audio thread leaves each track's level (after its compressor, amp, fader and trims) and the
    // mix's (going into the limiter, where over 0 dB is SAT) here every block; the window only draws them.
    static final int M_MIX = TRACKS, PK_ROW = TRACKS + 2;   // a render keeps a row a block: the tracks' peaks, the mix's, the limiter's lowest gain
    final float[] mLvl = new float[TRACKS + 1], mHold = new float[TRACKS + 1], mMax = new float[TRACKS + 1];   // now (falling 30 dB/s), held 1.5 s, the highest since play
    final int[] mHoldN = new int[TRACKS + 1];
    volatile float mLim = 1, mLimMax = 1;   // the master's limiter: its gain now (let go of slowly, to be read) and its lowest since play
    final Loudness loud = new Loudness();
    volatile boolean metersMoving, meterReset;
    boolean meterWas;
    static final float M_FALL = (float) Math.pow(10, -30 / 20.0 * BLOCK / SR), M_FLOOR = (float) Math.pow(10, -48 / 20.0);
    static final int M_HOLD = (int) (1.5 * SR / BLOCK);

    /** One block (the audio thread). cached: a render is playing, its meters were taken with it. preview: P's single clip, which
     *  moves the meters but is not the song, so the peaks and the loudness stay the song's. */
    void meterBlock(Engine e, boolean cached, int at, boolean on, boolean preview, double[] l, double[] r) {
        boolean song = on && !preview;
        if (meterReset || song && !meterWas) { meterReset = false; Arrays.fill(mMax, 0); mLimMax = 1; loud.reset(); }
        meterWas = on ? song : false;
        float[] pk = cached ? cachePk : null;
        int row = Math.max(0, at + BLOCK / 2) / BLOCK * PK_ROW;
        boolean moving = false;
        float lg = 1;
        if (cached) { if (pk != null && row + TRACKS + 1 < pk.length) lg = pk[row + TRACKS + 1]; }
        else if (e.masterSt != null) { lg = (float) e.masterSt.limMin; e.masterSt.limMin = 1; }
        if (!on) lg = 1;
        mLim = Math.min(lg, 1 - (1 - mLim) * 0.985f);
        if (song && lg < mLimMax) mLimMax = lg;
        for (int i = 0; i <= TRACKS; i++) {
            float v = 0;
            if (cached) { if (pk != null && row + i < pk.length) v = pk[row + i]; }
            else if (i < TRACKS) { v = (float) e.trackPeak[i]; }
            else v = (float) e.inPeak;
            if (i < TRACKS) e.trackPeak[i] = 0;
            if (!on) v = 0;
            mLvl[i] = Math.max(v, mLvl[i] * M_FALL);
            if (v > 0 && v >= mHold[i]) { mHold[i] = v; mHoldN[i] = M_HOLD; }
            else if (mHoldN[i] > 0) mHoldN[i]--;
            else mHold[i] *= M_FALL;
            if (song && v > mMax[i]) mMax[i] = v;
            if (mHold[i] > M_FLOOR) moving = true;
        }
        if (cached && on && mLvl[M_MIX] > 1 && master == null) clipAt = System.currentTimeMillis();   // SAT, as live
        metersMoving = moving;
        if (song) loud.add(l, r, l.length, monoOut);
    }

    /** Loudness as broadcast and streaming measure it (ITU-R BS.1770: K-weighted, gated), in LUFS: the last 3 seconds, and the
     *  whole since reset(). One thread feeds it, any may read shortT and whole. -inf until there is enough to say. */
    static final class Loudness {
        volatile double shortT = Double.NEGATIVE_INFINITY, whole = Double.NEGATIVE_INFINITY;
        static final int SUB = SR / 10, NBIN = 1000;       // 100 ms steps; the gate's histogram: 0.1 LU bins up from -70 LUFS
        static final double[] SH = new double[5], HP = new double[5];   // b0 b1 b2 a1 a2: the head's shelf, then the low cut
        static {
            double k = Math.tan(Math.PI * 1681.974450955533 / SR), q = 0.7071752369554196, vh = Math.pow(10, 3.999843853973347 / 20), vb = Math.pow(vh, 0.4996667741545416), a0 = 1 + k / q + k * k;
            SH[0] = (vh + vb * k / q + k * k) / a0; SH[1] = 2 * (k * k - vh) / a0; SH[2] = (vh - vb * k / q + k * k) / a0; SH[3] = 2 * (k * k - 1) / a0; SH[4] = (1 - k / q + k * k) / a0;
            k = Math.tan(Math.PI * 38.13547087602444 / SR); q = 0.5003270373238773; a0 = 1 + k / q + k * k;
            HP[0] = 1; HP[1] = -2; HP[2] = 1; HP[3] = 2 * (k * k - 1) / a0; HP[4] = (1 - k / q + k * k) / a0;
        }
        final double[] z = new double[8], ring = new double[30], bE = new double[NBIN];
        final long[] bN = new long[NBIN];
        double sum; int n; long subs;
        void reset() {
            Arrays.fill(z, 0); Arrays.fill(ring, 0); Arrays.fill(bE, 0); Arrays.fill(bN, 0);
            sum = 0; n = 0; subs = 0; shortT = whole = Double.NEGATIVE_INFINITY;
        }
        double biq(double[] c, int o, double x) {   // transposed direct form II
            double y = c[0] * x + z[o];
            z[o] = c[1] * x - c[3] * y + z[o + 1];
            z[o + 1] = c[2] * x - c[4] * y;
            if (Math.abs(z[o]) < 1e-25) z[o] = 0;
            if (Math.abs(z[o + 1]) < 1e-25) z[o + 1] = 0;
            return y;
        }
        static double lufs(double e) { return e > 0 ? -0.691 + 10 * Math.log10(e) : Double.NEGATIVE_INFINITY; }
        void add(double[] l, double[] r, int len, boolean mono) {
            for (int i = 0; i < len; i++) {
                double a = l[i], b = r[i];
                if (mono) a = b = 0.5 * (a + b);
                a = biq(HP, 2, biq(SH, 0, a)); b = biq(HP, 6, biq(SH, 4, b));
                sum += a * a + b * b;
                if (++n == SUB) { step(sum / SUB); sum = 0; n = 0; }
            }
        }
        void step(double e) {
            ring[(int) (subs++ % 30)] = e;
            if (subs < 4) return;
            double m = 0, s = 0;
            for (int k = 1; k <= 4; k++) m += ring[(int) ((subs - k) % 30)] / 4;
            int have = (int) Math.min(30, subs);
            for (int k = 1; k <= have; k++) s += ring[(int) ((subs - k) % 30)] / have;
            shortT = lufs(s);
            double lm = lufs(m);
            if (lm < -70) return;                          // the absolute gate
            int bin = Math.min(NBIN - 1, (int) ((lm + 70) * 10));
            bE[bin] += m; bN[bin]++;
            double te = 0; long tn = 0;
            for (int k = 0; k < NBIN; k++) { te += bE[k]; tn += bN[k]; }
            int from = Math.max(0, (int) ((lufs(te / tn) - 10 + 70) * 10));   // the relative gate: 10 LU under the mean
            te = 0; tn = 0;
            for (int k = from; k < NBIN; k++) { te += bE[k]; tn += bN[k]; }
            whole = lufs(te / tn);
        }
    }

    // ---- the track header: number and name, M and S; the amp / compressor / guitarist tags and the peak; the fader; the level
    static final int HEAD_W = 136;
    static final Color M_GREEN = new Color(80, 190, 120), M_AMBER = new Color(230, 180, 70), M_RED = new Color(255, 80, 80);
    Rectangle headBox(int tr, int i) {   // 0: mute, 1: solo
        return new Rectangle(tlX() - 38 + 16 * i, laneY(tr) + (slimLanes() ? 1 : 3), 14, slimLanes() ? Math.min(12, laneH - 3) : 12);
    }
    static String dbText(float v) { return v <= M_FLOOR / 4 ? "" : String.format(Locale.ROOT, "%+.1f", 20 * Math.log10(v)); }
    static int meterX(float v, int w) { return v <= M_FLOOR ? 0 : (int) Math.round(w * Math.min(1, (20 * Math.log10(v) + 48) / 54)); }   // -48 .. +6 dB
    void paintMeter(Graphics2D g, int i, int x, int y, int w, int h) {
        g.setColor(new Color(38, 38, 38)); g.fillRect(x, y, w, h);
        int v = meterX(mLvl[i], w), a = meterX((float) Math.pow(10, -6 / 20.0), w), o = meterX(1, w);
        g.setColor(M_GREEN); g.fillRect(x, y, Math.min(v, a), h);
        if (v > a) { g.setColor(M_AMBER); g.fillRect(x + a, y, Math.min(v, o) - a, h); }
        if (v > o) { g.setColor(M_RED); g.fillRect(x + o, y, v - o, h); }
        g.setColor(new Color(120, 120, 120)); g.fillRect(x + o, y, 1, h);
        int hx = meterX(mHold[i], w);
        if (hx > 0) { g.setColor(mHold[i] > 1 ? M_RED : Color.LIGHT_GRAY); g.fillRect(x + Math.min(w - 2, hx), y, 2, h); }
    }
    void paintHead(Graphics2D g, int tr) {
        int y = laneY(tr), W = tlX();
        boolean slim = slimLanes(), on = heard(tr);
        int fs = slim ? Math.max(8, Math.min(10, laneH - 5)) : 10, base = slim ? y + (laneH - 3 + fs) / 2 : y + 13;
        Color nc = mute[tr] && !soloed(tr) ? new Color(180, 60, 60) : on ? Color.LIGHT_GRAY : new Color(85, 85, 85);
        g.setColor(nc);
        g.setFont(new Font(Font.MONOSPACED, Font.BOLD, slim ? fs : 12));
        g.drawString(String.valueOf(tr + 1), 5, base);
        if (trackName[tr] != null) {
            g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, fs));
            int room = Math.max(1, (W - 42 - 23) / Math.max(1, g.getFontMetrics().charWidth('m')));
            g.drawString(trackName[tr].length() > room ? trackName[tr].substring(0, room - 1) + "…" : trackName[tr], 23, base);
        }
        g.setFont(new Font(Font.MONOSPACED, Font.BOLD, 9));
        for (int i = 0; i < 2; i++) {
            Rectangle b = headBox(tr, i);
            boolean lit = i == 0 ? mute[tr] : soloed(tr);
            g.setColor(lit ? (i == 0 ? new Color(180, 60, 60) : new Color(235, 200, 70)) : new Color(38, 38, 38));
            g.fillRect(b.x, b.y, b.width, b.height);
            g.setColor(lit ? Color.BLACK : new Color(130, 130, 130));
            if (b.height >= 10) g.drawString(i == 0 ? "M" : "S", b.x + 5, b.y + b.height / 2 + 4);
        }
        if (slim) paintMeter(g, tr, 5, y + laneH - 3, W - 47, 2);
        else {
            int ty = y + Math.min(25, trackH() - 15);
            if (trackAmp[tr] != null) { g.setColor(new Color(230, 150, 70)); g.drawString("AMP", 6, ty); }
            if (trackComp[tr] != null) { g.setColor(new Color(150, 200, 120)); g.drawString("CMP", 27, ty); }
            if (trackEq[tr] != null) { g.setColor(new Color(110, 170, 250)); g.drawString("EQ", 69, ty); }
            if (trackGuitar[tr] != null) { g.setColor(new Color(150, 210, 120)); g.drawString("GTR", 48, ty); }
            String db = dbText(mMax[tr]);
            g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 9));
            g.setColor(mMax[tr] > 1 ? M_RED : Color.GRAY);
            g.drawString(db, W - 8 - g.getFontMetrics().stringWidth(db), ty);
            Rectangle vr = tvolRect(tr);
            g.setColor(new Color(70, 70, 70));
            g.drawRect(vr.x, vr.y, vr.width, vr.height);
            g.setColor(on ? new Color(90, 200, 160) : mute[tr] ? new Color(120, 60, 60) : new Color(60, 90, 80));
            g.fillRect(vr.x + 1, vr.y + 1, (int) (trackVol[tr] / TVOL_MAX * (vr.width - 1)), vr.height - 1);
            paintMeter(g, tr, vr.x, y + trackH() - 6, vr.width + 1, 4);
        }
        g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
    }
    Rectangle masterBox() { return new Rectangle(5, rulerY(), 23, 10); }
    /** The mix's meter, left of the ruler: the level into the limiter, its highest peak, and the loudness that comes out. */
    void paintMixMeter(Graphics2D g) {
        int W = tlX(), y = rulerY();
        boolean wide = W > 100;
        g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 9));
        Rectangle mb = masterBox();
        g.setColor(master != null ? new Color(90, 200, 160) : new Color(48, 48, 48)); g.fillRect(mb.x, mb.y, mb.width, mb.height);
        g.setColor(master != null ? Color.BLACK : Color.LIGHT_GRAY); g.drawString("MIX", mb.x + 3, y + 8);
        if (wide && master != null) { g.setColor(mLim < 0.5 ? M_RED : mLim < 0.99 ? M_AMBER : Color.GRAY); g.drawString(String.format(Locale.ROOT, "lim %.1f", limDb(mLim)), 36, y + 8); }
        String db = dbText(mMax[M_MIX]);
        g.setColor(mMax[M_MIX] > 1 ? M_RED : Color.GRAY);
        g.drawString(db, W - 8 - g.getFontMetrics().stringWidth(db), y + 8);
        paintMeter(g, M_MIX, 6, y + 11, W - 13, 5);
        double s = loud.shortT, a = loud.whole;
        g.setColor(Color.GRAY);
        g.drawString(wide ? "LUFS " + lufsText(s) + " / " + lufsText(a) : lufsText(a), 6, y + 26);
        g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
    }
    static String lufsText(double v) { return v < -70 ? "-" : String.format(Locale.ROOT, "%.1f", v); }

    /** One block of jam mode's own engine (the audio thread): queued hits start at its clock, a held one sustains
     *  (its length grows ahead of the release ramp) until its key's release sets its end one release-time out, and
     *  finished ones go once their echo and room have rung out. False when nothing sounds. */
    boolean jamBlock(Engine je, ArrayList<Clip> live, HashSet<Clip> held, double[] l, double[] r) {
        for (JamHit hh; (hh = jamQ.poll()) != null; ) { hh.c().start = je.t; live.add(hh.c()); if (hh.hold()) held.add(hh.c()); }
        for (Clip rc; (rc = jamRelQ.poll()) != null; )
            if (held.remove(rc)) rc.dur = Math.min(rc.dur, Math.max(0.005, je.t - rc.start) + Math.max(0.01, rc.p[P_REL]));
        if (live.isEmpty()) return false;
        for (Clip hc : held) if (je.t - hc.start > hc.dur - Math.max(0.01, hc.p[P_REL]) - 0.1) hc.dur += 0.5;
        je.key = keyOff;
        je.renderBlock(live, null, null, null, l, r, BLOCK);
        final double jt = je.t;
        live.removeIf(jc -> !held.contains(jc) && jt > jc.end() + 1.2);
        je.voices.keySet().removeIf(jc -> !live.contains(jc));
        return true;
    }

    // =====================================================================
    // Realtime audio
    // =====================================================================
    void audioLoop() throws LineUnavailableException {
        AudioFormat fmt = new AudioFormat(SR, 16, 2, true, false);
        SourceDataLine line = AudioSystem.getSourceDataLine(fmt);
        line.open(fmt, BLOCK * 4 * 12);   // ~70 ms: rides out GC pauses and background analyses (was 23 ms, which dropped out)
        line.start();
        long startedAt = System.currentTimeMillis();
        byte[] buf = new byte[BLOCK * 4];
        Engine eng = new Engine();
        liveEng = eng;
        double[] bufL = new double[BLOCK], bufR = new double[BLOCK];
        double[] audL = new double[BLOCK], audR = new double[BLOCK];
        Engine audEng = null; long audSeen = 0; List<Clip> audList = List.of();   // audition: one note on its own engine
        Engine jamEng = new Engine();                        // jam mode's hits, on their own clock
        ArrayList<Clip> jamLive = new ArrayList<>();
        HashSet<Clip> jamHeld = new HashSet<>();
        double[] jamL = new double[BLOCK], jamR = new double[BLOCK];
        boolean wasCache = false;
        List<Clip> snap = new ArrayList<>();
        // Master fade: the output ramps over FADE_S around every start, pause and seek instead of cutting mid-cycle.
        // A pause keeps rendering until the ramp is down; a seek waits for the ramp to be down before it clears the
        // voices, then the restart ramps back up. Bench layers are endless, so this is their only attack / release.
        double gain = 0;
        final double gStep = 1.0 / (FADE_S * SR);

        while (true) {
            boolean bm = benchOn;   // bench: every layer sounds, time never wraps, signals set the modulation targets
            double sk = seekTo;
            boolean seekWait = sk >= 0 && gain > gStep;   // still audible: ramp down first, seek next block
            if (sk >= 0 && !seekWait) { seekTo = -1; eng.t = sk; eng.voices.clear(); transients.clear(); gain = 0; }
            snap.clear();
            Clip so = null;
            boolean pl;
            double end;
            if (bm) { benchLive(eng.t, snap); pl = benchPlaying; end = Double.MAX_VALUE; }
            else {
                synchronized (lock) { snap.addAll(clips); }
                so = solo; pl = playing;
                end = so != null ? so.end() + 1.0 : timelineEnd(snap) + (loopOn ? 0 : space == null ? 1.0 : Space.tail(space));
                if (so == null && loopOn && loopRegion() && eng.t < loopB) end = loopB;   // a region holds the playhead in it
            }
            final List<Clip> play = bm ? snap : livePerf.perform(snap, trackGuitar, bpm, editSeq);   // as the guitarists play it
            if (so != null && play != snap) so = livePerf.performed(so);
            eng.voices.keySet().removeIf(c -> !play.contains(c) || eng.t < c.start || eng.t >= c.end() + 0.01);
            eng.key = keyOff;
            eng.amps = bm ? null : trackAmp; jamEng.amps = trackAmp;
            eng.comps = bm ? null : trackComp; jamEng.comps = trackComp;
            eng.eqs = bm ? null : trackEq; jamEng.eqs = trackEq;
            eng.faders = bm ? null : trackFaders;
            eng.master = bm ? null : master; eng.masterAB = bm ? 0 : masterAB; jamEng.master = master;
            eng.space = bm ? null : space; jamEng.space = space;

            double gTarget = pl && !seekWait ? 1 : 0;
            boolean render = pl || gain > 0;   // a stopped transport keeps rendering only while the fade-out is audible
            double t0 = eng.t;
            float[] cb = !bm && so == null && cacheValid() ? cache : null;
            if (render && cb != null) {   // the rendered mix: read it at the playhead instead of synthesising
                int i0 = (int) Math.round(eng.t * SR);
                for (int k = 0; k < BLOCK; k++) {
                    int ix = (i0 + k) * 2;
                    bufL[k] = ix >= 0 && ix + 1 < cb.length ? cb[ix] : 0; bufR[k] = ix >= 0 && ix + 1 < cb.length ? cb[ix + 1] : 0;
                }
                eng.t += BLOCK / (double) SR;
                wasCache = true;
            } else if (render) {
                if (wasCache) { eng.voices.clear(); wasCache = false; }   // back to live: voices start afresh at the playhead
                eng.renderBlock(play, so, bm ? null : heardMute(), bm ? null : trackVol, bufL, bufR, BLOCK);
            }
            if (!bm) meterBlock(eng, render && cb != null, (int) Math.round(t0 * SR), render && pl, so != null, bufL, bufR);
            else { Arrays.fill(eng.trackPeak, 0); metersMoving = false; }   // the bench has its own level bars
            if (render && pl && !bm && so == null && metronome && bpm > 0) addClick(t0, bufL, bufR, BLOCK);
            Clip ac = audClip;
            if (ac != null && audGen != audSeen) { audSeen = audGen; audEng = new Engine(); audEng.amps = trackAmp; audEng.comps = trackComp; audEng.eqs = trackEq; audEng.master = master; audEng.space = space; audList = List.of(ac); }
            if (audEng != null) {
                audEng.key = keyOff;
                audEng.renderBlock(audList, null, null, null, audL, audR, BLOCK);
                if (audEng.t > ac.dur + (space == null ? 0.8 : Space.tail(space))) { audEng = null; if (audClip == ac) audClip = null; }   // its echo and room have rung out
            }
            boolean jamming = jamBlock(jamEng, jamLive, jamHeld, jamL, jamR);
            boolean sounding = false;
            for (int i = 0; i < BLOCK; i++) {
                gain = gTarget > gain ? Math.min(1, gain + gStep) : Math.max(0, gain - gStep);
                double l = render ? bufL[i] * gain : 0, r = render ? bufR[i] * gain : 0;
                if (audEng != null) { l += audL[i]; r += audR[i]; }   // the audition sounds whether or not the transport runs
                if (jamming) { l += jamL[i]; r += jamR[i]; }
                if (monoOut) { double m = (l + r) * 0.5; l = m; r = m; }   // the game's positional sources are mono
                if (l != 0 || r != 0) sounding = true;
                scopeL[scopePos] = (float) l; scopeR[scopePos] = (float) r;
                scopePos = (scopePos + 1) % scopeL.length;
                // clamp: the limiter keeps this under 0.85, but an unclamped cast would wrap past full scale
                int sl = (int) Math.max(-32768, Math.min(32767, l * 32767)), sr = (int) Math.max(-32768, Math.min(32767, r * 32767));
                buf[i * 4] = (byte) sl; buf[i * 4 + 1] = (byte) (sl >> 8);
                buf[i * 4 + 2] = (byte) sr; buf[i * 4 + 3] = (byte) (sr >> 8);
            }
            if (pl && eng.t >= end) {   // the end is now checked per block (5.8 ms), not per sample
                if (so == null && loopOn) {
                    eng.t = loopRegion() && end == loopB ? loopA : 0; eng.voices.clear();
                    passSeq++;
                    boolean joined;
                    synchronized (lock) { joined = !pending.isEmpty() && commitPass(); }   // a recorded pass joins the loop
                    if (joined) markEdit();
                }
                else { playing = false; solo = null; }
            }
            playPos = eng.t;
            if (eng.inPeak > 1 && (bm || master == null)) clipAt = System.currentTimeMillis();
            eng.inPeak = 0;
            if (pl && line.available() >= line.getBufferSize() && System.currentTimeMillis() - startedAt > 500) xrunAt = System.currentTimeMillis();   // the buffer ran dry: a dropout
            if (jamOn) {   // jamming: keep the output queue short, so a key is heard soon after it is pressed
                int keep = Math.max(BLOCK * 4 * 2, (int) (jamLatMs / 1000.0 * SR) * 4);
                while (line.getBufferSize() - line.available() > keep) {
                    try { Thread.sleep(1); } catch (InterruptedException ie) { return; }
                }
            }
            line.write(buf, 0, buf.length);
            heardPos = eng.t - (line.getBufferSize() - line.available()) / 4.0 / SR;   // what is leaving the speakers now
            heardAt = System.currentTimeMillis();
            if (sounding) soundAt = heardAt;
        }
    }

    // =====================================================================
    // Offline export (also the CLI --render path)
    // =====================================================================
    /** E: render the mix to a file. The options are remembered, so once the
     *  folder points at the mod's sounds directory and ogg+mono are ticked,
     *  export is name → OK → the file is in place. */
    void exportWav() {
        String def = lastStampName != null ? lastStampName.replaceFirst("\\.sfx$", "") : "sfx-" + System.currentTimeMillis();
        JTextField nameF = new JTextField(def, 26);
        JTextField dirF = new JTextField(DIR.resolve(exportDir).toString(), 26);
        JButton browse = new JButton("…");
        browse.addActionListener(ev -> {
            JFileChooser fc = new JFileChooser(dirF.getText());
            fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) dirF.setText(fc.getSelectedFile().getPath());
        });
        JCheckBox ogg = new JCheckBox("ogg (vorbis) — what Minecraft loads", expOgg && haveFfmpeg());
        ogg.setEnabled(haveFfmpeg());
        JCheckBox mono = new JCheckBox("mono — required for positional (in-world) sounds", expMono);
        JCheckBox norm = new JCheckBox("normalize peak to -1 dBFS", expNorm);
        JCheckBox trim = new JCheckBox("trim the silent tail", expTrim);
        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints gc = new GridBagConstraints();
        gc.anchor = GridBagConstraints.WEST; gc.insets = new Insets(2, 4, 2, 4);
        gc.gridy = 0; gc.gridx = 0; form.add(new JLabel("name"), gc);
        gc.gridx = 1; gc.gridwidth = 2; form.add(nameF, gc);
        gc.gridy = 1; gc.gridx = 0; gc.gridwidth = 1; form.add(new JLabel("folder"), gc);
        gc.gridx = 1; form.add(dirF, gc);
        gc.gridx = 2; form.add(browse, gc);
        gc.gridx = 1; gc.gridwidth = 2;
        gc.gridy = 2; form.add(ogg, gc);
        gc.gridy = 3; form.add(mono, gc);
        gc.gridy = 4; form.add(norm, gc);
        gc.gridy = 5; form.add(trim, gc);
        if (JOptionPane.showConfirmDialog(this, form, "Export mix", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        String name = nameF.getText().trim();
        if (name.isEmpty()) name = def;
        name = name.replaceFirst("(?i)\\.(wav|ogg)$", "");
        expOgg = ogg.isSelected(); expMono = mono.isSelected(); expNorm = norm.isSelected(); expTrim = trim.isSelected();
        exportDir = dirF.getText().trim().isEmpty() ? "renders" : dirF.getText().trim();
        saveCfg();
        Path outFile = DIR.resolve(exportDir).resolve(name + (expOgg ? ".ogg" : ".wav"));
        if (Files.exists(outFile) && JOptionPane.showConfirmDialog(this, outFile.getFileName() + " exists — overwrite?",
                "Export", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        List<Clip> snap;
        synchronized (lock) { snap = performed(new ArrayList<>(clips)); }
        double[] tv = trackVol.clone();
        boolean[] mu = mute.clone();
        Chain ch = chain();
        boolean fOgg = expOgg, fMono = expMono, fNorm = expNorm, fTrim = expTrim;
        new Thread(() -> {
            try {
                Files.createDirectories(outFile.getParent());
                double peak = renderFile(snap, tv, mu, ch, outFile, fOgg, fMono, fNorm, fTrim, keyOff);
                toast(String.format(Locale.ROOT, "exported %s (peak %.2f) → %s%s", outFile.getFileName(), peak, outFile.getParent(), soloMask != 0 ? "  · the whole song: solo is only for listening" : ""));
            } catch (Exception e) { toast("export failed: " + e); }
        }, "export").start();
    }

    /** Renders what you hear: track volumes and mutes are honored. */
    static double renderWav(List<Clip> cs, double[] tvol, boolean[] mute, Path outFile) throws Exception {
        return renderFile(cs, tvol, mute, outFile, false, false, false, false, 0);
    }

    /** Full export: stereo or mono mixdown, optional peak normalize to -1 dBFS,
     *  optional trim of the silent tail (below -60 dBFS, keeping 50 ms), and
     *  .ogg via ffmpeg/libvorbis. Returns the peak as written. */
    static double renderFile(List<Clip> cs, double[] tvol, boolean[] mute, Path outFile,
                             boolean ogg, boolean mono, boolean normalize, boolean trim, double key) throws Exception {
        return renderFile(cs, tvol, mute, Chain.NONE, outFile, ogg, mono, normalize, trim, key);
    }
    /** The same, with the tracks' amps (null: none). */
    static double renderFile(List<Clip> cs, double[] tvol, boolean[] mute, double[][] amps, Path outFile,
                             boolean ogg, boolean mono, boolean normalize, boolean trim, double key) throws Exception {
        return renderFile(cs, tvol, mute, amps, null, outFile, ogg, mono, normalize, trim, key);
    }
    static double renderFile(List<Clip> cs, double[] tvol, boolean[] mute, double[][] amps, double[][] comps, Path outFile,
                             boolean ogg, boolean mono, boolean normalize, boolean trim, double key) throws Exception {
        return renderFile(cs, tvol, mute, new Chain(amps, comps, null, null, null, null), outFile, ogg, mono, normalize, trim, key);
    }
    /** The same, with all a project's mix goes through. */
    static double renderFile(List<Clip> cs, double[] tvol, boolean[] mute, Chain chain, Path outFile,
                             boolean ogg, boolean mono, boolean normalize, boolean trim, double key) throws Exception {
        double end = timelineEnd(cs) + Space.tail(chain.space());   // room for release + echo tail
        if (outFile.toAbsolutePath().getParent() != null) Files.createDirectories(outFile.toAbsolutePath().getParent());
        int total = (int) (end * SR);
        double[] mix = new double[total * 2];
        Engine e = new Engine();
        e.key = key;
        chain.into(e);
        int late = e.latency();   // the limiter's look-ahead, taken off: the file lies where the song does
        for (Clip c : cs) if (c.type == PARTIALS && c.file != null) partials(c, true);
        double[] bl = new double[BLOCK], br = new double[BLOCK];
        double peak = 0;
        int last = 0;
        for (int i = 0; i < total + late; i += BLOCK) {   // blocks: the clips render in parallel, bit-identical to sample by sample
            if ((i & 1023) == 0) e.voices.keySet().removeIf(c -> e.t < c.start || e.t >= c.end() + 0.01);
            int n = Math.min(BLOCK, total + late - i);
            e.renderBlock(cs, null, mute, tvol, bl, br, n);
            for (int k = 0; k < n; k++) {
                int o = i + k - late;
                if (o < 0) continue;
                double a = Math.max(Math.abs(bl[k]), Math.abs(br[k]));
                peak = Math.max(peak, a);
                if (a > 0.001) last = o;
                mix[o * 2] = bl[k]; mix[o * 2 + 1] = br[k];
            }
        }
        if (trim) total = Math.min(total, last + SR / 20);
        double gain = normalize && peak > 1e-6 ? 0.891 / peak : 1;
        int ch = mono ? 1 : 2;
        byte[] data = new byte[total * 2 * ch];
        for (int i = 0; i < total; i++) {
            if (mono) {
                int s = (int) Math.max(-32768, Math.min(32767, (mix[i * 2] + mix[i * 2 + 1]) * 0.5 * gain * 32767));
                data[i * 2] = (byte) s; data[i * 2 + 1] = (byte) (s >> 8);
            } else {
                int sl = (int) Math.max(-32768, Math.min(32767, mix[i * 2] * gain * 32767));
                int sr = (int) Math.max(-32768, Math.min(32767, mix[i * 2 + 1] * gain * 32767));
                data[i * 4] = (byte) sl; data[i * 4 + 1] = (byte) (sl >> 8);
                data[i * 4 + 2] = (byte) sr; data[i * 4 + 3] = (byte) (sr >> 8);
            }
        }
        AudioFormat fmt = new AudioFormat(SR, 16, ch, true, false);
        Path wav = ogg ? Files.createTempFile("sfxlab-", ".wav") : outFile;
        AudioSystem.write(new AudioInputStream(new ByteArrayInputStream(data), fmt, total),
                AudioFileFormat.Type.WAVE, wav.toFile());
        if (ogg) {
            try { run("ffmpeg", "-v", "error", "-y", "-i", wav.toString(), "-c:a", "libvorbis", "-q:a", "6", outFile.toString()); }
            finally { Files.deleteIfExists(wav); }
        }
        return peak * gain;
    }

    // =====================================================================
    // UI
    // =====================================================================
    int tlX() { return inRoll() ? 56 : HEAD_W; }                  // the track headers' width; in the roll, its keyboard's
    int paletteY() { return 40; }
    int rulerY() { return 74; }
    int rulerH() { return 30; }                                   // tick row + marker row
    int videoY() { return rulerY() + rulerH(); }
    int videoH() { return video != null ? VIDEO_H : 0; }
    int tracksY() { return videoY() + videoH(); }
    static final int LANE_MIN = 14, LANE_FULL = 44, LANE_MAX = 88;
    int laneH = LANE_FULL;                // a lane's height: alt+wheel (or ctrl+shift+wheel) over the lanes, ` fits them all; lab.cfg lane_h
    int trackH() { return laneH; }
    boolean slimLanes() { return laneH < 34; }   // too short for the number, the name and the volume bar: one line, no bar
    int panelY() { return tracksY() + tracksH() + 10; }
    // ---- the lanes: nTracks tracks, visTracks() of them shown from trackScroll (wheel over the numbers, PgUp / PgDn)
    int trackScroll = 0;
    /** The room the lanes have: six full lanes in the default window, more in a taller one. */
    int lanesRoom() { return paramFoldOn() ? Math.max(LANE_FULL, getHeight() - tracksY() - 34) : 8 * LANE_FULL + Math.max(0, getHeight() - 918); }   // eight lanes: the old legend's room went to two more
    /** ` in the timeline (2026-12-20): the parameter panel folds away and the lanes take its room, as a tall piano roll
     *  does; only the panel's title line stays, at the foot of the window. lab.cfg param_fold. */
    boolean paramFold;
    boolean paramFoldOn() { return paramFold && !benchOn && rollTrack < 0 && !stepsOn && !jamOn; }
    void toggleParamFold() {
        paramFold = !paramFold;
        clampTrackScroll(); saveCfg();
        toast(paramFold ? "parameter panel folded: " + (visTracks() >= nTracks ? "all " + nTracks : visTracks() + " of " + nTracks) + " tracks shown · ` brings it back" : "parameter panel back · ` folds it");
        repaint();
    }
    /** As many lanes as fit that room at the lane height, up to all of them. */
    int visTracks() { return visAt(trackScroll); }
    /** The tracks shown when scrolled to s: an open curve strip takes the room of whole tracks (stripRows of them). */
    int visAt(int s) { return Math.max(1, openStrip < 0 ? Math.min(nTracks, lanesRoom() / trackH()) : Math.min(nTracks - s, lanesRoom() / trackH() - stripRoom(s))); }
    void setLaneH(int h) {
        h = Math.max(LANE_MIN, Math.min(LANE_MAX, h));
        if (h == laneH) return;
        laneH = h; clampTrackScroll(); saveCfg();
        toast("lanes " + laneH + " px · " + (visTracks() >= nTracks ? "all " + nTracks + " tracks shown" : visTracks() + " of " + nTracks + " tracks shown") + " · shift+` fits them all / full height");
    }
    /** ` in the timeline: the tallest lanes that show every track, or back to full height. */
    void toggleFitLanes() {
        int fit = Math.max(LANE_MIN, Math.min(LANE_FULL, lanesRoom() / nTracks));
        setLaneH(laneH != fit ? fit : LANE_FULL);
    }
    int tracksH() {   // a tall roll runs down to the panel's title line
        boolean lanesView = !benchOn && rollTrack < 0 && !stepsOn;   // the roll, the step grid and the bench keep the full-height area
        int th = lanesView ? (visTracks() + stripRoom(trackScroll)) * trackH() : Math.max(1, Math.min(nTracks, lanesRoom() / LANE_FULL)) * LANE_FULL;
        return rollTallOn() || (lanesView && paramFoldOn()) ? Math.max(th, getHeight() - tracksY() - 34) : th;
    }
    int laneY(int tr) { return tracksY() + (tr - trackScroll + (openStrip >= trackScroll && tr > openStrip ? stripRoom(trackScroll) : 0)) * trackH(); }
    int trackAt(int y) {
        int d = Math.floorDiv(y - tracksY(), trackH()), o = openStrip - trackScroll;
        return trackScroll + (openStrip >= 0 && o >= 0 && d > o ? Math.max(o, d - stripRoom(trackScroll)) : d);
    }
    boolean laneShown(int tr) { return tr >= trackScroll && tr < trackScroll + visTracks(); }
    void clampTrackScroll() {
        int max = nTracks - visAt(0);
        if (openStrip >= 0) { max = 0; while (max < nTracks - 1 && (max + visAt(max) < nTracks || openStrip >= max && stripRoom(max) < Math.min(stripTracks, lanesRoom() / trackH() - 1))) max++; }
        trackScroll = Math.max(0, Math.min(max, trackScroll));
    }
    void scrollTracks(int d) { trackScroll += d; clampTrackScroll(); }
    /** Scrolls the lanes just enough to show a track. */
    void showTrack(int tr) {
        if (tr < trackScroll) trackScroll = tr;
        else while (!laneShown(tr) && trackScroll < nTracks - 1) trackScroll++;
        clampTrackScroll();
    }
    int xOf(double t) { return tlX() + (int) Math.round((t - scroll) * pps); }
    double tOf(int x) { return Math.max(0, tOfRaw(x)); }
    double tOfRaw(int x) { return scroll + (x - tlX()) / pps; }   // may be negative: clips can hang off the left

    Rectangle palRect(int i) { return new Rectangle(12 + i * 66, paletteY(), 63, 24); }   // eleven presets clear of the action buttons
    static final String[] ACTIONS = {"file ▾", "export", "save"};
    Rectangle actRect(int i) { return new Rectangle(getWidth() - (actions().length - i) * 74 - 12, paletteY(), 68, 24); }
    static final int SLIDER_ROWS = 16;   // three columns of 16, and a short fourth for the types with more than 48 params
    Rectangle sliderRect(int i) {
        int col = i / SLIDER_ROWS, row = i % SLIDER_ROWS;
        return new Rectangle(14 + col * 310 + 92, panelY() + 30 + row * 22, 150, 13);
    }
    /** The param with no slider: an osc clip's `phase`, dragged in the shapes panel's oscillator picture (the panel is full). -1: none. */
    static int sliderless(Clip c) { return c.type == OSC ? NCOMMON + OS_PHASE : -1; }
    static int sliderCount(Clip c) { return c.p.length - (sliderless(c) >= 0 ? 1 : 0); }
    /** Param i's slider for clip c: the ones after a sliderless param move up a place, and it has a rectangle nothing can hit. */
    Rectangle paramRect(Clip c, int i) {
        int no = sliderless(c);
        return no < 0 || i < no ? sliderRect(i) : i > no ? sliderRect(i - 1) : new Rectangle(-9999, -9999, 0, 0);
    }
    Rectangle clipRect(Clip c) {
        int x = xOf(c.start), x2 = xOf(c.end());
        int pad = slimLanes() ? 1 : 3;
        return new Rectangle(x, laneY(c.track) + pad, Math.max(pps < 20 ? 2 : 6, x2 - x), trackH() - 2 * pad - (stripOn(c.track) ? stripH() : 0));
    }
    static final Color[] TYPE_COLORS = {
        new Color(90, 255, 190), new Color(255, 215, 120), new Color(150, 170, 255),
        new Color(255, 140, 200), new Color(255, 170, 90), new Color(170, 225, 225),
        new Color(215, 175, 255), new Color(245, 235, 215), new Color(235, 255, 110),
        new Color(120, 220, 255)
    };

    SfxLab() {
        setPreferredSize(new Dimension(1200, 918));   // 16 slider rows + 6 legend lines
        setBackground(Color.BLACK);
        setFocusable(true);
        ToolTipManager.sharedInstance().registerComponent(this);
        loadCfg();
        refreshKits();
        try {
            if (Files.exists(PROJECT_FILE)) {
                boolean[] lp = new boolean[1];
                List<Clip> cs = parseProject(Files.readAllLines(PROJECT_FILE), lp, trackVol, mute, insts);
                synchronized (lock) { clips.addAll(cs); }
                curInst = insts.isEmpty() ? null : insts.keySet().iterator().next();
                loopOn = lp[0];
                loadExtras(PROJECT_FILE);
            } else demoProject();
        } catch (Exception e) {
            System.err.println("project load failed: " + e);
            toast("project load failed — starting empty");
        }
        try {
            migrateFamilies();
            if (family != null && Files.exists(familyFile(family))) loadFamily(family);   // the family file is the working state
            else {
                family = null;
                if (Files.exists(BENCH_FILE)) {
                    Family fm = parseFamily(Files.readAllLines(BENCH_FILE));
                    installBench(fm.palette()); setSpells(fm.spells());
                    if (benchOn && fm.palette().root > 0) rootHz = fm.palette().root;
                }
            }
        } catch (Exception e) {
            System.err.println("bench load failed: " + e);
            toast("bench load failed — starting with an empty bench");
        }

        addKeyListener(new KeyAdapter() {
            @Override public void keyPressed(KeyEvent e) { handleKey(e); }
            @Override public void keyReleased(KeyEvent e) { handleKeyRelease(e); }
        });
        addFocusListener(new FocusAdapter() { @Override public void focusLost(FocusEvent e) { releaseAllKeys(); } });   // no stuck notes behind a dialog
        buildMouse();
        if (!GraphicsEnvironment.isHeadless())   // any key, click, drag, wheel or focus change, in any of the lab's windows and panels
            Toolkit.getDefaultToolkit().addAWTEventListener(e -> wake(1000), AWTEvent.KEY_EVENT_MASK | AWTEvent.MOUSE_EVENT_MASK
                    | AWTEvent.MOUSE_MOTION_EVENT_MASK | AWTEvent.MOUSE_WHEEL_EVENT_MASK | AWTEvent.FOCUS_EVENT_MASK | AWTEvent.WINDOW_EVENT_MASK);

        new javax.swing.Timer(33, ev -> {
            if (dirty && System.currentTimeMillis() - lastEditAt > 1200 && !Boolean.getBoolean("sfxlab.noautosave")) { saveProject(true); wake(100); }   // -Dsfxlab.noautosave=true: headless tests must not touch project.sfx
            if (benchDirty && System.currentTimeMillis() - lastEditAt > 1200 && !Boolean.getBoolean("sfxlab.noautosave")) { saveBench(true); wake(100); }
            if (!recOn) flushPending();
            if (instBrowser != null && instBrowser.isShowing()) instBrowser.refreshIfChanged();
            boxAutoScroll();
            // Repaint only while something is moving. Nothing here calls repaint() after a change (the frame timer
            // always did it), so rather than track every change: any input wakes the window for a second, lively()
            // names what moves on its own, and an idle window still repaints at 2 Hz.
            if (!lively() && ++idleTicks < IDLE_TICKS) return;
            idleTicks = 0;
            repaint();
            if (shapes != null && shapes.isShowing()) shapes.repaint();
            if (monitor != null && monitor.isVisible()) monitor.repaint();
        }).start();
    }

    /** All keys, shared by the main panel and the monitor window. */
    void handleKey(KeyEvent e) {
        int kc = e.getKeyCode();
        if (searchOn) { searchKey(e); return; }
        if (keySheetOn) { keySheetKey(e); return; }
        if (kc == KeyEvent.VK_F1) { toggleKeySheet(); return; }
        if (e.isControlDown() && kc == KeyEvent.VK_K) { showSearch(); return; }
        if (!benchOn && e.isControlDown() && kc == KeyEvent.VK_J) { toggleJam(); return; }
        if (!benchOn && e.isControlDown() && kc == KeyEvent.VK_G) { toggleSteps(); return; }
        if (jamOn && !benchOn && jamKey(e)) return;   // jam mode owns the letters; ctrl shortcuts fall through
        if (kc >= KeyEvent.VK_1 && kc <= KeyEvent.VK_9 && !e.isControlDown() && !e.isAltDown()) {
            if (benchOn) addFromPalette(kc - KeyEvent.VK_1); else hotKey(kc - KeyEvent.VK_1, e.isShiftDown());
            return;
        }
        if (kc == KeyEvent.VK_0 && benchOn) { addFromPalette(9); return; }
        if (kc == KeyEvent.VK_H) { if (e.isShiftDown()) sendSelToBench(); else toggleBench(); return; }
        if (kc == KeyEvent.VK_J) { toggleBenchPanel(); return; }
        if (kc == KeyEvent.VK_U) { showMachine(); return; }
        if (kc == KeyEvent.VK_Y && e.isShiftDown() && !e.isControlDown()) { toggleStrip(selTrack); return; }
        if (kc == KeyEvent.VK_Y && !e.isControlDown()) { toggleShapes(); return; }
        if (kc == KeyEvent.VK_M && e.isShiftDown()) { monoOut = !monoOut; saveCfg(); toast(monoOut ? "mono: the mix as the game plays it (one positional source)" : "stereo"); repaint(); return; }
        if (benchOn) {   // the bench's own bindings; everything timeline-only is inert here
            switch (kc) {
                case KeyEvent.VK_SPACE -> toggleBenchPlay();
                case KeyEvent.VK_ENTER -> stopBench();
                case KeyEvent.VK_P -> previewSel();
                case KeyEvent.VK_S -> { if (e.isShiftDown()) saveFamilyAs(); else saveFamily(); }
                case KeyEvent.VK_O -> { if (e.isShiftDown()) revertFamily(); else openBench(); }
                case KeyEvent.VK_N -> clearBench();
                case KeyEvent.VK_DELETE, KeyEvent.VK_BACK_SPACE -> deleteSel();
                case KeyEvent.VK_D -> dupSel();
                case KeyEvent.VK_UP -> selectLayer(-1);
                case KeyEvent.VK_DOWN -> selectLayer(1);
                case KeyEvent.VK_COMMA -> { if (e.isShiftDown()) setKey(keyOff - 1); }
                case KeyEvent.VK_PERIOD -> { if (e.isShiftDown()) setKey(keyOff + 1); }
                case KeyEvent.VK_SLASH -> { if (e.isShiftDown()) setKey(0); }
                case KeyEvent.VK_T -> cycleKeyed();
                case KeyEvent.VK_F -> showForge();
                case KeyEvent.VK_A -> toggleBrowser();
                case KeyEvent.VK_R -> { if (e.isControlDown()) rootDialog(); else if (e.isShiftDown()) tuneDialog(); else tuneSel(0); }
                case KeyEvent.VK_W -> importSample();
                case KeyEvent.VK_C -> { if (!e.isControlDown()) toggleChoir(); }
                case KeyEvent.VK_Z -> { if (e.isControlDown()) { if (e.isShiftDown()) doRedo(); else doUndo(); } }
                case KeyEvent.VK_Y -> { if (e.isControlDown()) doRedo(); }
                case KeyEvent.VK_L, KeyEvent.VK_X, KeyEvent.VK_K, KeyEvent.VK_V, KeyEvent.VK_M, KeyEvent.VK_I, KeyEvent.VK_B, KeyEvent.VK_Q,
                     KeyEvent.VK_E, KeyEvent.VK_G, KeyEvent.VK_OPEN_BRACKET, KeyEvent.VK_CLOSE_BRACKET -> toast("timeline only — H switches back");
            }
            return;
        }
        switch (kc) {
            case KeyEvent.VK_SPACE -> { if (e.isShiftDown()) renderThenPlay(); else togglePlay(); }
            case KeyEvent.VK_ENTER -> { playing = false; solo = null; seekTo = 0; }
            case KeyEvent.VK_L -> {
                if (e.isControlDown()) { loopA = loopB = 0; markQuietEdit(); toast("loop region cleared — L loops the whole timeline"); }
                else { loopOn = !loopOn; toast(loopOn ? (loopRegion() ? "looping the region" : "looping the whole timeline (shift-drag the ruler for a region)") : "loop off"); }
            }
            case KeyEvent.VK_P -> { if (e.isControlDown()) toggleRoll(); else previewSel(); }
            case KeyEvent.VK_E -> exportWav();
            case KeyEvent.VK_S -> stampProject();
            case KeyEvent.VK_O -> openProject();
            case KeyEvent.VK_N -> clearWorkspace();
            case KeyEvent.VK_DELETE, KeyEvent.VK_BACK_SPACE -> deleteGroup();
            case KeyEvent.VK_D -> { if (e.isControlDown() && e.isShiftDown()) repeatRegion(); else repeatSel(); }
            case KeyEvent.VK_X -> { if (e.isControlDown() && e.isShiftDown()) copyRegion(true); else if (e.isControlDown()) copySel(true); else splitSel(); }
            case KeyEvent.VK_PAGE_UP -> scrollTracks(-visTracks() / 2 - 1);
            case KeyEvent.VK_PAGE_DOWN -> scrollTracks(visTracks() / 2 + 1);
            case KeyEvent.VK_ESCAPE -> {
                if (sel == null && inRoll()) toggleRoll();
                else if (sel == null && inSteps()) toggleSteps();
                else { clearSelection(); toast("selection cleared" + (inRoll() ? " — ESC again leaves the roll" : "")); }
            }
            case KeyEvent.VK_LEFT -> nudge(-nudgeStep(e.isShiftDown()));
            case KeyEvent.VK_RIGHT -> nudge(nudgeStep(e.isShiftDown()));
            case KeyEvent.VK_UP -> { if (inRoll() && folded() && !e.isShiftDown()) rollStepSel(1); else if (e.isControlDown() || inRoll()) transposeSel(e.isShiftDown() ? 12 : 1); else moveTrack(-1); }
            case KeyEvent.VK_DOWN -> { if (inRoll() && folded() && !e.isShiftDown()) rollStepSel(-1); else if (e.isControlDown() || inRoll()) transposeSel(e.isShiftDown() ? -12 : -1); else moveTrack(1); }
            case KeyEvent.VK_BACK_QUOTE -> { if (inRoll()) setRollTall(!rollTall); else if (inSteps() || benchOn || jamOn) { if (!inSteps()) toggleFitLanes(); } else if (e.isShiftDown()) toggleFitLanes(); else toggleParamFold(); }
            case KeyEvent.VK_COMMA -> { if (e.isShiftDown()) setKey(keyOff - 1); }
            case KeyEvent.VK_PERIOD -> { if (e.isShiftDown()) setKey(keyOff + 1); }
            case KeyEvent.VK_BACK_SLASH -> soloSelected(e.isShiftDown());
            case KeyEvent.VK_SLASH -> { if (e.isShiftDown()) setKey(0); }
            case KeyEvent.VK_T -> { if (e.isControlDown()) tempoDialog(); else cycleKeyed(); }
            case KeyEvent.VK_F -> showForge();
            case KeyEvent.VK_A -> { if (e.isControlDown() && e.isShiftDown()) selectRegion(); else if (e.isControlDown()) selectAll(); else toggleBrowser(); }
            case KeyEvent.VK_R -> { if (e.isControlDown()) rootDialog(); else if (e.isShiftDown()) tuneDialog(); else tuneSel(0); }
            case KeyEvent.VK_I -> {
                if (e.isControlDown()) showInstrumentMenu(this, 14, panelY() + 20);
                else if (e.isShiftDown()) toggleEditTarget();
            }
            case KeyEvent.VK_G -> cycleGrid(e.isShiftDown());
            case KeyEvent.VK_B -> { if (!e.isControlDown()) toggleLegato(e.isShiftDown()); }
            case KeyEvent.VK_Q -> { if (e.isControlDown()) quantizeSel(); else toggleInstBrowser(); }
            case KeyEvent.VK_W -> importSample();
            case KeyEvent.VK_C -> { if (e.isControlDown() && e.isShiftDown()) copyRegion(false); else if (e.isControlDown()) copySel(false); else toggleChoir(); }
            case KeyEvent.VK_Z -> { if (e.isControlDown()) { if (e.isShiftDown()) doRedo(); else doUndo(); } else zoomFit(e.isShiftDown()); }
            case KeyEvent.VK_Y -> { if (e.isControlDown()) doRedo(); }
            case KeyEvent.VK_EQUALS -> zoom(1.25, getWidth() / 2);
            case KeyEvent.VK_MINUS -> zoom(0.8, getWidth() / 2);
            case KeyEvent.VK_V -> { if (e.isControlDown() && e.isShiftDown()) insertPaste(playPos); else if (e.isControlDown()) paste(playPos); else attachVideoDialog(); }
            case KeyEvent.VK_M -> {
                if (e.isControlDown()) {
                    if (!hasTempo()) toast("the metronome needs a tempo — ctrl+T");
                    else { metronome = !metronome; toast(metronome ? "metronome on (never in an export)" : "metronome off"); }
                } else toggleMonitor();
            }
            case KeyEvent.VK_K -> { if (e.isShiftDown()) removeMarker(nearestMarker(playPos, 0.5)); else addMarker(); }
            case KeyEvent.VK_OPEN_BRACKET -> stepFrame(-1);
            case KeyEvent.VK_CLOSE_BRACKET -> stepFrame(1);
        }
    }

    void buildMouse() {
        MouseAdapter mouse = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                requestFocusInWindow();
                if (searchOn) { searchPress(e.getX(), e.getY()); return; }
                if (keySheetOn) { keySheetOn = false; repaint(); return; }
                int mx = e.getX(), my = e.getY();
                if (jamOn && !benchOn && jamBarClick(e, mx, my)) return;
                if (inRoll() && !jamOn && rollBarClick(mx, my)) return;
                if (!inRoll() && !(jamOn && !benchOn)) {
                    if (!benchOn) { if (topBarPress(e, mx, my)) return; }
                    else for (int i = 0; i < PALETTE.length; i++)
                        if (palRect(i).contains(mx, my)) { addFromPalette(i); return; }
                }
                for (int i = 0; i < actions().length && !(jamOn && !benchOn); i++)
                    if (actRect(i).contains(mx, my)) {
                        if (benchOn) switch (i) {
                            case 0 -> openBench();
                            case 1 -> saveFamilyAs();
                            case 2 -> newSpell();
                            case 3 -> toggleBenchPanel();
                            case 4 -> toggleBrowser();
                            case 5 -> toggleBench();
                        } else switch (i) {
                            case 0 -> showFileMenu();
                            case 1 -> exportWav();
                            case 2 -> stampProject();
                        }
                        return;
                    }
                if (my >= panelY()) {
                    List<Clip> dv = drumView();
                    if (dv != null) { drumPress(e, mx, my, dv); return; }
                    if (editTgtRect != null && editTgtRect.contains(mx, my) && instOf(sel) != null) { toggleEditTarget(); return; }
                    if (ampPress(e, mx, my)) return;
                    if (sel != null)
                        for (int i = 0; i < sel.p.length; i++) {
                            Rectangle r = paramRect(sel, i);
                            if (new Rectangle(r.x - 4, r.y - 5, r.width + 8, r.height + 10).contains(mx, my)) {
                                if (SwingUtilities.isRightMouseButton(e) && benchOn) { sliderMenu(i, mx, my); return; }
                                if (SwingUtilities.isRightMouseButton(e)) { timelineSliderMenu(i, mx, my); return; }
                                if (e.getClickCount() >= 2) {
                                    typeParam(i);
                                    return;
                                }
                                grabUndo();
                                dragMode = DR_SLIDER; dragParam = i; setParam(mx);
                                return;
                            }
                        }
                    return;
                }
                if (benchOn) { if (my >= rulerY()) benchClick(e); return; }
                if (!benchOn && mx < tlX() - 4 && my >= rulerY() && my < videoY()) { if (masterBox().contains(mx, my) || SwingUtilities.isRightMouseButton(e)) masterDialog(); else { meterReset = true; wake(200); } return; }
                if (my >= rulerY() && my < videoY()) {
                    if (SwingUtilities.isRightMouseButton(e)) {
                        Marker nm = nearestMarker(tOf(mx), 6 / pps);
                        if (nm != null) removeMarker(nm); else regionMenu(mx, my);
                        return;
                    }
                    if (e.isShiftDown()) { dragMode = DR_LOOP; loopAnchor = loopSnap(tOf(mx)); return; }
                    if (e.getClickCount() == 2 && hasTempo()) {   // loop the bar under the click
                        double b0 = Math.floor(tOf(mx) / barS()) * barS();
                        setLoopRegion(b0, b0 + barS());
                        return;
                    }
                    dragMode = DR_SEEK; seekTo = tOf(mx); return;
                }
                if (video != null && my >= videoY() && my < tracksY()) {
                    if (e.isControlDown()) { pendingSnap = snapshot(); dragMode = DR_VIDEO; grabOff = tOfRaw(mx) - video.start; }
                    else { dragMode = DR_SEEK; seekTo = tOf(mx); }
                    return;
                }
                if (inRoll() && my >= tracksY() && my < tracksY() + rollH()) { rollPress(e, mx, my); return; }
                if (inSteps() && my >= tracksY() && my < tracksY() + tracksH()) { stepsPress(e, mx, my); return; }
                if (my >= tracksY() && my < tracksY() + tracksH()) {
                    int tr = trackAt(my);
                    if (tr >= nTracks) { if (!e.isShiftDown()) clearSelection(); return; }   // under the last lane (the panel folded): nothing there
                    if (mx < tlX()) {
                        if (my >= laneY(tr) + trackH() && !SwingUtilities.isRightMouseButton(e)) { toggleStrip(tr); return; }   // beside an open curve strip
                        if (SwingUtilities.isRightMouseButton(e)) { trackMenu(tr, mx, my); return; }
                        // track header: M and S, the volume bar at the bottom, the number and name = mute too
                        if (headBox(tr, 1).contains(mx, my)) { toggleSolo(tr, e.isControlDown() || e.isAltDown()); return; }
                        if (!headBox(tr, 0).contains(mx, my) && !slimLanes() && my - laneY(tr) > trackH() - 16) {
                            pendingSnap = snapshot();
                            dragMode = DR_TVOL; dragTrack = tr; setTrackVol(mx);
                        } else {
                            pushUndo("");
                            mute[tr] = !mute[tr];
                            markEdit();
                        }
                        return;
                    }
                    if (stripOn(tr) && my >= stripY(tr) && curvePress(e, tr, mx, my)) return;
                    Clip hit = null;
                    synchronized (lock) {
                        for (Clip c : clips) if (c.track == tr && clipRect(c).contains(mx, my)) hit = c;
                    }
                    if (hit != null) {
                        List<Clip> whole = e.isAltDown() ? List.of(hit) : hitOf(hit);   // a drum's hit comes whole; alt: one layer
                        if (!e.isAltDown() && strike(hit) && whole.size() > 1 && !strike(whole.get(0))) hit = whole.get(0);   // a strike layer drawn over its note's start: the click takes the note (its head), as anywhere else on it
                        if (e.isShiftDown() && SwingUtilities.isLeftMouseButton(e)) { List<Curve.Lane> keep = List.copyOf(laneSel()); toggleHit(whole, hit); selectLanes(keep); return; }
                        boolean inGroup = !e.isAltDown() && (selection().size() > 1 || !laneSel().isEmpty()) && selection().contains(hit);
                        if (!inGroup) { multi.clear(); if (whole.size() > 1) multi.addAll(whole); }
                        sel = hit; selTrack = tr;
                        if (inGroup) keyLanes(); else { selLanes.clear(); laneAlone = false; if (shapes != null) shapes.showClip(); }
                        if (instOf(hit) != null) { curInst = hit.name; lastPitch.put(hit.name, hit.p[P_PITCH]); }
                        if (SwingUtilities.isRightMouseButton(e)) { clipMenu(hit, mx, my); return; }
                        pendingSnap = snapshot();
                        Rectangle r = clipRect(hit);
                        int edge = r.width >= 16 ? 8 : r.width >= 12 ? 3 : 0;   // a sliver (zoomed out) only moves
                        if (edge > 0 && mx > r.x + r.width - edge) dragMode = DR_SIZE;
                        else if (r.width > 20 && r.x >= tlX() && mx < r.x + 8) dragMode = DR_TRIM;
                        else { dragMode = DR_MOVE; grabOff = tOfRaw(mx) - hit.start; grabGroup(hit); }
                    } else if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) {
                        placeNote(tr, tOf(mx), e.isAltDown());
                    } else if (SwingUtilities.isRightMouseButton(e)) {
                        clipMenu(null, mx, my);
                    } else {
                        if (!e.isShiftDown()) clearSelection();
                        selTrack = tr;
                        dragMode = DR_SEEK; seekTo = tOf(mx);
                        boxX0 = mx; boxY0 = my; boxX1 = mx; boxY1 = my; boxAdd = e.isShiftDown(); boxTouch = false;
                        boxT0 = tOfRaw(mx); boxTr0 = tr; boxOff = my - laneY(tr);
                    }
                }
            }
            @Override public void mouseDragged(MouseEvent e) {
                int mx = e.getX(), my = e.getY();
                if (dragMode == DR_STEP) { stepsDrag(mx, my); return; }
                if (dragMode == DR_DRUM) { dragDrum(mx); return; }
                if (dragMode >= DR_RMOVE) { if (hoverY >= 0) { hoverX = mx; hoverY = my; } rollDrag(e, mx, my); return; }
                switch (dragMode) {
                    case DR_SEEK -> {
                        if (boxX0 >= 0 && my >= tracksY() && (Math.abs(mx - boxX0) > 5 || Math.abs(my - boxY0) > 5)) {   // a drag on empty track space: a selection box
                            seekTo = Math.max(0, boxT0); dragMode = DR_BOX; boxX1 = mx; boxY1 = my; boxTouch = e.isAltDown();
                        } else seekTo = tOf(mx);
                    }
                    case DR_BOX -> { boxSync(); boxX1 = mx; boxY1 = my; boxTouch = e.isAltDown(); }
                    case DR_LOOP -> { double b = loopSnap(tOf(mx)); loopA = Math.min(loopAnchor, b); loopB = Math.max(loopAnchor, b); }
                    case DR_MOVE -> {
                        if (sel == null) return;
                        commitPending();
                        double ns = snap(tOfRaw(mx) - grabOff, e);
                        int nt = Math.max(0, Math.min(nTracks - 1, trackAt(my)));
                        if (!laneShown(nt)) showTrack(nt);   // dragged past the top or bottom lane: the lanes scroll
                        if (groupFrom != null) { moveGroup(ns, nt); markEdit(); return; }
                        if (sel.vlink) moveVideoBy(ns - sel.start);   // linked: the picture comes along
                        else sel.start = ns;
                        sel.track = nt;
                        markEdit();
                    }
                    case DR_SIZE -> {
                        if (sel == null) return;
                        commitPending();
                        List<Clip> hit = hitOf(sel);
                        String hh = hit.size() > 1 ? drumHead(sel.name) : null;
                        if (hh != null && !drummy(hh) && !strike(sel)) {   // a melodic layered note: its body layers are one length, its strikes their own
                            double nd = Math.max(0.05, snap(tOfRaw(mx), e) - sel.start);
                            for (Clip x : hit) x.dur = layerLen(instOf(x), nd);
                            lastNoteLen.put(hh, nd);
                        } else {
                        sel.dur = Math.max(0.05, snap(tOfRaw(mx), e) - sel.start);
                        if (instOf(sel) != null) lastNoteLen.put(sel.name, sel.dur);
                        }
                        markEdit();
                    }
                    case DR_TRIM -> {
                        if (sel == null) return;
                        commitPending();
                        trimStart(sel, snap(tOfRaw(mx), e));
                        markEdit();
                    }
                    case DR_CMOVE, DR_CSIZE, DR_CSIZEL -> curveDrag(e, mx, my);
                    case DR_SLIDER -> setParam(mx);
                    case DR_AMP -> setAmpParam(mx);
                    case DR_LEVEL -> setLevel(mx);
                    case DR_TVOL -> setTrackVol(mx);
                    case DR_VIDEO -> {
                        VideoRef v = video;
                        if (v == null) return;
                        commitPending();
                        moveVideoBy(snap(tOfRaw(mx) - grabOff, e) - v.start);
                        markEdit();
                    }
                }
            }
            @Override public void mouseReleased(MouseEvent e) {
                if (dragMode == DR_LOOP) setLoopRegion(loopA, loopB);
                if (dragMode == DR_BOX) { boxSync(); boxTouch = e.isAltDown(); selectBox(); }
                if (dragMode == DR_DRUM) releaseDrum();
                if (dragMode >= DR_RMOVE) rollRelease();
                boxX0 = -1; groupFrom = null; laneFrom = new LinkedHashMap<>(); laneLead = null;
                dragMode = DR_NONE; dragParam = -1; dragTrack = -1; pendingSnap = null; pendingBench = null;
                curvesChanged();
                if (inRoll()) rollHover(e.getX(), e.getY());
            }
            @Override public void mouseMoved(MouseEvent e) { mouseX = e.getX(); mouseY = e.getY(); if (inRoll() || hoverY >= 0) rollHover(e.getX(), e.getY()); }
            @Override public void mouseExited(MouseEvent e) { mouseX = mouseY = -1; if (hoverY >= 0 && dragMode == DR_NONE) rollHover(-1, -1); }
            @Override public void mouseWheelMoved(MouseWheelEvent e) {
                if (benchOn && e.getY() < panelY()) { benchScroll = Math.max(0, benchScroll + (e.getWheelRotation() > 0 ? 1 : -1)); return; }
                if (e.getY() >= panelY()) {
                    // wheel over a slider row fine-feeds that param
                    if (sel == null || drumView() != null) return;
                    if (ampWheel(e)) return;
                    for (int i = 0; i < sel.p.length; i++) {
                        Rectangle r = paramRect(sel, i);
                        if (new Rectangle(r.x - 96, r.y - 4, r.width + 160, r.height + 8).contains(e.getX(), e.getY())) {
                            wheelParam(i, e);
                            return;
                        }
                    }
                    return;
                }
                if (!inRoll() && e.getX() < tlX() && e.getY() >= tracksY() && e.getY() < tracksY() + tracksH()) { scrollTracks(e.getWheelRotation() > 0 ? 1 : -1); return; }
                if (inRoll() && e.getY() >= tracksY() && (e.isAltDown() || (e.isControlDown() && e.isShiftDown()))) {   // taller / shorter rows
                    setRowH(rowH + (e.getWheelRotation() < 0 ? 1 : -1) * (rowH >= 16 ? 2 : 1), e.getY()); rollHover(e.getX(), e.getY());
                }
                else if (!inRoll() && !inSteps() && e.getY() >= tracksY() && (e.isAltDown() || (e.isControlDown() && e.isShiftDown())))   // taller / shorter lanes
                    setLaneH(laneH + (e.getWheelRotation() < 0 ? 1 : -1) * (laneH >= 30 ? 4 : 2));
                else if (e.isControlDown()) zoom(e.getWheelRotation() < 0 ? 1.15 : 0.87, e.getX());
                else if (inRoll() && !e.isShiftDown() && e.getY() >= tracksY()) { foldRows(); rollTop = Math.max(-30, Math.min(84, stepRows((int) rollTop, -e.getWheelRotation() * 2))); }
                else scroll = Math.max(0, scroll + e.getWheelRotation() * 30 / pps);
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        addMouseWheelListener(mouse);
    }

    /** Grid snap (G toggles, shift inverts while dragging); markers pull
     *  within 6 px regardless of the grid. */
    double snap(double t, MouseEvent e) {
        boolean on = snapOn != e.isShiftDown();
        double g = !on ? 0.001 : !hasTempo() ? 0.05 : gridIdx != 0 ? gridS(gridIdx) : beatS() / 4;   // grid off + shift: sixteenths
        Marker m = nearestMarker(t, 6 / pps);
        return m != null ? m.t : Math.round(t / g) * g;
    }

    Rectangle tvolRect(int tr) { return new Rectangle(6, laneY(tr) + trackH() - 14, tlX() - 14, 6); }

    void setTrackVol(int mx) {
        if (dragTrack < 0) return;
        Rectangle r = tvolRect(dragTrack);
        double u = Math.max(0, Math.min(1, (mx - r.x) / (double) r.width));
        double v = u * TVOL_MAX;
        if (Math.abs(trackVol[dragTrack] - v) < 1e-9) return;
        commitPending();
        trackVol[dragTrack] = v;
        markEdit();
    }

    void addFromPalette(int i) {
        if (i < 0 || i >= PALETTE.length) return;
        if (benchOn) {
            Clip c = addLayer(fromPal(PALETTE[i], 0, 0));
            toast(c.name + " added to the bench as layer " + c.id);
            return;
        }
        pushUndo("");
        Clip c = fromPal(PALETTE[i], selTrack, playPos);
        synchronized (lock) { clips.add(c); }
        sel = c;
        markEdit();
        toast(String.format(Locale.ROOT, "%s added at %.2fs on track %d", c.name, c.start, c.track + 1));
    }

    void togglePlay() {
        if (benchOn) { toggleBenchPlay(); return; }
        solo = null;
        if (!playing) {
            List<Clip> snap;
            synchronized (lock) { snap = new ArrayList<>(clips); }
            if (playPos >= timelineEnd(snap)) seekTo = 0;
            if (loopOn && loopRegion() && (playPos < loopA || playPos >= loopB)) seekTo = loopA;
            playing = true;
        } else playing = false;
    }

    void previewSel() {
        if (sel == null) { toast(benchOn ? "select a layer first" : "select a clip first"); return; }
        if (benchOn) {
            if (sel.on != ON_NONE) { fire(sel); toast(sel.id + " fired"); return; }
            toggleSolo(sel, selSpell);
            return;
        }
        solo = sel;
        seekTo = Math.max(0, sel.start);   // clips may hang off the left of 0
        playing = true;
    }

    void deleteSel() {
        if (sel == null) return;
        if (benchOn) { if (selSpell != null) removeSpellLayer(sel, selSpell); else removeLayer(sel); return; }
        pushUndo("");
        synchronized (lock) { clips.remove(sel); }
        sel = null;
        markEdit();
    }

    /** C: a sample clip becomes a choir clip (or a choir clip becomes a
     *  keep-len sample clip). File, start and speed carry over; everything
     *  else the two types share (common + tail params) is copied by name. */
    /** C: sample -> choir -> partials -> sample, keeping common/tail params, start and speed. */
    void toggleChoir() {
        if (sel == null || !sampled(sel)) { toast("select a sample clip first"); return; }
        pushUndo("");
        Clip o = sel;
        int nt = o.type == SAMPLE ? CHOIR : o.type == CHOIR ? PARTIALS : SAMPLE;
        Clip c = new Clip(o.name, nt, o.track, o.start, o.dur, o.seed);
        c.file = o.file; c.vlink = o.vlink; c.keyed = o.keyed;
        c.curves = o.curves;   // they go by param name: one the new type lacks does nothing there, and is back when the type is
        for (int i = 0; i < c.p.length; i++) {
            int oi = idxOf(o.type, key(nt, i));
            if (oi >= 0 && (i < NCOMMON || i >= c.p.length - N_TAIL)) c.p[i] = o.p[oi];
        }
        c.p[startIdx(nt)] = o.p[startIdx(o.type)];
        c.p[speedIdx(nt)] = o.p[speedIdx(o.type)];
        if (nt == SAMPLE) { c.p[NCOMMON] = o.type == PARTIALS ? o.p[NCOMMON + PA_LOOP] : 1; c.p[NCOMMON + 2] = 1; }   // loop, keep len
        else if (nt == CHOIR && o.p[P_REL] < 0.1) { c.p[P_ATT] = 0.3; c.p[P_REL] = 0.6; }   // a raw import's near-zero fades don't suit a pad
        else if (nt == PARTIALS) { c.p[NCOMMON + PA_LOOP] = 1; partials(c, false); }   // choir was looping; start the analysis now
        if (benchOn) {   // a layer keeps its identity; marked ranges follow their params by name
            c.id = o.id; c.on = o.on; c.lmute = o.lmute;
            if (o.range != null) for (var en : o.range.entrySet()) {
                int ni = idxOf(nt, key(o.type, en.getKey()));
                if (ni < 0) continue;
                if (c.range == null) c.range = new HashMap<>();
                c.range.put(ni, en.getValue().clone());
                String nt2 = o.rnote != null ? o.rnote.get(en.getKey()) : null;
                if (nt2 != null) { if (c.rnote == null) c.rnote = new HashMap<>(); c.rnote.put(ni, nt2); }
            }
            java.util.List<Clip> ls = selSpell != null ? selSpell.bench.layers : bench.layers;   // a spell's layer lives in that spell's list
            synchronized (lock) { int at = ls.indexOf(o); if (at >= 0) ls.set(at, c); }
            if (mix.solo == o) mix.solo = c;
            benchGen++;
        } else synchronized (lock) { clips.set(clips.indexOf(o), c); }
        sel = c;
        if (benchOn && selSpell != null) markSpellDirty(selSpell); else markEdit();
        String note = "";
        if (benchOn && selSpell != null) {   // the blend pairs a spell's layer with the palette's by id, and only when the types match
            Clip pal = bench.byId(c.id);
            if (pal != null && pal.type != nt) note = "   — the palette's " + c.id + " is a " + TYPE_NAMES[pal.type] + ": this layer won't blend until they match";
        }
        toast(switch (nt) {
            case CHOIR -> "choir: " + c.file + " — voices/gather/chord/wander/scatter on the panel";
            case PARTIALS -> "partials: " + c.file + " — analyzing; pitch (and the key) move the sines, the residual stays put";
            default -> "back to a sample clip (loop, keep len)";
        } + note);
    }

    void dupSel() {
        if (sel == null) return;
        if (benchOn) {
            if (selSpell != null) { toast("a spell's layers mirror the palette's ids — duplicate on the palette, then add it to the spell"); return; }
            Clip c = copyClip(sel);
            c.seed = uiRng.nextLong();
            c.id = newLayerId(sel.id); c.lmute = false;
            addLayer(c);
            return;
        }
        pushUndo("");
        Clip c = new Clip(sel.name, sel.type, sel.track, sel.end(), sel.dur, uiRng.nextLong());
        System.arraycopy(sel.p, 0, c.p, 0, sel.p.length);
        c.file = sel.file; c.vlink = sel.vlink; c.keyed = sel.keyed; c.curves = sel.curves;
        synchronized (lock) { clips.add(c); }
        sel = c;
        markEdit();
    }

    /** Where the clip's fundamental sounds now (before the key), in Hz. Synth
     *  clips are absolute; recordings need their analysis (0 while it runs). */
    double clipHz(Clip c) {
        if (!sampled(c)) return 110 * Math.pow(2, c.p[P_PITCH] / 12);
        Partials pa = partials(c, false);
        if (pa == null) return 0;
        double base = c.type == PARTIALS ? partialsRoot(pa, c.p[NCOMMON + PA_ROOT]) : pa.f0;
        if (base <= 0) return 0;
        double r = Math.pow(2, c.p[P_PITCH] / 12) * base / (pa.f0 > 0 ? pa.f0 : base);
        if (c.type == SAMPLE && c.p[NCOMMON + 2] < 0.5) r *= c.p[NCOMMON + 3];   // tape mode: speed moves pitch too
        return (pa.f0 > 0 ? pa.f0 : base) * r;
    }

    /** R: moves the selected clip's pitch so its fundamental lands on the
     *  nearest octave of root × 2^(degree/12) — the tonic for 0, a fifth for 7. */
    void tuneSel(int degree) {
        if (sel == null) { toast("select a clip first"); return; }
        double cur = clipHz(sel);
        if (cur <= 0) {
            toast(sampled(sel) ? (PARTS.containsKey(partKey(sel)) ? "no clear pitch in this recording" : "still analysing — try again in a moment")
                               : "nothing to tune");
            return;
        }
        double t = rootHz * Math.pow(2, degree / 12.0);
        double target = t * Math.pow(2, Math.round(Math.log(cur / t) / Math.log(2)));   // nearest octave
        double delta = 12 * Math.log(target / cur) / Math.log(2);
        PSpec ps = spec(sel.type, P_PITCH);
        double want = sel.p[P_PITCH] + delta, np = Math.max(ps.min(), Math.min(ps.max(), want));
        pushUndo("");
        sel.p[P_PITCH] = np;
        markEdit();
        toast(String.format(Locale.ROOT, "%s: %+.0f cents → %s%s%s", sel.name, delta * 100, noteName(clipHz(sel)),
                degree != 0 ? String.format(Locale.ROOT, " (%+d st over the root)", degree) : "",
                np != want ? "  — pitch range limit, not fully there" : ""));
    }

    void tuneDialog() {
        if (sel == null) { toast("select a clip first"); return; }
        String in = (String) JOptionPane.showInputDialog(this,
                "Tune \"" + sel.name + "\" to how many semitones above the root " + noteName(rootHz) + "?\n(0 = root, 4 = major third, 7 = fifth, 12 = octave; negative is fine)",
                "Tune to a degree", JOptionPane.PLAIN_MESSAGE, null, null, "0");
        if (in == null) return;
        try { tuneSel(Integer.parseInt(in.trim())); }
        catch (NumberFormatException e) { toast("couldn't parse \"" + in + "\""); }
    }

    void rootDialog() {
        String in = (String) JOptionPane.showInputDialog(this,
                "Project root — the note key 0 stands for (a name like C2 or F#3, or Hz):",
                "Set root", JOptionPane.PLAIN_MESSAGE, null, null, noteName(rootHz).split(" ")[0]);
        if (in == null) return;
        double hz = parseNote(in);
        if (Double.isNaN(hz) || hz < 8 || hz > 8000) { toast("couldn't parse \"" + in + "\" — try C2 or 65.4"); return; }
        rootHz = hz;
        markEdit();
        toast(String.format(Locale.ROOT, "root %s (%.2f Hz) — key 0 now means this", noteName(hz), hz));
    }

    // ---- docked sample browser (A) and the forge window (F)
    JFrame frame;              // set by main; the browser docks into it
    SampleBrowser browser;
    boolean browserOn;         // remembered in lab.cfg
    void toggleBrowser() { showBrowser(!browserOn); }
    JPanel east;               // the frame's right-hand dock: browser and regulator panel sit side by side in it
    /** Docks a panel on the right (or removes it), widening the window by its
     *  width so the timeline keeps its size, but never past the screen. */
    void dock(JComponent c, boolean on) {
        if (frame == null) return;
        if (east == null) { east = new JPanel(); east.setLayout(new BoxLayout(east, BoxLayout.X_AXIS)); east.setBackground(Color.BLACK); frame.add(east, BorderLayout.EAST); }
        int dw = c.getPreferredSize().width;
        boolean maximized = (frame.getExtendedState() & Frame.MAXIMIZED_BOTH) != 0;
        if (on) { east.add(c); if (!maximized) frame.setSize(frame.getWidth() + dw, frame.getHeight()); }
        else { east.remove(c); if (!maximized) frame.setSize(frame.getWidth() - dw, frame.getHeight()); }
        if (!maximized) {   // never grow past the screen: the timeline shrinks instead
            Rectangle scr = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
            if (frame.getWidth() > scr.width) frame.setSize(scr.width, frame.getHeight());
            if (frame.getX() + frame.getWidth() > scr.x + scr.width) frame.setLocation(Math.max(scr.x, scr.x + scr.width - frame.getWidth()), frame.getY());
        }
        frame.revalidate(); frame.repaint();
    }
    void showBrowser(boolean on) {
        if (frame == null) return;
        if (browser == null) browser = new SampleBrowser(this);
        if (on == browserOn && (on == (browser.getParent() != null))) return;
        if (!on) browser.stop();
        dock(browser, on);
        browserOn = on;
        saveCfg();
        if (on) browser.filter.requestFocusInWindow(); else requestFocusInWindow();
    }
    // ---- the instrument browser (Q), docked on the left
    InstBrowser instBrowser;
    boolean instBrowserOn;     // remembered in lab.cfg
    JPanel west;
    void toggleInstBrowser() { showInstBrowser(!instBrowserOn || instBrowser == null || instBrowser.getParent() == null); }
    void showInstBrowser(boolean on) {
        if (frame == null) return;
        if (instBrowser == null) instBrowser = new InstBrowser(this);
        boolean docked = instBrowser.getParent() != null;
        if (on && docked) { instBrowser.refresh(); instBrowser.filter.requestFocusInWindow(); instBrowser.filter.selectAll(); return; }
        if (!on && !docked) return;
        if (west == null) { west = new JPanel(new BorderLayout()); west.setBackground(Color.BLACK); frame.add(west, BorderLayout.WEST); }
        int dw = instBrowser.getPreferredSize().width;
        boolean maximized = (frame.getExtendedState() & Frame.MAXIMIZED_BOTH) != 0;
        if (on) { instBrowser.refresh(); west.add(instBrowser, BorderLayout.CENTER); }
        else west.remove(instBrowser);
        if (!maximized) {   // grow (shrink) to the left, so the timeline stays where it was on screen
            Rectangle scr = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
            int nx = frame.getX() - (on ? dw : -dw), nw = frame.getWidth() + (on ? dw : -dw);
            if (nx < scr.x) { nw -= scr.x - nx; nx = scr.x; }
            nw = Math.min(nw, scr.width);
            frame.setBounds(nx, frame.getY(), Math.max(400, nw), frame.getHeight());
        }
        frame.revalidate(); frame.repaint();
        instBrowserOn = on;
        saveCfg();
        if (on) instBrowser.filter.requestFocusInWindow(); else requestFocusInWindow();
    }
    /** What a drag from the instrument browser carries while it is over the lab (null: no drag). */
    String dragInst;
    Point dragInstAt;
    /** A drop from the browser at (x, y) on the lab: onto a lane, a note of it there (brought in from the bank first). */
    void dropInst(InstBrowser.Entry en, int x, int y) {
        dragInst = null; dragInstAt = null;
        if (benchOn) { toast("instruments go on the timeline — H switches back"); return; }
        if (en.kit() != null) { instBrowser.add(en); return; }
        if (inRoll() || inSteps() || x < tlX() || y < tracksY() || y >= tracksY() + tracksH()) { instBrowser.add(en); return; }
        int tr = Math.max(0, Math.min(nTracks - 1, trackAt(y)));
        double t = tOf(x);
        if (!instBrowser.add(en)) return;
        selTrack = tr;
        placeNote(tr, t);
        requestFocusInWindow();
    }

    Forge forge;
    void showForge() {
        if (forge == null) forge = new Forge(this);
        forge.open();
    }

    /** Drops a recording onto the timeline as a partials clip tuned by `tune`
     *  (copied / decoded into samples/forge/ the way W imports do). */
    void importAsPartials(Path src, String name, double tune) {
        try {
            Path sub = SAMPLE_DIR.resolve("forge");
            Files.createDirectories(sub);
            String fname = src.getFileName().toString().replace(' ', '-');
            if (!isPcmName(fname)) {
                fname = fname.replaceFirst("\\.[^.]+$", "") + ".wav";
                Path dst = sub.resolve(fname);
                if (!Files.exists(dst))
                    run("ffmpeg", "-v", "error", "-y", "-i", src.toString(), "-vn", "-ac", "2", "-ar", String.valueOf(SR), "-c:a", "pcm_s16le", dst.toString());
            } else {
                Path dst = sub.resolve(fname);
                if (!Files.exists(dst)) Files.copy(src, dst);
            }
            String rel = "forge/" + fname;
            double dur = sample(rel)[0].length / (double) SR;
            pushUndo("");
            Clip c = new Clip(name, PARTIALS, selTrack, playPos, dur, uiRng.nextLong());
            c.file = rel; c.p[P_PITCH] = tune; c.p[P_ATT] = 0.005; c.p[P_REL] = 0.05;
            synchronized (lock) { clips.add(c); }
            sel = c;
            markEdit();
            partials(c, false);
            toast(String.format(Locale.ROOT, "%s on track %d as a partials clip, tuned %+.2f st", name, selTrack + 1, tune));
        } catch (Exception e) { toast("import failed: " + e); }
    }

    void setKey(double k) {
        keyOff = Math.max(-36, Math.min(36, k));
        toast(keyOff == 0 ? "key 0 (as written)" : String.format(Locale.ROOT, "key %+.0f st — keyed clips transpose", keyOff));
    }

    /** T: cycles which of the selected clip's params follow the global key. */
    void cycleKeyed() {
        if (sel == null) { toast("select a clip first"); return; }
        pushUndo("");
        sel.keyed = (sel.keyed + 1) & KEY_BOTH;
        markEdit();
        toast(sel.name + " follows key: " + KEY_NAMES[sel.keyed]);
    }

    /** Arrows: the grid step with a tempo (shift: a bar), else 10 ms (shift: 100 ms). */
    double nudgeStep(boolean big) {
        if (hasTempo()) return big ? barS() : gridIdx != 0 ? gridS(gridIdx) : beatS() / 4;
        return big ? 0.1 : 0.01;
    }
    void nudge(double d) {
        List<Curve.Lane> ls = List.copyOf(laneSel());
        if (sel == null && ls.isEmpty()) return;
        pushUndo("nudge");
        List<Clip> g = selection();
        for (Curve.Lane l : ls) setLane(lanes.indexOf(l), moved(l, d, l.track));
        if (g.isEmpty()) { markEdit(); return; }
        if (g.size() > 1 || !ls.isEmpty()) for (Clip c : g) c.start += d;
        else if (sel.vlink) moveVideoBy(d); else sel.start += d;
        markEdit();
    }

    void moveTrack(int d) {
        List<Clip> g = selection();
        List<Curve.Lane> ls = laneSel().stream().filter(l -> l.track >= 0).toList();
        if (g.isEmpty() && ls.isEmpty()) return;
        for (Clip c : g) if (c.track + d < 0 || c.track + d >= nTracks) return;   // a group keeps its shape at the edges
        for (Curve.Lane l : ls) if (l.track + d < 0 || l.track + d >= nTracks) return;
        pushUndo("mvtrack");
        for (Clip c : g) c.track += d;
        for (Curve.Lane l : ls) setLane(lanes.indexOf(l), moved(l, 0, l.track + d));
        selTrack = sel != null ? sel.track : ls.get(0).track + d;
        showTrack(selTrack);
        markEdit();
    }

    void zoom(double factor, int anchorX) {
        double tA = tOf(anchorX);
        pps = Math.max(PPS_MIN, Math.min(800, pps * factor));
        scroll = Math.max(0, tA - (anchorX - tlX()) / pps);
        fitBack = null;
    }
    static final double PPS_MIN = 2;   // 2 px a second: ten minutes across the default window
    double[] fitBack = null;           // the zoom and scroll Z left, for Z to go back to
    /** Shows a stretch of the timeline across the whole width (a little air either side). */
    void showSpan(double a, double b) {
        int wpx = Math.max(100, getWidth() - 12 - tlX());
        double len = Math.max(0.25, b - a);
        pps = Math.max(PPS_MIN, Math.min(800, wpx / (len * 1.04)));
        scroll = Math.max(0, a - len * 0.02);
    }
    /** Z: the whole song in the window, and Z again back to where the view was. shift+Z: the loop region (or the
     *  selection) fills the window. */
    void zoomFit(boolean toRegion) {
        if (toRegion) {
            List<Clip> g = selection();
            double a, b;
            if (loopRegion()) { a = loopA; b = loopB; }
            else if (!g.isEmpty()) { a = g.stream().mapToDouble(c -> c.start).min().orElse(0); b = g.stream().mapToDouble(Clip::end).max().orElse(1); }
            else { toast("shift+Z zooms to the loop region or the selection — there is neither"); return; }
            double[] back = fitBack != null ? fitBack : new double[]{pps, scroll};
            showSpan(a, b); fitBack = back;
            toast("zoomed to the " + (loopRegion() ? "region" : "selection") + " · Z: the whole song");
            return;
        }
        if (fitBack != null) { pps = fitBack[0]; scroll = fitBack[1]; fitBack = null; toast("back to the zoom before · Z: the whole song"); return; }
        double end;
        synchronized (lock) { end = timelineEnd(clips); }
        double[] back = {pps, scroll};
        showSpan(0, Math.max(1, end)); fitBack = back;
        toast("the whole song · Z again goes back · shift+Z: the region or the selection");
    }

    /** Right-click / double-click a slider: type an exact value. Accepts a
     *  plain number, or "440hz" for the pitch and cutoff params. */
    void typeParam(int i) {
        if (sel == null) return;
        PSpec s = spec(sel.type, i);
        String in = (String) JOptionPane.showInputDialog(this,
                String.format(Locale.ROOT, "%s (%s .. %s%s):", s.name(),
                        fmtNum(s.min()), fmtNum(s.max()),
                        s.name().equals("pitch") || s.name().equals("cutoff") ? ", or e.g. 440hz" : ""),
                "Set " + s.name(), JOptionPane.PLAIN_MESSAGE, null, null,
                String.format(Locale.ROOT, "%.3f", sel.p[i]));
        if (in == null) return;
        in = in.trim().toLowerCase(Locale.ROOT);
        try {
            double val;
            if (in.endsWith("hz")) {
                double hz = Double.parseDouble(in.substring(0, in.length() - 2).trim());
                val = switch (s.name()) {
                    case "pitch" -> 12 * Math.log(hz / 110) / Math.log(2);
                    case "cutoff" -> Math.log(hz / 40) / Math.log(250);
                    default -> hz;
                };
            } else val = Double.parseDouble(in);
            val = Math.max(s.min(), Math.min(s.max(), val));
            if (discrete(sel.type, i)) val = Math.round(val);
            pushUndo("");
            if (benchOn) { sel.p[i] = val; markEdit(); } else writeParam(sel, i, val);
        } catch (NumberFormatException ex) { toast("couldn't parse \"" + in + "\""); }
    }
    static String fmtNum(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%s", v);
    }

    /** Wheel over a slider row: fine steps (1/500 of range; shift = 1/5000,
     *  for zeroing in on exact ratios). Discrete params step whole units. */
    void wheelParam(int i, MouseWheelEvent e) {
        PSpec s = spec(sel.type, i);
        double rot = e.getPreciseWheelRotation();
        double val;
        if (discrete(sel.type, i)) val = sel.p[i] - Math.signum(rot);
        else val = sel.p[i] - rot * (s.max() - s.min()) / (e.isShiftDown() ? 5000.0 : 500.0);
        val = Math.max(s.min(), Math.min(s.max(), val));
        if (val == sel.p[i]) return;
        pushUndo("wheel:" + i);
        if (benchOn) { sel.p[i] = val; markEdit(); } else writeParam(sel, i, val);
    }

    static String fmtHz(double hz) { return hz >= 1000 ? String.format(Locale.ROOT, "%.1f kHz", hz / 1000) : String.format(Locale.ROOT, "%.0f Hz", hz); }
    // ---- what the sliders are called on screen, and what they do. The file keys (Sfx's spec names) never change.
    static final Map<String, String> LABELS = Map.of(
        "decay", "decay time", "sus level", "sustain lvl", "env>cut", "env→cutoff", "env>fm", "env→FM", "mod decay", "mod env dec",
        "cut 2 follow", "f2 follow", "lfo>cut", "lfo→cutoff", "lfo>pitch", "lfo→pitch", "lfo>amp", "lfo→level");
    static String label(PSpec s) { return LABELS.getOrDefault(s.name(), s.name()); }
    static final Map<String, String> TIPS = new HashMap<>();
    static {
        TIPS.put("level", "How loud the clip is at the top of its envelope.");
        TIPS.put("attack", "Seconds the level takes to rise from silence to full at the start of the clip (a straight ramp, bent by env curve).");
        TIPS.put("release", "Seconds of fade at the END of the clip: the level ramps to silence over the clip's last stretch.");
        TIPS.put("decay", "After the attack, the level falls toward the sustain level. This is how fast: about two thirds of the way after this many seconds, settled after three times it. 0 = no decay stage (the level just holds).");
        TIPS.put("sus level", "Where the decay settles: 1 holds at full, 0 dies away to silence (a pluck or a drum). Does nothing while decay time is 0.");
        TIPS.put("env curve", "Bends the whole level envelope: above 0 percussive (drops fast, long tail), below 0 swelling.");
        TIPS.put("env>cut", "How far the envelope pushes the filter's cutoff, in cutoff-slider units (0.125 = one octave). The filter opens with each note and closes as the mod envelope falls; negative closes it on the hit instead. The cutoff tops out at 1, so a fully open filter has nowhere to open to.");
        TIPS.put("env>fm", "Tones only: how much the FM depth follows the envelope. 1 = bright on the strike, pure as it fades; 0 = a steady FM depth. Needs fm depth above 0.");
        TIPS.put("mod decay", "The filter and FM follow the 'mod envelope'. At 0 that is simply the level envelope. Above 0 it is its own shape: up with the attack, then falling to nothing at this speed, so the note can dull before it fades. On anything but tones that means the filter only. Only matters when env→cutoff or env→FM is in use.");
        TIPS.put("cutoff", "The filter's frequency, 40 Hz (0) to 10 kHz (1); 0.125 is one octave. The sweep, the LFO, the envelope and curves all add to it.");
        TIPS.put("cutoff swp", "A straight glide of the cutoff over the clip's length: ends this far from where it started (0.125 = one octave).");
        TIPS.put("resonance", "A peak at the cutoff frequency: 0 smooth, high values ring and whistle.");
        TIPS.put("filter", "Which side the filter keeps: LP below the cutoff, HP above it, BP a band around it, notch everything but that band.");
        TIPS.put("filter 2", "A second filter after the first. Off costs nothing. A high-pass here with a low-pass on the first gives a band with an upper and a lower cutoff; two of the same kind at the same cutoff give a steeper slope.");
        TIPS.put("cutoff 2", "The second filter's frequency, on the same scale as cutoff. It stays where you put it unless 'f2 follow' or a curve moves it.");
        TIPS.put("res 2", "The second filter's resonance.");
        TIPS.put("drive", "Distortion BEFORE the filter: it makes harmonics over the whole spectrum, and the filter then takes the top off. It gets strong early (0.02 to 0.1 is the gentle range). For a filter that growls, see post drive.");
        TIPS.put("post drive", "Distortion AFTER the filter (and before filter 2): only what the filter lets through is distorted, so a low cutoff still sounds full and a moving or resonant filter growls. 0.1 a shade, 0.25 warm, 0.5 growling, 1 crushed; the loudness stays about the same. Too fizzy: set filter 2 to LP and trim the top there.");
        TIPS.put("cut 2 follow", "How much of the first filter's movement (sweep, LFO, envelope) the second filter shares. 1: the two cutoffs move as one band.");
        TIPS.put("pitch swp", "A straight glide of the pitch over the clip's length, in semitones.");
        TIPS.put("pan swp", "A straight glide of the pan over the clip's length.");
        TIPS.put("lfo rate", "Speed of the clip's wobble (LFO), in cycles per second. It does nothing until one of the lfo→ depths is raised.");
        TIPS.put("lfo>pitch", "LFO to pitch: vibrato depth in semitones.");
        TIPS.put("lfo>cut", "LFO to filter cutoff: wah depth, in cutoff units.");
        TIPS.put("lfo>amp", "LFO to level: tremolo depth; 1 gates fully.");
        TIPS.put("wave 1", "Oscillator 1's shape. Saw: every harmonic, bright and buzzy. Pulse: a square at width 0.5 (odd harmonics, hollow), nasal as it narrows. Triangle: soft, nearly a sine. Sine: the fundamental alone, so the filter has nothing to take away.");
        TIPS.put("wave 2", "Oscillator 2's shape. It is silent until mix is raised.");
        TIPS.put("width", "The pulse waves' duty cycle: 0.5 is a square, lower is a thinner, more nasal pulse (and quieter). A narrow pulse has the spectrum of a string picked near the bridge. A looping curve on it (shapes panel, Y) is pulse-width modulation. Does nothing to the other waves.");
        TIPS.put("mix", "The balance of the two oscillators: 0 is oscillator 1 alone, 0.5 both, 1 oscillator 2 alone.");
        TIPS.put("phase", "How far oscillator 2 is shifted along its cycle against oscillator 1: drag the wave sideways, or click here. At one pitch the two share harmonics, and this decides whether those add or cancel. A sine under a saw or a square is in step at 180° (full, rounded: the 808) and hollows it out at 0°; under a triangle, 270°. Two saws half a cycle apart lose their fundamental. With detune up the two drift through every phase anyway. A curve on it sweeps like a phaser. With sync: where oscillator 2 restarts.");
        TIPS.put("sync", "Hard sync: oscillator 2 restarts every time oscillator 1 completes a cycle. The note stays oscillator 1's pitch; interval then changes the tone, not the pitch (raise it, or sweep it with a curve, for the tearing lead sound). Listen with mix at 1.");
        TIPS.put("key track", "How much the filter's cutoff follows the note. At 1 a note an octave higher has its cutoff an octave higher, so every note is equally bright; the cutoff slider is then the cutoff at A2 (pitch 0). At 0 the cutoff is the same for every note, so high notes come out duller. Filter 2 follows too.");
        TIPS.put("legato", "Above 0 the note carries on from the note before it on the track instead of starting afresh: no new attack, the pitch moving there at once (under 0.4: a hammer-on or pull-off) or gliding (above: a slide, longer the higher). The note before must still be sounding, or have just ended. B sets it on the selected notes and takes their pick layers off.");
        TIPS.put("unison", "Plays the note as this many copies of the two oscillators at once, each slightly out of tune with the others and placed across left and right. 2 or 3 is a chorus; 7 is the supersaw wall. Each copy costs as much as the whole note did, and the result is as loud as one. Through an amp the stereo is folded to mono (the thickness stays).");
        TIPS.put("lfo shape", "The wobble's shape: sine, triangle, square, or random steps. For any other shape, draw a looping curve in the shapes panel (Y).");
    }
    /** Why a slider does nothing at the clip's current settings (null: it is live). Its label is drawn dim. */
    static String inert(Clip c, int i) {
        String n = spec(c.type, i).name();
        int lb = c.p.length - N_TAIL;
        boolean fm = c.type == TONE && c.p[NCOMMON + 5] > 1e-4;
        boolean f2 = c.p[lb + 22] >= 0.5;
        return switch (n) {
            case "sus level" -> c.p[lb + 17] <= 1e-4 ? "decay time is 0, so there is no decay stage to settle" : null;
            case "env>fm" -> c.type != TONE ? "only tones clips have FM" : !fm ? "fm depth is 0" : null;
            case "env>cut" -> c.p[i] > 0 && c.p[P_CUT] >= 0.999 && c.p[P_CSWP] >= 0 ? "the cutoff is already fully open: lower cutoff to give the envelope room" : null;
            case "mod decay" -> Math.abs(c.p[lb + 19]) < 0.005 && !(fm && c.p[lb + 20] > 0.005) ? "nothing follows the mod envelope: env→cutoff is off" + (c.type == TONE ? " and FM is not in use" : "") : null;
            case "cutoff 2", "res 2", "cut 2 follow" -> !f2 ? "filter 2 is off" : null;
            case "width" -> Math.round(c.p[NCOMMON + OS_W1]) != 1 && (Math.round(c.p[NCOMMON + OS_W2]) != 1 || c.p[NCOMMON + OS_MIX] < 0.001) ? "neither sounding oscillator is a pulse" : null;
            case "wave 2" -> c.p[NCOMMON + OS_MIX] < 0.001 ? "mix is 0: only oscillator 1 sounds" : null;
            case "wave 1" -> c.p[NCOMMON + OS_MIX] > 0.999 ? "mix is 1: only oscillator 2 sounds" : null;
            case "sync" -> c.p[NCOMMON + OS_MIX] < 0.001 ? "mix is 0: oscillator 2 is not heard" : null;
            case "phase" -> c.p[NCOMMON + OS_MIX] < 0.001 ? "mix is 0: oscillator 2 is not heard" : c.p[NCOMMON + OS_MIX] > 0.999 && c.p[NCOMMON + OS_SYNC] < 0.5 ? "mix is 1: there is no oscillator 1 to be in or out of step with" : null;
            case "spread" -> c.type == OSC && Math.round(c.p[NCOMMON + OS_UNI]) <= 1 ? "unison is off" : null;
            case "lfo rate", "lfo shape" -> c.p[lb + 1] == 0 && c.p[lb + 2] == 0 && c.p[lb + 3] == 0 && c.p[lb + 7] <= 0.005 && c.p[lb + 15] < 0 ? "no lfo→ depth is raised (and no flange rides it)" : null;
            default -> null;
        };
    }
    @Override public String getToolTipText(MouseEvent e) {
        String tb = topBarTip(e.getX(), e.getY());
        if (tb != null) return tb;
        Curve.Lane tl = laneAt(e.getX(), e.getY());
        if (tl != null) return laneTip(tl);
        if (sel == null || e.getY() < panelY() || drumView() != null) return null;
        for (int i = 0; i < sel.p.length; i++) {
            Rectangle r = paramRect(sel, i);
            if (new Rectangle(r.x - 96, r.y - 4, r.width + 100, r.height + 8).contains(e.getX(), e.getY())) {
                PSpec s = spec(sel.type, i);
                String tip = TIPS.get(s.name()), why = inert(sel, i);
                if (tip == null && why == null && label(s).equals(s.name())) return null;
                return "<html><div style='width:360px'><b>" + label(s) + "</b>" + (label(s).equals(s.name()) ? "" : " &nbsp;(file key: " + key(sel.type, i).replace(">", "&gt;") + ")")
                     + (tip != null ? "<br>" + tip.replace(">", "&gt;") : "")
                     + (why != null ? "<br><i>Does nothing right now: " + why + ".</i>" : "") + "</div></html>";
            }
        }
        return null;
    }

    void setParam(int mx) {
        if (sel == null || dragParam < 0 || dragParam >= sel.p.length) return;
        PSpec s = spec(sel.type, dragParam);
        Rectangle r = paramRect(sel, dragParam);
        double u = Math.max(0, Math.min(1, (mx - r.x) / (double) r.width));
        double val = s.min() + (s.max() - s.min()) * u;
        if (discrete(sel.type, dragParam)) val = Math.round(val);
        if (sel.p[dragParam] == val) return;
        commitPending();
        if (benchOn) { sel.p[dragParam] = val; markEdit(); } else writeParam(sel, dragParam, val);
    }

    String fmtVal(Clip c, int i) {
        double v = c.p[i];
        String n = spec(c.type, i).name();
        return switch (n) {
            case "filter" -> new String[]{"LP", "BP", "HP", "notch"}[(int) Math.max(0, Math.min(3, Math.round(v)))];
            case "filter 2" -> new String[]{"off", "LP", "BP", "HP", "notch"}[(int) Math.max(0, Math.min(4, Math.round(v)))];
            case "cutoff 2" -> fmtHz(40 * Math.pow(250, v));
            case "cut 2 follow" -> String.format(Locale.ROOT, "%.2f%s", v, v < 0.005 ? " own" : v > 0.995 ? " as one" : "");
            case "lfo shape" -> new String[]{"sine", "tri", "square", "random"}[(int) Math.max(0, Math.min(3, Math.round(v)))];
            case "lfo rate" -> String.format(Locale.ROOT, "%.1f Hz", v);
            case "wave 1", "wave 2" -> WAVE_NAMES[(int) Math.max(0, Math.min(3, Math.round(v)))];
            case "width" -> String.format(Locale.ROOT, "%.2f%s", v, v > 0.49 ? " square" : v < 0.12 ? " thin" : "");
            case "sync" -> v >= 0.5 ? "on" : "off";
            case "unison" -> Math.round(v) <= 1 ? "off" : Math.round(v) + " copies";
            case "spread" -> c.type == OSC ? String.format(Locale.ROOT, "±%.0f cents", v) : String.format(Locale.ROOT, "%.2f", v);
            case "key track" -> String.format(Locale.ROOT, "%.2f%s", v, v < 0.005 ? " off" : v > 0.995 ? " full" : "");
            case "phase" -> String.format(Locale.ROOT, "%.0f°", v);
            case "detune" -> c.type == OSC ? String.format(Locale.ROOT, "%.0f cents", v) : String.format(Locale.ROOT, "%.2f", v);
            case "interval" -> c.type == OSC ? String.format(Locale.ROOT, "%+.2f st", v) : String.format(Locale.ROOT, "%.2f", v);
            case "env curve" -> v > 0.05 ? String.format(Locale.ROOT, "%.2f perc", v)
                              : v < -0.05 ? String.format(Locale.ROOT, "%.2f swell", v) : "linear";
            case "color" -> String.format(Locale.ROOT, "%.2f %s", v, v < 0.15 ? "white" : v < 0.6 ? "pink~" : "brown~");
            case "loop" -> v >= 0.5 ? "on" : "off";
            case "duck from" -> v < 0.5 ? "off" : "track " + (int) Math.round(v);
            case "phaser rate" -> String.format(Locale.ROOT, "%.2f Hz", v);
            case "ph pos" -> v < 0 ? "LFO" : String.format(Locale.ROOT, "%.2f (%.0f Hz)", v, 200 * Math.pow(16, v));
            case "lfo pos" -> v < 0 ? "free (rate)" : String.format(Locale.ROOT, "%.2f cyc", v);
            case "flange pos" -> v < 0 ? "LFO" : String.format(Locale.ROOT, "%.2f (%.1f ms)", v, 1.2 + 3.8 * v);
            case "ph stages" -> String.valueOf((int) Math.round(v));
            case "decay" -> v < 0.005 ? "off" : String.format(Locale.ROOT, "%.2f s", v);
            case "mod decay" -> v < 0.005 ? "= level" : String.format(Locale.ROOT, "%.2f s", v);
            case "sus level" -> String.format(Locale.ROOT, "%.2f%s", v, v > 0.995 ? " (hold)" : "");
            case "env>cut" -> String.format(Locale.ROOT, "%+.2f%s", v, Math.abs(v) < 0.005 ? " off" : "");
            case "env>fm" -> String.format(Locale.ROOT, "%.2f %s", v, v > 0.995 ? "follows" : v < 0.005 ? "steady" : "part");
            case "pitch mode" -> v >= 0.5 ? "keep len" : "tape";
            case "speed" -> v < 0.005 ? "freeze" : String.format(Locale.ROOT, "×%.2f", v);
            case "chord" -> CHORD_NAMES[chordIdx(v)];
            case "voices", "range" -> String.valueOf((int) Math.round(v));
            case "wander" -> String.format(Locale.ROOT, "±%.0f st", v);
            case "floor" -> String.format(Locale.ROOT, "%.0f dB", v);
            case "odd/even" -> String.format(Locale.ROOT, "%+.2f %s", v, v < -0.05 ? "evens cut" : v > 0.05 ? "odds cut" : "as is");
            case "tilt" -> String.format(Locale.ROOT, "%+.2f %s", v, v < -0.05 ? "dark" : v > 0.05 ? "bright" : "flat");
            case "purity" -> String.format(Locale.ROOT, "%.2f %s", v, v < 0.95 ? "cleaner" : v > 1.05 ? "more alien" : "as is");
            case "stretch" -> String.format(Locale.ROOT, "%+.3f %s", v, v > 0.01 ? "bell" : v < -0.01 ? "squashed" : "harmonic");
            case "harmonics" -> String.format(Locale.ROOT, "%.1f of %d", v, TB_HARM);
            case "even ring" -> v < 0.005 ? "off (halves per octave)" : String.format(Locale.ROOT, "%.2f%s", v, v > 0.995 ? " (as the low E)" : "");
            case "gather", "bank", "bank shimmer" -> String.format(Locale.ROOT, "%.2f%s", v, v < 0.005 ? " off" : "");
            case "root shift" -> {
                Partials pa = c.file != null ? PARTS.get(partKey(c)) : null;
                double root = pa != null ? partialsRoot(pa, v) : 0;
                yield String.format(Locale.ROOT, "%+.0f st%s", v, root > 0 ? " → " + noteName(root).split(" ")[0] : v == 0 ? " (auto)" : "");
            }
            case "harm tol" -> String.format(Locale.ROOT, "%.1f %%", v);
            case "min len" -> String.format(Locale.ROOT, "%.0f ms", v);
            case "pitch" -> c.type == SAMPLE || c.type == CHOIR || c.type == PARTIALS ? String.format(Locale.ROOT, "%.1f st (×%.2f)", v, Math.pow(2, v / 12))
                                             : String.format(Locale.ROOT, "%.1f st %s", v, noteName(110 * Math.pow(2, v / 12)).split(" ")[0]);
            case "cutoff" -> String.format(Locale.ROOT, "%.0f Hz", 40 * Math.pow(250, v));
            default -> String.format(Locale.ROOT, "%.2f", v);
        };
    }

    /** Over everything paintComponent draws: the hint line, a browser drag's drop marker and the F1 sheet. */
    @Override public void paint(Graphics g0) {
        try { super.paint(g0); }
        catch (RuntimeException e) {   // a view that can't be drawn leaves its old picture up while the mouse works the new one (2026-12-21): back to the timeline
            if (inRoll() || stepsOn) { rollTrack = -1; stepsOn = false; dragMode = DR_NONE; toast("that view could not be drawn, so it was closed: " + e); repaint(); }
            throw e;
        }
        Graphics2D g = (Graphics2D) g0;
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int w = getWidth(), h = getHeight();
        String di = dragInst;
        Point dp = dragInstAt;
        if (di != null && dp != null && !benchOn && !inRoll() && !inSteps() && dp.x >= tlX() && dp.y >= tracksY() && dp.y < tracksY() + tracksH()) {
            int tr = Math.max(0, Math.min(nTracks - 1, trackAt(dp.y)));
            double t = tOf(dp.x), gs = gridS(gridIdx) > 0 && snapOn && hasTempo() ? gridS(gridIdx) : 0;
            if (gs > 0) t = Math.floor(t / gs + 1e-6) * gs;
            int x = xOf(t), y = laneY(tr);
            g.setColor(new Color(90, 255, 190, 60));
            g.fillRect(x, y + 2, 60, trackH() - 4);
            g.setColor(new Color(90, 255, 190));
            g.drawRect(x, y + 2, 60, trackH() - 4);
            g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            g.drawString(di, x + 4, y + 15);
        }
        paintHintBar(g, w, h);
        if (keySheetOn) paintKeySheet(g, w, h);
        if (searchOn) paintSearch(g);
    }

    @Override protected void paintComponent(Graphics g0) {
        super.paintComponent(g0);
        Graphics2D g = (Graphics2D) g0;
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        int w = getWidth(), h = getHeight();
        g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        double end;
        synchronized (lock) { end = timelineEnd(clips); }

        // ---- top bar
        g.setColor(new Color(90, 255, 190));
        g.drawString(benchOn ? "SynthLab SFX · bench (H: timeline)" + (family != null ? " · " + family + (unsaved || benchDirty ? "*  unsaved: S saves, shift+O reverts" : "") : "") : "SynthLab SFX · workspace" + (lastStampName != null ? " (" + lastStampName + ")" : ""), 14, 24);
        g.setColor(Color.GRAY);
        VideoRef vid = video;
        String tp = benchOn
                ? String.format(Locale.ROOT, "%6.1fs   %s   root %s   %s", playPos, benchPlaying ? "▶ " : "‖ ", noteName(rootHz),
                                keyOff != 0 ? String.format(Locale.ROOT, "KEY %+.0f (%s)  ", keyOff, noteName(rootHz * Math.pow(2, keyOff / 12))) : "")
                : (vid != null && vid.frames > 0 ? String.format(Locale.ROOT, "frame %d   ", vid.frameAt(playPos)) : "")
                + (hasTempo() ? String.format(Locale.ROOT, "%s · %s bpm %d/%d · %s%s   ", barBeat(playPos), fmtNum(Math.round(bpm * 100) / 100.0),
                        meterNum, meterDen, gridName(snapOn ? gridIdx : 0), metronome ? "  click" : "") : "")
                + String.format(Locale.ROOT, "%6.2fs / %.2fs   %s%s%s%s%s",
                playPos, end, playing ? "▶ " : "‖ ", loopOn ? (loopRegion() ? "loop region " : "loop ") : "", snapOn && !hasTempo() ? "snap " : "",
                "root " + noteName(rootHz) + "   " + (keyOff != 0 ? String.format(Locale.ROOT, "KEY %+.0f (%s)  ", keyOff, noteName(rootHz * Math.pow(2, keyOff / 12))) : ""),
                "");
        if (monoOut) tp = "MONO   " + tp;
        if (!benchOn && masterAB != 0) tp = "COMPARING: " + (masterAB == 1 ? "master" : "old curve") + "   " + tp;
        if (!benchOn && soloMask != 0) tp = "SOLO   " + tp;
        if (!benchOn && cacheProg >= 0) tp = String.format(Locale.ROOT, "rendering %.0f%%   ", 100 * cacheProg) + tp;
        else if (!benchOn && cacheValid()) tp = "RENDERED   " + tp;
        boolean clipping = System.currentTimeMillis() - clipAt < 1000, xrun = System.currentTimeMillis() - xrunAt < 1000;
        if (xrun) { tp = "XRUN — audio dropped out (buffer ran dry)   " + tp; g.setColor(new Color(255, 160, 60)); }
        if (clipping) { tp = "SAT — mix over 0 dB, the limiter is squashing it   " + tp; g.setColor(new Color(255, 80, 80)); }
        g.drawString(tp, w - g.getFontMetrics().stringWidth(tp) - 14, 24);

        // ---- palette + action buttons
        g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        if (jamOn && !benchOn) paintJamBar(g, w);
        else if (inRoll()) paintRollBar(g);
        else if (!benchOn) paintTopBar(g);
        else for (int i = 0; i < PALETTE.length; i++) {
            Rectangle r = palRect(i);
            Color tc = TYPE_COLORS[PALETTE[i].type()];
            g.setColor(new Color(tc.getRed(), tc.getGreen(), tc.getBlue(), 34));
            g.fillRect(r.x, r.y, r.width, r.height);
            g.setColor(new Color(tc.getRed(), tc.getGreen(), tc.getBlue(), 150));
            g.drawRect(r.x, r.y, r.width, r.height);
            String lb = i < 10 ? (i + 1) % 10 + " " + PALETTE[i].label() : PALETTE[i].label();   // the number keys reach the first ten
            g.drawString(lb, r.x + (r.width - g.getFontMetrics().stringWidth(lb)) / 2, r.y + 16);
        }
        g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        String[] acts = jamOn && !benchOn ? new String[0] : actions();
        for (int i = 0; i < acts.length; i++) {
            Rectangle r = actRect(i);
            g.setColor(new Color(40, 40, 40));
            g.fillRect(r.x, r.y, r.width, r.height);
            g.setColor(Color.GRAY);
            g.drawRect(r.x, r.y, r.width, r.height);
            g.drawString(acts[i], r.x + (r.width - g.getFontMetrics().stringWidth(acts[i])) / 2, r.y + 17);
        }

        if (benchOn) paintBench(g, w);
        else {
        paintMixMeter(g);
        // ---- ruler
        g.setColor(new Color(60, 60, 60));
        g.drawLine(tlX(), videoY() - 2, w - 12, videoY() - 2);
        if (hasTempo()) paintBeatRuler(g, w);
        else {
        double[] steps = {0.05, 0.1, 0.25, 0.5, 1, 2, 5};
        double step = 5;
        for (double s : steps) if (s * pps >= 55) { step = s; break; }
        for (double t = Math.ceil(scroll / step) * step; ; t += step) {
            int x = xOf(t);
            if (x > w - 12) break;
            g.setColor(new Color(60, 60, 60));
            g.drawLine(x, rulerY() + 8, x, tracksY() + tracksH());
            g.setColor(Color.GRAY);
            g.drawString(step >= 1 ? String.format(Locale.ROOT, "%.0fs", t)
                                   : String.format(Locale.ROOT, "%.2f", t), x + 3, rulerY() + 12);
        }
        }
        paintLoopBand(g, w);

        // ---- video lane: filmstrip anchored to the video's start
        if (vid != null) {
            int y = videoY();
            g.setColor(new Color(12, 12, 20));
            g.fillRect(tlX(), y, w - 12 - tlX(), VIDEO_H);
            g.setColor(Color.GRAY);
            g.drawString("vid", 20, y + 22);
            g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 10));
            g.drawString("ctrl-drag", 6, y + 38);
            g.drawString("to move", 6, y + 50);
            g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
            Shape clip0 = g.getClip();
            g.clipRect(tlX(), y, w - 12 - tlX(), VIDEO_H);
            if (vid.frames > 0) {
                int x0 = xOf(vid.start), x1 = xOf(vid.start + vid.dur());
                int tw = vid.thumbW;
                for (int k = Math.max(0, (tlX() - x0) / tw); ; k++) {
                    int x = x0 + k * tw;
                    if (x >= x1 || x > w - 12) break;
                    BufferedImage t = vid.thumb((int) Math.floor(k * tw / pps * vid.fps + 1e-6));
                    if (t != null) g.drawImage(t, x, y + 4, null);
                    g.setColor(new Color(0, 0, 0, 120));
                    g.drawLine(x, y + 4, x, y + 4 + THUMB_H);
                }
                g.setColor(new Color(170, 190, 255, 160));
                g.drawRect(x0, y + 2, x1 - x0, VIDEO_H - 4);
            } else {
                g.setColor(Color.GRAY);
                g.drawString(vid.path.getFileName() + " — " + vid.status, tlX() + 8, y + 34);
            }
            g.setClip(clip0);
        }

        if (inRoll()) paintRoll(g, w);
        else if (inSteps()) paintSteps(g, w);
        else {
        // ---- tracks (the lanes shown; a bar at the numbers' edge says where they sit among all nTracks)
        curvesChanged();
        clampTrackScroll();
        if (visTracks() < nTracks) {
            int sh = tracksH(), bh = Math.max(12, sh * visTracks() / nTracks), by = tracksY() + sh * trackScroll / nTracks;
            g.setColor(new Color(45, 45, 45)); g.fillRect(tlX() - 4, tracksY(), 3, sh);
            g.setColor(new Color(120, 120, 120)); g.fillRect(tlX() - 4, by, 3, bh);
        }
        for (int tr = trackScroll; tr < trackScroll + visTracks(); tr++) {
            int y = laneY(tr);
            g.setColor(tr % 2 == 0 ? new Color(16, 16, 16) : new Color(23, 23, 23));
            g.fillRect(tlX(), y, w - 12 - tlX(), stripBottom(tr) - y);
            paintHead(g, tr);
        }

        paintGridLines(g, w);

        // ---- clips (clipped to the track area: they may hang off the left of 0)
        Shape clipArea = g.getClip();
        g.clipRect(tlX(), tracksY(), w - 12 - tlX(), tracksH());
        // drawn from a copy of the list, outside the lock: the audio thread takes the lock every block (5.8 ms), and a
        // frame of waveforms painted while holding it starved the audio into dropouts
        List<Clip> shown;
        synchronized (lock) { shown = new ArrayList<>(clips); }
        // a drum hit's layers lie stacked: one label for the hit (the drum's short name), on its longest layer
        HashMap<String, Clip> hitLabel = new HashMap<>();
        for (Clip c : shown) {
            String dh = instOf(c) != null ? drumHead(c.name) : null;
            if (dh != null) hitLabel.merge(dh + "@" + c.track + "@" + Math.round(c.start * 1e4), c, (a, b) -> b.dur > a.dur ? b : a);
        }
        Set<Clip> selSet = new HashSet<>(selection());
        // where the next clip on each track starts: a label stops there, so stacked or overlapping clips don't print
        // their names over each other
        HashMap<Integer, double[]> starts = new HashMap<>();
        for (int tr = 0; tr < TRACKS; tr++) { final int t0 = tr; starts.put(tr, shown.stream().filter(c -> c.track == t0).mapToDouble(c -> c.start).sorted().distinct().toArray()); }
        for (Clip c : shown) {
            if (!laneShown(c.track)) continue;
            Rectangle r = clipRect(c);
            if (r.x + r.width < tlX() || r.x > w - 12) continue;
            Color tc = TYPE_COLORS[c.type];
            boolean isSel = selSet.contains(c);
            g.setColor(new Color(tc.getRed(), tc.getGreen(), tc.getBlue(), !heard(c.track) ? 40 : isSel ? 120 : 70));
            int arc = Math.min(8, Math.min(r.width, r.height) / 2);
            g.fillRoundRect(r.x, r.y, r.width, r.height, arc, arc);
            if (sampled(c) && r.width > 12 && r.height > 12) drawWave(g, c, r, tc, w);
            g.setColor(isSel ? Color.WHITE : new Color(tc.getRed(), tc.getGreen(), tc.getBlue(), 200));
            g.drawRoundRect(r.x, r.y, r.width, r.height, arc, arc);
            if (c.vlink) {   // linked to the video: a lane-blue left edge
                g.setColor(new Color(170, 190, 255, 220));
                g.fillRect(r.x + 1, r.y + 1, 3, r.height - 1);
            }
            if (instOf(c) != null && r.height > 20) {   // an instrument's note: a pitch tick, high notes higher in the clip
                double u = Math.max(0, Math.min(1, (c.p[P_PITCH] + 36) / 84.0));
                int yy = r.y + r.height - 4 - (int) (u * (r.height - 22));
                g.setColor(new Color(tc.getRed(), tc.getGreen(), tc.getBlue(), 230));
                g.fillRect(r.x + 2, yy, Math.max(2, Math.min(r.width - 4, 14)), 2);
            }
            if (r.x + r.width - Math.max(r.x, tlX()) > 34 && r.height >= 11) {
                boolean slim = r.height < 20;
                if (slim) g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, Math.max(8, Math.min(11, r.height - 3))));
                g.setColor(isSel ? Color.WHITE : Color.LIGHT_GRAY);
                Shape clip0 = g.getClip();
                double[] st = starts.get(c.track);
                int nxi = Arrays.binarySearch(st, c.start + 1e-6);
                nxi = nxi < 0 ? -nxi - 1 : nxi;
                int labelW = r.width - 4;
                if (nxi < st.length) labelW = Math.min(labelW, Math.max(0, xOf(st[nxi]) - r.x - 4));
                g.clipRect(r.x + 2, r.y, labelW, r.height);
                boolean note = instOf(c) != null;
                String dh = note ? drumHead(c.name) : null;
                String lb = dh == null ? (note ? c.name + " " + noteLabel(c) : c.name)
                        : hitLabel.get(dh + "@" + c.track + "@" + Math.round(c.start * 1e4)) != c ? ""
                        : shortDrum(dh.equals(c.name) || insts.get(dh) == null ? c.name : dh) + (c.type == NOISE || c.type == ARC ? "" : " " + noteLabel(c));
                g.drawString(lb, Math.max(r.x + (slim ? 3 : 6), tlX() + 4), slim ? r.y + (r.height + g.getFont().getSize()) / 2 - 1 : r.y + 16);
                g.setClip(clip0);
                if (slim) g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
            }
        }
        paintCurves(g, w);
        for (Clip c : pendingClips()) {   // recorded, joining as the loop comes round
            if (!laneShown(c.track)) continue;
            Rectangle r = clipRect(c);
            Color tc = TYPE_COLORS[c.type];
            g.setColor(new Color(tc.getRed(), tc.getGreen(), tc.getBlue(), 150));
            g.drawRoundRect(r.x, r.y, r.width, r.height, Math.min(8, r.height / 2), Math.min(8, r.height / 2));
        }
        g.setClip(clipArea);
        }   // end of the tracks (the piano roll draws its own)

        if (dragMode == DR_BOX) {   // the selection box, drawn as what it will take: whole lanes, its sides on the grid
            double[] b = boxSpan();
            int xa = Math.max(tlX(), xOf(b[0])), xb = Math.min(w - 12, xOf(b[1]));
            int ya = Math.max(tracksY(), laneY((int) b[2])), yb = Math.min(tracksY() + tracksH(), stripBottom((int) b[3]));
            if (xb > xa && yb > ya) {
                g.setColor(new Color(255, 255, 255, 25));
                g.fillRect(xa, ya, xb - xa, yb - ya);
                g.setColor(new Color(255, 255, 255, 140));
                g.drawRect(xa, ya, xb - xa, yb - ya);
                String lb = (hasTempo() ? barBeat(Math.max(0, b[0])) + " – " + barBeat(Math.max(0, b[1])) + " (" + beatsLen(b[1] - Math.max(0, b[0])) + ")"
                                        : String.format(Locale.ROOT, "%.2fs – %.2fs", Math.max(0, b[0]), b[1]))
                        + " · track" + (b[2] == b[3] ? " " + ((int) b[2] + 1) : "s " + ((int) b[2] + 1) + "–" + ((int) b[3] + 1))
                        + " · " + (boxTakes() == BOX_CLIPS ? "clips" : boxTakes() == BOX_CURVES ? "curves" : "clips and curves") + (boxByStart() ? " starting in it (alt: touching it)" : " touching it");
                g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
                int lw = g.getFontMetrics().stringWidth(lb), lx = Math.max(tlX() + 2, Math.min(w - 14 - lw, xa + 4)), ly = tracksY() - 3;
                g.setColor(new Color(0, 0, 0, 215)); g.fillRect(lx - 3, ly - 11, lw + 6, 14);
                g.setColor(Color.WHITE); g.drawString(lb, lx, ly);
                g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
            }
        }

        // ---- markers: flags on the ruler's second row, guide lines down the tracks
        for (Marker m : markers) {
            int x = xOf(m.t);
            if (x < tlX() || x > w - 12) continue;
            g.setColor(new Color(255, 220, 80, 70));
            g.drawLine(x, rulerY() + 18, x, panelY() - 6);
            g.setColor(new Color(255, 220, 80));
            g.fillPolygon(new int[]{x, x + 6, x}, new int[]{rulerY() + 16, rulerY() + 20, rulerY() + 24}, 3);
            g.drawString(m.name, x + 8, rulerY() + 26);
        }

        // ---- playhead (the seeker)
        int px = xOf(playPos);
        if (px >= tlX() && px <= w - 12) {
            g.setColor(new Color(255, 90, 90));
            g.drawLine(px, rulerY(), px, panelY() - 6);
            g.fillPolygon(new int[]{px - 5, px + 5, px}, new int[]{rulerY(), rulerY(), rulerY() + 7}, 3);
        }
        }   // end of the timeline view

        // ---- parameter panel
        g.setColor(new Color(40, 40, 40));
        g.drawLine(0, panelY() - 2, w, panelY() - 2);
        List<Clip> dview = drumView();
        if (dview != null) paintDrumStrip(g, dview);
        else if (sel != null) {
            Color tc = TYPE_COLORS[sel.type];
            g.setColor(tc);
            g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
            String pinfo = "";
            if (sampled(sel)) {
                double hz = clipHz(sel);   // also kicks off the analysis for plain sample / choir clips
                Partials pa = PARTS.get(partKey(sel));
                if (pa == null) pinfo = "   analysing…";
                else pinfo = (sel.type == PARTIALS ? "   " + pa.nTracks + " partials" : "")
                           + (hz > 0 ? String.format(Locale.ROOT, "   ~%.0f Hz = %s%s", hz, noteName(hz),
                                        pa.share < 0.2 ? String.format(Locale.ROOT, " (faint: %.0f%% sines)", 100 * pa.share) : "")
                                     : "   no clear pitch");
            } else pinfo = "   " + noteName(clipHz(sel));
            if (benchOn && selSpell != null)
                g.drawString(String.format(Locale.ROOT, "%s  (%s)   spell %s · layer %s — TARGET values at lock%s   %s   key: %s   —  white ticks: where the blend sits now",
                        sel.name, TYPE_NAMES[sel.type], selSpell.id, sel.id, bench.byId(sel.id) != null ? " (shared with the palette)" : " (this spell only)",
                        sel.on != ON_NONE ? String.format(Locale.ROOT, "one-shot %.2fs on %s", sel.dur, ON_NAMES[sel.on]) : "endless", KEY_NAMES[sel.keyed]), 14, panelY() + 16);
            else if (benchOn)
                g.drawString(String.format(Locale.ROOT, "%s  (%s)   layer %s   %s%s   key: %s   —  P %s · right-click a slider: range / bind",
                        sel.name, TYPE_NAMES[sel.type], sel.id,
                        sel.on != ON_NONE ? String.format(Locale.ROOT, "one-shot %.2fs on %s", sel.dur, ON_NAMES[sel.on]) : "endless",
                        pinfo, KEY_NAMES[sel.keyed], sel.on != ON_NONE ? "fires it" : "solos it"), 14, panelY() + 16);
            else paintTimelineHeader(g, pinfo);
            Clip live = benchOn ? liveRef(sel, selSpell) : sel;   // a spell layer's ticks and marks come from the palette layer it blends into
            double[] smod = benchOn ? live.mod : null;
            for (int i = 0; i < sel.p.length; i++) {
                if (i == sliderless(sel)) continue;
                PSpec s = spec(sel.type, i);
                Rectangle r = paramRect(sel, i);
                boolean dim = inert(sel, i) != null;
                g.setColor(dim ? new Color(78, 78, 78) : Color.GRAY);
                g.drawString(label(s), r.x - 92, r.y + 11);
                if (curveOn(sel, i)) { g.setColor(new Color(255, 120, 220)); g.drawString("~", r.x - 101, r.y + 11); g.setColor(dim ? new Color(78, 78, 78) : Color.GRAY); }   // a curve moves this param
                g.drawRect(r.x, r.y, r.width, r.height);
                double u = (sel.p[i] - s.min()) / (s.max() - s.min());
                g.setColor(new Color(tc.getRed(), tc.getGreen(), tc.getBlue(), 170));
                g.fillRect(r.x + 1, r.y + 1, (int) (u * (r.width - 2)), r.height - 1);
                Clip sin = instOf(sel);
                if (sin != null && i != P_PITCH && overrides(sel, sin, i)) {   // this note's own value: an orange dot, and the instrument's as a tick
                    g.setColor(new Color(255, 160, 60));
                    g.fillOval(r.x - 9, r.y + 4, 5, 5);
                    double ui = Math.max(0, Math.min(1, (sin.p[i] - s.min()) / (s.max() - s.min())));
                    int xi = r.x + 1 + (int) (ui * (r.width - 2));
                    g.drawLine(xi, r.y - 2, xi, r.y + r.height + 2);
                }
                if (benchOn) {
                    // authoring marks: the range that sounded good (yellow brackets under the bar),
                    // a dot for a bound param, and the live modulated value as a white tick
                    double[] rg = live.range != null ? live.range.get(i) : null;
                    if (rg != null) {
                        g.setColor(new Color(255, 220, 80));
                        int x0 = r.x + 1 + (int) ((rg[0] - s.min()) / (s.max() - s.min()) * (r.width - 2));
                        int x1 = r.x + 1 + (int) ((rg[1] - s.min()) / (s.max() - s.min()) * (r.width - 2));
                        g.drawLine(x0, r.y + r.height + 1, x1, r.y + r.height + 1);
                        g.drawLine(x0, r.y + r.height - 1, x0, r.y + r.height + 3);
                        g.drawLine(x1, r.y + r.height - 1, x1, r.y + r.height + 3);
                    }
                    List<Bind> lb = bindsOn(live, i);
                    boolean bound = lb.stream().anyMatch(this::bindLive);
                    if (!lb.isEmpty()) {
                        Color bc = bound ? new Color(120, 200, 255) : new Color(90, 90, 90);   // grey: every bind on it is switched off
                        g.setColor(bc); g.fillOval(r.x - 9, r.y + 4, 5, 5);
                        // the bind table's row numbers, at the left end of the bar: black over the fill, the dot's colour past it
                        String rs = bindRows(live, i);
                        Font pf = g.getFont();
                        g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 10));
                        int fx0 = r.x + 1 + (int) (u * (r.width - 2));
                        Shape sc0 = g.getClip();
                        g.clipRect(r.x, r.y - 2, fx0 - r.x, r.height + 4);
                        g.setColor(Color.BLACK);
                        g.drawString(rs, r.x + 3, r.y + 10);
                        g.setClip(sc0);
                        g.clipRect(fx0, r.y - 2, r.x + r.width - fx0, r.height + 4);
                        g.setColor(bc);
                        g.drawString(rs, r.x + 3, r.y + 10);
                        g.setClip(sc0);
                        g.setFont(pf);
                    }
                    if ((bound || selSpell != null) && smod != null && benchPlaying && i < smod.length) {
                        {
                            double ue = Math.max(0, Math.min(1, (live.p[i] + smod[i] - s.min()) / (s.max() - s.min())));
                            int xe = r.x + 1 + (int) (ue * (r.width - 2));
                            g.setColor(Color.WHITE);
                            g.drawLine(xe, r.y - 2, xe, r.y + r.height + 2);
                        }
                    }
                }
                // value lives inside the bar so long readouts can't collide with the next column's label;
                // drawn in two clipped passes so the part over the fill is black and the rest stays light
                String vs = fmtVal(sel, i);
                int vx = r.x + r.width - g.getFontMetrics().stringWidth(vs) - 4, fx = r.x + 1 + (int) (u * (r.width - 2));
                Shape sc = g.getClip();
                g.clipRect(r.x, r.y - 2, fx - r.x, r.height + 4);
                g.setColor(Color.BLACK);
                g.drawString(vs, vx, r.y + 11);
                g.setClip(sc);
                g.clipRect(fx, r.y - 2, r.x + r.width - fx + 4, r.height + 4);
                g.setColor(Color.LIGHT_GRAY);
                g.drawString(vs, vx, r.y + 11);
                g.setClip(sc);
            }
            paintAmpColumn(g);
        } else {
            g.setColor(Color.GRAY);
            g.drawString(benchOn ? "no layer selected — click a row, or add with the palette / keys 1-9, W import, A browser"
                                 : !laneSel().isEmpty() ? curves(laneSel().size()) + " picked — drag to move, edges resize, X splits, D repeats; the shape is in the shapes panel (Y)"
                                 : "no clip selected — click one, or add one: the hotbar's keys 1-9 and the primitives land at the playhead, Q browses instruments", 14, panelY() + 16);
        }

        if (rollTallOn() || paramFoldOn()) return;   // the roll (or the lanes) has the rest: only the panel's title line shows under it (` brings the panel back)

        // ---- little Lissajous, because it would be wrong to lose it
        drawScope(g, w - 105, sel != null && sliderCount(sel) > 3 * SLIDER_ROWS ? panelY() + 30 + SLIDER_ROWS * 22 - 86 : panelY() + 88, 82);   // under a fourth slider column

    }

    /** Sample clips show their waveform, mapped through the clip's playback
     *  rate, so where the recording actually ends inside the clip is visible. */
    void drawWave(Graphics2D g, Clip c, Rectangle r, Color tc, int w) {
        float[] pk = peaks(c.file);
        if (pk.length == 0) return;
        long n = (long) pk.length * PBIN;
        boolean loop = looping(c);
        double base = c.p[startIdx(c.type)] * n;
        double rate = c.p[speedIdx(c.type)] * (keepLen(c) ? 1 : Math.pow(2, c.p[P_PITCH] / 12.0));
        double spp = SR * rate / pps;   // source samples per pixel
        int mid = r.y + r.height / 2, hh = r.height / 2 - 3;
        g.setColor(new Color(tc.getRed(), tc.getGreen(), tc.getBlue(), 150));
        int xa = Math.max(r.x + 1, tlX()), xb = Math.min(r.x + r.width - 1, w - 12);
        for (int x = xa; x < xb; x++) {
            double p0 = base + (x - r.x) * spp;
            if (!loop && p0 >= n) break;
            int b0 = (int) (p0 / PBIN), b1 = Math.max(b0 + 1, (int) ((p0 + spp) / PBIN));
            float m = 0;
            for (int b = b0; b < b1; b++) {
                int bi = loop ? b % pk.length : b;
                if (bi >= pk.length) break;
                m = Math.max(m, pk[bi]);
            }
            int hgt = (int) (m * hh);
            g.fillRect(x, mid - hgt, 1, 2 * hgt + 1);   // one-pixel columns as plain fills: antialiased lines here cost most of the frame
        }
    }

    void drawScope(Graphics2D g, int cx, int cy, int size) {
        int pos = scopePos;
        for (int i = 0; i < scopeL.length - 2; i += 2) {
            int idx = (pos + i) % scopeL.length, idx2 = (idx + 1) % scopeL.length;
            float age = i / (float) scopeL.length;
            g.setColor(new Color(90, 255, 190, (int) (age * age * 150) + 6));
            g.drawLine(cx + (int) (scopeL[idx] * size), cy - (int) (scopeR[idx] * size),
                       cx + (int) (scopeL[idx2] * size), cy - (int) (scopeR[idx2] * size));
        }
    }

    // =====================================================================
    // The shapes panel (Y): the selected clip's envelopes and filters as pictures you can drag, and the control
    // curves: breakpoint shapes sent to any continuous param (Curve), on a clip in its own time or, as a lane, on a
    // track in timeline time. Everything here writes through the same paths the sliders use, so undo, instruments
    // and the bench behave as they do there.
    // =====================================================================
    final ArrayList<Curve.Lane> lanes = new ArrayList<>();
    final Engine scratchEng = new Engine();   // never plays: the shapes panel draws an osc clip's wave with its generator
    ShapePanel shapes;
    boolean shapesOn = true;   // remembered in lab.cfg
    void toggleShapes() { showShapes(!shapesOn); }
    void showShapes(boolean on) {
        if (frame == null) return;
        if (shapes == null) shapes = new ShapePanel(this);
        if (on == shapesOn && on == (shapes.getParent() != null)) return;
        dock(shapes, on);
        shapesOn = on;
        saveCfg();
        requestFocusInWindow();
    }
    /** The clip whose curves play: on the bench a spell's layer blends into the palette's, and that one sounds. */
    Clip curveOwner(Clip c) { return benchOn ? liveRef(c, selSpell) : c; }
    boolean curveOn(Clip c, int i) {
        Curve[] cv = curveOwner(c).curves;
        if (cv != null) for (Curve u : cv) if (u.paramIdx(c.type) == i) return true;
        Curve.Lane[] ln = c.lanes;
        if (ln != null) for (Curve.Lane l : ln) if (l.curve.paramIdx(c.type) == i) return true;
        return false;
    }
    /** Swaps a clip's curves for a new set (curves are never changed in place). A note's curves go where its slider
     *  edits go (shift+I): to its instrument, and so to every note that plays the instrument's curves; or to the note
     *  alone, which then has its own (and keeps getting its own edits whatever the mode, until it is reset: a stray
     *  drag must not hand one note's phrasing to the whole instrument). Other selected clips of the type take them too. */
    void setCurves(Clip c, Curve[] nw) {
        if (nw != null && nw.length == 0) nw = null;
        if (benchOn) { curveOwner(c).curves = nw; c.curves = nw; markEdit(); return; }
        Clip in = instOf(c);
        if (in != null && editInst && !ownCurves(c)) {   // to the instrument: every note that follows it moves, a note with its own keeps them
            Curve[] old = in.curves;
            in.curves = nw;
            for (Clip n : notesOf(in)) if (SfxFormat.sameCurves(n.curves, old)) n.curves = nw;
        }
        for (Clip x : selection()) if (x.type == c.type) x.curves = nw;
        c.curves = nw;
        markEdit();
    }
    /** A note whose curves are not its instrument's (edited after shift+I: phrasing of its own). */
    boolean ownCurves(Clip c) { Clip in = benchOn || c == null ? null : instOf(c); return in != null && !SfxFormat.sameCurves(c.curves, in.curves); }
    /** The selected notes go back to their instruments' curves. */
    void resetCurves() {
        pushUndo("");
        int n = 0;
        for (Clip x : selection()) { Clip in = instOf(x); if (in != null && !SfxFormat.sameCurves(x.curves, in.curves)) { x.curves = in.curves; n++; } }
        markEdit();
        toast(n + (n == 1 ? " note plays" : " notes play") + " the instrument's curves again");
    }
    /** The instrument takes the selected note's curves: every note that followed the instrument follows. */
    void pushCurves(Clip c) {
        Clip in = instOf(c);
        if (in == null) return;
        pushUndo("");
        Curve[] old = in.curves, nw = c.curves;
        in.curves = nw;
        int n = 0;
        for (Clip x : notesOf(in)) if (SfxFormat.sameCurves(x.curves, old)) { x.curves = nw; n++; }
        markEdit();
        toast(in.name + " takes this note's curves (" + n + " notes follow)");
    }
    /** A value from the shapes panel into the selected clip's param, as a slider drag would write it. */
    void shapeSet(int i, double val) {
        if (sel == null || i < 0 || i >= sel.p.length) return;
        PSpec s = spec(sel.type, i);
        val = Math.max(s.min(), Math.min(s.max(), val));
        if (discrete(sel.type, i)) val = Math.round(val);
        if (sel.p[i] == val) return;
        commitPending();
        if (benchOn) { sel.p[i] = val; markEdit(); } else writeParam(sel, i, val);
    }
    /** The level envelope and the mod envelope of a clip's params at clip time lt: the engine's arithmetic (Engine.clipSample). */
    static void envAt(double[] p, double lt, double dur, double[] out) {
        int lb = p.length - N_TAIL;
        double env = 1;
        if (p[P_ATT] > 1e-4) env = Math.min(1, lt / p[P_ATT]);
        double atk = env;
        if (p[P_REL] > 1e-4) env = Math.min(env, (dur - lt) / p[P_REL]);
        env = Math.max(0, env);
        double dec = p[lb + 17];
        if (dec > 1e-4) { double past = lt - Math.max(0, p[P_ATT]); if (past > 0) { double sus = p[lb + 18]; env *= sus + (1 - sus) * Math.exp(-past / dec); } }
        if (p[lb + 5] != 0) env = Math.pow(env, Math.pow(8, p[lb + 5]));
        double mdec = p[lb + 21], menv = env;
        if (mdec > 1e-4) menv = atk * Math.exp(-Math.max(0, lt - Math.max(0, p[P_ATT])) / mdec);
        out[0] = env; out[1] = menv;
    }
    /** The gain of one state-variable filter (mode 0 LP, 1 BP, 2 HP, 3 notch) at f Hz: the ideal two-pole response. */
    static double svfGain(int mode, double fc, double res, double f) {
        double w = f / fc, q1 = 1.0 / (0.5 + 7.5 * res);
        double den = Math.sqrt((1 - w * w) * (1 - w * w) + q1 * w * q1 * w);
        if (den < 1e-9) den = 1e-9;
        return (mode == 0 ? 1 : mode == 1 ? w : mode == 2 ? w * w : Math.abs(1 - w * w)) / den;
    }

    static class ShapePanel extends JPanel {
        static final int W = 348, PAD = 12, GW = W - 2 * PAD;
        static final Color DIMC = new Color(110, 110, 110), MODC = new Color(110, 200, 255), CRVC = new Color(255, 120, 220), F2C = new Color(255, 190, 90);
        static final Font F12 = new Font(Font.MONOSPACED, Font.PLAIN, 12), F11 = new Font(Font.MONOSPACED, Font.PLAIN, 11);
        static final String[] INTERP = {"lines", "smooth", "steps"};
        final SfxLab lab;
        boolean laneMode;                 // the curve list shows the project's lanes, not the clip's curves
        int cur = 0;                      // which curve / lane of the list is in the editor
        int drag = 0, dragPt = -1; double dragV0; int dragX0, dragY0; boolean dragged;
        static final int D_NONE = 0, D_ATT = 1, D_DEC = 2, D_REL = 3, D_MOD = 4, D_F1 = 5, D_F2 = 6, D_POINT = 7, D_DEPTH = 8, D_PHASE = 9;
        String hint = "";
        final ArrayList<Object[]> hits = new ArrayList<>();   // {Rectangle, Runnable}: what a click does, rebuilt every paint
        // the list scrolls in what room the editor under it leaves (2026-12-22: 42 lanes used to push the editor off the window)
        boolean laneAll;                  // lanes: list every one, though some are picked on the timeline (else only those)
        boolean laneAuto;                 // laneMode came from picking a curve on the timeline: picking a clip goes back
        /** A curve picked on the timeline: the editor shows it. */
        void showLane(Curve.Lane l) { if (!laneMode) { laneMode = true; laneAuto = true; } laneAll = false; cur = Math.max(0, lab.lanes.indexOf(l)); shownCur = -1; repaint(); }
        void showClip() { if (laneAuto) { laneMode = laneAuto = false; cur = 0; repaint(); } }
        boolean picked() { return laneMode && !lab.laneSel().isEmpty(); }
        boolean laneHere;                 // lanes: list only those over the selected clip
        int listTop = 0, listRows = 0, shownCur = -1;   // the first row shown, how many fit, and the curve last scrolled to
        static final int ROW_H = 16, UNDER_LIST = 288;  // UNDER_LIST: the settings, a full-height editor and the hint
        Rectangle listR = new Rectangle();
        Rectangle oscR = new Rectangle();   // the oscillators' wave (osc clips; empty otherwise)
        Rectangle envR = new Rectangle(), filR = new Rectangle(), edR = new Rectangle(), depthR = new Rectangle();
        /** A graph's area for the mouse: a handle on its edge is half outside it. */
        static boolean in(Rectangle r, int x, int y) { return r.width > 0 && x >= r.x - 7 && x <= r.x + r.width + 7 && y >= r.y - 7 && y <= r.y + r.height + 7; }

        ShapePanel(SfxLab lab) {
            this.lab = lab;
            setPreferredSize(new Dimension(W, 100));
            setBackground(Color.BLACK);
            setFocusable(false);
            ToolTipManager.sharedInstance().registerComponent(this);
            MouseAdapter m = new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) { press(e); repaint(); }
                @Override public void mouseDragged(MouseEvent e) { dragTo(e); repaint(); }
                @Override public void mouseReleased(MouseEvent e) { drag = D_NONE; dragPt = -1; lab.depthFrom = null; lab.pendingSnap = null; lab.pendingBench = null; lab.requestFocusInWindow(); repaint(); }
                @Override public void mouseMoved(MouseEvent e) { String h = hintAt(e.getX(), e.getY()); if (!h.equals(hint)) { hint = h; repaint(); } }
            };
            addMouseListener(m); addMouseMotionListener(m);
            addMouseWheelListener(e -> { if (listR.contains(e.getX(), e.getY())) { listTop += e.getWheelRotation() * 3; repaint(); } });   // clamped when painted
        }

        // ---- what is shown
        /** The curves or lanes listed: all of them, or with laneHere the lanes over the selected clip. */
        int[] listed() {
            int n = count(); Clip c = clip();
            if (picked() && !laneAll) { Set<Curve.Lane> ls = lab.laneSel(); return java.util.stream.IntStream.range(0, n).filter(k -> ls.contains(lab.lanes.get(k))).toArray(); }
            if (!laneMode || !laneHere || c == null) return java.util.stream.IntStream.range(0, n).toArray();
            return java.util.stream.IntStream.range(0, n).filter(k -> laneOver(lab.lanes.get(k), c)).toArray();
        }
        static boolean laneOver(Curve.Lane l, Clip c) { return (l.track < 0 || l.track == c.track) && l.start < c.end() - 1e-6 && l.end() > c.start + 1e-6; }
        Clip clip() { return lab.sel; }
        Curve[] clipCurves() { Clip c = clip(); if (c == null) return new Curve[0]; Curve[] cv = lab.curveOwner(c).curves; return cv == null ? new Curve[0] : cv; }
        int count() { return laneMode ? lab.lanes.size() : clipCurves().length; }
        Curve curve(int k) { return laneMode ? lab.lanes.get(k).curve : clipCurves()[k]; }
        Curve curCurve() { int n = count(); if (n == 0) return null; cur = Math.max(0, Math.min(n - 1, cur)); return curve(cur); }
        /** The seconds the envelope graph spans: the clip's length, or for an endless bench layer enough to show its shape. */
        double span(Clip c) {
            if (c.dur < ENDLESS / 2) return Math.max(0.01, c.dur);
            int lb = c.p.length - N_TAIL;
            return Math.max(1, Math.min(20, c.p[P_ATT] + 4 * Math.max(c.p[lb + 17], c.p[lb + 21]) + 0.5));
        }
        boolean modUsed(Clip c) {
            int lb = c.p.length - N_TAIL;
            return Math.abs(c.p[lb + 19]) >= 0.005 || c.type == TONE && c.p[NCOMMON + 5] > 1e-4 && c.p[lb + 20] > 0.005;
        }
        /** The spec of what a curve moves on the shown clip (null: volume, a chain, or no clip). */
        PSpec targetSpec(Curve u) {
            Clip c = clip();
            if (u.isVolume() || u.isChain()) return null;
            if (c != null && u.paramIdx(c.type) >= 0) return spec(c.type, u.paramIdx(c.type));
            for (int t = 0; t < TYPE_NAMES.length; t++) if (u.paramIdx(t) >= 0) return spec(t, u.paramIdx(t));
            return null;
        }
        double depthRange(Curve u) { PSpec s = targetSpec(u); return s == null ? 2 : s.max() - s.min(); }
        static String targetName(Curve u) {
            if (u.isVolume()) return "volume";
            if (u.isFader()) return "track fader";
            if (u.isChain()) return "curve " + (u.chainTo + 1) + "'s " + (u.chainKind == Curve.T_DEPTH ? "depth" : "speed");
            return LABELS.getOrDefault(u.target.replace('_', ' '), u.target.replace('_', ' '));
        }
        String lenName(Curve u) {
            if (u.len <= 0) return laneMode ? "the lane's length" : "the clip's length";
            String s = String.format(Locale.ROOT, "%.3f s", u.len);
            if (lab.hasTempo()) { double b = u.len / lab.beatS(); if (Math.abs(b * 8 - Math.rint(b * 8)) < 1e-3) b = Math.rint(b * 8) / 8; s += " (" + fmtNum(b) + " beat" + (b == 1 ? "" : "s") + ")"; }
            return s;
        }

        // ---- edits
        void put(int k, Curve nu) {
            if (laneMode) { lab.editLane(k, nu); lab.markEdit(); return; }
            Curve[] cv = clipCurves().clone();
            cv[k] = nu;
            lab.setCurves(clip(), cv);
        }
        void edit(String tag, java.util.function.UnaryOperator<Curve> f) {
            Curve u = curCurve();
            if (u == null) return;
            lab.pushUndo(tag);
            put(cur, f.apply(u));
        }
        void addCurve(String target) {
            Clip c = clip();
            Curve u = new Curve(target, 0, 0, false, Curve.LINEAR, new double[]{0, 1}, new double[]{1, 0});
            PSpec s = targetSpec(u);
            u = u.withDepth(s == null ? 0.5 : (s.max() - s.min()) * 0.25);
            lab.pushUndo("");
            if (laneMode) {
                Curve.Lane by = c == null && !lab.laneSel().isEmpty() && cur < lab.lanes.size() ? lab.lanes.get(cur) : null;   // beside the curve picked on the timeline
                double a = lab.loopRegion() ? lab.loopA : c != null ? c.start : by != null ? by.start : 0, b = lab.loopRegion() ? lab.loopB : c != null ? c.end() : by != null ? by.end() : Math.max(1, timelineEnd(lab.clips));
                lab.lanes.add(new Curve.Lane(c != null ? c.track : by != null ? by.track : -1, a, b - a, u.withPoints(new double[]{0, 1}, new double[]{0, 1})));
                cur = lab.lanes.size() - 1;
                if (by != null) lab.selectLanes(List.of(lab.lanes.get(cur)));
                lab.markEdit();
                lab.toast("lane on " + (lab.lanes.get(cur).track >= 0 ? "track " + (lab.lanes.get(cur).track + 1) : "every track") + (lab.loopRegion() ? " over the loop region" : c != null ? " over the selected clip's span" : "") + " — drag its points; its block is in the track's curve strip");
                return;
            }
            Curve[] cv = clipCurves();
            if (cv.length >= Curve.MAX) { lab.toast("a clip takes " + Curve.MAX + " curves"); return; }
            cv = Arrays.copyOf(cv, cv.length + 1);
            cv[cv.length - 1] = u;
            cur = cv.length - 1;
            lab.setCurves(c, cv);
        }
        void removeCur() {
            if (curCurve() == null) return;
            lab.pushUndo("");
            if (laneMode) { List<Curve.Lane> ls = lab.laneAlone ? List.of(lab.lanes.get(cur)) : lab.linked(lab.lanes.get(cur)); lab.lanes.removeAll(ls); lab.selLanes.removeAll(ls); lab.markEdit(); }
            else {
                // curves after the removed one move up a place: chains that pointed past it follow, chains onto it go
                Curve[] cv = clipCurves(); ArrayList<Curve> out = new ArrayList<>();
                for (int k = 0; k < cv.length; k++) {
                    if (k == cur) continue;
                    Curve u = cv[k];
                    if (u.isChain()) {
                        if (u.chainTo == cur) continue;
                        if (u.chainTo > cur) u = u.withTarget("c" + u.chainTo + "." + (u.chainKind == Curve.T_DEPTH ? "depth" : "rate"));
                    }
                    out.add(u);
                }
                lab.setCurves(clip(), out.toArray(new Curve[0]));
            }
            cur = Math.max(0, cur - 1);
        }
        void dupCur() {
            Curve u = curCurve();
            if (u == null) return;
            if (laneMode) { lab.pushUndo(""); Curve.Lane l = lab.lanes.get(cur); lab.lanes.add(l.linked(0)); cur = lab.lanes.size() - 1; if (!lab.laneSel().isEmpty()) lab.selectLanes(List.of(lab.lanes.get(cur))); lab.markEdit(); return; }
            Curve[] cv = clipCurves();
            if (cv.length >= Curve.MAX) { lab.toast("a clip takes " + Curve.MAX + " curves"); return; }
            if (u.isChain()) { lab.toast("a chained curve is not duplicated: it would have to move itself"); return; }
            lab.pushUndo("");
            cv = Arrays.copyOf(cv, cv.length + 1);
            cv[cv.length - 1] = u;
            cur = cv.length - 1;
            lab.setCurves(clip(), cv);
        }
        /** The targets menu: the params a curve may move (those of the clip, or of any type for a lane), the volume, and
         *  for a clip's curve the later curves it can chain onto. */
        void targetMenu(int x, int y, java.util.function.Consumer<String> pick, int forCurve) {
            JPopupMenu m = new JPopupMenu();
            Clip c = clip();
            m.add(item("volume  (multiplies the level: fades, swells, gates)", () -> pick.accept(Curve.VOLUME)));
            if (laneMode) m.add(item("track fader  (the track's volume AFTER its compressor and amp: a level drives those instead)", () -> pick.accept(Curve.FADER)));
            LinkedHashSet<String> names = new LinkedHashSet<>();
            if (!laneMode && c != null) { for (int i = 0; i < c.p.length; i++) if (Curve.curveTarget(c.type, i) >= 0) names.add(key(c.type, i)); }
            else {
                for (int i = 0; i < NCOMMON; i++) if (Curve.curveTarget(TONE, i) >= 0) names.add(key(TONE, i));
                for (int j = 0; j < N_TAIL; j++) { int i = tailIdx(TONE, j); if (Curve.curveTarget(TONE, i) >= 0) names.add(key(TONE, i)); }
                if (c != null) for (int i = NCOMMON; i < c.p.length - N_TAIL; i++) if (Curve.curveTarget(c.type, i) >= 0) names.add(key(c.type, i));
            }
            JMenu sub = null; int k = 0;
            for (String n : names) {
                if (k % 16 == 0) { sub = new SubMenu(k == 0 ? "a param" : "more params"); m.add(sub); }
                String shown = LABELS.getOrDefault(n.replace('_', ' '), n.replace('_', ' '));
                sub.add(item(shown, () -> pick.accept(n)));
                k++;
            }
            if (!laneMode && forCurve >= 0) {
                int n = clipCurves().length;
                for (int j = forCurve + 1; j < n; j++) {
                    final int jj = j;
                    m.add(item("curve " + (j + 1) + "'s depth  (" + targetName(curve(j)) + ")", () -> pick.accept("c" + (jj + 1) + ".depth")));
                    m.add(item("curve " + (j + 1) + "'s speed", () -> pick.accept("c" + (jj + 1) + ".rate")));
                }
                if (forCurve >= n - 1 && n > 0) { JMenuItem it = new JMenuItem("(a curve can drive the curves listed after it: add one below this to chain)"); it.setEnabled(false); m.add(it); }
            }
            pop(m, this, x, y);
        }
        void lengthMenu(int x, int y) {
            JPopupMenu m = new JPopupMenu();
            m.add(item(laneMode ? "the lane's whole length" : "the clip's whole length (stretches with it)", () -> edit("", u -> u.withLen(0))));
            if (lab.hasTempo()) {
                double b = lab.beatS();
                String[] nm = {"4 bars", "2 bars", "1 bar", "2 beats", "1 beat", "1/2 beat", "1/4 beat", "1/8 beat"};
                double[] ln = {4 * lab.barS(), 2 * lab.barS(), lab.barS(), 2 * b, b, b / 2, b / 4, b / 8};
                for (int i = 0; i < nm.length; i++) { final double l = ln[i]; m.add(item(nm[i] + String.format(Locale.ROOT, "  (%.3f s)", l), () -> edit("", u -> u.withLen(l)))); }
            } else for (double l : new double[]{0.05, 0.1, 0.25, 0.5, 1, 2, 4}) m.add(item(fmtNum(l) + " s", () -> edit("", u -> u.withLen(l))));
            m.add(item("type seconds… (or e.g. 4hz for a loop)", () -> {
                Curve u = curCurve();
                String in = JOptionPane.showInputDialog(lab, "Seconds for one pass of the curve (0 = the whole clip), or a rate like 4hz:", fmtNum(u.len));
                if (in == null) return;
                try {
                    in = in.trim().toLowerCase(Locale.ROOT);
                    double l = in.endsWith("hz") ? 1 / Double.parseDouble(in.substring(0, in.length() - 2).trim()) : Double.parseDouble(in);
                    edit("", v -> v.withLen(Math.max(0, l)));
                } catch (NumberFormatException ex) { lab.toast("couldn't parse \"" + in + "\""); }
            }));
            pop(m, this, x, y);
        }
        void presetMenu(int x, int y) {
            JPopupMenu m = new JPopupMenu();
            Object[][] ps = {
                {"fall  (1 → 0)", new double[]{0, 1}, new double[]{1, 0}, Curve.LINEAR},
                {"rise  (0 → 1)", new double[]{0, 1}, new double[]{0, 1}, Curve.LINEAR},
                {"pluck  (jump up, fall away)", new double[]{0, 0.02, 0.15, 0.4, 1}, new double[]{0, 1, 0.4, 0.12, 0}, Curve.LINEAR},
                {"hump  (0 → 1 → 0)", new double[]{0, 0.5, 1}, new double[]{0, 1, 0}, Curve.SMOOTH},
                {"dip  (0 → -1 → 0)", new double[]{0, 0.5, 1}, new double[]{0, -1, 0}, Curve.SMOOTH},
                {"wave  (one smooth cycle, for loops)", new double[]{0, 0.25, 0.75, 1}, new double[]{0, 1, -1, 0}, Curve.SMOOTH},
                {"triangle  (for loops)", new double[]{0, 0.25, 0.75, 1}, new double[]{0, 1, -1, 0}, Curve.LINEAR},
                {"saw  (for loops)", new double[]{0, 1}, new double[]{1, -1}, Curve.LINEAR},
                {"square  (for loops)", new double[]{0, 0.5, 1}, new double[]{1, -1, -1}, Curve.HOLD},
                {"gate  (on, off, on, off: 8 steps)", new double[]{0, 0.125, 0.25, 0.375, 0.5, 0.625, 0.75, 0.875, 1}, new double[]{0, -1, 0, -1, 0, -1, 0, -1, -1}, Curve.HOLD},
            };
            for (Object[] p : ps) m.add(item((String) p[0], () -> edit("", u -> u.withPoints((double[]) p[1], (double[]) p[2]).withInterp((Integer) p[3]))));
            m.add(item("random steps  (8, a new roll each time)", () -> {
                double[] xs = new double[9], ys = new double[9]; Random r = new Random();
                for (int i = 0; i < 9; i++) { xs[i] = i / 8.0; ys[i] = Math.rint((r.nextDouble() * 2 - 1) * 8) / 8; }
                ys[8] = ys[7];
                edit("", u -> u.withPoints(xs, ys).withInterp(Curve.HOLD));
            }));
            m.addSeparator();
            m.add(item("flip upside down", () -> edit("", u -> { double[] ny = u.y.clone(); for (int i = 0; i < ny.length; i++) ny[i] = -ny[i]; return u.withPoints(u.x, ny); })));
            m.add(item("reverse in time", () -> edit("", u -> { int n = u.x.length; double[] nx = new double[n], ny = new double[n]; for (int i = 0; i < n; i++) { nx[i] = 1 - u.x[n - 1 - i]; ny[i] = u.y[n - 1 - i]; } return u.withPoints(nx, ny); })));
            pop(m, this, x, y);
        }
        void laneSpanMenu(int x, int y) {
            Curve.Lane l = lab.lanes.get(cur);
            JPopupMenu m = new JPopupMenu();
            java.util.function.Consumer<Curve.Lane> set = nl -> { lab.pushUndo(""); 
                for (Curve.Lane k : lab.laneAlone || nl.track != l.track ? List.of(l) : lab.linked(l)) lab.setLane(lab.lanes.indexOf(k), isTrim(k) ? trimOf(k, nl.start, nl.end()).at(k == l ? nl.track : k.track, nl.start, nl.dur) : k.at(k == l ? nl.track : k.track, nl.start, nl.dur));
                lab.markEdit(); };
            if (lab.loopRegion()) m.add(item(String.format(Locale.ROOT, "over the loop region (%.2f .. %.2f s)", lab.loopA, lab.loopB), () -> set.accept(l.at(l.track, lab.loopA, lab.loopB - lab.loopA))));
            Clip c = clip();
            if (c != null) m.add(item(String.format(Locale.ROOT, "over the selected clip (%.2f .. %.2f s)", c.start, c.end()), () -> set.accept(l.at(l.track, c.start, c.dur))));
            double end = Math.max(1, timelineEnd(lab.clips));
            m.add(item(String.format(Locale.ROOT, "over the whole timeline (0 .. %.2f s)", end), () -> set.accept(l.at(l.track, 0, end))));
            m.add(item("type start and length…", () -> {
                String in = JOptionPane.showInputDialog(lab, "Start and length in seconds:", String.format(Locale.ROOT, "%.3f %.3f", l.start, l.dur));
                if (in == null) return;
                try { String[] t = in.trim().split("[\\s,]+"); set.accept(l.at(l.track, Math.max(0, Double.parseDouble(t[0])), Double.parseDouble(t[1]))); }
                catch (RuntimeException ex) { lab.toast("couldn't parse \"" + in + "\""); }
            }));
            m.addSeparator();
            m.add(item("on every track", () -> set.accept(l.at(-1, l.start, l.dur))));
            JMenu tm = new SubMenu("on track");
            for (int t = 0; t < lab.nTracks; t++) { final int tt = t; tm.add(item((t + 1) + (lab.trackName[t] != null ? "  " + lab.trackName[t] : ""), () -> set.accept(l.at(tt, l.start, l.dur)))); }
            m.add(tm);
            pop(m, this, x, y);
        }

        /** What a slider's right-click offers, for the one param without a slider, and its quarter turns. */
        void phaseMenu(int x, int y) {
            Clip c = clip();
            if (c == null || c.type != OSC) return;
            int i = sliderless(c);
            JPopupMenu m = new JPopupMenu();
            String[] nm = {"0°", "90°", "180°  (a sine in step with a saw or a square)", "270°  (a sine in step with a triangle)"};
            for (int k = 0; k < 4; k++) { final double v = 90 * k; m.add(item(nm[k], () -> { lab.grabUndo(); lab.shapeSet(i, v); lab.pendingSnap = null; lab.pendingBench = null; repaint(); })); }
            m.add(item("type a value…", () -> lab.typeParam(i)));
            Clip in = lab.benchOn ? null : lab.instOf(c);
            if (in != null && lab.overrides(c, in, i)) {
                m.addSeparator();
                m.add(item("reset phase to the instrument's (" + Math.round(in.p[i]) + "°)", () -> lab.resetToInst(c, i)));
                m.add(item("push phase = " + Math.round(c.p[i]) + "° into " + in.name + " (every note following it)", () -> lab.pushToInst(c, i)));
            }
            if (lab.benchOn) { m.addSeparator(); m.add(item("range, note, binds…", () -> { Point q = SwingUtilities.convertPoint(this, x, y, lab); lab.sliderMenu(i, q.x, q.y); })); }
            pop(m, this, x, y);
        }

        // ---- geometry shared by paint and the mouse
        int envX(Clip c, double t) { return envR.x + (int) Math.round(t / span(c) * envR.width); }
        int envY(double v) { return envR.y + envR.height - (int) Math.round(v * (envR.height - 8)); }
        static final double F_LO = 20, F_HI = 20000, DB_HI = 24, DB_LO = -48;
        int filX(double hz) { return filR.x + (int) Math.round(Math.log(hz / F_LO) / Math.log(F_HI / F_LO) * filR.width); }
        double filHz(int x) { return F_LO * Math.pow(F_HI / F_LO, (x - filR.x) / (double) filR.width); }
        int filY(double db) { return filR.y + (int) Math.round((DB_HI - Math.max(DB_LO, Math.min(DB_HI, db))) / (DB_HI - DB_LO) * filR.height); }
        int resY(double res) { return filR.y + filR.height - 12 - (int) Math.round(res * (filR.height - 24)); }
        int edX(double x) { return edR.x + (int) Math.round(x * edR.width); }
        int edY(double y) { return edR.y + edR.height / 2 - (int) Math.round(y * (edR.height / 2 - 6)); }
        Point[] envHandles(Clip c) {
            int lb = c.p.length - N_TAIL;
            double sp = span(c), att = c.p[P_ATT], dec = c.p[lb + 17], sus = c.p[lb + 18], mdec = c.p[lb + 21];
            double[] o = new double[2];
            double tr = Math.max(0, sp - c.p[P_REL]);
            envAt(c.p, Math.max(0, tr - 1e-6), sp, o);
            return new Point[]{
                new Point(envX(c, Math.min(sp, att)), envY(1)),
                new Point(envX(c, Math.min(sp, att + 3 * dec)), envY(dec > 1e-4 ? sus : sus)),
                c.dur < ENDLESS / 2 ? new Point(envX(c, tr), envY(o[0])) : null,
                new Point(envX(c, Math.min(sp, att + 3 * mdec)), envR.y + envR.height),
            };
        }
        int f2idx(Clip c, int j) { return c.p.length - N_TAIL + 22 + j; }

        String hintAt(int mx, int my) {
            Clip c = clip();
            if (c != null && oscR.contains(mx, my)) {
                String why = inert(c, sliderless(c));
                return why != null ? "phase: " + why : "drag sideways: oscillator 2's phase · double-click: type · right-click: menu";
            }
            if (c != null && in(envR, mx, my)) {
                Point[] h = envHandles(c);
                String[] nm = {"attack: drag sideways", "decay and sustain: sideways = how fast it falls, up/down = where it settles", "release: drag sideways", "mod envelope's own decay: drag sideways (far left = follows the level)"};
                for (int i = 0; i < h.length; i++) if (h[i] != null && h[i].distance(mx, my) < 9) return nm[i];
                return "white: the level over the clip · blue: the mod envelope (drives env→cutoff, env→FM)";
            }
            if (c != null && in(filR, mx, my)) return "drag a dot: sideways = cutoff, up/down = resonance · 1 and 2 are the two filters";
            if (listR.contains(mx, my) && listed().length > listRows) return "wheel: scroll the list · click: edit that one";
            if (in(edR, mx, my) && curCurve() != null) return "drag a point · double-click: add · right-click: remove · shift: snap to the grid";
            if (depthR.contains(mx, my)) return "depth: drag sideways, double-click to type";
            return "";
        }
        @Override public String getToolTipText(MouseEvent e) {
            for (Object[] h : hits) if (h.length > 2 && ((Rectangle) h[0]).contains(e.getPoint())) return (String) h[2];
            return null;
        }

        void press(MouseEvent e) {
            int mx = e.getX(), my = e.getY();
            Clip c = clip();
            dragged = false; dragX0 = mx; dragY0 = my;
            for (Object[] h : hits) if (((Rectangle) h[0]).contains(mx, my)) { ((Runnable) h[1]).run(); return; }
            if (c != null && oscR.contains(mx, my)) {
                if (SwingUtilities.isRightMouseButton(e)) { phaseMenu(mx, my); return; }
                if (e.getClickCount() >= 2) { lab.typeParam(sliderless(c)); return; }
                lab.grabUndo(); drag = D_PHASE; dragV0 = c.p[sliderless(c)];
                return;
            }
            if (c != null && in(envR, mx, my)) {
                Point[] h = envHandles(c);
                int best = -1; double bd = 12;
                for (int i = 0; i < h.length; i++) if (h[i] != null && h[i].distance(mx, my) < bd) { bd = h[i].distance(mx, my); best = i; }
                if (best >= 0) { lab.grabUndo(); drag = D_ATT + best; }
                return;
            }
            if (c != null && in(filR, mx, my)) {
                int lb = c.p.length - N_TAIL;
                boolean two = c.p[lb + 22] >= 0.5;
                double d1 = Point.distance(mx, my, filX(40 * Math.pow(250, c.p[P_CUT])), resY(c.p[P_RES]));
                double d2 = two ? Point.distance(mx, my, filX(40 * Math.pow(250, c.p[lb + 23])), resY(c.p[lb + 24])) : 1e9;
                lab.grabUndo();
                drag = d2 < d1 ? D_F2 : D_F1;
                dragTo(e);
                return;
            }
            Curve u = curCurve();
            if (u != null && depthR.contains(mx, my)) {
                if (e.getClickCount() >= 2) {
                    String in = JOptionPane.showInputDialog(lab, "Depth: what the curve adds to " + targetName(u) + " at its top (y = 1):", fmtNum(u.depth));
                    if (in != null) try { double d = Double.parseDouble(in.trim()); edit("", v -> v.withDepth(d)); } catch (NumberFormatException ex) { lab.toast("couldn't parse \"" + in + "\""); }
                    return;
                }
                lab.grabUndo(); drag = D_DEPTH; dragV0 = u.depth;
                if (laneMode) lab.grabDepths(cur);
                return;
            }
            if (u != null && in(edR, mx, my)) {
                int best = -1; double bd = 10;
                for (int i = 0; i < u.x.length; i++) { double d = Point.distance(mx, my, edX(u.x[i]), edY(u.y[i])); if (d < bd) { bd = d; best = i; } }
                if (SwingUtilities.isRightMouseButton(e)) {
                    if (best >= 0 && u.x.length > 2) {
                        final int b = best;
                        edit("", v -> { int n = v.x.length; double[] nx = new double[n - 1], ny = new double[n - 1]; for (int i = 0, j = 0; i < n; i++) if (i != b) { nx[j] = v.x[i]; ny[j++] = v.y[i]; } return v.withPoints(nx, ny); });
                    }
                    return;
                }
                if (best < 0 && e.getClickCount() >= 2 && u.x.length < Curve.MAX_POINTS) {
                    double px = Math.max(0, Math.min(1, (mx - edR.x) / (double) edR.width)), py = Math.max(-1, Math.min(1, (edR.y + edR.height / 2 - my) / (edR.height / 2 - 6.0)));
                    int at = 0;
                    while (at < u.x.length && u.x[at] <= px) at++;
                    final int ins = at;
                    edit("", v -> { int n = v.x.length; double[] nx = new double[n + 1], ny = new double[n + 1]; for (int i = 0; i < n + 1; i++) { nx[i] = i < ins ? v.x[i] : i == ins ? px : v.x[i - 1]; ny[i] = i < ins ? v.y[i] : i == ins ? py : v.y[i - 1]; } return v.withPoints(nx, ny); });
                    best = ins;
                }
                if (best >= 0) { lab.grabUndo(); drag = D_POINT; dragPt = best; }
            }
        }
        void dragTo(MouseEvent e) {
            Clip c = clip();
            int mx = e.getX(), my = e.getY();
            if (drag == D_NONE) return;
            if ((drag <= D_F2 || drag == D_PHASE) && c == null) return;
            switch (drag) {
                case D_ATT, D_DEC, D_REL, D_MOD -> {
                    int lb = c.p.length - N_TAIL;
                    double sp = span(c), t = Math.max(0, Math.min(sp, (mx - envR.x) / (double) envR.width * sp));
                    double v = Math.max(0, Math.min(1, (envR.y + envR.height - my) / (double) (envR.height - 8)));
                    if (drag == D_ATT) lab.shapeSet(P_ATT, t);
                    else if (drag == D_REL) lab.shapeSet(P_REL, sp - t);
                    else if (drag == D_DEC) { lab.shapeSet(lb + 17, Math.max(0, t - c.p[P_ATT]) / 3); lab.shapeSet(lb + 18, v); }
                    else lab.shapeSet(lb + 21, Math.max(0, t - c.p[P_ATT]) / 3);
                }
                case D_F1, D_F2 -> {
                    int lb = c.p.length - N_TAIL;
                    double u = Math.log(Math.max(40, Math.min(10000, filHz(mx))) / 40) / Math.log(250);
                    double res = Math.max(0, Math.min(1, (filR.y + filR.height - 12 - my) / (double) (filR.height - 24)));
                    lab.shapeSet(drag == D_F1 ? P_CUT : lb + 23, u);
                    lab.shapeSet(drag == D_F1 ? P_RES : lb + 24, res);
                }
                case D_PHASE -> {   // oscillator 2's wave goes with the mouse: right is later, so less phase
                    if (c.type != OSC) return;
                    double cyc = oscR.width / 2.0 / Math.pow(2, (c.p[NCOMMON + OS_ITV] + c.p[NCOMMON + OS_DET] * 0.01) / 12);   // pixels a cycle of it takes
                    double v = dragV0 - (mx - dragX0) / cyc * 360 * (e.isShiftDown() ? 0.1 : 1);
                    v = Math.rint(v - 360 * Math.floor(v / 360));
                    double q = Math.rint(v / 90) * 90;
                    if (!e.isShiftDown() && Math.abs(v - q) <= 4) v = q;   // the quarter turns hold it a little
                    lab.shapeSet(sliderless(c), v >= 360 ? 0 : v);
                }
                case D_DEPTH -> {
                    Curve u = curCurve();
                    if (u == null) return;
                    double d = dragV0 + (mx - dragX0) / 160.0 * depthRange(u) * (e.isShiftDown() ? 0.1 : 1);
                    double lim = u.isVolume() || u.isChain() ? 4 : depthRange(u);
                    d = Math.max(-lim, Math.min(lim, d));
                    if (d == u.depth) return;
                    lab.commitPending();
                    put(cur, u.withDepth(d));
                }
                case D_POINT -> {
                    Curve u = curCurve();
                    if (u == null || dragPt < 0 || dragPt >= u.x.length) return;
                    double px = Math.max(0, Math.min(1, (mx - edR.x) / (double) edR.width)), py = Math.max(-1, Math.min(1, (edR.y + edR.height / 2 - my) / (edR.height / 2 - 6.0)));
                    if (e.isShiftDown()) { px = Math.rint(px * 16) / 16; py = Math.rint(py * 8) / 8; }
                    if (Math.abs(py) < 0.03) py = 0;   // the centre line holds a point a little
                    if (dragPt > 0) px = Math.max(px, u.x[dragPt - 1]);
                    if (dragPt < u.x.length - 1) px = Math.min(px, u.x[dragPt + 1]);
                    if (px == u.x[dragPt] && py == u.y[dragPt]) return;
                    double[] nx = u.x.clone(), ny = u.y.clone();
                    nx[dragPt] = px; ny[dragPt] = py;
                    lab.commitPending();
                    put(cur, u.withPoints(nx, ny));
                }
                default -> {}
            }
        }

        // ---- painting
        void button(Graphics2D g, String s, int x, int y, Color col, Runnable r, String tip) {
            g.setFont(F12);
            int w = g.getFontMetrics().stringWidth(s) + 10;
            Rectangle rc = new Rectangle(x, y - 12, w, 16);
            g.setColor(new Color(34, 34, 34)); g.fillRect(rc.x, rc.y, rc.width, rc.height);
            g.setColor(col); g.drawString(s, x + 5, y);
            hits.add(new Object[]{rc, r, tip});
        }
        int bx;   // where the next button of a row goes
        void rowButton(Graphics2D g, String s, int y, Color col, Runnable r, String tip) { button(g, s, bx, y, col, r, tip); bx += g.getFontMetrics(F12).stringWidth(s) + 16; }

        @Override protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            Graphics2D g = (Graphics2D) g0;
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            hits.clear();
            Clip c = clip();
            int y = 18;
            g.setFont(F12);
            g.setColor(Color.GRAY);
            g.drawString("SHAPES" + (c != null ? "  " + c.name + " (" + TYPE_NAMES[c.type] + ")" : "  no clip selected"), PAD, y);
            g.setColor(DIMC);
            g.drawString("Y hides", W - PAD - 50, y);
            y += 10;

            // ---- oscillators (osc clips): the wave the filter is given, and its spectrum
            oscR = new Rectangle();
            if (c != null && c.type == OSC) {
                g.setColor(Color.GRAY); g.drawString("oscillators", PAD, y + 11);
                int pi = sliderless(c);
                Clip in = lab.benchOn ? null : lab.instOf(c);
                String ps = (lab.curveOn(c, pi) ? "~ " : "") + "phase " + lab.fmtVal(c, pi);   // ~ and orange as on a slider: a curve moves it, the note's own value
                Color pc = inert(c, pi) != null ? new Color(78, 78, 78) : in != null && lab.overrides(c, in, pi) ? new Color(255, 160, 60) : new Color(200, 165, 100);
                final int py = y + 14;
                button(g, ps, PAD + GW * 3 / 5 - 16 - g.getFontMetrics(F12).stringWidth(ps), y + 11, pc, () -> phaseMenu(PAD + GW * 3 / 10, py), "<html><div style='width:320px'>" + TIPS.get("phase") + "</div></html>");
                paintOsc(g, c, new Rectangle(PAD, y + 16, GW, 86));
                y += 16 + 86 + 16;
            }

            // ---- envelope
            envR = new Rectangle(PAD, y + 16, GW, 118);
            g.setColor(Color.GRAY); g.drawString("envelope", PAD, y + 11);
            if (c != null) paintEnv(g, c);
            else { g.setColor(new Color(30, 30, 30)); g.drawRect(envR.x, envR.y, envR.width, envR.height); }
            y = envR.y + envR.height + 16;

            // ---- filter
            filR = new Rectangle(PAD, y + 16, GW, 104);
            g.setFont(F12); g.setColor(Color.GRAY); g.drawString("filter", PAD, y + 11);
            if (c != null) paintFilter(g, c, y + 11);
            else { g.setColor(new Color(30, 30, 30)); g.drawRect(filR.x, filR.y, filR.width, filR.height); }
            y = filR.y + filR.height + 28;

            // ---- curves
            paintCurves(g, c, y);

            g.setFont(F11); g.setColor(DIMC);
            if (!hint.isEmpty()) drawWrapped(g, hint, PAD, getHeight() - 22, GW);
        }
        static void drawWrapped(Graphics2D g, String s, int x, int y, int w) {
            FontMetrics fm = g.getFontMetrics();
            StringBuilder line = new StringBuilder(); ArrayList<String> lines = new ArrayList<>();
            for (String word : s.split(" ")) {
                if (line.length() > 0 && fm.stringWidth(line + " " + word) > w) { lines.add(line.toString()); line.setLength(0); }
                line.append(line.length() > 0 ? " " : "").append(word);
            }
            lines.add(line.toString());
            for (int i = 0; i < lines.size(); i++) g.drawString(lines.get(i), x, y - (lines.size() - 1 - i) * 13);
        }
        void handle(Graphics2D g, Point p, Color col, boolean hot) {
            g.setColor(Color.BLACK); g.fillOval(p.x - 5, p.y - 5, 10, 10);
            g.setColor(col); g.setStroke(new BasicStroke(hot ? 2.2f : 1.4f)); g.drawOval(p.x - 4, p.y - 4, 8, 8);
            g.setStroke(new BasicStroke(1));
        }
        /** An osc clip's oscillators as pictures (2026-12-19), from the engine's own generator: on the left two cycles
         *  of the note, oscillator 1 and 2 faint and their mix bright (what goes into the filter; one unison copy, no
         *  noise); on the right the mix's spectrum up to harmonic 32, 48 dB tall, a tick at every octave of the note. */
        void paintOsc(Graphics2D g, Clip c, Rectangle r) {
            final int CYC = 256, N = 2048;   // samples a cycle; 8 cycles for the spectrum
            int ww = r.width * 3 / 5 - 6;
            Rectangle wr = new Rectangle(r.x, r.y, ww, r.height), sr = new Rectangle(r.x + ww + 12, r.y, r.width - ww - 12, r.height);
            oscR = wr;
            g.setColor(new Color(30, 30, 30)); g.drawRect(wr.x, wr.y, wr.width, wr.height); g.drawRect(sr.x, sr.y, sr.width, sr.height);
            g.setColor(new Color(45, 45, 45)); g.drawLine(wr.x, wr.y + wr.height / 2, wr.x + wr.width, wr.y + wr.height / 2);
            g.drawLine(wr.x + wr.width / 2, wr.y, wr.x + wr.width / 2, wr.y + wr.height);
            double mix = c.p[NCOMMON + OS_MIX];
            double[][] ws = new double[3][];
            for (int k = 0; k < 3; k++) {   // oscillator 1 alone, oscillator 2 alone, the mix
                if (k == 0 && mix > 0.999 || k == 1 && mix < 0.001) continue;
                double[] p = c.p.clone();
                p[NCOMMON + OS_UNI] = 1; p[NCOMMON + OS_NOISE] = 0; p[NCOMMON + OS_LEG] = 0;
                if (k < 2) p[NCOMMON + OS_MIX] = k;
                Voice v = new Voice(c);
                v.oph = new double[2 * Engine.UNI_MAX];   // from phase 0: the picture stands still
                double[] o = new double[2], w = new double[N];
                for (int i = 0; i < N; i++) { lab.scratchEng.oscVoice(v, p, i / (double) SR, SR / (double) CYC, o); w[i] = o[0] / 0.6; }
                ws[k] = w;
            }
            double pk = 1;
            for (double x : ws[2]) pk = Math.max(pk, Math.abs(x));
            Color[] cols = {new Color(90, 120, 140), new Color(150, 120, 70), new Color(120, 220, 255)};
            Shape clip0 = g.getClip();
            g.setClip(wr.x + 1, wr.y + 1, wr.width - 1, wr.height - 1);
            for (int k = 0; k < 3; k++) {
                if (ws[k] == null || k < 2 && (mix < 0.001 || mix > 0.999)) continue;   // one oscillator sounding: the mix is it
                g.setColor(k == 1 && drag == D_PHASE ? new Color(255, 200, 110) : cols[k]); g.setStroke(new BasicStroke(k == 2 ? 1.6f : 1f));
                java.awt.geom.Path2D path = new java.awt.geom.Path2D.Double();
                for (int i = 0; i <= 2 * CYC; i++) {
                    double x = wr.x + i * wr.width / (2.0 * CYC), yy = wr.y + wr.height / 2.0 - ws[k][4 * CYC + i] / pk * (wr.height / 2.0 - 5);   // cycles 5 and 6: a sync has settled
                    if (i == 0) path.moveTo(x, yy); else path.lineTo(x, yy);
                }
                g.draw(path);
            }
            g.setStroke(new BasicStroke(1));
            // the spectrum: a Hann-windowed FFT of the 8 cycles; harmonic h is bin 8h
            double[] re = new double[N], im = new double[N];
            for (int i = 0; i < N; i++) re[i] = ws[2][i] * (0.5 - 0.5 * Math.cos(2 * Math.PI * i / N));
            fft(re, im, false);
            int top = 8 * 32;
            double mx = 1e-9;
            double[] mag = new double[top + 1];
            for (int b = 1; b <= top; b++) { mag[b] = Math.hypot(re[b], im[b]); mx = Math.max(mx, mag[b]); }
            g.setClip(sr.x + 1, sr.y + 1, sr.width - 1, sr.height - 1);
            g.setColor(new Color(45, 45, 45));
            for (int h = 1; h <= 32; h *= 2) { int x = sr.x + (int) Math.round(Math.log(h) / Math.log(32) * (sr.width - 8)) + 4; g.drawLine(x, sr.y + sr.height - 5, x, sr.y + sr.height); }
            g.setColor(cols[2]);
            for (int b = 4; b <= top; b++) {   // a log frequency axis: harmonic 1 at the left edge, 32 at the right
                int x = sr.x + (int) Math.round(Math.log(b / 8.0) / Math.log(32) * (sr.width - 8)) + 4;
                double db = 20 * Math.log10(mag[b] / mx + 1e-9);
                int hgt = (int) Math.round(Math.max(0, 1 + db / 48) * (sr.height - 8));
                if (hgt > 0 && x > sr.x) g.drawLine(x, sr.y + sr.height - 2, x, sr.y + sr.height - 2 - hgt);
            }
            g.setClip(clip0);
            g.setFont(F11); g.setColor(DIMC);
            int un = (int) Math.round(c.p[NCOMMON + OS_UNI]);
            String what = (mix > 0.999 ? "" : WAVE_NAMES[(int) Math.round(c.p[NCOMMON + OS_W1])]) + (mix > 0.001 && mix < 0.999 ? " + " : "")
                        + (mix < 0.001 ? "" : WAVE_NAMES[(int) Math.round(c.p[NCOMMON + OS_W2])] + (c.p[NCOMMON + OS_SYNC] >= 0.5 ? " (sync)" : ""))
                        + (un > 1 ? "  ×" + un : "");
            g.drawString(what, wr.x + 4, wr.y + 12);
            g.drawString("harmonics 1-32", sr.x + sr.width - g.getFontMetrics().stringWidth("harmonics 1-32"), sr.y - 5);
        }
        void paintEnv(Graphics2D g, Clip c) {
            int lb = c.p.length - N_TAIL;
            Color tc = TYPE_COLORS[c.type];
            double sp = span(c);
            boolean endless = c.dur >= ENDLESS / 2, mod = modUsed(c);
            g.setColor(new Color(18, 18, 18)); g.fillRect(envR.x, envR.y, envR.width, envR.height);
            g.setColor(new Color(44, 44, 44)); g.drawRect(envR.x, envR.y, envR.width, envR.height);
            g.setFont(F11);
            // time ticks: a readable step
            double step = sp <= 0.3 ? 0.05 : sp <= 0.8 ? 0.1 : sp <= 2 ? 0.25 : sp <= 5 ? 1 : sp <= 12 ? 2 : 5;
            String right = endless ? "… (endless)" : String.format(Locale.ROOT, "%.2f s", sp);
            int rightX = envR.x + envR.width - g.getFontMetrics().stringWidth(right);
            for (double t = step; t < sp - 1e-9; t += step) {
                int x = envX(c, t);
                String tl = fmtNum(Math.rint(t * 100) / 100);
                g.setColor(new Color(34, 34, 34)); g.drawLine(x, envR.y + 1, x, envR.y + envR.height - 1);
                if (x + 2 + g.getFontMetrics().stringWidth(tl) < rightX - 6) { g.setColor(new Color(80, 80, 80)); g.drawString(tl, x + 2, envR.y + envR.height + 11); }
            }
            g.setColor(new Color(80, 80, 80));
            g.drawString(right, envR.x + envR.width - g.getFontMetrics().stringWidth(right), envR.y + envR.height + 11);
            // the curves
            int n = envR.width;
            int[] xs = new int[n + 3], yl = new int[n + 3], ym = new int[n + 1];
            double[] o = new double[2];
            for (int i = 0; i <= n; i++) {
                envAt(c.p, sp * i / n, endless ? 1e9 : sp, o);
                xs[i] = envR.x + i; yl[i] = envY(o[0]); ym[i] = envY(o[1]);
            }
            xs[n + 1] = envR.x + n; yl[n + 1] = envR.y + envR.height; xs[n + 2] = envR.x; yl[n + 2] = envR.y + envR.height;
            g.setColor(new Color(tc.getRed(), tc.getGreen(), tc.getBlue(), 46)); g.fillPolygon(xs, yl, n + 3);
            g.setColor(new Color(235, 235, 235)); g.drawPolyline(xs, yl, n + 1);
            if (mod) { g.setColor(MODC); g.drawPolyline(xs, ym, n + 1); }
            else if (c.p[lb + 21] > 1e-4) { g.setColor(new Color(MODC.getRed(), MODC.getGreen(), MODC.getBlue(), 70)); g.drawPolyline(xs, ym, n + 1); }
            // sustain line and handles
            Point[] h = envHandles(c);
            if (c.p[lb + 17] > 1e-4) {
                g.setColor(new Color(120, 120, 120)); g.setStroke(new BasicStroke(1, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1, new float[]{3, 3}, 0));
                g.drawLine(h[1].x, h[1].y, envR.x + envR.width, h[1].y); g.setStroke(new BasicStroke(1));
            }
            String[] tag = {"A", "D", "R", "M"};
            Color[] col = {Color.WHITE, c.p[lb + 17] > 1e-4 ? Color.WHITE : new Color(120, 120, 120), Color.WHITE, mod ? MODC : new Color(70, 110, 140)};
            for (int i = h.length - 1; i >= 0; i--) {
                if (h[i] == null) continue;
                handle(g, h[i], col[i], drag == D_ATT + i);
                g.setColor(col[i]); g.drawString(tag[i], h[i].x + (i == 2 ? -14 : 7), h[i].y + (i == 3 ? -4 : i == 1 ? 14 : 12));
            }
            // legend, right of the title
            g.setFont(F11);
            String rd = String.format(Locale.ROOT, "A %.2f  D %s  S %.2f  R %.2f", c.p[P_ATT], c.p[lb + 17] > 1e-4 ? String.format(Locale.ROOT, "%.2f", c.p[lb + 17]) : "off", c.p[lb + 18], c.p[P_REL]);
            g.setColor(DIMC); g.drawString(rd, envR.x + 66, envR.y - 5);
            String ms = mod ? (c.p[lb + 21] > 1e-4 ? String.format(Locale.ROOT, "M %.2f", c.p[lb + 21]) : "M = level") : "mod unused";
            g.setColor(mod ? MODC : new Color(70, 110, 140)); g.drawString(ms, envR.x + envR.width - g.getFontMetrics().stringWidth(ms), envR.y - 5);
            // the playhead inside the clip
            if (!lab.benchOn && lab.playing && lab.playPos >= c.start && lab.playPos < c.end()) {
                int x = envX(c, lab.playPos - c.start);
                g.setColor(new Color(255, 90, 90)); g.drawLine(x, envR.y, x, envR.y + envR.height);
            }
        }
        void paintFilter(Graphics2D g, Clip c, int ty) {
            int lb = c.p.length - N_TAIL;
            int m1 = (int) Math.max(0, Math.min(3, Math.round(c.p[P_MODE]))), m2 = (int) Math.max(0, Math.min(4, Math.round(c.p[lb + 22])));
            String[] n1 = {"low-pass", "band-pass", "high-pass", "notch"}, n2 = {"off", "low-pass", "band-pass", "high-pass", "notch"};
            bx = PAD + 52;
            rowButton(g, "1: " + n1[m1], ty, Color.WHITE, () -> { JPopupMenu m = new JPopupMenu(); for (int i = 0; i < 4; i++) { final int k = i; m.add(item(n1[i], () -> { lab.pushUndo(""); lab.shapeSet(P_MODE, k); })); } pop(m, this, PAD + 52, ty + 4); }, "the first filter's kind");
            int b2 = bx;
            rowButton(g, "2: " + n2[m2], ty, m2 > 0 ? F2C : DIMC, () -> { JPopupMenu m = new JPopupMenu(); for (int i = 0; i < 5; i++) { final int k = i; m.add(item(n2[i], () -> { lab.pushUndo(""); lab.shapeSet(lb + 22, k); })); } pop(m, this, b2, ty + 4); }, "a second filter after the first: high-pass here + low-pass on 1 = a band with a lower and an upper cutoff");
            if (m2 > 0) rowButton(g, c.p[lb + 25] > 0.5 ? "linked" : "apart", ty, c.p[lb + 25] > 0.5 ? F2C : DIMC, () -> { lab.pushUndo(""); lab.shapeSet(lb + 25, c.p[lb + 25] > 0.5 ? 0 : 1); }, "linked: filter 2's cutoff shares filter 1's sweep, LFO and envelope, so the band moves as one (the 'f2 follow' slider)");
            g.setColor(new Color(18, 18, 18)); g.fillRect(filR.x, filR.y, filR.width, filR.height);
            g.setColor(new Color(44, 44, 44)); g.drawRect(filR.x, filR.y, filR.width, filR.height);
            g.setFont(F11);
            for (double hz : new double[]{100, 1000, 10000}) {
                int x = filX(hz);
                g.setColor(new Color(34, 34, 34)); g.drawLine(x, filR.y + 1, x, filR.y + filR.height - 1);
                g.setColor(new Color(80, 80, 80)); g.drawString(hz >= 1000 ? (int) (hz / 1000) + "k" : String.valueOf((int) hz), x + 2, filR.y + filR.height + 11);
            }
            g.setColor(new Color(52, 52, 52)); g.drawLine(filR.x, filY(0), filR.x + filR.width, filY(0));
            double u1 = c.p[P_CUT], u2 = c.p[lb + 23], fol = c.p[lb + 25], ecut = c.p[lb + 19], swp = c.p[P_CSWP];
            Shape clip0 = g.getClip();
            g.clipRect(filR.x, filR.y, filR.width + 1, filR.height + 1);
            // where the movement takes it: the envelope's peak (blue), the end of the sweep (grey)
            if (Math.abs(ecut) >= 0.005) { g.setColor(new Color(MODC.getRed(), MODC.getGreen(), MODC.getBlue(), 120)); response(g, c, m1, m2, u1 + ecut, u2 + fol * ecut); }
            if (Math.abs(swp) >= 0.005) { g.setColor(new Color(150, 150, 150, 110)); response(g, c, m1, m2, u1 + swp, u2 + fol * swp); }
            g.setColor(new Color(235, 235, 235)); g.setStroke(new BasicStroke(1.5f));
            response(g, c, m1, m2, u1, u2);
            g.setStroke(new BasicStroke(1));
            g.setClip(clip0);
            Point p1 = new Point(filX(40 * Math.pow(250, u1)), resY(c.p[P_RES]));
            handle(g, p1, Color.WHITE, drag == D_F1); g.setColor(Color.WHITE); g.drawString("1", p1.x + 7, p1.y + 4);
            if (m2 > 0) { Point p2 = new Point(filX(40 * Math.pow(250, u2)), resY(c.p[lb + 24])); handle(g, p2, F2C, drag == D_F2); g.setColor(F2C); g.drawString("2", p2.x + 7, p2.y + 4); }
            String rd = fmtHz(40 * Math.pow(250, u1)) + (m2 > 0 ? "  ·  " + fmtHz(40 * Math.pow(250, u2)) : "");
            g.setColor(DIMC); g.drawString(rd, filR.x + filR.width - g.getFontMetrics().stringWidth(rd) - 4, filR.y + 12);
        }
        void response(Graphics2D g, Clip c, int m1, int m2, double u1, double u2) {
            int lb = c.p.length - N_TAIL, n = filR.width;
            double f1 = 40 * Math.pow(250, Math.max(0, Math.min(1, u1))), f2 = 40 * Math.pow(250, Math.max(0, Math.min(1, u2)));
            int[] xs = new int[n + 1], ys = new int[n + 1];
            for (int i = 0; i <= n; i++) {
                double hz = filHz(filR.x + i);
                double gn = svfGain(m1, f1, c.p[P_RES], hz);
                if (m2 > 0) gn *= svfGain(m2 - 1, f2, c.p[lb + 24], hz);
                xs[i] = filR.x + i; ys[i] = filY(20 * Math.log10(Math.max(1e-6, gn)));
            }
            g.drawPolyline(xs, ys, n + 1);
        }
        void paintCurves(Graphics2D g, Clip c, int y) {
            g.setFont(F12);
            bx = PAD;
            rowButton(g, "clip curves", y, laneMode ? DIMC : CRVC, () -> { laneMode = laneAuto = false; cur = 0; }, "curves in the selected clip's own time: each note or hit plays them from its start. On a note they are its instrument's, or after shift+I its own");
            rowButton(g, "lanes" + (lab.lanes.isEmpty() ? "" : " " + lab.lanes.size()), y, laneMode ? CRVC : DIMC, () -> { laneMode = true; laneAuto = false; laneAll = true; cur = 0; }, "curves in timeline time: a shape over a section, for every clip on a track (or on all of them)");
            if (laneMode && lab.benchOn) { g.setColor(DIMC); g.setFont(F11); g.drawString("lanes belong to the timeline (H)", PAD, y + 22); return; }
            if (!laneMode && c == null) { g.setColor(DIMC); g.setFont(F11); g.drawString("select a clip to give it curves", PAD, y + 22); return; }
            int n = count();
            bx = W - PAD - 118;
            final int y0 = y;
            rowButton(g, "+ add", y, Color.WHITE, () -> targetMenu(W - PAD - 118, y0 + 4, this::addCurve, -1), "a new curve: pick what it moves");
            if (n > 0) {
                rowButton(g, "dup", y, Color.GRAY, this::dupCur, "another curve like the selected one");
                rowButton(g, "del", y, Color.GRAY, this::removeCur, "remove the selected curve");
            }
            Clip inst = laneMode || lab.benchOn || c == null ? null : lab.instOf(c);
            if (inst != null) {   // whose curves these are, and where an edit goes (as the sliders: shift+I)
                boolean own = lab.ownCurves(c);
                g.setFont(F11);
                g.setColor(own ? new Color(255, 160, 60) : DIMC);
                String who = own ? "this note's own" : lab.editInst ? "edits → " + inst.name : "edits → this note alone";
                int room = W - 2 * PAD - 126;   // up to the button on the right
                while (who.length() > 4 && g.getFontMetrics().stringWidth(who) > room) who = who.substring(0, who.length() - 2) + "…";
                g.drawString(who, PAD, y + 20);
                if (own) {
                    bx = W - PAD - 118;
                    rowButton(g, "reset", y + 21, Color.GRAY, lab::resetCurves, "back to the instrument's curves (every selected note)");
                    rowButton(g, "→ inst", y + 21, Color.GRAY, () -> lab.pushCurves(c), "the instrument takes this note's curves, and every note that follows it");
                } else {
                    bx = W - PAD - 118;
                    rowButton(g, "shift+I flips", y + 21, DIMC, lab::toggleEditTarget, "curve edits go to the instrument or to this note alone, as slider edits do");
                }
                g.setFont(F11);
                y += 20;
            }
            listR = new Rectangle();
            if (n > 0 && picked()) {
                g.setFont(F11); g.setColor(DIMC);
                g.drawString(curves(lab.laneSel().size()) + " picked, of " + n, PAD, y + 20);
                bx = W - PAD - 118;
                rowButton(g, laneAll ? "only those" : "show all", y + 21, laneAll ? Color.GRAY : CRVC, () -> { laneAll = !laneAll; listTop = 0; shownCur = -1; }, "list every curve of the song, or only the ones picked on the timeline");
                y += 20;
            } else if (laneMode && n > 0 && c != null) {
                long over = lab.lanes.stream().filter(l -> laneOver(l, c)).count();
                g.setFont(F11); g.setColor(DIMC);
                g.drawString(over + " of " + n + " on this clip", PAD, y + 20);
                bx = W - PAD - 118;
                rowButton(g, laneHere ? "show all" : "only those", y + 21, laneHere ? CRVC : Color.GRAY, () -> { laneHere = !laneHere; listTop = 0; shownCur = -1; }, "list every lane, or only the ones over the selected clip");
                y += 20;
            }
            y += 8;
            g.setFont(F11);
            int[] rows = listed();
            if (n > 0 && rows.length == 0) {
                g.setColor(DIMC);
                drawWrapped(g, "No lane over the selected clip. + add puts one over its span (or the loop region); show all lists the others.", PAD, y + 20, GW);
                edR = new Rectangle(); depthR = new Rectangle();
                return;
            }
            if (n == 0) {
                g.setColor(DIMC);
                drawWrapped(g, laneMode ? "No lanes. A lane is a shape over a stretch of the timeline that moves a param (or the volume) of every clip on a track: a filter opening across a section, a fade, a swell. + add puts one over the loop region, or the selected clip's span."
                                        : "No curves on this clip. A curve is a shape you draw, sent to any param with a depth: the general form of the sweeps, the LFO and the envelope→cutoff. + add picks what it moves.", PAD, y + 70, GW);
                edR = new Rectangle(); depthR = new Rectangle();
                return;
            }
            curCurve();   // clamps cur
            int at = Arrays.binarySearch(rows, cur);
            if (at < 0) { at = 0; cur = rows[0]; }
            Curve sc = curve(cur);
            listRows = Math.max(3, Math.min(rows.length, (getHeight() - y - UNDER_LIST) / ROW_H));
            listRows = Math.min(listRows, rows.length);
            if (cur != shownCur) {   // another one picked, added or deleted: into view. Wheeling away from it is left alone
                if (at < listTop) listTop = at; else if (at >= listTop + listRows) listTop = at - listRows + 1;
                shownCur = cur;
            }
            listTop = Math.max(0, Math.min(rows.length - listRows, listTop));
            boolean more = rows.length > listRows;
            listR = new Rectangle(PAD, y + 4, GW, listRows * ROW_H);
            if (more) {
                int h = Math.max(12, listR.height * listRows / rows.length), sy = listR.y + (listR.height - h) * listTop / (rows.length - listRows);
                g.setColor(new Color(30, 30, 30)); g.fillRect(PAD + GW - 5, listR.y, 5, listR.height);
                g.setColor(new Color(100, 100, 100)); g.fillRect(PAD + GW - 5, sy, 5, h);
            }
            for (int i = 0; i < listRows; i++) {
                int k = rows[listTop + i];
                Curve u = curve(k);
                Rectangle r = new Rectangle(PAD, y + 4 + i * ROW_H, more ? GW - 8 : GW, ROW_H);
                if (k == cur) { g.setColor(new Color(44, 30, 42)); g.fillRect(r.x, r.y, r.width, r.height); }
                g.setColor(k == cur ? CRVC : Color.GRAY);
                String where = laneMode ? (lab.lanes.get(k).track < 0 ? "all" : "tr" + (lab.lanes.get(k).track + 1)) + String.format(Locale.ROOT, " %.1f-%.1fs", lab.lanes.get(k).start, lab.lanes.get(k).end())
                                        : (u.len <= 0 ? "clip" : fmtNum(Math.rint(u.len * 1000) / 1000) + "s") + (u.loop ? " loop" : "");
                if (picked() && !laneAll && lab.lanes.get(k).track >= 0) { int t = lab.lanes.get(k).track; where = "tr" + (t + 1) + (lab.trackName[t] != null ? " " + lab.trackName[t] : ""); }   // times are on the timeline
                String s = String.format(Locale.ROOT, "%d %-18s %+.3f  %s", k + 1, targetName(u), u.depth, where);
                g.drawString(s, r.x + 4, r.y + 12);
                final int kk = k;
                hits.add(new Object[]{r, (Runnable) () -> { cur = kk; if (laneMode && lab.sel == null && !lab.laneSel().contains(lab.lanes.get(kk))) { lab.selectLanes(lab.linked(lab.lanes.get(kk))); cur = kk; laneAll = true; lab.revealLane(lab.lanes.get(kk)); } }});
            }
            y += 4 + listRows * ROW_H + 18;
            // the selected curve's settings
            g.setFont(F12);
            final int y1 = y;
            g.setColor(Color.GRAY); g.drawString("moves", PAD, y);
            button(g, targetName(sc) + " ▾", PAD + 46, y, CRVC, () -> targetMenu(PAD + 46, y1 + 4, t -> edit("", u -> { Curve nu = u.withTarget(t); PSpec ns = targetSpec(nu); double lim = ns == null ? 4 : ns.max() - ns.min(); return nu.withDepth(Math.max(-lim, Math.min(lim, ns == null ? (Math.abs(u.depth) > 1 ? 0.5 : u.depth) : u.depth))); }), cur), "what this curve moves");
            Curve.Lane cl = laneMode ? lab.lanes.get(cur) : null;
            if (cl != null && (cl.group > 0 || cl.shape != null) && lab.laneAlone) { g.setColor(new Color(255, 160, 60)); g.setFont(F11); g.drawString("this one alone", W - PAD - 118, y); g.setFont(F12); }
            else if (cl != null && cl.group > 0) { bx = W - PAD - 118; rowButton(g, lab.depthAll ? "depth: all" : "depth: this", y, lab.depthAll ? CRVC : Color.GRAY, () -> lab.depthAll = !lab.depthAll, "the depth moves this track's curve, or every linked track's in proportion. The shape is always all of theirs"); }
            y += 20;
            g.setColor(Color.GRAY); g.drawString("depth", PAD, y);
            depthR = new Rectangle(PAD + 46, y - 11, 150, 14);
            double dr = sc.isVolume() || sc.isChain() ? 2 : depthRange(sc), du = Math.max(-1, Math.min(1, sc.depth / dr));
            g.setColor(new Color(60, 60, 60)); g.drawRect(depthR.x, depthR.y, depthR.width, depthR.height);
            int mid = depthR.x + depthR.width / 2, dx = (int) Math.round(du * (depthR.width / 2 - 1));
            g.setColor(new Color(CRVC.getRed(), CRVC.getGreen(), CRVC.getBlue(), 150));
            g.fillRect(Math.min(mid, mid + dx), depthR.y + 1, Math.abs(dx), depthR.height - 1);
            g.setColor(new Color(110, 110, 110)); g.drawLine(mid, depthR.y, mid, depthR.y + depthR.height);
            g.setColor(Color.LIGHT_GRAY); g.setFont(F11);
            g.drawString(depthText(c, sc), depthR.x + depthR.width + 6, y);
            g.setFont(F12);
            y += 20;
            final int y2 = y;
            g.setColor(Color.GRAY); g.drawString("takes", PAD, y);
            bx = PAD + 46;
            rowButton(g, lenName(sc) + " ▾", y, Color.WHITE, () -> lengthMenu(PAD + 46, y2 + 4), "how long one pass of the curve lasts");
            rowButton(g, sc.loop ? "loops" : "once", y, sc.loop ? CRVC : Color.GRAY, () -> edit("", u -> u.withLoop(!u.loop)), "once: after its pass the curve holds its last value. loops: it goes round, an LFO of any shape (give it a length in seconds)");
            y += 20;
            final int y3 = y;
            g.setColor(Color.GRAY); g.drawString("shape", PAD, y);
            bx = PAD + 46;
            rowButton(g, INTERP[sc.interp], y, Color.WHITE, () -> edit("", u -> u.withInterp((u.interp + 1) % 3)), "how the points are joined: straight lines, eased (smooth), or held as steps");
            rowButton(g, "presets ▾", y, Color.WHITE, () -> presetMenu(PAD + 46, y3 + 4), "ready-made shapes, flip, reverse");
            if (laneMode) rowButton(g, "where ▾", y, Color.WHITE, () -> laneSpanMenu(PAD + 46, y3 + 4), "the lane's track and its stretch of the timeline");
            if (cl != null && !isTrim(cl)) {
                String nm = cl.shape == null ? "name ▾" : (cl.shape.length() > 9 ? cl.shape.substring(0, 8) + "…" : cl.shape) + " ▾";
                final int bx0 = bx;
                rowButton(g, nm, y, cl.shape != null ? CRVC : Color.GRAY, () -> { if (lab.laneSel().isEmpty()) lab.selectLanes(lab.linked(cl)); pop(lab.shapeMenu(cl).getPopupMenu(), this, bx0, y3 + 4); },
                          cl.shape != null ? cl.shape + ": " + curves((int) lab.shapeUses(cl.shape)) + " drawn from it. Redraw it here and all follow" : "name this shape, or use one the song has: curves of one shape are redrawn together");
            }
            y += 12;
            // the editor
            edR = new Rectangle(PAD, y, GW, Math.max(90, Math.min(190, getHeight() - y - 44)));
            g.setColor(new Color(18, 18, 18)); g.fillRect(edR.x, edR.y, edR.width, edR.height);
            g.setColor(new Color(44, 44, 44)); g.drawRect(edR.x, edR.y, edR.width, edR.height);
            for (int i = 1; i < 8; i++) { g.setColor(new Color(i == 4 ? 44 : 30, i == 4 ? 44 : 30, i == 4 ? 44 : 30)); g.drawLine(edX(i / 8.0), edR.y + 1, edX(i / 8.0), edR.y + edR.height - 1); }
            g.setColor(new Color(30, 30, 30)); g.drawLine(edR.x, edY(0.5), edR.x + edR.width, edY(0.5)); g.drawLine(edR.x, edY(-0.5), edR.x + edR.width, edY(-0.5));
            g.setColor(new Color(70, 70, 70)); g.drawLine(edR.x, edY(0), edR.x + edR.width, edY(0));
            g.setFont(F11); g.setColor(new Color(90, 90, 90));
            g.drawString("+1", edR.x + 3, edR.y + 12); g.drawString("0", edR.x + 3, edY(0) - 2); g.drawString("-1", edR.x + 3, edR.y + edR.height - 4);
            int w = edR.width;
            int[] xs = new int[w + 1], ys = new int[w + 1];
            for (int i = 0; i <= w; i++) { xs[i] = edR.x + i; ys[i] = edY(sc.at(i / (double) w)); }
            g.setColor(CRVC); g.setStroke(new BasicStroke(1.5f)); g.drawPolyline(xs, ys, w + 1); g.setStroke(new BasicStroke(1));
            for (int i = 0; i < sc.x.length; i++) handle(g, new Point(edX(sc.x[i]), edY(sc.y[i])), CRVC, drag == D_POINT && dragPt == i);
            // where the curve is right now
            double ph = phaseNow(c, sc);
            if (ph >= 0) { g.setColor(new Color(255, 90, 90)); g.drawLine(edX(ph), edR.y, edX(ph), edR.y + edR.height); }
            String prob = laneMode ? null : sc.problem(c.type, cur, n);
            if (prob != null) { g.setColor(new Color(255, 120, 90)); drawWrapped(g, prob, edR.x + 24, edR.y + 14, edR.width - 30); }
        }
        /** What the depth does in the target's own terms. */
        String depthText(Clip c, Curve u) {
            String d = String.format(Locale.ROOT, "%+.3f", u.depth);
            if (u.isVolume()) return d + "  (×" + fmtNum(Math.rint(Math.max(0, 1 + u.depth) * 100) / 100) + " at top)";
            if (u.isChain()) return d + "  (×" + fmtNum(Math.rint((1 + u.depth) * 100) / 100) + " at top)";
            String n = u.target.replace('_', ' ');
            if (n.startsWith("cutoff") && !n.contains("swp")) return d + String.format(Locale.ROOT, "  (%+.1f oct)", u.depth * Math.log(250) / Math.log(2));
            if (n.equals("pitch")) return d + " st";
            return d;
        }
        /** The selected curve's phase at the playhead (-1: not sounding). */
        double phaseNow(Clip c, Curve u) {
            if (lab.benchOn || !lab.playing) return -1;
            double t = lab.playPos;
            if (laneMode) { Curve.Lane l = lab.lanes.get(cur); if (t < l.start || t >= l.end()) return -1; return u.phase((t - l.start) / (u.len > 0 ? u.len : l.dur)); }
            if (c == null || t < c.start || t >= c.end()) return -1;
            return u.phase((t - c.start) / (u.len > 0 ? u.len : c.dur));
        }
    }

    // =====================================================================
    public static void main(String[] args) throws Exception {
        if (args.length > 1 && args[0].equals("--bank")) { bankProjects(Arrays.asList(args).subList(1, args.length)); return; }
        if (args.length > 0 && args[0].equals("--render")) {
            List<String> a = new ArrayList<>(Arrays.asList(args).subList(1, args.length));
            boolean mono = a.remove("--mono"), norm = a.remove("--normalize"), trim = !a.remove("--no-trim");
            double key = 0;
            int ki = a.indexOf("--key");
            if (ki >= 0 && ki + 1 < a.size()) { key = Double.parseDouble(a.get(ki + 1)); a.remove(ki + 1); a.remove(ki); }
            Path proj = a.size() > 0 ? Paths.get(a.get(0)) : PROJECT_FILE;
            Path outw = a.size() > 1 ? Paths.get(a.get(1)) : DIR.resolve("renders").resolve("sfx-render.wav");
            double[] tv = new double[TRACKS];
            Arrays.fill(tv, 1.0);
            boolean[] mu = new boolean[TRACKS];
            List<Clip> cs = parseProject(proj, new boolean[1], tv, mu);
            cs = Guitarist.performProject(Files.readAllLines(proj), cs);
            double peak = renderFile(cs, tv, mu, Chain.of(Files.readAllLines(proj)), outw, outw.toString().toLowerCase(Locale.ROOT).endsWith(".ogg"), mono, norm, trim, key);
            System.out.printf(Locale.ROOT, "rendered %d clips, %.2fs -> %s (peak %.3f%s)%n",
                    cs.size(), timelineEnd(cs) + Space.tail(Space.parse(Files.readAllLines(proj))), outw, peak, key != 0 ? String.format(Locale.ROOT, ", key %+.2f st", key) : "");
            return;
        }
        if (args.length > 0 && args[0].equals("--check")) {
            List<String> fams = args.length > 1 ? Arrays.asList(args).subList(1, args.length) : familyNames();
            int bad = 0;
            for (String fam : fams) {
                List<String> probs = SfxFormat.validateFamily(Files.readAllLines(familyFile(fam)));
                System.out.println(fam + ".sfx: " + (probs.isEmpty() ? "clean (family format " + SfxFormat.FAMILY_FORMAT + ")" : probs.size() + " problem" + (probs.size() == 1 ? "" : "s")));
                for (String p : probs) System.out.println("  " + p);
                if (!probs.isEmpty()) bad++;
            }
            System.exit(bad == 0 ? 0 : 1);
        }
        if (args.length > 0 && args[0].equals("--bake")) {
            List<String> a = new ArrayList<>(Arrays.asList(args).subList(1, args.length));
            Path out = Paths.get(opt(a, "--out", BAKE_DIR.toString()));
            int q = Integer.parseInt(opt(a, "--quality", "5"));
            List<String> fams = a.isEmpty() ? familyNames() : a;
            bake(fams, out, q, System.out::println);
            return;
        }
        if (args.length > 0 && args[0].equals("--forge")) {
            List<String> a = new ArrayList<>(Arrays.asList(args).subList(1, args.length));
            boolean wav = a.remove("--wav"), stereo = a.remove("--stereo");
            String name = opt(a, "--name", null), root = opt(a, "--root", "C2"), reg = opt(a, "--register", "nearest"),
                   ks = opt(a, "--keys", null), ns = opt(a, "--ns", "bubbys_world"),
                   ep = opt(a, "--event-prefix", "spell_"), pp = opt(a, "--path-prefix", "spells/");
            if (a.isEmpty()) {
                System.out.println("usage: --forge <sound.ogg|project.sfx> [--name n] [--root C2] [--register nearest|0|1|2] [--keys 0,2,4,7,9,...] [--wav] [--stereo] [--ns bubbys_world] [--event-prefix spell_] [--path-prefix spells/]");
                return;
            }
            Path src = Paths.get(a.get(0));
            int[] keys = ks == null ? FORGE_KEYS : Arrays.stream(ks.split(",")).mapToInt(x -> Integer.parseInt(x.trim())).toArray();
            forge(src, forgeName(name != null ? name : src.getFileName().toString()), parseNote(root),
                  reg.equals("nearest") ? null : Integer.valueOf(reg), keys, !wav, !stereo, ns, ep, pp, System.out::println);
            return;
        }
        SfxLab lab = new SfxLab();
        Thread audio = new Thread(() -> {
            try { lab.audioLoop(); } catch (LineUnavailableException e) { e.printStackTrace(); System.exit(1); }
        }, "audio");
        audio.setDaemon(true);
        audio.setPriority(Thread.MAX_PRIORITY);
        audio.start();

        SwingUtilities.invokeLater(() -> {
            JFrame f = new JFrame("SynthLab SFX — timeline workbench");
            f.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            f.addWindowListener(new WindowAdapter() {
                @Override public void windowClosing(WindowEvent e) { lab.saveProject(true); if (lab.benchDirty) lab.saveBench(true); }
            });
            f.add(lab, BorderLayout.CENTER);
            lab.frame = f;
            f.pack();
            f.setLocationRelativeTo(null);
            f.setVisible(true);
            if (lab.browserOn) { lab.browserOn = false; lab.showBrowser(true); }
            if (lab.instBrowserOn) { lab.instBrowserOn = false; lab.showInstBrowser(true); }
            if (lab.bpanelOn) { lab.bpanelOn = false; lab.showBenchPanel(true); }
            if (lab.shapesOn) { lab.shapesOn = false; lab.showShapes(true); }
            lab.requestFocusInWindow();
        });
    }
}
