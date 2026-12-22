package sfxlab.runtime;

import java.util.*;
import static sfxlab.runtime.Sfx.*;

/** The echo and the room every sound shares (2026-12-21): one of each for a project. What goes in is set where it always was, by
 *  each sound's own `echo` and `reverb`; this is what happens to it there.
 *
 *    echo_left, echo_right   s: when the left and the right one answer; each repeat then changes sides. The lab sets them in notes
 *    repeats      0 .. 0.9: how much of an echo comes back in the next
 *    echo_dark    Hz: each repeat loses what is over it (18000: off)
 *    echo_thin    Hz: ...and what is under it (20: off): echoes of a bass are mud
 *    echo_level   dB
 *    echo_duck    0 .. 1: the echo steps back while the sound that feeds it plays, and comes up in the gaps
 *    room_pre     ms before the room answers: a gap keeps the sound in front of its room
 *    room_length  s for the room to die away (60 dB)
 *    room_damp    0 .. 0.9: how much faster its highs die than its lows
 *    room_thin    Hz: what is under it never gets into the room (20: off)
 *    room_level   dB
 *    room_duck    0 .. 1, as the echo's
 *
 *  A project without a `space key=value ...` line has the fixed echo (0.31 / 0.37 s) and room it always had, to the bit; the
 *  defaults here are those two exactly. Older builds skip the line. */
public final class Space {
    public static final PSpec[] SPECS = {
        new PSpec("echo_left", 0.02, 2, 0.31), new PSpec("echo_right", 0.02, 2, 0.37), new PSpec("repeats", 0, 0.9, 0.5),
        new PSpec("echo_dark", 500, 18000, 18000), new PSpec("echo_thin", 20, 1000, 20), new PSpec("echo_level", -24, 12, 0), new PSpec("echo_duck", 0, 1, 0),
        new PSpec("room_pre", 0, 200, 0), new PSpec("room_length", 0.2, 8, 1.18), new PSpec("room_damp", 0, 0.9, 0.3),
        new PSpec("room_thin", 20, 1000, 20), new PSpec("room_level", -24, 12, 0), new PSpec("room_duck", 0, 1, 0),
    };
    public static final int LEFT = 0, RIGHT = 1, REPEATS = 2, DARK = 3, THIN = 4, ELEVEL = 5, EDUCK = 6, PRE = 7, LENGTH = 8, DAMP = 9, RTHIN = 10, RLEVEL = 11, RDUCK = 12;
    public static final int ROOM = PRE;   // the first of the room's

    public static double[] defaults() {
        double[] p = new double[SPECS.length];
        for (int i = 0; i < p.length; i++) p[i] = SPECS[i].def();
        return p;
    }
    public static String key(int i) { return SPECS[i].name(); }
    public static String line(double[] p) {
        StringBuilder sb = new StringBuilder("space");
        for (int i = 0; i < SPECS.length; i++) sb.append(' ').append(key(i)).append('=').append(String.format(Locale.ROOT, "%.5f", p[i]).replaceAll("0+$", "").replaceAll("\\.$", ""));
        return sb.append('\n').toString();
    }
    /** The project's, or null: the fixed ones. Unknown keys are skipped. */
    public static double[] parse(List<String> lines) {
        double[] out = null;
        for (String line : lines) {
            String[] t = line.trim().split("\\s+");
            if (!t[0].equals("space")) continue;
            out = defaults();
            for (int j = 1; j < t.length; j++) {
                int eq = t[j].indexOf('=');
                if (eq < 0) continue;
                for (int i = 0; i < SPECS.length; i++)
                    if (key(i).equals(t[j].substring(0, eq))) {
                        try {
                            double v = Double.parseDouble(t[j].substring(eq + 1));
                            if (!Double.isNaN(v)) out[i] = Math.max(SPECS[i].min(), Math.min(SPECS[i].max(), v));
                        } catch (NumberFormatException ignored) {}
                    }
            }
        }
        return out;
    }
    /** Seconds a render goes on after the last sound: 1.5 as ever, longer when these ring longer. */
    public static double tail(double[] p) {
        if (p == null) return 1.5;
        double time = Math.max(p[LEFT], p[RIGHT]), n = p[REPEATS] < 0.01 ? 1 : 1 + Math.log(0.003) / Math.log(p[REPEATS]);
        return Math.max(1.5, Math.min(15, Math.max(time * n, p[PRE] / 1000 + p[LENGTH] * 0.9)));
    }

    /** Both as one engine plays them. */
    public static final class State {
        static final int N = 1 << 17, M = N - 1, FADE = 2048;       // 2.97 s of each side
        final float[] eL = new float[N], eR = new float[N], pL = new float[N], pR = new float[N];
        int w, n, dL = -1, dR, oL, oR, pre, oPre, fade;              // write place; the delays now, and the ones being faded out of
        final Amp.BQ[] thin = {new Amp.BQ(), new Amp.BQ(), new Amp.BQ(), new Amp.BQ()}, dark = {new Amp.BQ(), new Amp.BQ()};
        final double[] cur = new double[SPECS.length], fb = new double[Engine.COMB.length], fbR = new double[Engine.COMB.length];
        double eG, rG, eIn, eOut, rIn, rOut, eDk = 1, rDk = 1;
        final float[][] cL = new float[fb.length][], cR = new float[fb.length][], aL = new float[Engine.ALLP.length][], aR = new float[Engine.ALLP.length][];
        final int[] iL = new int[fb.length], iR = new int[fb.length], jL = new int[aL.length], jR = new int[aL.length];
        final double[] fL = new double[fb.length], fR = new double[fb.length];
        {
            for (int i = 0; i < fb.length; i++) { cL[i] = new float[Engine.COMB[i]]; cR[i] = new float[Engine.COMB[i] + 23]; }
            for (int i = 0; i < aL.length; i++) { aL[i] = new float[Engine.ALLP[i]]; aR[i] = new float[Engine.ALLP[i] + 23]; }
        }
        static final double UP = 1 - Math.exp(-1 / (0.004 * SR)), DOWN = 1 - Math.exp(-1 / (0.09 * SR)), GLIDE = 1 - Math.exp(-1 / (0.03 * SR));
        static double follow(double e, double v) { return e + (v - e) * (v > e ? UP : DOWN); }

        void tune(double[] p, boolean first) {
            boolean moved = first;
            for (int i = 0; i < cur.length; i++) {
                if (cur[i] == p[i]) continue;
                double d = p[i] - cur[i], step = i <= RIGHT || i == PRE ? 1 : 0.15;   // the times jump, and are faded across
                cur[i] = first || step == 1 || Math.abs(d) < 1e-4 * (SPECS[i].max() - SPECS[i].min()) ? p[i] : cur[i] + d * step;
                moved = true;
            }
            if (!moved) return;
            for (int i = 0; i < 2; i++) { thin[i].set(Amp.BQ.HP, cur[THIN], 0.7071, 0, SR); dark[i].set(Amp.BQ.LP, cur[DARK], 0.7071, 0, SR); thin[i + 2].set(Amp.BQ.HP, cur[RTHIN], 0.7071, 0, SR); }
            for (int i = 0; i < fb.length; i++) {
                fb[i] = fbR[i] = cur[LENGTH] == SPECS[LENGTH].def() ? Engine.RV_FB : Math.pow(Engine.RV_FB, SPECS[LENGTH].def() / cur[LENGTH]);   // one for all, as the fixed room has
            }
            eG = Math.pow(10, cur[ELEVEL] / 20); rG = 0.9 * Math.pow(10, cur[RLEVEL] / 20);
        }
        void times(boolean first) {
            int l = (int) (cur[LEFT] * SR), r = (int) (cur[RIGHT] * SR), q = (int) (cur[PRE] * SR / 1000);
            if (first) { dL = l; dR = r; pre = q; return; }
            if (fade > 0 || l == dL && r == dR && q == pre) return;
            oL = dL; oR = dR; oPre = pre; dL = l; dR = r; pre = q; fade = FADE;
        }
        double tap(float[] b, int d, int od) {
            double v = b[w - d & M];
            return fade > 0 ? v + (b[w - od & M] - v) * fade / FADE : v;
        }
        /** One sample: the two sends in, what comes back in o[0], o[1]. */
        public void process(double[] p, double sL, double sR, double rL, double rR, double[] o) {
            if (dL < 0) { tune(p, true); times(true); }
            else if ((++n & 63) == 0) { tune(p, false); times(false); }
            // the echo: each side answers into the other
            double l = tap(eL, dL, oL), r = tap(eR, dR, oR), inL = l * cur[REPEATS], inR = r * cur[REPEATS];
            double wl = sL + inR, wr = sR + inL;
            if (cur[THIN] > 20.5) { wl = thin[0].run(wl); wr = thin[1].run(wr); }
            if (cur[DARK] < 17900) { wl = dark[0].run(wl); wr = dark[1].run(wr); }
            eL[w] = (float) wl; eR[w] = (float) wr;
            eIn = follow(eIn, Math.abs(sL) + Math.abs(sR)); eOut = follow(eOut, Math.abs(l) + Math.abs(r));
            eDk += (1 - cur[EDUCK] * eIn / (eIn + eOut + 1e-7) - eDk) * GLIDE;
            // the room
            if (cur[RTHIN] > 20.5) { rL = thin[2].run(rL); rR = thin[3].run(rR); }
            pL[w] = (float) rL; pR[w] = (float) rR;
            double xl = tap(pL, pre, oPre), xr = tap(pR, pre, oPre);
            double a = room(xl, cL, iL, fL, fb, aL, jL), b = room(xr, cR, iR, fR, fbR, aR, jR);
            rIn = follow(rIn, Math.abs(rL) + Math.abs(rR)); rOut = follow(rOut, Math.abs(a) + Math.abs(b));
            rDk += (1 - cur[RDUCK] * rIn / (rIn + rOut + 1e-7) - rDk) * GLIDE;
            o[0] = l * eG * eDk + a * rG * rDk; o[1] = r * eG * eDk + b * rG * rDk;
            w = w + 1 & M;
            if (fade > 0) fade--;
        }
        double room(double in, float[][] c, int[] at, double[] f, double[] g, float[][] ap, int[] ai) {
            double wet = 0, damp = cur[DAMP];
            for (int i = 0; i < c.length; i++) {
                float[] b = c[i]; int k = at[i];
                double v = b[k];
                double y = v * (1 - damp) + f[i] * damp;
                f[i] = Math.abs(y) < 1e-15 ? 0 : y;
                b[k] = (float) (in + f[i] * g[i]);
                at[i] = k + 1 == b.length ? 0 : k + 1;
                wet += v;
            }
            wet /= c.length;
            for (int i = 0; i < ap.length; i++) {
                float[] b = ap[i]; int k = ai[i];
                double v = b[k];
                b[k] = (float) (wet + v * 0.5);
                ai[i] = k + 1 == b.length ? 0 : k + 1;
                wet = v - wet * 0.5;
            }
            return wet;
        }
    }
}
