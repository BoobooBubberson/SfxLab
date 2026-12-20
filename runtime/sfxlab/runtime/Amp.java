package sfxlab.runtime;

import java.util.*;
import static sfxlab.runtime.Sfx.*;

/** A guitar amp and cabinet on a track (2026-12-14). Every clip on the track is summed into one mono input first, as a
 *  guitar's strings all go into one amp, so a chord distorts as a chord (its notes intermodulate) instead of as notes
 *  distorted one by one and added. The chain, in order:
 *
 *    gate     a noise gate on the input: at high gain a string's ring-down is amplified back to full level and fills
 *             the rests between chugs, so every high-gain rig has one ahead of the amp. This one closes once the input
 *             has fallen a set depth under the last hit (40 dB at 0 .. 12 dB at 1)
 *    tight    a high-pass before the clipping (40 .. 400 Hz): lows left in turn chugs to flub
 *    boost    a 900 Hz hump before the clipping (0 .. 12 dB), the overdrive-pedal-into-amp trick
 *    gain     two clipping stages at 4x the sample rate: an asymmetric one (even harmonics) and, after a 7 kHz
 *             low-pass between them, a symmetric one that compresses (this is where sustain comes from).
 *             -1 .. 1 (2026-12-20; it was 0 .. 1, and those values sound as they did). From 0 up the amp is
 *             overdriven whatever is played into it: a track at -12 dBFS, where a compressor parks one, is 8 %
 *             distortion at gain 0 and 17 % at 0.15 (a square wave is 45 %), so thirds and full chords smear and
 *             no setting was clean or only breaking up. Below 0 the input is turned down ahead of the clipping
 *             (30 dB at -1) and the output back up by as much: -1 is clean, around -0.5 the pick breaks up and
 *             the note under it does not, and how hard a note is played matters again
 *    bass / mid / treble / presence   the tone stack, after the clipping (metal: mid below 0, the scoop)
 *    cab      the speaker box: 0 off (the raw amp, fizzy), 1 a closed 4x12, 2 an open 1x12, 3 a tiny speaker. The
 *             cab's steep cut above ~5 kHz is what stops distortion sounding like a chiptune
 *    level    output
 *    dynamics (2026-12-20) the clipping holds the amp's output at one level: a note played half as hard comes out a
 *             decibel quieter, and a note's own envelope is ironed flat (its decay only cleans the tone up). At 1
 *             the level played into the amp is put back on what comes out of it, so the distortion is the tone and
 *             the clips' levels and envelopes are the loudness again, as loud as a clean amp (gain -1) would be;
 *             between, a share of it. After a compressor it follows what the compressor left
 *    double   (2026-12-15) 0 off; else the track is double-tracked: every clip plays twice, the second take with its own
 *             seed, 3..12 ms late and a few cents off, through a second amp, the two panned apart this far (1 hard
 *             left / right). Metal rhythm guitar is two takes panned apart; this is most of that sound
 *
 *  Off by default (a track has no amp until one is set), and a project without any renders exactly as before. The
 *  amp's output before the tone stack and cab is kept for FB_D samples, for pluck clips' `feedback`: their string
 *  hears the amp, as a guitar held near its speaker does, and a held note sustains and blooms instead of dying.
 *  Project files carry it as `amp <track> key=value...` (0-based track); older builds skip the line.
 *  The track's fader comes after the amp (2026-12-18, Engine.preFader): it sets the track's volume, while the clips'
 *  own levels are how hard they hit the amp. Before, the fader scaled the clips going in, so it drove the amp. */
public final class Amp {
    public static final PSpec[] SPECS = {
        new PSpec("gain", -1, 1, 0.6),   // 2026-12-20: below 0 is the clean half (it was 0 .. 1)
        new PSpec("tight", 0, 1, 0.45),
        new PSpec("boost", 0, 1, 0.7),
        new PSpec("bass", -1, 1, 0),
        new PSpec("mid", -1, 1, -0.5),
        new PSpec("treble", -1, 1, 0),
        new PSpec("presence", 0, 1, 0.5),
        new PSpec("cab", 0, 3, 1),
        new PSpec("gate", 0, 1, 0.4),
        new PSpec("level", 0, 2, 1),
        new PSpec("dynamics", 0, 1, 0), // 2026-12-20: 0 the amp's own level; 1 the level that was played into it, put back after the clipping
        new PSpec("double", 0, 1, 0),   // 2026-12-15: 0 off; else a second take of every clip, through its own amp, panned apart this far
    };
    public static final int GAIN = 0, TIGHT = 1, BOOST = 2, BASS = 3, MID = 4, TREBLE = 5, PRES = 6, CAB = 7, GATE = 8, LEVEL = 9, DYN = 10, DOUBLE = 11;
    public static final String[] CAB_NAMES = {"off", "4x12", "1x12", "tiny"};
    public static boolean discrete(int i) { return i == CAB; }

    /** Presets for a new amp: name, then the values in SPECS order. */
    public static final Object[][] PRESETS = {
        {"high gain (rhythm)", new double[]{0.62, 0.5, 0.7, 0, -0.55, 0, 0.5, 1, 0.45, 1}},
        {"lead",               new double[]{0.75, 0.35, 0.6, 0, -0.2, -0.1, 0.4, 1, 0.3, 1}},
        {"crunch",             new double[]{0.3, 0.3, 0.4, 0.1, 0, 0, 0.3, 2, 0.15, 1}},
        {"fuzz",               new double[]{0.9, 0.1, 0.2, 0.3, -0.7, 0.2, 0.3, 2, 0.3, 1}},
        {"radio",              new double[]{0.45, 0.8, 0.5, -0.5, 0.4, 0, 0, 3, 0.2, 1.2}},
    };

    public static double[] defaults() {
        double[] p = new double[SPECS.length];
        for (int i = 0; i < p.length; i++) p[i] = SPECS[i].def();
        return p;
    }
    public static String key(int i) { return SPECS[i].name(); }

    /** The project line for track tr's amp. */
    public static String line(int tr, double[] p) {
        StringBuilder sb = new StringBuilder("amp ").append(tr);
        for (int i = 0; i < SPECS.length; i++) sb.append(' ').append(key(i)).append('=').append(fmt(p[i]));
        return sb.append('\n').toString();
    }
    static String fmt(double v) {
        String s = String.format(Locale.ROOT, "%.4f", v);
        s = s.replaceAll("0+$", "");
        return s.endsWith(".") ? s.substring(0, s.length() - 1) : s;
    }
    /** Every track's amp from a project's lines: null where a track has none. Unknown keys are skipped. */
    public static double[][] parse(List<String> lines) {
        double[][] out = new double[TRACKS][];
        for (String line : lines) {
            String[] t = line.trim().split("\\s+");
            if (t.length < 2 || !t[0].equals("amp")) continue;
            int tr;
            try { tr = Integer.parseInt(t[1]); } catch (NumberFormatException e) { continue; }
            if (tr < 0 || tr >= TRACKS) continue;
            double[] p = defaults();
            for (int j = 2; j < t.length; j++) {
                int eq = t[j].indexOf('=');
                if (eq < 0) continue;
                String k = t[j].substring(0, eq);
                for (int i = 0; i < SPECS.length; i++)
                    if (key(i).equals(k)) {
                        try { p[i] = Math.max(SPECS[i].min(), Math.min(SPECS[i].max(), Double.parseDouble(t[j].substring(eq + 1)))); }
                        catch (NumberFormatException ignored) {}
                    }
            }
            out[tr] = p;
        }
        return out;
    }

    /** The amp's output (before the tone stack and cab) is kept this many samples back for strings to hear: 12 ms,
     *  longer than a render block, so a block of clips renders in parallel reading only what earlier blocks wrote. */
    public static final int FB_D = 529, FB_N = 2048;
    /** Samples from the amp's input to its kept output: the interpolator's and decimator's group delays (each
     *  (NT - 1) / 2 at 4x, so 3.875 at the base rate) and a little for the filters before them. */
    public static final double LAT = 8.5;

    // ---- the windowed-sinc filter shared by the 4x interpolator and decimator
    static final int OS = 4, NT = 32, NP = NT / OS;
    static final double[] H = new double[NT];
    static {
        for (int i = 0; i < NT; i++) {
            double m = i - (NT - 1) / 2.0, x = Math.PI * m * 0.9 / OS;
            double sinc = m == 0 ? 0.9 / OS : Math.sin(x) / (Math.PI * m);
            double w = 0.42 - 0.5 * Math.cos(2 * Math.PI * i / (NT - 1)) + 0.08 * Math.cos(4 * Math.PI * i / (NT - 1));
            H[i] = sinc * w;
        }
        double s = 0;
        for (double h : H) s += h;
        for (int i = 0; i < NT; i++) H[i] /= s;   // unity gain at DC
    }

    /** RBJ-cookbook biquad. */
    static final class BQ {
        double b0 = 1, b1, b2, a1, a2, x1, x2, y1, y2;
        double run(double x) {
            double y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2;
            x2 = x1; x1 = x; y2 = y1; y1 = Math.abs(y) < 1e-20 ? 0 : y;
            return y1;
        }
        static final int LP = 0, HP = 1, PEAK = 2, LSH = 3, HSH = 4;
        void set(int type, double fc, double q, double db, double fs) {
            double A = Math.pow(10, db / 40), w = 2 * Math.PI * fc / fs, c = Math.cos(w), sn = Math.sin(w), al = sn / (2 * q);
            double B0, B1, B2, A0, A1, A2;
            switch (type) {
                case LP -> { B0 = (1 - c) / 2; B1 = 1 - c; B2 = B0; A0 = 1 + al; A1 = -2 * c; A2 = 1 - al; }
                case HP -> { B0 = (1 + c) / 2; B1 = -(1 + c); B2 = B0; A0 = 1 + al; A1 = -2 * c; A2 = 1 - al; }
                case PEAK -> { B0 = 1 + al * A; B1 = -2 * c; B2 = 1 - al * A; A0 = 1 + al / A; A1 = -2 * c; A2 = 1 - al / A; }
                case LSH -> {
                    double r = 2 * Math.sqrt(A) * al;
                    B0 = A * ((A + 1) - (A - 1) * c + r); B1 = 2 * A * ((A - 1) - (A + 1) * c); B2 = A * ((A + 1) - (A - 1) * c - r);
                    A0 = (A + 1) + (A - 1) * c + r; A1 = -2 * ((A - 1) + (A + 1) * c); A2 = (A + 1) + (A - 1) * c - r;
                }
                default -> {
                    double r = 2 * Math.sqrt(A) * al;
                    B0 = A * ((A + 1) + (A - 1) * c + r); B1 = -2 * A * ((A - 1) + (A + 1) * c); B2 = A * ((A + 1) + (A - 1) * c - r);
                    A0 = (A + 1) - (A - 1) * c + r; A1 = 2 * ((A - 1) - (A + 1) * c); A2 = (A + 1) - (A - 1) * c - r;
                }
            }
            b0 = B0 / A0; b1 = B1 / A0; b2 = B2 / A0; a1 = A1 / A0; a2 = A2 / A0;
        }
    }

    /** One track's amp as one engine plays it: filter states, the over-sampling lines, the gate, the feedback line. */
    public static final class State {
        final BQ preHp = new BQ(), preMid = new BQ(), stLp = new BQ(), bass = new BQ(), mid = new BQ(), treb = new BQ(), pres = new BQ();
        final BQ[] cab = {new BQ(), new BQ(), new BQ(), new BQ(), new BQ()};
        int nCab;
        final double[] up = new double[NP], dn = new double[NT];
        int dp;
        double dcx, dcy, gEnv, gPk, gOpen, g1 = -1, lvl = -1, aL, aR, dIn, dOut, dG = 1;
        double sendNE, sendDE, sendNV, sendDV;
        public final float[] fb = new float[FB_N];
        final double[] seen = new double[SPECS.length];
        { Arrays.fill(seen, Double.NaN); }

        /** Rebuild the filters whose settings moved (cheap to call every sample: compares first). */
        void tune(double[] p) {
            if (p[TIGHT] != seen[TIGHT]) preHp.set(BQ.HP, 40 * Math.pow(10, p[TIGHT]), 0.7, 0, SR);
            if (p[BOOST] != seen[BOOST]) preMid.set(BQ.PEAK, 900, 0.7, 12 * p[BOOST], SR);
            if (Double.isNaN(seen[GAIN])) stLp.set(BQ.LP, 7000, 0.7, 0, SR * OS);
            if (p[BASS] != seen[BASS]) bass.set(BQ.LSH, 110, 0.7, 10 * p[BASS], SR);
            if (p[MID] != seen[MID]) mid.set(BQ.PEAK, 480, 0.8, 12 * p[MID], SR);
            if (p[TREBLE] != seen[TREBLE]) treb.set(BQ.HSH, 3200, 0.7, 10 * p[TREBLE], SR);
            if (p[PRES] != seen[PRES]) pres.set(BQ.PEAK, 2600, 1.0, 6 * p[PRES], SR);
            int cb = (int) Math.round(p[CAB]);
            if (cb != (int) Math.round(Double.isNaN(seen[CAB]) ? -1 : seen[CAB])) {
                for (BQ b : cab) { b.x1 = b.x2 = b.y1 = b.y2 = 0; }
                switch (cb) {
                    case 1 -> {   // closed 4x12: no sub, the box's bump, cone breakup, a steep top
                        cab[0].set(BQ.HP, 75, 0.7, 0, SR); cab[1].set(BQ.PEAK, 115, 1.2, 4, SR); cab[2].set(BQ.PEAK, 1900, 1.5, 3, SR);
                        cab[3].set(BQ.LP, 4800, 0.8, 0, SR); cab[4].set(BQ.LP, 5600, 0.6, 0, SR); nCab = 5;
                    }
                    case 2 -> {   // open 1x12: less low end, airier, a gentler top
                        cab[0].set(BQ.HP, 100, 0.6, 0, SR); cab[1].set(BQ.PEAK, 2400, 1.2, 4, SR); cab[2].set(BQ.PEAK, 700, 1.0, -2, SR);
                        cab[3].set(BQ.LP, 6200, 0.7, 0, SR); cab[4].set(BQ.LP, 7500, 0.6, 0, SR); nCab = 5;
                    }
                    case 3 -> {   // a tiny speaker: a phone, a radio, an old intercom
                        cab[0].set(BQ.HP, 380, 0.8, 0, SR); cab[1].set(BQ.PEAK, 1500, 1.0, 5, SR); cab[2].set(BQ.HP, 300, 0.7, 0, SR);
                        cab[3].set(BQ.LP, 3400, 0.9, 0, SR); cab[4].set(BQ.LP, 3800, 0.7, 0, SR); nCab = 5;
                    }
                    default -> nCab = 0;
                }
            }
            System.arraycopy(p, 0, seen, 0, p.length);
        }

        /** One sample: the track's summed clips in, the amp's stereo out into o[0..1]. The clips' balance carries
         *  through (a hard-left clip comes out hard left), though the amp itself is one mono channel. */
        public void process(double[] p, double inL, double inR, long n, double[] o) {
            // Asleep (2026-12-19): an amp cost 0.014 cores whether or not anything was playing into it (FxCost), and
            // a score's silent stems each have one. After a second of exact silence in, once what it gives out has
            // fallen under 1e-12 (-240 dB), it stops working: zeros out, its state as a long silence leaves it.
            if (inL == 0 && inR == 0) {
                if (asleep) { fb[(int) Math.floorMod(n, (long) FB_N)] = 0; o[0] = 0; o[1] = 0; return; }
                quiet++;
            } else { quiet = 0; asleep = false; }
            tune(p);
            // the clips' balance, followed slowly, so the mono amp lands where its input sat
            aL += 0.002 * (Math.abs(inL) - aL); aR += 0.002 * (Math.abs(inR) - aR);
            double x = 0.5 * (inL + inR);
            // gate: closes when the input has fallen far enough under the last hit (from 40 dB under it at gate 0 to
            // 12 dB at 1) or under a floor; opens in ~0.5 ms, closes over ~6 ms. Relative, so it works at any level:
            // a string ringing down is cut once it is a ring, not a note
            double gt = p[GATE];
            if (gt > 0.001) {
                double ax = Math.abs(x);
                gEnv = Math.max(ax, gEnv * 0.9995);                      // the signal (~50 ms fall)
                gPk = Math.max(ax, gPk * 0.99995);                       // the last hit (~0.5 s fall)
                double thr = Math.max(0.0005 * gt, gPk * Math.pow(10, -(40 - 28 * gt) / 20));
                double target = Math.max(0, Math.min(1, (gEnv - thr) / (2 * thr)));
                gOpen += (target - gOpen) * (target > gOpen ? 0.05 : 0.004);
                x *= gOpen;
            }
            double dyn = p.length > DYN ? p[DYN] : 0;
            if (dyn > 0) { double ax = Math.abs(x); dIn = ax > dIn ? ax : dIn * DYN_HOLD; }
            x = preMid.run(preHp.run(x * 0.35));
            double gTarget = 2 * Math.pow(30, p[GAIN]);
            if (g1 < 0) g1 = gTarget; else g1 += (gTarget - g1) * MOD_K;
            System.arraycopy(up, 0, up, 1, NP - 1);
            up[0] = x;
            for (int ph = 0; ph < OS; ph++) {
                double u = 0;
                for (int j = 0; j < NP; j++) u += H[j * OS + ph] * up[j];
                u *= OS;
                double y = ftanh(g1 * u + 0.25) - 0.24491866240370913;   // tanh(0.25): stage 1, biased: even harmonics
                y = stLp.run(y);
                dcy = y - dcx + 0.9995 * dcy; dcx = y; y = dcy;            // the bias's DC out between the stages
                y = ftanh(6 * y) * 0.6;                                    // stage 2: the compression
                dn[dp] = y; dp = (dp + 1) % NT;
            }
            double y = 0;
            for (int j = 0; j < NT; j++) { int k = dp - 1 - j; if (k < 0) k += NT; y += H[j] * dn[k]; }
            fb[(int) Math.floorMod(n, (long) FB_N)] = (float) y;
            y = pres.run(treb.run(mid.run(bass.run(y))));
            for (int i = 0; i < nCab; i++) y = cab[i].run(y);
            if (quiet > SR && Math.abs(y) < 1e-12) { sleep(); o[0] = 0; o[1] = 0; return; }
            double lt = p[LEVEL] * 0.2;   // one amp alone at level 1: about -18 dBFS RMS, whatever the gain (the clipping holds its level)
            if (lvl < 0) lvl = lt; else lvl += (lt - lvl) * MOD_K;
            if (g1 < 2) y *= 2 / g1;   // the clean half: what the gain took off ahead of the clipping, back
            if (dyn > 0) {   // dynamics: the level in over the level out, as a clean amp would have it (2.4 in to out)
                double ay = Math.abs(y);
                dOut = ay > dOut ? ay : dOut * DYN_HOLD;
                double want = Math.min(4, (2.4 * dIn + 1e-7) / (dOut + 1e-7));
                dG += (want - dG) * (want < dG ? DYN_K : DYN_K * 0.25);
                y *= Math.pow(dG, dyn);
            } else if (dG != 1) { dG = 1; dIn = dOut = 0; }
            y *= lvl;
            double s = aL + aR;
            double wL = s > 1e-9 ? aL / s : 0.5;
            o[0] = y * 2 * wL; o[1] = y * 2 * (1 - wL);
        }

        /** The dynamics followers: peaks, held and let fall over 20 ms (as the compressor reads its level); the gain
         *  between them follows down in 2 ms and up in 8, so a wave's own swings are not turned into a tremor. */
        static final double DYN_HOLD = Math.exp(-1.0 / (0.02 * SR)), DYN_K = 1 - Math.exp(-1.0 / (0.002 * SR));
        int quiet; boolean asleep;
        /** Falls asleep: every filter and follower as a long silence would have left it. */
        void sleep() {
            asleep = true;
            for (BQ b : new BQ[]{preHp, preMid, stLp, bass, mid, treb, pres}) { b.x1 = b.x2 = b.y1 = b.y2 = 0; }
            for (BQ b : cab) { b.x1 = b.x2 = b.y1 = b.y2 = 0; }
            Arrays.fill(up, 0); Arrays.fill(dn, 0);
            dcx = dcy = gEnv = gPk = gOpen = aL = aR = dIn = dOut = 0; dG = 1;
            g1 = -1; lvl = -1;   // the gain and level are where their sliders are when it wakes
        }

        /** The share of the track's sound its clips send to the echo and the room, measured from what they would have
         *  sent: exact when every clip on the track sends the same amount (as an instrument's notes do), a weighted
         *  mean otherwise. The amp's output goes to the sends at that share, so the room hears the distorted guitar. */
        void sends(double dL, double dR, double eL, double eR, double vL, double vR, double[] r) {
            final double k = 0.9998;
            sendNE = sendNE * k + eL * dL + eR * dR; sendNV = sendNV * k + vL * dL + vR * dR;
            double d = dL * dL + dR * dR;
            sendDE = sendDE * k + d;
            r[0] = sendDE > 1e-12 ? sendNE / sendDE : 0;
            r[1] = sendDE > 1e-12 ? sendNV / sendDE : 0;
        }
    }
}
