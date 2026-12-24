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
    static double[] osc1(Object[] kv, String k, double v) { Clip c = osc(0, 1, 0, kv); set(c, k, v); return one(c); }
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
    static double rmsOf(double[] x, double a, double b) {
        int i0 = (int) (a * Sfx.SR), i1 = (int) (b * Sfx.SR);
        double q = 0; for (int i = i0; i < i1; i++) q += x[i] * x[i];
        return Math.sqrt(q / (i1 - i0)) + 1e-12;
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
        check("osc has at most 52 sliders: the amp column fits under the last of the fourth column", SfxLab.sliderCount(r0) > 48 && SfxLab.sliderCount(r0) <= 52);

        // ---- post drive (2026-12-21): distortion after the filter
        {
            Object[] dull = {"cutoff", 0.35, "resonance", 0.3, "level", 0.1};   // a saw at 110 Hz under a 276 Hz low-pass
            double[] off = one(osc(0, 1, 0, dull)), pre = osc1(dull, "drive", 0.35), post = osc1(dull, "post_drive", 0.6);
            double fh = 15 * hz(0), a0 = at(off, hz(0), .2, .8), a1 = at(pre, hz(0), .2, .8), a2 = at(post, hz(0), .2, .8);
            double t0 = at(off, fh, .2, .8) - a0, tp = at(pre, fh, .2, .8) - a1, tq = at(post, fh, .2, .8) - a2;
            check(String.format("post drive: harmonic 15 under a shut filter at %.0f dB clean, %.0f with drive, %.0f with post drive (the filter does not take it away)", t0, tp, tq), tq > t0 + 15 && tq > tp + 10);
            StringBuilder sb = new StringBuilder(); boolean ok = true; double base = rmsOf(off, .2, .8);
            for (double d : new double[]{0.001, 0.1, 0.25, 0.5, 0.75, 1}) { double g = 20 * Math.log10(rmsOf(osc1(dull, "post_drive", d), .2, .8) / base); sb.append(String.format(" %.1f", g)); ok &= Math.abs(g) < 5; if (d == 0.001) ok &= Math.abs(g) < 0.1; }
            check("post drive: loudness against clean at 0.001 0.1 0.25 0.5 0.75 1:" + sb + " dB", ok);
            double[] loud = osc1(dull, "post_drive", 0.6), soft = one(osc(0, 1, 0, "cutoff", 0.35, "resonance", 0.3, "level", 0.01, "post_drive", 0.6));
            double hl = at(loud, fh, .2, .8) - at(loud, hz(0), .2, .8), hs = at(soft, fh, .2, .8) - at(soft, hz(0), .2, .8);
            check(String.format("post drive: a quiet note has the same tone as a loud one (%.1f, %.1f dB)", hl, hs), Math.abs(hl - hs) < 1);
            double[] trim = one(osc(0, 1, 0, "cutoff", 0.35, "resonance", 0.3, "post_drive", 0.6, "filter_2", 1, "cutoff_2", 0.45));
            check(String.format("filter 2 comes after it and trims its top (harmonic 15 %.0f dB)", at(trim, fh, .2, .8) - at(trim, hz(0), .2, .8)), at(trim, fh, .2, .8) - at(trim, hz(0), .2, .8) < tq - 10);
            boolean paths = true, live = true, finite = true;
            for (int ty : new int[]{Sfx.CLOUD, Sfx.TONE, Sfx.NOISE, Sfx.SPARKLE, Sfx.PLUCK, Sfx.ARC, Sfx.OSC}) {
                Clip c = new Clip("x", ty, 0, 0, 0.5, 77), z = new Clip("x", ty, 0, 0, 0.5, 77);
                c.p[Sfx.P_CUT] = z.p[Sfx.P_CUT] = 0.5; set(c, "post_drive", 0.7);
                double[][] x = render(List.of(c), null, 0.5, true);
                paths &= same(x, render(List.of(c), null, 0.5, false)); live &= !same(x, render(List.of(z), null, 0.5, true));
                for (double s : x[0]) finite &= Math.abs(s) < 1;
            }
            check("post drive: works on every synth type, both render paths agree to the bit", paths && live && finite);
            Clip sw = SfxFormat.parseProject(List.of("clip o 9 0 0.0 1.0 5 cutoff=0.4 level=0.1 wave_1=3 crv=post_drive/1/0/-/0:0;0.3:0;0.6:1;1:0"), new boolean[1], null, null).get(0);
            double[] s = one(sw); double jump = 0, plainJ = 0;
            for (int i = 100; i < s.length - 100; i++) { double j = Math.abs(s[i] - s[i - 1]); if (i < 0.29 * Sfx.SR) plainJ = Math.max(plainJ, j); if (i > 0.29 * Sfx.SR && i < 0.36 * Sfx.SR) jump = Math.max(jump, j); }
            check(String.format("a curve can bring it in mid-note without a click (largest step %.4f, %.4f before)", jump, plainJ), jump < plainJ * 1.4);
        }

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

        // ---- phase (2026-12-23): oscillator 2 shifted against oscillator 1
        {
            Object[] eight = {"wave_1", 1, "wave_2", 3, "mix", 0.5};   // a square and a sine at one pitch
            double[] p0 = one(osc(0, 1, 0, eight)), p180 = osc1(eight, "phase", 180);
            double d0 = at(p0, f, .2, .8), d180 = at(p180, f, .2, .8), th0 = at(p0, 3 * f, .2, .8), th180 = at(p180, 3 * f, .2, .8);
            check(String.format("phase: a sine under a square is %.1f dB more fundamental at 180 than at 0 (4/pi + 1 over 4/pi - 1: 18.4), the 3rd harmonic unmoved (%.2f dB)", d180 - d0, th180 - th0),
                  Math.abs(d180 - d0 - 18.4) < 0.3 && Math.abs(th180 - th0) < 0.05);
            check("phase 360 is phase 0", Arrays.equals(p0, osc1(eight, "phase", 360)));
            double[] ss = one(osc(0, 1, 0, "wave_1", 0, "wave_2", 0, "mix", 0.5, "phase", 180));
            check(String.format("two saws half a cycle apart: no fundamental (%.0f dB under the 2nd harmonic)", at(ss, f, .2, .8) - at(ss, 2 * f, .2, .8)), at(ss, f, .2, .8) - at(ss, 2 * f, .2, .8) < -60);
            check("phase: nothing at mix 0", Arrays.equals(one(osc(0, 0.3, 7)), one(osc(0, 0.3, 7, "phase", 130))));
            Clip sy = osc(0, 1, 7, "wave_2", 1, "width", 0.3, "mix", 0.7, "sync", 1, "interval", 14, "phase", 77), un = osc(0.2, 1, 3, "unison", 3, "mix", 0.4, "phase", 200);
            check("phase: both render paths agree to the bit (sync, unison)", same(render(List.of(sy, un), null, 1.3, true), render(List.of(sy, un), null, 1.3, false)));
            // hard sync restarting at a phase is as clean as restarting at 0: what lies between the harmonics of a high note
            StringBuilder sb = new StringBuilder(); boolean clean = true;
            for (int w = 0; w < 4; w++) {
                double worst0 = 0, worst = -300;
                for (double deg : new double[]{0, 1, 45, 90, 180, 251, 270, 359}) {
                    double[] x = one(osc(0, 1, 40, "wave_2", w, "width", 0.3, "mix", 1, "sync", 1, "interval", 8.3, "phase", deg));
                    double fn = hz(40), on = -300, off = -300;
                    for (int h = 1; h <= 8; h++) { on = Math.max(on, at(x, h * fn, .2, .8)); for (double q : new double[]{.21, .37, .5, .68, .83}) off = Math.max(off, at(x, (h - 1 + q) * fn, .2, .8)); }
                    if (deg == 0) worst0 = off - on; else worst = Math.max(worst, off - on);
                }
                sb.append(String.format(" %s %.0f / %.0f", Sfx.WAVE_NAMES[w], worst0, worst)); clean &= worst < Math.max(worst0 + 8, -45);
            }
            check("sync to a phase: the loudest between the harmonics, at 0 / the worst other phase:" + sb + " dB", clean);
            Clip sw = SfxFormat.parseProject(List.of("clip o 9 0 0.0 1.0 5 level=0.1 wave_1=3 wave_2=3 mix=0.5 crv=phase/360/0.25/l/0:0;1:1"), new boolean[1], null, null).get(0);
            double[] x = one(sw); double jump = 0; for (int i = 3000; i < x.length - 3000; i++) jump = Math.max(jump, Math.abs(x[i] - x[i - 1]));
            double[] still = one(osc(0, 1, 0, "wave_1", 3)); double plain = 0; for (int i = 3000; i < still.length - 3000; i++) plain = Math.max(plain, Math.abs(still[i] - still[i - 1]));
            check(String.format("a looping curve on phase goes round and round without a click (largest step %.5f, a sine's %.5f)", jump, plain), sw.curves != null && jump < plain * 1.1);
        }

        // ---- unison
        check("unison 1: spread changes nothing", Arrays.equals(one(osc(0, 0.3, 7)), one(osc(0, 0.3, 7, "spread", 40))));
        {
            Clip u1 = osc(0, 2, 12), u7 = osc(0, 2, 12, "unison", 7, "spread", 20);
            double[][] r1 = render(List.of(u1), null, 2, true), r7 = render(List.of(u7), null, 2, true);
            double l1 = rmsOf(r1[0], 0.2, 1.8), l7 = Math.sqrt((Math.pow(rmsOf(r7[0], 0.2, 1.8), 2) + Math.pow(rmsOf(r7[1], 0.2, 1.8), 2)) / 2);
            double diff = 0; for (int i = 0; i < r7[0].length; i++) diff += Math.abs(r7[0][i] - r7[1][i]);
            check(String.format("seven copies over +-20 cents are about as loud as one (%.1f dB) and stereo, where one copy is centred", 20 * Math.log10(l7 / l1)),
                  Math.abs(20 * Math.log10(l7 / l1)) < 2.5 && diff > 1 && Arrays.equals(r1[0], r1[1]));
            double fu = hz(12);
            check("their pitches reach 20 cents either side of the note", at(r7[0], fu * Math.pow(2, -20 / 1200.0), 0.2, 1.8) > at(r1[0], fu * Math.pow(2, -20 / 1200.0), 0.2, 1.8) + 10
                  && at(r7[1], fu * Math.pow(2, 20 / 1200.0), 0.2, 1.8) > at(r1[0], fu * Math.pow(2, 20 / 1200.0), 0.2, 1.8) + 10);
            check("unison: both render paths agree to the bit", same(render(List.of(u7, osc(0.1, 1, 19, "unison", 3)), null, 2, true), render(List.of(u7, osc(0.1, 1, 19, "unison", 3)), null, 2, false)));
        }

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

        // ---- legato: a note carries on from the one before it
        {
            // 140 BPM sixteenths, written with a file's four decimals: 0.1071 s apart, so ends and starts never quite meet
            ArrayList<Clip> pk = new ArrayList<>(), lg = new ArrayList<>(), sl = new ArrayList<>();
            double[] ps = {12, 15, 17, 19};
            for (int i = 0; i < 4; i++) for (ArrayList<Clip> L : List.of(pk, lg, sl)) {
                Clip c = osc(0.1 + Math.round(i * 0.42857 * 1e4) / 1e4, 0.4286, ps[i], "wave_2", 1, "width", 0.2, "mix", 0.4, "detune", 4);
                c.p[Sfx.P_ATT] = 0.03; c.p[Sfx.P_REL] = 0.05;
                if (i > 0 && L != pk) set(c, "legato", L == lg ? 0.15 : 0.8);
                L.add(c);
            }
            double[] a = render(pk, null, 2, true)[0], g = render(lg, null, 2, true)[0], sd = render(sl, null, 2, true)[0];
            double tj1 = lg.get(1).start;
            double dipP = 20 * Math.log10(rmsOf(a, tj1 - 0.004, tj1 + 0.004) / rmsOf(a, tj1 - 0.1, tj1 - 0.06)), dipL = 20 * Math.log10(rmsOf(g, tj1 - 0.004, tj1 + 0.004) / rmsOf(g, tj1 - 0.1, tj1 - 0.06));
            check(String.format("picked notes dip at the join (%.0f dB: release, then attack); legato notes do not (%.1f dB)", dipP, dipL), dipP < -12 && Math.abs(dipL) < 2.5);
            double mj = 0, ref = 0;
            for (int i = (int) (0.2 * Sfx.SR); i < (int) (1.6 * Sfx.SR); i++) {
                double d = Math.abs(g[i] - g[i - 1]);
                boolean join = false;
                for (int k = 1; k < 4; k++) if (Math.abs(i - lg.get(k).start * Sfx.SR) < 400) join = true;
                if (join) mj = Math.max(mj, d); else ref = Math.max(ref, d);
            }
            check(String.format("no click at a handover: the largest step there is %.2f of the largest anywhere else", mj / ref), mj < 1.6 * ref);
            int holes = 0;
            for (int k = 1; k < 4; k++) for (int i = (int) (lg.get(k).start * Sfx.SR) - 300; i < (int) (lg.get(k).start * Sfx.SR) + 300; i++) if (g[i] == 0 && g[i + 1] == 0) holes++;
            check("and no hole where the file's rounding left a gap between the notes", holes == 0);
            double t2 = sl.get(1).start, fOld = hz(12), fNew = hz(15);
            check("a slide (legato 0.8) is still near the old pitch 20 ms in, and on the new one by the note's end",
                  at(sd, fOld * 1.02, t2 + 0.005, t2 + 0.035) > at(sd, fNew, t2 + 0.005, t2 + 0.035) + 6 && at(sd, fNew, t2 + 0.25, t2 + 0.4) > at(sd, fOld, t2 + 0.25, t2 + 0.4) + 20);
            check("a hammer-on (legato 0.15) is on the new pitch at once", at(g, fNew, tj1 + 0.01, tj1 + 0.06) > at(g, fOld, tj1 + 0.01, tj1 + 0.06) + 15);
            check("legato: the block path and the sample-by-sample path agree to the bit", same(render(lg, null, 2, true), render(lg, null, 2, false)) && same(render(sl, null, 2, true), render(sl, null, 2, false)));
            ArrayList<Clip> both = new ArrayList<>(lg);
            for (int i = 0; i < 12; i++) { Clip c = osc(i * 0.15, 0.14, -5 + (i % 4), "wave_2", 1); c.track = 1; both.add(c); }
            double[][] la = new double[Sfx.TRACKS][]; la[0] = Amp.defaults(); la[0][Amp.DOUBLE] = 0.8; la[1] = Amp.defaults();
            check("and through amps, double-tracked, beside another track", same(render(both, la, 2, true), render(both, la, 2, false)));
            // a layered sound: every layer slides from its own note before, so the layers together are the sum of each alone
            ArrayList<Clip> la1 = new ArrayList<>(), la2 = new ArrayList<>(), lab2 = new ArrayList<>();
            for (int i = 0; i < 3; i++) for (int k = 0; k < 2; k++) {
                Clip c = osc(0.1 + i * 0.4, 0.4, ps[i] + 12 * k, "wave_2", 1, "mix", 0.3 * k, "legato", i > 0 ? 0.8 : 0);
                c.name = k == 0 ? "lead" : "lead_wah"; c.p[Sfx.P_ATT] = 0.03; c.seed = 100 + 10 * i + k;
                (k == 0 ? la1 : la2).add(c); lab2.add(c);
            }
            double[] w1 = render(la1, null, 1.6, true)[0], w2 = render(la2, null, 1.6, true)[0], wb = render(lab2, null, 1.6, true)[0];
            check("a layered slide: each layer glides from its own note before, not only one of them",
                  at(w2, hz(24), 0.505, 0.535) > at(w2, hz(27), 0.505, 0.535) + 6 && at(wb, hz(24) * 1.02, 0.505, 0.535) > at(wb, hz(27), 0.505, 0.535) + 6);
            check(String.format("and does not dip at the join (%.1f dB)", 20 * Math.log10(rmsOf(wb, 0.496, 0.504) / rmsOf(wb, 0.4, 0.44))), Math.abs(20 * Math.log10(rmsOf(wb, 0.496, 0.504) / rmsOf(wb, 0.4, 0.44))) < 2.5);
            check("layered legato: both render paths agree to the bit", same(render(lab2, null, 1.6, true), render(lab2, null, 1.6, false)));
            ArrayList<Clip> far = new ArrayList<>(List.of(osc(0.1, 0.3, 12), osc(0.6, 0.3, 15, "legato", 0.15)));
            far.get(1).p[Sfx.P_ATT] = 0.03;
            double[] fr = render(far, null, 1.2, true)[0];
            check("a legato note 200 ms after the last one ended is a new attack", rmsOf(fr, 0.6, 0.605) < 0.5 * rmsOf(fr, 0.7, 0.75));
        }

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
        // B: legato on the selected notes; a layered guitar's pick leaves a legato note and comes back with the picking
        java.nio.file.Path tmp = java.nio.file.Files.createTempFile("osc", ".sfx");
        java.nio.file.Files.write(tmp, List.of("# SfxLab project v2: clip name type track start dur seed key=value...", "layers gt gt_pick", "inst gt 9 wave_1=1", "inst gt_pick 2 len=0.012 release=0.011",
                              "clip gt 9 1 0.0 0.5 5 pitch=7", "clip gt_pick 2 1 0.0 0.012 6", "clip gt 9 1 0.5 0.5 7 pitch=9", "clip gt_pick 2 1 0.5 0.012 8"));
        lab.loadProjectFile(tmp); lab.benchOn = false;
        java.nio.file.Files.deleteIfExists(tmp);
        Clip n2 = lab.clips.stream().filter(c -> c.type == Sfx.OSC && c.start == 0.5).findFirst().get();
        lab.multi.clear(); lab.sel = n2; lab.multi.addAll(lab.hitOf(n2));
        lab.toggleLegato(false);
        check("B: the note is legato (" + n2.p[Sfx.NCOMMON + Sfx.OS_LEG] + ") and its pick is gone; the other note keeps its pick",
              n2.p[Sfx.NCOMMON + Sfx.OS_LEG] == 0.15 && lab.clips.size() == 3 && lab.hitOf(n2).size() == 1);
        lab.toggleLegato(true);
        check("shift+B: a slide (" + n2.p[Sfx.NCOMMON + Sfx.OS_LEG] + ")", n2.p[Sfx.NCOMMON + Sfx.OS_LEG] == 0.7 && lab.clips.size() == 3);
        lab.toggleLegato(true);
        check("again: picked, and the pick layer is back at the note's start, its own length",
              n2.p[Sfx.NCOMMON + Sfx.OS_LEG] == 0 && lab.clips.size() == 4 && lab.hitOf(n2).size() == 2 && lab.hitOf(n2).get(1).dur == 0.012 && lab.hitOf(n2).get(1).start == 0.5);
        lab.doUndo();
        check("undo: the slide again, no pick", lab.clips.size() == 3 && lab.clips.stream().anyMatch(c -> c.type == Sfx.OSC && c.p[Sfx.NCOMMON + Sfx.OS_LEG] == 0.7));
        lab.clearWorkspace(); lab.benchOn = false;
        Clip g2 = osc(0, 1, 7); g2.track = 2;
        synchronized (lab.lock) { lab.clips.add(g2); }
        lab.trackAmp[2] = Amp.defaults(); lab.sel = g2;
        check("the amp sits under the fourth column's sliders (column " + lab.ampCol() + ", row " + lab.ampRow + ")", lab.ampCol() == 3 && lab.ampRow == SfxLab.sliderCount(g2) - 48);
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(1400, 931, java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D gg = img.createGraphics(); lab.paint(gg); gg.dispose();
        javax.imageio.ImageIO.write(img, "png", new java.io.File(System.getProperty("osccheck.shot", "/tmp/osccheck_panel.png")));
        check("the panel paints an osc clip", true);

        // the shapes panel draws the oscillators of an osc clip (and nothing new for another type)
        String shot = System.getProperty("osccheck.shot", "/tmp/osccheck_panel.png");
        SfxLab.ShapePanel sp = new SfxLab.ShapePanel(lab);
        sp.setSize(SfxLab.ShapePanel.W, 918);
        int k = 0;
        for (Object[] kv : new Object[][]{{"wave_1", 0, "wave_2", 1, "width", 0.18, "mix", 0.45}, {"wave_1", 0, "wave_2", 0, "mix", 1, "sync", 1, "interval", 14}, {"wave_1", 1, "width", 0.5, "unison", 3}}) {
            Clip oc = osc(0, 1, 7, kv); oc.track = 3;
            synchronized (lab.lock) { lab.clips.add(oc); }
            lab.sel = oc;
            java.awt.image.BufferedImage si = new java.awt.image.BufferedImage(SfxLab.ShapePanel.W, 918, java.awt.image.BufferedImage.TYPE_INT_RGB);
            java.awt.Graphics2D sg = si.createGraphics(); sp.paintComponent(sg); sg.dispose();
            javax.imageio.ImageIO.write(si, "png", new java.io.File(shot.replace(".png", "_shapes" + (++k) + ".png")));
            int lit = 0;
            for (int y = 44; y < 130; y++) for (int x = 14; x < 200; x++) { int rgb = si.getRGB(x, y); if ((rgb & 0xff) > 200 && ((rgb >> 8) & 0xff) > 180) lit++; }
            check("the shapes panel draws the wave of an osc clip (" + lit + " bright pixels in its box)", lit > 150);
        }

        // phase has no slider: it is dragged in the oscillator picture
        {
            Clip oc = osc(0, 1, 0, "wave_1", 1, "wave_2", 3, "mix", 0.5); oc.track = 4; oc.p[Sfx.NCOMMON + Sfx.OS_PHASE] = 0;
            int pi = SfxLab.sliderless(oc);
            synchronized (lab.lock) { lab.clips.add(oc); }
            lab.sel = oc; lab.multi.clear();
            java.util.function.Consumer<String> shoot = nm -> {
                java.awt.image.BufferedImage si = new java.awt.image.BufferedImage(SfxLab.ShapePanel.W, 918, java.awt.image.BufferedImage.TYPE_INT_RGB);
                java.awt.Graphics2D sg = si.createGraphics(); sp.paintComponent(sg); sg.dispose();
                try { javax.imageio.ImageIO.write(si, "png", new java.io.File(shot.replace(".png", nm + ".png"))); } catch (java.io.IOException ex) { throw new RuntimeException(ex); }
            };
            shoot.accept("_phase0");
            check("phase is the osc's one param without a slider, and the ones after it close the gap", Sfx.key(Sfx.OSC, pi).equals("phase") && lab.paramRect(oc, pi).isEmpty()
                  && lab.paramRect(oc, pi - 1).equals(lab.sliderRect(pi - 1)) && lab.paramRect(oc, pi + 1).equals(lab.sliderRect(pi)));
            int y = sp.oscR.y + 40, x0 = sp.oscR.x + 100, half = sp.oscR.width / 4;   // two cycles across: a quarter of the width is half a cycle
            java.util.function.BiFunction<Integer, Integer, java.awt.event.MouseEvent> ev = (id, x) -> new java.awt.event.MouseEvent(sp, id, 0, 0, x, y, 1, false, java.awt.event.MouseEvent.BUTTON1);
            sp.press(ev.apply(java.awt.event.MouseEvent.MOUSE_PRESSED, x0));
            sp.dragTo(ev.apply(java.awt.event.MouseEvent.MOUSE_DRAGGED, x0 - 20)); double part = oc.p[pi];
            sp.dragTo(ev.apply(java.awt.event.MouseEvent.MOUSE_DRAGGED, x0 - half)); double full = oc.p[pi];
            sp.dragTo(ev.apply(java.awt.event.MouseEvent.MOUSE_DRAGGED, x0 + half / 2)); double back = oc.p[pi];
            sp.dragTo(ev.apply(java.awt.event.MouseEvent.MOUSE_DRAGGED, x0 - half));
            check(String.format("dragging the wave left moves oscillator 2 on (%.0f°), half a cycle is 180 (%.0f°), right of the start goes round (%.0f°)", part, full, back), part > 60 && part < 80 && full == 180 && back == 270);
            shoot.accept("_phase180");
            sp.drag = 0; lab.pendingSnap = null;
            check("the picture's label reads " + lab.fmtVal(oc, pi) + ", and the project keeps it", lab.fmtVal(oc, pi).equals("180°") && lab.projectText().contains("phase=180"));
            lab.doUndo();
            check("one undo takes the whole drag back", lab.clips.stream().filter(c -> c.track == 4).findFirst().get().p[pi] == 0);
        }

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
