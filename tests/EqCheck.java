import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import sfxlab.runtime.*;

/** The track equaliser (2026-12-21): its line, off and flat, the response it really has against the one its window draws, the
 *  sends, a track with an amp, both render paths, gliding, sleeping, and the lab: its window's handles, save, load, undo, a
 *  moved track, an export. Headless. */
public class EqCheck {
    static int fails = 0;
    static void check(String what, boolean ok) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }
    static double[] with(double... kv) { double[] p = Eq.defaults(); for (int i = 0; i < kv.length; i += 2) p[(int) kv[i]] = kv[i + 1]; return p; }
    static Clip tone(int track, double pitch, double level) {
        Clip c = new Clip("s" + track, Sfx.TONE, track, 0, 1.5, 7 + track);
        c.p[Sfx.P_PITCH] = pitch; c.p[Sfx.P_LEVEL] = level; c.p[Sfx.P_ATT] = 0.002; c.p[Sfx.P_REL] = 0.05;
        return c;
    }
    static double[] render(List<Clip> cs, double[][] amps, double[][] eqs, boolean blocks) {
        Engine e = new Engine(); e.amps = amps; e.eqs = eqs;
        double[] l = new double[Sfx.BLOCK], r = new double[Sfx.BLOCK], o = new double[2], out = new double[500 * Sfx.BLOCK];
        for (int i = 0; i < out.length; i += Sfx.BLOCK) {
            if (blocks) { e.renderBlock(cs, null, null, null, l, r, Sfx.BLOCK); System.arraycopy(l, 0, out, i, Sfx.BLOCK); }
            else for (int k = 0; k < Sfx.BLOCK; k++) { e.render(cs, null, null, null, o); out[i + k] = o[0]; }
        }
        return out;
    }
    static double rms(double[] x, double a, double b) { double s = 0; int i0 = (int) (a * Sfx.SR), i1 = (int) (b * Sfx.SR); for (int i = i0; i < i1; i++) s += x[i] * x[i]; return Math.sqrt(s / (i1 - i0)); }
    static double[][] on(int tr, double[] p) { double[][] a = new double[Sfx.TRACKS][]; a[tr] = p; return a; }

    public static void main(String[] a) throws Exception {
        System.setProperty("java.awt.headless", "true"); System.setProperty("sfxlab.noautosave", "true");
        double[] p = with(Eq.CUT, 80, Eq.LOW, 3, Eq.B1, -6, Eq.B1F, 400, Eq.B1Q, 2, Eq.HIGH, 4);
        check("reads back: " + Eq.line(3, p).trim(), Arrays.equals(p, Eq.parse(List.of(Eq.line(3, p).trim()))[3]));
        double[] odd = Eq.parse(List.of("eq 1 b1=99 wobble=2 low=x", "eq 99 b1=2", "eq y"))[1];
        check("out of range is clamped, nonsense skipped", odd[Eq.B1] == 15 && odd[Eq.LOW] == 0);

        // the response: a sine at each frequency through the filters, against what the window draws
        double worst = 0;
        for (double[] q : new double[][]{p, with(Eq.LOW, -9, Eq.LOWF, 200), with(Eq.B2, 12, Eq.B2F, 3000, Eq.B2Q, 0.5), with(Eq.HIGH, -12, Eq.HIGHF, 4000), with(Eq.CUT, 300)})
            for (double hz : new double[]{40, 90, 200, 400, 900, 3000, 7000, 12000}) {
                Eq.State s = new Eq.State(); double[] x = new double[6]; double in = 0, out = 0;
                for (int i = 0; i < Sfx.SR; i++) {
                    double v = Math.sin(2 * Math.PI * hz * i / Sfx.SR); x[0] = v; x[1] = v; x[2] = x[3] = x[4] = x[5] = 0;
                    s.process(q, x, 0, 6);
                    if (i > Sfx.SR / 2) { in += v * v; out += x[0] * x[0]; }
                }
                worst = Math.max(worst, Math.abs(10 * Math.log10(out / in) - Eq.response(q, hz)));
            }
        check(String.format("what it does is what it draws (at most %.3f dB apart)", worst), worst < 0.05);

        // in the engine
        List<Clip> cs = List.of(tone(0, -12, 0.3), tone(1, 12, 0.3), tone(2, 24, 0.2));
        double[] off = render(cs, null, null, true);
        check("no equaliser anywhere: bit-identical", Arrays.equals(off, render(cs, null, new double[Sfx.TRACKS][], true)));
        double[] flat = render(cs, null, on(1, Eq.defaults()), true); double d = 0; for (int i = 0; i < off.length; i++) d = Math.max(d, Math.abs(off[i] - flat[i]));
        check("a flat one changes nothing", d < 1e-12);
        check("both render paths, bit-identical", Arrays.equals(render(cs, null, on(1, p), true), render(cs, null, on(1, p), false)));
        double[][] am = on(0, Amp.defaults());
        check("...behind an amp too", Arrays.equals(render(cs, am, on(0, p), true), render(cs, am, on(0, p), false)));
        List<Clip> low = List.of(tone(0, -12, 0.2));
        double[] cutQ = with(Eq.CUT, 1000);
        double cut = 20 * Math.log10(rms(render(low, null, on(0, cutQ), true), 0.5, 1) / rms(render(low, null, null, true), 0.5, 1)), other = 20 * Math.log10(rms(render(low, null, on(5, cutQ), true), 0.5, 1) / rms(render(low, null, null, true), 0.5, 1));
        check(String.format("it reaches its own track (%.1f dB) and no other (%.1f)", cut, other), cut < -20 && other == 0);
        Clip wet = tone(0, -12, 0.2); wet.p[Sfx.P_ECHO] = 1;
        double sent = 20 * Math.log10(rms(render(List.of(wet), null, on(0, cutQ), true), 1.6, 1.8) / rms(render(List.of(wet), null, null, true), 1.6, 1.8));
        check(String.format("the echo hears it as well (%.1f dB)", sent), sent < -20);

        // a moved handle glides
        Eq.State s = new Eq.State(); double[] x = new double[6]; double last = 0, step = 0, own = 0; double[] q = Eq.defaults();
        for (int i = 0; i < Sfx.SR; i++) {
            if (i == Sfx.SR / 2) q[Eq.B1] = 12;
            x[0] = x[1] = 0.3 * Math.sin(2 * Math.PI * 350 * i / Sfx.SR); s.process(q, x, 0, 2);
            double v = Math.abs(x[0] - last); last = x[0];
            if (i > Sfx.SR / 2 - 5 && i < Sfx.SR / 2 + 3000) step = Math.max(step, v); else if (i > Sfx.SR * 3 / 4) own = Math.max(own, v);
        }
        check(String.format("a moved handle glides (largest step %.4f, the tone's own %.4f)", step, own), step <= own * 1.05);

        // the lab
        SfxLab lab = new SfxLab(); lab.setSize(1200, 918);
        lab.clips.clear(); for (Clip c : cs) lab.clips.add(Sfx.copyClip(c)); lab.markEdit();
        SfxLab.EqPane pane = new SfxLab.EqPane(lab, 1); pane.setSize(640, 330);
        Point h = pane.handle(pane.cur(), 2);
        ev(pane, MouseEvent.MOUSE_PRESSED, h.x, h.y, 1); ev(pane, MouseEvent.MOUSE_DRAGGED, (int) pane.xOf(500), (int) pane.yOf(-6), 1); ev(pane, MouseEvent.MOUSE_RELEASED, 0, 0, 1);
        double[] e1 = lab.trackEq[1];
        check("dragging a handle turns it on and sets it: " + (e1 == null ? "" : SfxLab.EqPane.text(e1, 2)), e1 != null && Math.abs(e1[Eq.B1] + 6) < 0.2 && Math.abs(e1[Eq.B1F] - 500) < 12);
        pane.dispatchEvent(new MouseWheelEvent(pane, MouseEvent.MOUSE_WHEEL, 1, 0, (int) pane.xOf(500), (int) pane.yOf(-6), 0, false, 0, 1, -3));
        check("the wheel narrows a bell", lab.trackEq[1][Eq.B1Q] > 1.3);
        pane.turn(false); boolean gone = lab.trackEq[1] == null; pane.turn(true);
        check("off and on: its settings come back", gone && lab.trackEq[1] != null && Math.abs(lab.trackEq[1][Eq.B1] + 6) < 0.2);
        double[] kept = lab.trackEq[1].clone();
        lab.swapTracks(1, 4); boolean moved = lab.trackEq[1] == null && Arrays.equals(lab.trackEq[4], kept); lab.doUndo();
        check("it moves with its track, and back", moved && Arrays.equals(lab.trackEq[1], kept));
        Path f = Files.createTempFile("eq", ".sfx"); Files.writeString(f, lab.projectText());
        lab.clearWorkspace(); boolean c0 = lab.trackEq[1] == null; lab.loadProjectFile(f);
        double far = 0; if (lab.trackEq[1] != null) for (int i = 0; i < kept.length; i++) far = Math.max(far, Math.abs(kept[i] - lab.trackEq[1][i]));
        check("saved, cleared, opened again", c0 && lab.trackEq[1] != null && far < 1e-3);
        double[] tv = new double[Sfx.TRACKS]; Arrays.fill(tv, 1);
        Path w1 = Files.createTempFile("e1", ".wav"), w2 = Files.createTempFile("e2", ".wav");
        SfxLab.renderFile(cs, tv, new boolean[Sfx.TRACKS], lab.chain(), w1, false, false, false, false, 0);
        SfxLab.renderFile(cs, tv, new boolean[Sfx.TRACKS], SfxLab.Chain.of(Files.readAllLines(f)), w2, false, false, false, false, 0);
        check("an export and a headless render of the file are the same", Arrays.equals(Files.readAllBytes(w1), Files.readAllBytes(w2)));
        ev(pane, MouseEvent.MOUSE_PRESSED, (int) pane.xOf(lab.trackEq[1][Eq.B1F]), (int) pane.yOf(lab.trackEq[1][Eq.B1]), 2);
        check("a double-click puts a band back", lab.trackEq[1][Eq.B1] == 0);

        lab.sel = null; Clip n4 = tone(4, 0, 0.3); lab.audition(n4);
        check("an auditioned note is heard on its own track", lab.audClip != null && lab.audClip.track == 4);

        if (a.length > 0) {   // the window, with a spectrum
            lab.trackEq[1] = with(Eq.CUT, 60, Eq.B1, -5, Eq.B1F, 350, Eq.B2, 4, Eq.B2F, 3000, Eq.HIGH, 3); lab.playing = true;
            Engine e = new Engine(); e.eqs = lab.trackEq; e.trackPeak[0] = 0; lab.liveEng = e; double[] l = new double[Sfx.BLOCK], r = new double[Sfx.BLOCK];
            Clip nz = new Clip("n", Sfx.NOISE, 1, 0, 3, 5); nz.p[Sfx.P_LEVEL] = 0.4;
            for (int i = 0; i < 200; i++) { e.renderBlock(List.of(nz), null, null, null, l, r, Sfx.BLOCK); if (i % 9 == 0) pane.tick(); }
            check("its spectrum is alive while the track plays", pane.specOut[120] > -80 && pane.specIn[120] > -80);
            Files.createDirectories(Paths.get(a[0]));
            BufferedImage im = new BufferedImage(640, 330, BufferedImage.TYPE_INT_RGB); Graphics2D g = im.createGraphics(); pane.paint(g); g.dispose();
            javax.imageio.ImageIO.write(im, "png", Paths.get(a[0], "eq.png").toFile());
        }
        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
    static void ev(Component c, int id, int x, int y, int n) { c.dispatchEvent(new MouseEvent(c, id, System.currentTimeMillis(), InputEvent.BUTTON1_DOWN_MASK, x, y, n, false, MouseEvent.BUTTON1)); }
}
