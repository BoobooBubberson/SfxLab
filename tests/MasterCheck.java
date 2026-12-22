import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import sfxlab.runtime.*;

/** The master stage (2026-12-21): its line, off is the old curve to the bit, the limiter's promise (nothing above the ceiling,
 *  by turning down in time and not by clipping), what is under it untouched, the glue and its deaf ear for bass, warmth, both
 *  render paths, exports that lie where the song does, switching and comparing, the lab's save, load, undo and render. Headless. */
public class MasterCheck {
    static int fails = 0;
    static void check(String what, boolean ok) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }
    static double db(double v) { return 20 * Math.log10(Math.abs(v) + 1e-12); }
    static double[] with(Object... kv) {
        double[] p = Master.defaults();
        for (int i = 0; i < kv.length; i += 2) p[(Integer) kv[i]] = ((Number) kv[i + 1]).doubleValue();
        return p;
    }
    static double[] sine(double hz, double amp, double secs) {
        double[] x = new double[(int) (secs * Sfx.SR)];
        for (int i = 0; i < x.length; i++) x[i] = amp * Math.sin(2 * Math.PI * hz * i / Sfx.SR);
        return x;
    }
    static double[] run(double[] p, double[] x) {
        Master.State s = new Master.State(); double[] o = new double[2], y = new double[x.length];
        for (int i = 0; i < x.length; i++) { s.process(p, x[i], x[i], o); y[i] = o[0]; }
        return y;
    }
    static double rms(double[] x, double a, double b) { double s = 0; int i0 = (int) (a * Sfx.SR), i1 = (int) (b * Sfx.SR); for (int i = i0; i < i1; i++) s += x[i] * x[i]; return Math.sqrt(s / (i1 - i0)); }
    static Clip tone(int track, double start, double pitch, double level) {
        Clip c = new Clip("s" + track, Sfx.TONE, track, start, 1.5, 7 + track);
        c.p[Sfx.P_PITCH] = pitch; c.p[Sfx.P_LEVEL] = level; c.p[Sfx.P_ATT] = 0.002; c.p[Sfx.P_REL] = 0.05;
        return c;
    }
    static double[] render(List<Clip> cs, double[] m, boolean blocks) {
        Engine e = new Engine(); e.master = m;
        double[] l = new double[Sfx.BLOCK], r = new double[Sfx.BLOCK], o = new double[2], out = new double[400 * Sfx.BLOCK];
        for (int i = 0; i < out.length; i += Sfx.BLOCK) {
            if (blocks) { e.renderBlock(cs, null, null, null, l, r, Sfx.BLOCK); System.arraycopy(l, 0, out, i, Sfx.BLOCK); }
            else for (int k = 0; k < Sfx.BLOCK; k++) { e.render(cs, null, null, null, o); out[i + k] = o[0]; }
        }
        return out;
    }

    public static void main(String[] a) throws Exception {
        System.setProperty("java.awt.headless", "true"); System.setProperty("sfxlab.noautosave", "true");
        // ---- the line
        double[] p = with(Master.RATIO, 2.5, Master.VOLUME, 3, Master.CEIL, -2);
        check("reads back: " + Master.line(p).trim(), Arrays.equals(p, Master.parse(List.of(Master.line(p).trim()))));
        double[] odd = Master.parse(List.of("master ratio=99 wobble=1 volume=x warmth=NaN"));
        check("out of range is clamped, nonsense skipped", odd[Master.RATIO] == 6 && odd[Master.VOLUME] == 0 && odd[Master.WARMTH] == 0);
        check("no line, no master", Master.parse(List.of("track 0 1 0", "comp 0 ratio=2")) == null);

        // ---- the limiter
        Random rng = new Random(5);
        double[] x = new double[Sfx.SR * 6];
        for (int i = 0; i < x.length; i++) { double env = Math.exp(-((i % 9000) / 1500.0)); x[i] = (rng.nextGaussian() * env + 0.6 * Math.sin(i * 0.008)) * (i > x.length / 2 ? 1.5 : 0.4); }
        double worst = 0, clip = 0, inMax = 0;
        for (double rec : new double[]{20, 120, 500}) {
            double[] q = with(Master.VOLUME, 6, Master.RECOVERY, rec); double c = Math.pow(10, -1 / 20.0), v = Math.pow(10, 6 / 20.0);
            Master.State s = new Master.State(); double[] o = new double[2];
            for (int i = 0; i < x.length; i++) {
                s.process(q, x[i], -x[i] * 0.5, o);
                worst = Math.max(worst, Math.abs(o[0]) / c); inMax = Math.max(inMax, Math.abs(x[i] * v));
                if (i >= Master.LOOK) clip = Math.max(clip, Math.abs(x[i - Master.LOOK + 1] * v * s.lim) / c);
            }
        }
        check(String.format("peaks of %+.1f dB leave under the -1 dB ceiling", db(inMax)), worst <= 1 + 1e-12);
        check(String.format("by turning down in time: the gain alone does it (%.9f of the ceiling), the clamp never works", clip), clip <= 1 + 1e-9);
        double[] q = sine(440, 0.5, 2), y = run(Master.defaults(), q);
        boolean same = true; for (int i = Master.LOOK; i < q.length; i++) same &= y[i] == q[i - Master.LOOK + 1];
        check("a mix under the ceiling passes untouched, " + (Master.LOOK - 1) + " samples late", same);
        double[] hit = sine(440, 0.3, 3); for (int i = Sfx.SR; i < Sfx.SR + 200; i++) hit[i] *= 10;
        y = run(Master.defaults(), hit);
        check(String.format("after a peak it lets go: %.2f dB down at 0.1 s, %.2f at 1 s", db(rms(y, 1.1, 1.12) / rms(hit, 1.1, 1.12)), db(rms(y, 2, 2.5) / rms(hit, 2, 2.5))),
              db(rms(y, 1.1, 1.12) / rms(hit, 1.1, 1.12)) < -2 && db(rms(y, 2, 2.5) / rms(hit, 2, 2.5)) > -0.05);

        // ---- the glue
        double[] gp = with(Master.RATIO, 2, Master.CEIL, 0);
        double g1 = db(rms(run(gp, sine(1000, 0.5012, 3)), 2, 2.9) / rms(sine(1000, 0.5012, 3), 2, 2.9)), g2 = db(rms(run(gp, sine(45, 0.5012, 3)), 2, 2.9) / rms(sine(45, 0.5012, 3), 2, 2.9));
        check(String.format("glue 2:1 from -12: a -6 dB tone comes down 3 (%.2f), a 45 Hz one hardly (%.2f)", g1, g2), Math.abs(g1 + 3) < 0.25 && g2 > -0.6);

        // ---- against the old curve
        double[] two = sine(100, 0.7, 2), hi = sine(1000, 0.35, 2); for (int i = 0; i < two.length; i++) two[i] += hi[i];
        double[] old = new double[two.length]; for (int i = 0; i < old.length; i++) old[i] = Master.old(two[i]);
        double dOld = imd(old), dNew = imd(run(Master.defaults(), two));
        check(String.format("a loud bass and a tone: their distortion %.1f dB on the old curve, %.1f with the limiter", dOld, dNew), dNew < dOld - 15);
        double[] wp = with(Master.WARMTH, 1, Master.CEIL, 0); y = run(wp, two);
        double diff = 0; for (int i = Master.LOOK; i < y.length; i++) diff = Math.max(diff, Math.abs(y[i] - old[i - Master.LOOK + 1]));
        check("warmth 1 is the old curve", diff < 1e-12);

        // ---- in the engine
        List<Clip> cs = List.of(tone(0, 0, 0, 0.9), tone(1, 0.3, 7, 0.9), tone(2, 0.5, 24, 0.7));
        check("both render paths, bit-identical", Arrays.equals(render(cs, p, true), render(cs, p, false)));
        double[] e0 = render(cs, null, true), e1 = render(cs, wp, true);
        diff = 0; for (int i = 0; i < e0.length - Master.LOOK; i++) diff = Math.max(diff, Math.abs(e0[i] - e1[i + Master.LOOK - 1]));
        check("the engine's old curve is the same one", diff < 1e-12);

        // an export lies where the song does
        double[] tv = new double[Sfx.TRACKS]; Arrays.fill(tv, 1);
        Path w0 = Files.createTempFile("m0", ".wav"), w1 = Files.createTempFile("m1", ".wav");
        SfxLab.renderFile(cs, tv, new boolean[Sfx.TRACKS], SfxLab.Chain.NONE, w0, false, false, false, false, 0);
        SfxLab.renderFile(cs, tv, new boolean[Sfx.TRACKS], new SfxLab.Chain(null, null, null, null, wp, null), w1, false, false, false, false, 0);
        byte[] b0 = Files.readAllBytes(w0), b1 = Files.readAllBytes(w1); int lsb = 0;
        for (int i = 44; i + 1 < Math.min(b0.length, b1.length); i += 2) lsb = Math.max(lsb, Math.abs((short) (b0[i] & 255 | b0[i + 1] << 8) - (short) (b1[i] & 255 | b1[i + 1] << 8)));
        check("an export is as long, and nothing in it is late", b0.length == b1.length && lsb <= 1);

        // switching while it plays, and comparing
        Engine e = new Engine(); double[] l = new double[Sfx.BLOCK], r = new double[Sfx.BLOCK]; double last = 0, jump = 0, base = 0;
        List<Clip> low = List.of(tone(0, 0, -12, 0.5)); low.get(0).dur = 5;
        double[] loudM = with(Master.VOLUME, 6);
        for (int i = 0; i < 700; i++) {
            e.master = i >= 200 && i < 400 ? loudM : null;
            e.renderBlock(low, null, null, null, l, r, Sfx.BLOCK);
            for (double v : l) { double d = Math.abs(v - last); last = v; if (i > 20) { if (i == 200 || i == 201 || i == 400 || i == 401) jump = Math.max(jump, d); else base = Math.max(base, d); } }
        }
        check(String.format("on and off without a click (largest step %.4f, the music's own %.4f)", jump, base), jump <= base * 1.1);
        double[] pw = new double[3];
        for (int ab = 0; ab < 3; ab++) {
            e = new Engine(); e.master = loudM; e.masterAB = ab;
            for (int i = 0; i < 600; i++) { e.renderBlock(low, null, null, null, l, r, Sfx.BLOCK); if (i > 200) for (double v : l) pw[ab] += v * v; }
        }
        check(String.format("comparing plays both as loud as the quieter (%.2f dB apart; the master alone is %.1f louder)", 10 * Math.log10(pw[1] / pw[2]), 10 * Math.log10(pw[0] / pw[2])),
              Math.abs(10 * Math.log10(pw[1] / pw[2])) < 0.1 && 10 * Math.log10(pw[0] / pw[2]) > 3);

        // ---- the lab
        SfxLab lab = new SfxLab(); lab.setSize(1200, 918);
        lab.clips.clear(); lab.clips.addAll(cs); lab.markEdit();
        check("a song without one says nothing about it", lab.master == null && !lab.projectText().contains("master"));
        lab.setMaster(p); Path f = Files.createTempFile("mc", ".sfx"); Files.writeString(f, lab.projectText());
        lab.doUndo(); boolean u = lab.master == null; lab.doRedo();
        check("undo and redo", u && Arrays.equals(lab.master, p));
        lab.clearWorkspace(); boolean c0 = lab.master == null; lab.loadProjectFile(f);
        check("saved, cleared, opened again", c0 && Arrays.equals(lab.master, p));
        float[] mix = lab.renderMix(cs, tv, new boolean[Sfx.TRACKS], 0);
        double[] live = render(cs, lab.master, true); diff = 0;
        for (int i = 0; i + Master.LOOK < live.length && 2 * i < mix.length; i++) diff = Math.max(diff, Math.abs(mix[2 * i] - live[i + Master.LOOK - 1]));
        check("the rendered playback is the live one, in its place", diff < 1e-6);
        lab.cache = mix; lab.cachePk = lab.renderPk; lab.cacheSeq = lab.editSeq; lab.cacheKey = lab.keyOff; lab.cacheSolo = 0;
        boolean v0 = lab.cacheValid(); lab.masterAB = 2; boolean v1 = lab.cacheValid(); lab.masterAB = 0;
        check("comparing plays live, not the render", v0 && !v1);
        e = new Engine(); e.master = with(Master.VOLUME, 12);
        for (int i = 0; i < 120; i++) { e.renderBlock(cs, null, null, null, l, r, Sfx.BLOCK); lab.meterBlock(e, false, 0, true, false, l, r); e.inPeak = 0; }
        check(String.format("the limiter's meter: %.1f dB", SfxLab.limDb(lab.mLimMax)), SfxLab.limDb(lab.mLimMax) < -6 && lab.mLim < 0.7);
        if (a.length > 0) {
            Files.createDirectories(Paths.get(a[0]));
            BufferedImage im = new BufferedImage(1200, 918, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = im.createGraphics(); lab.paint(g); g.dispose();
            javax.imageio.ImageIO.write(im, "png", Paths.get(a[0], "master.png").toFile());
        }
        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
    /** What is neither 100 Hz nor 1 kHz in the second second, dB under what is. */
    static double imd(double[] x) {
        int n = Sfx.SR; double tot = 0, tone = 0;
        for (int i = 0; i < n; i++) tot += x[n + i - 1] * x[n + i - 1];
        for (double hz : new double[]{100, 1000}) {
            double c = 0, s = 0;
            for (int i = 0; i < n; i++) { double ph = 2 * Math.PI * hz * i / n; c += x[n + i - 1] * Math.cos(ph); s += x[n + i - 1] * Math.sin(ph); }
            tone += 2 * (c * c + s * s) / n;
        }
        return 10 * Math.log10(Math.max(1e-12, tot - tone) / tone);
    }
}
