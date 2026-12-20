import java.util.*;
import java.util.List;
import sfxlab.runtime.*;

/** The track compressor (Comp, 2026-12-19): the `comp` line's format; no compressor anywhere renders exactly as
 *  before; the settled gain follows the threshold and ratio; attack and release take their time; the sends and the
 *  fader; before an amp it holds a dying note up; both render paths agree to the bit; the lab saves, reloads and
 *  undoes one. Headless, never saves. */
public class CompCheck {
    static int fails = 0;
    static void check(String what, boolean ok) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }
    static void set(Clip c, String k, double v) { int i = Sfx.idxOf(c.type, k); if (i < 0) throw new IllegalArgumentException(k); c.p[i] = v; }
    /** A sine (tones, timbre 2, one oscillator) at a level: its peak out of the clip is 0.6 * level. */
    static Clip sine(int track, double start, double dur, double level) {
        Clip c = new Clip("s", Sfx.TONE, track, start, dur, 7 + (long) (start * 1000));
        c.p[Sfx.P_PITCH] = 24; c.p[Sfx.P_LEVEL] = level; c.p[Sfx.P_ATT] = 0.001; c.p[Sfx.P_REL] = 0.001;
        set(c, "interval", 0); set(c, "timbre", 2);
        return c;
    }
    static double[][] render(List<Clip> cs, double[][] amps, double[][] comps, double[] tvol, double secs, boolean blocks) {
        Engine e = new Engine();
        e.amps = amps; e.comps = comps;
        int n = (int) (secs * Sfx.SR);
        double[] L = new double[n], R = new double[n], bl = new double[Sfx.BLOCK], br = new double[Sfx.BLOCK], o = new double[2];
        for (int i = 0; i < n; i += Sfx.BLOCK) {
            int m = Math.min(Sfx.BLOCK, n - i);
            if (blocks) { e.renderBlock(cs, null, null, tvol, bl, br, m); System.arraycopy(bl, 0, L, i, m); System.arraycopy(br, 0, R, i, m); }
            else for (int k = 0; k < m; k++) { e.render(cs, null, null, tvol, o); L[i + k] = o[0]; R[i + k] = o[1]; }
        }
        return new double[][]{L, R};
    }
    static double rms(double[] x, double a, double b) {
        int i0 = (int) (a * Sfx.SR), i1 = Math.min(x.length, (int) (b * Sfx.SR));
        double s = 0; for (int i = i0; i < i1; i++) s += x[i] * x[i];
        return Math.sqrt(s / Math.max(1, i1 - i0)) + 1e-12;
    }
    static double db(double v) { return 20 * Math.log10(v + 1e-12); }
    static boolean same(double[][] a, double[][] b) { return Arrays.equals(a[0], b[0]) && Arrays.equals(a[1], b[1]); }
    static double[][] on(int tr, double... p) { double[][] k = new double[Sfx.TRACKS][]; k[tr] = p; return k; }

    public static void main(String[] args) throws Exception {
        System.setProperty("java.awt.headless", "true");
        System.setProperty("sfxlab.noautosave", "true");

        // ---- the format
        double[] p = {-30, 6, 2.5, 300, 9};
        String line = Comp.line(3, p);
        double[][] back = Comp.parse(List.of(line.trim()));
        check("a comp line round-trips: " + line.trim(), back[3] != null && Arrays.equals(back[3], p) && back[2] == null);
        double[][] odd = Comp.parse(List.of("comp 1 ratio=99 wobble=3", "comp 99 ratio=2", "comp x"));
        check("out-of-range values clamp, unknown keys and bad tracks are skipped, missing keys take the defaults",
              odd[1] != null && odd[1][Comp.RATIO] == 20 && odd[1][Comp.THRESH] == -24 && Arrays.stream(odd).filter(Objects::nonNull).count() == 1);
        check("the runtime's project parser ignores comp lines (old builds load new files)",
              SfxFormat.parseProject(List.of("clip a 1 0 0.0 1.0 5 level=0.5", line.trim()), new boolean[1], null, null).size() == 1);

        // ---- off is off
        List<Clip> two = List.of(sine(0, 0, 1, 0.5), sine(1, 0.2, 0.5, 0.3));
        check("no compressor: an all-null table renders bit-identically to none", same(render(two, null, null, null, 1.2, true), render(two, null, new double[Sfx.TRACKS][], null, 1.2, true)));

        // ---- the curve: a steady sine 12 dB over the threshold at ratio 4 comes down 9 dB (no makeup)
        double lvl = 0.25;   // peak 0.15 = -16.5 dBFS (quiet: the master limiter stays out of it)
        double pkDb = db(0.6 * lvl);
        List<Clip> one = List.of(sine(0, 0, 2, lvl));
        double[] dry = render(one, null, null, null, 2, true)[0];
        double[] c4 = render(one, null, on(0, pkDb - 12, 4, 1, 50, 0), null, 2, true)[0];
        double red = db(rms(c4, 1.5, 1.9) / rms(dry, 1.5, 1.9));
        check(String.format("12 dB over the threshold at 4:1: %.1f dB down once settled (9 expected)", red), Math.abs(red + 9) < 0.7);
        double under = db(rms(render(one, null, on(0, pkDb + 12, 4, 1, 50, 0), null, 2, true)[0], 1.5, 1.9) / rms(dry, 1.5, 1.9));
        check(String.format("12 dB under the threshold: untouched (%.2f dB)", under), Math.abs(under) < 0.05);
        double mk = db(rms(render(one, null, on(0, pkDb + 12, 4, 1, 50, 6), null, 2, true)[0], 1.5, 1.9) / rms(dry, 1.5, 1.9));
        check(String.format("makeup 6: 6 dB up (%.2f)", mk), Math.abs(mk - 6) < 0.3);
        check("the settled curve: 0 under the knee, the ratio's slope over it", Comp.curve(new double[]{-24, 4, 10, 150, 0}, -40) == 0
              && Math.abs(Comp.curve(new double[]{-24, 4, 10, 150, 0}, -4) + 15) < 1e-9 && Comp.curve(new double[]{-24, 4, 10, 150, 0}, -24) < 0);

        // ---- attack and release
        double[] slow = render(one, null, on(0, pkDb - 8, 4, 50, 400, 0), null, 2, true)[0];   // 6 dB to come down: all of it the attack's
        double early = db(rms(slow, 0.004, 0.012) / rms(dry, 0.004, 0.012)), late = db(rms(slow, 1.5, 1.9) / rms(dry, 1.5, 1.9));
        check(String.format("attack 50 ms: 10 ms in it has barely clamped (%.1f dB), later it has (%.1f)", early, late), early > -2 && late < -5);
        // a note after a rest meets the compressor let go: it may stand out by Comp.OVER, not by all the reduction it is owed
        double[] deep = {pkDb - 30, 8, 50, 200, 0};   // 30 dB over at 8:1: 26 dB down once settled
        List<Clip> rest = List.of(sine(0, 0, 1, lvl), sine(0, 3, 1, lvl));
        double[] rd = render(rest, null, null, null, 4.2, true)[0], rc = render(rest, null, on(0, deep), null, 4.2, true)[0];
        double first = db(rms(rc, 0.004, 0.012) / rms(rd, 0.004, 0.012)), again = db(rms(rc, 3.004, 3.012) / rms(rd, 3.004, 3.012)),
               settled = db(rms(rc, 3.5, 3.9) / rms(rd, 3.5, 3.9));
        check(String.format("no pop after a rest: the first 10 ms of a note 26 dB over its settled level come out %.1f dB down at the start, %.1f after 2 s of silence (settled %.1f): within %.0f dB of it",
              first, again, settled, Comp.OVER), first < settled + Comp.OVER + 0.5 && again < settled + Comp.OVER + 0.5 && first > settled + 2 && Math.abs(settled + 26.25) < 1);
        List<Clip> step = List.of(sine(0, 0, 1, lvl), sine(0, 1.0, 1.5, lvl * 0.1));   // loud, then 20 dB quieter (under the threshold)
        double[] sd = render(step, null, null, null, 2.5, true)[0], sc = render(step, null, on(0, pkDb - 12, 4, 1, 400, 0), null, 2.5, true)[0];
        double r1 = db(rms(sc, 1.02, 1.06) / rms(sd, 1.02, 1.06)), r2 = db(rms(sc, 2.2, 2.4) / rms(sd, 2.2, 2.4));
        check(String.format("release 400 ms: just after the loud note the quiet one is still held down (%.1f dB), a second later let go (%.1f)", r1, r2), r1 < -6 && r2 > -1.5);

        // ---- the fader comes after, and the sends follow the track
        double[] tv = new double[Sfx.TRACKS]; Arrays.fill(tv, 1); tv[0] = 0.5;
        double fd = db(rms(render(one, null, on(0, pkDb - 12, 4, 1, 50, 0), tv, 2, true)[0], 1.5, 1.9) / rms(c4, 1.5, 1.9));
        check(String.format("a fader at half takes 6 dB off after the compressor, not out of what it sees (%.2f dB)", fd), Math.abs(fd + 6.02) < 0.1);
        Clip wet = sine(0, 0, 0.5, lvl); wet.p[Sfx.P_ECHO] = 0.8;
        double[] e0 = render(List.of(wet), null, null, null, 1.5, true)[0], e1 = render(List.of(wet), null, on(0, pkDb - 12, 4, 1, 50, 0), null, 1.5, true)[0];
        double ed = db(rms(e1, 0.85, 1.2) / rms(e0, 0.85, 1.2));
        check(String.format("the echo of a compressed note is compressed with it (%.1f dB)", ed), ed < -6);

        // ---- before an amp: a dying pluck is held up
        Clip pl = new Clip("g", Sfx.PLUCK, 0, 0, 3, 99);
        pl.p[Sfx.P_PITCH] = 7; pl.p[Sfx.P_LEVEL] = 0.25; set(pl, "sustain", 0.9); set(pl, "damp", 0.4);
        double[][] amp = new double[Sfx.TRACKS][]; amp[0] = Amp.defaults(); amp[0][Amp.GAIN] = 0.15; amp[0][Amp.GATE] = 0;
        double[] a0 = render(List.of(pl), amp, null, null, 3, true)[0], a1 = render(List.of(pl), amp, on(0, -45, 8, 5, 250, 14), null, 3, true)[0];
        double f0 = db(rms(a0, 1.0, 1.3) / rms(a0, 0.05, 0.25)), f1 = db(rms(a1, 1.0, 1.3) / rms(a1, 0.05, 0.25));
        check(String.format("a pluck into a low-gain amp falls %.0f dB in a second; with the sustain preset before the amp, %.0f", f0, f1), f1 > f0 + 6);

        // ---- both paths
        ArrayList<Clip> many = new ArrayList<>();
        for (int i = 0; i < 10; i++) { many.add(sine(0, i * 0.2, 0.18, 0.2 + 0.05 * (i % 3))); many.add(sine(1, i * 0.2 + 0.05, 0.3, 0.3)); many.add(sine(2, i * 0.2, 0.1, 0.4)); }
        Clip g2 = new Clip("g", Sfx.PLUCK, 3, 0.1, 1.5, 5); g2.p[Sfx.P_PITCH] = -5; many.add(g2);
        double[][] ks = new double[Sfx.TRACKS][]; ks[0] = Comp.defaults(); ks[1] = new double[]{-40, 10, 1, 60, 12}; ks[3] = Comp.defaults();
        double[][] am = new double[Sfx.TRACKS][]; am[3] = Amp.defaults(); am[3][Amp.DOUBLE] = 0.8;
        check("the block path and the sample-by-sample path agree to the bit (compressors alone, and one before a doubled amp)",
              same(render(many, am, ks, tv, 2.4, true), render(many, am, ks, tv, 2.4, false)));

        // ---- the lab
        SfxLab lab = new SfxLab();
        lab.clearWorkspace();
        double[][] tc = new double[Sfx.TRACKS][]; tc[4] = Comp.defaults(); tc[4][Comp.RATIO] = 8;
        lab.trackComp = tc;
        String txt = lab.projectText();
        check("the lab writes the comp line", txt.contains("\ncomp 4 thresh=-24 ratio=8 "));
        lab.trackComp = new double[Sfx.TRACKS][];
        lab.loadMusic(Arrays.asList(txt.split("\n")));
        check("and reads it back", lab.trackComp[4] != null && lab.trackComp[4][Comp.RATIO] == 8 && lab.trackComp[3] == null);
        lab.benchOn = false;
        lab.pushUndo("");
        lab.trackComp[4][Comp.RATIO] = 2;
        lab.doUndo();
        check("undo brings the compressor's settings back", lab.trackComp[4] != null && lab.trackComp[4][Comp.RATIO] == 8);
        lab.clearWorkspace();
        check("a cleared workspace has no compressors", Arrays.stream(lab.trackComp).allMatch(Objects::isNull));

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
