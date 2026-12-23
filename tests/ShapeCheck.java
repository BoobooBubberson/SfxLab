import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import sfxlab.runtime.*;

/** Control curves, lanes, the notch and the second filter (runtime), and the shapes panel (headless; never saves).
 *  Arg: a folder for the panel's screenshots. Prints the engine's cost with and without them. */
public class ShapeCheck {
    static int fails = 0;
    static void check(String what, boolean ok) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }

    static double[][] render(List<Clip> cs, double seconds) {
        Engine e = new Engine();
        int n = (int) (seconds * Sfx.SR);
        double[] l = new double[n], r = new double[n];
        for (int i = 0; i < n; i += 512) {
            int m = Math.min(512, n - i);
            double[] bl = new double[m], br = new double[m];
            e.renderBlock(cs, null, null, null, bl, br, m);
            System.arraycopy(bl, 0, l, i, m); System.arraycopy(br, 0, r, i, m);
        }
        return new double[][]{l, r};
    }
    static double rms(double[] x, double from, double to) {
        int a = (int) (from * Sfx.SR), b = Math.min(x.length, (int) (to * Sfx.SR));
        double s = 0;
        for (int i = a; i < b; i++) s += x[i] * x[i];
        return Math.sqrt(s / Math.max(1, b - a));
    }
    static Clip noise(double dur) {
        Clip c = new Clip("n", Sfx.NOISE, 0, 0, dur, 5);
        c.p[Sfx.P_ATT] = 0; c.p[Sfx.P_REL] = 0;
        return c;
    }
    static int tail(Clip c, int j) { return c.p.length - Sfx.N_TAIL + j; }
    static Curve crv(String s) { return Curve.parse(s); }
    static MouseEvent ev(java.awt.Component src, int id, int x, int y, int clicks, boolean right) {
        return new MouseEvent(src, id, 0, right ? InputEvent.BUTTON3_DOWN_MASK : InputEvent.BUTTON1_DOWN_MASK, x, y, clicks, false, right ? MouseEvent.BUTTON3 : MouseEvent.BUTTON1);
    }

    public static void main(String[] a) throws Exception {
        System.setProperty("java.awt.headless", "true");
        System.setProperty("sfxlab.noautosave", "true");
        Path shots = Paths.get(a.length > 0 ? a[0] : ".");
        Files.createDirectories(shots);

        // ---- the curve itself
        Curve u = crv("cutoff/0.5/0.25/ls/0:0;0.5:1;1:-1");
        check("a curve token reads and writes back the same", u.token().equals("crv=cutoff/0.5/0.25/ls/0:0;0.5:1;1:-1") && u.loop && u.interp == Curve.SMOOTH && u.x.length == 3);
        Curve lin = crv("cutoff/1/0/-/0:0;0.5:1;1:0");
        check("lines: halfway up a segment is halfway", Math.abs(lin.at(0.25) - 0.5) < 1e-12 && lin.at(0.5) == 1 && lin.at(1) == 0 && lin.at(-1) == 0);
        check("steps hold the point behind them", crv("cutoff/1/0/h/0:0.2;0.5:1;1:0").at(0.49) == 0.2);
        check("a loop wraps its phase, a single pass stops at the end", u.phase(2.25) == 0.25 && lin.phase(2.25) == 1);
        check("a curve may not move a switch, a count or a harmonic control",
              crv("filter/1/0/-/0:0;1:1").problem(Sfx.TONE, 0, 1) != null && crv("tilt/1/0/-/0:0;1:1").problem(Sfx.TONE, 0, 1) != null && lin.problem(Sfx.TONE, 0, 1) == null);
        check("a chain may only reach a later curve", crv("c1.depth/1/0/-/0:0;1:1").problem(Sfx.TONE, 0, 2) != null && crv("c2.depth/1/0/-/0:0;1:1").problem(Sfx.TONE, 0, 2) == null);
        boolean threw = false;
        try { crv("cutoff/1/0/-/0:0"); } catch (IllegalArgumentException e) { threw = true; }
        check("a one-point curve is refused", threw);

        // ---- the engine: untouched without curves, and a flat curve changes nothing
        Clip base = noise(1); base.p[Sfx.P_CUT] = 0.3;
        double[][] plain = render(List.of(base), 1);
        Clip flat = Sfx.copyClip(base); flat.curves = new Curve[]{crv("cutoff/0.5/0/-/0:0;1:0")};
        check("a curve that adds nothing renders the same samples as no curve", Arrays.equals(plain[0], render(List.of(flat), 1)[0]));
        Clip open = Sfx.copyClip(base); open.curves = new Curve[]{crv("cutoff/0.6/0/-/0:0;1:1")};
        double[][] sw = render(List.of(open), 1);
        check("a rising curve on the cutoff opens the filter: the end is much louder than the start",
              rms(sw[0], 0.8, 1) > 2.5 * rms(sw[0], 0, 0.2) && Math.abs(rms(sw[0], 0, 0.05) / rms(plain[0], 0, 0.05) - 1) < 0.2);
        Clip fade = Sfx.copyClip(base); fade.curves = new Curve[]{crv("volume/-1/0/-/0:0;1:1")};
        double[][] fd = render(List.of(fade), 1);
        check("a volume curve fades the clip out", rms(fd[0], 0.95, 1) < 0.08 * rms(fd[0], 0, 0.1) && rms(fd[0], 0, 0.02) > 0.9 * rms(plain[0], 0, 0.02));
        Clip chain = Sfx.copyClip(base); chain.curves = new Curve[]{crv("c2.depth/-1/0/-/0:1;1:1"), crv("cutoff/0.6/0/-/0:0;1:1")};
        check("a chain scales the later curve's depth: at -1 it cancels it", Arrays.equals(plain[0], render(List.of(chain), 1)[0]));
        Clip gate = Sfx.copyClip(base); gate.curves = new Curve[]{crv("volume/1/0.1/lh/0:0;0.5:-1;1:-1")};
        double[][] gt = render(List.of(gate), 1);
        check("a looping step curve gates the level ten times a second", rms(gt[0], 0.06, 0.09) < 1e-9 && rms(gt[0], 0.11, 0.14) > 0.5 * rms(plain[0], 0.11, 0.14) && rms(gt[0], 0.96, 0.99) < 1e-9);
        Clip fast = Sfx.copyClip(base); fast.curves = new Curve[]{crv("c2.rate/1/0/-/0:1;1:1"), crv("volume/1/0.2/lh/0:0;0.5:-1;1:-1")};
        double[][] ft = render(List.of(fast), 1);
        check("a chain onto a curve's speed doubles it", rms(ft[0], 0.06, 0.09) < 1e-9 && rms(ft[0], 0.11, 0.14) > 0.5 * rms(plain[0], 0.11, 0.14));

        // ---- live (bench) clips take the same curves through their smoothed params
        Clip lv = Sfx.copyClip(open); lv.mod = new double[lv.p.length];
        double[][] lvr = render(List.of(lv), 1);
        check("a live layer's curve opens its filter too", rms(lvr[0], 0.8, 1) > 2.5 * rms(lvr[0], 0, 0.2));

        // ---- lanes
        List<String> proj = List.of("lane 0 1.0000 1.0000 cutoff/0.6/0/-/0:0;1:1", "lane all 0 4 volume/-0.5/0/-/0:1;1:1",
                                    SfxFormat.clipLine(base).trim().replace("clip n 2 0 0.0000", "clip n 2 0 0.5000"),
                                    SfxFormat.clipLine(base).trim().replace("clip n 2 0 0.0000", "clip n 2 1 0.5000"),
                                    SfxFormat.clipLine(base).trim().replace("clip n 2 0 0.0000 1.0000", "clip n 2 0 5.0000 1.0000"));
        List<Clip> pc = SfxFormat.parseProjectNotes(proj, null, null, null, null);
        check("lanes hang on the clips they cover: the track's, everyone's, and none past their end",
              pc.size() == 3 && pc.get(0).lanes != null && pc.get(0).lanes.length == 2 && pc.get(1).lanes.length == 1 && pc.get(2).lanes == null);
        double[][] ln = render(List.of(pc.get(0)), 1.6);
        Clip ref = Sfx.copyClip(base); ref.start = 0.5;
        double[][] rf = render(List.of(ref), 1.6);
        check("a lane acts inside its span only (and the volume lane halves the level)",
              Math.abs(rms(ln[0], 0.6, 0.95) / rms(rf[0], 0.6, 0.95) - 0.5) < 0.02 && rms(ln[0], 1.3, 1.5) > 0.7 * rms(rf[0], 1.3, 1.5));
        check("a lane line writes back the same", new Curve.Lane(0, 1, 1, crv("cutoff/0.6/0/-/0:0;1:1")).line().trim().equals(proj.get(0)));

        // ---- the format: clips, instruments, families
        Clip rt = SfxFormat.parseProject(List.of(SfxFormat.clipLine(chain).trim()), null, null, null).get(0);
        check("a clip's curves survive its line", rt.curves != null && rt.curves.length == 2 && SfxFormat.clipLine(rt).equals(SfxFormat.clipLine(chain)));
        List<String> song = List.of("inst lead 1 cutoff=0.3 crv=cutoff/0.4/0.2/-/0:1;1:0", "clip lead 1 0 0 0.5 1 pitch=3", "clip lead 1 0 1 0.5 2 pitch=5");
        List<Clip> notes = SfxFormat.parseProjectNotes(song, null, null, null, null);
        check("an instrument's curves play on every note of it", notes.get(0).curves != null && notes.get(0).curves == notes.get(1).curves && notes.get(0).curves[0].depth == 0.4);
        List<String> fam = List.of("bench 1", "layer a hum 1 0 1 crv=cutoff/0.3/2/l/0:0;1:1", "layer b hum 1 0 1 crv=c1.depth/1/0/-/0:0;1:1", "layer c hum 1 0 1 crv=nonsense/1/0/-/0:0;1:1");
        List<String> probs = SfxFormat.validateFamily(fam);
        check("a family's curves are validated: a good one passes, a backward chain and an unknown param are named (" + probs.size() + ")",
              probs.size() == 2 && probs.get(0).contains("later curve") && probs.get(1).contains("no such param"));

        // ---- the notch and the second filter
        Clip tone = new Clip("t", Sfx.TONE, 0, 0, 1, 1);
        tone.p[Sfx.P_ATT] = 0; tone.p[Sfx.P_REL] = 0; tone.p[Sfx.NCOMMON] = 0; tone.p[Sfx.NCOMMON + 1] = 2;   // a sine pair at 110 Hz
        tone.p[Sfx.P_CUT] = Math.log(110.0 / 40) / Math.log(250); tone.p[Sfx.P_RES] = 0.3;
        double thru = rms(render(List.of(tone), 1)[0], 0.5, 1);
        tone.p[Sfx.P_MODE] = 3;
        double notched = rms(render(List.of(tone), 1)[0], 0.5, 1);
        check(String.format(Locale.ROOT, "a notch at a sine's own frequency takes it out (%.1f dB)", 20 * Math.log10(notched / thru)), notched < 0.1 * thru);
        Clip nz = noise(1);
        double full = rms(render(List.of(nz), 1)[0], 0.2, 1);
        nz.p[Sfx.P_CUT] = 0.7;
        double lp = rms(render(List.of(nz), 1)[0], 0.2, 1);
        nz.p[tail(nz, 22)] = 3; nz.p[tail(nz, 23)] = 0.55;
        double band = rms(render(List.of(nz), 1)[0], 0.2, 1);
        check(String.format(Locale.ROOT, "a high-pass on filter 2 under a low-pass on filter 1 leaves a band (%.3f > %.3f > %.3f)", full, lp, band), band < 0.8 * lp && band > 0.05 * lp && lp < full);
        nz.p[tail(nz, 22)] = 0;
        check("filter 2 off: its cutoff and resonance are not heard", Math.abs(rms(render(List.of(nz), 1)[0], 0.2, 1) - lp) < 1e-12);
        nz.p[tail(nz, 22)] = 3; nz.p[Sfx.P_CSWP] = -0.5;
        double apart = rms(render(List.of(nz), 1)[0], 0.8, 1);
        nz.p[tail(nz, 25)] = 1;
        double linked = rms(render(List.of(nz), 1)[0], 0.8, 1);
        check("linked, filter 2 follows filter 1's sweep down: the band survives where apart it had closed", linked > 2 * apart);

        // ---- the panel
        SfxLab lab = new SfxLab();
        lab.clearWorkspace();
        lab.setSize(1200, 918);
        Clip pl = new Clip("pluck", Sfx.TONE, 0, 0, 1.2, 3);
        pl.p[Sfx.P_CUT] = 0.35; pl.p[Sfx.P_RES] = 0.4; pl.p[tail(pl, 17)] = 0.15; pl.p[tail(pl, 18)] = 0.35; pl.p[tail(pl, 19)] = 0.4; pl.p[tail(pl, 21)] = 0.08;
        pl.p[tail(pl, 22)] = 3; pl.p[tail(pl, 23)] = 0.15;
        synchronized (lab.lock) { lab.clips.add(pl); }
        lab.sel = pl;
        SfxLab.ShapePanel sp = new SfxLab.ShapePanel(lab);
        lab.shapes = sp;
        sp.setSize(SfxLab.ShapePanel.W, 918);
        shot(sp, shots.resolve("shapes-envelope.png"));
        // drag the attack handle to a quarter of the clip
        java.awt.Point h = sp.envHandles(pl)[0];
        sp.press(ev(sp, MouseEvent.MOUSE_PRESSED, h.x, h.y, 1, false));
        sp.dragTo(ev(sp, MouseEvent.MOUSE_DRAGGED, sp.envR.x + sp.envR.width / 4, h.y, 1, false));
        check(String.format(Locale.ROOT, "dragging the A handle a quarter of the way along sets the attack to a quarter of the clip (%.3f s)", pl.p[Sfx.P_ATT]), Math.abs(pl.p[Sfx.P_ATT] - 0.3) < 0.01);
        sp.drag = 0; lab.pendingSnap = null;
        lab.doUndo();
        pl = lab.clips.get(0); lab.sel = pl;
        check("and ctrl+Z puts it back", Math.abs(pl.p[Sfx.P_ATT] - 0.02) < 1e-9);
        // the D handle: sideways the decay, up and down the sustain
        h = sp.envHandles(pl)[1];
        sp.press(ev(sp, MouseEvent.MOUSE_PRESSED, h.x, h.y, 1, false));
        sp.dragTo(ev(sp, MouseEvent.MOUSE_DRAGGED, sp.envR.x + sp.envR.width / 2, sp.envR.y + sp.envR.height - 4 - (sp.envR.height - 8) / 2, 1, false));
        check(String.format(Locale.ROOT, "the D handle sets decay (%.3f s) and sustain (%.2f) together", pl.p[tail(pl, 17)], pl.p[tail(pl, 18)]),
              Math.abs(pl.p[tail(pl, 17)] - (0.6 - 0.02) / 3) < 0.01 && Math.abs(pl.p[tail(pl, 18)] - 0.5) < 0.05);
        sp.drag = 0; lab.pendingSnap = null;
        // the filter dots
        sp.press(ev(sp, MouseEvent.MOUSE_PRESSED, sp.filX(1000), sp.resY(0.4), 1, false));
        check(String.format(Locale.ROOT, "pressing in the filter graph near dot 1 moves filter 1 there (%.0f Hz)", 40 * Math.pow(250, pl.p[Sfx.P_CUT])),
              Math.abs(40 * Math.pow(250, pl.p[Sfx.P_CUT]) - 1000) < 40 && Math.abs(pl.p[tail(pl, 23)] - 0.15) < 1e-9);
        sp.drag = 0; lab.pendingSnap = null;
        // curves: add one, move a point, see it on the clip and in the project text
        sp.addCurve("cutoff");
        check("+ add gives the clip a curve on the cutoff", pl.curves != null && pl.curves.length == 1 && pl.curves[0].target.equals("cutoff") && pl.curves[0].depth == 0.25);
        sp.paintComponent(new BufferedImage(SfxLab.ShapePanel.W, 918, BufferedImage.TYPE_INT_RGB).createGraphics());   // lays the editor out
        int px = sp.edX(1), py = sp.edY(0);
        sp.press(ev(sp, MouseEvent.MOUSE_PRESSED, px, py, 1, false));
        sp.dragTo(ev(sp, MouseEvent.MOUSE_DRAGGED, px, sp.edY(-0.5), 1, false));
        check("dragging the last point down moves it", Math.abs(pl.curves[0].y[1] + 0.5) < 0.03);
        sp.drag = 0; lab.pendingSnap = null;
        sp.press(ev(sp, MouseEvent.MOUSE_PRESSED, sp.edX(0.5), sp.edY(0.8), 2, false));
        check("a double-click adds a point", pl.curves[0].x.length == 3 && Math.abs(pl.curves[0].x[1] - 0.5) < 0.01);
        sp.drag = 0; lab.pendingSnap = null;
        sp.press(ev(sp, MouseEvent.MOUSE_PRESSED, sp.edX(0.5), sp.edY(0.8), 1, true));
        check("a right-click removes it", pl.curves[0].x.length == 2);
        check("the project text carries the curve", lab.projectText().contains(" crv=cutoff/0.25/0/-/"));
        sp.addCurve("c1.depth");   // refused as a target for curve 2 by problem(): shown in the editor, harmless in the engine
        check("a backward chain is reported, not played", pl.curves[1].problem(pl.type, 1, 2) != null);
        sp.removeCur();
        sp.cur = 0;
        shot(sp, shots.resolve("shapes-curve.png"));
        // an instrument's notes share its curves
        lab.clearWorkspace();
        List<Clip> ns = SfxFormat.parseProjectNotes(song, null, null, null, lab.insts);
        synchronized (lab.lock) { lab.clips.addAll(ns); }
        lab.sel = ns.get(0);
        sp.addCurve("pitch");
        check("a curve added on a note goes to its instrument and every note of it",
              lab.insts.get("lead").curves.length == 2 && ns.get(1).curves == lab.insts.get("lead").curves && lab.projectText().lines().filter(l -> l.contains("crv=")).count() == 1);
        // a note's own curves (2026-12-20): after shift+I a curve edit stays on the selected note, as a slider edit does
        lab.multi.clear();
        Curve[] instCv = lab.insts.get("lead").curves;
        lab.editInst = false;
        sp.cur = 0;
        sp.edit("", cu -> cu.withDepth(0.77));
        check("note edits: the curve changes on that note alone; the instrument and its other notes keep theirs",
              ns.get(0).curves != instCv && ns.get(0).curves[0].depth == 0.77 && lab.insts.get("lead").curves == instCv && ns.get(1).curves == instCv && lab.ownCurves(ns.get(0)) && !lab.ownCurves(ns.get(1)));
        String own = lab.projectText();
        check("the note's line carries its curves, and they come back on a reload",
              own.lines().filter(l -> l.startsWith("clip ") && l.contains("crv=")).count() == 1
              && SfxFormat.parseProjectNotes(Arrays.asList(own.split("\n")), null, null, null, null).get(0).curves[0].depth == 0.77
              && SfxFormat.sameCurves(SfxFormat.parseProjectNotes(Arrays.asList(own.split("\n")), null, null, null, null).get(1).curves, instCv));
        lab.editInst = true;
        sp.edit("", cu -> cu.withDepth(0.5));
        check("a note with its own curves keeps getting its own edits, whatever the mode", ns.get(0).curves[0].depth == 0.5 && lab.insts.get("lead").curves == instCv);
        lab.sel = ns.get(1);
        sp.cur = 0;
        sp.edit("", cu -> cu.withDepth(0.31));
        check("an instrument edit moves the notes that follow it and leaves the note with its own alone",
              lab.insts.get("lead").curves[0].depth == 0.31 && ns.get(1).curves == lab.insts.get("lead").curves && ns.get(0).curves[0].depth == 0.5);
        lab.sel = ns.get(0);
        lab.setCurves(ns.get(0), null);
        String none = lab.projectText();
        check("a note with no curves under an instrument that has some: `crv=-`, and it reloads bare",
              none.lines().anyMatch(l -> l.startsWith("clip ") && l.endsWith(" crv=-")) && SfxFormat.parseProjectNotes(Arrays.asList(none.split("\n")), null, null, null, null).get(0).curves == null);
        lab.resetCurves();
        check("reset: the note plays the instrument's curves again, and its line carries none", !lab.ownCurves(ns.get(0)) && ns.get(0).curves == lab.insts.get("lead").curves
              && lab.projectText().lines().filter(l -> l.contains("crv=")).count() == 1);
        lab.editInst = false;
        sp.cur = 0;
        sp.edit("", cu -> cu.withDepth(0.9));
        lab.editInst = true;
        lab.pushCurves(ns.get(0));
        check("→ inst: the instrument takes the note's curves and the others follow", lab.insts.get("lead").curves[0].depth == 0.9 && ns.get(1).curves == lab.insts.get("lead").curves && !lab.ownCurves(ns.get(0)));
        // lanes
        sp.laneMode = true;
        sp.addCurve("volume");
        check("a lane lands on the selected clip's track and span, and reaches the clip", lab.lanes.size() == 1 && lab.lanes.get(0).track == 0 && ns.get(0).lanes != null && ns.get(1).lanes == null
              && lab.projectText().contains("lane 0 0.0000 0.5000 volume/"));
        List<Clip> copies = new ArrayList<>();
        for (Clip c : lab.clips) copies.add(Sfx.copyClip(c));
        check("an export's copies of the clips play under the same lanes", copies.get(0).lanes == ns.get(0).lanes && copies.get(0).lanes != null);
        lab.doUndo();
        check("undo takes the lane away again", lab.lanes.isEmpty() && lab.clips.get(0).lanes == null);
        // many lanes: the list scrolls and the editor stays on the panel
        {
            lab.sel = lab.clips.get(0);
            for (int i = 0; i < 42; i++) lab.lanes.add(new Curve.Lane(0, i * 0.4, 0.4, crv("cutoff/0.1/0/s/0:0;0.5:1;1:0")));
            lab.markEdit();
            java.awt.Dimension was = sp.getSize();
            boolean fits = true;
            for (int ph : new int[]{818, 900, 1050, 1400}) {
                sp.setSize(ShapePanel_W, ph); sp.cur = 0; sp.laneMode = true;
                shot(sp, shots.resolve("shapes-lanes-" + ph + ".png"));
                fits &= sp.edR.height >= 90 && sp.edR.y + sp.edR.height <= ph && sp.listRows >= 3 && sp.listR.y + sp.listR.height < sp.edR.y;
            }
            check("42 lanes: the editor stays on the panel at every window height, the list above it", fits);
            sp.setSize(ShapePanel_W, 900); sp.cur = 41;
            shot(sp, shots.resolve("shapes-lanes-end.png"));
            check("picking a lane further down scrolls to it", sp.listTop + sp.listRows == 42);
            int lx = sp.listR.x + 20, ly = sp.listR.y + 8;
            sp.dispatchEvent(new java.awt.event.MouseWheelEvent(sp, java.awt.event.MouseEvent.MOUSE_WHEEL, 0, 0, lx, ly, 0, false, java.awt.event.MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, -100));
            shot(sp, shots.resolve("shapes-lanes-top.png"));
            check("the wheel scrolls the list and stops at its top, the edited lane staying as it was", sp.listTop == 0 && sp.cur == 41);
            sp.press(new java.awt.event.MouseEvent(sp, java.awt.event.MouseEvent.MOUSE_PRESSED, 0, 0, lx, ly + 2 * 16, 1, false));
            check("a click takes the row under it", sp.cur == 2);
            sp.laneHere = true;
            shot(sp, shots.resolve("shapes-lanes-here.png"));
            int[] here = sp.listed();
            check("only the selected clip's lanes: " + here.length + " of 42, one of them in the editor", here.length == 2 && here[0] == 0 && here[1] == 1 && sp.cur == 0);
            sp.laneHere = false; lab.lanes.clear(); lab.markEdit(); sp.cur = 0; sp.setSize(was);
        }
        lab.sel = lab.clips.get(0);
        lab.sel.p[Sfx.NCOMMON + 5] = 0;   // no FM: env→FM and the mod envelope's decay are drawn dim
        shot(lab, shots.resolve("shapes-sliders.png"));
        java.awt.Rectangle last = lab.sliderRect(lab.sel.p.length - 1);
        check("every slider of a tones clip is on the panel (" + lab.sel.p.length + " params, the last ends at x " + (last.x + last.width) + ")", last.x + last.width < lab.getWidth() && last.y + last.height < lab.getHeight() - 113);
        check("the slider tooltip explains the renamed envelope controls",
              lab.getToolTipText(new MouseEvent(lab, MouseEvent.MOUSE_MOVED, 0, 0, lab.sliderRect(tail(lab.sel, 18)).x + 5, lab.sliderRect(tail(lab.sel, 18)).y + 5, 0, false)).contains("Does nothing right now"));

        // ---- what it costs: 24 voices for 20 s, the plain engine against curves and the second filter
        System.out.println(String.format(Locale.ROOT, "cost  24 tones voices, 20 s of audio: plain %.0f ms · 3 curves each %.0f ms · filter 2 on %.0f ms · both %.0f ms",
                cost(0, false), cost(3, false), cost(0, true), cost(3, true)));
        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
    static final int ShapePanel_W = 348;
    static double cost(int curves, boolean f2) {
        ArrayList<Clip> cs = new ArrayList<>();
        for (int i = 0; i < 24; i++) {
            Clip c = new Clip("v", Sfx.TONE, i % 8, 0, 20, i);
            c.p[Sfx.P_PITCH] = i; c.p[Sfx.P_CUT] = 0.5;
            if (f2) { c.p[tail(c, 22)] = 3; c.p[tail(c, 23)] = 0.2; }
            if (curves > 0) c.curves = new Curve[]{crv("cutoff/0.3/0.5/l/0:0;0.3:1;1:0"), crv("pitch/0.2/0.21/ls/0:0;0.25:1;0.75:-1;1:0"), crv("volume/-0.5/0/-/0:0;1:1")};
            cs.add(c);
        }
        double best = 1e18;
        for (int rep = 0; rep < 3; rep++) { long t0 = System.nanoTime(); render(cs, 20); best = Math.min(best, (System.nanoTime() - t0) / 1e6); }
        return best;
    }
    static void shot(java.awt.Component c, Path out) throws Exception {
        BufferedImage img = new BufferedImage(c.getWidth(), c.getHeight(), BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = img.createGraphics();
        c.paint(g);
        g.dispose();
        javax.imageio.ImageIO.write(img, "png", out.toFile());
    }
}
