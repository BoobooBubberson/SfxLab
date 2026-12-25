#!/usr/bin/env bash
# tests/run.sh [--bless]
# Compiles the runtime, the GUI and the tests into .build/test, then runs:
#   CoreTest   RegulatorCore (runtime only): matching, the three crank models, levers, events, signals, pen, blueprint
#   ConductedTest  the machine as the game conducts it (runtime only): the verbs, the aim, every default recipe by the casts
#   BakeTest   the baked partials format (runtime only): quantisation bounds, silence, residual gain
#   FormatTest the family format (runtime only): fixtures validate clean and re-write stably; injected problems are named
#   GuiCheck   the regulator panel and the machine window, headless (never saves)
#   MusicCheck the timeline's tempo, grid, loop region and instruments, headless (never saves; tests/fixtures/music)
#   ShapeCheck control curves, lanes, the notch and the second filter (runtime), the shapes panel headless (never saves)
#   GuitarCheck the guitarist: voicing chords on strings, strums, cuts, ring, scratches, the lab
#   UiCheck    the hotbar, the instrument browser, the key table (hint line, F1, ctrl+K), menu shortcut columns
#   MenuCheck  the right-click menus with a full bank: each fits a screen, every instrument in reach, a kit swap picked
#   PadCheck   the step grid's rows and the song's drums stay together; removing instruments without notes
#   LayerCheck layered instruments: bank and project lines, melodic layers following the head, the roll, making one
#   AmpCheck   the track amp and the pluck's feedback / pick pos: format, bit-identity when off, both render paths, the lab
#   OscCheck   the osc clip type: band-limited waves, pulse width, sync, key track, both render paths, the lab
#   CompCheck  the track compressor: format, bit-identity when off, the curve, attack and release, before an amp, the lab
#   TrackCheck more tracks (a project's own count; move, insert, remove a track whole) and trims: fader lanes after the amp
#   CurveCheck curves as blocks on the timeline: sections carry them, the strips (pick, drag, box, copy, split, open)
#   MixCheck   track solo, the track and mix meters, loudness (LUFS), safer saves and the versions they keep
#   EqCheck    the track equaliser: off is off, the response it has against the one it draws, sends, the lab
#   SpaceCheck the echo and room: off is off, the defaults, times, length, thinning, ducking, tempo, the lab
#   MasterCheck the master stage: glue, volume, warmth, the look-ahead limiter; exports in place, comparing, the lab
#   jit-size   no runtime method near HotSpot's 8000-bytecode compile limit (past it a method only ever runs interpreted)
#   golden.sh  the reference renders, bit-identical to tests/golden.md5 (--bless accepts new ones)
# Both run in a scratch workspace, .build/test/ws: the frozen family and project files in tests/fixtures/ (so
# authoring never turns the suite red; refresh them with tests/fixtures.sh when you choose), with samples/ and the
# forge/ analysis cache linked in from the checkout.
# Exits non-zero if anything fails.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
CLS=.build/test/classes
rm -rf "$CLS"; mkdir -p "$CLS"
javac -encoding UTF-8 -d "$CLS" $(find runtime -name '*.java') SfxLab.java tools/bench/BenchRender.java tests/*.java || exit 1
WS=$PWD/.build/test/ws
rm -rf "$WS"; mkdir -p "$WS"
cp -r tests/fixtures/regulator tests/fixtures/projects "$WS/"
mkdir -p forge   # the analysis cache: absent in a fresh clone, and a dangling link fails its writes
for d in samples forge tools; do ln -s "$PWD/$d" "$WS/$d"; done
export SFXLAB_DIR="$WS"
status=0
echo "== CoreTest";  java -cp "$CLS" CoreTest | grep -vE '^PASS|^  ' ; [ "${PIPESTATUS[0]}" -eq 0 ] || status=1
echo "== ConductedTest"; java -cp "$CLS" ConductedTest | grep -vE '^PASS' ; [ "${PIPESTATUS[0]}" -eq 0 ] || status=1
echo "== BakeTest";  java -cp "$CLS" BakeTest | grep -vE '^PASS' ; [ "${PIPESTATUS[0]}" -eq 0 ] || status=1
echo "== FormatTest"; java -cp "$CLS" FormatTest tests/fixtures/regulator | grep -vE '^PASS' ; [ "${PIPESTATUS[0]}" -eq 0 ] || status=1
echo "== GuiCheck";  java -Djava.awt.headless=true -cp "$CLS" GuiCheck "$PWD/.build/test/shots" | grep -vE '^PASS' ; [ "${PIPESTATUS[0]}" -eq 0 ] || status=1
echo "== MusicCheck"; java -Djava.awt.headless=true -cp "$CLS" MusicCheck "$PWD/tests/fixtures/music" "$PWD/.build/test/music" | grep -vE '^PASS' ; [ "${PIPESTATUS[0]}" -eq 0 ] || status=1
echo "== ShapeCheck"; java -Djava.awt.headless=true -Dsfxlab.noautosave=true -cp "$CLS" ShapeCheck "$PWD/.build/test/shots" | grep -vE '^PASS' ; [ "${PIPESTATUS[0]}" -eq 0 ] || status=1
echo "== UiCheck"; java -Djava.awt.headless=true -Dsfxlab.noautosave=true -cp "$CLS" UiCheck "$PWD/tests/fixtures/music/kit_tr.sfx" "$PWD/.build/test/shots" | grep -vE '^PASS' ; [ "${PIPESTATUS[0]}" -eq 0 ] || status=1
echo "== MenuCheck"; java -Djava.awt.headless=true -Dsfxlab.noautosave=true -cp "$CLS" MenuCheck "$PWD/instrument-bank.sfx" "$PWD/tests/fixtures/music/kit_tr.sfx" "$PWD/.build/test/shots" | grep -vE '^PASS' ; [ "${PIPESTATUS[0]}" -eq 0 ] || status=1
echo "== PadCheck"; java -Djava.awt.headless=true -Dsfxlab.noautosave=true -cp "$CLS" PadCheck "$PWD/instrument-bank.sfx" "$PWD/tests/fixtures/music/kit_tr.sfx" "$PWD/.build/test/shots" | grep -vE '^PASS' ; [ "${PIPESTATUS[0]}" -eq 0 ] || status=1
echo "== LayerCheck"; java -Djava.awt.headless=true -Dsfxlab.noautosave=true -cp "$CLS" LayerCheck "$PWD/instrument-bank.sfx" "$PWD/tests/fixtures/music/kit_tr.sfx" | grep -vE '^PASS' ; [ "${PIPESTATUS[0]}" -eq 0 ] || status=1
echo "== AmpCheck"; java -Djava.awt.headless=true -Dsfxlab.noautosave=true -cp "$CLS" AmpCheck | grep -vE '^PASS' ; [ "${PIPESTATUS[0]}" -eq 0 ] || status=1
echo "== GuitarCheck"; java -Djava.awt.headless=true -Dsfxlab.noautosave=true -cp "$CLS" GuitarCheck | grep -vE '^PASS' ; [ "${PIPESTATUS[0]}" -eq 0 ] || status=1
echo "== OscCheck"; java -Djava.awt.headless=true -Dsfxlab.noautosave=true -Dosccheck.shot="$PWD/.build/test/shots/osc_panel.png" -cp "$CLS" OscCheck | grep -vE '^PASS' ; [ "${PIPESTATUS[0]}" -eq 0 ] || status=1
echo "== CompCheck"; java -Djava.awt.headless=true -Dsfxlab.noautosave=true -cp "$CLS" CompCheck | grep -vE '^PASS' ; [ "${PIPESTATUS[0]}" -eq 0 ] || status=1
echo "== TrackCheck"; java -Djava.awt.headless=true -Dsfxlab.noautosave=true -cp "$CLS" TrackCheck | grep -vE '^PASS' ; [ "${PIPESTATUS[0]}" -eq 0 ] || status=1
echo "== CurveCheck"; java -Djava.awt.headless=true -Dsfxlab.noautosave=true -cp "$CLS" CurveCheck "$PWD/.build/test/shots" | grep -vE '^PASS' ; [ "${PIPESTATUS[0]}" -eq 0 ] || status=1
echo "== MixCheck"; java -Djava.awt.headless=true -Dsfxlab.noautosave=true -cp "$CLS" MixCheck "$PWD/.build/test/shots" | grep -vE '^PASS' ; [ "${PIPESTATUS[0]}" -eq 0 ] || status=1
echo "== EqCheck"; java -Djava.awt.headless=true -Dsfxlab.noautosave=true -cp "$CLS" EqCheck "$PWD/.build/test/shots" | grep -vE '^PASS' ; [ "${PIPESTATUS[0]}" -eq 0 ] || status=1
echo "== SpaceCheck"; java -Djava.awt.headless=true -Dsfxlab.noautosave=true -cp "$CLS" SpaceCheck | grep -vE '^PASS' ; [ "${PIPESTATUS[0]}" -eq 0 ] || status=1
echo "== MasterCheck"; java -Djava.awt.headless=true -Dsfxlab.noautosave=true -cp "$CLS" MasterCheck "$PWD/.build/test/shots" | grep -vE '^PASS' ; [ "${PIPESTATUS[0]}" -eq 0 ] || status=1
# HotSpot never JIT-compiles a method past 8000 bytecodes (it stays in the interpreter, 6-7x slower: Engine.clipSample
# reached 8451 on 2026-12-08 and the game's score stuttered until it was split). Fail well before the cliff.
echo "== jit-size"; big=$(for c in "$CLS"/sfxlab/runtime/*.class; do javap -c -p "$c" | awk -v C="$(basename "$c" .class)" '/^  [a-zA-Z].*\(/ {name=$0} /^ *[0-9]+: / {split($1,a,":"); last[name]=a[1]} END {for (n in last) if (last[n] > 7000) print "FAIL " C ": " last[n] " bytecodes (limit 8000, guard 7000):" n}'; done)
[ -z "$big" ] && echo "ALL PASS" || { echo "$big"; status=1; }
echo "== golden";    tests/golden.sh "$PWD/$CLS" "${1:-}" || status=1
[ $status -eq 0 ] && echo "ALL GREEN" || echo "SOMETHING FAILED"
exit $status
