import java.util.*;
import java.util.List;
import java.awt.Rectangle;
import sfxlab.runtime.*;

/** The track amp (Amp) and the pluck's `feedback` / `pick pos` (2026-12-14): the `amp` line's format; no amp anywhere
 *  renders exactly as before; the block (parallel) and sample-by-sample paths agree to the bit with amps and feedback;
 *  output level; the gate; balance; the sends; feedback sustaining a held note and doing nothing without an amp; and
 *  the lab saving, reloading and undoing an amp. Headless, never saves. */
public class AmpCheck {
    static int fails = 0;
    static void check(String what, boolean ok) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }

    static Clip pluck(int track, double start, double dur, double pitch, double level) {
        Clip c = new Clip("gtr", Sfx.PLUCK, track, start, dur, 4242 + (long) (start * 1000) + track * 7);
        c.p[Sfx.P_PITCH] = pitch; c.p[Sfx.P_LEVEL] = level; c.p[Sfx.P_REL] = 0.05;
        set(c, "damp", 0.3); set(c, "sustain", 0.97); set(c, "interval", 7);
        return c;
    }
    static void set(Clip c, String k, double v) { int i = Sfx.idxOf(c.type, k); if (i < 0) throw new IllegalArgumentException(k); c.p[i] = v; }

    /** Renders in blocks (the parallel path when it can), or sample by sample. */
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
    static double rms(double[] x, double a, double b) {
        int i0 = (int) (a * Sfx.SR), i1 = Math.min(x.length, (int) (b * Sfx.SR));
        double s = 0; for (int i = i0; i < i1; i++) s += x[i] * x[i];
        return Math.sqrt(s / Math.max(1, i1 - i0));
    }
    /** The energy above 3 kHz in [a, b): the pick's noise. */
    static double hf(double[] x, double a, double b) {
        int i0 = (int) (a * Sfx.SR), i1 = (int) (b * Sfx.SR);
        double s = 0, y = 0, px = 0;
        for (int i = i0 - 64; i < i1; i++) {   // a crude high-pass: three first differences
            double d1 = x[i] - x[i - 1], d2 = d1 - (x[i - 1] - x[i - 2]), d3 = d2 - ((x[i - 1] - x[i - 2]) - (x[i - 2] - x[i - 3]));
            if (i >= i0) s += d3 * d3;
        }
        return Math.sqrt(s / (i1 - i0));
    }
    /** The pitch in [a, b) by autocorrelation (60 .. 1500 Hz), with parabolic interpolation. */
    static double pitchHz(double[] x, double a, double b) {
        int i0 = (int) (a * Sfx.SR), n = (int) ((b - a) * Sfx.SR) / 2;
        int lo = Sfx.SR / 1500, hi = Sfx.SR / 60;
        double[] r = new double[hi + 2];
        for (int L = lo - 1; L <= hi + 1; L++) { double s = 0; for (int i = 0; i < n; i++) s += x[i0 + i] * x[i0 + i + L]; r[L] = s; }
        int best = lo;
        for (int L = lo; L <= hi; L++) if (r[L] > r[best]) best = L;
        for (int L = lo; L <= hi; L++) if (r[L] > 0.85 * r[best]) { best = L; break; }   // the first strong peak: the period, not a multiple
        while (best < hi && r[best + 1] > r[best]) best++;
        double d = (r[best - 1] - r[best + 1]) / (2 * (r[best - 1] - 2 * r[best] + r[best + 1]));
        return Sfx.SR / (best + d);
    }
    static java.awt.event.MouseEvent press(SfxLab lab, int x, int y, boolean right) {
        int mods = right ? java.awt.event.InputEvent.BUTTON3_DOWN_MASK : java.awt.event.InputEvent.BUTTON1_DOWN_MASK;
        return new java.awt.event.MouseEvent(lab, java.awt.event.MouseEvent.MOUSE_PRESSED, 0, mods, x, y, 1, right, right ? java.awt.event.MouseEvent.BUTTON3 : java.awt.event.MouseEvent.BUTTON1);
    }
    static void click(SfxLab lab, java.awt.event.MouseEvent e) {
        for (var ml : lab.getMouseListeners()) ml.mousePressed(e);
        for (var ml : lab.getMouseListeners()) ml.mouseReleased(e);
    }
    static double db(double v) { return 20 * Math.log10(v + 1e-12); }
    static boolean same(double[][] a, double[][] b) { return Arrays.equals(a[0], b[0]) && Arrays.equals(a[1], b[1]); }
    static double[][] ampsOn(int... tracks) { double[][] a = new double[Sfx.TRACKS][]; for (int t : tracks) a[t] = Amp.defaults(); return a; }

    public static void main(String[] args) throws Exception {
        System.setProperty("java.awt.headless", "true");
        System.setProperty("sfxlab.noautosave", "true");

        // ---- the format
        double[] p = Amp.defaults(); p[Amp.GAIN] = 0.83; p[Amp.CAB] = 2; p[Amp.MID] = -0.75;
        String line = Amp.line(3, p);
        double[][] back = Amp.parse(List.of("track 3 1.000 0", line.trim()));
        check("an amp line round-trips: " + line.trim(), back[3] != null && Arrays.equals(back[3], p) && back[2] == null);
        double[][] odd = Amp.parse(List.of("amp 1 gain=7 wobble=3 level=0.5", "amp 99 gain=0.1", "amp x gain=0.1"));
        check("out-of-range values clamp, unknown keys and bad tracks are skipped, missing keys take the defaults",
              odd[1] != null && odd[1][Amp.GAIN] == 1 && odd[1][Amp.LEVEL] == 0.5 && odd[1][Amp.TIGHT] == Amp.SPECS[Amp.TIGHT].def()
              && Arrays.stream(odd).filter(Objects::nonNull).count() == 1);
        List<Clip> rt = SfxFormat.parseProject(List.of("clip a 4 0 0.0 1.0 5 level=0.5", line.trim()), new boolean[1], null, null);
        check("the runtime's project parser ignores amp lines (old builds load new files)", rt.size() == 1);

        // ---- a riff: power chords on tracks 0 and 1 (panned apart), a held note on track 2
        ArrayList<Clip> cs = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            Clip a = pluck(0, i * 0.25, 0.12, -5, 0.8); a.p[Sfx.P_PAN] = -0.9; cs.add(a);
            Clip b = pluck(1, i * 0.25 + 0.004, 0.12, -5, 0.8); b.p[Sfx.P_PAN] = 0.9; cs.add(b);
        }
        Clip lead = pluck(2, 0.1, 4.0, 19, 0.8);
        set(lead, "interval", 0); set(lead, "sustain", 1); set(lead, "damp", 0.15); set(lead, "pick_pos", 0.12);
        cs.add(lead);

        double[][] none = render(cs, null, 2.2, true), allNull = render(cs, new double[Sfx.TRACKS][], 2.2, true);
        check("no amp: an all-null amp table renders bit-identically to none", same(none, allNull));

        double[][] amps = ampsOn(0, 1, 2);
        double[][] blk = render(cs, amps, 2.2, true), smp = render(cs, amps, 2.2, false);
        check("with amps: the block path and the sample-by-sample path agree to the bit", same(blk, smp));
        set(lead, "feedback", 0.6);
        double[][] blkF = render(cs, amps, 2.2, true), smpF = render(cs, amps, 2.2, false);
        check("with amps and feedback: the two paths still agree to the bit (strings hear the amp 12 ms back)", same(blkF, smpF));
        check("feedback changes the sound when the track has an amp", !same(blk, blkF));
        double[][] noAmpF = render(cs, null, 2.2, true);
        check("feedback without an amp on the track does nothing", same(none, noAmpF));
        set(lead, "feedback", 0);

        // ---- level and balance
        double riffL = rms(blk[0], 0, 2), riffR = rms(blk[1], 0, 2);
        check(String.format(Locale.ROOT, "the doubled riff sits at a sane level (%.1f dBFS, L %.1f / R %.1f)", db(Math.hypot(riffL, riffR) / Math.sqrt(2)), db(riffL), db(riffR)),
              db(riffL) > -30 && db(riffL) < -8 && Math.abs(db(riffL) - db(riffR)) < 3);
        ArrayList<Clip> left = new ArrayList<>(cs.subList(0, 16).stream().filter(c -> c.track == 0).toList());
        double[][] lo = render(left, ampsOn(0), 2.0, true);
        check(String.format(Locale.ROOT, "a hard-left clip comes out of its amp on the left (L/R %.1f dB)", db(rms(lo[0], 0, 2)) - db(rms(lo[1], 0, 2))),
              db(rms(lo[0], 0, 2)) - db(rms(lo[1], 0, 2)) > 12);
        double[] lv = Amp.defaults(); lv[Amp.LEVEL] = 0.5;
        double[][] half = new double[Sfx.TRACKS][]; half[0] = lv;
        double[][] loH = render(left, half, 2.0, true);
        check("level 0.5 is about 6 dB down", Math.abs(db(rms(loH[0], 0, 2)) - db(rms(lo[0], 0, 2)) + 6) < 1);

        // ---- the gate: after a palm-muted hit, the rest is quiet
        ArrayList<Clip> chug = new ArrayList<>();
        Clip ch = pluck(0, 0, 0.45, -5, 0.8); set(ch, "damp", 0.5); set(ch, "sustain", 0.6); set(ch, "palm_mute", 1); chug.add(ch);   // the clip lasts into the rest: its string rings down there
        double[] gOn = Amp.defaults(), gOff = Amp.defaults(); gOff[Amp.GATE] = 0;
        double[][] ga = new double[Sfx.TRACKS][], gb = new double[Sfx.TRACKS][]; ga[0] = gOn; gb[0] = gOff;
        double[][] gated = render(chug, ga, 0.6, true), open = render(chug, gb, 0.6, true);
        double hitL = rms(gated[0], 0.01, 0.08), restG = rms(gated[0], 0.25, 0.4), restO = rms(open[0], 0.25, 0.4);
        check(String.format(Locale.ROOT, "the gate: the rest after a chug %.0f dB under the hit (%.0f dB ungated)", db(restG) - db(hitL), db(restO) - db(hitL)),
              db(restG) - db(hitL) < -40 && db(restG) < db(restO) - 10);

        // ---- sends: the room hears the amp (a tail after the last hit), and only when the clips send
        ArrayList<Clip> wet = new ArrayList<>();
        for (Clip c : left) { Clip d = Sfx.copyClip(c); d.p[d.p.length - Sfx.N_TAIL + 6] = 0.6; wet.add(d); }
        double[][] dry = render(left, ampsOn(0), 3.0, true), rv = render(wet, ampsOn(0), 3.0, true);
        check(String.format(Locale.ROOT, "reverb on an amped track: a tail after the riff (%.0f dB vs %.0f dry)", db(rms(rv[0], 2.2, 2.8)), db(rms(dry[0], 2.2, 2.8))),
              rms(rv[0], 2.2, 2.8) > 10 * rms(dry[0], 2.2, 2.8));

        // ---- feedback: a held note keeps its level; without, it fades
        ArrayList<Clip> one = new ArrayList<>();
        Clip held = pluck(2, 0, 6.0, 19, 0.8); set(held, "interval", 0); set(held, "sustain", 0.97); set(held, "damp", 0.2); one.add(held);
        double[][] a2 = ampsOn(2);
        double[][] f0 = render(one, a2, 6.0, true);
        set(held, "feedback", 0.5);
        double[][] f5 = render(one, a2, 6.0, true);
        double d0 = db(rms(f0[0], 5.0, 5.8)) - db(rms(f0[0], 0.5, 1.0)), d5 = db(rms(f5[0], 5.0, 5.8)) - db(rms(f5[0], 0.5, 1.0));
        check(String.format(Locale.ROOT, "feedback 0.5 holds a 6 s note (%+.1f dB from 0.5 s to 5 s; without: %+.1f dB)", d5, d0),
              Math.abs(d5) < 2 && d0 < d5 - 4);
        set(held, "feedback", 1);
        double[][] f1 = render(one, a2, 6.0, true);
        double mx = 0; for (double v : f1[0]) mx = Math.max(mx, Math.abs(v));
        check(String.format(Locale.ROOT, "feedback 1 stays bounded (peak %.2f)", mx), mx < 1 && Double.isFinite(mx));

        // ---- pick position: off is the old string; on changes the tone
        ArrayList<Clip> pp = new ArrayList<>();
        Clip pa = pluck(0, 0, 1, 7, 0.8); pp.add(pa);
        double[][] p0 = render(pp, null, 1, true);
        ArrayList<Clip> pm = new ArrayList<>(); Clip pmc = pluck(0, 0, 1, -5, 0.8); pm.add(pmc);
        double[][] open0 = render(pm, null, 1, true);
        set(pmc, "palm_mute", 1);
        double[][] muted = render(pm, null, 1, true);
        double dOpen = db(rms(open0[0], 0.15, 0.2)) - db(rms(open0[0], 0.0, 0.05)), dMute = db(rms(muted[0], 0.15, 0.2)) - db(rms(muted[0], 0.0, 0.05));
        check(String.format(Locale.ROOT, "mute 1: a low E is %.0f dB down at 0.15 s (%.0f dB unmuted)", dMute, dOpen), dMute < -30 && dOpen > -15);
        // the palm mute's key: `mute` on a clip line is the bench's layer mute, so the param is palm_mute
        List<Clip> pmr = SfxFormat.parseProject(List.of("clip gtr 4 0 0.0000 1.0000 1 palm_mute=0.75", "clip gtr 4 0 0.0000 1.0000 1 mute=0.75"), null, null, null);
        int pmi = Sfx.idxOf(Sfx.PLUCK, "palm_mute");
        check("palm_mute loads from a clip line (an old `mute=` is still the layer mute: 0)", pmi >= 0 && pmr.get(0).p[pmi] == 0.75 && !pmr.get(0).lmute && pmr.get(1).p[pmi] == 0);
        // ---- even ring: off, a note two octaves up rings a quarter as long; at 1 as long as the low E
        double[] fall = new double[4];
        for (int i = 0; i < 4; i++) {
            ArrayList<Clip> er = new ArrayList<>(); Clip e = pluck(0, 0, 1.2, i % 2 == 0 ? -5 : 19, 0.8); er.add(e);
            set(e, "interval", 0); set(e, "sustain", 0.9); set(e, "even_ring", i / 2);
            double[][] o = render(er, null, 1.2, true);
            fall[i] = (db(rms(o[0], 0.1, 0.2)) - db(rms(o[0], 0.6, 0.7))) * 2;
        }
        check(String.format(Locale.ROOT, "even ring off: a low E falls %.0f dB/s, the E two octaves up %.0f; at 1: %.0f and %.0f", fall[0], fall[1], fall[2], fall[3]),
              fall[1] > 3 * fall[0] && Math.abs(fall[2] - fall[0]) < 0.5 && Math.abs(fall[3] - fall[0]) < 0.25 * fall[0] + 1);
        set(pa, "pick_pos", 0.1);
        double[][] p1 = render(pp, null, 1, true);
        check("pick pos changes the string's tone", !same(p0, p1));

        // ---- double-tracking: two takes, apart, and both render paths still agree
        double[] dp = Amp.defaults(); dp[Amp.DOUBLE] = 1;
        double[][] da = new double[Sfx.TRACKS][]; da[0] = dp;
        ArrayList<Clip> mid = new ArrayList<>();
        for (int i = 0; i < 8; i++) mid.add(pluck(0, i * 0.25, 0.2, -5, 0.8));   // centred clips
        double[][] dB = render(mid, da, 2.2, true), dS = render(mid, da, 2.2, false);
        check("doubled: the block path and the sample-by-sample path agree to the bit", same(dB, dS));
        double cor = 0, eL = 0, eR = 0;
        for (int i = 0; i < dB[0].length; i++) { cor += dB[0][i] * dB[1][i]; eL += dB[0][i] * dB[0][i]; eR += dB[1][i] * dB[1][i]; }
        cor /= Math.sqrt(eL * eR);
        double[][] single = render(mid, ampsOn(0), 2.2, true);
        double cor1 = 0, sL1 = 0, sR1 = 0;
        for (int i = 0; i < single[0].length; i++) { cor1 += single[0][i] * single[1][i]; sL1 += single[0][i] * single[0][i]; sR1 += single[1][i] * single[1][i]; }
        cor1 /= Math.sqrt(sL1 * sR1);
        check(String.format(Locale.ROOT, "doubled: left and right are two takes (L/R correlation %.2f; one take: %.2f), at a like level (%.1f vs %.1f dB)",
                cor, cor1, db(rms(dB[0], 0, 2)), db(rms(single[0], 0, 2))), cor < 0.6 && cor1 > 0.99 && Math.abs(db(rms(dB[0], 0, 2)) - db(rms(single[0], 0, 2))) < 4);
        // ---- the clean half of the gain (2026-12-20): a 196 Hz sine at -12 dBFS straight into the amp
        {
            double[] dist = new double[3], lvl = new double[3];
            double[] gains = {-1, -0.3, 0.15};
            for (int gi = 0; gi < 3; gi++) {
                double[] ap = Amp.defaults(); ap[Amp.GAIN] = gains[gi]; ap[Amp.GATE] = 0;
                Amp.State st = new Amp.State(); double[] o = new double[2];
                int n = Sfx.SR; double re = 0, im = 0, tot = 0;
                for (int i = 0; i < 2 * n; i++) {
                    double ph = 2 * Math.PI * 196 * i / Sfx.SR, x = 0.25 * Math.sin(ph);
                    st.process(ap, x, x, i, o);
                    if (i >= n) { re += o[0] * Math.sin(ph); im += o[0] * Math.cos(ph); tot += o[0] * o[0]; }
                }
                double fund = 2 * (re * re + im * im) / n / n, pw = tot / n;
                dist[gi] = Math.sqrt(Math.max(0, pw - fund) / pw); lvl[gi] = 10 * Math.log10(pw);
            }
            check(String.format("gain below 0 is the clean half: a sine at -12 dBFS is %.1f %% distortion at gain -1, %.1f %% at -0.3, %.0f %% at 0.15; within 6 dB as loud (%.1f, %.1f, %.1f dB)",
                  dist[0] * 100, dist[1] * 100, dist[2] * 100, lvl[0], lvl[1], lvl[2]),
                  dist[0] < 0.005 && dist[1] > 0.003 && dist[1] < 0.06 && dist[2] > 4 * dist[1] && Math.abs(lvl[0] - lvl[2]) < 6);
            check("gain reads from -1: an amp line's gain=-0.5 is kept, gain=-7 clamps to -1",
                  Amp.parse(List.of("amp 0 gain=-0.5"))[0][Amp.GAIN] == -0.5 && Amp.parse(List.of("amp 0 gain=-7"))[0][Amp.GAIN] == -1);
        }
        check("the amp window has a tooltip slot for every slider (one short and it cannot open)", SfxLab.AMP_HELP.length == Amp.SPECS.length);
        // ---- the pluck's sustainer (2026-12-20): a held note keeps its level without an amp in the loop
        {
            double[] sl = new double[6];
            double[] sus = {0, 0.2, 1};
            for (int k = 0; k < 3; k++) {
                Clip c = pluck(0, 0, 4, 12, 0.5); set(c, "interval", 0); set(c, "sustain", 0.9); set(c, "damp", 0.5); set(c, "sustainer", sus[k]);
                double[] x = render(List.of(c), null, 4, true)[0];
                sl[2 * k] = db(rms(x, 0.0, 0.05)); sl[2 * k + 1] = db(rms(x, 3.0, 3.5));
            }
            check(String.format("sustainer: from its first 50 ms to 3-3.5 s a held string falls %.1f dB at 0, %.1f at 0.2, %.1f at 1 (it holds, near the level it was picked at)",
                  sl[1] - sl[0], sl[3] - sl[2], sl[5] - sl[4]),
                  sl[1] - sl[0] < -20 && sl[3] - sl[2] > sl[1] - sl[0] + 3 && sl[5] - sl[4] > -8 && sl[5] - sl[4] < 4);
            Clip sa = pluck(0, 0, 2, 12, 0.5), sb = pluck(0, 0, 2, 12, 0.5); set(sb, "sustainer", 0.8);
            check("sustainer: both render paths agree", same(render(List.of(sb), null, 2.2, true), render(List.of(sb), null, 2.2, false))
                  && !same(render(List.of(sa), null, 2.2, true), render(List.of(sb), null, 2.2, true)));
        }
        // ---- a seek forgets the second takes (2026-12-21): playing a doubled chord again from its start re-picked the
        // old take's ringing string with new noise, so the doubled side differed on every pass
        {
            double[] dp2 = Amp.defaults(); dp2[Amp.DOUBLE] = 1;
            double[][] am = new double[Sfx.TRACKS][]; am[0] = dp2;
            Clip c = pluck(0, 0.5, 0.4, 12, 0.5);
            Engine e = new Engine(); e.amps = am;
            int n = (int) (0.3 * Sfx.SR);
            double[][] pass = new double[3][n];
            double[] bl = new double[Sfx.BLOCK], br = new double[Sfx.BLOCK];
            for (int r = 0; r < 3; r++) {
                e.t = 0.5; e.voices.clear();   // as the lab seeks
                for (int i = 0; i < n; i += Sfx.BLOCK) { int m = Math.min(Sfx.BLOCK, n - i); e.renderBlock(List.of(c), null, null, null, bl, br, m); System.arraycopy(br, 0, pass[r], i, m); }
            }
            double d = 0, sg = 0;
            for (int i = 0; i < n; i++) { d += Math.pow(pass[2][i] - pass[1][i], 2); sg += pass[1][i] * pass[1][i]; }
            double rel = 10 * Math.log10(d / sg + 1e-30);
            check(String.format("a doubled chord played again from its start: the second take's side differs from the pass before by %.0f dB of its level (under -30: the same take)", rel), rel < -30);
        }
        // ---- even pick (2026-12-21): the share of the pick each harmonic gets, levelled
        {
            int seeds = 16, H = 12;
            double[] spread = new double[2], level = new double[2];
            for (int k = 0; k < 2; k++) {
                double[][] hl = new double[seeds][H + 1];
                for (int sd = 0; sd < seeds; sd++) {
                    Clip c = new Clip("gtr", Sfx.PLUCK, 0, 0, 0.6, 9000 + 77 * sd);
                    c.p[Sfx.P_PITCH] = 12; c.p[Sfx.P_LEVEL] = 0.5; c.p[Sfx.P_REL] = 0.05;
                    set(c, "damp", 0.25); set(c, "sustain", 0.9); set(c, "pick", 0.45); set(c, "interval", 0); set(c, "even_pick", k);
                    double[] x = render(List.of(c), null, 0.6, true)[0];
                    double pf0 = pitchHz(x, 0.1, 0.4);
                    level[k] += db(rms(x, 0.05, 0.4)) / seeds;
                    int i0 = (int) (0.1 * Sfx.SR), m = (int) (0.3 * Sfx.SR);
                    for (int h = 2; h <= H; h++) {
                        double best = 0;
                        for (int q = -4; q <= 4; q++) {   // the pitch is an estimate: the partial's peak within 1 %
                            double w = 2 * Math.PI * h * pf0 * (1 + 0.0025 * q) / Sfx.SR, re = 0, im = 0;
                            for (int i = 0; i < m; i++) { double win = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / m); re += x[i0 + i] * win * Math.cos(w * i); im += x[i0 + i] * win * Math.sin(w * i); }
                            best = Math.max(best, Math.hypot(re, im));
                        }
                        hl[sd][h] = db(best);
                    }
                }
                for (int h = 2; h <= H; h++) {
                    double mean = 0, var = 0;
                    for (int sd = 0; sd < seeds; sd++) mean += hl[sd][h] / seeds;
                    for (int sd = 0; sd < seeds; sd++) var += Math.pow(hl[sd][h] - mean, 2) / seeds;
                    spread[k] += Math.sqrt(var) / (H - 1);
                }
            }
            check(String.format("even pick: over %d picks a harmonic's level varies by %.1f dB (std) at 0, %.1f dB at 1; the note %.1f dB louder",
                  seeds, spread[0], spread[1], level[1] - level[0]), spread[0] > 3.5 && spread[1] < 1.5 && Math.abs(level[1] - level[0]) < 1.5);
            Clip ea = pluck(0, 0, 1, 12, 0.5), eb = pluck(0, 0, 1, 12, 0.5); set(eb, "even_pick", 0.7);
            check("even pick: both render paths agree, both strings of an interval", same(render(List.of(eb), null, 1.2, true), render(List.of(eb), null, 1.2, false))
                  && !same(render(List.of(ea), null, 1.2, true), render(List.of(eb), null, 1.2, true)));
        }
        // ---- dynamics (2026-12-20): the level played into a driven amp, put back on what comes out
        {
            double[] out = new double[4];
            for (int k = 0; k < 4; k++) {
                double[] ap = Amp.defaults(); ap[Amp.GATE] = 0; ap[Amp.DYN] = k < 2 ? 0 : 1;
                Amp.State st = new Amp.State(); double[] o = new double[2];
                double amp = k % 2 == 0 ? 0.25 : 0.125, tot = 0;
                for (int i = 0; i < 2 * Sfx.SR; i++) {
                    double x = amp * Math.sin(2 * Math.PI * 196 * i / Sfx.SR);
                    st.process(ap, x, x, i, o);
                    if (i >= Sfx.SR) tot += o[0] * o[0];
                }
                out[k] = 10 * Math.log10(tot / Sfx.SR);
            }
            check(String.format("dynamics: a note half as loud into a driven amp comes out %.1f dB down at dynamics 0, %.1f at 1; at -12 dBFS in, dynamics moves the level %.1f dB",
                  out[1] - out[0], out[3] - out[2], out[2] - out[0]), out[1] - out[0] > -2 && Math.abs(out[3] - out[2] + 6) < 0.7 && Math.abs(out[2] - out[0]) < 3);
            double[] dl = Amp.parse(List.of("amp 0 gain=0.5 dynamics=0.7 double=0.3"))[0];
            check("dynamics reads from the amp line beside double, and is 0 on a line without it",
                  dl[Amp.DYN] == 0.7 && dl[Amp.DOUBLE] == 0.3 && Amp.parse(List.of("amp 0 gain=0.5 double=0.3"))[0][Amp.DYN] == 0);
        }
        check("an amp line without double reads as double 0 (older files)", Amp.parse(List.of("amp 0 gain=0.5"))[0][Amp.DOUBLE] == 0);
        Clip mf = mid.get(7); mf.dur = 1.5; set(mf, "feedback", 0.7);
        check("doubled with feedback: both paths still agree", same(render(mid, da, 2.6, true), render(mid, da, 2.6, false)));

        // ---- legato: the next note carries on the string (no pick), at the new pitch
        java.util.function.BiFunction<Double, Double, double[][]> two = (lg, gap) -> {
            ArrayList<Clip> l = new ArrayList<>();
            Clip a = pluck(5, 0.1, 0.4, 19, 0.8); set(a, "interval", 0); set(a, "sustain", 0.97); a.p[Sfx.P_REL] = 0.006; l.add(a);
            Clip b = pluck(5, 0.5 + gap, 0.5, 22, 0.8); set(b, "interval", 0); set(b, "sustain", 0.97); b.p[Sfx.P_ATT] = 0.003; set(b, "legato", lg); l.add(b);
            return render(l, null, 1.1, true);
        };
        double[][] plain = two.apply(0.0, 0.0), hammer = two.apply(0.2, 0.0), slide = two.apply(1.0, 0.0);
        double onP = hf(plain[0], 0.5, 0.515), onH = hf(hammer[0], 0.5, 0.515);
        check(String.format(Locale.ROOT, "a hammer-on isn't picked: %.0f dB less pick noise at its start than a new pluck", db(onP) - db(onH)), db(onP) - db(onH) > 8);
        double before = db(rms(hammer[0], 0.45, 0.49)), after = db(rms(hammer[0], 0.52, 0.56));
        check(String.format(Locale.ROOT, "it carries the ringing string on (%.1f dB before, %.1f after)", before, after), Math.abs(after - before) < 6 && after > -40);
        double fH = pitchHz(hammer[0], 0.62, 0.72), fS = pitchHz(slide[0], 0.53, 0.58), want = 110 * Math.pow(2, 22 / 12.0), from = 110 * Math.pow(2, 19 / 12.0);
        check(String.format(Locale.ROOT, "the hammer-on sounds its own pitch (%.1f Hz, want %.1f)", fH, want), Math.abs(fH / want - 1) < 0.01);
        check(String.format(Locale.ROOT, "a slide is still on its way 30-80 ms in (%.1f Hz, between %.1f and %.1f)", fS, from, want), fS > from * 1.01 && fS < want * 0.99);
        {   // a hammer-on onto a string that has died (2026-12-20): it sets the string going, it does not vanish
            ArrayList<Clip> l = new ArrayList<>();
            Clip a = pluck(5, 0.1, 0.4, 31, 0.8); set(a, "interval", 0); set(a, "sustain", 0.85); set(a, "damp", 0.3); l.add(a);
            Clip b = pluck(5, 0.5, 0.4, 33, 0.8); set(b, "interval", 0); set(b, "sustain", 0.85); set(b, "damp", 0.3); set(b, "legato", 0.15); l.add(b);
            double[] x = render(l, null, 1.0, true)[0];
            double pkd = db(rms(x, 0.1, 0.16)), lft = db(rms(x, 0.44, 0.49)), hmd = db(rms(x, 0.5, 0.56));
            check(String.format(Locale.ROOT, "a hammer-on onto a dead string still sounds: picked %.1f dB, the string before the hammer %.1f, the hammered note %.1f", pkd, lft, hmd),
                  lft < pkd - 25 && hmd > pkd - 10 && hmd < pkd - 1);
        }
        double[][] late = two.apply(0.2, 0.2);
        check("a legato note with nothing ringing before it is picked as usual", db(hf(late[0], 0.7, 0.715)) > db(onH) + 8);
        ArrayList<Clip> lg2 = new ArrayList<>();
        for (int i = 0; i < 12; i++) {   // a run of legato notes, doubled, with others playing alongside
            Clip c = pluck(0, 0.1 + i * 0.09, 0.09, 12 + (i % 5), 0.8); set(c, "interval", 0); if (i % 3 != 0) set(c, "legato", 0.15); lg2.add(c);
            lg2.add(pluck(1, i * 0.1, 0.08, -5, 0.6));
        }
        double[][] la = new double[Sfx.TRACKS][]; la[0] = dp; la[1] = Amp.defaults();
        check("legato runs, doubled, beside other tracks: both paths agree to the bit", same(render(lg2, la, 1.5, true), render(lg2, la, 1.5, false)));

        // ---- the lab: an amp saves, reloads, and undoes
        SfxLab lab = new SfxLab();
        lab.clearWorkspace();
        double[][] ta = new double[Sfx.TRACKS][]; ta[4] = Amp.defaults(); ta[4][Amp.GAIN] = 0.9;
        lab.trackAmp = ta;
        String txt = lab.projectText();
        check("the lab writes the amp line", txt.contains("\namp 4 gain=0.9 "));
        lab.trackAmp = new double[Sfx.TRACKS][];
        lab.loadMusic(Arrays.asList(txt.split("\n")));
        check("and reads it back", lab.trackAmp[4] != null && lab.trackAmp[4][Amp.GAIN] == 0.9 && lab.trackAmp[3] == null);
        lab.pushUndo("");
        lab.trackAmp[4][Amp.GAIN] = 0.2;
        lab.doUndo();
        check("undo brings the amp's settings back", lab.trackAmp[4] != null && lab.trackAmp[4][Amp.GAIN] == 0.9);
        lab.clearWorkspace();
        check("a cleared workspace has no amps", Arrays.stream(lab.trackAmp).allMatch(Objects::isNull));

        // ---- the amp column in the panel: a selected pluck offers an amp, then shows it; a drag, right-click, undo
        lab.setSize(1400, 931);
        Clip g1 = pluck(2, 0, 1, 7, 0.8);
        synchronized (lab.lock) { lab.clips.add(g1); }
        lab.sel = g1;
        int col = lab.ampCol();
        check("a pluck on a track without an amp gets the amp column (col " + col + ")", col == 3);
        Rectangle hd = lab.ampHeadRect(col);
        click(lab, press(lab, hd.x + 10, hd.y + 8, false));
        check("clicking its header puts an amp on the track", lab.trackAmp[2] != null && lab.trackAmp[2][Amp.GAIN] == Amp.SPECS[Amp.GAIN].def());
        Rectangle gr = lab.ampRect(col, Amp.GAIN);
        click(lab, press(lab, gr.x + gr.width, gr.y + 6, false));
        check("dragging the gain slider to its end sets gain 1", lab.trackAmp[2][Amp.GAIN] == 1.0);
        Rectangle cb = lab.ampRect(col, Amp.CAB);
        click(lab, press(lab, cb.x + cb.width * 2 / 3 + 2, cb.y + 6, false));
        check("the cab slider steps through the cabs (2/3 along: " + Amp.CAB_NAMES[(int) lab.trackAmp[2][Amp.CAB]] + ")", lab.trackAmp[2][Amp.CAB] == 2);
        click(lab, press(lab, gr.x + 20, gr.y + 6, true));
        check("right-click takes gain back to its default", lab.trackAmp[2][Amp.GAIN] == Amp.SPECS[Amp.GAIN].def());
        lab.doUndo();
        check("undo brings the dragged value back", lab.trackAmp[2][Amp.GAIN] == 1.0);
        Clip noise = new Clip("n", Sfx.NOISE, 4, 0, 1, 1);
        synchronized (lab.lock) { lab.clips.add(noise); }
        lab.sel = noise;
        check("a non-pluck clip on a track without an amp shows no column", lab.ampCol() < 0);
        lab.setSize(1000, 931);
        lab.sel = g1;
        check("no column when the window is too narrow for it", lab.ampCol() < 0);
        lab.setSize(1400, 931);
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(1400, 931, java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D gg = img.createGraphics(); lab.paint(gg); gg.dispose();
        javax.imageio.ImageIO.write(img, "png", new java.io.File(System.getProperty("ampcheck.shot", "/tmp/ampcheck_panel.png")));
        check("the panel paints with the amp column", true);

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
