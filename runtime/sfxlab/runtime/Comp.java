package sfxlab.runtime;

import java.util.*;
import static sfxlab.runtime.Sfx.*;

/** A compressor on a track (2026-12-19): it turns the track down while it is louder than `thresh`, by `ratio`, and
 *  `makeup` turns the whole track back up, so the quiet parts end up louder against the loud ones: a note's tail
 *  against its attack, a ghost note against an accent.
 *
 *    thresh   dBFS: the level above which it works (the track's summed clips, the louder of left and right)
 *    ratio    how hard: 4 leaves 1 dB of every 4 over the threshold, 20 is nearly a limiter. A 6 dB soft knee
 *    attack   ms it takes to clamp down: short flattens the pick, 20-30 lets it through (by OVER dB at most) and
 *             squeezes what follows
 *    release  ms it takes to let go: short pumps (and brings tails up fast), long is steadier
 *    makeup   dB added after, whatever the input
 *
 *  Every clip on the track is summed first (as for an amp), so the compressor hears the track, not the notes one by
 *  one. On a track with an amp it comes BEFORE the amp: the guitarist's compressor pedal, which evens the picking and
 *  holds a note up as it dies (the amp's own clipping already flattens whatever comes out of it, so a compressor
 *  after it would have nothing to do). On a track without one it is the track's compressor. The fader comes after.
 *  The echo and reverb sends are turned down and up with the track.
 *  Off by default, and a project without any renders exactly as before. Project files carry it as
 *  `comp <track> key=value...` (0-based track); older builds skip the line. */
public final class Comp {
    public static final PSpec[] SPECS = {
        new PSpec("thresh", -60, 0, -24),
        new PSpec("ratio", 1, 20, 4),
        new PSpec("attack", 0.1, 100, 10),
        new PSpec("release", 20, 1000, 150),
        new PSpec("makeup", 0, 30, 6),
    };
    public static final int THRESH = 0, RATIO = 1, ATTACK = 2, RELEASE = 3, MAKEUP = 4;
    public static final double KNEE = 6;
    /** How far (dB) the gain may lag behind what the settings ask for while clamping down (2026-12-20). In a rest the
     *  compressor lets go, so the first note after one met it wide open, at the full makeup, until the attack caught
     *  up: at thresh -36, ratio 8, makeup 14 a note at -6 dBFS left 26 dB over where it settles, a pop on a bare
     *  track and a splat of fuzz into an amp, while the same note in a run of notes (the last one's reduction still
     *  held) did not. Past this lag the gain follows at once; the attack time shapes the last 6 dB, so a slow attack
     *  still lets the pick stand out, by that much at most, wherever the note falls. */
    public static final double OVER = 6;

    /** Presets for a new compressor: name, then the values in SPECS order. */
    public static final Object[][] PRESETS = {
        {"gentle (glue)",        new double[]{-20, 2.5, 20, 200, 3}},
        {"sustain pedal",        new double[]{-36, 8, 8, 250, 14}},
        {"even picking",         new double[]{-26, 5, 3, 120, 8}},
        {"punch (slow attack)",  new double[]{-24, 5, 30, 100, 7}},
        {"limiter",              new double[]{-12, 20, 0.5, 80, 6}},
    };

    public static double[] defaults() {
        double[] p = new double[SPECS.length];
        for (int i = 0; i < p.length; i++) p[i] = SPECS[i].def();
        return p;
    }
    public static String key(int i) { return SPECS[i].name(); }
    public static String line(int tr, double[] p) {
        StringBuilder sb = new StringBuilder("comp ").append(tr);
        for (int i = 0; i < SPECS.length; i++) sb.append(' ').append(key(i)).append('=').append(Amp.fmt(p[i]));
        return sb.append('\n').toString();
    }
    /** Every track's compressor from a project's lines: null where a track has none. Unknown keys are skipped. */
    public static double[][] parse(List<String> lines) {
        double[][] out = new double[TRACKS][];
        for (String line : lines) {
            String[] t = line.trim().split("\\s+");
            if (t.length < 2 || !t[0].equals("comp")) continue;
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
    /** The gain reduction (dB, 0 or less) the settings ask for at an input level of x dB, once settled. */
    public static double curve(double[] p, double xdB) {
        double over = xdB - p[THRESH], slope = 1 / p[RATIO] - 1;
        if (over <= -KNEE / 2) return 0;
        if (over < KNEE / 2) { double q = over + KNEE / 2; return slope * q * q / (2 * KNEE); }
        return slope * over;
    }

    /** One track's compressor as one engine plays it. */
    public static final class State {
        /** The gain reduction now, dB (0 or less): for a meter. */
        public volatile double gr;
        double seenA = Double.NaN, seenR = Double.NaN, ka, kr, env, seenM = Double.NaN, mk;
        /** The level it reads is the track's peak, held and let fall over 20 ms: a wave's own swings between its peaks
         *  are not the level changing (read sample by sample, a steady low note was turned down less than the ratio
         *  asks, by more the slower the attack). */
        static final double HOLD = Math.exp(-1.0 / (0.02 * SR));
        /** The gain (linear, makeup included) for this sample, from the track's level before it. */
        public double gain(double[] p, double l, double r) {
            if (l == 0 && r == 0 && env == 0 && gr == 0) {   // silence in, nothing held, nothing to let go of: only the makeup
                if (p[MAKEUP] != seenM) { seenM = p[MAKEUP]; mk = Math.exp(seenM * 0.11512925464970229); }
                return mk;
            }
            if (p[ATTACK] != seenA) { seenA = p[ATTACK]; ka = 1 - Math.exp(-1.0 / (seenA * 0.001 * SR)); }
            if (p[RELEASE] != seenR) { seenR = p[RELEASE]; kr = 1 - Math.exp(-1.0 / (seenR * 0.001 * SR)); }
            double a = Math.max(Math.abs(l), Math.abs(r));
            env = a > env ? a : env * HOLD;
            if (env < 1e-9) env = 0;
            a = env;
            double want = a < 1e-6 ? 0 : curve(p, 20 * Math.log10(a));
            double g = gr;
            if (g > want + OVER) g = want + OVER;   // never more than OVER behind: no pop after a rest
            g += (want - g) * (want < g ? ka : kr);
            if (g > -1e-9) g = 0;
            gr = g;
            return Math.exp((g + p[MAKEUP]) * 0.11512925464970229);   // ln(10) / 20
        }
    }
}
