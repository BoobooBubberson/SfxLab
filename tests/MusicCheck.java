import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.List;
import java.awt.Rectangle;
import sfxlab.runtime.*;

/** Headless checks of the timeline's music features: tempo and grid, the loop region, and instruments (the format,
 *  filling notes in from their instrument, turning a scripted piece into instruments without changing a sample of it,
 *  edits that reach every note following the instrument and none that override it, undo). Never saves.
 *  Args: the music fixtures folder (tests/fixtures/music), a scratch folder for renders. */
public class MusicCheck {
    static int fails = 0;
    static void check(String what, boolean ok) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }

    static List<String> wholeLines(List<Clip> cs) {
        ArrayList<String> out = new ArrayList<>();
        for (Clip c : cs) out.add(SfxFormat.clipLine(c));
        return out;
    }
    static String md5(Path f) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(Files.readAllBytes(f)));
    }

    static java.awt.event.MouseEvent press(SfxLab lab, int x, int y, boolean right, boolean shift) {
        int mods = (right ? java.awt.event.InputEvent.BUTTON3_DOWN_MASK : java.awt.event.InputEvent.BUTTON1_DOWN_MASK) | (shift ? java.awt.event.InputEvent.SHIFT_DOWN_MASK : 0);
        return new java.awt.event.MouseEvent(lab, java.awt.event.MouseEvent.MOUSE_PRESSED, 0, mods, x, y, 1, false,
                right ? java.awt.event.MouseEvent.BUTTON3 : java.awt.event.MouseEvent.BUTTON1);
    }
    static Clip hit(int track, double start, double pitch) {
        Clip c = new Clip("hit", Sfx.TONE, track, start, 0.2, 1000 + (long) (start * 1000) + track);
        c.p[Sfx.P_PITCH] = pitch;
        return c;
    }

    static void shot(SfxLab lab, Path out, String name) throws Exception {
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(lab.getWidth(), lab.getHeight(), java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = img.createGraphics();
        lab.paint(g);
        g.dispose();
        javax.imageio.ImageIO.write(img, "png", out.resolve(name).toFile());
    }
    static double peak(double[] l, double[] r) { double m = 0; for (int i = 0; i < l.length; i++) m = Math.max(m, Math.max(Math.abs(l[i]), Math.abs(r[i]))); return m; }

    /** Jam mode: the pads and keys, loop recording (quantize, tracks, passes joining at the wrap, undo by pass, the
     *  ear-vs-engine timing), the jam engine's sustain and release, the step grid. */
    static void jam(SfxLab lab, Path music, Path out) throws Exception {
        lab.clearWorkspace();
        lab.setSize(1400, 931);
        lab.pps = 100; lab.scroll = 0;
        Files.deleteIfExists(SfxLab.INST_BANK);
        SfxLab.bankProjects(List.of(music.resolve("kit_audition.sfx").toString()));
        lab.kitFromBank();
        long filled = Arrays.stream(lab.pads).filter(Objects::nonNull).count();
        check("the bank's drum kit fills the pads, kick first and snare with its body layered on: " + String.join(" ", Arrays.stream(lab.pads).map(String::valueOf).toList()),
              "kick".equals(lab.pads[0]) && "snare+snare_body".equals(lab.pads[1]) && Arrays.asList(lab.pads).contains("tom+tom_thump") && filled == 7);
        check("drum names: open_hat, kick2, big_tom and 909_clap are drums; marimba and bell aren't",
              SfxLab.drummy("open_hat") && SfxLab.drummy("kick2") && SfxLab.drummy("big_tom") && SfxLab.drummy("909_clap") && !SfxLab.drummy("marimba") && !SfxLab.drummy("bell"));
        Clip bell = new Clip("bell", Sfx.TONE, 0, 0, 0.8, 7);
        bell.p[Sfx.P_PITCH] = 19; bell.p[Sfx.P_REL] = 0.3;
        lab.insts.put("bell", bell);
        lab.jamKeys = null; lab.curInst = "kick";
        lab.autoKeys();
        check("the keys take the first instrument that isn't a drum, A on the C at or below its pitch (E4 → C4)", "bell".equals(lab.jamKeys) && lab.jamC == 15);
        String txt = lab.projectText();
        String[] keep = lab.pads.clone();
        lab.loadMusic(Arrays.asList(txt.split("\n")));
        check("the pads and keys survive the project file (`pads`, `jamkeys` lines)", Arrays.equals(keep, lab.pads) && "bell".equals(lab.jamKeys) && lab.jamC == 15
              && txt.contains("\npads kick snare+snare_body"));
        List<Clip> rt = SfxFormat.parseProject(Arrays.asList(txt.split("\n")), new boolean[1], null, null);
        check("the runtime's parser reads past them", rt.isEmpty());

        int hr = Arrays.asList(lab.pads).indexOf("hat");
        lab.toggleJam();
        check("ctrl+J: jam mode", lab.jamOn);
        lab.jamQ.clear();
        lab.keyDown(java.awt.event.KeyEvent.VK_K, 12, false, 0);
        SfxLab.JamHit kh = lab.jamQ.poll();
        check("K is the next C up: the bell at C5", kh != null && kh.hold() && kh.c().p[Sfx.P_PITCH] == 27 && "bell".equals(kh.c().name));
        lab.releaseKey(java.awt.event.KeyEvent.VK_K, 100);
        check("letting go queues its release", lab.jamRelQ.poll() == kh.c());
        lab.hitPad(1, true, 0);
        SfxLab.JamHit s1 = lab.jamQ.poll(), s2 = lab.jamQ.poll();
        check("a pad plays every layer; shift: a ghost note", s1 != null && s2 != null && "snare".equals(s1.c().name) && "snare_body".equals(s2.c().name)
              && !s1.hold() && Math.abs(s1.c().p[Sfx.P_LEVEL] - lab.insts.get("snare").p[Sfx.P_LEVEL] * SfxLab.GHOST) < 1e-9);
        lab.jamQ.clear(); lab.jamRelQ.clear();

        // ---- the jam engine: a held note sustains past its length, then rings out one release after the key comes up
        Engine je = new Engine();
        ArrayList<Clip> live = new ArrayList<>(); HashSet<Clip> held = new HashSet<>();
        double[] l = new double[Sfx.BLOCK], r = new double[Sfx.BLOCK];
        Clip hn = lab.jamNote(bell, 19, 0.3, false);
        lab.jamQ.add(new SfxLab.JamHit(hn, true));
        double pk = 0;
        int blocks2s = (int) (2.0 * Sfx.SR / Sfx.BLOCK);
        for (int b = 0; b < blocks2s; b++) { lab.jamBlock(je, live, held, l, r); if (b > blocks2s - 20) pk = Math.max(pk, peak(l, r)); }
        check(String.format(Locale.ROOT, "a held key still sounds after 2 s, past its 0.3 s length (peak %.3f)", pk), pk > 0.01);
        lab.jamRelQ.add(hn);
        double after = 0;
        for (int b = 0; b < (int) (0.5 * Sfx.SR / Sfx.BLOCK); b++) { lab.jamBlock(je, live, held, l, r); after = peak(l, r); }
        check(String.format(Locale.ROOT, "released: its end is one release (0.3 s) out, so half a second later the note is done (dur %.2f, now %.2f)", hn.dur, je.t - hn.start),
              hn.end() < je.t && hn.end() > je.t - 0.3);
        for (int b = 0; b < (int) (1.5 * Sfx.SR / Sfx.BLOCK); b++) lab.jamBlock(je, live, held, l, r);
        check("and once its tail has rung out the jam engine drops it", live.isEmpty() && je.voices.isEmpty());

        // ---- recording
        lab.setTempo(120, 4, 4, false);
        lab.gridIdx = 5; lab.snapOn = true;           // 1/16 = 0.125 s
        lab.loopA = lab.loopB = 0; lab.metronome = false;
        lab.playPos = 0.5;
        lab.startRec();
        check("R with no loop region: two bars at the playhead, looping, the click on, playing", lab.loopA == 0 && Math.abs(lab.loopB - 4) < 1e-9
              && lab.loopOn && lab.metronome && lab.recOn && lab.playing);
        int undo0 = lab.undoStack.size();
        lab.heardPos = 1.03; lab.heardAt = 1000;
        lab.hitPad(0, false, 1000);
        List<Clip> pc = lab.pendingClips();
        check("a kick heard at 1.03 s lands at 1.0 (1/16 grid) on the first empty track, waiting for the loop",
              pc.size() == 1 && Math.abs(pc.get(0).start - 1.0) < 1e-9 && pc.get(0).track == 0 && lab.clips.isEmpty());
        lab.hitPad(1, false, 1500);   // heard 1.53 s → 1.5
        pc = lab.pendingClips();
        check("half a second later the snare and its body: 1.5 s, the snare on a new track and its body layer on the snare's (2026-12-08)",
              pc.size() == 3 && pc.get(1).start == 1.5 && pc.get(1).track == 1 && pc.get(2).track == 1);
        check("one undo step for the pass, however many hits", lab.undoStack.size() == undo0 + 1);
        lab.passSeq++;
        synchronized (lab.lock) { lab.commitPass(); }
        check("the loop comes round: the pass joins the timeline", lab.clips.size() == 3 && lab.pendingClips().isEmpty());
        lab.hitPad(0, false, 2000);   // heard 2.03 s, a new pass
        check("the next pass's first hit takes its own undo step, and a kick goes on the kick's track", lab.undoStack.size() == undo0 + 2 && lab.pendingClips().get(0).track == 0);
        lab.heardPos = -0.02; lab.heardAt = 3000; lab.playPos = 0.01;   // the engine has wrapped, the ear hasn't
        check(String.format(Locale.ROOT, "heard time folds into the loop: -0.02 s is 3.98 s (%.3f)", lab.recTime(3000)), Math.abs(lab.recTime(3000) - 3.98) < 1e-9);
        lab.hitPad(hr, false, 3000);
        Clip top = lab.pendingClips().get(lab.pendingClips().size() - 1);
        boolean waitsNone;
        synchronized (lab.lock) { waitsNone = lab.pending.get(lab.pending.size() - 1).waits == 0; }
        check("a hat a hair before the downbeat goes to the top of the loop; the engine already wrapped, so it joins at the next wrap",
              top.start == 0 && "hat".equals(top.name) && waitsNone);
        lab.heardPos = 3.95; lab.heardAt = 4000; lab.playPos = 3.98;   // the engine hasn't wrapped yet
        lab.hitPad(hr, false, 4000);
        int w;
        synchronized (lab.lock) { w = lab.pending.get(lab.pending.size() - 1).waits; }
        check("...and when the engine hasn't wrapped yet, it sits out one wrap (no flam on the hit you just heard)", w == 1);
        lab.heardPos = 2.0; lab.heardAt = 5000;
        lab.keyDown(java.awt.event.KeyEvent.VK_A, 0, false, 5000);
        lab.releaseKey(java.awt.event.KeyEvent.VK_A, 5250);
        Clip kn = lab.pendingClips().stream().filter(c -> c.name.equals("bell")).findFirst().orElse(null);
        check("a held key records its held time plus the release (0.25 + 0.3 s), at C4", kn != null && Math.abs(kn.dur - 0.55) < 1e-9 && kn.p[Sfx.P_PITCH] == 15);
        lab.recQuant = false;
        lab.heardPos = 2.71; lab.heardAt = 6000;
        lab.hitPad(0, false, 6000);
        check("quantize off: as played", Math.abs(lab.pendingClips().get(lab.pendingClips().size() - 1).start - 2.71) < 1e-9);
        lab.recQuant = true;
        lab.stopRec();
        check("R stops; while the loop still plays the take waits for the wrap", !lab.recOn && !lab.pendingClips().isEmpty());
        lab.playing = false;
        lab.flushPending();
        check("stopped: everything joins", lab.pendingClips().isEmpty() && lab.clips.size() == 8);
        lab.doUndo();
        check("ctrl+Z takes back the second pass", lab.clips.size() == 3);

        // ---- the step grid
        java.awt.event.KeyEvent ch = new java.awt.event.KeyEvent(lab, java.awt.event.KeyEvent.KEY_PRESSED, 0, java.awt.event.InputEvent.CTRL_DOWN_MASK, java.awt.event.KeyEvent.VK_H, 'h');
        java.awt.event.KeyEvent cz = new java.awt.event.KeyEvent(lab, java.awt.event.KeyEvent.KEY_PRESSED, 0, java.awt.event.InputEvent.CTRL_DOWN_MASK, java.awt.event.KeyEvent.VK_Z, 'z');
        check("in jam mode ctrl+H stays put (H alone would flip to the bench) while ctrl+Z gets through", lab.jamKey(ch) && !lab.jamKey(cz));
        lab.toggleSteps();
        check("ctrl+G: the step grid", lab.inSteps());
        lab.stepPaint = 1;
        lab.applyStep(1, 40);   // snare, 40 sixteenths in = 5 s
        List<Clip> sn = lab.cellNotes(lab.specInsts(lab.pads[1]), 5.0, 0.125);
        check("a cell: a hit of every layer, on their tracks", sn.size() == 2 && sn.stream().allMatch(c -> c.start == 5.0) && sn.get(0).track == 1);
        lab.applyStep(1, 40);
        check("painting over a hit doesn't double it", lab.cellNotes(lab.specInsts(lab.pads[1]), 5.0, 0.125).size() == 2);
        double sb = lab.insts.get("snare").p[Sfx.P_LEVEL];
        lab.cycleAccent(sn);
        boolean gh = Math.abs(sn.get(0).p[Sfx.P_LEVEL] - sb * SfxLab.GHOST) < 1e-9;
        lab.cycleAccent(sn);
        boolean ac = Math.abs(sn.get(0).p[Sfx.P_LEVEL] - Math.min(1, sb * SfxLab.ACCENT)) < 1e-9;
        lab.cycleAccent(sn);
        check("shift-click: normal → ghost → accent → normal", gh && ac && Math.abs(sn.get(0).p[Sfx.P_LEVEL] - sb) < 1e-9);
        lab.applyStep(0, 40);
        List<Clip> kk = lab.cellNotes(lab.specInsts(lab.pads[0]), 5.0, 0.125);
        lab.cycleAccent(kk); lab.cycleAccent(kk);
        check("the kick is at full level already: ghost → normal (no accent to give)", Math.abs(kk.get(0).p[Sfx.P_LEVEL] - 1) < 1e-9);
        int y = lab.tracksY() + hr * lab.stepRowH() + 5;
        lab.stepsPress(press(lab, lab.xOf(6.0) + 3, y, false, false), lab.xOf(6.0) + 3, y);
        lab.stepsDrag(lab.xOf(6.25) + 3, y);
        lab.stepsDrag(lab.xOf(6.5) + 3, y);
        long hats = lab.clips.stream().filter(c -> c.name.equals("hat") && c.start >= 6 - 1e-9 && c.start < 6.6).count();
        check("click a hat cell at 6 s and drag: a hit in every cell passed over (" + hats + ")", hats == 5);
        lab.dragMode = SfxLab.DR_NONE;
        lab.stepsPress(press(lab, lab.xOf(6.25) + 3, y, true, false), lab.xOf(6.25) + 3, y);
        lab.dragMode = SfxLab.DR_NONE;
        check("right-click erases", lab.clips.stream().filter(c -> c.name.equals("hat") && c.start >= 6 - 1e-9 && c.start < 6.6).count() == 4);

        // ---- pictures
        lab.scroll = 0; lab.pps = 160;
        lab.loopA = 4; lab.loopB = 8; lab.loopOn = true;
        lab.recOn = true; lab.recCount = 12;
        shot(lab, out, "steps.png");
        lab.stepsOn = false;
        synchronized (lab.lock) { lab.pending.add(new SfxLab.Pending(SfxLab.twin(lab.clips.get(0)), 0)); lab.pending.get(0).c.start = 6.75; }
        shot(lab, out, "jam.png");
        synchronized (lab.lock) { lab.pending.clear(); }
        lab.recOn = false; lab.playing = false;
        lab.toggleJam();
        check("ESC / ctrl+J leaves jam mode", !lab.jamOn);
        Files.deleteIfExists(SfxLab.INST_BANK);
    }

    /** Selections, repeat, clipboard, quantize, humanize, group edits; the piano roll; audition; rendered playback; names. */
    /** Sections and the big-song view: the region as a section on every track (select, cut and close, insert, repeat,
     *  the markers going along), the box (snapped, by start, past the lanes shown), lane height and zoom to fit. */
    static void sections(SfxLab lab, Path out) throws Exception {
        lab.clearWorkspace();
        lab.setSize(1400, 931);
        lab.laneH = SfxLab.LANE_FULL; lab.trackScroll = 0;
        lab.pps = 100; lab.scroll = 0;
        lab.setTempo(120, 4, 4, false);   // a bar is 2 s
        lab.gridIdx = 5; lab.snapOn = true;
        // four bars; every bar a hit on tracks 0 and 11 at its downbeat, and a long one on track 5 at its third beat ringing into the next
        synchronized (lab.lock) {
            for (int b = 0; b < 4; b++) {
                lab.clips.add(hit(0, b * 2.0, b)); lab.clips.add(hit(11, b * 2.0, b));
                Clip ring = hit(5, b * 2.0 + 1.0, b); ring.dur = 1.6; lab.clips.add(ring);
            }
        }
        lab.markers.add(new SfxLab.Marker(2.0, "B")); lab.markers.add(new SfxLab.Marker(4.0, "C"));
        java.util.function.Function<Integer, String> order = tr -> { StringBuilder sb = new StringBuilder(); lab.clips.stream().filter(c -> c.track == tr).sorted(Comparator.comparingDouble(c -> c.start)).forEach(c -> sb.append((int) c.p[Sfx.P_PITCH])); return sb.toString(); };

        check("eight full lanes show of twelve; ` fits all twelve in the same room", lab.visTracks() == 8);
        lab.toggleFitLanes();
        check("fitted: every track shown, lanes " + lab.laneH + " px, within the lanes' room", lab.visTracks() == lab.nTracks && lab.tracksH() <= lab.lanesRoom() && lab.slimLanes());
        shot(lab, out, "sections_fit.png");
        lab.toggleFitLanes();
        check("` again: full-height lanes", lab.laneH == SfxLab.LANE_FULL && lab.visTracks() == 8);

        // the box: over bar 2 (2 s .. 4 s), drawn a little loose, from lane 1 down past the last lane shown
        lab.boxX0 = lab.xOf(1.97); lab.boxX1 = lab.xOf(4.04); lab.boxY0 = lab.tracksY() + 5; lab.boxY1 = lab.laneY(11) + 5; lab.boxAdd = false; lab.boxTouch = false;
        lab.selectBox();
        check("a loose box over bar 2 snaps to it and takes the clips starting there on every track, hidden ones too; bar 1's ringing clip stays out: " + lab.selection().size(),
              lab.selection().size() == 3 && lab.selection().stream().allMatch(c -> c.start >= 2 && c.start < 4) && lab.selection().stream().anyMatch(c -> c.track == 11));
        lab.boxTouch = true; lab.selectBox();
        check("alt: whatever the box touches (bar 1's ring comes too)", lab.selection().size() == 4);
        lab.pps = 10;
        check("zoomed out, the box snaps to the bar rather than a 1.25 px sixteenth", Math.abs(lab.boxGrid() - 2.0) < 1e-9);
        lab.pps = 100;

        lab.setLoopRegion(2.0, 4.0);
        lab.selectRegion();
        check("ctrl+shift+A: the region's clips on every track", lab.selection().size() == 3 && lab.selection().stream().allMatch(c -> (int) c.p[Sfx.P_PITCH] == 1));
        lab.copyRegion(true);
        check("ctrl+shift+X: bar 2 out and the gap closed (tracks read 0 2 3), its marker gone, the next one moved up",
              order.apply(0).equals("023") && order.apply(11).equals("023") && order.apply(5).equals("023") && lab.clips.size() == 9
              && lab.markers.size() == 1 && lab.markers.get(0).name.equals("C") && Math.abs(lab.markers.get(0).t - 2.0) < 1e-9 && !lab.loopRegion());
        Clip ring3 = lab.clips.stream().filter(c -> c.track == 5 && (int) c.p[Sfx.P_PITCH] == 3).findFirst().orElseThrow();
        check("a clip keeps its place in its bar when the song closes up (the third beat)", Math.abs(ring3.start - 5.0) < 1e-9);
        lab.insertPaste(5.9);   // near bar 4's line (6 s), now the end of the song
        check("ctrl+shift+V near a bar line: the section goes in on the line (0 2 3 1), its marker back, the region on it",
              order.apply(0).equals("0231") && order.apply(5).equals("0231") && lab.markers.stream().anyMatch(m -> m.name.equals("B") && Math.abs(m.t - 6.0) < 1e-9)
              && Math.abs(lab.loopA - 6.0) < 1e-9 && Math.abs(lab.loopB - 8.0) < 1e-9);
        lab.insertPaste(0.1);
        check("inserted at the top: everything moves a bar later (1 0 2 3 1), a section's name is not doubled",
              order.apply(0).equals("10231") && order.apply(11).equals("10231") && lab.markers.stream().filter(m -> m.name.equals("B")).count() == 1
              && lab.clips.stream().filter(c -> c.track == 5).mapToDouble(c -> c.start).min().orElse(-1) == 1.0);
        lab.setLoopRegion(2.0, 4.0);
        lab.repeatRegion();
        check("ctrl+shift+D: the region repeated after itself, the rest later (1 0 0 2 3 1), the region on the copy",
              order.apply(0).equals("100231") && lab.clips.size() == 18 && Math.abs(lab.loopA - 4.0) < 1e-9 && Math.abs(lab.loopB - 6.0) < 1e-9);
        lab.openGap();
        check("a gap the region's length opens at its start", lab.regionClips().isEmpty() && order.apply(0).equals("100231") && lab.clips.stream().filter(c -> c.track == 0).mapToDouble(c -> c.start).max().orElse(0) == 12.0);
        for (int k = 0; k < 5; k++) lab.doUndo();
        check("each of those is one undo: five back, the four bars as they were", order.apply(0).equals("0123") && lab.clips.size() == 12 && lab.markers.size() == 2);

        lab.zoomFit(false);
        double end = lab.clips.stream().mapToDouble(Clip::end).max().orElse(0);
        check("Z: the whole song in the window", lab.xOf(0) >= lab.tlX() && lab.xOf(end) <= lab.getWidth() - 12 && lab.xOf(end) > lab.getWidth() * 0.8);
        lab.zoomFit(false);
        check("Z again: the zoom before", lab.pps == 100 && lab.scroll == 0);
        lab.pps = 2; lab.toggleFitLanes();
        shot(lab, out, "sections_far.png");   // painting at the zoom floor with slim lanes must not throw
        lab.toggleFitLanes(); lab.pps = 100;
        lab.loopA = lab.loopB = 0; lab.loopOn = false;
    }

    static void arrangement(SfxLab lab, Path music) throws Exception {
        lab.clearWorkspace();
        lab.setSize(1400, 931);
        lab.pps = 100; lab.scroll = 0;
        lab.setTempo(120, 4, 4, false);
        lab.gridIdx = 5; lab.snapOn = true;
        synchronized (lab.lock) { for (int k = 0; k < 4; k++) lab.clips.add(hit(0, k * 0.5, 0)); lab.clips.add(hit(1, 0, 7)); }

        // a selection box over track 1, beats 1-4
        lab.boxX0 = lab.xOf(-0.01); lab.boxY0 = lab.tracksY() + 2; lab.boxX1 = lab.xOf(1.9); lab.boxY1 = lab.tracksY() + 10; lab.boxAdd = false;
        lab.selectBox();
        check("a box over track 1 selects its four clips, not track 2's", lab.selection().size() == 4 && lab.selection().stream().allMatch(c -> c.track == 0));
        check("a bar of hits repeats one bar on (2 s at 120 BPM)", Math.abs(lab.repeatOffset(lab.selection()) - 2.0) < 1e-9);
        List<Clip> orig = lab.selection();
        lab.repeatSel();
        List<Clip> rep = lab.selection();
        boolean same = rep.size() == 4;
        for (int k = 0; same && k < 4; k++) same = Math.abs(rep.get(k).start - orig.get(k).start - 2) < 1e-9 && rep.get(k).seed == orig.get(k).seed;
        check("D repeats the group a bar later with the same seeds, and selects the copy", same && lab.clips.size() == 9);
        lab.copySel(false);
        lab.paste(4.1);
        double first = lab.selection().stream().mapToDouble(c -> c.start).min().orElse(-1);
        check("ctrl+V pastes at the playhead on the grid (4.1 s → 4.125)", Math.abs(first - 4.125) < 1e-9 && lab.clips.size() == 13);
        Clip lead = lab.selection().get(0);
        double l0 = lead.start;
        lab.grabGroup(lead);
        lab.moveGroup(l0 + 0.5, lead.track + 1);
        check("dragging one clip of a group moves them all, in time and track", lab.selection().stream().allMatch(c -> c.track == 1) && Math.abs(lead.start - l0 - 0.5) < 1e-9);
        lab.groupFrom = null;
        lab.humanize(lab.selection(), 0.03, 0.1);
        boolean off = lab.selection().stream().anyMatch(c -> Math.abs(c.start / 0.125 - Math.rint(c.start / 0.125)) > 1e-6);
        lab.quantizeSel();
        boolean on = lab.selection().stream().allMatch(c -> Math.abs(c.start / 0.125 - Math.rint(c.start / 0.125)) < 1e-9);
        check("humanize pushes the starts off the grid and ctrl+Q puts them back", off && on);
        lab.transposeSel(3);
        check("transposing a group moves every pitch", lab.selection().stream().allMatch(c -> c.p[Sfx.P_PITCH] == 3));
        lab.sel = lab.selection().get(1);
        lab.writeParam(lab.sel, Sfx.P_LEVEL, 0.3);
        lab.selection().get(0).p[Sfx.P_PITCH] = 5;
        lab.writeParam(lab.sel, Sfx.P_PITCH, 10);   // the lead goes 3 → 10: +7 for everyone
        check("a slider sets every selected clip; pitch moves them by the same interval", lab.selection().stream().allMatch(c -> c.p[Sfx.P_LEVEL] == 0.3)
              && lab.selection().get(0).p[Sfx.P_PITCH] == 12 && lab.sel.p[Sfx.P_PITCH] == 10);
        lab.deleteGroup();
        check("DEL removes the whole group", lab.clips.size() == 9 && lab.sel == null);

        // ---- the piano roll
        Clip src = hit(2, 0, 12); src.name = "keys";
        synchronized (lab.lock) { lab.clips.add(src); }
        lab.sel = src; lab.makeInstrument("keys", Sfx.TONE, src);
        Clip other = hit(3, 0, 0); other.name = "drone";
        synchronized (lab.lock) { lab.clips.add(other); }
        lab.makeInstrument("drone", Sfx.TONE, other);   // the current instrument now lives on another track
        lab.sel = null; lab.selTrack = 2;
        lab.toggleRoll();
        check("the roll opens track 3 and places what lives there (keys), not the current instrument (drone)", lab.inRoll() && lab.rollTrack == 2 && lab.rollTemplate().name.equals("keys"));
        lab.rollTop = 20;
        int y = lab.rowY(15) + 3, x = lab.xOf(1.06);
        lab.rollPress(press(lab, x, y, false, false), x, y);
        Clip placed = lab.sel;
        check("a click on an empty row places a keys note at that pitch, in the grid cell", placed != null && placed != src && placed.name.equals("keys")
              && placed.p[Sfx.P_PITCH] == 15 && Math.abs(placed.start - 1.0) < 1e-9 && placed.track == 2);
        lab.rollDrag(press(lab, lab.xOf(1.4), y, false, false), lab.xOf(1.4), y);   // the same press drags its length
        lab.rollRelease(); lab.dragMode = SfxLab.DR_NONE;
        check("dragging right after placing sets the length on the grid", Math.abs(placed.end() - 1.375) < 1e-9);
        Rectangle r = lab.rollRect(placed);
        lab.rollPress(press(lab, r.x + 15, r.y + 3, false, false), r.x + 15, r.y + 3);   // its body: the ends resize
        int ny = r.y + 3 - 2 * lab.rowH, nx = r.x + 15 + (int) Math.round(0.5 * lab.pps);
        lab.rollDrag(press(lab, nx, ny, false, false), nx, ny);
        lab.rollRelease(); lab.dragMode = SfxLab.DR_NONE;
        check("dragging a note two rows up and half a second on: pitch +2, start +0.5", placed.p[Sfx.P_PITCH] == 17 && Math.abs(placed.start - 1.5) < 1e-9);
        check("...and it sounded (audition)", lab.audClip != null && lab.audClip.p[Sfx.P_PITCH] == 17);
        Engine ae = new Engine();
        double[] al = new double[Sfx.BLOCK], ar = new double[Sfx.BLOCK];
        double apk = 0;
        for (int k = 0; k < 40; k++) { ae.renderBlock(List.of(lab.audClip), null, null, null, al, ar, Sfx.BLOCK); for (double v : al) apk = Math.max(apk, Math.abs(v)); }
        check("the audition clip renders on its own engine from 0 s", apk > 0.01);
        // forgiving grabs: a near miss off the end resizes rather than placing; the start is a handle too; a chord resizes together
        r = lab.rollRect(placed);
        int nClips = lab.clips.size(), ex = r.x + r.width + 2, ey = r.y + lab.rowH - 1;
        double end0 = placed.end(), st0 = placed.start;
        lab.rollPress(press(lab, ex, ey, false, false), ex, ey);
        check("a press 3 px past a note's end takes its end instead of placing another", lab.clips.size() == nClips && lab.dragMode == SfxLab.DR_RSIZE && lab.sel == placed);
        lab.rollDrag(press(lab, lab.xOf(end0 + 0.25), ey, false, false), lab.xOf(end0 + 0.25), ey);
        lab.rollRelease(); lab.dragMode = SfxLab.DR_NONE;
        check("...and dragging it lengthens the note", Math.abs(placed.end() - (end0 + 0.25)) < 1e-9 && placed.start == st0);
        r = lab.rollRect(placed);
        lab.rollPress(press(lab, r.x + 1, r.y + 3, false, false), r.x + 1, r.y + 3);
        check("a press on a note's first pixels takes its start", lab.dragMode == SfxLab.DR_RSIZEL);
        lab.rollDrag(press(lab, lab.xOf(st0 + 0.125), r.y + 3, false, false), lab.xOf(st0 + 0.125), r.y + 3);
        lab.rollRelease(); lab.dragMode = SfxLab.DR_NONE;
        check("...and dragging it moves the start while the end stays", Math.abs(placed.start - (st0 + 0.125)) < 1e-9 && Math.abs(placed.end() - (end0 + 0.25)) < 1e-9);
        int y2 = lab.rowY(21) + 3, x2 = lab.xOf(placed.start + 0.01);
        lab.rollPress(press(lab, x2, y2, false, false), x2, y2);
        lab.rollRelease(); lab.dragMode = SfxLab.DR_NONE;
        Clip third = lab.sel;
        double d3 = third.dur, d1 = placed.dur;
        lab.multi.clear(); lab.multi.add(placed); lab.multi.add(third); lab.sel = third;
        r = lab.rollRect(third);
        lab.rollPress(press(lab, r.x + r.width - 2, r.y + 3, false, false), r.x + r.width - 2, r.y + 3);
        lab.rollDrag(press(lab, lab.xOf(third.end() + 0.125), r.y + 3, false, false), lab.xOf(third.end() + 0.125), r.y + 3);
        lab.rollRelease(); lab.dragMode = SfxLab.DR_NONE;
        check("resizing one note of a selection resizes them all by as much", Math.abs(third.dur - d3 - 0.125) < 1e-9 && Math.abs(placed.dur - d1 - 0.125) < 1e-9);
        lab.rollDbl = true;
        nClips = lab.clips.size();
        int y3 = lab.rowY(10) + 3;
        lab.rollPress(press(lab, x2, y3, false, false), x2, y3);
        lab.rollRelease(); lab.dragMode = SfxLab.DR_NONE;
        check("place: double-click — a single click on empty space places nothing and clears the selection", lab.clips.size() == nClips && lab.sel == null);
        java.awt.event.MouseEvent dbl = new java.awt.event.MouseEvent(lab, java.awt.event.MouseEvent.MOUSE_PRESSED, 0, java.awt.event.InputEvent.BUTTON1_DOWN_MASK, x2, y3, 2, false, java.awt.event.MouseEvent.BUTTON1);
        lab.rollPress(dbl, x2, y3);
        lab.rollRelease(); lab.dragMode = SfxLab.DR_NONE;
        check("...and a double-click places", lab.clips.size() == nClips + 1 && lab.sel != null && lab.sel.p[Sfx.P_PITCH] == 10);
        lab.rollDbl = false;
        synchronized (lab.lock) { lab.clips.remove(lab.sel); lab.clips.remove(third); }
        lab.clearSelection();
        double pAt = lab.pitchAt(lab.tracksY() + 100); int h0 = lab.rowH;
        lab.setRowH(22, lab.tracksY() + 100);
        check("taller rows keep the pitch under the pointer", lab.rowH == 22 && Math.abs(lab.pitchAt(lab.tracksY() + 100) - pAt) <= 1);
        lab.setRowH(h0, lab.tracksY() + 100);
        r = lab.rollRect(placed);
        lab.rollPress(press(lab, r.x + r.width / 2, r.y + 3, true, false), r.x + r.width / 2, r.y + 3);
        check("right-click deletes a note in the roll", !lab.clips.contains(placed));
        // chords, stacking, folding to the key, the tall roll (pitches are semitones from A2: 3 = C3)
        lab.scaleTonic = 0; lab.scaleIdx = 1; lab.rollFold = false; lab.rollTop = 30;   // C major
        nClips = lab.clips.size();
        lab.chordIdx = 1;
        int cx = lab.xOf(3.01), cy = lab.rowY(5) + 3;   // D3
        lab.rollPress(press(lab, cx, cy, false, false), cx, cy);
        lab.rollDrag(press(lab, lab.xOf(3.5), cy, false, false), lab.xOf(3.5), cy);
        lab.rollRelease(); lab.dragMode = SfxLab.DR_NONE;
        List<Clip> ch = new ArrayList<>(lab.selection());
        double[] cps = ch.stream().mapToDouble(c -> c.p[Sfx.P_PITCH]).sorted().toArray();
        check("chord: triad on D in C major places D F A (the key's minor triad), all selected", lab.clips.size() == nClips + 3 && Arrays.equals(cps, new double[]{5, 8, 12}));
        check("...and the drag after placing sizes the whole chord", ch.stream().allMatch(c -> Math.abs(c.end() - 3.5) < 1e-9));
        lab.chordIdx = 0;
        lab.stackSel(true, 6);   // a seventh above each: C E G, of which only C is new... D+6 = C, F+6 = E, A+6 = G
        check("stacking in the key adds a copy of each selected note that many scale steps up, and selects them too", lab.clips.size() == nClips + 6 && lab.selection().size() == 6
              && lab.selection().stream().mapToDouble(c -> c.p[Sfx.P_PITCH]).max().getAsDouble() == 22);
        lab.stackSel(false, 12); int after = lab.clips.size();
        lab.stackSel(false, 12);
        check("stacking an octave skips the notes that are already there", after == nClips + 12 && lab.clips.size() == nClips + 18);   // 12 selected, 6 of their octaves exist
        List<Clip> stacked = new ArrayList<>(lab.selection());
        lab.clearSelection();
        Clip odd = hit(2, 5.0, 4); odd.name = "keys";   // C#3: not in C major
        synchronized (lab.lock) { lab.clips.add(odd); }
        lab.rollFold = true; lab.rollTop = 15; lab.foldRows();
        check("folded: the key's rows are adjacent (C D E), a note's odd row stays (C#), an empty one goes (D#)",
              lab.rowY(5) - lab.rowY(7) == lab.rowH && lab.rowY(3) - lab.rowY(5) == 2 * lab.rowH && lab.rowY(4) - lab.rowY(5) == lab.rowH && lab.rowY(7) - lab.rowY(8) == lab.rowH);
        check("...and a y maps back to its row's pitch", lab.pitchAt(lab.rowY(8) + 2) == 8 && lab.pitchAt(lab.rowY(4) + 2) == 4 && lab.pitchAt(lab.rowY(15) + 2) == 15);
        Clip lone = hit(2, 6.0, 12); lone.name = "keys";   // A3
        synchronized (lab.lock) { lab.clips.add(lone); }
        lab.sel = lone;
        lab.rollStepSel(2);
        check("folded: up moves by rows, so A goes two scale steps to C", lone.p[Sfx.P_PITCH] == 15);
        r = lab.rollRect(lone);
        lab.rollPress(press(lab, r.x + r.width / 2, r.y + 3, false, false), r.x + r.width / 2, r.y + 3);
        lab.rollDrag(press(lab, r.x + r.width / 2, r.y + 3 + 3 * lab.rowH, false, false), r.x + r.width / 2, r.y + 3 + 3 * lab.rowH);
        lab.rollRelease(); lab.dragMode = SfxLab.DR_NONE;
        check("folded: a drag three rows down lands three scale steps down (C to G)", lone.p[Sfx.P_PITCH] == 10 && Math.abs(lone.start - 6.0) < 1e-9);
        lab.rollFold = false; lab.foldRows();
        lab.rollTall = false; int shortH = lab.rollH();
        lab.rollTall = true;
        check("the tall roll runs down over the parameter panel", lab.rollH() > shortH + 200 && lab.panelY() > lab.getHeight() - 40);
        synchronized (lab.lock) { lab.clips.removeAll(stacked); lab.clips.remove(odd); lab.clips.remove(lone); }
        lab.clearSelection(); lab.scaleIdx = 0; lab.rollTop = 20;
        lab.toggleRoll();
        check("ctrl+P again: back to the tracks", !lab.inRoll());

        // ---- names and the scale survive the file; the runtime still reads the track line
        lab.trackName[0] = "drums";
        lab.scaleIdx = 2; lab.scaleTonic = 9;
        String txt = lab.projectText();
        check("track names and the scale are written", txt.contains("\ntrack 0 1.000 0 name=drums\n") && txt.contains("\nscale 9 minor\n"));
        double[] tv = new double[Sfx.TRACKS];
        SfxFormat.parseProject(Arrays.asList(txt.split("\n")), new boolean[1], tv, new boolean[Sfx.TRACKS]);
        lab.trackName[0] = null; lab.scaleIdx = 0;
        lab.loadMusic(Arrays.asList(txt.split("\n")));
        check("...read back, and the runtime's parser still takes the volume from a named track line", "drums".equals(lab.trackName[0]) && lab.scaleIdx == 2 && tv[0] == 1.0);
        check("A minor: A is in the scale, A# is not", lab.inScale(0) && !lab.inScale(1) && lab.inScale(3));

        // ---- rendered playback: the cache is the export, valid until something audible changes
        lab.loadProjectFile(music.resolve("inst_song.sfx"));
        List<Clip> cs; synchronized (lab.lock) { cs = new ArrayList<>(lab.clips); }
        double[] tvol = lab.trackVol.clone();
        float[] mix = lab.renderMix(cs, tvol, lab.mute.clone(), 0);
        Path wav = Files.createTempFile("mc", ".wav");
        SfxLab.renderFile(cs, tvol, lab.mute.clone(), wav, false, false, false, false, 0);
        byte[] wb = Files.readAllBytes(wav);
        int worst = 0, nS = (wb.length - 44) / 2;
        for (int k = 0; k < nS && k < mix.length; k++) {
            int w16 = (short) ((wb[44 + 2 * k] & 0xff) | (wb[45 + 2 * k] << 8));
            int m16 = (int) Math.max(-32768, Math.min(32767, mix[k] * 32767.0));
            worst = Math.max(worst, Math.abs(w16 - m16));
        }
        Files.deleteIfExists(wav);
        check("the rendered playback is the export, to within one 16-bit step (" + worst + ")", nS == mix.length && worst <= 1);
        lab.cache = mix; lab.cacheSeq = lab.editSeq; lab.cacheKey = lab.keyOff;
        lab.setLoopRegion(0, 1);
        boolean v1 = lab.cacheValid();
        lab.sel = cs.get(0); lab.multi.clear();
        lab.transposeSel(1);
        check("a loop region keeps the render; an edit drops it", v1 && !lab.cacheValid());

        // ---- twelve tracks, six lanes shown in the default window, scrolled
        check("12 tracks in a project that needs no more; the default window shows 8 lanes", lab.nTracks == 12 && lab.visTracks() == 8);
        lab.trackScroll = 0;
        lab.showTrack(10);
        check("showing track 11 scrolls the lanes so it is the bottom one", lab.trackScroll == 3 && lab.laneShown(10) && !lab.laneShown(2));
        Clip deep = hit(10, 0.5, 0);
        synchronized (lab.lock) { lab.clips.add(deep); }
        Rectangle dr = lab.clipRect(deep);
        check("its clips draw in the bottom lane and a click there finds track 11", dr.y > lab.tracksY() + 5 * lab.trackH() && lab.trackAt(dr.y + 4) == 10);
        String t12 = lab.projectText();
        List<Clip> rt = SfxFormat.parseProject(Arrays.asList(t12.split("\n")), new boolean[1], null, null);
        check("the project writes 12 track lines and the runtime keeps a clip on track 11 there",
              t12.split("\ntrack ").length - 1 == 12 && rt.stream().anyMatch(c -> c.track == 10));
        double[] tv6 = new double[Sfx.TRACKS]; Arrays.fill(tv6, 1.0);
        boolean[] mu6 = new boolean[Sfx.TRACKS];
        SfxLab.parseProject(music.resolve("kit_audition.sfx"), new boolean[1], tv6, mu6);
        check("a six-track file still loads: its tracks as written, the rest at full volume", tv6[11] == 1.0 && !mu6[11]);
        lab.scrollTracks(-100);
        check("scrolling stops at the first lane", lab.trackScroll == 0);
    }

    static java.awt.event.MouseEvent pressAlt(SfxLab lab, int x, int y, boolean alt) {
        int mods = java.awt.event.InputEvent.BUTTON1_DOWN_MASK | (alt ? java.awt.event.InputEvent.ALT_DOWN_MASK : 0);
        return new java.awt.event.MouseEvent(lab, java.awt.event.MouseEvent.MOUSE_PRESSED, 0, mods, x, y, 1, false, java.awt.event.MouseEvent.BUTTON1);
    }
    static void click(SfxLab lab, java.awt.event.MouseEvent e) {
        for (var ml : lab.getMouseListeners()) ml.mousePressed(e);
        for (var ml : lab.getMouseListeners()) ml.mouseReleased(e);
    }
    /** Drums (2026-12-08): kits in the bank, a drum placed and clicked as one hit, the drum strip. */
    static void drums(SfxLab lab, Path music) throws Exception {
        lab.clearWorkspace();
        lab.setSize(1400, 931);
        lab.pps = 100; lab.scroll = 0; lab.trackScroll = 0;
        Files.deleteIfExists(SfxLab.INST_BANK);
        SfxLab.bankProjects(List.of(music.resolve("kit_audition.sfx").toString(), music.resolve("kit_tr.sfx").toString()));
        var bank = SfxLab.loadBank();
        var kits = SfxLab.bankDrumsByKit(bank, SfxLab.bankKits());
        check("--bank carries a project's kit line: the bank has the tr kit, and the noise kit's unprefixed drums as other drums: " + kits.keySet(),
              kits.containsKey("tr") && kits.get("tr").contains("tr_kick") && kits.containsKey("other drums") && kits.get("other drums").contains("snare"));
        check("a drum's layers are the names it begins followed by _: tr_hat + tr_hat_b + tr_hat_c",
              SfxLab.drumNames("tr_hat", bank.keySet()).equals(List.of("tr_hat", "tr_hat_b", "tr_hat_c")));
        lab.kitFromBank("tr");
        check("filling the pads with the tr kit: its drums, with their layers: " + lab.pads[0] + " " + lab.pads[1],
              "tr_kick+tr_kick_thump".equals(lab.pads[0]) && "tr_snare+tr_snare_snappy".equals(lab.pads[1]) && !lab.insts.containsKey("kick"));
        check("the pads show a drum without its kit's prefix", lab.shortDrum("tr_open_hat").equals("open_hat") && lab.shortDrum("kick").equals("kick"));

        lab.setTempo(120, 4, 4, false);
        lab.snapOn = true; lab.gridIdx = 5;
        lab.curInst = "tr_snare_snappy";   // a layer is current: placing it places its whole drum
        lab.placeNote(2, 1.01);
        List<Clip> hit = lab.selection();
        check("double-click places every layer of the drum, on the grid, on the track, selected together",
              hit.size() == 2 && hit.stream().allMatch(c -> c.track == 2 && Math.abs(c.start - 1.0) < 1e-9)
              && hit.stream().map(c -> c.name).sorted().toList().equals(List.of("tr_snare", "tr_snare_snappy")));
        check("...and the panel shows them as a drum strip", lab.drumView() != null && lab.drumView().get(0).name.equals("tr_snare"));
        lab.placeNote(3, 2.0, true);
        check("alt+double-click places the current layer alone", lab.selection().size() == 1 && lab.sel.name.equals("tr_snare_snappy"));
        lab.placeNote(2, 3.0);
        check("a layer recorded or stepped in goes to its drum's track", lab.trackFor("tr_snare_snappy") == 2);
        Clip snappy = hit.stream().filter(c -> c.name.equals("tr_snare_snappy")).findFirst().orElseThrow();
        check("hitOf a layer: the drum's notes starting with it (not the lone layer a bar on)", lab.hitOf(snappy).size() == 2);

        // pads swapped by hand (2026-12-17): a drum comes whole, and a hit is one track whatever the pad's order
        List<Clip> keep;
        synchronized (lab.lock) { keep = new ArrayList<>(lab.clips); }
        lab.pads[0] = lab.unitSpec("tr_kick");
        check("a pad takes a drum whole: " + lab.pads[0], "tr_kick+tr_kick_thump".equals(lab.pads[0]));
        lab.pads[0] = "tr_kick_thump+tr_kick";   // a layer listed first (an old file, or layered by hand)
        lab.stepPaint = 1;
        lab.applyStep(0, 80); lab.applyStep(0, 84);
        List<Clip> kn;
        synchronized (lab.lock) { kn = lab.clips.stream().filter(c -> c.name.startsWith("tr_kick")).toList(); }
        check("a stepped hit of a pad whose layer comes first: both layers, one track " + kn.stream().map(c -> c.name + "@" + c.track).toList(),
              kn.size() == 4 && kn.stream().map(c -> c.track).distinct().count() == 1);
        lab.pads[0] = "tr_kick";                 // the head alone: erasing still takes the whole hit
        lab.stepPaint = -1;
        lab.applyStep(0, 80);
        check("erasing a head's cell takes its layers too, also ones the pad doesn't list", count(lab, "tr_kick") == 1 && count(lab, "tr_kick_thump") == 1);
        lab.pads[0] = "tr_kick_thump";           // a lone layer's pad edits that layer alone
        lab.applyStep(0, 84);
        check("...while a pad of one layer erases just that layer", count(lab, "tr_kick") == 1 && count(lab, "tr_kick_thump") == 0);
        lab.insts.remove("tr_clap"); lab.insts.remove("tr_clap_tail");
        int before = lab.insts.size();
        lab.padFromBank(9, "tr_clap", SfxLab.loadBank());
        check("a pad takes a drum from the bank: its instruments join the project, the pad plays them all: " + lab.pads[9],
              lab.pads[9] != null && lab.pads[9].equals(lab.unitSpec("tr_clap")) && lab.insts.size() > before && lab.insts.containsKey("tr_clap"));
        synchronized (lab.lock) { lab.clips.clear(); lab.clips.addAll(keep); }
        lab.kitFromBank("tr");
        lab.stepPaint = 0;

        lab.clearSelection();
        Rectangle r = lab.clipRect(snappy);
        click(lab, pressAlt(lab, r.x + r.width / 2, r.y + r.height / 2, false));
        check("a click on one layer takes the whole hit", lab.selection().size() == 2 && lab.drumView() != null);
        click(lab, pressAlt(lab, r.x + r.width / 2, r.y + r.height / 2, true));
        check("alt-click takes that layer alone (its full sliders)", lab.selection().size() == 1 && lab.drumView() == null);
        click(lab, pressAlt(lab, r.x + r.width / 2, r.y + r.height / 2, false));

        // the strip: tune +12 on the instruments moves every note of both layers; noise moves its filter
        List<Clip> dv = lab.drumView();
        Clip in = lab.insts.get("tr_snare"), inN = lab.insts.get("tr_snare_snappy");
        double p0 = in.p[Sfx.P_PITCH], c0 = inN.p[Sfx.P_CUT];
        lab.editInst = true;
        Rectangle tr = lab.drumRect(0, 1);
        lab.grabDrum(dv, 1); lab.dragDrum(tr.x + tr.width);
        lab.releaseDrum(); lab.dragMode = 0;
        Clip other = lab.notesOf(in).stream().filter(c -> Math.abs(c.start - 3.0) < 1e-9).findFirst().orElseThrow();
        check("tune +12 st: the instrument and every note of it, the hit's and another's",
              Math.abs(in.p[Sfx.P_PITCH] - (p0 + 12)) < 1e-9 && Math.abs(other.p[Sfx.P_PITCH] - (p0 + 12)) < 1e-9);
        check("...and leaves the noise layer's filter to tone", Math.abs(inN.p[Sfx.P_CUT] - c0) < 1e-9);
        dv = lab.hitOf(other);
        check("the tune macro reads +12 st against the bank's patch", Math.abs(lab.macroNow(1, dv) - 12) < 1e-9 && lab.macroNow(3, dv) == 0);
        lab.setMacro(dv, 3, 0.3); lab.setMacro(dv, 3, 0);
        check("tone up to a layer's limit (the body's low-pass is open) and back to 0: every layer at its own reference cutoff",
              Math.abs(lab.insts.get("tr_snare_snappy").p[Sfx.P_CUT] - c0) < 1e-9 && lab.insts.get("tr_snare").p[Sfx.P_CUT] == 1 && lab.macroNow(3, dv) == 0);
        lab.setMacro(dv, 1, 0);
        check("tune back to 0 (a double-click): the reference pitch and cutoff again",
              Math.abs(lab.insts.get("tr_snare").p[Sfx.P_PITCH] - p0) < 1e-9 && Math.abs(lab.insts.get("tr_snare_snappy").p[Sfx.P_CUT] - c0) < 1e-9);
        lab.doUndo(); lab.doUndo(); lab.doUndo();
        lab.doUndo();
        check("undo takes the whole strip drag back", Math.abs(lab.insts.get("tr_snare").p[Sfx.P_PITCH] - p0) < 1e-9);
        dv = lab.drumView() != null ? lab.drumView() : lab.hitOf(lab.notesOf(lab.insts.get("tr_snare")).get(0));
        lab.multi.clear(); lab.multi.addAll(dv); lab.sel = dv.get(0);
        lab.editInst = false;
        Rectangle lr = lab.drumRect(1, 1);
        lab.grabDrum(dv, 101); lab.dragDrum(lr.x + lr.width / 2);
        lab.releaseDrum(); lab.dragMode = 0;
        Clip hs = dv.get(1);
        check("a layer's level on this hit alone: the note moves, its instrument doesn't",
              Math.abs(hs.p[Sfx.P_LEVEL] - 0.5) < 0.01 && Math.abs(lab.insts.get("tr_snare_snappy").p[Sfx.P_LEVEL] - 0.5) > 0.05);
        lab.editInst = true;

        lab.loadProjectFile(music.resolve("kit_tr.sfx"));
        check("a kit project's kit line survives the lab", lab.projectText().contains("\nkit tr tr_\n"));
        Files.deleteIfExists(SfxLab.INST_BANK);
    }

    static long count(SfxLab lab, String name) { synchronized (lab.lock) { return lab.clips.stream().filter(c -> c.name.equals(name)).count(); } }
    /** Swapping instruments (2026-12-08): a part played by another instrument, a kit's drums by another kit's. */
    static void swaps(SfxLab lab, Path music) throws Exception {
        // melody: a chord of one instrument becomes the same chord, lengths and velocities of another
        lab.clearWorkspace();
        Clip a = new Clip("lead", Sfx.TONE, 0, 0, 0.5, 0); a.p[Sfx.P_PITCH] = 19; a.p[Sfx.P_LEVEL] = 0.8;
        Clip b = new Clip("bell", Sfx.TONE, 0, 0, 1.0, 0); b.p[Sfx.P_PITCH] = 7; b.p[Sfx.P_LEVEL] = 0.4;
        lab.insts.put("lead", a); lab.insts.put("bell", b);
        double[] ps = {19, 23, 26};
        for (int i = 0; i < 3; i++) {
            Clip n = new Clip("lead", Sfx.TONE, 3, 1.0, 0.75, i); System.arraycopy(a.p, 0, n.p, 0, a.p.length);
            n.p[Sfx.P_PITCH] = ps[i]; n.p[Sfx.P_LEVEL] = i == 2 ? 0.4 : 0.8;
            synchronized (lab.lock) { lab.clips.add(n); }
        }
        lab.doSwap("lead", "bell", null);
        List<Clip> bs; synchronized (lab.lock) { bs = lab.clips.stream().filter(c -> c.name.equals("bell")).sorted(Comparator.comparingDouble(c -> c.p[Sfx.P_PITCH])).toList(); }
        check("a chord of lead swapped for bell: three bell notes, the same pitches, start, length and track",
              bs.size() == 3 && count(lab, "lead") == 0 && bs.get(0).p[Sfx.P_PITCH] == 19 && bs.get(2).p[Sfx.P_PITCH] == 26
              && bs.stream().allMatch(c -> c.start == 1.0 && c.dur == 0.75 && c.track == 3));
        check("...each at its velocity against the new instrument's level (a half-level note stays half)",
              Math.abs(bs.get(0).p[Sfx.P_LEVEL] - 0.4) < 1e-9 && Math.abs(bs.get(2).p[Sfx.P_LEVEL] - 0.2) < 1e-9);
        lab.doUndo();
        check("ctrl+Z swaps back", count(lab, "lead") == 3 && count(lab, "bell") == 0);

        // drums: the noise kit's piece for the tr kit, drum by drum
        lab.clearWorkspace();
        Files.deleteIfExists(SfxLab.INST_BANK);
        SfxLab.bankProjects(List.of(music.resolve("kit_audition.sfx").toString(), music.resolve("kit_tr.sfx").toString()));
        lab.loadProjectFile(music.resolve("kit_audition.sfx"));
        lab.instrumentsFromNames();
        lab.autoPads();
        long snares = count(lab, "snare"), kicks = count(lab, "kick"), rides = count(lab, "ride");
        lab.swapKit("tr", null);
        check("the tr kit for the noise kit: a tr snare hit (both layers) for each snare hit, a tr kick for each kick",
              count(lab, "tr_snare") == snares && count(lab, "tr_snare_snappy") == snares && count(lab, "snare_body") == 0
              && count(lab, "tr_kick") == kicks && count(lab, "tr_kick_thump") == kicks && count(lab, "kick") == 0);
        check("...the ride, which tr lacks, kept", count(lab, "ride") == rides);
        check("...and the pads play the new drums: " + lab.pads[0] + " " + lab.pads[1],
              "tr_kick+tr_kick_thump".equals(lab.pads[0]) && lab.pads[1] != null && lab.pads[1].startsWith("tr_snare"));
        Clip hs; synchronized (lab.lock) { hs = lab.clips.stream().filter(c -> c.name.equals("tr_snare")).findFirst().orElseThrow(); }
        check("a swapped hit is a hit: a click on it takes both layers", lab.hitOf(hs).size() == 2);
        lab.doUndo();
        check("ctrl+Z brings the noise kit's notes back", count(lab, "snare") == snares && count(lab, "tr_snare") == 0);
        Files.deleteIfExists(SfxLab.INST_BANK);
    }

    /** Choke groups and one track per drum (2026-12-08). */
    static void chokes(SfxLab lab, Path music) throws Exception {
        lab.clearWorkspace();
        Files.deleteIfExists(SfxLab.INST_BANK);
        lab.loadProjectFile(music.resolve("kit_audition.sfx"));
        lab.instrumentsFromNames();
        double klen = lab.insts.get("kick").dur, hlen = lab.insts.get("open_hat").dur;
        List<Clip> ks; synchronized (lab.lock) { ks = lab.clips.stream().filter(c -> c.name.equals("kick")).sorted(Comparator.comparingDouble(c -> c.start)).toList(); }
        Clip k0 = null, k1 = null;
        for (int i = 0; i + 1 < ks.size(); i++) if (ks.get(i + 1).start - ks.get(i).start < klen - 0.01) { k0 = ks.get(i); k1 = ks.get(i + 1); break; }
        check("the fixture has two kicks closer than a kick's length", k0 != null);
        lab.toggleSelfChoke("kick");
        check("kick chokes: a kick ends where the next begins, with a quick fade", Math.abs(k0.dur - (k1.start - k0.start)) < 1e-9
              && k0.p[Sfx.P_REL] <= SfxLab.CHOKE_FADE + 1e-9 && lab.projectText().contains("\nchoke kick\n"));
        double s1 = k1.start;
        k1.start += 0.5; lab.markEdit();
        check("moving the next kick away lets it ring again (its instrument's length)", Math.abs(k0.dur - Math.min(klen, s1 + 0.5 - k0.start)) < 1e-9);
        k1.start = s1; lab.markEdit();
        lab.toggleChokeWith("hat", "open_hat");
        Clip oh; synchronized (lab.lock) { oh = lab.clips.stream().filter(c -> c.name.equals("open_hat")).findFirst().orElseThrow(); }
        double nextHat; synchronized (lab.lock) { nextHat = lab.clips.stream().filter(c -> (c.name.equals("hat") || c.name.equals("open_hat")) && c.start > oh.start + 1e-6).mapToDouble(c -> c.start).min().orElse(1e9); }
        check("hat and open_hat choke each other: the open hat stops at the next hat", Math.abs(oh.dur - Math.min(hlen, nextHat - oh.start)) < 1e-9
              && lab.chokeGroupOf("open_hat") == lab.chokeGroupOf("hat"));
        lab.doUndo();
        check("undo takes the hat group back, and the open hat rings", lab.chokeGroupOf("open_hat") == null);
        String txt = lab.projectText();
        lab.loadMusic(Arrays.asList(txt.split("\n")));
        check("choke lines survive the file", lab.chokeGroupOf("kick") != null && lab.chokeGroupOf("kick").size() == 1);
        lab.toggleSelfChoke("kick");
        check("kick unchoked: every kick back to its length", ks.stream().allMatch(c -> Math.abs(c.dur - klen) < 1e-9 || !lab.clips.contains(c)));

        // spread: the fixture's drums share track 1 (kick on 0)
        lab.spreadDrums();
        HashMap<String, Set<Integer>> on = new HashMap<>();
        synchronized (lab.lock) { for (Clip c : lab.clips) if (lab.instOf(c) != null) on.computeIfAbsent(lab.swapUnit(c.name), x -> new HashSet<>()).add(c.track); }
        HashMap<Integer, Set<String>> per = new HashMap<>();
        for (var e : on.entrySet()) for (int tr : e.getValue()) per.computeIfAbsent(tr, x -> new HashSet<>()).add(e.getKey());
        check("spread: each drum (an instrument) on one track, no track shared, the layers with their drum: " + per,
              on.values().stream().allMatch(v -> v.size() == 1) && per.values().stream().allMatch(v -> v.size() == 1)
              && on.get("kick").contains(0) && "snare".equals(lab.trackName[on.get("snare").iterator().next()]));
        lab.doUndo();
        check("undo puts them back", on.size() > 0 && lab.clips.stream().filter(c -> c.name.equals("snare")).allMatch(c -> c.track == 1));
    }

    public static void main(String[] a) throws Exception {
        System.setProperty("java.awt.headless", "true");
        System.setProperty("sfxlab.noautosave", "true");
        Path music = Paths.get(a.length > 0 ? a[0] : "tests/fixtures/music");
        Path out = Paths.get(a.length > 1 ? a[1] : ".build/test/music");
        Files.createDirectories(out);

        // ---- old projects: the instrument-aware loader returns exactly what the runtime's parser does
        List<Path> projects = new ArrayList<>();
        try (var st = Files.walk(SfxLab.PROJECTS_DIR)) { st.filter(p -> p.toString().endsWith(".sfx")).sorted().forEach(projects::add); }
        try (var st = Files.list(music)) { st.filter(p -> p.toString().endsWith(".sfx")).sorted().forEach(projects::add); }
        for (Path p : projects) {
            List<String> lines = Files.readAllLines(p);
            if (lines.stream().anyMatch(x -> x.startsWith("inst "))) continue;
            List<Clip> rt = SfxFormat.parseProject(lines, new boolean[1], null, null);
            List<Clip> lab = SfxLab.parseProject(p, new boolean[1], null, null);
            check("plain project loads as the runtime parses it: " + p.getFileName() + " (" + rt.size() + " clips)", wholeLines(rt).equals(wholeLines(lab)));
        }

        // ---- an instrument file written by sfxsong.py: notes take the patch, keep their own pitch / level / release
        Map<String, Clip> si = new LinkedHashMap<>();
        List<Clip> sn = SfxLab.parseProject(Files.readAllLines(music.resolve("inst_song.sfx")), new boolean[1], null, null, si);
        Clip pl = si.get("pluck");
        int ci = Sfx.idxOf(Sfx.TONE, "cutoff"), ri = Sfx.idxOf(Sfx.TONE, "resonance"), ti = Sfx.idxOf(Sfx.TONE, "timbre");
        boolean filled = sn.size() == 3 && pl != null && sn.stream().allMatch(c -> c.p[ci] == 0.28 && c.p[ri] == 0.45 && c.p[ti] == 1);
        check("sfxsong's inst / note lines: every note plays the patch", filled);
        check("...with its own pitch, level and release where its line gives them", sn.get(0).p[Sfx.P_PITCH] == 12 && sn.get(1).p[Sfx.P_LEVEL] == 0.5
              && sn.get(0).p[Sfx.P_LEVEL] == new Clip("d", Sfx.TONE, 0, 0, 1, 0).p[Sfx.P_LEVEL] && sn.get(0).p[Sfx.P_REL] == 0.2 && sn.get(2).p[Sfx.P_REL] == 0.48);

        SfxLab lab = new SfxLab();
        if (lab.benchOn) lab.toggleBench();   // lab.cfg may remember the bench view (GuiCheck runs first): the timeline
        check("the lab is on the timeline", !lab.benchOn);
        lab.loadProjectFile(music.resolve("inst_song.sfx"));
        check("its tempo line gives the lab 120 BPM in 3/4", lab.bpm == 120 && lab.meterNum == 3 && lab.meterDen == 4);

        // ---- a project with neither tempo nor instruments saves without the new lines
        Path pyr = SfxLab.PROJECTS_DIR.resolve("pyretic_synth.sfx");
        lab.loadProjectFile(pyr);
        String txt = lab.projectText();
        check("a project without tempo or instruments writes no tempo / loopr / inst lines",
              !txt.contains("\ntempo ") && !txt.contains("\nloopr ") && !txt.contains("\ninst "));
        List<Clip> back = SfxLab.parseProject(Arrays.asList(txt.split("\n")), new boolean[1], null, null, null);
        check("...and its clips survive the round trip", wholeLines(back).equals(wholeLines(SfxLab.parseProject(pyr, new boolean[1], null, null))));

        // ---- tempo, grid, bar.beat
        lab.setTempo(120, 4, 4, false);
        check("120 BPM: a beat is 0.5 s, a bar 2 s", Math.abs(lab.beatS() - 0.5) < 1e-12 && Math.abs(lab.barS() - 2) < 1e-12);
        check("bar.beat.16th of 0 s is 1.1.1, of 2.75 s is 2.2.3", lab.barBeat(0).equals("1.1.1") && lab.barBeat(2.75).equals("2.2.3"));
        lab.gridIdx = 5; lab.snapOn = true;
        check("the default grid is 1/16 in 4/4, an eighth-note triplet is 1/8T", lab.gridName(5).equals("1/16") && lab.gridName(4).equals("1/8T"));
        java.awt.event.MouseEvent noShift = new java.awt.event.MouseEvent(lab, java.awt.event.MouseEvent.MOUSE_DRAGGED, 0, 0, 0, 0, 1, false);
        check("a drag snaps to the 1/16 grid (0.13 s → 0.125 s)", Math.abs(lab.snap(0.13, noShift) - 0.125) < 1e-12);
        check("arrows step a grid cell, shift a bar", Math.abs(lab.nudgeStep(false) - 0.125) < 1e-12 && Math.abs(lab.nudgeStep(true) - 2) < 1e-12);
        lab.gridIdx = 4;
        check("triplet grid: 1/8T is a third of a beat", Math.abs(lab.gridS(4) - 0.5 / 3) < 1e-12);
        lab.setTempo(120, 7, 8, false);
        check("7/8: a bar is 7 beats and the half-beat grid is 1/16", lab.meterNum == 7 && lab.gridName(3).equals("1/16"));
        lab.setTempo(120, 4, 4, false);
        double s0;
        Clip first;
        synchronized (lab.lock) { first = lab.clips.get(0); }
        s0 = first.start;
        lab.setTempo(60, 4, 4, true);
        check("halving the tempo with 'move the clips' doubles every start", Math.abs(first.start - 2 * s0) < 1e-9);
        lab.doUndo();
        synchronized (lab.lock) { first = lab.clips.get(0); }
        check("undo brings the tempo and the clips back", lab.bpm == 120 && Math.abs(first.start - s0) < 1e-9);
        lab.setLoopRegion(2, 4);
        String t2 = lab.projectText();
        check("tempo and loop region are written", t2.contains("\ntempo 120 4/4\n") && t2.contains("\nloopr 2.0000 4.0000\n"));
        lab.loadMusic(Arrays.asList(t2.split("\n")));
        check("...and read back", lab.bpm == 120 && lab.meterNum == 4 && lab.loopA == 2 && lab.loopB == 4);
        double[] l = new double[Sfx.BLOCK], r = new double[Sfx.BLOCK];
        lab.addClick(0, l, r, Sfx.BLOCK);
        double pk = 0; for (double v : l) pk = Math.max(pk, Math.abs(v));
        check("the metronome clicks on the downbeat", pk > 0.05);

        // ---- a scripted piece becomes instruments without changing a single clip
        for (String piece : new String[]{"kit_audition.sfx", "meow_audition.sfx", "lantern_market.sfx"}) {
            Path f = music.resolve(piece);
            lab.loadProjectFile(f);
            List<String> before;
            synchronized (lab.lock) { before = wholeLines(lab.clips); }
            lab.instrumentsFromNames();
            int ni = lab.insts.size();
            String conv = lab.projectText();
            Map<String, Clip> ins = new LinkedHashMap<>();
            List<Clip> re = SfxLab.parseProject(Arrays.asList(conv.split("\n")), new boolean[1], null, null, ins);
            check(piece + ": " + ni + " instruments; every clip expands back to exactly what it was", ni > 0 && wholeLines(re).equals(before) && ins.size() == ni);
            long origBytes = Files.size(f), convBytes = conv.getBytes().length;
            check(String.format(Locale.ROOT, "%s: the file shrinks with instruments (%d → %d bytes)", piece, origBytes, convBytes), convBytes < origBytes);
            if (piece.equals("kit_audition.sfx")) {   // and renders to the same samples
                Path conF = out.resolve("kit_inst.sfx");
                Files.writeString(conF, conv);
                double[] tv = new double[Sfx.TRACKS]; Arrays.fill(tv, 1.0);
                SfxLab.renderFile(SfxLab.parseProject(f, new boolean[1], tv.clone(), new boolean[Sfx.TRACKS]), tv, new boolean[Sfx.TRACKS], out.resolve("kit_orig.wav"), false, false, false, true, 0);
                SfxLab.renderFile(SfxLab.parseProject(conF, new boolean[1], tv.clone(), new boolean[Sfx.TRACKS]), tv, new boolean[Sfx.TRACKS], out.resolve("kit_inst.wav"), false, false, false, true, 0);
                check("kit_audition renders bit-identical from its instrument form", md5(out.resolve("kit_orig.wav")).equals(md5(out.resolve("kit_inst.wav"))));
            }
        }

        // ---- editing an instrument: followers move, overrides stay, pitch is the note's, undo
        Clip in = null; int pi = -1;
        search:
        for (Clip c : lab.insts.values()) {
            List<Clip> ns = lab.notesOf(c);
            if (ns.size() < 3) continue;
            for (int i = 0; i < c.p.length; i++) {
                if (i == Sfx.P_PITCH || Sfx.discrete(c.type, i)) continue;
                final int fi = i; final Clip fc = c;
                long own = ns.stream().filter(n -> lab.overrides(n, fc, fi)).count();
                if (own > 0 && own < ns.size()) { in = c; pi = i; break search; }
            }
        }
        check("lantern_market has an instrument with both followers and overrides on one param", in != null);
        if (in != null) {
            List<Clip> ns = lab.notesOf(in);
            final Clip fin = in; final int fpi = pi;
            List<Clip> fol = ns.stream().filter(n -> !lab.overrides(n, fin, fpi)).toList(), own = ns.stream().filter(n -> lab.overrides(n, fin, fpi)).toList();
            double[] ownBefore = own.stream().mapToDouble(n -> n.p[fpi]).toArray();
            Clip selF = fol.get(0);
            lab.sel = selF; lab.editInst = true;
            Sfx.PSpec s = Sfx.spec(in.type, pi);
            double v = in.p[pi] + (s.max() - in.p[pi]) * 0.37;
            double orig = in.p[pi];
            lab.pushUndo("");
            lab.writeParam(selF, pi, v);
            boolean allF = fol.stream().allMatch(n -> n.p[fpi] == v);
            boolean ownSame = true; for (int k = 0; k < own.size(); k++) ownSame &= own.get(k).p[fpi] == ownBefore[k];
            check(in.name + "." + s.name() + ": the instrument edit reaches all " + fol.size() + " followers", allF && in.p[pi] == v);
            check("...and none of the " + own.size() + " notes that override it", ownSame);
            Clip oneNote = fol.get(1);
            lab.sel = oneNote; lab.editInst = false;
            lab.writeParam(oneNote, pi, s.min());
            check("with edits going to the note, only that note changes and it now overrides", oneNote.p[pi] == s.min() && in.p[pi] == v && lab.overrides(oneNote, in, pi) && fol.get(2).p[pi] == v);
            double p0 = selF.p[Sfx.P_PITCH], ip = in.p[Sfx.P_PITCH];
            lab.sel = selF; lab.editInst = true;
            lab.writeParam(selF, Sfx.P_PITCH, p0 + 3);
            check("pitch stays the note's even when edits go to the instrument", selF.p[Sfx.P_PITCH] == p0 + 3 && in.p[Sfx.P_PITCH] == ip);
            lab.pushToInst(oneNote, pi);
            check("push: the instrument takes the note's value and the followers come along", in.p[pi] == s.min() && fol.get(2).p[pi] == s.min() && !lab.overrides(oneNote, in, pi));
            lab.doUndo(); lab.doUndo();   // the push, then the slider edits
            Clip in2 = lab.insts.get(fin.name);
            boolean folBack = true;
            for (Clip n : lab.notesOf(in2)) folBack &= n.p[fpi] != v;
            check("undo takes the instrument and its notes back to before the edits", in2.p[fpi] == orig && folBack);

            // a sweep of a discrete param must not capture a note whose override it passes over
            Clip dIn = null; int di = -1;
            for (Clip c : lab.insts.values()) {
                if (lab.notesOf(c).size() < 2) continue;
                for (int i = 0; i < c.p.length; i++) if (Sfx.discrete(c.type, i) && Sfx.spec(c.type, i).max() - Sfx.spec(c.type, i).min() >= 2) { dIn = c; di = i; break; }
                if (dIn != null) break;
            }
            if (dIn != null) {
                List<Clip> dn = lab.notesOf(dIn);
                Sfx.PSpec ds = Sfx.spec(dIn.type, di);
                double lo = ds.min();
                lab.pushUndo("");
                for (Clip n : dn) n.p[di] = lo;
                dIn.p[di] = lo;
                Clip over = dn.get(dn.size() - 1);
                over.p[di] = lo + 1;                       // overrides at the next step up
                lab.sel = dn.get(0); lab.editInst = true;
                lab.writeParam(dn.get(0), di, lo + 1);     // a drag passing through that value...
                lab.writeParam(dn.get(0), di, lo + 2);     // ...and on past it
                check("a drag across " + ds.name() + " leaves the note overriding at the step it passed", over.p[di] == lo + 1 && dn.get(0).p[di] == lo + 2);
                lab.doUndo();
            }
        }

        // ---- placing notes
        lab.clearWorkspace();
        lab.setTempo(100, 4, 4, false);
        Clip src = new Clip("bell", Sfx.TONE, 0, 0, 1, 7);
        src.p[Sfx.P_PITCH] = 12;
        synchronized (lab.lock) { lab.clips.add(src); }
        lab.sel = src;
        lab.makeInstrument("bell", Sfx.TONE, src);
        lab.gridIdx = 5; lab.snapOn = true;
        lab.lastPitch.put("bell", 15.0);
        lab.placeNote(2, 1.0);
        Clip placed = lab.sel;
        double cell = 0.6 / 4;
        check("a placed note lands on the grid cell under the click, the instrument's typical length, at its last pitch",
              placed != src && placed.track == 2 && Math.abs(placed.start - Math.floor(1.0 / cell) * cell) < 1e-9
              && Math.abs(placed.dur - src.dur) < 1e-9 && placed.p[Sfx.P_PITCH] == 15 && lab.instOf(placed) != null);
        lab.transposeSel(12);
        check("ctrl+up with shift: an octave", placed.p[Sfx.P_PITCH] == 27);
        String nt = lab.projectText();
        String noteLn = Arrays.stream(nt.split("\n")).filter(x -> x.startsWith("clip bell") && x.contains(" 2 ")).findFirst().orElse("");
        check("a note's line carries only what differs (here just its pitch): " + noteLn.trim(),
              noteLn.contains("pitch=27") && !noteLn.contains("level=") && !noteLn.contains("cutoff="));

        Clip shortc = new Clip("x", Sfx.TONE, 0, 0, 0.19, 1);
        shortc.p[Sfx.P_REL] = 0.45; shortc.p[Sfx.idxOf(Sfx.TONE, "env_curve")] = 0.6;
        check(String.format(Locale.ROOT, "the short-envelope warning: the README's 0.19 s snare with release 0.45 peaks ~26 dB down (%.1f)", SfxLab.shortEnvDb(shortc)),
              Math.abs(SfxLab.shortEnvDb(shortc) - 26) < 1.5 && SfxLab.shortEnvDb(src) == 0);

        // ---- the bank: a piece's instruments in, back out as the same patches
        Files.deleteIfExists(SfxLab.INST_BANK);
        SfxLab.bankProjects(List.of(music.resolve("kit_audition.sfx").toString()));
        Map<String, Clip> bank = SfxLab.loadBank();
        check("--bank: kit_audition's " + bank.size() + " clip names become bank instruments, each with a typical length",
              bank.size() == 9 && bank.values().stream().allMatch(b -> b.dur > 0) && bank.get("kick").type == Sfx.NOISE);
        lab.addFromBank(bank.get("snare"));
        check("an instrument from the bank joins the project as the current one", lab.insts.containsKey("snare") && "snare".equals(lab.curInst));
        Files.deleteIfExists(SfxLab.INST_BANK);

        arrangement(lab, music);
        sections(lab, out);
        jam(lab, music, out);
        drums(lab, music);
        swaps(lab, music);
        chokes(lab, music);
        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
