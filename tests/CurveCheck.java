import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import sfxlab.runtime.*;

/** Curves as blocks on the timeline (2026-12-24, headless; never saves): sections carry their curves (cut, copy, insert,
 *  repeat, a gap) with every track's fader sounding as it did, also through long curves and loops; the strips: picking,
 *  dragging alone and with clips, resizing, boxes, copy / repeat / split / delete, the opened strip's rows and room, undo;
 *  links (one curve on several tracks) and named shapes: what an edit reaches, what leaves, the file.
 *  Usage: CurveCheck <shots dir> [a project to try the sections on] */
public class CurveCheck {
    static int fails = 0;
    static void check(String what, boolean ok) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }
    static Curve crv(String s) { return Curve.parse(s); }
    static Curve.Lane lane(int tr, double a, double d, String c) { return new Curve.Lane(tr, a, d, crv(c)); }
    static Clip note(int tr, double t) { Clip c = new Clip("n", Sfx.TONE, tr, t, 0.4, 1); return c; }
    static double gain(List<Curve.Lane> ls, int tr, double t) { double g = 1; for (Curve.Lane l : ls) if (l.curve.isFader() && (l.track < 0 || l.track == tr)) g *= l.faderAt(t); return g; }
    /** The most any track's gain differs between two sets of curves over a stretch, `now` read dt later, 25 ms kept off its ends (the ramps).
     *  0.2 ms of slack in time: a loop's length is kept to 5 places, so 4 bars of a 1.8182 s loop are not quite 4 bars of song. */
    static double differ(List<Curve.Lane> was, List<Curve.Lane> now, double a, double b, double dt) {
        double d = 0, step = Math.max(0.0073, (b - a) / 6000);   // a whole song: a coarser walk
        for (int tr = 0; tr < Sfx.TRACKS; tr++) {
            final int k = tr;
            List<Curve.Lane> w = was.stream().filter(l -> l.track < 0 || l.track == k).toList(), n = now.stream().filter(l -> l.track < 0 || l.track == k).toList();
            if (w.isEmpty() && n.isEmpty()) continue;
            for (double t = a + 0.0251; t < b - 0.025; t += step) {
                double g = gain(w, tr, t), m = 9;
                for (int s = -2; s <= 2 && m > 0.001; s++) m = Math.min(m, Math.abs(g - gain(n, tr, t + dt + s * 1e-4)));
                d = Math.max(d, m);
            }
        }
        return d;
    }
    static void mouse(SfxLab lab, int id, int x, int y, int mods, int clicks) {
        boolean right = (mods & InputEvent.BUTTON3_DOWN_MASK) != 0;
        MouseEvent e = new MouseEvent(lab, id, System.currentTimeMillis(), mods, x, y, clicks, false, right ? MouseEvent.BUTTON3 : MouseEvent.BUTTON1);
        for (var l : lab.getMouseListeners()) { if (id == MouseEvent.MOUSE_PRESSED) l.mousePressed(e); if (id == MouseEvent.MOUSE_RELEASED) l.mouseReleased(e); }
        if (id == MouseEvent.MOUSE_DRAGGED) for (var l : lab.getMouseMotionListeners()) l.mouseDragged(e);
    }
    static final int L = InputEvent.BUTTON1_DOWN_MASK, SH = InputEvent.SHIFT_DOWN_MASK;
    static void drag(SfxLab lab, int x0, int y0, int x1, int y1, int mods) {
        mouse(lab, MouseEvent.MOUSE_PRESSED, x0, y0, L | mods, 1);
        for (int i = 1; i <= 4; i++) mouse(lab, MouseEvent.MOUSE_DRAGGED, x0 + (x1 - x0) * i / 4, y0 + (y1 - y0) * i / 4, L | mods, 1);
        mouse(lab, MouseEvent.MOUSE_RELEASED, x1, y1, mods, 1);
    }
    static void click(SfxLab lab, int x, int y, int mods, int n) { mouse(lab, MouseEvent.MOUSE_PRESSED, x, y, L | mods, n); mouse(lab, MouseEvent.MOUSE_RELEASED, x, y, mods, n); }
    static void shot(Component c, Path f) throws Exception {
        BufferedImage im = new BufferedImage(c.getWidth(), c.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = im.createGraphics(); c.paint(g); g.dispose();
        Files.createDirectories(f.getParent());
        javax.imageio.ImageIO.write(im, "png", f.toFile());
    }
    static SfxLab fresh() {
        SfxLab lab = new SfxLab();
        lab.benchOn = false; lab.stepsOn = false; lab.jamOn = false; lab.paramFold = false;
        lab.clearWorkspace();
        lab.setSize(1400, 931);
        lab.laneH = SfxLab.LANE_FULL; lab.pps = 100; lab.scroll = 0;
        lab.setTempo(120, 4, 4, false);   // a bar is 2 s
        lab.gridIdx = 5; lab.snapOn = true;
        return lab;
    }
    static int at(SfxLab lab, double t) { return lab.xOf(t); }
    static int mid(SfxLab lab, Curve.Lane l) { Rectangle r = lab.laneRect(l, l.track); return r.y + r.height / 2; }

    public static void main(String[] a) throws Exception {
        Path shots = Paths.get(a[0]);
        sections();
        strips(shots);
        links(shots);
        if (a.length > 1) song(Paths.get(a[1]), shots);
        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }

    static void sections() {
        // eight bars; a short fade in bar 2, a trim into bar 3 (its ramp ahead of the line), a long trim over bars 1-6, a
        // long slope over bars 2-7, a loop over the whole song with a cycle that does not fit a bar, one that does
        List<Curve.Lane> was = List.of(lane(0, 2.0, 1.0, "fader/-1/0/-/0:1;1:0"), Curve.Lane.trim(0, 3.98, 2.02, -4), Curve.Lane.trim(1, 0, 12, -6),
                lane(2, 2.0, 12, "fader/-0.8/0/-/0:0;0.3:1;0.6:0.2;1:0"), lane(3, 0, 16, "fader/-0.9/0.3/l/0:1;0.4:0;1:1"), lane(4, 0, 16, "fader/-0.9/2/l/0:1;0.4:0;1:1"), lane(5, 10, 2, "fader/-0.5/0/s/0:0;0.5:1;1:0"));
        SfxLab lab = fresh();
        synchronized (lab.lock) { for (int b = 0; b < 8; b++) for (int t = 0; t < 6; t++) lab.clips.add(note(t, b * 2)); }
        lab.lanes.addAll(was); lab.markEdit();
        lab.setLoopRegion(4, 6);   // bar 3
        lab.copyRegion(false);
        check("a section's copy has the trim that leads into it, and the part over it of the four long ones", lab.clipLanes.size() == 5);
        lab.copyRegion(true);
        double before = differ(was, lab.lanes, 0, 4, 0), after = differ(was, lab.lanes, 6, 16, -2);
        check(String.format("cut: each track's fader over the rest as it was (%.4f before, %.4f after)", before, after), before < 0.01 && after < 0.01);
        check("a long trim is one trim, a bar shorter; whole loops stay one curve", lab.lanes.stream().filter(l -> l.track == 1).count() == 1 && SfxLab.isTrim(lab.lanes.stream().filter(l -> l.track == 1).findFirst().get())
              && Math.abs(lab.lanes.stream().filter(l -> l.track == 1).findFirst().get().dur - 10) < 1e-6 && lab.lanes.stream().filter(l -> l.track == 4).count() == 1);
        List<Curve.Lane> cut = List.copyOf(lab.lanes);
        lab.insertPaste(8);
        check(String.format("inserted at bar 5: the section's faders as in its old place (%.4f), the song's around it as they were (%.4f, %.4f)", differ(was, lab.lanes, 4, 6, 4), differ(cut, lab.lanes, 0, 8, 0), differ(cut, lab.lanes, 8, 14, 2)),
              differ(was, lab.lanes, 4, 6, 4) < 0.01 && differ(cut, lab.lanes, 0, 8, 0) < 0.01 && differ(cut, lab.lanes, 8, 14, 2) < 0.01);
        lab.doUndo(); lab.doUndo();
        check("two undos: the curves they were", lab.lanes.equals(was));
        lab.setLoopRegion(4, 6);
        lab.repeatRegion();
        check(String.format("repeated: the copy sounds as the original (%.4f), the rest later (%.4f)", differ(was, lab.lanes, 4, 6, 2), differ(was, lab.lanes, 6, 16, 2)),
              differ(was, lab.lanes, 0, 6, 0) < 0.01 && differ(was, lab.lanes, 4, 6, 2) < 0.01 && differ(was, lab.lanes, 6, 16, 2) < 0.01);
        check("the long trim grew over the copy", lab.lanes.stream().filter(l -> l.track == 1).count() == 1);
        lab.doUndo();
        lab.setLoopRegion(4, 6);
        lab.openGap();
        check("a gap: silence between has no curve on it, both sides as they were", lab.lanes.stream().noneMatch(l -> l.start < 5.9 && l.end() > 4.1) && differ(was, lab.lanes, 0, 4, 0) < 0.01 && differ(was, lab.lanes, 4, 16, 2) < 0.01);
        lab.doUndo();
        lab.lanes.clear(); lab.lanes.add(Curve.Lane.trim(6, 3.98, 8.02, -4)); lab.lanes.add(lane(7, 5, 2.5, "fader/-1/0/-/0:1;1:0")); lab.markEdit();
        List<Curve.Lane> w2 = List.copyOf(lab.lanes);
        lab.setLoopRegion(4, 6); lab.copyRegion(true);
        check("a trim that starts in the section and goes on for bars is parted: the bars left behind keep theirs", lab.clipLanes.size() == 2 && lab.lanes.size() == 1 && differ(w2.subList(0, 1), lab.lanes, 6, 12, -2) < 0.01);
        check("a fade ringing out of it by less than a bar goes whole", lab.clipLanes.contains(w2.get(1)));
        lab.doUndo(); lab.lanes.clear(); lab.lanes.addAll(was); lab.markEdit();
        // off the grid, no tempo
        lab.bpm = 0; lab.loopA = 4.37; lab.loopB = 6.11;
        lab.repeatRegion();
        check("no tempo, any region: the same", differ(was, lab.lanes, 0, 6.11, 0) < 0.01 && differ(was, lab.lanes, 6.11, 16, 1.74) < 0.01);
        lab.doUndo();
        // the file keeps it
        check("the cut curves write and read back", SfxFormat.parseLanes(cut.stream().map(l -> l.line().trim()).toList()).size() == cut.size() && differ(cut, SfxFormat.parseLanes(cut.stream().map(l -> l.line().trim()).toList()), 0, 14, 0) < 0.02);
    }

    static void strips(Path shots) throws Exception {
        SfxLab lab = fresh();
        lab.shapes = new SfxLab.ShapePanel(lab); lab.shapes.setSize(348, 931);
        Clip n0 = note(1, 2), n1 = note(1, 3), far = note(2, 8);
        synchronized (lab.lock) { lab.clips.addAll(List.of(n0, n1, far)); }
        int full = lab.clipRect(n0).height;
        lab.lanes.add(Curve.Lane.trim(1, 1.98, 2.02, -4)); lab.lanes.add(lane(1, 2.5, 0.5, "fader/-1/0/-/0:1;1:0")); lab.lanes.add(lane(2, 6, 2, "cutoff/0.3/0/-/0:0;1:1"));
        lab.markEdit();
        shot(lab, shots.resolve("curves-closed.png"));
        check("a track with curves has a strip at its foot, its clips end above it; a track without has none", lab.stripOn(1) && !lab.stripOn(0) && lab.clipRect(n0).height == full - lab.stripH() && lab.clipRect(n0).y + lab.clipRect(n0).height <= lab.stripY(1));
        Curve.Lane tr = lab.lanes.get(0), dip = lab.lanes.get(1), cut = lab.lanes.get(2);
        check("where two overlap the short one is on top", lab.laneAt(at(lab, 2.7), mid(lab, dip)) == dip && lab.laneAt(at(lab, 2.2), mid(lab, tr)) == tr);
        click(lab, at(lab, 2.7), mid(lab, dip), 0, 1);
        check("a click picks it, lets the clips go, and the shapes panel edits it", lab.laneSel().equals(Set.of(dip)) && lab.sel == null && lab.shapes.laneMode && lab.shapes.cur == 1 && lab.undoStack.size() == lab.undoStack.size());
        shot(lab.shapes, shots.resolve("curves-panel.png"));
        check("the panel lists that one, not the song's three", lab.shapes.listed().length == 1);
        int u0 = lab.undoStack.size();
        drag(lab, at(lab, 2.2), mid(lab, tr), at(lab, 4.23), mid(lab, tr), 0);
        tr = lab.lanes.get(0);
        check("dragged two seconds on: on the grid with its ramp still ahead of the line, one undo", Math.abs(tr.start - 3.98) < 1e-6 && Math.abs(tr.dur - 2.02) < 1e-6 && SfxLab.isTrim(tr) && lab.undoStack.size() == u0 + 1 && lab.laneSel().contains(tr));
        check("and the engine's table follows", lab.trackFaders[1][0] == tr);
        drag(lab, at(lab, 5), mid(lab, tr), at(lab, 5), mid(lab, tr) + lab.trackH(), 0);
        check("down a track", lab.lanes.get(0).track == 2 && Math.abs(lab.lanes.get(0).start - 3.98) < 1e-6);
        lab.doUndo(); lab.doUndo();
        check("undone twice: where it was", Math.abs(lab.lanes.get(0).start - 1.98) < 1e-9 && lab.lanes.get(0).track == 1);
        tr = lab.lanes.get(0); n0 = lab.clips.get(0); n1 = lab.clips.get(1);
        drag(lab, at(lab, 4.0) - 2, mid(lab, tr), at(lab, 5.0) - 2, mid(lab, tr), 0);
        tr = lab.lanes.get(0);
        check("its right edge: a bar and a half long, the same dB, the ramps still 20 ms", Math.abs(tr.end() - 5) < 1e-6 && Math.abs(tr.trimDb() + 4) < 1e-3 && Math.abs(tr.curve.x[1] * tr.dur - 0.02) < 1e-4);
        lab.doUndo(); tr = lab.lanes.get(0); n0 = lab.clips.get(0); n1 = lab.clips.get(1);

        // with clips
        int ny = lab.laneY(1) + 8;
        drag(lab, at(lab, 1.9), ny, at(lab, 4.0) - 1, lab.stripBottom(1) - 2, 0);
        check("a box over notes and strip takes both", lab.selection().size() == 2 && lab.laneSel().size() == 2);
        drag(lab, at(lab, 2.1), ny + 4, at(lab, 4.1), ny + 4, 0);
        check("dragging a clip of it takes the curves along", lab.clips.get(0).start == 4 && lab.clips.get(1).start == 5 && Math.abs(lab.lanes.get(0).start - 3.98) < 1e-6 && Math.abs(lab.lanes.get(1).start - 4.5) < 1e-6 && lab.clips.get(2).start == 8);
        drag(lab, at(lab, 4.2), mid(lab, lab.lanes.get(0)), at(lab, 2.2), mid(lab, lab.lanes.get(0)), 0);
        check("and dragging a curve of it takes the clips along", lab.clips.get(0).start == 2 && lab.clips.get(1).start == 3 && Math.abs(lab.lanes.get(1).start - 2.5) < 1e-6);
        lab.nudge(0.5); lab.nudge(-0.5); lab.moveTrack(1); lab.moveTrack(-1);
        check("arrows move both and bring them back", lab.clips.get(0).start == 2 && Math.abs(lab.lanes.get(1).start - 2.5) < 1e-6 && lab.lanes.get(1).track == 1 && lab.laneSel().size() == 2);
        lab.repeatSel();
        check("D: both again a bar on, the copies picked", lab.clips.size() == 5 && lab.lanes.size() == 5 && lab.laneSel().size() == 2 && lab.lanes.stream().anyMatch(l -> Math.abs(l.start - 4.5) < 1e-6));
        lab.deleteGroup();
        check("DEL: the copies gone, both kinds", lab.clips.size() == 3 && lab.lanes.size() == 3);
        drag(lab, at(lab, 1.9), lab.stripY(1) + 2, at(lab, 4.4), lab.stripY(1) + 7, 0);
        check("a box inside the strip: only curves", lab.selection().isEmpty() && lab.laneSel().size() == 2);
        lab.copySel(false); lab.paste(8);
        check("copied and pasted at the playhead: the first to the line, the other as far from it as before", lab.lanes.size() == 5 && lab.lanes.stream().anyMatch(l -> Math.abs(l.start - 7.98) < 1e-6) && lab.lanes.stream().anyMatch(l -> Math.abs(l.start - 8.5) < 1e-6) && lab.clips.size() == 3);
        lab.doUndo();
        drag(lab, at(lab, 1.9), ny, at(lab, 4.4), ny + 6, 0);
        check("a box over the notes only: only clips", lab.selection().size() == 2 && lab.laneSel().isEmpty());

        // picked curves are let go when the clips' selection moves on by itself
        click(lab, at(lab, 2.7), lab.stripY(1) + 4, 0, 1);
        check("picked again", lab.laneSel().size() == 1);
        lab.sel = lab.clips.get(2);
        lab.deleteGroup();
        check("a clip selected some other way and deleted: the curve stays", lab.clips.size() == 2 && lab.lanes.size() == 3);
        lab.doUndo();
        click(lab, at(lab, 2.7), lab.stripY(1) + 4, 0, 1);
        lab.rollTrack = 1; lab.deleteGroup();
        check("in the piano roll, where it cannot be seen, DEL leaves it", lab.lanes.size() == 3);
        lab.rollTrack = -1;
        click(lab, at(lab, 2.2), lab.stripY(1) + 4, SH, 1);
        check("shift-click adds one", lab.laneSel().size() == 2);
        click(lab, at(lab, 2.2), lab.laneY(1) + 12, 0, 1);
        check("a click on a clip lets them go, and the panel is back on the clip", lab.sel != null && lab.laneSel().isEmpty() && !lab.shapes.laneMode);

        // split
        click(lab, at(lab, 6.5), lab.stripY(2) + 4, 0, 1);
        lab.playPos = 7; List<Curve.Lane> was = List.copyOf(lab.lanes);
        lab.splitSel();
        Curve.Lane l0 = lab.lanes.get(2), l1 = lab.lanes.get(3);
        check("X parts a curve at the playhead, its values unbroken", lab.lanes.size() == 4 && Math.abs(l0.end() - 7) < 1e-6 && Math.abs(l1.start - 7) < 1e-6 && Math.abs(l0.curve.at(1) - 0.5) < 1e-6 && Math.abs(l1.curve.at(0) - 0.5) < 1e-6 && l1.curve.at(1) == 1);
        lab.doUndo();
        check("undo", lab.lanes.equals(was));

        // open
        for (int k = 0; k < 4; k++) lab.lanes.add(lane(1, 2 + k * 0.1, 3, "fader/-0.5/0.5/l/0:1;0.3:0;1:1"));
        lab.markEdit();
        int vis = lab.visTracks(), h = lab.tracksH();
        lab.toggleStrip(1);
        check("opened: rows for the overlaps (" + lab.stripRows + "), the tracks below make room, the area keeps its height", lab.stripRows == 6 && lab.visTracks() < vis && lab.tracksH() == h && lab.laneY(2) == lab.stripBottom(1));
        boolean apart = true, back = true;
        for (Curve.Lane p : lab.lanes) for (Curve.Lane q : lab.lanes) if (p != q && p.track == 1 && q.track == 1 && lab.laneRect(p, 1).intersects(lab.laneRect(q, 1))) apart = false;
        for (int t = 0; t < lab.visTracks(); t++) back &= lab.trackAt(lab.laneY(t)) == t && lab.trackAt(lab.stripBottom(t) - 1) == t;
        check("no two blocks on each other; every pixel finds its track", apart && back);
        shot(lab, shots.resolve("curves-open.png"));
        for (int t = 0; t < lab.nTracks; t++) { lab.showTrack(t); if (!lab.laneShown(t) || lab.trackScroll + lab.visTracks() > lab.nTracks) back = false; }
        check("every track can be scrolled to, never past the last", back);
        lab.toggleStrip(11);
        check("the last track's strip opens in full", lab.laneShown(11) && lab.stripBottom(11) <= lab.tracksY() + lab.tracksH() && lab.stripRoom(lab.trackScroll) == lab.stripTracks);
        shot(lab, shots.resolve("curves-open-last.png"));
        lab.toggleStrip(1); lab.swapTracks(1, 2);
        check("the open strip goes with its track", lab.openStrip == 2);
        lab.toggleStrip(2);
        check("closed: as before", lab.openStrip == -1 && lab.visTracks() == vis && lab.tracksH() == h);

        lab.loopA = lab.loopB = 0; int n = lab.lanes.size();
        lab.newCurve(0, 5.3, Curve.FADER);
        check("a new curve goes over the bar under the mouse and is picked", lab.lanes.size() == n + 1 && lab.lanes.get(n).start == 4 && lab.lanes.get(n).dur == 2 && lab.laneSel().contains(lab.lanes.get(n)));
        check("the menus build", lab.curveMenuOf(lab.lanes.get(n), 0, at(lab, 5)).getComponentCount() > 5 && lab.curveMenuOf(null, 0, at(lab, 5)).getComponentCount() >= 2);
        lab.selectAll();
        check("ctrl+A: the curves too", lab.laneSel().size() == lab.lanes.size());
        lab.toggleFitLanes(); shot(lab, shots.resolve("curves-slim.png")); lab.toggleFitLanes();
    }

    static List<Curve.Lane> group(SfxLab lab, int g) { return lab.lanes.stream().filter(l -> l.group == g).toList(); }
    static boolean untouched(List<Curve.Lane> a, List<Curve.Lane> b) { return a.stream().map(l -> l.linked(0).line()).toList().equals(b.stream().map(l -> l.linked(0).line()).toList()); }
    static final int ALT = InputEvent.ALT_DOWN_MASK;
    static void links(Path shots) throws Exception {
        SfxLab lab = fresh();
        lab.shapes = new SfxLab.ShapePanel(lab); lab.shapes.setSize(348, 931);
        String dip = "fader/-0.5/2/l/0:1;0.2:0;1:1";
        for (int t : new int[]{0, 1, 3}) lab.lanes.add(lane(t, 2, 4, dip.replace("-0.5", "-0." + (t + 2))));   // depths -0.2 -0.3 -0.5
        lab.lanes.add(lane(1, 8, 4, dip)); lab.lanes.add(lane(5, 2, 4, "fader/-0.5/2/l/0:1;0.3:0;1:1"));
        lab.lanes.add(Curve.Lane.trim(0, 9.98, 2.02, -3)); lab.lanes.add(Curve.Lane.trim(2, 9.98, 2.02, 2));
        lab.markEdit();
        List<Curve.Lane> was = List.copyOf(lab.lanes);
        check("nothing links by itself", lab.lanes.stream().allMatch(l -> l.group == 0) && lab.alike().size() == 2);
        lab.linkAlike();
        check("linked: the three drawn alike at one time, and the two trims; no fader moved", group(lab, 1).size() == 3 && group(lab, 2).size() == 2 && lab.lanes.get(3).group == 0 && lab.lanes.get(4).group == 0 && untouched(was, lab.lanes));
        click(lab, at(lab, 3), mid(lab, lab.lanes.get(0)), 0, 1);
        check("a click picks it on all its tracks, the panel on the one clicked", lab.laneSel().size() == 3 && lab.shapes.cur == 0 && lab.shapes.listed().length == 3);
        shot(lab, shots.resolve("links.png")); shot(lab.shapes, shots.resolve("links-panel.png"));
        drag(lab, at(lab, 3), mid(lab, lab.lanes.get(0)), at(lab, 4), mid(lab, lab.lanes.get(0)), 0);
        check("dragged: all three a second on, still one", group(lab, 1).size() == 3 && group(lab, 1).stream().allMatch(l -> Math.abs(l.start - 3) < 1e-6));
        drag(lab, at(lab, 7) - 2, mid(lab, lab.lanes.get(1)), at(lab, 8) - 2, mid(lab, lab.lanes.get(1)), 0);
        check("its end: all three longer", group(lab, 1).stream().allMatch(l -> Math.abs(l.end() - 8) < 1e-6) && group(lab, 1).size() == 3);
        lab.shapes.cur = 0; lab.shapes.put(0, lab.lanes.get(0).curve.withDepth(-0.6));
        check("depth is each track's own", lab.lanes.get(0).curve.depth == -0.6 && lab.lanes.get(1).curve.depth == -0.3 && group(lab, 1).size() == 3);
        lab.depthAll = true; lab.grabDepths(0);
        lab.shapes.put(0, lab.lanes.get(0).curve.withDepth(0)); lab.shapes.put(0, lab.lanes.get(0).curve.withDepth(-0.3));
        check("depth: all, dragged through zero: half of it everywhere", Math.abs(lab.lanes.get(1).curve.depth + 0.15) < 1e-9 && Math.abs(lab.lanes.get(2).curve.depth + 0.25) < 1e-9);
        lab.depthAll = false; lab.depthFrom = null;
        lab.shapes.put(0, lab.lanes.get(0).curve.withPoints(new double[]{0, 0.4, 1}, new double[]{1, 0, 1}));
        check("redrawn: the shape on all three, their depths kept", group(lab, 1).stream().allMatch(l -> l.curve.x[1] == 0.4) && Math.abs(lab.lanes.get(2).curve.depth + 0.25) < 1e-9);

        // file
        String txt = lab.projectText();
        Path tmp = Files.createTempFile("curvecheck", ".sfx"); Files.writeString(tmp, txt);
        SfxLab l2 = new SfxLab(); l2.benchOn = false; l2.loadProjectFile(tmp); Files.delete(tmp);
        check("saved and read back, links and all", l2.projectText().equals(txt) && txt.contains(" g=1"));

        // copies, splits, sections
        lab.repeatSel();
        check("repeated: the copy is a link of its own", group(lab, 1).size() == 3 && lab.laneSel().size() == 3 && lab.laneSel().stream().map(l -> l.group).distinct().count() == 1 && lab.laneSel().iterator().next().group > 2);
        lab.doUndo();
        click(lab, at(lab, 4), mid(lab, lab.lanes.get(0)), 0, 1);
        lab.playPos = 5; lab.splitSel();
        check("split: two links of three", lab.lanes.stream().filter(l -> l.group > 0).map(l -> l.group).distinct().count() == 3 && lab.laneSel().size() == 3);
        lab.doUndo();
        lab.setLoopRegion(4, 6); lab.copyRegion(false);
        check("a section takes the part over it linked", lab.clipLanes.stream().filter(l -> l.group == 1).count() == 3);
        lab.loopA = lab.loopB = 0;

        // alone
        click(lab, at(lab, 4), mid(lab, lab.lanes.get(1)), ALT, 1);
        check("alt-click: one track's", lab.laneSel().size() == 1 && lab.laneAlone);
        lab.shapes.put(1, lab.lanes.get(1).curve.withPoints(new double[]{0, 1}, new double[]{0, 1}));
        check("redrawn alone it leaves the link; the other two stay one", lab.lanes.get(1).group == 0 && group(lab, 1).size() == 2 && lab.lanes.get(0).curve.x.length == 3);
        lab.doUndo();
        check("undo: three again", group(lab, 1).size() == 3);
        drag(lab, at(lab, 4), mid(lab, lab.lanes.get(1)), at(lab, 6), mid(lab, lab.lanes.get(1)), ALT);
        check("alt-dragged off: on its own", lab.lanes.get(1).group == 0 && Math.abs(lab.lanes.get(1).start - 5) < 1e-6 && Math.abs(lab.lanes.get(0).start - 3) < 1e-6);
        lab.doUndo();
        click(lab, at(lab, 4), mid(lab, lab.lanes.get(1)), ALT, 1); lab.deleteGroup();
        check("alt-click, DEL: off that track only", group(lab, 1).size() == 2 && lab.lanes.size() == 6);
        lab.doUndo();
        click(lab, at(lab, 4), mid(lab, lab.lanes.get(1)), 0, 1); lab.deleteGroup();
        check("click, DEL: off all of them", group(lab, 1).isEmpty() && lab.lanes.size() == 4);
        lab.doUndo();

        // more tracks
        lab.linkTrack(lab.lanes.get(0), 6);
        check("on one more track, linked, picked", group(lab, 1).size() == 4 && lab.laneSel().size() == 4 && lab.trackFaders[6] != null);
        lab.linkTrack(lab.lanes.get(0), 6);
        check("and off it", group(lab, 1).size() == 3 && lab.trackFaders[6] == null);
        lab.linkTrack(lab.lanes.get(4), 7);
        check("a curve on its own becomes a link", lab.lanes.get(4).group > 2 && lab.linked(lab.lanes.get(4)).size() == 2);
        lab.doUndo();
        click(lab, at(lab, 4), mid(lab, lab.lanes.get(0)), 0, 1); lab.unlinkSel();
        check("unlinked", group(lab, 1).isEmpty() && lab.lanes.size() == 7);
        lab.doUndo();
        drag(lab, at(lab, 2.6), lab.stripY(0) + 1, at(lab, 5), lab.stripY(0) + 6, 0);
        check("a box in one strip takes a linked curve with all its tracks", lab.laneSel().size() == 3);

        // shapes: the curve in bar 5 of track 2 gets the same drawing, so naming one names both
        lab.setLane(3, lab.lanes.get(3).with(lab.lanes.get(3).curve.withPoints(lab.lanes.get(0).curve.x, lab.lanes.get(0).curve.y))); lab.markEdit();
        check("named: the linked three and the other one drawn the same", lab.nameShape(lab.lanes.get(0), "slow dip") && lab.shapeUses("slow_dip") == 4);
        check("the name is taken; a trim takes none", !lab.nameShape(lab.lanes.get(4), "slow_dip") && !lab.nameShape(lab.lanes.get(5), "level"));
        lab.selectLanes(List.of());
        lab.shapes.laneMode = true; lab.shapes.cur = 3; lab.shapes.put(3, lab.lanes.get(3).curve.withPoints(new double[]{0, 0.7, 1}, new double[]{1, -1, 1}));
        check("redrawn in one place: everywhere", lab.lanes.stream().filter(l -> "slow_dip".equals(l.shape)).allMatch(l -> l.curve.x[1] == 0.7) && lab.shapeUses("slow_dip") == 4 && group(lab, 1).size() == 3);
        lab.shapes.put(3, lab.lanes.get(3).curve.withLen(1));
        check("how long a pass takes is each use's own", lab.lanes.get(3).curve.len == 1 && lab.lanes.get(0).curve.len == 2 && lab.shapeUses("slow_dip") == 4);
        click(lab, at(lab, 3), mid(lab, lab.lanes.get(4)), 0, 1); lab.useShape("slow_dip");
        check("another curve takes it, keeping its depth", "slow_dip".equals(lab.lanes.get(4).shape) && lab.lanes.get(4).curve.x[1] == 0.7 && lab.lanes.get(4).curve.depth == -0.5);
        click(lab, at(lab, 9), mid(lab, lab.lanes.get(3)), ALT, 1); lab.shapes.put(3, lab.lanes.get(3).curve.withPoints(new double[]{0, 1}, new double[]{0, 1}));
        check("alt-picked and redrawn: that one only, off the name", lab.lanes.get(3).shape == null && lab.shapeUses("slow_dip") == 4 && lab.lanes.get(0).curve.x.length == 3);
        List<Curve.Lane> back = SfxFormat.parseLanes(lab.lanes.stream().map(l -> l.line().trim()).toList());
        check("names in the file", back.stream().filter(l -> "slow_dip".equals(l.shape)).count() == 4);
        check("the menus build", lab.curveMenuOf(lab.lanes.get(0), 0, at(lab, 4)).getComponentCount() > 8 && lab.shapeMenu(lab.lanes.get(3)).getItemCount() >= 2);
        click(lab, at(lab, 4), mid(lab, lab.lanes.get(0)), 0, 1);
        shot(lab, shots.resolve("shapes.png")); shot(lab.shapes, shots.resolve("shapes-panel.png"));
    }

    /** On a real song: pictures, and a section moved elsewhere sounding the same. */
    static void song(Path p, Path shots) throws Exception {
        SfxLab lab = new SfxLab();
        lab.benchOn = false; lab.stepsOn = false; lab.paramFold = false; lab.setSize(1600, 1100);
        lab.loadProjectFile(p);
        lab.shapes = new SfxLab.ShapePanel(lab); lab.shapes.setSize(348, 1100);
        String txt = lab.projectText();
        List<Curve.Lane> was = List.copyOf(lab.lanes);
        double bar = lab.barS();
        int bars = (int) Math.ceil(was.stream().mapToDouble(Curve.Lane::end).max().orElse(0) / bar), bad = 0, over = 0;
        for (int b = 0; b + 4 <= bars; b += 4) {
            double x = b * bar, y = x + 4 * bar;
            boolean rings = was.stream().anyMatch(l -> lab.inRegion(l, x, y) && l.end() > y + 0.03 && lab.tail(l, y));   // goes whole with its section
            if (rings) { over++; continue; }
            lab.loopA = x; lab.loopB = y; lab.snapOn = true;
            lab.copyRegion(true);
            double d1 = differ(was, lab.lanes, 0, x, 0), d2 = differ(was, lab.lanes, y, bars * bar, x - y);
            lab.insertPaste(0);
            double d3 = differ(was, lab.lanes, x, y, -x);
            lab.doUndo(); lab.doUndo();
            lab.loopA = x; lab.loopB = y; lab.repeatRegion();
            d1 = Math.max(d1, differ(was, lab.lanes, 0, y, 0)); d2 = Math.max(d2, differ(was, lab.lanes, y, bars * bar, y - x)); d3 = Math.max(d3, differ(was, lab.lanes, x, y, y - x));
            lab.doUndo();
            if (d1 > 0.02 || d2 > 0.02 || d3 > 0.02) { bad++; System.out.printf("  bar %d: %.3f %.3f %.3f%n", b + 1, d1, d2, d3); }
        }
        check("every four bars cut and moved to the top, and repeated: faders as they were (" + over + " stretches skipped, a curve rings out of them), " + bad + " off", bad == 0);
        lab.loopA = lab.loopB = 0;
        List<Curve.Lane> now = lab.lanes;
        check("undone: the curves as loaded", now.equals(was));
        int alike = lab.alike().size(); lab.linkAlike();
        check("linked the song's " + alike + " gestures: no fader moved", alike > 40 && untouched(was, lab.lanes));
        Files.writeString(shots.resolve("linked.sfx"), lab.projectText());
        now = List.copyOf(lab.lanes);
        System.out.println("  lanes " + now.size() + ", as things to edit " + (now.stream().filter(l -> l.group == 0).count() + now.stream().filter(l -> l.group > 0).map(l -> l.group).distinct().count()));
        lab.showSpan(188 * bar, 200 * bar); lab.trackScroll = 0; lab.laneH = SfxLab.LANE_FULL;
        shot(lab, shots.resolve("song-closed.png"));
        lab.toggleStrip(4);
        lab.selectLanes(lab.linked(now.stream().filter(l -> l.track == 4 && l.start > 192 * bar).findFirst().get()));
        long t0 = System.nanoTime();
        shot(lab, shots.resolve("song-open.png")); 
        for (int i = 0; i < 10; i++) { BufferedImage im = new BufferedImage(1600, 1100, 1); lab.paint(im.createGraphics()); }
        System.out.printf("  a frame with the strip open: %.1f ms%n", (System.nanoTime() - t0) / 11e6);
        shot(lab.shapes, shots.resolve("song-panel.png"));
        lab.showSpan(0, 231 * bar);
        shot(lab, shots.resolve("song-far.png"));
    }
}
