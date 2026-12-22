package sfxlab.runtime;

import java.util.*;
import static sfxlab.runtime.Sfx.*;

/** The master stage (2026-12-21): what the whole mix goes through last, echo and room included. In order:
 *
 *    glue     a gentle compressor on the mix: over `glue` dBFS it is turned down by `ratio` (1: off), `attack` and `release`
 *             ms. It listens above 100 Hz only, so a kick doesn't pump everything else
 *    volume   dB: the mix's fader. It also sets how hard the limiter works
 *    warmth   0 .. 1: how much of the old output curve is mixed in: a soft saturation that rounds peaks and distorts the
 *             loud moments together. 1 is all of it, what every song had before there was a master
 *    ceiling  dBFS: no sample leaves above it. A look-ahead limiter: it sees a peak LOOK samples (3 ms) before it is heard
 *             and has turned the mix smoothly down by the time it arrives, so nothing is clipped
 *    recovery ms: how fast the limiter lets go after a peak. Short is louder and starts to distort the bass; long dips audibly
 *
 *  A project without one (no `master` line) goes through the old curve, tanh(1.1 x) * 0.85, to the bit. With one the mix
 *  comes out LOOK samples late; an export takes that off again. The file form is `master key=value ...`; older builds skip it. */
public final class Master {
    public static final PSpec[] SPECS = {
        new PSpec("glue", -40, 0, -12),
        new PSpec("ratio", 1, 6, 1),
        new PSpec("attack", 1, 100, 30),
        new PSpec("release", 50, 1000, 200),
        new PSpec("volume", -18, 18, 0),
        new PSpec("warmth", 0, 1, 0),
        new PSpec("ceiling", -12, 0, -1),
        new PSpec("recovery", 20, 500, 120),
    };
    public static final int GLUE = 0, RATIO = 1, ATTACK = 2, RELEASE = 3, VOLUME = 4, WARMTH = 5, CEIL = 6, RECOVERY = 7;
    public static final int LOOK = 132;   // 3 ms

    /** Presets: name, then the values in SPECS order. Set by measuring wip_v and hen_raid_v3 (2026-12-21): the first three come out
     *  within 0.2 LU of each other, 0.5 to 0.9 over the old curve, with 7 to 19 dB less distortion; loud is 2 to 3 LU over those. */
    public static final Object[][] PRESETS = {
        {"clean (limiter only)", new double[]{-12, 1, 30, 200, 0, 0, -1, 120}},
        {"glue",                 new double[]{-12, 2, 30, 200, 2, 0, -1, 120}},
        {"glue and warmth",      new double[]{-12, 2, 30, 200, 2.5, 0.5, -1, 120}},
        {"loud",                 new double[]{-14, 2, 20, 150, 6, 0.3, -1, 80}},
    };

    public static double[] defaults() {
        double[] p = new double[SPECS.length];
        for (int i = 0; i < p.length; i++) p[i] = SPECS[i].def();
        return p;
    }
    public static String key(int i) { return SPECS[i].name(); }
    public static String line(double[] p) {
        StringBuilder sb = new StringBuilder("master");
        for (int i = 0; i < SPECS.length; i++) sb.append(' ').append(key(i)).append('=').append(Amp.fmt(p[i]));
        return sb.append('\n').toString();
    }
    /** The project's master, or null: the old curve. Unknown keys are skipped. */
    public static double[] parse(List<String> lines) {
        double[] out = null;
        for (String line : lines) {
            String[] t = line.trim().split("\\s+");
            if (!t[0].equals("master")) continue;
            out = defaults();
            for (int j = 1; j < t.length; j++) {
                int eq = t[j].indexOf('=');
                if (eq < 0) continue;
                String k = t[j].substring(0, eq);
                for (int i = 0; i < SPECS.length; i++)
                    if (key(i).equals(k)) {
                        try {
                            double v = Double.parseDouble(t[j].substring(eq + 1));
                            if (!Double.isNaN(v)) out[i] = Math.max(SPECS[i].min(), Math.min(SPECS[i].max(), v));
                        } catch (NumberFormatException ignored) {}
                    }
            }
        }
        return out;
    }
    /** The output of a mix with no master. */
    public static double old(double x) { return ftanh(x * 1.1) * 0.85; }

    /** The master as one engine plays it. */
    public static final class State {
        /** Now, for meters: the glue's reduction in dB (0 or less), and the limiter's gain (1 or less). */
        public volatile double glue;
        public volatile double lim = 1;
        /** The limiter's lowest gain since whoever meters it last set this to 1; and the loudest sample to reach it. */
        public double limMin = 1, inPeak;
        final Comp.State comp = new Comp.State();
        final double[] cp = new double[Comp.SPECS.length];
        double seenV = Double.NaN, seenC = Double.NaN, seenR = Double.NaN, vol, volT, ceil, ceilT, kr;
        double hxL, hxR, hyL, hyR;                      // the glue's ear: one-pole high-passes at 100 Hz
        static final double HK = Math.exp(-2 * Math.PI * 100 / SR);
        // the limiter: each sample's needed gain, the lowest over the look-ahead (a monotonic queue), let go of slowly, then
        // averaged over the same stretch: at the sample that needed it every value averaged is at or under its need
        final double[] dL = new double[LOOK], dR = new double[LOOK], avg = new double[LOOK], qv = new double[LOOK + 1];
        final long[] qn = new long[LOOK + 1];
        int qh, qc, w; long n; double rel = 1, sum = LOOK;
        { Arrays.fill(avg, 1); }

        boolean filled() { return n >= LOOK; }
        /** One sample of the mix in, the finished one (LOOK - 1 samples ago's) into out[0..1]. */
        public void process(double[] p, double l, double r, double[] out) {
            if (p[VOLUME] != seenV) { boolean first = Double.isNaN(seenV); seenV = p[VOLUME]; volT = Math.pow(10, seenV / 20); if (first) vol = volT; }
            if (p[CEIL] != seenC) { boolean first = Double.isNaN(seenC); seenC = p[CEIL]; ceilT = Math.pow(10, seenC / 20); if (first) ceil = ceilT; }
            if (p[RECOVERY] != seenR) { seenR = p[RECOVERY]; kr = 1 - Math.exp(-1.0 / (seenR * 0.001 * SR)); }
            vol += (volT - vol) * 0.002; ceil += (ceilT - ceil) * 0.002;   // a moved slider glides over ~10 ms
            double g = vol;
            if (p[RATIO] > 1.0001) {
                cp[Comp.THRESH] = p[GLUE]; cp[Comp.RATIO] = p[RATIO]; cp[Comp.ATTACK] = p[ATTACK]; cp[Comp.RELEASE] = p[RELEASE];
                hyL = HK * (hyL + l - hxL); hxL = l; if (Math.abs(hyL) < 1e-15) hyL = 0;
                hyR = HK * (hyR + r - hxR); hxR = r; if (Math.abs(hyR) < 1e-15) hyR = 0;
                g *= comp.gain(cp, hyL, hyR);
                glue = comp.gr;
            } else if (glue != 0) { glue = 0; comp.gr = 0; comp.env = 0; }
            l *= g; r *= g;
            double wm = p[WARMTH];
            if (wm > 0) { l += wm * (old(l) - l); r += wm * (old(r) - r); }
            double pk = Math.max(Math.abs(l), Math.abs(r));
            if (pk > inPeak) inPeak = pk;
            double need = pk > ceil ? ceil / pk : 1;
            // the lowest need of the last LOOK samples
            while (qc > 0 && qv[(qh + qc - 1) % qv.length] >= need) qc--;
            int at = (qh + qc) % qv.length; qv[at] = need; qn[at] = n; qc++;
            if (qn[qh] <= n - LOOK) { qh = (qh + 1) % qv.length; qc--; }
            double low = qv[qh];
            rel = low < rel ? low : rel + (low - rel) * kr;
            if (rel > 1 - 1e-9) rel = 1;
            sum += rel - avg[w]; avg[w] = rel;
            dL[w] = l; dR[w] = r;
            w = (w + 1) % LOOK;                            // now the oldest: LOOK - 1 samples back
            if (w == 0) { sum = 0; for (double v : avg) sum += v; }   // the running sum's rounding never builds up
            double a = Math.min(1, sum / LOOK);
            lim = a; if (a < limMin) limMin = a;
            out[0] = Math.max(-ceil, Math.min(ceil, dL[w] * a));   // the last hair of rounding, and a ceiling on its way down
            out[1] = Math.max(-ceil, Math.min(ceil, dR[w] * a));
            n++;
        }
    }
}
