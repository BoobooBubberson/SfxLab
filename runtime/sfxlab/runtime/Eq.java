package sfxlab.runtime;

import java.util.*;
import static sfxlab.runtime.Sfx.*;

/** An equaliser on a track (2026-12-21): it turns stretches of the spectrum up or down, after the track's compressor and amp and
 *  before its fader, on everything the track plays at once.
 *
 *    lowcut             Hz: takes away what is under it, 12 dB an octave; 20 is off
 *    low, lowf          dB, Hz: a shelf: everything under lowf
 *    b1, b1f, b1q       dB, Hz, width: a bell round b1f (q 0.5 is two octaves and a half wide, 1 is one and a half, 4 a third)
 *    b2, b2f, b2q       another
 *    high, highf        dB, Hz: a shelf: everything over highf
 *
 *  A band at 0 dB costs nothing and does nothing. The echo and room sends go through it as well. Off by default, and a
 *  project without any renders exactly as before. Project files carry it as `eq <track> key=value...` (0-based track); older
 *  builds skip the line. */
public final class Eq {
    public static final PSpec[] SPECS = {
        new PSpec("lowcut", 20, 1000, 20),
        new PSpec("low", -15, 15, 0), new PSpec("lowf", 30, 600, 100),
        new PSpec("b1", -15, 15, 0), new PSpec("b1f", 40, 12000, 350), new PSpec("b1q", 0.3, 8, 1),
        new PSpec("b2", -15, 15, 0), new PSpec("b2f", 40, 12000, 2500), new PSpec("b2q", 0.3, 8, 1),
        new PSpec("high", -15, 15, 0), new PSpec("highf", 1000, 14000, 6000),
    };
    public static final int CUT = 0, LOW = 1, LOWF = 2, B1 = 3, B1F = 4, B1Q = 5, B2 = 6, B2F = 7, B2Q = 8, HIGH = 9, HIGHF = 10;
    static final int BANDS = 5;

    public static double[] defaults() {
        double[] p = new double[SPECS.length];
        for (int i = 0; i < p.length; i++) p[i] = SPECS[i].def();
        return p;
    }
    public static String key(int i) { return SPECS[i].name(); }
    public static String line(int tr, double[] p) {
        StringBuilder sb = new StringBuilder("eq ").append(tr);
        for (int i = 0; i < SPECS.length; i++) sb.append(' ').append(key(i)).append('=').append(Amp.fmt(p[i]));
        return sb.append('\n').toString();
    }
    /** Every track's equaliser from a project's lines: null where a track has none. Unknown keys are skipped. */
    public static double[][] parse(List<String> lines) {
        double[][] out = new double[TRACKS][];
        for (String line : lines) {
            String[] t = line.trim().split("\\s+");
            if (t.length < 2 || !t[0].equals("eq")) continue;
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
                        try {
                            double v = Double.parseDouble(t[j].substring(eq + 1));
                            if (!Double.isNaN(v)) p[i] = Math.max(SPECS[i].min(), Math.min(SPECS[i].max(), v));
                        } catch (NumberFormatException ignored) {}
                    }
            }
            out[tr] = p;
        }
        return out;
    }
    static boolean on(double[] p, int band) {
        return switch (band) { case 0 -> p[CUT] > 20.01; case 1 -> p[LOW] != 0; case 2 -> p[B1] != 0; case 3 -> p[B2] != 0; default -> p[HIGH] != 0; };
    }
    static void set(Amp.BQ b, double[] p, int band) {
        switch (band) {
            case 0 -> b.set(Amp.BQ.HP, p[CUT], 0.7071, 0, SR);
            case 1 -> b.set(Amp.BQ.LSH, p[LOWF], 0.7071, p[LOW], SR);
            case 2 -> b.set(Amp.BQ.PEAK, p[B1F], p[B1Q], p[B1], SR);
            case 3 -> b.set(Amp.BQ.PEAK, p[B2F], p[B2Q], p[B2], SR);
            default -> b.set(Amp.BQ.HSH, p[HIGHF], 0.7071, p[HIGH], SR);
        }
    }
    /** What the settings do to a frequency, dB: the curve a window draws. */
    public static double response(double[] p, double hz) {
        double w = 2 * Math.PI * hz / SR, db = 0;
        double c1 = Math.cos(w), s1 = Math.sin(w), c2 = Math.cos(2 * w), s2 = Math.sin(2 * w);
        Amp.BQ b = new Amp.BQ();
        for (int k = 0; k < BANDS; k++) {
            if (!on(p, k)) continue;
            set(b, p, k);
            double nr = b.b0 + b.b1 * c1 + b.b2 * c2, ni = b.b1 * s1 + b.b2 * s2, dr = 1 + b.a1 * c1 + b.a2 * c2, di = b.a1 * s1 + b.a2 * s2;
            db += 10 * Math.log10(Math.max(1e-12, (nr * nr + ni * ni) / (dr * dr + di * di)));
        }
        return db;
    }

    /** One track's equaliser as one engine plays it. */
    public static final class State {
        final Amp.BQ[][] f = new Amp.BQ[BANDS][6];       // each band over left, right and the echo's and the room's pairs
        final boolean[] act = new boolean[BANDS], ch = new boolean[6];
        double[] cur; int n, quiet;
        /** What went in and what came out lately (left + right), for a window's spectrum; null unless one asks. */
        public volatile float[] tapIn, tapOut; public volatile int tapPos;
        { for (Amp.BQ[] b : f) for (int i = 0; i < 6; i++) b[i] = new Amp.BQ(); }

        /** Filters x[at .. at + chans) in place: 2 (an amp's output) or 6 (a track's bus with its sends). */
        public void process(double[] p, double[] x, int at, int chans) {
            float[] ti = tapIn, to = tapOut; int tp = tapPos;
            if (ti != null) ti[tp] = (float) (x[at] + x[at + 1]);
            if (cur == null) { cur = p.clone(); tune(); }
            else if ((++n & 31) == 0) {                   // a moved handle glides over ~20 ms instead of stepping
                boolean moved = false;
                for (int i = 0; i < cur.length; i++) {
                    if (cur[i] == p[i]) continue;
                    double d = p[i] - cur[i];
                    cur[i] = Math.abs(d) < 1e-4 * (SPECS[i].max() - SPECS[i].min()) ? p[i] : cur[i] + d * 0.12;
                    moved = true;
                }
                if (moved) tune();
            }
            boolean sound = false;
            for (int c = 0; c < chans; c++) if (x[at + c] != 0) { ch[c] = true; sound = true; }
            if (sound) quiet = 0;
            else if (quiet > SR) { if (ti != null) { to[tp] = 0; tapPos = (tp + 1) % ti.length; } return; }   // a second of silence in: asleep
            else if (++quiet > SR) { for (Amp.BQ[] b : f) for (Amp.BQ q : b) q.x1 = q.x2 = q.y1 = q.y2 = 0; Arrays.fill(ch, false); }
            for (int c = 0; c < chans; c++) {
                if (!ch[c]) continue;                    // a send nothing has fed
                double v = x[at + c];
                for (int b = 0; b < BANDS; b++) if (act[b]) v = f[b][c].run(v);
                x[at + c] = v;
            }
            if (ti != null) { to[tp] = (float) (x[at] + x[at + 1]); tapPos = (tp + 1) % ti.length; }
        }
        void tune() {
            for (int b = 0; b < BANDS; b++) {
                act[b] = on(cur, b);
                if (act[b]) for (Amp.BQ q : f[b]) set(q, cur, b);
                else for (Amp.BQ q : f[b]) q.x1 = q.x2 = q.y1 = q.y2 = 0;
            }
        }
    }
}
