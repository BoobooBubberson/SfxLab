package sfxlab.runtime;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import static sfxlab.runtime.Sfx.*;
import static sfxlab.runtime.Samples.*;
import static sfxlab.runtime.Partials.*;
import static sfxlab.runtime.SfxFormat.*;

// =====================================================================
// Engine: renders any clip list sample by sample. The realtime loop and
// the offline exporter each own one, so exporting never glitches playback.
// Per-clip Random is seeded from the clip, so renders are reproducible.
// =====================================================================
public class Voice {
    public final Random rng;
    public double[] ph, wander, det, vpan;                   // cloud
    public double phSub, ph1, ph2, ph3, ph4, j;              // sub / tones / shimmer walk
    public double phM1, phM2;                                // tones FM modulator phases
    public double legAge;               // an osc legato note: how long the phrase it carries on has sounded (its envelopes' and curves' clock runs from there)
    public boolean legFade, holdRel;    // an osc legato note fading in under the note it takes over; an osc note a legato note will take over: it does not fade out first
    public double[] oph, urat; public int uN = -1; public double uSp;   // osc: each unison copy's two phases; the copies' detune ratios and what they were worked out for
    public double oia = Double.NaN, oiv;   // osc: phases started; the interval + detune ratio, kept while they stand still
    public double nl1, nl2;                                  // noise color filter state
    public float[] ks, ks2; public int kp; public double ex, dcp;          // Karplus-Strong string state
    public float[] exh, exh2;
    public int take;                    // 0, or 1 for a doubled track's second take (Engine.twin)
    public double tune;                 // semitones added to the pitch (a second take's few cents)
    public double burst = 1;            // the pick burst's gain (a legato note: a light tap, or none)
    public boolean legChecked;          // a pluck's legato handover is done (or not wanted)
    public double legFrom = -1, lastF0 = -1, cutT = -1;   // legato: the pitch it came from; the last pitch; cut from (s)                                // the pick's burst, kept for `pick pos` (made when first used)
    public boolean hammered;   // a legato pluck struck by a finger (Engine.hammer)
    public double evp; public float[] pb, pb2;   // `even pick`: its amount, and each string's burst (Engine.evenBurst)
    public double rg, rgPk;   // `sustainer`: its share of the string's loop, and the peak the pick left
    double evF = -1, evFbIn, evKIn, evAmt, evFb, evK;   // `even ring`: the losses it last worked out, and from what
    double fbF = -1, fbDb, fb0, fb1, fb2, fa1, fa2, fx1, fx2, fy1, fy2;   // `feedback`: the peak the string hears its amp through
    /** The amp a string hears, through a peak of db (Q 2) at f: the partial a held note blooms to. 0 dB: as it is. */
    public double fbPeak(double f, double db, double x) {
        if (db != fbDb || Math.abs(f - fbF) > fbF * 0.002) {
            double A = Math.pow(10, db / 40), w = 2 * Math.PI * Math.min(f, SR * 0.45) / SR, c = Math.cos(w), al = Math.sin(w) / 4, a0 = 1 + al / A;
            fb0 = (1 + al * A) / a0; fb1 = -2 * c / a0; fb2 = (1 - al * A) / a0; fa1 = -2 * c / a0; fa2 = (1 - al / A) / a0;
            fbF = f; fbDb = db;
        }
        double y = fb0 * x + fb1 * fx1 + fb2 * fx2 - fa1 * fy1 - fa2 * fy2;
        fx2 = fx1; fx1 = x; fy2 = fy1; fy1 = y;
        return y;
    }
    public double sp = -1;                                   // sampler source position (init on first render)
    public final double[] gpos = new double[2]; public final int[] gage = new int[2];   // keep-len grains
    public boolean gFirst; public double[] gref;                    // first-grain flag, alignment scratch
    public double[] coff; public double[][] cgpos; public int[][] cgage; public boolean[] cgFirst;   // choir: per-voice read offset + grains
    public double[] pph;                                     // partials: per-track oscillator phases
    public double[] hg, hf, hsh, hsr;                        // harmonic controls: cached gain / freq multiplier, shimmer phase / rate per partial
    public int[] hgen; public int gen = 1; public double hroot; public Partials hpa;   // partials: which cache generation each track's hg / hf entry holds, and what it was built from
    public double cOdd = Double.NaN, cTilt, cPur, cStr, cGat, cShift, cTol; public int cChord = -1;   // the params those caches were built for
    public double[] bph;                                     // tones bank: per-harmonic phases
    public final float[] fl1 = new float[FLN], fl2 = new float[FLN]; public int fp;   // flanger lines
    public final double[] apx = new double[2 * PH_MAX], apy = new double[2 * PH_MAX];   // phaser all-pass states
    public double phFbL, phFbR; public double phAng, lfoAng;   // accumulated phaser / clip-LFO angles (cycles) for live clips                              // phaser feedback
    public double lo1, b1, lo2, b2;                          // stereo SVF state
    public double pdG = -1, pdNorm, pdXL, pdXR, pdFL, pdFR; public boolean pdOn;   // `post drive`: its gain and makeup, the last input and its integral
    public double lo3, b3, lo4, b4;                          // the second filter's
    public double fu = Double.NaN, ffS, fu2 = Double.NaN, ffS2;   // each filter's coefficient, kept while its cutoff stands still
    public double[] pc, cph, cdm, crm; public boolean[] cacc; public double cvol;   // curves: the curved params (timeline clips), each curve's accumulated cycles, the depth / rate factors chained onto it this sample, whether its rate is being moved; the volume factor
    /** The params after the clip's control curves and lanes: each adds depth * shape to its param (clamped to the
     *  spec), a `volume` one multiplies cvol, a chained one scales a later curve's depth or speed. p is the clip's own
     *  array (copied first: it is never written) or this voice's `pe` (written in place: effective() rebuilds it every
     *  sample). Nothing is allocated once the voice has seen the clip's curve count. */
    public double[] curved(Clip c, double[] p, Curve[] cv, Curve.Lane[] ln, double lt) {
        double[] q = p;
        if (p != pe) {
            if (pc == null || pc.length != p.length) pc = new double[p.length];
            System.arraycopy(p, 0, pc, 0, p.length);
            q = pc;
        }
        cvol = 1;
        int type = c.type;
        if (cv != null) {
            int n = Math.min(cv.length, Curve.MAX);
            if (cph == null || cph.length != n) { cph = new double[n]; cdm = new double[n]; crm = new double[n]; cacc = new boolean[n]; Arrays.fill(cph, Double.NaN); }
            for (int k = 0; k < n; k++) { cdm[k] = 1; crm[k] = 1; cacc[k] = false; }
            for (int k = 0; k < n; k++) {
                Curve u = cv[k];
                double span = u.len > 0 ? u.len : c.dur, cyc;
                double ct = legAge > 0 && u.len > 0 ? lt + legAge : lt;   // a legato note's timed curves carry on (the pick's pitch blip is over, the vibrato is already in)
                if (cacc[k] || !Double.isNaN(cph[k])) {   // its speed is being moved: the phase accumulates from where it stood
                    if (Double.isNaN(cph[k])) cph[k] = ct / span;
                    cyc = cph[k];
                    cph[k] += crm[k] / (span * SR);
                } else cyc = ct / span;
                double val = u.depth * cdm[k] * u.at(u.phase(cyc));
                switch (u.chainKind) {
                    case Curve.T_DEPTH -> { int j = u.chainTo; if (j > k && j < n) cdm[j] *= 1 + val; }
                    case Curve.T_RATE -> { int j = u.chainTo; if (j > k && j < n) { crm[j] *= Math.max(0, 1 + val); cacc[j] = true; } }
                    case Curve.T_VOLUME -> cvol *= Math.max(0, 1 + val);
                    default -> {
                        int pi = u.paramIdx(type);
                        if (pi >= 0) { PSpec s = spec(type, pi); double x = q[pi] + val; q[pi] = x < s.min() ? s.min() : x > s.max() ? s.max() : x; }
                    }
                }
            }
        }
        if (ln != null) {
            double T = c.start + lt;
            for (Curve.Lane l : ln) {
                double rel = T - l.start;
                if (rel < 0 || rel >= l.dur) continue;
                Curve u = l.curve;
                double val = u.depth * u.at(u.phase(rel / (u.len > 0 ? u.len : l.dur)));
                if (u.chainKind == Curve.T_VOLUME) cvol *= Math.max(0, 1 + val);
                else {
                    int pi = u.paramIdx(type);
                    if (pi >= 0) { PSpec s = spec(type, pi); double x = q[pi] + val; q[pi] = x < s.min() ? s.min() : x > s.max() ? s.max() : x; }
                }
            }
        }
        return q;
    }
    public double hxL1, hxL2, hyL1, hyL2, hxR1, hxR2, hyR1, hyR2;   // the fixed high-pass (Engine.HP_*) on the raw voice, stereo biquad state
    public double nextPing;                                  // sparkle spawn clock
    public double arcGr; public double arcPh, arcTh, arcEnv, arcAmp, arcDc, arcLp, arcFl = 1, arcFlTo = 1; public int arcFlN;   // arc: pulse phase and its next firing point, the crack's envelope and strength, DC and colour filters, flicker
    public final double[] pf = new double[12], pp = new double[12], pa = new double[12], ppan = new double[12];
    public final double[] pm = new double[12];               // sparkle per-ping FM phases
    public double[] pe, sm;                                  // bench: effective params (p + smoothed mod) and the smoother state
    /** The params the engine reads this sample: the clip's own plus its live
     *  modulation through a one-pole smoother (~30 ms), clamped to each spec.
     *  Params that rebuild per-partial caches when they move (the harmonic
     *  controls) are quantised so a glide costs a few rebuilds, not one per
     *  sample. Clips without modulation never come here, so old renders are
     *  untouched. */
    public double[] effective(Clip c) {
        double[] m = c.mod, p = c.p;
        if (pe == null || pe.length != p.length) { pe = new double[p.length]; sm = m.clone(); }   // born where the modulation already is: no glide in from the saved value
        double lv = p[P_LEVEL] + m[P_LEVEL];
        if (lv < 1e-4 && p[P_LEVEL] + sm[P_LEVEL] < 1e-4) {   // silent and staying silent (a bench layer waiting its turn): track the targets, skip the rest
            System.arraycopy(m, 0, sm, 0, m.length);
            pe[P_LEVEL] = Math.max(0, lv);
            return pe;
        }
        boolean[] q = quantised(c.type);
        for (int i = 0; i < p.length; i++) {
            sm[i] += (m[i] - sm[i]) * MOD_K;
            PSpec s = spec(c.type, i);
            double v = p[i] + sm[i];
            if (q[i]) v = p[i] + Math.rint(sm[i] / (s.max() - s.min()) * 100) * (s.max() - s.min()) / 100;
            pe[i] = v < s.min() ? s.min() : v > s.max() ? s.max() : v;
        }
        return pe;
    }
    // per-sample pows kept until their input moves (NaN: never computed): the pitch, the tones interval, the noise colour
    public double f0a = Double.NaN, f0v, iva = Double.NaN, ivv, nca = Double.NaN, nck, ncm;
    public Voice(Clip c) {
        rng = new Random(c.seed);
        if (c.type == PLUCK) { ks = new float[KSN]; ks2 = new float[KSN]; }
        if (c.type == ARC) arcPh = arcTh = 1;   // the first crack fires on the first sample
        if (c.type == SAMPLE || c.type == CHOIR || c.type == PARTIALS) gref = new double[GK];
        if (c.type == CHOIR) {
            coff = new double[NV]; cgpos = new double[NV][2]; cgage = new int[NV][2]; cgFirst = new boolean[NV];
            wander = new double[NV]; det = new double[NV]; vpan = new double[NV];
            double R = c.p[NCOMMON + CH_WANDER] * Math.log(2) / 12;
            for (int v = 0; v < NV; v++) {
                coff[v] = rng.nextDouble();                      // scaled by scatter × length at render time
                wander[v] = (rng.nextDouble() * 2 - 1) * R;
                det[v] = (rng.nextDouble() * 2 - 1) * 0.006;
                vpan[v] = Math.sin(v * 2.399963);
            }
        }
        if (c.type == CLOUD) {
            ph = new double[NV]; wander = new double[NV]; det = new double[NV]; vpan = new double[NV];
            for (int v = 0; v < NV; v++) {
                ph[v] = rng.nextDouble();
                wander[v] = W_LO + rng.nextDouble() * (W_HI - W_LO);
                det[v] = (rng.nextDouble() * 2 - 1) * 0.006;
                vpan[v] = Math.sin(v * 2.399963);
            }
        }
    }
}
