import java.nio.file.*;
import java.util.*;
import sfxlab.runtime.*;

/** The shared echo and room (2026-12-21): the line, off and the defaults against the fixed ones, echo times, repeats, the room's
 *  length and wait, thinning, ducking, a time changed while it plays, both render paths, and the lab. Headless. */
public class SpaceCheck {
    static int fails = 0;
    static void check(String what, boolean ok) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }
    static double[] with(double... kv) { double[] p = Space.defaults(); for (int i = 0; i < kv.length; i += 2) p[(int) kv[i]] = kv[i + 1]; return p; }
    static Clip tone(double pitch, double dur, double echo, double reverb) {
        Clip c = new Clip("s", Sfx.TONE, 0, 0, dur, 7);
        c.p[Sfx.P_PITCH] = pitch; c.p[Sfx.P_LEVEL] = 0.3; c.p[Sfx.P_ATT] = 0.002; c.p[Sfx.P_REL] = 0.01; c.p[Sfx.P_ECHO] = echo;
        for (int i = 0; i < Sfx.N_TAIL; i++) if (Sfx.TAIL_SPECS[i].name().equals("reverb")) c.p[c.p.length - Sfx.N_TAIL + i] = reverb;
        return c;
    }
    static double[] render(List<Clip> cs, double[] sp, double sec, boolean blocks) {
        Engine e = new Engine(); e.space = sp;
        int n = (int) (sec * Sfx.SR / Sfx.BLOCK) * Sfx.BLOCK;
        double[] l = new double[Sfx.BLOCK], r = new double[Sfx.BLOCK], o = new double[2], out = new double[2 * n];
        for (int i = 0; i < n; i += Sfx.BLOCK) {
            if (blocks) { e.renderBlock(cs, null, null, null, l, r, Sfx.BLOCK); for (int k = 0; k < Sfx.BLOCK; k++) { out[2 * (i + k)] = l[k]; out[2 * (i + k) + 1] = r[k]; } }
            else for (int k = 0; k < Sfx.BLOCK; k++) { e.render(cs, null, null, null, o); out[2 * (i + k)] = o[0]; out[2 * (i + k) + 1] = o[1]; }
        }
        return out;
    }
    /** An impulse through the thing itself: L and R out, interleaved. */
    static double[] ping(double[] p, double echo, double room, double sec) {
        Space.State s = new Space.State(); int n = (int) (sec * Sfx.SR); double[] o = new double[2], out = new double[2 * n];
        for (int i = 0; i < n; i++) { double x = i == 0 ? 1 : 0; s.process(p, x * echo, x * echo, x * room, x * room, o); out[2 * i] = o[0]; out[2 * i + 1] = o[1]; }
        return out;
    }
    static double db(double[] x, double a, double b) { double s = 0; int i0 = (int) (a * Sfx.SR) * 2, i1 = Math.min(x.length, (int) (b * Sfx.SR) * 2); for (int i = i0; i < i1; i++) s += x[i] * x[i]; return 10 * Math.log10(s / (i1 - i0) + 1e-20); }

    public static void main(String[] a) throws Exception {
        System.setProperty("java.awt.headless", "true"); System.setProperty("sfxlab.noautosave", "true");
        double[] p = with(Space.LEFT, 0.34091, Space.REPEATS, 0.4, Space.LENGTH, 2.5, Space.RDUCK, 0.3);
        check("reads back: " + Space.line(p).trim(), Arrays.equals(p, Space.parse(List.of(Space.line(p).trim()))));
        double[] odd = Space.parse(List.of("space repeats=7 wobble=2 room_pre=x"));
        check("out of range is clamped, nonsense skipped; no line, no space", odd[Space.REPEATS] == 0.9 && odd[Space.PRE] == 0 && Space.parse(List.of("master volume=1")) == null);

        List<Clip> ec = List.of(tone(0, 0.2, 0.6, 0)), rv = List.of(tone(0, 0.2, 0, 0.6)), both = List.of(tone(0, 0.2, 0.5, 0.5));
        check("the defaults are the fixed echo, to the bit", Arrays.equals(render(ec, null, 2.5, true), render(ec, Space.defaults(), 2.5, true)));
        double[] r0 = render(rv, null, 1.5, true), r1 = render(rv, Space.defaults(), 1.5, true); double worst = 0;
        for (double t = 0.2; t < 0.75; t += 0.1) worst = Math.max(worst, Math.abs(db(r0, t, t + 0.1) - db(r1, t, t + 0.1)));
        check(String.format("...and the fixed room (%.4f dB apart at most over the first half second)", worst), worst < 1e-6);
        check("both render paths, bit-identical", Arrays.equals(render(both, p, 2, true), render(both, p, 2, false)));

        double[] e = ping(with(Space.LEFT, 0.25, Space.RIGHT, 0.4, Space.REPEATS, 0.5), 1, 0, 1.2); int bad = 0;
        double[][] want = {{0.25, 0, 1}, {0.4, 1, 1}, {0.65, 0, 0.5}, {0.65, 1, 0.5}, {0.9, 0, 0.25}, {1.05, 1, 0.25}};
        for (double[] w : want) if (Math.abs(e[2 * (int) (w[0] * Sfx.SR) + (int) w[1]] - w[2]) > 1e-6 && Math.abs(e[2 * (int) (w[0] * Sfx.SR) - 2 + (int) w[1]] - w[2]) > 1e-6) bad++;
        check("echoes land where they are set, changing sides, each half as loud (" + bad + " astray)", bad == 0);
        for (double len : new double[]{0.6, 2, 5}) {
            double[] x = ping(with(Space.LENGTH, len, Space.DAMP, 0), 0, 1, len * 1.2);
            double rate = (db(x, len * 0.2, len * 0.3) - db(x, len * 0.7, len * 0.8)) / 0.5;
            check(String.format("a room of %.1f s loses %.0f dB in that time", len, rate), Math.abs(rate - 60) < 10);
        }
        double[] w = ping(with(Space.PRE, 80), 0, 1, 0.3);
        check("it waits before it answers", db(w, 0, 0.099) < -190 && db(w, 0.1, 0.2) > -90);
        double lo = db(render(List.of(tone(-24, 0.4, 0, 0.6)), with(Space.RTHIN, 300), 1.5, true), 0.5, 0.8) - db(render(List.of(tone(-24, 0.4, 0, 0.6)), Space.defaults(), 1.5, true), 0.5, 0.8);
        double hi = db(render(List.of(tone(36, 0.4, 0, 0.6)), with(Space.RTHIN, 300), 1.5, true), 0.5, 0.8) - db(render(List.of(tone(36, 0.4, 0, 0.6)), Space.defaults(), 1.5, true), 0.5, 0.8);
        check(String.format("thinned: a low note's room %.0f dB, a high one's %.1f", lo, hi), lo < -15 && Math.abs(hi) < 1);

        // ducking: a long note's own echo steps back while it plays and is all there afterwards
        double[][] g = new double[2][];
        for (int k = 0; k < 2; k++) {
            Space.State s = new Space.State(); double[] q = with(Space.LEFT, 0.3, Space.RIGHT, 0.3, Space.REPEATS, 0.3, Space.EDUCK, k), o = new double[2]; g[k] = new double[2 * Sfx.SR * 2];
            for (int i = 0; i < Sfx.SR * 2; i++) { double v = i < Sfx.SR ? 0.3 * Math.sin(i * 0.05) : 0; s.process(q, v, v, 0, 0, o); g[k][2 * i] = o[0]; g[k][2 * i + 1] = o[1]; }
        }
        double during = db(g[1], 0.6, 0.95) - db(g[0], 0.6, 0.95), after = db(g[1], 1.2, 1.29) - db(g[0], 1.2, 1.29);
        check(String.format("ducked: %.1f dB while the sound plays, %.1f just after", during, after), during < -5 && after > during + 4);

        // a time changed under a steady tone
        Space.State s = new Space.State(); double[] q = with(Space.LEFT, 0.3, Space.RIGHT, 0.3, Space.REPEATS, 0), o = new double[2]; double last = 0, step = 0, own = 0;
        for (int i = 0; i < Sfx.SR * 2; i++) {
            if (i == Sfx.SR) q[Space.LEFT] = 0.417;
            double v = 0.3 * Math.sin(i * 0.05); s.process(q, v, v, 0, 0, o);
            double d = Math.abs(o[0] - last); last = o[0];
            if (i > Sfx.SR - 9 && i < Sfx.SR + 9000) step = Math.max(step, d); else if (i > Sfx.SR * 1.5) own = Math.max(own, d);
        }
        check(String.format("a changed time doesn't click (largest step %.4f, the tone's own %.4f)", step, own), step < own * 1.2);
        double[] loud = ping(with(Space.REPEATS, 0.9, Space.LENGTH, 8, Space.DAMP, 0), 1, 1, 12); double pk = 0; for (int i = loud.length - Sfx.SR; i < loud.length; i++) pk = Math.max(pk, Math.abs(loud[i]));
        check("the longest settings still die away", pk < 0.3 && !Double.isNaN(pk));

        // the lab
        SfxLab lab = new SfxLab(); lab.setSize(1200, 918); lab.clips.clear(); for (Clip c : both) lab.clips.add(Sfx.copyClip(c)); lab.markEdit();
        lab.bpm = 120; lab.meterNum = 4; lab.meterDen = 4;
        double[] m = Space.defaults(); System.arraycopy(lab.echoPreset(2), 0, m, 0, Space.ROOM); lab.setSpace(m);
        check("a dotted eighth at 120: " + lab.spaceVal(0, lab.space[0]), Math.abs(lab.space[0] - 0.375) < 1e-9 && lab.spaceVal(0, lab.space[0]).endsWith("dotted 1/8"));
        double was = lab.quarterS(); lab.bpm = 150; lab.retimeEcho(was);
        check("it follows the tempo", Math.abs(lab.space[0] - 0.3) < 1e-9);
        lab.space[1] = 0.123; was = lab.quarterS(); lab.bpm = 100; lab.retimeEcho(was);
        check("a free time stays", lab.space[1] == 0.123 && Math.abs(lab.space[0] - 0.45) < 1e-9);
        lab.meterNum = 6; lab.meterDen = 8;
        check("in 6/8 the notes are still notes", Math.abs(lab.quarterS() - 1.2) < 1e-9);
        double[] kept = lab.space.clone(); Path f = Files.createTempFile("sp", ".sfx"); Files.writeString(f, lab.projectText());
        lab.setSpace(null); boolean off = !lab.projectText().contains("\nspace "); lab.doUndo();
        check("off leaves no line; undo brings it back", off && Arrays.equals(lab.space, kept));
        lab.clearWorkspace(); boolean c0 = lab.space == null; lab.loadProjectFile(f); double far = 0; for (int i = 0; i < kept.length; i++) far = Math.max(far, Math.abs(kept[i] - lab.space[i]));
        check("saved, cleared, opened again", c0 && far < 2e-5);
        double[] tv = new double[Sfx.TRACKS]; Arrays.fill(tv, 1); Path w1 = Files.createTempFile("e1", ".wav"), w2 = Files.createTempFile("e2", ".wav"), w3 = Files.createTempFile("e3", ".wav");
        lab.space[Space.LENGTH] = 6; Files.writeString(f, lab.projectText());
        SfxLab.renderFile(both, tv, new boolean[Sfx.TRACKS], SfxLab.Chain.of(Files.readAllLines(f)), w1, false, false, false, false, 0);
        lab.space = Space.parse(Files.readAllLines(f)); SfxLab.renderFile(both, tv, new boolean[Sfx.TRACKS], lab.chain(), w2, false, false, false, false, 0);
        SfxLab.renderFile(both, tv, new boolean[Sfx.TRACKS], SfxLab.Chain.NONE, w3, false, false, false, false, 0);
        check("an export and a headless render are the same, and wait for a long room", Arrays.equals(Files.readAllBytes(w1), Files.readAllBytes(w2)) && Files.size(w1) > 2.5 * Files.size(w3));
        // every view draws (2026-12-21: this window's list of note lengths once hid the pitch names, and the piano roll died painting)
        java.awt.image.BufferedImage im = new java.awt.image.BufferedImage(1200, 918, 1);
        String died = ""; lab.sel = null; lab.selTrack = 0;
        for (int v = 0; v < 6; v++)
            try {
                if (v == 1) lab.toggleRoll();
                if (v == 2) lab.scaleIdx = 2;
                if (v == 3) lab.setRollFold(true);
                if (v == 4) { lab.toggleRoll(); lab.stepsOn = true; }
                if (v == 5) { lab.stepsOn = false; lab.toggleKeySheet(); }
                java.awt.Graphics2D gr = im.createGraphics(); lab.paint(gr); gr.dispose();
            } catch (RuntimeException ex) { died += " view " + v + ": " + ex; }
        check("the timeline, the roll (plain, in a key, folded), the steps and the key sheet all draw" + died, died.isEmpty());
        String names = ""; for (int k = 0; k < 12; k++) names += SfxLab.midiName(k + 3) + " ";
        check("pitches are named as pitches: " + names, names.equals("C3 C#3 D3 D#3 E3 F3 F#3 G3 G#3 A3 A#3 B3 "));
        lab.toggleKeySheet(); lab.rollFold = false; lab.scaleIdx = 0; lab.toggleRoll(); lab.scaleIdx = 999;   // a roll that cannot be drawn
        boolean threw = false; try { lab.paint(im.createGraphics()); } catch (RuntimeException ex) { threw = true; }
        lab.scaleIdx = 0;
        check("a view that can't be drawn closes itself", threw && !lab.inRoll());
        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
