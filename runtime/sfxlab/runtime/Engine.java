package sfxlab.runtime;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import static sfxlab.runtime.Sfx.*;
import static sfxlab.runtime.Samples.*;
import static sfxlab.runtime.Partials.*;
import static sfxlab.runtime.SfxFormat.*;

/** Renders any clip list sample by sample (or a block at a time, clips in parallel), with the shared echo, room
 *  and limiter. The realtime loop and the offline exporter each own one; the mod's streams own theirs.
 *  Every voice is high-passed at HP_HZ before its drive and filter (2026-11-03): nothing in a clip is meant to sit
 *  below 30 Hz, and what did (coloured noise flat down to DC, a recording's DC offset summed coherently by a choir,
 *  the grain windows wobbling that offset) was felt as pressure on headphones and ate the output stage's headroom
 *  (the rift pocket's palette, measured). The arc keeps its own 140 Hz pass as well. */
public class Engine {
    /** The fixed high-pass: a 2nd-order Butterworth at HP_HZ (-3 dB there, -0.4 dB at 55 Hz, -12 dB at 15 Hz). */
    public static final double HP_HZ = 30;
    static final double HP_B0, HP_B1, HP_B2, HP_A1, HP_A2;
    static {
        double w = 2 * Math.PI * HP_HZ / SR, cw = Math.cos(w), al = Math.sin(w) / Math.sqrt(2), a0 = 1 + al;
        HP_B0 = (1 + cw) / 2 / a0; HP_B1 = -(1 + cw) / a0; HP_B2 = HP_B0; HP_A1 = -2 * cw / a0; HP_A2 = (1 - al) / a0;
    }
    public double t = 0;
    public double key = 0;   // global transposition, semitones (see KEY_*)
    public double inPeak = 0;   // loudest master input since last read (>1 = the tanh limiter is squashing)
    /** The master stage's settings (Master), or null: the old output curve, to the bit. */
    public double[] master;
    public Master.State masterSt;      // null until a master plays
    /** Comparing the two by ear (the lab): 1 plays the master, 2 the old curve, both as loud as the quieter of them; 0 plays the master. */
    public int masterAB;
    double[] masterWas; double mFade = -1, abM, abO, abG = 1; final double[] mOut = new double[2];
    /** How late the output is, samples: an export drops as many from its start. */
    public int latency() { return master != null ? Master.LOOK - 1 : 0; }

    /** The end of the chain: the master, or the old curve. Turning the master on or off while it plays (or comparing)
     *  crosses over in 10 ms. */
    void finish(double l, double r, double[] out) {
        double[] m = master;
        double to = m != null && masterAB != 2 ? 1 : 0;
        if (mFade < 0) mFade = to;                         // the first sample: nothing to cross from
        else if (mFade < to) { if (masterSt != null && masterSt.filled()) mFade = Math.min(to, mFade + 1 / (0.01 * SR)); }   // once its look-ahead holds the music, not the silence it began with
        else if (mFade > to) mFade = Math.max(to, mFade - 1 / (0.01 * SR));
        if (m == null && mFade == 0) {
            masterSt = null; masterWas = null;
            inPeak = Math.max(inPeak, Math.max(Math.abs(l), Math.abs(r)));   // pre-limiter level, for the SAT meter
            out[0] = ftanh(l * 1.1) * 0.85;
            out[1] = ftanh(r * 1.1) * 0.85;
            return;
        }
        if (m != null) masterWas = m;
        if (masterSt == null) { masterSt = new Master.State(); abM = abO = 0; abG = 1; }
        masterSt.process(masterWas, l, r, mOut);
        inPeak = Math.max(inPeak, masterSt.inPeak); masterSt.inPeak = 0;   // what reaches the limiter
        double oL = Master.old(l), oR = Master.old(r), gM = 1, gO = 1;
        final double k = 1 / (3.0 * SR);
        abM += (mOut[0] * mOut[0] + mOut[1] * mOut[1] - abM) * k;
        abO += (oL * oL + oR * oR - abO) * k;
        if (masterAB != 0) {
            double q = abM > 1e-9 && abO > 1e-9 ? abM / abO : 1;    // power: over 1, the master is the louder
            abG += (Math.sqrt(q) - abG) * 0.0005;
            gM = Math.min(1, 1 / abG); gO = Math.min(1, abG);
        } else abG = abM > 1e-9 && abO > 1e-9 ? Math.sqrt(abM / abO) : 1;
        out[0] = mOut[0] * gM * mFade + oL * gO * (1 - mFade);
        out[1] = mOut[1] * gM * mFade + oR * gO * (1 - mFade);
    }

    public final HashMap<Clip, Voice> voices = new HashMap<>();
    // sidechain: per-track peak envelope of the previous sample's output
    public final double[] trackEnv = new double[TRACKS], trackAbs = new double[TRACKS];
    public final double[] trackPeak = new double[TRACKS];   // each track's highest sample since whoever meters it last zeroed it (after its fader)
    public static final double DK_ATT = 1 - Math.exp(-1.0 / (0.002 * SR)), DK_REL = 1 - Math.exp(-1.0 / (0.15 * SR));
    public final float[] dlyL = new float[(int) (0.31 * SR)], dlyR = new float[(int) (0.37 * SR)];
    public int dpL, dpR;
    /** The echo and room as the project sets them (Space); null: the fixed ones below. */
    public volatile double[] space;
    public Space.State spaceSt;
    final double[] spaceO = new double[2];
    // reverb: freeverb-lite — 6 damped combs + 2 allpasses per channel,
    // right channel offset for width. Fed by each clip's reverb send.
    public static final int[] COMB = {1116, 1188, 1277, 1356, 1422, 1491};
    public static final int[] ALLP = {556, 441};
    public static final double RV_FB = 0.84, RV_DAMP = 0.3;
    public final float[][] cvL = new float[COMB.length][], cvR = new float[COMB.length][];
    public final float[][] avL = new float[ALLP.length][], avR = new float[ALLP.length][];
    public final int[] cpL = new int[COMB.length], cpR = new int[COMB.length],
                apL = new int[ALLP.length], apR = new int[ALLP.length];
    public final double[] cfL = new double[COMB.length], cfR = new double[COMB.length];
    {
        for (int i = 0; i < COMB.length; i++) { cvL[i] = new float[COMB[i]]; cvR[i] = new float[COMB[i] + 23]; }
        for (int i = 0; i < ALLP.length; i++) { avL[i] = new float[ALLP[i]]; avR[i] = new float[ALLP[i] + 23]; }
    }

    /** One sample of a Karplus-Strong string: a noise burst (one period
     *  long, lowpassed by pick softness) circulates in a fractional delay
     *  line; each pass loses highs (damp) and level (fb). Both strings of
     *  a clip share the write clock; the caller advances v.kp. */
    public double ksString(Voice v, float[] buf, double f, double lt, double k, double fb, double pick) {
        return ksString(v, buf, null, f, lt, k, fb, pick, 0, 0);
    }
    /** The same, with a pick position (beta, a fraction of the string from the bridge: the burst minus itself beta of
     *  a period later, the comb a pick near the bridge leaves; 0 = off, needs exh, a history of the burst) and inj,
     *  a sample fed into the string as it is written (the amp it hears, for `feedback`). Both 0: the old string.
     *  v.rg above 0: the `sustainer` (see the PSpec). */
    public double ksString(Voice v, float[] buf, float[] exh, double f, double lt, double k, double fb, double pick, double beta, double inj) {
        double N = Math.max(2, Math.min(KSN - 3, SR / f));
        double ex = 0;
        if (lt * f < 1.0) {
            if (v.evp > 0) {   // even pick: the burst made whole at the note's start, its harmonics levelled
                float[] pb = buf == v.ks2 ? v.pb2 : v.pb;
                if (pb == null) { pb = evenBurst(v.rng, f, pick, v.evp); if (buf == v.ks2) v.pb2 = pb; else v.pb = pb; }
                int i = (int) (lt * SR + 1e-6);
                ex = i < pb.length ? pb[i] * v.burst : 0;
            } else {
                v.ex += (0.05 + 0.95 * pick) * ((v.rng.nextDouble() * 2 - 1) - v.ex);
                ex = v.ex * v.burst;
            }
        }
        if (beta > 0 && exh != null) {
            exh[v.kp] = (float) ex;
            int d = Math.max(1, (int) (beta * N));
            ex -= exh[(v.kp + KSN - d) % KSN];
        }
        double rp = v.kp - N;
        while (rp < 0) rp += KSN;
        int i0 = (int) rp;
        double fr = rp - i0;
        int i1 = (i0 + 1) % KSN, im = (i0 + KSN - 1) % KSN;
        double a = buf[i0] * (1 - fr) + buf[i1] * fr;        // tap at N
        double b = buf[im] * (1 - fr) + buf[i0] * fr;        // tap at N+1
        double u = (1 - k) * a + k * 0.5 * (a + b);
        if (v.rg > 0) {   // sustainer: a share of what comes round is clipped at the picked level and twice as loud below it,
                          // so the string makes up its own losses and settles there, its top regenerated every trip
            if (lt * f < 3) v.rgPk = Math.max(v.rgPk, Math.abs(u));   // the pick's peak, over the first three trips
            else if (v.rgPk > 1e-6) { double A = RG_A * v.rgPk; u = (1 - v.rg) * u + v.rg * A * ftanh(2 * u / A); }
        }
        double s = ex + fb * u;
        if (inj != 0) s += inj;
        buf[v.kp] = (float) s;
        return s;
    }

    /** `even pick` (2026-12-21): the pick's burst for a string at f, with its harmonics levelled. The burst is one
     *  period of low-passed noise, and what the string keeps of it is the burst's content at each of its harmonics:
     *  a random amount (Rayleigh: one harmonic in ten lands at 1.5 times its fair share or more, one in fifty at 2),
     *  so every note has its own tone, and now and then one harmonic far above its neighbours. Where that falls at
     *  1-3 kHz on a string that rings long it is heard as a whistle through the note, more so after a drive or an amp.
     *  Here each harmonic's level is moved toward what the pick's low-pass would give it on average (amt 1: all the
     *  way, every note the same spectrum; the phases stay the noise's, so notes still differ in shape), the burst's
     *  energy kept. Up to 12 kHz: past it the string's own losses leave nothing to hear. */
    static float[] evenBurst(Random rng, double f, double pick, double amt) {
        double N = Math.max(2, Math.min(KSN - 3, SR / f));
        int M = (int) Math.ceil(N);
        double a = 0.05 + 0.95 * pick, lp = 0;
        double[] e = new double[M];
        for (int i = 0; i < M; i++) { lp += a * ((rng.nextDouble() * 2 - 1) - lp); e[i] = lp; }
        int H = (int) Math.min((N - 1) / 2, 12000 / (SR / N));
        if (H < 1) { float[] o = new float[M]; for (int i = 0; i < M; i++) o[i] = (float) e[i]; return o; }
        double[] xr = new double[H + 1], xi = new double[H + 1], tg = new double[H + 1], cw = new double[H + 1], sw = new double[H + 1];
        for (int pass = 0; pass < 2; pass++) {   // the harmonics of N samples are not quite orthogonal over M: a second pass settles it
            double sx = 0, st = 0;
            for (int h = 1; h <= H; h++) {
                double w = 2 * Math.PI * h / N;
                if (pass == 0) { cw[h] = Math.cos(w); sw[h] = Math.sin(w); tg[h] = a / Math.sqrt(1 - 2 * (1 - a) * cw[h] + (1 - a) * (1 - a)); }
                double c = 1, sn = 0, re = 0, im = 0;
                for (int i = 0; i < M; i++) { re += e[i] * c; im -= e[i] * sn; double c2 = c * cw[h] - sn * sw[h]; sn = sn * cw[h] + c * sw[h]; c = c2; }
                xr[h] = re; xi[h] = im; sx += re * re + im * im; st += tg[h] * tg[h];
            }
            double g = Math.sqrt(sx / st);
            for (int h = 1; h <= H; h++) {
                double mag = Math.sqrt(xr[h] * xr[h] + xi[h] * xi[h]);
                if (mag < 1e-12) continue;
                double k = (Math.pow(g * tg[h] / mag, amt) - 1) * 2 / M, dr = xr[h] * k, di = xi[h] * k;
                double c = 1, sn = 0;
                for (int i = 0; i < M; i++) { e[i] += dr * c - di * sn; double c2 = c * cw[h] - sn * sw[h]; sn = sn * cw[h] + c * sw[h]; c = c2; }
            }
        }
        float[] o = new float[M];
        for (int i = 0; i < M; i++) o[i] = (float) e[i];
        return o;
    }
    /** `sustainer`: the level the string is held at, as a share of the peak its pick left. */
    static final double RG_A = 0.45;
    static final double EVEN_HZ = 82.4069;   // `even ring`'s reference string: the low E
    /** One sample of a pluck clip: its string (or two, `interval`), picked, palm-muted, hearing its amp, or carrying
     *  on the string of the note before it (`legato`). Its own method: source() is near the JIT's size limit. */
    double pluck(Clip c, Voice v, double[] p, double lt, double f0) {
        double damp = p[NCOMMON], sus = p[NCOMMON + 1], pick = p[NCOMMON + 2],
               itv = p[NCOMMON + 3], fbk = p[NCOMMON + 4], beta = p[NCOMMON + 5];
        if (v.legFrom > 0) {   // legato: from the note before's pitch, at once (a hammer-on) or gliding (a slide)
            double gl = 0.25 * p[NCOMMON + 7] * p[NCOMMON + 7];
            if (lt < gl) f0 *= Math.pow(v.legFrom / f0, 1 - lt / gl);
        }
        if (v.hammered) pick *= HAMMER_PICK;   // a fingertip, not a pick
        v.lastF0 = f0;
        double k = 0.05 + 0.95 * damp;      // per-cycle high-freq loss
        double fb = 0.9 + 0.099 * sus;      // overall ring length
        double pm = p[NCOMMON + 6];
        if (pm > 0) { fb *= 1 - 0.3 * pm; k += (1 - k) * 0.5 * pm; }   // palm mute: shorter and darker
        double ev = p[NCOMMON + 8];
        if (ev > 0) {   // even ring: the losses per second of a string at EVEN_HZ, not per pass (see the PSpec)
            if (f0 != v.evF || fb != v.evFbIn || k != v.evKIn || ev != v.evAmt) {
                v.evF = f0; v.evFbIn = fb; v.evKIn = k; v.evAmt = ev;
                double r = Math.pow(EVEN_HZ / f0, ev), a = 0.5 * k;
                v.evFb = Math.pow(fb, r);
                // the loop filter (1 - a) + a z^-1 loses 2a(1 - a)(1 - cos w) of a partial's power each pass: r times that
                v.evK = 1 - Math.sqrt(1 - 4 * Math.min(0.25, r * a * (1 - a)));
            }
            fb = v.evFb; k = v.evK;
        }
        { double sn = p[NCOMMON + 9]; v.rg = 0.25 * sn * sn; }
        v.evp = p[NCOMMON + 10];
        double inj = 0;
        if (fbk > 0.001) {   // the string hears its track's amp (none: nothing), in phase with itself: up to 0.5
                             // the held note sustains as it is; past 0.5 the string hears its octave louder
                             // (to +12 dB at 1) and the note blooms into it, sooner the higher
            double h = ampHeard(c.track, v.take, c.start + lt, SR / f0);
            if (h != 0) inj = 0.02 * Math.min(1, 2 * fbk) * v.fbPeak(2 * f0, 24 * Math.max(0, fbk - 0.5), h);
        }
        if (beta > 0 && v.exh == null) { v.exh = new float[KSN]; v.exh2 = new float[KSN]; }
        double s = ksString(v, v.ks, v.exh, f0, lt, k, fb, pick, beta, inj);
        if (itv != 0)   // second string: summed BEFORE drive, so a
                        // power chord distorts as one (intermodulation)
            s += 0.9 * ksString(v, v.ks2, v.exh2, f0 * Math.pow(2, itv / 12.0) * 1.0012, lt, k, fb, pick, beta, inj * 0.5);
        v.kp = (v.kp + 1) % KSN;
        // DC blocker (~7 Hz): the excitation burst's random DC
        // component would otherwise circulate and bias the drive
        v.dcp += 0.001 * (s - v.dcp);
        return (s - v.dcp) * 0.9;
    }

    // ---- osc (2026-12-19): two band-limited oscillators. A naive saw or pulse jumps between samples and the jump
    // aliases (every harmonic past Nyquist folds back as an unrelated tone: the chiptune edge); polyBLEP rounds each
    // jump over the two samples around it, by where between them it fell. The pulse is a saw minus the same saw
    // `width` of a cycle later, so it carries no DC at any width. The triangle's corners alias 40 dB less than a jump
    // and are left alone.
    /** The polyBLEP residual of a downward jump of 2 at phase 0 (a saw's wrap), for an oscillator at phase ph moving dt a sample. */
    static double blep(double ph, double dt) {
        if (ph < dt) { double t = ph / dt; return t + t - t * t - 1; }
        if (ph > 1 - dt) { double t = (ph - 1) / dt; return t * t + t + t + 1; }
        return 0;
    }
    static double frac(double x) { return x - Math.floor(x); }
    /** A wave at phase ph (0..1), not band-limited: what a hard sync's jump is measured between. */
    static double waveRaw(int w, double ph, double wd) {
        return switch (w) {
            case 0 -> 2 * ph - 1;
            case 1 -> 2 * (ph - frac(ph + wd));
            case 2 -> 1 - 4 * Math.abs(ph - 0.5);
            default -> sinT(ph);
        };
    }
    /** The same, band-limited. */
    public static double wave(int w, double ph, double dt, double wd) {
        return switch (w) {
            case 0 -> 2 * ph - 1 - blep(ph, dt);
            case 1 -> { double q = frac(ph + wd); yield 2 * (ph - q) - blep(ph, dt) + blep(q, dt); }
            case 2 -> 1 - 4 * Math.abs(ph - 0.5);
            default -> sinT(ph);
        };
    }
    /** What wave() rounds just after a hard sync that restarted the wave at phase `off`: an edge (a saw's wrap, a
     *  pulse's two) that lies behind the restart and so was never crossed. pos: the phases moved since it. */
    static double unmade(int w, double q, double dt, double wd, double pos) {
        if (w > 1) return 0;
        double r = q < dt && q >= pos ? blep(q, dt) : 0;
        if (w == 1) { double e = frac(q + wd); if (e < dt && e >= pos) r -= blep(e, dt); }
        return r;
    }
    /** One sample of an osc clip, before the clip's filter. Both oscillators start at one phase (the seed's), so a
     *  note's first cycles are the same shape every time and only `detune` moves them apart. `phase` is added where
     *  oscillator 2 is read, never kept in its own count: a curve can move it, and at 0 nothing changes. */
    public static final int UNI_MAX = 7;
    public void oscVoice(Voice v, double[] p, double lt, double f0, double[] o) {
        if (v.legFrom > 0) {   // legato: from the note before's pitch, at once (a hammer-on) or gliding (a slide)
            double lg = p[NCOMMON + OS_LEG], gl = 0.25 * lg * lg;
            if (lt < gl) f0 *= Math.pow(v.legFrom / f0, 1 - lt / gl);
        }
        v.lastF0 = f0;
        int w1 = (int) Math.round(p[NCOMMON + OS_W1]), w2 = (int) Math.round(p[NCOMMON + OS_W2]);
        double wd = p[NCOMMON + OS_WIDTH], mix = p[NCOMMON + OS_MIX], nz = p[NCOMMON + OS_NOISE];
        boolean sync = p[NCOMMON + OS_SYNC] >= 0.5;
        // unison: the pair of oscillators n times over, spread evenly over +-`spread` cents and across the stereo field
        // (the flattest left, the sharpest right), each copy starting at its own phase. One copy: the pair as it is
        int n = (int) Math.max(1, Math.min(UNI_MAX, Math.round(p[NCOMMON + OS_UNI])));
        double sp = p[NCOMMON + OS_SPREAD];
        double[] ph = v.oph;
        if (ph == null) {   // every copy's two oscillators start in step; the first copy at the seed's phase
            ph = v.oph = new double[2 * UNI_MAX];
            for (int k = 0; k < UNI_MAX; k++) { ph[2 * k] = v.rng.nextDouble(); ph[2 * k + 1] = sync ? 0 : ph[2 * k]; }
        }
        if (n > 1 && (n != v.uN || sp != v.uSp)) {
            v.uN = n; v.uSp = sp;
            if (v.urat == null) v.urat = new double[UNI_MAX];
            for (int k = 0; k < n; k++) v.urat[k] = Math.pow(2, sp * (2.0 * k / (n - 1) - 1) / 1200);
        }
        double oiv = 1;
        if (mix > 0.001) {
            double ia = p[NCOMMON + OS_ITV] + p[NCOMMON + OS_DET] * 0.01;
            if (ia != v.oia) { v.oia = ia; v.oiv = Math.pow(2, ia / 12.0); }
            oiv = v.oiv;
        }
        double off = p[NCOMMON + OS_PHASE] / 360; if (off >= 1) off -= 1;
        double sL = 0, sR = 0;
        for (int k = 0; k < n; k++) {
            int i1 = 2 * k, i2 = i1 + 1;
            double dt1 = Math.min(0.45, (n > 1 ? f0 * v.urat[k] : f0) / SR);
            ph[i1] += dt1;
            boolean wrapped = ph[i1] >= 1;
            if (wrapped) ph[i1] -= 1;
            double a = mix < 0.999 ? wave(w1, ph[i1], dt1, wd) : 0, b = 0;
            if (mix > 0.001) {
                double dt2 = Math.min(0.45, dt1 * oiv);
                if (!sync) {
                    ph[i2] += dt2; if (ph[i2] >= 1) ph[i2] -= 1;
                    b = wave(w2, off == 0 ? ph[i2] : frac(ph[i2] + off), dt2, wd);
                } else {
                    // hard sync: oscillator 2 goes back to phase 0 (or to `phase`) at the instant oscillator 1 wraps. That is a jump from
                    // wherever its wave stood to its start, rounded like any other: this sample if the wrap has just
                    // happened, the one before if it is about to
                    if (wrapped) {
                        double since = ph[i1] / dt1;                             // samples since the wrap, 0..1
                        double at = frac(ph[i2] + dt2 * (1 - since));            // where oscillator 2 stood then
                        double jump = waveRaw(w2, off, wd) - waveRaw(w2, off == 0 ? at : frac(at + off), wd);
                        ph[i2] = dt2 * since;
                        double r = since + since - since * since - 1;
                        // wave() rounds a whole wrap here (a saw's or pulse's fall of 2): that is taken back, the real jump put in
                        if (off == 0) b = wave(w2, ph[i2], dt2, wd) + (w2 <= 1 ? r : 0) + 0.5 * jump * r;
                        else { double q = frac(ph[i2] + off); b = wave(w2, q, dt2, wd) + unmade(w2, q, dt2, wd, ph[i2]) + 0.5 * jump * r; }
                    } else {
                        ph[i2] += dt2; if (ph[i2] >= 1) ph[i2] -= 1;
                        b = wave(w2, off == 0 ? ph[i2] : frac(ph[i2] + off), dt2, wd);
                        if (ph[i1] > 1 - dt1) {
                            double t = (ph[i1] - 1) / dt1;                       // -1..0: samples until the wrap
                            double at = frac(ph[i2] - dt2 * t);
                            double jump = waveRaw(w2, off, wd) - waveRaw(w2, off == 0 ? at : frac(at + off), wd);
                            b += 0.5 * jump * (t * t + t + t + 1);
                        }
                    }
                }
            }
            double s = a * (1 - mix) + b * mix;
            if (n == 1) { sL = s; sR = s; }
            else { double pan = 0.7 * (2.0 * k / (n - 1) - 1); sL += pan <= 0 ? s : s * (1 - pan); sR += pan >= 0 ? s : s * (1 + pan); }
        }
        if (n > 1) { double g = 1 / Math.sqrt(n); sL *= g; sR *= g; }   // copies at their own phases add in power: as loud as one
        if (nz > 0.001) { double z = nz * (v.rng.nextDouble() * 2 - 1); sL += z; sR += z; }
        o[0] = sL * 0.6; o[1] = sR * 0.6;
    }

    // ---- legato (2026-12-15): a pluck clip with `legato` takes over the string of the pluck before it on its track
    // (the latest-starting one sounding, if this one starts before it ends or within 50 ms after): the string's state
    // is copied over, the new note isn't picked (a hammer-on is a light tap, a slide no tap at all), its pitch moves
    // there from the old note's (at once, or over 0.25 * legato^2 s), and the old note is cut in 6 ms. Its handover
    // happens on its first sample, so a block holding one renders sample by sample (renderBlock), and both paths agree.
    static final int P_LEGATO_OFF = 7;   // NCOMMON + 7: the pluck's `legato`
    final Clip[][] lastPluck = new Clip[2][TRACKS];
    final Voice[][] lastPluckV = new Voice[2][TRACKS];
    /** Keeps each track's (and take's) latest-starting sounding pluck, for a legato note after it to find.
     *  A kept pluck that starts after now is left from before a seek back (or a loop's wrap): it is forgotten, or no
     *  note before it would ever be kept again, and every legato note up to it would be picked afresh (the lab's
     *  second pass over a phrase then played differently from its first, and from the export). */
    void notePluck(Clip c, Voice v) {
        int tk = v.take, tr = c.track;
        Clip q = lastPluck[tk][tr];
        if (q == null || q == c || c.start >= q.start || t < q.start) { lastPluck[tk][tr] = c; lastPluckV[tk][tr] = v; }
    }
    static boolean legatoNote(Clip c) { return c.type == PLUCK ? c.p[NCOMMON + P_LEGATO_OFF] > 0 : c.type == OSC && c.p[NCOMMON + OS_LEG] > 0; }
    /** The clip types a legato note can carry on from (and be): a pluck's string, an osc's oscillators. */
    static boolean legatoType(int type) { return type == PLUCK || type == OSC; }
    /** How long an osc note sounds past its end when a legato note takes it over (holdRel): the two always overlap,
     *  whatever a file's four decimals did to their times, so the handover is a crossfade and never a hole. */
    public static final double LEG_TAIL = 0.006;
    /** True when an osc legato note follows osc note c on its track closely enough to take it over (it starts during
     *  c, or within 5 ms of its end). Asked once, when c's voice is made. */
    static boolean legatoNext(List<Clip> cs, Clip c) {
        if (c.type != OSC) return false;
        for (int i = 0; i < cs.size(); i++) {
            Clip s = cs.get(i);
            if (s != c && s.type == OSC && s.track == c.track && s.start > c.start && s.start <= c.end() + 0.005 && legatoNote(s)) return true;
        }
        return false;
    }
    static double tailOf(Clip c) { return c.type == OSC ? LEG_TAIL : 0; }
    Voice voiceOf(List<Clip> cs, Clip c) {
        Voice v = voices.get(c);
        if (v == null) { v = new Voice(c); v.holdRel = legatoNext(cs, c); voices.put(c, v); }
        return v;
    }
    /** A legato note's first sample: take over the string before it, if there is one. */
    void legatoStart(Clip c, Voice v) {
        v.legChecked = true;
        if (!legatoNote(c)) return;
        int tk = v.take, tr = c.track;
        Clip q = lastPluck[tk][tr]; Voice qv = lastPluckV[tk][tr];
        if (c.legPrev != null) { q = c.legPrev; qv = tk == 0 ? voices.get(q) : voices2.get(q); }   // a guitarist's: the note on its string, whatever else the track plays
        else if (c.type == OSC && (q == null || q.start >= c.start || !c.name.equals(q.name))) {   // a layered sound: each layer from its own
            Clip own = ownBefore(c, tk == 0 ? voices : voices2);
            if (own != null) { q = own; qv = (tk == 0 ? voices : voices2).get(own); }
        }
        if (q == null || q == c || qv == null || q.type != c.type || q.start >= c.start || c.start > q.end() + 0.05) return;
        if (c.type == OSC) {   // the oscillators run on; the envelopes' clock too; the two notes cross over 6 ms where they overlap
            if (qv.oph == null) return;
            v.legFrom = qv.lastF0;
            double qEnd = q.end() + (qv.holdRel ? LEG_TAIL : 0);
            if (qEnd <= c.start || qv.cutT >= 0) return;   // that note is over (or taken already): a new attack, the pitch still from there
            v.oph = qv.oph.clone();
            v.legAge = c.start - q.start + qv.legAge;
            v.legFade = true; qv.cutT = c.start;
            return;
        }
        if (qv.ks == null) return;
        v.ks = qv.ks.clone(); v.ks2 = qv.ks2.clone(); v.kp = qv.kp; v.dcp = qv.dcp;
        v.ex = 0;
        v.burst = c.p[NCOMMON + P_LEGATO_OFF] < 0.4 ? hammer(c, qv) : 0;
        v.hammered = v.burst > 0;
        v.legFrom = qv.lastF0;
        qv.cutT = c.start;
    }

    /** The osc note of the same instrument before c on its track, still sounding (or over within 50 ms); null: none.
     *  A track remembers one latest note (lastPluck), but a layered sound plays several at once: until 2026-12-22 its
     *  first layer took over whichever layer came last and the others started afresh, so a slide jumped, with a new
     *  attack. Of several (a chord) the latest, then one nobody has taken yet, then the nearest in pitch. */
    static Clip ownBefore(Clip c, HashMap<Clip, Voice> vs) {
        Clip b = null; boolean bFree = false; double bd = 0;
        for (Map.Entry<Clip, Voice> e : vs.entrySet()) {
            Clip q = e.getKey();
            if (q == c || q.type != c.type || q.track != c.track || q.start >= c.start || c.start > q.end() + 0.05 || !c.name.equals(q.name)) continue;
            boolean free = e.getValue().cutT < 0;
            double d = Math.abs(q.p[P_PITCH] - c.p[P_PITCH]);
            int o = b == null ? 1 : Double.compare(q.start, b.start);
            if (o == 0) o = Boolean.compare(free, bFree);
            if (o == 0) o = Double.compare(bd, d);
            if (o == 0) o = Long.compare(q.seed, b.seed);   // the map has no order of its own: the same pick every time
            if (o > 0) { b = q; bFree = free; bd = d; }
        }
        return b;
    }

    /** How hard a hammered-on note strikes its string (2026-12-20). A hammer-on was a tap of 0.12 of a pick on
     *  whatever the string still held, so a legato run was one string dying away: with `sustain` 0.9 each hammered
     *  note began 8 dB under a picked one and the run lost 2-3 dB a note more (an amp's gate and a soft mix did the
     *  rest: the line vanished). A finger landing on a string sets it going by itself: the hammer now makes up what the
     *  string lacks of HAMMER_LEVEL of a pick's level, with a fingertip's duller strike (HAMMER_PICK of the `pick`),
     *  so it still has no pick click. A string ringing above that level is carried on as before. */
    static final double HAMMER_LEVEL = 0.6, HAMMER_PICK = 0.25;
    /** About the peak a full pick's burst leaves in the string: its noise through the pick's low-pass (ksString). */
    static double pickPeak(double pick) { double a = 0.05 + 0.95 * pick; return 2.5 * Math.sqrt(a / (2 - a) / 3); }
    static double hammer(Clip c, Voice qv) {
        int n = (int) Math.min(KSN - 1, Math.max(2, SR / Math.max(20, qv.lastF0)));
        double pk = 0;
        for (int i = 1; i <= n; i++) pk = Math.max(pk, Math.abs(qv.ks[(qv.kp - i + KSN) % KSN]));
        double pick = c.p[NCOMMON + 2];
        return Math.max(0, HAMMER_LEVEL * pickPeak(pick) - pk) / pickPeak(pick * HAMMER_PICK);
    }

    // ---- double-tracking (2026-12-15): an amp's `double` plays every clip on its track twice, as a second take: its
    // own seed (its own pick noise), 3..12 ms late (legato notes: 3 ms, so a phrase stays glued), detuned a few cents,
    // through a second amp, the two panned apart by `double`. The second take of clip c is its twin, a clip sharing
    // c's params (edits reach it) whose voice lives here (voices2), as the lab's voice pruning never sees it.
    final HashMap<Clip, Clip> twins = new HashMap<>();
    final HashMap<Clip, Voice> voices2 = new HashMap<>();
    public final Amp.State[] ampSt2 = new Amp.State[TRACKS];
    final double[] bus2 = new double[6 * TRACKS];
    boolean anyDouble(double[][] a) {
        if (a == null) return false;
        for (double[] p : a) if (p != null && p[Amp.DOUBLE] > 0) return true;
        return false;
    }
    static double twinHash(long seed, int salt) {
        long z = seed * 0x9E3779B97F4A7C15L + salt * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L; z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL; z ^= z >>> 31;
        return (z >>> 11) / (double) (1L << 53);
    }
    /** Clip c's second take, kept in step with c. */
    Clip twin(Clip c) {
        Clip s = twins.get(c);
        if (s == null) { s = new Clip(c.name, c.type, c.track, c.start, c.dur, c.seed ^ 0x5DEECE66DL); twins.put(c, s); }
        double off = legatoNote(c) ? 0.003 : 0.003 + 0.009 * twinHash(c.seed, 1);
        s.start = c.start + off; s.dur = c.dur; s.track = c.track; s.type = c.type; s.p = c.p; s.mod = c.mod;
        s.curves = c.curves; s.lanes = c.lanes; s.file = c.file; s.keyed = c.keyed; s.pa = c.pa;
        s.paFloor = c.paFloor; s.paMin = c.paMin;
        s.legPrev = c.legPrev != null ? twins.get(c.legPrev) : null;   // the second take hammers on from its own take's note
        return s;
    }
    Voice twinVoice(Clip s, Clip c, List<Clip> cs) {
        Voice v = voices2.get(s);
        if (v == null) { v = new Voice(s); v.take = 1; v.tune = (twinHash(c.seed, 2) * 2 - 1) * 0.06; v.holdRel = legatoNext(cs, c); voices2.put(s, v); }
        return v;
    }
    /** Where the clock stood after the last sample rendered. Whoever owns the engine seeks by setting t and clearing
     *  voices; the second takes live here, so a seek is noticed here: t is not where rendering left it. Until
     *  2026-12-21 a second take only went by pruneTwins, which keeps one that is sounding (or starts within 50 ms):
     *  playing a chord again from its start (or looping from it) found the old take, its string still ringing and its
     *  noise generator moved on, and picked it again on top: the doubled side sounded different on every pass. */
    double tSeen = Double.NaN;
    void seekCheck() {
        if (t != tSeen) { voices2.clear(); twins.clear(); tSeen = t; }
    }
    /** Forgets the twins the engine is past or before, as the lab forgets voices. */
    void pruneTwins(double time) {
        if (twins.isEmpty()) return;
        twins.entrySet().removeIf(en -> {
            Clip s = en.getValue();
            boolean gone = time < s.start - 0.05 || time >= s.end() + 0.05;
            if (gone) voices2.remove(s);
            return gone;
        });
    }

    // ---- track amps (2026-12-14, see Amp): null = none anywhere, and then nothing below runs
    /** Each track's amp settings, null where a track has none. Shared with whoever owns the project (the lab edits
     *  them live); this engine keeps its own amp states. */
    public double[][] amps;
    public final Amp.State[] ampSt = new Amp.State[TRACKS];
    final double[] bus = new double[6 * TRACKS], ampO = new double[2], ampR = new double[2];
    boolean anyAmp() {
        double[][] a = amps;
        if (a == null) return false;
        for (double[] p : a) if (p != null) return true;
        return false;
    }
    /** Track faders on amped tracks come after the amp (2026-12-18), as on a mixing desk: before, a fader scaled the
     *  clips going in, so it drove the amp instead of setting the track's volume (a saturated amp gave back the same
     *  level whatever the fader; a clean one got quieter and cleaner). The clips of an amped track now go in at their
     *  own level and runAmps scales the amp's output, sends included. Tracks without an amp are as before. */
    double[] tvolOut;
    final double[] tvolPre = new double[TRACKS];
    double[] preFader(double[] tvol, boolean[] bo) {
        tvolOut = tvol;
        if (tvol == null || bo == null) return tvol;
        for (int tr = 0; tr < TRACKS; tr++) tvolPre[tr] = bo[tr] ? 1 : tvol[tr];
        return tvolPre;
    }
    // ---- track compressors (2026-12-19, see Comp): null = none anywhere. A track with an amp or a compressor is
    // summed into its bus first; the compressor works on the bus, before the amp if there is one
    public double[][] comps;
    /** Each track's equaliser (Eq), null = none anywhere: after its compressor and amp, before its fader. */
    public double[][] eqs;
    public final Eq.State[] eqSt = new Eq.State[TRACKS];
    void eq(int tr, double[] p, double[] x, int at, int chans) {
        Eq.State s = eqSt[tr];
        if (s == null) s = eqSt[tr] = new Eq.State();
        s.process(p, x, at, chans);
    }
    /** Fader lanes by track (2026-12-20, Curve.faders): null = none anywhere. A track with one is summed into its bus
     *  like an amped one, and the lane scales what leaves the track, after its compressor and amp. */
    public Curve.Lane[][] faders;
    static double faderAt(Curve.Lane[][] fl, int tr, double time) {
        if (fl == null || fl[tr] == null) return 1;
        double g = 1;
        for (Curve.Lane l : fl[tr]) g *= l.faderAt(time);
        return g;
    }
    public final Comp.State[] compSt = new Comp.State[TRACKS], compSt2 = new Comp.State[TRACKS];
    final boolean[] busOn = new boolean[TRACKS];
    /** Which tracks are summed into a bus (an amp, a compressor); null when none is. */
    boolean[] buses() {
        double[][] a = amps, k = comps, q = eqs; Curve.Lane[][] fl = faders;
        if (a == null && k == null && fl == null && q == null) return null;
        boolean any = false;
        for (int tr = 0; tr < TRACKS; tr++) { busOn[tr] = a != null && a[tr] != null || k != null && k[tr] != null || q != null && q[tr] != null || fl != null && fl[tr] != null; any |= busOn[tr]; }
        return any ? busOn : null;
    }

    /** Runs every amped track's bus through its amp, into acc (mix L/R, echo L/R, room L/R). time: this sample's. */
    void runAmps(double time, double[] acc) {
        double[][] a = amps, ks = comps, qs = eqs; Curve.Lane[][] fl = faders;
        long n = Math.round(time * SR);
        for (int tr = 0; tr < TRACKS; tr++) {
            double[] p = a != null ? a[tr] : null, kp = ks != null ? ks[tr] : null, qp = qs != null ? qs[tr] : null;
            if (p == null && kp == null && qp == null && (fl == null || fl[tr] == null)) continue;
            int b = 6 * tr;
            double fd = faderAt(fl, tr, time);
            if (kp != null) {   // the compressor: the bus and its sends, turned down and up together
                Comp.State cs = compSt[tr];
                if (cs == null) cs = compSt[tr] = new Comp.State();
                double g = cs.gain(kp, bus[b], bus[b + 1]);
                for (int i = 0; i < 6; i++) bus[b + i] *= g;
                if (p != null && p[Amp.DOUBLE] > 0) {   // a doubled track's second take has its own
                    Comp.State c2 = compSt2[tr];
                    if (c2 == null) c2 = compSt2[tr] = new Comp.State();
                    double g2 = c2.gain(kp, bus2[b], bus2[b + 1]);
                    for (int i = 0; i < 6; i++) bus2[b + i] *= g2;
                }
            }
            if (p == null) {   // no amp: the compressed bus is the track
                if (qp != null) eq(tr, qp, bus, b, 6);
                double f = (tvolOut != null ? tvolOut[tr] : 1) * fd;
                for (int i = 0; i < 6; i++) acc[i] += bus[b + i] * f;
                trackAbs[tr] = Math.max(trackAbs[tr], Math.max(Math.abs(bus[b] * f), Math.abs(bus[b + 1] * f)));
                for (int i = 0; i < 6; i++) bus[b + i] = 0;
                continue;
            }
            Amp.State st = ampSt[tr];
            if (st == null) st = ampSt[tr] = new Amp.State();
            st.process(p, bus[b], bus[b + 1], n, ampO);
            st.sends(bus[b], bus[b + 1], bus[b + 2], bus[b + 3], bus[b + 4], bus[b + 5], ampR);
            double oL = ampO[0], oR = ampO[1], rE = ampR[0], rV = ampR[1];
            double w = p[Amp.DOUBLE];
            if (w > 0) {   // doubled: take 1 to the left, take 2 to the right, `double` apart; as loud as one take whatever the width
                Amp.State s2 = ampSt2[tr];
                if (s2 == null) s2 = ampSt2[tr] = new Amp.State();
                s2.process(p, bus2[b], bus2[b + 1], n, ampO);
                s2.sends(bus2[b], bus2[b + 1], bus2[b + 2], bus2[b + 3], bus2[b + 4], bus2[b + 5], ampR);
                double y1 = 0.5 * (oL + oR), y2 = 0.5 * (ampO[0] + ampO[1]), g = 1 / Math.sqrt(1 + (1 - w) * (1 - w));
                oL = g * (y1 + y2 * (1 - w)); oR = g * (y1 * (1 - w) + y2);
                rE = 0.5 * (rE + ampR[0]); rV = 0.5 * (rV + ampR[1]);
                for (int i = 0; i < 6; i++) bus2[b + i] = 0;
            }
            if (qp != null) { ampO[0] = oL; ampO[1] = oR; eq(tr, qp, ampO, 0, 2); oL = ampO[0]; oR = ampO[1]; }   // the sends below take what it leaves
            if (tvolOut != null) { oL *= tvolOut[tr]; oR *= tvolOut[tr]; }   // the fader, after the amp
            if (fd != 1) { oL *= fd; oR *= fd; }                             // and its lanes
            acc[0] += oL; acc[1] += oR;
            acc[2] += oL * rE; acc[3] += oR * rE;
            acc[4] += oL * rV; acc[5] += oR * rV;
            trackAbs[tr] = Math.max(trackAbs[tr], Math.max(Math.abs(oL), Math.abs(oR)));
            for (int i = 0; i < 6; i++) bus[b + i] = 0;
        }
    }
    final double[] acc = new double[6];
    int pruneN;
    /** What a string of the given period (samples) on track tr hears of its amp at global time t; 0 with no amp there.
     *  It hears it a whole number of its periods back, counting the amp's own latency (Amp.LAT), at least FB_D
     *  samples: every partial of the note arrives in phase, so the note itself sustains. (A fixed distance picks one
     *  partial to grow instead, the one whose phase it happens to suit, as standing at one spot from a real amp does:
     *  a note held at 12 ms bloomed to its octave and sixth harmonic in half a second, whatever it was.) */
    double ampHeard(int tr, int take, double t, double period) {
        double[][] a = amps;
        if (a == null || a[tr] == null) return 0;
        Amp.State st = take == 1 ? ampSt2[tr] : ampSt[tr];
        if (st == null) return 0;
        double d = Math.ceil((Amp.FB_D + Amp.LAT) / period) * period - Amp.LAT;
        double pos = Math.round(t * SR) - d;
        long i0 = (long) Math.floor(pos);
        double fr = pos - i0;
        float[] fb = st.fb;
        return fb[(int) Math.floorMod(i0, (long) Amp.FB_N)] * (1 - fr) + fb[(int) Math.floorMod(i0 + 1, (long) Amp.FB_N)] * fr;
    }

    public final double[] o1 = new double[6];
    /** Render one sample of the mix into out[0..1] and advance time. */
    public void render(List<Clip> cs, Clip solo, boolean[] mute, double[] tvol, double[] out) {
        seekCheck();
        double mixL = 0, mixR = 0, sendL = 0, sendR = 0, rvInL = 0, rvInR = 0;
        double[][] am = anyAmp() ? amps : null;
        boolean[] bo = buses();
        tvol = preFader(tvol, bo);
        for (int ci = 0; ci < cs.size(); ci++) {
            Clip c = cs.get(ci);
            if (solo != null ? c != solo : (mute != null && mute[c.track])) continue;
            double lt = t - c.start;
            if (lt < 0 || lt >= c.dur + tailOf(c)) continue;
            Voice v = voiceOf(scan != null ? scan : cs, c);
            if (lt >= c.dur && !v.holdRel) continue;
            if (!clipSample(c, v, lt, tvol, o1)) continue;
            if (legatoType(c.type)) notePluck(c, v);
            double sL = o1[0], sR = o1[1];
            if (bo != null && bo[c.track]) { int b = 6 * c.track; for (int i = 0; i < 6; i++) bus[b + i] += o1[i]; continue; }
            trackAbs[c.track] = Math.max(trackAbs[c.track], Math.max(Math.abs(sL), Math.abs(sR)));
            mixL += sL; mixR += sR; sendL += o1[2]; sendR += o1[3]; rvInL += o1[4]; rvInR += o1[5];
        }
        if (am != null && anyDouble(am)) {   // the second takes, after every first take (as renderBlock orders them)
            if ((++pruneN & 255) == 0) pruneTwins(t);
            for (int ci = 0; ci < cs.size(); ci++) {
                Clip c = cs.get(ci);
                if (solo != null ? c != solo : (mute != null && mute[c.track])) continue;
                double[] ap = am[c.track];
                if (ap == null || ap[Amp.DOUBLE] <= 0) continue;
                if (t < c.start || t >= c.end() + 0.013 + LEG_TAIL) continue;
                Clip tw = twin(c);
                double lt = t - tw.start;
                if (lt < 0 || lt >= tw.dur + tailOf(tw)) continue;
                Voice v = twinVoice(tw, c, scan != null ? scan : cs);
                if (lt >= tw.dur && !v.holdRel) continue;
                if (!clipSample(tw, v, lt, tvol, o1)) continue;
                if (legatoType(tw.type)) notePluck(tw, v);
                int b = 6 * c.track; for (int i = 0; i < 6; i++) bus2[b + i] += o1[i];
            }
        }
        if (bo != null) {
            java.util.Arrays.fill(acc, 0);
            runAmps(t, acc);
            mixL += acc[0]; mixR += acc[1]; sendL += acc[2]; sendR += acc[3]; rvInL += acc[4]; rvInR += acc[5];
        }
        post(mixL, mixR, sendL, sendR, rvInL, rvInR, out);
    }

    /** Renders n samples of the mix into outL / outR. With several clips and no sidechain in play (the
     *  duck couples clips within a sample), every clip's block is rendered on its own thread and the
     *  per-sample mix, sends and effects run afterwards in clip order, so the output is bit-identical
     *  to the sample-by-sample path; otherwise it falls back to that path. */
    public void renderBlock(List<Clip> cs, Clip solo, boolean[] mute, double[] tvol, double[] outL, double[] outR, int n) {
        seekCheck();
        boolean duck = false; int live = 0;
        for (Clip c : cs) {
            if (solo != null ? c != solo : (mute != null && mute[c.track])) continue;
            live++;
            int di = c.p.length - N_TAIL + 9;
            if (c.p[di] + (c.mod != null ? c.mod[di] : 0) > 0.005) duck = true;
        }
        double[][] am = anyAmp() ? amps : null;
        if (am != null && n > Amp.FB_D) duck = true;   // a string hearing its amp must not read ahead of what is written
        double tEnd = t + n / (double) SR;
        boolean dbl = am != null && anyDouble(am);
        if (!duck) for (Clip c : cs) {   // a legato note starting here takes over another's string on its first sample
            if (!legatoNote(c) || c.start >= tEnd + 0.013 || c.end() <= t) continue;
            if (solo != null ? c != solo : (mute != null && mute[c.track])) continue;
            Voice v = voices.get(c);
            if (v == null || !v.legChecked) { duck = true; break; }
            if (dbl && am[c.track] != null && am[c.track][Amp.DOUBLE] > 0) {
                Clip tw = twins.get(c); Voice v2 = tw != null ? voices2.get(tw) : null;
                if (v2 == null || !v2.legChecked) { duck = true; break; }
            }
        }
        if (duck || live < 2 || POOL_N < 2) {
            // Sample by sample, but only over the clips that can sound in this block (2026-12-19): render() walks its
            // whole list every sample, and a solo preview in a 4400-clip project (one live clip, so always this path)
            // cost 1.0-1.3 cores for one note and stuttered, where the full mix, in parallel blocks, cost 0.2. The
            // same clips in the same order, so the output is the same to the bit. 20 ms past a clip's end: a doubled
            // track's second take and a legato handover's tail still sound there.
            near.clear();
            for (int i = 0; i < cs.size(); i++) {
                Clip c = cs.get(i);
                if (solo != null && c != solo) continue;
                if (c.start >= tEnd + 1e-6 || c.end() + 0.02 <= t) continue;
                near.add(c);
            }
            scan = cs;   // what follows a note (legatoNext) is still looked for in the whole list
            for (int i = 0; i < n; i++) { render(near, solo, mute, tvol, o1); outL[i] = o1[0]; outR[i] = o1[1]; }
            scan = null;
            return;
        }
        boolean[] bo = buses();
        double[] pf = preFader(tvol, bo);
        final double[] tvc = pf == null ? null : pf.clone();   // the clips' faders (the threads share it)
        if (ts == null || ts.length < n + 1) ts = new double[n + 1];
        ts[0] = t;
        for (int i = 0; i < n; i++) ts[i + 1] = ts[i] + 1.0 / SR;   // the same accumulation post() does
        final ArrayList<Clip> act = new ArrayList<>();
        final ArrayList<Voice> actV = new ArrayList<>();
        for (Clip c : cs) {
            if (solo != null ? c != solo : (mute != null && mute[c.track])) continue;
            if (c.start >= ts[n] || c.end() + tailOf(c) <= ts[0]) continue;
            Voice v = voiceOf(cs, c);
            if (c.end() <= ts[0] && !v.holdRel) continue;
            act.add(c); actV.add(v);
        }
        int firstTwin = act.size();
        if (dbl) {   // second takes after every first take, as render() orders them
            pruneTwins(t);
            for (Clip c : cs) {
                if (solo != null ? c != solo : (mute != null && mute[c.track])) continue;
                double[] ap = am[c.track];
                if (ap == null || ap[Amp.DOUBLE] <= 0) continue;
                if (c.start >= ts[n] || c.end() + 0.013 + LEG_TAIL <= ts[0]) continue;
                Clip tw = twin(c);
                if (tw.start >= ts[n] || tw.end() + tailOf(tw) <= ts[0]) continue;
                Voice v2 = twinVoice(tw, c, cs);
                if (tw.end() <= ts[0] && !v2.holdRel) continue;
                act.add(tw); actV.add(v2);
            }
        }
        int m = act.size();
        if (cbuf == null || cbuf.length < m || cbuf[0].length < 6 * n) { cbuf = new double[Math.max(m, 8)][6 * n]; cact = new boolean[Math.max(m, 8)][n]; }
        ArrayList<java.util.concurrent.Callable<Void>> tasks = new ArrayList<>(m);
        final int nn = n;
        for (int ci = 0; ci < m; ci++) {
            final int k = ci; final Clip c = act.get(ci); final Voice v = actV.get(ci);
            final double[] buf = cbuf[k]; final boolean[] on = cact[k];
            tasks.add(() -> {
                double[] o = new double[6];
                for (int i = 0; i < nn; i++) {
                    double lt = ts[i] - c.start;
                    if (lt < 0 || lt >= c.dur + (v.holdRel ? LEG_TAIL : 0) || !clipSample(c, v, lt, tvc, o)) { on[i] = false; continue; }
                    on[i] = true;
                    System.arraycopy(o, 0, buf, 6 * i, 6);
                }
                return null;
            });
        }
        try { for (var f : POOL.invokeAll(tasks)) f.get(); }
        catch (Exception e) { throw new RuntimeException(e); }
        double[] o = new double[2];
        for (int i = 0; i < n; i++) {
            double mixL = 0, mixR = 0, sendL = 0, sendR = 0, rvInL = 0, rvInR = 0;
            for (int ci = 0; ci < m; ci++) {
                if (!cact[ci][i]) continue;
                double[] b = cbuf[ci]; int j = 6 * i;
                double sL = b[j], sR = b[j + 1];
                Clip ac = act.get(ci);
                int tr = ac.track;
                if (legatoType(ac.type)) notePluck(ac, actV.get(ci));
                if (ci >= firstTwin) { int q = 6 * tr; for (int x = 0; x < 6; x++) bus2[q + x] += b[j + x]; continue; }
                if (bo != null && bo[tr]) { int q = 6 * tr; for (int x = 0; x < 6; x++) bus[q + x] += b[j + x]; continue; }
                trackAbs[tr] = Math.max(trackAbs[tr], Math.max(Math.abs(sL), Math.abs(sR)));
                mixL += sL; mixR += sR; sendL += b[j + 2]; sendR += b[j + 3]; rvInL += b[j + 4]; rvInR += b[j + 5];
            }
            if (bo != null) {
                java.util.Arrays.fill(acc, 0);
                runAmps(ts[i], acc);
                mixL += acc[0]; mixR += acc[1]; sendL += acc[2]; sendR += acc[3]; rvInL += acc[4]; rvInR += acc[5];
            }
            post(mixL, mixR, sendL, sendR, rvInL, rvInR, o);
            outL[i] = o[0]; outR[i] = o[1];
        }
    }
    public double[] ts; public double[][] cbuf; public boolean[][] cact;
    final ArrayList<Clip> near = new ArrayList<>();
    List<Clip> scan;

    /** Pays a set of clips' first-use costs before anyone hears them: loads their partials analyses and recordings, and
     *  renders a copy of each through the live-modulation path for `seconds` in a throwaway engine, alone and then all
     *  together, audible, then faded to silence, then back (a layer going quiet takes its own branch, and a branch
     *  the JIT has never seen costs a recompile the first time it is taken), so every clip type's path is compiled. Blocking and CPU-heavy for a moment:
     *  call it off the audio thread when a family loads. Without it the first lock of a session stalls the audio thread
     *  while each path runs interpreted, and each analysis loads only when its layer first sounds. */
    static void primeLevel(Clip c, int i, int n) { c.mod[P_LEVEL] = i >= n / 2 && i < 3 * n / 4 ? -c.p[P_LEVEL] : 0; }   // audible, silent for a quarter, audible
    public static void prime(java.util.Collection<Clip> clips, double seconds) {
        ArrayList<Clip> cs = new ArrayList<>();
        for (Clip src : clips) {
            if (src.type == PARTIALS && src.file != null) Partials.partials(src, true);
            if (sampled(src)) Samples.sample(src.file);
            Clip c = copyClip(src);
            c.start = 0; c.dur = seconds; c.id = null; c.on = ON_NONE; c.lmute = false;
            if (c.p[P_LEVEL] < 0.01) c.p[P_LEVEL] = 0.5;
            c.mod = new double[c.p.length];
            cs.add(c);
        }
        int n = (int) (seconds * SR);
        double[] l = new double[BLOCK], r = new double[BLOCK];
        for (Clip c : cs) {   // one at a time: the sequential path
            Engine e = new Engine();
            for (int i = 0; i < n; i += BLOCK) { primeLevel(c, i, n); e.renderBlock(List.of(c), null, null, null, l, r, Math.min(BLOCK, n - i)); }
        }
        Engine e = new Engine();   // all together: the parallel path
        for (int i = 0; i < n; i += BLOCK) { for (Clip c : cs) primeLevel(c, i, n); e.renderBlock(cs, null, null, null, l, r, Math.min(BLOCK, n - i)); }
    }
    public static final int POOL_N = Math.max(1, Math.min(8, Runtime.getRuntime().availableProcessors()));
    public static final java.util.concurrent.ExecutorService POOL = java.util.concurrent.Executors.newFixedThreadPool(POOL_N, r -> {
        Thread th = new Thread(r, "engine-worker"); th.setDaemon(true); th.setPriority(Thread.MAX_PRIORITY - 1); return th; });

    /** One sample of one clip: its stereo output and its echo / reverb sends into o[0..5]. False when it is silent. */
    public boolean clipSample(Clip c, Voice v, double lt, double[] tvol, double[] o) {
            if (!v.legChecked && legatoType(c.type)) legatoStart(c, v);
            double[] p = c.mod != null ? v.effective(c) : c.p;
            double cvol = 1;
            Curve[] cv = c.curves; Curve.Lane[] ln = c.lanes;
            if (cv != null || ln != null) {   // control curves: only the clips that carry one pay for them
                if (c.mod != null && p[P_LEVEL] < 1e-4) return false;   // a live layer waiting silent: its other params are not tracked, nothing to curve
                p = v.curved(c, p, cv, ln, lt);
                cvol = v.cvol;
            }
            if (p[P_LEVEL] < 1e-4) return false;   // silent (a bench layer waiting for its cue): costs nothing
            double prog = lt / c.dur;
            int lb = p.length - N_TAIL;
            double kp = (c.keyed & KEY_PITCH) != 0 ? key : 0, ku = (c.keyed & KEY_FILTER) != 0 ? key * KEY_U : 0;
            double env = 1;
            double et = v.legAge > 0 ? lt + v.legAge : lt;   // an osc legato note: the attack and the decays carry on from the note before
            if (p[P_ATT] > 1e-4) env = Math.min(1, et / p[P_ATT]);
            double atk = env;   // the attack ramp alone, for the mod envelope
            if (p[P_REL] > 1e-4 && !v.holdRel) env = Math.min(env, (c.dur - lt) / p[P_REL]);
            if (env <= 0) return false;
            // decay stage: after the attack the level falls toward `sus level`; the release ramp then fades from there
            double envDec = p[lb + 17];
            if (envDec > 1e-4) {
                double past = et - Math.max(0, p[P_ATT]);
                if (past > 0) { double sus = p[lb + 18]; env *= sus + (1 - sus) * Math.exp(-past / envDec); }
            }
            double curve = p[lb + 5];
            if (curve != 0) env = Math.pow(env, Math.pow(8, curve));
            // the mod envelope (env>cut, env>fm): the level's envelope, or with `mod decay` its own faster fall from the attack
            double mdec = p[lb + 21], menv = env;
            if (mdec > 1e-4) menv = atk * Math.exp(-Math.max(0, et - Math.max(0, p[P_ATT])) / mdec);
            // per-clip LFO: phase runs in clip-local time; random shape is
            // hashed from the cycle count + seed so renders stay deterministic
            double lfo = 0, lfoAmp = p[lb + 3];
            if (p[lb + 1] != 0 || p[lb + 2] != 0 || lfoAmp != 0 || p[lb + 7] > 0.005) {
                // the LFO's phase: parked / steered by `lfo pos` when set; else an accumulated angle for live clips (a moving
                // rate glides) and the closed form for timeline clips (old renders stay byte-identical)
                double lpos = p[lb + 15], cyc;
                if (lpos >= 0) cyc = Math.min(1, lpos);
                else if (c.mod != null) { v.lfoAng += p[lb] / SR; cyc = v.lfoAng; }
                else cyc = lt * p[lb];
                double frac = cyc - Math.floor(cyc);
                lfo = switch ((int) Math.round(p[lb + 4])) {
                    case 1 -> 1 - 4 * Math.abs(frac - 0.5);
                    case 2 -> frac < 0.5 ? 1 : -1;
                    case 3 -> {
                        double h = Math.sin((Math.floor(cyc) + 1) * 12.9898 + (c.seed & 1023)) * 43758.5453;
                        yield 2 * (h - Math.floor(h)) - 1;
                    }
                    default -> Math.sin(2 * Math.PI * frac);
                };
            }
            // the pow only when the pitch has moved (as the filter's coefficient below): the same value from the same input
            double fa = (p[P_PITCH] + kp + p[P_PSWP] * prog + lfo * p[lb + 1] + v.tune) / 12.0;
            if (fa != v.f0a) { v.f0a = fa; v.f0v = 110 * Math.pow(2, fa); }
            double f0 = v.f0v;
            source(c, v, p, lt, prog, lb, f0, menv, o);   // the clip type's generator, in its own method: see source()
            double sL = o[0], sR = o[1];

            // the fixed high-pass (HP_HZ): DC and infrasound out of every voice before the drive and the filter bite on them
            {
                double yL = HP_B0 * sL + HP_B1 * v.hxL1 + HP_B2 * v.hxL2 - HP_A1 * v.hyL1 - HP_A2 * v.hyL2;
                v.hxL2 = v.hxL1; v.hxL1 = sL; v.hyL2 = v.hyL1; v.hyL1 = yL; sL = yL;
                double yR = HP_B0 * sR + HP_B1 * v.hxR1 + HP_B2 * v.hxR2 - HP_A1 * v.hyR1 - HP_A2 * v.hyR2;
                v.hxR2 = v.hxR1; v.hxR1 = sR; v.hyR2 = v.hyR1; v.hyR1 = yR; sR = yR;
            }

            // drive: waveshaping distortion ahead of the filter (which then
            // plays the cabinet). Bypassed at 0 so clean clips stay clean.
            double drive = p[P_DRIVE];
            if (drive > 0.01) {
                double dg = 1 + 24 * drive, mk = 1 - 0.45 * drive;
                sL = ftanh(sL * dg) * mk;
                sR = ftanh(sR * dg) * mk;
            }

            // flanger: the signal plus itself a few swept milliseconds ago —
            // a comb filter whose notches ride the clip's LFO
            double flMix = p[lb + 7];
            if (flMix > 0.005) {
                double flFb = p[lb + 8];
                double fpos = p[lb + 16];
                double d = (0.0012 + 0.0038 * (fpos >= 0 ? Math.min(1, fpos) : 0.5 + 0.5 * lfo)) * SR;   // 1.2 .. 5 ms: `flange pos` parks it, else the LFO
                double rp = v.fp - d;
                while (rp < 0) rp += FLN;
                int i0 = (int) rp;
                double fr = rp - i0;
                int i1 = (i0 + 1) % FLN;
                double d1 = v.fl1[i0] * (1 - fr) + v.fl1[i1] * fr;
                double d2 = v.fl2[i0] * (1 - fr) + v.fl2[i1] * fr;
                v.fl1[v.fp] = (float) (sL + d1 * flFb);
                v.fl2[v.fp] = (float) (sR + d2 * flFb);
                v.fp = (v.fp + 1) % FLN;
                sL += d1 * flMix;
                sR += d2 * flMix;
            }

            // phaser: `ph stages` first-order all-passes in series, their turnover
            // frequency swept 200 Hz .. 3.2 kHz by a slow sine; mixed with the
            // dry signal the phase cancellations become moving notches. A
            // little feedback gives the notches a resonant, vocal edge.
            double phMix = p[lb + 11];
            if (phMix > 0.005) {
                // the sweep position: steered directly by `ph pos` when it is set (a bound signal moves the notches, smoothed
                // like every live param); else the LFO — an accumulated angle for live clips so a moving rate glides, the
                // closed form for plain timeline clips so old renders stay byte-identical
                double pos = p[lb + 14], sw;
                if (pos >= 0) sw = Math.min(1, pos);
                else if (c.mod != null) { v.phAng += p[lb + 12] / SR; sw = 0.5 + 0.5 * Math.sin(2 * Math.PI * v.phAng); }
                else sw = 0.5 + 0.5 * Math.sin(2 * Math.PI * lt * p[lb + 12]);
                double fc = 200 * Math.pow(16, sw);
                double tn = Math.tan(Math.PI * fc / SR);
                double a = (tn - 1) / (tn + 1);
                double xL = sL + v.phFbL * 0.45, xR = sR + v.phFbR * 0.45;
                int stages = (int) Math.max(1, Math.min(PH_MAX, Math.round(p[lb + 13])));
                for (int st = 0; st < stages; st++) {
                    double yL = a * xL + v.apx[st] - a * v.apy[st];
                    v.apx[st] = xL; v.apy[st] = yL; xL = yL;
                    int s2 = st + PH_MAX;
                    double yR = a * xR + v.apx[s2] - a * v.apy[s2];
                    v.apx[s2] = xR; v.apy[s2] = yR; xR = yR;
                }
                v.phFbL = xL; v.phFbR = xR;
                sL = (sL + phMix * xL) / (1 + 0.5 * phMix);
                sR = (sR + phMix * xR) / (1 + 0.5 * phMix);
            }

            // Per-clip state-variable filter, cutoff swept over the clip.
            // Runs at TWO half-steps per sample: the plain Chamberlin SVF
            // goes unstable above ~6 kHz at low resonance (fS² + 2·fS·q1
            // must stay < 4) and sprays Nyquist junk; half-stepping doubles
            // the stable range past our 10 kHz max. The tanh on the band
            // state still bounds high-Q settings.
            double ecut = p[lb + 19];   // env>cut: the filter follows the (mod) envelope
            // osc `key track`: the cutoff follows the note (the project key already moves a filter-keyed clip's)
            double kt = c.type == OSC ? p[NCOMMON + OS_KTRK] : 0;
            if (kt != 0) ku += kt * KEY_U * (fa * 12 - ((c.keyed & KEY_FILTER) != 0 ? kp : 0));
            double u = Math.max(0, Math.min(1, p[P_CUT] + ku + p[P_CSWP] * prog + lfo * p[lb + 2]
                                               + (ecut != 0 ? ecut * menv : 0)));
            if (u != v.fu) {   // the coefficient only when the cutoff has moved: a pow and a sin saved on every sample of a still filter
                double fc = 40 * Math.pow(250, u);   // 40 Hz .. 10 kHz
                v.ffS = 2 * Math.sin(Math.PI * fc / (2 * SR));
                v.fu = u;
            }
            double fS = v.ffS;
            double q1 = 1.0 / (0.5 + 7.5 * p[P_RES]);
            int mode = (int) Math.round(p[P_MODE]);
            double hi1 = 0, hi2 = 0;
            // The notch runs the filter clean: it is the input minus the band, and a band squashed by the tanh no longer
            // cancels it (measured: a notch on a sine at its own frequency cut 2 dB with the tanh, 48 dB without).
            // Stable without it too: at two half-steps fS² + 2·fS·q1 stays under 4 up to the 10 kHz top.
            boolean sat = mode != 3;
            for (int os = 0; os < 2; os++) {
                v.lo1 += fS * v.b1;
                hi1 = sL - v.lo1 - q1 * v.b1;
                v.b1 += fS * hi1; if (sat) v.b1 = ftanh(v.b1 * 0.6) / 0.6;
                v.lo2 += fS * v.b2;
                hi2 = sR - v.lo2 - q1 * v.b2;
                v.b2 += fS * hi2; if (sat) v.b2 = ftanh(v.b2 * 0.6) / 0.6;
            }
            sL = mode == 0 ? v.lo1 : mode == 1 ? v.b1 : mode == 2 ? hi1 : v.lo1 + hi1;   // 3: notch, what the band-pass leaves
            sR = mode == 0 ? v.lo2 : mode == 1 ? v.b2 : mode == 2 ? hi2 : v.lo2 + hi2;

            if (p[lb + 26] > 0) { postDrive(v, p[lb + 26], sL, sR, o); sL = o[0]; sR = o[1]; }
            else v.pdOn = false;

            // The second filter, in series: the same state-variable filter with its own mode, cutoff and resonance.
            // Off (the default) it is skipped whole. Its cutoff is its own slider plus the key, plus as much of the
            // first filter's movement (sweep, LFO, envelope) as `cut 2 follow` asks for.
            int mode2 = (int) Math.round(p[lb + 22]);
            if (mode2 > 0) {
                double fol = p[lb + 25];
                double u2 = p[lb + 23] + ku;
                if (fol != 0) u2 += fol * (p[P_CSWP] * prog + lfo * p[lb + 2] + (ecut != 0 ? ecut * menv : 0));
                u2 = Math.max(0, Math.min(1, u2));
                if (u2 != v.fu2) { v.ffS2 = 2 * Math.sin(Math.PI * (40 * Math.pow(250, u2)) / (2 * SR)); v.fu2 = u2; }
                double fS2 = v.ffS2;
                double q2 = 1.0 / (0.5 + 7.5 * p[lb + 24]);
                double hi3 = 0, hi4 = 0;
                boolean sat2 = mode2 != 4;
                for (int os = 0; os < 2; os++) {
                    v.lo3 += fS2 * v.b3;
                    hi3 = sL - v.lo3 - q2 * v.b3;
                    v.b3 += fS2 * hi3; if (sat2) v.b3 = ftanh(v.b3 * 0.6) / 0.6;
                    v.lo4 += fS2 * v.b4;
                    hi4 = sR - v.lo4 - q2 * v.b4;
                    v.b4 += fS2 * hi4; if (sat2) v.b4 = ftanh(v.b4 * 0.6) / 0.6;
                }
                sL = mode2 == 1 ? v.lo3 : mode2 == 2 ? v.b3 : mode2 == 3 ? hi3 : v.lo3 + hi3;
                sR = mode2 == 1 ? v.lo4 : mode2 == 2 ? v.b4 : mode2 == 3 ? hi4 : v.lo4 + hi4;
            }

            double pan = Math.max(-1, Math.min(1, p[P_PAN] + p[P_PANSWP] * prog));
            double gL = pan <= 0 ? 1 : 1 - pan, gR = pan >= 0 ? 1 : 1 + pan;
            double amp = env * p[P_LEVEL] * (tvol == null ? 1 : tvol[c.track])
                       * (1 - lfoAmp * 0.5 * (1 - lfo));   // tremolo: depth 1 gates fully
            int duckFrom = (int) Math.round(p[lb + 10]);
            if (duckFrom > 0 && p[lb + 9] > 0.005)   // sidechain: full dip once the key track passes -12 dBFS
                amp *= 1 - p[lb + 9] * Math.min(1, trackEnv[duckFrom - 1] * 4);
            if (cvol != 1) amp *= cvol;   // a `volume` curve or lane
            if (v.legFade && lt < 0.006) amp *= lt / 0.006;   // an osc legato note comes in as the note it takes over goes out
            sL *= amp * gL; sR *= amp * gR;
            if (v.cutT >= 0) {   // a legato note took this one's string: out in 6 ms
                double g = 1 - (c.start + lt - v.cutT) / 0.006;
                if (g <= 0) return false;
                if (g < 1) { sL *= g; sR *= g; }
            }
            o[0] = sL; o[1] = sR; o[2] = sL * p[P_ECHO]; o[3] = sR * p[P_ECHO]; o[4] = sL * p[lb + 6]; o[5] = sR * p[lb + 6];
            return true;
    }

    /** `post drive` (2026-12-21): a tanh between filter 1 and filter 2, ahead of the envelope, so a note's distortion does
     *  not change with its level. The gain is POST_C * (100^d - 1): nothing at 0, so the slider starts from the clean sound
     *  (0.1 a shade, 0.25 warm, 0.5 growling, 1 a square), where `drive`'s 1 + 24 d is already 3.4x at 0.1. The makeup holds
     *  a signal at POST_REF (about an osc's RMS) where it was, so turning it up changes the tone more than the loudness.
     *  Aliasing: the output is the mean of the curve between two samples (first-order antiderivative), 6-8 dB less
     *  folded-back fizz than the plain tanh on a bright input. */
    static final double POST_C = 0.6, POST_REF = 0.35;
    static double logCosh(double u) { u = Math.abs(u); return u + Math.log1p(Math.exp(-2 * u)) - LN2; }
    static void postDrive(Voice v, double d, double l, double r, double[] o) {
        double g = POST_C * (Math.pow(100, d) - 1);
        if (!v.pdOn) { v.pdXL = l; v.pdXR = r; }
        if (!v.pdOn || g != v.pdG) {   // just switched on, or moved by a curve: the last sample's integral at the new gain
            v.pdOn = true; v.pdG = g; v.pdNorm = POST_REF / ftanh(g * POST_REF);
            v.pdFL = logCosh(g * v.pdXL); v.pdFR = logCosh(g * v.pdXR);
        }
        double fl = logCosh(g * l), fr = logCosh(g * r), dl = g * (l - v.pdXL), dr = g * (r - v.pdXR);
        o[0] = v.pdNorm * (Math.abs(dl) > 1e-5 ? (fl - v.pdFL) / dl : ftanh(0.5 * g * (l + v.pdXL)));
        o[1] = v.pdNorm * (Math.abs(dr) > 1e-5 ? (fr - v.pdFR) / dr : ftanh(0.5 * g * (r + v.pdXR)));
        v.pdXL = l; v.pdXR = r; v.pdFL = fl; v.pdFR = fr;
    }

    /** Tables of what the generators used to work out every sample from inputs that never change, built with the same
     *  expressions so the output is bit-identical: the grain window by the grain's age, and each cloud / choir voice's
     *  place in the stereo field (Voice.vpan is a function of the voice's index alone). */
    static final double[] HANN = new double[GLEN + 1], VPAN_L = new double[NV], VPAN_R = new double[NV];
    static {
        for (int i = 0; i <= GLEN; i++) HANN[i] = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / GLEN);
        for (int vi = 0; vi < NV; vi++) { double pv = (Math.sin(vi * 2.399963) + 1) * Math.PI / 4; VPAN_L[vi] = Math.cos(pv); VPAN_R[vi] = Math.sin(pv); }
    }

    /** The clip type's generator: one raw stereo sample into o[0..1], before the high-pass, drive, effects, filter and
     *  level. Its own method so that clipSample and this each stay under HotSpot's 8000-bytecode limit: a method past it
     *  is never JIT-compiled (DontCompileHugeMethods) and runs in the interpreter, which cost 6-7x (measured 2026-12-12,
     *  when clipSample had grown to 8451). tests/run.sh checks the sizes (jit-size). */
    void source(Clip c, Voice v, double[] p, double lt, double prog, int lb, double f0, double menv, double[] o) {
            double sL = 0, sR = 0;
            switch (c.type) {
                case CLOUD -> {
                    int n = (int) Math.max(1, Math.min(NV, Math.round(p[NCOMMON])));
                    double gather = Math.max(0, Math.min(1, p[NCOMMON + 1] + p[NCOMMON + 6] * prog));
                    double drift = p[NCOMMON + 2], timbre = p[NCOMMON + 3];
                    int chord = chordIdx(p[NCOMMON + 4]);
                    double[] tl = CHORD_LOGS[chord];
                    double wr = 0.004 * drift * drift;
                    for (int vi = 0; vi < n; vi++) {
                        v.wander[vi] += (v.rng.nextDouble() - 0.5) * wr;
                        if (v.wander[vi] < W_LO) v.wander[vi] = 2 * W_LO - v.wander[vi];
                        if (v.wander[vi] > W_HI) v.wander[vi] = 2 * W_HI - v.wander[vi];
                        double f = f0 * Math.exp(v.wander[vi] + (tl[vi] - v.wander[vi]) * gather) * (1 + v.det[vi]);
                        v.ph[vi] += f / SR; if (v.ph[vi] >= 1) v.ph[vi] -= 1;
                        double s = osc(v.ph[vi], timbre) * (n == 1 ? 1 : 1 - 0.55 * vi / (n - 1.0));
                        sL += s * VPAN_L[vi]; sR += s * VPAN_R[vi];
                    }
                    sL /= n * 0.5; sR /= n * 0.5;
                    v.phSub += f0 * 0.5 / SR; if (v.phSub >= 1) v.phSub -= 1;
                    double sub = osc(v.phSub, 2.0) * p[NCOMMON + 5];
                    sL += sub; sR += sub;
                }
                case TONE -> {
                    double interval = p[NCOMMON], timbre = p[NCOMMON + 1],
                           det = p[NCOMMON + 2] * 0.01, shim = p[NCOMMON + 3];
                    v.j = v.j * 0.9995 + (v.rng.nextDouble() - 0.5) * 0.004;
                    double wob = 1 + v.j * shim * 1.5;
                    if (interval != v.iva) { v.iva = interval; v.ivv = Math.pow(2, interval / 12.0); }
                    double f1 = f0 * wob, f2 = f0 * v.ivv * wob;
                    v.ph1 += f1 / SR; if (v.ph1 >= 1) v.ph1 -= 1;
                    v.ph2 += f2 / SR; if (v.ph2 >= 1) v.ph2 -= 1;
                    // FM: phase-modulate the pair; depth rides the envelope so
                    // percussive clips strike bright and mellow into the ring
                    double efm = p[lb + 20];   // env>fm: 1 (the default) is exactly the old `depth * env`
                    double m1 = 0, m2 = 0, fmDepth = p[NCOMMON + 5] * (efm == 1 ? menv : 1 - efm + efm * menv);
                    if (fmDepth > 1e-4) {
                        double fmRatio = p[NCOMMON + 4];
                        v.phM1 += f1 * fmRatio / SR; if (v.phM1 >= 1) v.phM1 -= 1;
                        v.phM2 += f2 * fmRatio / SR; if (v.phM2 >= 1) v.phM2 -= 1;
                        m1 = fmDepth * Math.sin(2 * Math.PI * v.phM1) / (2 * Math.PI);
                        m2 = fmDepth * Math.sin(2 * Math.PI * v.phM2) / (2 * Math.PI);
                    }
                    double a = osc(wrap01(v.ph1 + m1), timbre), b = osc(wrap01(v.ph2 + m2), timbre);
                    if (det > 1e-5) {
                        v.ph3 += f1 * (1 + det) / SR; if (v.ph3 >= 1) v.ph3 -= 1;
                        v.ph4 += f2 * (1 - det) / SR; if (v.ph4 >= 1) v.ph4 -= 1;
                        a = (a + osc(v.ph3, timbre)) * 0.7;
                        b = (b + osc(v.ph4, timbre)) * 0.7;
                    }
                    // tone 1 left, tone 2 right — they draw the Lissajous
                    sL = a * 0.6; sR = b * 0.6;
                    // additive harmonic bank on the base pitch, centred, with the
                    // partials clip's harmonic controls — a stand-in "bed" when a
                    // recording has run out of range (bank 0 = exactly the old tone)
                    double bank = p[NCOMMON + TB_BANK];
                    if (bank > 0) {
                        boolean ch = harmChanged(v, p[NCOMMON + TB_ODD], p[NCOMMON + TB_TILT], 1,
                                                 p[NCOMMON + TB_STRETCH], p[NCOMMON + TB_GATHER], chordIdx(p[NCOMMON + TB_CHORD]), 0, 0.03);
                        if (v.hg == null || v.hg.length != TB_HARM || ch) {
                            if (v.hg == null || v.hg.length != TB_HARM) {
                                v.hg = new double[TB_HARM]; v.hf = new double[TB_HARM]; v.bph = new double[TB_HARM];
                                v.hsh = new double[TB_HARM]; v.hsr = new double[TB_HARM];
                                for (int h = 0; h < TB_HARM; h++) { v.bph[h] = hash01(c.seed, h, 3); v.hsh[h] = hash01(c.seed, h, 1); v.hsr[h] = 0.05 + 0.35 * hash01(c.seed, h, 2); }
                            }
                            for (int h = 1; h <= TB_HARM; h++) {
                                v.hg[h - 1] = harmGain(h, h, v.cOdd, v.cTilt, 1) / h;   // 1/h: a saw-like series before the controls
                                v.hf[h - 1] = harmFreq(h, v.cStr, v.cGat, v.cChord) * h;
                            }
                        }
                        // `harmonics`: how many of the series sound, from the fundamental up; the fraction is the level of the
                        // top one, so the count can glide. The ones above it are not computed
                        double bshim = p[NCOMMON + TB_SHIM], sum = 0, nh = p[NCOMMON + TB_NH];
                        int full = (int) nh, hn = Math.min(TB_HARM, (int) Math.ceil(nh));
                        for (int h = 0; h < hn; h++) {
                            double fh = f0 * v.hf[h];
                            if (bshim > 0) { v.hsh[h] += v.hsr[h] / SR; fh *= 1 + bshim * 0.012 * Math.sin(2 * Math.PI * v.hsh[h]); }
                            if (fh >= SR * 0.5) continue;
                            v.bph[h] += fh / SR; if (v.bph[h] >= 1) v.bph[h] -= 1;
                            double hs = v.hg[h] * sinT(v.bph[h]);
                            sum += h < full ? hs : hs * (nh - full);
                        }
                        double bs = bank * 0.6 * sum * 0.45;
                        sL += bs; sR += bs;
                    }
                }
                case NOISE -> {
                    double w1 = (v.rng.nextDouble() * 2 - 1) * 0.8;
                    double w2 = (v.rng.nextDouble() * 2 - 1) * 0.8;
                    double color = p[NCOMMON];
                    if (color > 0.01) {
                        // one-pole lowpass with RMS makeup: white -> pink-ish -> brown
                        if (color != v.nca) { v.nca = color; v.nck = Math.pow(10, -3.2 * color); v.ncm = Math.sqrt((2 - v.nck) / v.nck); }
                        double k = v.nck, mk = v.ncm;
                        v.nl1 += k * (w1 - v.nl1);
                        v.nl2 += k * (w2 - v.nl2);
                        sL = v.nl1 * mk; sR = v.nl2 * mk;
                    } else { sL = w1; sR = w2; }
                }
                case SPARKLE -> {
                    double density = p[NCOMMON], dec = p[NCOMMON + 1], spread = p[NCOMMON + 2];
                    int range = (int) Math.max(0, Math.round(p[NCOMMON + 3]));
                    if (lt >= v.nextPing) {
                        v.nextPing = lt + 1.0 / density;
                        for (int k = 0; k < v.pf.length; k++) if (v.pa[k] < 0.01) {
                            v.pf[k] = f0 * PENTA[v.rng.nextInt(PENTA.length)] * (1 << v.rng.nextInt(range + 1));
                            v.pp[k] = 0; v.pm[k] = 0; v.pa[k] = 0.5;
                            v.ppan[k] = (v.rng.nextDouble() * 2 - 1) * spread;
                            break;
                        }
                    }
                    double kDec = Math.exp(-1.0 / (dec * SR));
                    double fmRatio = p[NCOMMON + 4], fmDepth = p[NCOMMON + 5];
                    for (int k = 0; k < v.pf.length; k++) if (v.pa[k] >= 0.01) {
                        v.pp[k] += v.pf[k] / SR; if (v.pp[k] >= 1) v.pp[k] -= 1;
                        v.pa[k] *= kDec;
                        double mm = 0;
                        if (fmDepth > 1e-4) {   // each ping's FM brightness decays with its own ring-out
                            v.pm[k] += v.pf[k] * fmRatio / SR; if (v.pm[k] >= 1) v.pm[k] -= 1;
                            mm = fmDepth * (v.pa[k] / 0.5) * Math.sin(2 * Math.PI * v.pm[k]);
                        }
                        double s = Math.sin(2 * Math.PI * v.pp[k] + mm) * v.pa[k];
                        double sp = (v.ppan[k] + 1) * Math.PI / 4;
                        sL += s * Math.cos(sp); sR += s * Math.sin(sp);
                    }
                }
                case ARC -> {
                    double jit = p[NCOMMON] * p[NCOMMON], color = p[NCOMMON + 2], snap = p[NCOMMON + 5], flick = p[NCOMMON + 4];
                    double rate = f0 / (1 << (int) Math.round(p[NCOMMON + 6]));
                    v.arcPh += rate / SR;
                    if (v.arcPh >= v.arcTh) {   // fire; the next interval is the period, exponentially spread by jitter squared (mean kept; squared so the slider's middle still has a pitch)
                        v.arcPh -= v.arcTh;
                        v.arcTh = (1 - jit) + (jit > 0 ? jit * -Math.log(1 - v.rng.nextDouble()) : 0);
                        if (v.arcTh < 0.02) v.arcTh = 0.02;
                        if (p[NCOMMON + 3] <= 0 || v.rng.nextDouble() >= p[NCOMMON + 3]) {
                            v.arcAmp = jit > 0 ? 1 - 0.4 * jit * v.rng.nextDouble() : 1;   // random sparks differ in strength
                            v.arcEnv = v.arcAmp; v.arcGr = 0;   // the ring's grain restarts with the crack
                        }
                    }
                    if (flick > 0) {   // a new strength every ~70 ms, eased toward
                        if (--v.arcFlN <= 0) { v.arcFlN = SR / 14; v.arcFlTo = 1 - flick * v.rng.nextDouble(); }
                        v.arcFl += (v.arcFlTo - v.arcFl) * 0.002;
                    } else v.arcFl = 1;
                    double s = v.arcEnv * (snap + (1 - snap) * 1.6 * (v.rng.nextDouble() * 2 - 1));
                    double ring = p[NCOMMON + 7];
                    if (ring > 0) {   // each crack as a damped sine at the formant: the pulse train becomes a voice (FOF synthesis)
                        v.arcGr += f0 * Math.pow(2, p[NCOMMON + 8] / 12.0) / SR;
                        s = s * (1 - ring) + ring * 0.5 * v.arcEnv * Math.sin(2 * Math.PI * v.arcGr);
                    }
                    v.arcEnv *= Math.exp(-1000.0 / (p[NCOMMON + 1] * SR));
                    v.arcDc += 0.02 * (s - v.arcDc);   // the clicks are one-sided: a ~140 Hz high-pass takes their DC and the rumble of random firing (the bass stays free)
                    s -= v.arcDc;
                    if (color > 0.01) { double k = Math.pow(10, -2.2 * color); v.arcLp += k * (s - v.arcLp); s = v.arcLp * (1 + 2 * color); }
                    sL = s * 0.8 * v.arcFl; sR = sL;
                }
                case PLUCK -> { sL = pluck(c, v, p, lt, f0); sR = sL; }
                case OSC -> { oscVoice(v, p, lt, f0, o); sL = o[0]; sR = o[1]; }
                case SAMPLE -> {
                    if (c.file == null) break;
                    float[][] smp = sample(c.file);
                    int n = smp[0].length;
                    boolean loop = p[NCOMMON] >= 0.5;
                    double base = p[NCOMMON + 1] * n, ratio = f0 / 110.0, speed = p[NCOMMON + 3];
                    if (p[NCOMMON + 2] < 0.5) {
                        // tape: pitch IS playback speed, like a classic sampler
                        double rate = ratio * speed;
                        if (v.sp < 0) v.sp = lt * SR * rate;   // seek landed mid-clip
                        double pos = base + v.sp;
                        v.sp += rate;
                        if (loop) pos = pos % n;
                        else if (pos >= n - 1) break;          // one-shot: silent after the end
                        sL = smpAt(smp[0], pos, n); sR = smpAt(smp[1], pos, n);
                    } else {
                        // keep len: the source position advances at `speed` no matter
                        // the pitch; two overlapping grains read from around it at
                        // the pitch ratio (see alignGrain for why it doesn't flutter)
                        if (v.sp < 0) {
                            v.sp = lt * SR * speed;
                            v.gpos[0] = base + v.sp; v.gage[0] = 0;
                            v.gpos[1] = -1; v.gage[1] = GHALF;   // idle until grain 0 is half-way
                            v.gFirst = true;
                        }
                        double src = base + v.sp;
                        v.sp += speed;
                        if (!loop && src >= n - 1) break;
                        for (int g = 0; g < 2; g++)   // spawn first, so the alignment sees
                            if (v.gage[g] >= GLEN) {  // the other grain's NEXT read position
                                v.gage[g] = 0;
                                v.gpos[g] = alignGrain(smp, n, src, v.gpos[1 - g], ratio, loop, v.gref);
                                v.gFirst = false;
                            }
                        for (int g = 0; g < 2; g++) {
                            double pos = v.gpos[g];
                            if (pos >= 0) {
                                double w = HANN[v.gage[g]];
                                if (v.gFirst && v.gage[g] < GHALF) w = 1;   // the very first grain doesn't fade in
                                if (loop) pos = ((pos % n) + n) % n;
                                if (loop || pos < n - 1) {
                                    sL += w * smpAt(smp[0], pos, n);
                                    sR += w * smpAt(smp[1], pos, n);
                                }
                                v.gpos[g] += ratio;
                            }
                            v.gage[g]++;
                        }
                    }
                }
                case PARTIALS -> {
                    if (c.file == null) break;
                    long fl = Math.round(p[NCOMMON + PA_FLOOR]), ml = Math.round(p[NCOMMON + PA_MINLEN]);
                    if (c.pa == null || fl != c.paFloor || ml != c.paMin) {
                        if (c.pa == null && fl == c.paFloor && ml == c.paMin && (c.paRetry++ & 2047) != 0) break;   // pending: poll, don't churn
                        c.pa = partials(c, false); c.paFloor = fl; c.paMin = ml;
                    }
                    Partials pa = c.pa;
                    if (pa == null) break;                 // still analyzing: silent until ready
                    float[][] smp = pa.res;
                    int n = smp[0].length;
                    boolean loop = p[NCOMMON + PA_LOOP] >= 0.5;
                    double base = p[NCOMMON + PA_START] * n, ratio = f0 / 110.0, speed = p[NCOMMON + PA_SPEED];
                    double gS = p[NCOMMON + PA_SINES], gR = p[NCOMMON + PA_RESID];
                    if (v.sp < 0) {
                        v.sp = lt * SR * speed;
                        v.gpos[0] = base + v.sp; v.gage[0] = 0;
                        v.gpos[1] = -1; v.gage[1] = GHALF;
                        v.gFirst = true;
                    }
                    double src = base + v.sp;
                    v.sp += speed;
                    if (!loop && src >= n - 1) break;
                    // residual — the recording's noise, breath and crackle — is NEVER
                    // transposed. At speed 1 it is read straight (the grain aligner finds
                    // spurious matches in noise and would sum two grains incoherently:
                    // -3 dB and a smear); time-stretching goes through the grains at ratio 1.
                    if (speed == 1.0) {
                        double pos = loop ? ((src % n) + n) % n : src;
                        if (gR > 0 && (loop || pos < n - 1) && pos >= 0) {
                            sL += gR * smpAt(smp[0], pos, n);
                            sR += gR * smpAt(smp[1], pos, n);
                        }
                    } else {
                    for (int g = 0; g < 2; g++)
                        if (v.gage[g] >= GLEN) {
                            v.gage[g] = 0;
                            v.gpos[g] = alignGrain(smp, n, src, v.gpos[1 - g], 1.0, loop, v.gref);
                            v.gFirst = false;
                        }
                    for (int g = 0; g < 2; g++) {
                        double pos = v.gpos[g];
                        if (pos >= 0) {
                            double w = HANN[v.gage[g]];
                            if (v.gFirst && v.gage[g] < GHALF) w = 1;
                            if (loop) pos = ((pos % n) + n) % n;
                            if (gR > 0 && (loop || pos < n - 1)) {
                                sL += gR * w * smpAt(smp[0], pos, n);
                                sR += gR * w * smpAt(smp[1], pos, n);
                            }
                            v.gpos[g] += 1.0;
                        }
                        v.gage[g]++;
                    }
                    }
                    // partials: an oscillator bank reads the tracked sinusoids at the same
                    // source position, transposed by the clip's pitch (and the key)
                    if (gS > 0 && pa.nTracks > 0) {
                        double fr = src / PA_HOP;
                        if (loop) fr = ((fr % pa.nFrames) + pa.nFrames) % pa.nFrames;
                        int fi = (int) fr;
                        if (fi >= 0 && fi < pa.active.length) {
                            int nt = pa.nTracks;
                            if (v.pph == null || v.pph.length != nt) {
                                v.pph = new double[nt];
                                for (int k = 0; k < nt; k++) v.pph[k] = v.rng.nextDouble() * 2 * Math.PI;
                            }
                            // harmonic controls: per-track gain and frequency multipliers, invalidated when a control moves (or
                            // the analysis changes) and recomputed per track only when that track next sounds: a dense layer has
                            // thousands of tracks but a few hundred active, and a gliding control used to rebuild them all up to a
                            // dozen times a block. Same values, same moment of use, so the output is unchanged (neutral = 1.0)
                            boolean ch = harmChanged(v, p[NCOMMON + PA_ODD], p[NCOMMON + PA_TILT], p[NCOMMON + PA_PURITY],
                                                     p[NCOMMON + PA_STRETCH], p[NCOMMON + PA_GATHER], chordIdx(p[NCOMMON + PA_CHORD]),
                                                     p[NCOMMON + PA_ROOT], p[NCOMMON + PA_HTOL] * 0.01);
                            if (v.hg == null || v.hg.length != nt || ch || v.hpa != pa) {
                                if (v.hg == null || v.hg.length != nt) { v.hg = new double[nt]; v.hf = new double[nt]; v.hgen = new int[nt]; }
                                v.hpa = pa;
                                v.hroot = partialsRoot(pa, v.cShift);   // classification root: the estimate, shifted
                                v.gen++;                                // every track's entry is stale now
                            }
                            double shim = p[NCOMMON + PA_SHIM];
                            if (shim > 0 && (v.hsh == null || v.hsh.length != nt)) {
                                v.hsh = new double[nt]; v.hsr = new double[nt];
                                for (int k = 0; k < nt; k++) { v.hsh[k] = hash01(c.seed, k, 1); v.hsr[k] = 0.05 + 0.35 * hash01(c.seed, k, 2); }
                            }
                            double ps = 0;
                            for (int k : pa.active[fi]) {
                                PTrack tr = pa.tracks[k];
                                double tp = fr - tr.start;
                                if (tp < 0 || tp > tr.len - 1) continue;
                                int i = Math.min((int) tp, tr.len - 2);
                                double q = tp - i;
                                if (v.hgen[k] != v.gen) {
                                    double r = v.hroot > 0 ? tr.fmed / v.hroot : 0;
                                    int h = harmNum(r, v.cTol);
                                    v.hg[k] = harmGain(r, h, v.cOdd, v.cTilt, v.cPur);
                                    v.hf[k] = harmFreq(r, v.cStr, v.cGat, v.cChord);
                                    v.hgen[k] = v.gen;
                                }
                                double mult = ratio * v.hf[k];
                                if (shim > 0) { v.hsh[k] += v.hsr[k] / SR; mult *= 1 + shim * 0.012 * Math.sin(2 * Math.PI * v.hsh[k]); }
                                double f = (tr.freq[i] * (1 - q) + tr.freq[i + 1] * q) * mult;
                                if (f >= SR * 0.5) continue;
                                double a = (tr.amp[i] * (1 - q) + tr.amp[i + 1] * q) * v.hg[k];
                                double ph = v.pph[k] + 2 * Math.PI * f / SR;
                                if (ph > 2 * Math.PI) ph -= 2 * Math.PI;
                                v.pph[k] = ph;
                                ps += a * Math.cos(ph);
                            }
                            sL += gS * ps; sR += gS * ps;
                        }
                    }
                }
                case CHOIR -> {
                    if (c.file == null) break;
                    float[][] smp = sample(c.file);
                    int n = smp[0].length;
                    int nv = (int) Math.max(1, Math.min(NV, Math.round(p[NCOMMON + CH_VOICES])));
                    double gather = Math.max(0, Math.min(1, p[NCOMMON + CH_GATHER] + p[NCOMMON + CH_GSWP] * prog));
                    double drift = p[NCOMMON + CH_DRIFT], speed = p[NCOMMON + CH_SPEED];
                    double R = p[NCOMMON + CH_WANDER] * Math.log(2) / 12;
                    double base = p[NCOMMON + CH_START] * n, scat = p[NCOMMON + CH_SCATTER] * n;
                    int chord = chordIdx(p[NCOMMON + CH_CHORD]);
                    double[] tl = CHOIR_LOGS[chord];
                    double ratio0 = f0 / 110.0;
                    // the walk rate scales with the wander band so drift feels the same at any width
                    double wr = 0.004 * drift * drift * (2 * R / (W_HI - W_LO));
                    if (v.sp < 0) {
                        v.sp = lt * SR * speed;   // seek landed mid-clip
                        for (int vi = 0; vi < NV; vi++) {
                            v.cgpos[vi][0] = base + v.coff[vi] * scat + v.sp; v.cgage[vi][0] = 0;
                            v.cgpos[vi][1] = -1; v.cgage[vi][1] = GHALF;
                            v.cgFirst[vi] = true;
                        }
                    }
                    double sp = v.sp;
                    v.sp += speed;
                    double gain = 1 / Math.sqrt(nv);
                    for (int vi = 0; vi < nv; vi++) {
                        if (R > 1e-9) {
                            v.wander[vi] += (v.rng.nextDouble() - 0.5) * wr;
                            if (v.wander[vi] < -R) v.wander[vi] = -2 * R - v.wander[vi];
                            if (v.wander[vi] > R) v.wander[vi] = 2 * R - v.wander[vi];
                        } else v.wander[vi] = 0;
                        double ratio = ratio0 * Math.exp(v.wander[vi] + (tl[vi] - v.wander[vi]) * gather) * (1 + v.det[vi]);
                        double src = base + v.coff[vi] * scat + sp;
                        double[] gpos = v.cgpos[vi]; int[] gage = v.cgage[vi];
                        double a = 0, b = 0;
                        for (int g = 0; g < 2; g++)
                            if (gage[g] >= GLEN) {
                                gage[g] = 0;
                                gpos[g] = alignGrain(smp, n, src, gpos[1 - g], ratio, true, v.gref);
                                v.cgFirst[vi] = false;
                            }
                        for (int g = 0; g < 2; g++) {
                            double pos = gpos[g];
                            if (pos >= 0) {
                                double w = HANN[gage[g]];
                                if (v.cgFirst[vi] && gage[g] < GHALF) w = 1;
                                pos = ((pos % n) + n) % n;
                                a += w * smpAt(smp[0], pos, n);
                                b += w * smpAt(smp[1], pos, n);
                                gpos[g] += ratio;
                            }
                            gage[g]++;
                        }
                        double amp = gain * (nv == 1 ? 1 : 1 - 0.55 * vi / (nv - 1.0));
                        sL += a * amp * VPAN_L[vi] * 1.3; sR += b * amp * VPAN_R[vi] * 1.3;   // balance, like cloud's voice placement
                    }
                }
            }
            o[0] = sL; o[1] = sR;
    }

    /** The shared tail of a sample: sidechain envelopes, the ping-pong delay, the room, the master (or the old curve); advances time. */
    public void post(double mixL, double mixR, double sendL, double sendR, double rvInL, double rvInR, double[] out) {
        // sidechain envelopes: fast up, slow down, ready for the next sample
        for (int tr = 0; tr < TRACKS; tr++) {
            double a = trackAbs[tr];
            if (a > trackPeak[tr]) trackPeak[tr] = a;
            trackEnv[tr] += (a - trackEnv[tr]) * (a > trackEnv[tr] ? DK_ATT : DK_REL);
            trackAbs[tr] = 0;
        }
        double[] sp = space;
        if (sp != null) {   // the project's own echo and room
            if (spaceSt == null) spaceSt = new Space.State();
            spaceSt.process(sp, sendL, sendR, rvInL, rvInR, spaceO);
            finish(mixL + spaceO[0], mixR + spaceO[1], out);
            t += 1.0 / SR;
            tSeen = t;
            return;
        }
        spaceSt = null;
        // shared ping-pong delay; clips feed it via their echo send
        double dl = dlyL[dpL], dr = dlyR[dpR];
        dlyL[dpL] = (float) (sendL + dr * 0.5);
        dlyR[dpR] = (float) (sendR + dl * 0.5);
        dpL = (dpL + 1) % dlyL.length; dpR = (dpR + 1) % dlyR.length;
        // shared reverb, fed by the clips' reverb sends
        double wetL = 0, wetR = 0;
        for (int i = 0; i < COMB.length; i++) {
            float[] b = cvL[i]; int cp = cpL[i];
            double o = b[cp];
            cfL[i] = o * (1 - RV_DAMP) + cfL[i] * RV_DAMP;
            b[cp] = (float) (rvInL + cfL[i] * RV_FB);
            cpL[i] = (cp + 1) % b.length;
            wetL += o;
            b = cvR[i]; cp = cpR[i];
            o = b[cp];
            cfR[i] = o * (1 - RV_DAMP) + cfR[i] * RV_DAMP;
            b[cp] = (float) (rvInR + cfR[i] * RV_FB);
            cpR[i] = (cp + 1) % b.length;
            wetR += o;
        }
        wetL /= COMB.length; wetR /= COMB.length;
        for (int i = 0; i < ALLP.length; i++) {
            float[] b = avL[i]; int ap = apL[i];
            double o = b[ap];
            b[ap] = (float) (wetL + o * 0.5);
            apL[i] = (ap + 1) % b.length;
            wetL = o - wetL * 0.5;
            b = avR[i]; ap = apR[i];
            o = b[ap];
            b[ap] = (float) (wetR + o * 0.5);
            apR[i] = (ap + 1) % b.length;
            wetR = o - wetR * 0.5;
        }
        finish(mixL + dl + wetL * 0.9, mixR + dr + wetR * 0.9, out);
        t += 1.0 / SR;
        tSeen = t;
    }
}
