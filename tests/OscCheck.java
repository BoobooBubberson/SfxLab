import java.util.*;
import java.util.List;
import sfxlab.runtime.*;

/** The osc clip type (2026-12-19): two band-limited oscillators, pulse width, hard sync, noise and `key track`.
 *  The pulse carries no DC, a square has no even harmonics, a high saw's folded-back harmonics are far under what a
 *  naive saw leaves, sync keeps oscillator 1's pitch, the cutoff follows the note, both render paths agree to the bit
 *  (through an amp too), and the lab shows the type with its amp column. Headless, never saves. */
public class OscCheck {
    static int fails = 0;
    static void check(String what, boolean ok) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }
    static void set(Clip c, String k, double v) { int i = Sfx.idxOf(c.type, k); if (i < 0) throw new IllegalArgumentException(k); c.p[i] = v; }
    static Clip osc(double start, double dur, double pitch, Object... kv) {
        Clip c = new Clip("o", Sfx.OSC, 0, start, dur, 99 + (long) (start * 1000));
        c.p[Sfx.P_PITCH] = pitch; c.p[Sfx.P_LEVEL] = 0.1; c.p[Sfx.P_ATT] = 0.002; c.p[Sfx.P_REL] = 0.02;   // quiet: the master limiter stays linear
        for (int i = 0; i < kv.length; i += 2) set(c, (String) kv[i], ((Number) kv[i + 1]).doubleValue());
        return c;
    }
    static double[][] render(List<Clip> cs, double[][] amps, double secs, boolean blocks) {
        Engine e = new Engine();
        e.amps = amps;
        int n = (int) (secs * Sfx.SR);
        double[] L = new double[n], R = new double[n], bl = new double[Sfx.BLOCK], br = new double[Sfx.BLOCK], o = new double[2];
        for (int i = 0; i < n; i += Sfx.BLOCK) {
            int m = Math.min(Sfx.BLOCK, n - i);
            if (blocks) { e.renderBlock(cs, null, null, null, bl, br, m); System.arraycopy(bl, 0, L, i, m); System.arraycopy(br, 0, R, i, m); }
            else for (int k = 0; k < m; k++) { e.render(cs, null, null, null, o); L[i + k] = o[0]; R[i + k] = o[1]; }
        }
        return new double[][]{L, R};
    }
    static double[] one(Clip c) { return render(List.of(c), null, c.dur, true)[0]; }
    /** The level (dB) of the component at f over [a, b) seconds, Hann-windowed. */
    static double at(double[] x, double f, double a, double b) {
        int i0 = (int) (a * Sfx.SR), n = (int) ((b - a) * Sfx.SR);
        double re = 0, im = 0, w = 2 * Math.PI * f / Sfx.SR;
        for (int i = 0; i < n; i++) {
            double h = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / n), s = x[i0 + i] * h;
            re += s * Math.cos(w * i); im += s * Math.sin(w * i);
        }
        return 20 * Math.log10(Math.hypot(re, im) * 4 / n + 1e-15);
    }
    static double hz(double pitch) { return 110 * Math.pow(2, pitch / 12); }
    static boolean same(double[][] a, double[][] b) { return Arrays.equals(a[0], b[0]) && Arrays.equals(a[1], b[1]); }

    public static void main(String[] args) throws Exception {
        System.setProperty("java.awt.headless", "true");
        System.setProperty("sfxlab.noautosave", "true");

        // ---- the format: an osc clip's keys load by name
        List<Clip> rt = SfxFormat.parseProject(List.of("clip o 9 0 0.0 1.0 5 wave_1=1 wave_2=2 width=0.2 mix=0.4 sync=1 noise=0.3 key_track=0.7 interval=7 detune=12"), new boolean[1], null, null);
        Clip r0 = rt.get(0);
        check("an osc clip line loads: type, waves, width, mix, sync, noise, key track", r0.type == Sfx.OSC && r0.p[Sfx.NCOMMON + Sfx.OS_W1] == 1
              && r0.p[Sfx.NCOMMON + Sfx.OS_W2] == 2 && r0.p[Sfx.NCOMMON + Sfx.OS_WIDTH] == 0.2 && r0.p[Sfx.NCOMMON + Sfx.OS_MIX] == 0.4 && r0.p[Sfx.NCOMMON + Sfx.OS_SYNC] == 1
              && r0.p[Sfx.NCOMMON + Sfx.OS_NOISE] == 0.3 && r0.p[Sfx.NCOMMON + Sfx.OS_KTRK] == 0.7 && r0.p[Sfx.NCOMMON + Sfx.OS_ITV] == 7 && r0.p[Sfx.NCOMMON + Sfx.OS_DET] == 12);
        check("osc has nine extras: its panel is three slider columns, the amp fits as the fourth", Sfx.nParams(Sfx.OSC) == 48);

        // ---- the waves
        double f = hz(0);
        double[] saw = one(osc(0, 1, 0));
        double h1 = at(saw, f, 0.2, 0.8), h2 = at(saw, 2 * f, 0.2, 0.8), h3 = at(saw, 3 * f, 0.2, 0.8);
        check(String.format("a saw: harmonic 2 at -6 dB, harmonic 3 at -9.5 dB (%.1f, %.1f)", h2 - h1, h3 - h1), Math.abs(h2 - h1 + 6) < 0.5 && Math.abs(h3 - h1 + 9.5) < 0.5);
        double[] sq = one(osc(0, 1, 0, "wave_1", 1));
        double q1 = at(sq, f, 0.2, 0.8);
        check(String.format("a square (pulse, width 0.5): no even harmonics (2nd %.0f dB, 4th %.0f dB under the fundamental), the 3rd at -9.5 dB",
                            at(sq, 2 * f, 0.2, 0.8) - q1, at(sq, 4 * f, 0.2, 0.8) - q1),
              at(sq, 2 * f, 0.2, 0.8) - q1 < -60 && at(sq, 4 * f, 0.2, 0.8) - q1 < -60 && Math.abs(at(sq, 3 * f, 0.2, 0.8) - q1 + 9.5) < 0.5);
        double[] thin = one(osc(0, 1, 0, "wave_1", 1, "width", 0.25));
        double t1 = at(thin, f, 0.2, 0.8);
        check(String.format("a pulse of width 0.25: every 4th harmonic is missing (%.0f dB), as a string picked a quarter along", at(thin, 4 * f, 0.2, 0.8) - t1),
              at(thin, 4 * f, 0.2, 0.8) - t1 < -50 && at(thin, 2 * f, 0.2, 0.8) - t1 > -4);
        { double dt = 110.0 / Sfx.SR, m = 0; int n = 40100;   // 100 cycles, before the engine's 30 Hz high-pass could hide an offset
          for (int i = 0; i < n; i++) m += Engine.wave(1, (i * dt) % 1, dt, 0.1);
          check(String.format("a thin pulse carries no DC (mean %.5f of a swing of 2)", m / n), Math.abs(m / n) < 0.002); }

        // ---- band-limiting: a saw at C7 (2093 Hz) has its 21st harmonic at 43.95 kHz, which a naive saw folds back to 147 Hz at -26 dB
        double fc7 = hz(51), alias = Sfx.SR - 21 * fc7;
        double[] hi = one(osc(0, 1, 51));
        double a1 = at(hi, fc7, 0.2, 0.8), al = at(hi, alias, 0.2, 0.8);
        check(String.format("a saw at C7: the fold-back at %.0f Hz is %.0f dB under the note (a naive saw: -26)", alias, al - a1), al - a1 < -45);

        // ---- mix
        check("mix 0: oscillator 2's settings change nothing", Arrays.equals(one(osc(0, 0.3, 7)), one(osc(0, 0.3, 7, "wave_2", 3, "interval", 5, "detune", 20))));
        check("mix 1: oscillator 1's wave changes nothing", Arrays.equals(one(osc(0, 0.3, 7, "mix", 1)), one(osc(0, 0.3, 7, "mix", 1, "wave_1", 2))));

        // ---- sync: the note stays oscillator 1's whatever the interval; the interval moves the tone
        double fs = hz(12);
        double[] s7 = one(osc(0, 1, 12, "mix", 1, "sync", 1, "wave_2", 0, "interval", 7.3)), s16 = one(osc(0, 1, 12, "mix", 1, "sync", 1, "wave_2", 0, "interval", 16.1));
        double[] free = one(osc(0, 1, 12, "mix", 1, "wave_2", 0, "interval", 7.3));
        double off = fs * Math.pow(2, 7.3 / 12);   // oscillator 2's own pitch when it runs free: between harmonics 1 and 2 of the note
        check(String.format("synced, oscillator 2 at +7.3 st is periodic at oscillator 1's pitch (between its harmonics: %.0f dB; unsynced the same place holds %.0f dB)",
                            at(s7, off, 0.2, 0.8) - at(s7, fs, 0.2, 0.8), at(free, off, 0.2, 0.8) - at(s7, fs, 0.2, 0.8)),
              at(s7, off, 0.2, 0.8) - at(s7, fs, 0.2, 0.8) < -40 && at(free, off, 0.2, 0.8) - at(s7, fs, 0.2, 0.8) > -25);
        check("a higher interval moves the energy up the harmonics, not the pitch",
              at(s16, 5 * fs, 0.2, 0.8) - at(s16, fs, 0.2, 0.8) > at(s7, 5 * fs, 0.2, 0.8) - at(s7, fs, 0.2, 0.8) + 3 && at(s16, off, 0.2, 0.8) - at(s16, fs, 0.2, 0.8) < -40);

        // ---- key track: harmonic 6 against the fundamental, two octaves apart, cutoff at 400 Hz (as set, at A2)
        double[] lo0 = one(osc(0, 1, 0, "cutoff", 0.417)), up0 = one(osc(0, 1, 24, "cutoff", 0.417)), up1 = one(osc(0, 1, 24, "cutoff", 0.417, "key_track", 1));
        double dLo = at(lo0, 6 * hz(0), 0.2, 0.8) - at(lo0, hz(0), 0.2, 0.8), dUp0 = at(up0, 6 * hz(24), 0.2, 0.8) - at(up0, hz(24), 0.2, 0.8),
               dUp1 = at(up1, 6 * hz(24), 0.2, 0.8) - at(up1, hz(24), 0.2, 0.8);
        check(String.format("key track 0: two octaves up the same cutoff leaves the note duller (harmonic 6 at %.0f dB, was %.0f)", dUp0, dLo), dUp0 < dLo - 12);
        check(String.format("key track 1: the note is as bright as the low one (harmonic 6 at %.1f dB against %.1f)", dUp1, dLo), Math.abs(dUp1 - dLo) < 1.5);

        // ---- both render paths, alone and through an amp
        ArrayList<Clip> cs = new ArrayList<>();
        for (int i = 0; i < 6; i++) for (int k : new int[]{0, 7, 12}) {
            Clip c = osc(i * 0.2 + k * 0.0005, 0.18, -5 + k + (i % 3), "wave_2", 1, "width", 0.18, "mix", 0.45, "detune", 5, "key_track", 0.6, "cutoff", 0.55, "env>cut", 0.3, "mod_decay", 0.2);
            c.p[Sfx.P_LEVEL] = 0.8; c.seed += k; cs.add(c);
        }
        Clip sy = osc(0.1, 1.0, 19, "mix", 0.85, "sync", 1, "wave_2", 0, "interval", 9, "noise", 0.1); sy.track = 1; cs.add(sy);
        check("the block path and the sample-by-sample path agree to the bit", same(render(cs, null, 1.4, true), render(cs, null, 1.4, false)));
        double[][] amps = new double[Sfx.TRACKS][]; amps[0] = Amp.defaults(); amps[0][Amp.DOUBLE] = 0.8; amps[1] = Amp.defaults();
        double[][] ab = render(cs, amps, 1.4, true);
        check("and through amps, one double-tracked", same(ab, render(cs, amps, 1.4, false)));
        double rmsA = 0; for (double x : ab[0]) rmsA += x * x;
        check("the amp plays osc clips", rmsA > 1);

        // ---- the lab
        SfxLab lab = new SfxLab();
        lab.clearWorkspace();
        lab.setSize(1400, 931);
        lab.benchOn = false;   // the timeline: its panel is where a clip's sliders and the amp column live
        Clip g1 = osc(0, 1, 7, "wave_1", 1, "width", 0.18);
        g1.track = 2;
        synchronized (lab.lock) { lab.clips.add(g1); }
        lab.sel = g1;
        check("the lab names the waves and the width: " + lab.fmtVal(g1, Sfx.NCOMMON + Sfx.OS_W1) + ", " + lab.fmtVal(g1, Sfx.NCOMMON + Sfx.OS_WIDTH),
              lab.fmtVal(g1, Sfx.NCOMMON + Sfx.OS_W1).equals("pulse") && lab.fmtVal(g1, Sfx.NCOMMON + Sfx.OS_W2).equals("pulse") && lab.fmtVal(g1, Sfx.NCOMMON + Sfx.OS_SYNC).equals("off"));
        check("wave 2 is marked inert while mix is 0", SfxLab.inert(g1, Sfx.NCOMMON + Sfx.OS_W2) != null && SfxLab.inert(g1, Sfx.NCOMMON + Sfx.OS_WIDTH) == null);
        String txt = lab.projectText();
        check("the lab writes the clip as type 9 with its keys", txt.contains("clip o 9 2 ") && txt.contains("wave_1=1") && txt.contains("width=0.18"));
        lab.loadMusic(Arrays.asList(txt.split("\n")));
        check("and reads it back", lab.clips.size() == 1 && lab.clips.get(0).type == Sfx.OSC && lab.clips.get(0).p[Sfx.NCOMMON + Sfx.OS_WIDTH] == 0.18);
        lab.sel = lab.clips.get(0);
        check("an osc clip on a track without an amp is offered one (column " + lab.ampCol() + ")", lab.ampCol() == 3);
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(1400, 931, java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D gg = img.createGraphics(); lab.paint(gg); gg.dispose();
        javax.imageio.ImageIO.write(img, "png", new java.io.File(System.getProperty("osccheck.shot", "/tmp/osccheck_panel.png")));
        check("the panel paints an osc clip", true);

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
