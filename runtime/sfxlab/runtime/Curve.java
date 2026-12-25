package sfxlab.runtime;

import java.util.*;
import static sfxlab.runtime.Sfx.*;

/** A control curve: a breakpoint shape over time, sent to one param with a depth.
 *
 *  The shape is points (x 0..1 ascending, y -1..1) joined by lines (or eased, or held as steps). One pass of it takes
 *  `len` seconds; len 0 means the whole span of its owner (a clip's length, a lane's length). Once: it holds its last
 *  value after the pass. Loop: it goes round, which makes it an LFO of any shape.
 *
 *  What it moves (`target`, a param's file key):
 *    a param of the clip    the engine adds depth * y to it, clamped to the param's range, every sample
 *    volume                 the clip's level is multiplied by 1 + depth * y (a fade, a swell, a gate)
 *    fader                  (2026-12-20, lanes only) the TRACK's fader is multiplied by 1 + depth * y over the lane's
 *                           stretch: after the track's compressor and amp, where a clip's level only drives them.
 *                           A section that is too loud comes down without changing its tone (Engine.faders)
 *    cN.depth / cN.rate     another curve of the same clip, N counted from 1 and always a LATER one (so a chain
 *                           can never loop): its depth is multiplied by 1 + depth * y, or its speed is
 *
 *  A clip's own curves run in the clip's time. A lane (Lane) holds one in timeline time for every clip on a track.
 *  Curves are values: nothing changes one after it is made (an edit swaps a clip's whole list), so clips, notes of an
 *  instrument, undo snapshots and the audio thread all share them freely.
 *
 *  File form, one token:  crv=target/depth/len/flags/x:y;x:y;...   flags: l loop, s smooth, h hold (steps), - none. */
public final class Curve {
    public static final int MAX = 8, MAX_POINTS = 32;   // curves per clip, points per curve
    public static final int LINEAR = 0, SMOOTH = 1, HOLD = 2;
    public static final String VOLUME = "volume", FADER = "fader";
    public static final int T_NONE = -1, T_VOLUME = -2, T_DEPTH = -3, T_RATE = -4, T_FADER = -5;

    public final String target; public final double depth, len; public final boolean loop; public final int interp;
    public final double[] x, y;
    public final int chainTo;                          // cN.depth / cN.rate: N - 1; else -1
    public final int chainKind;                        // T_DEPTH / T_RATE / T_VOLUME / T_NONE (a param)
    private final int[] idx = new int[TYPE_NAMES.length];   // the target's param index per clip type (-1: that type has none)

    public Curve(String target, double depth, double len, boolean loop, int interp, double[] x, double[] y) {
        this.target = target; this.depth = depth; this.len = Math.max(0, len); this.loop = loop;
        this.interp = interp < 0 || interp > HOLD ? LINEAR : interp;
        int n = Math.min(MAX_POINTS, Math.min(x.length, y.length));
        if (n == 0) { x = new double[]{0, 1}; y = new double[]{0, 0}; n = 2; }
        this.x = new double[n]; this.y = new double[n];
        for (int i = 0; i < n; i++) {
            double xv = Math.max(0, Math.min(1, x[i]));
            this.x[i] = i > 0 ? Math.max(this.x[i - 1], xv) : xv;
            this.y[i] = Math.max(-1, Math.min(1, y[i]));
        }
        int ck = T_NONE, ct = -1;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("c(\\d+)\\.(depth|rate)").matcher(target);
        if (m.matches()) { ct = Integer.parseInt(m.group(1)) - 1; ck = m.group(2).equals("depth") ? T_DEPTH : T_RATE; }
        else if (target.equals(VOLUME)) ck = T_VOLUME;
        else if (target.equals(FADER)) ck = T_FADER;
        chainTo = ct; chainKind = ck;
        for (int t = 0; t < idx.length; t++) idx[t] = ck == T_NONE ? curveTarget(t, idxOf(t, target)) : -1;
    }
    public Curve withTarget(String t) { return new Curve(t, depth, len, loop, interp, x, y); }
    public Curve withDepth(double d) { return new Curve(target, d, len, loop, interp, x, y); }
    public Curve withLen(double l) { return new Curve(target, depth, l, loop, interp, x, y); }
    public Curve withLoop(boolean l) { return new Curve(target, depth, len, l, interp, x, y); }
    public Curve withInterp(int i) { return new Curve(target, depth, len, loop, i, x, y); }
    public Curve withPoints(double[] nx, double[] ny) { return new Curve(target, depth, len, loop, interp, nx, ny); }

    /** The param index this curve moves on a clip of `type`, or -1. */
    public int paramIdx(int type) { return idx[type]; }
    public boolean isVolume() { return chainKind == T_VOLUME; }
    public boolean isFader() { return chainKind == T_FADER; }
    public boolean isChain() { return chainKind == T_DEPTH || chainKind == T_RATE; }

    /** Which params a curve may move: everything continuous. Switches and counts are read as whole numbers, and the
     *  harmonic controls rebuild per-partial tables when they move (a curve would do that every sample). Returns i, or -1. */
    public static int curveTarget(int type, int i) {
        if (i < 0 || discrete(type, i) || quantised(type)[i]) return -1;
        String n = spec(type, i).name();
        return n.equals("start") || n.equals("duck from") ? -1 : i;
    }

    /** The shape at phase u (0..1). */
    public double at(double u) {
        int n = x.length;
        if (u <= x[0]) return y[0];
        if (u >= x[n - 1]) return y[n - 1];
        int lo = 0, hi = n - 1;
        while (hi - lo > 1) { int mid = (lo + hi) >>> 1; if (x[mid] <= u) lo = mid; else hi = mid; }
        if (interp == HOLD) return y[lo];
        double w = x[hi] - x[lo];
        double f = w <= 1e-12 ? 1 : (u - x[lo]) / w;
        if (interp == SMOOTH) f = f * f * (3 - 2 * f);
        return y[lo] + (y[hi] - y[lo]) * f;
    }
    /** The phase after `cycles` passes: a loop wraps, a single pass stops at its end. */
    public double phase(double cycles) {
        if (loop) return cycles - Math.floor(cycles);
        return cycles < 0 ? 0 : cycles > 1 ? 1 : cycles;
    }

    public String token() {
        StringBuilder sb = new StringBuilder("crv=").append(target).append('/').append(fmtNum5(depth)).append('/').append(fmtNum5(len)).append('/');
        String fl = (loop ? "l" : "") + (interp == SMOOTH ? "s" : interp == HOLD ? "h" : "");
        sb.append(fl.isEmpty() ? "-" : fl).append('/');
        for (int i = 0; i < x.length; i++) sb.append(i > 0 ? ";" : "").append(fmtNum5(x[i])).append(':').append(fmtNum5(y[i]));
        return sb.toString();
    }
    /** Reads the value of a crv= token (the part after `crv=`). Throws IllegalArgumentException with the reason. */
    public static Curve parse(String s) {
        String[] f = s.split("/");
        if (f.length != 5) throw new IllegalArgumentException("a curve is target/depth/len/flags/points");
        try {
            String[] pts = f[4].split(";");
            if (pts.length < 2 || pts.length > MAX_POINTS) throw new IllegalArgumentException("a curve takes 2.." + MAX_POINTS + " points");
            double[] x = new double[pts.length], y = new double[pts.length];
            for (int i = 0; i < pts.length; i++) {
                String[] xy = pts[i].split(":");
                if (xy.length != 2) throw new IllegalArgumentException("point `" + pts[i] + "` is not x:y");
                x[i] = Double.parseDouble(xy[0]); y[i] = Double.parseDouble(xy[1]);
            }
            for (char ch : f[3].toCharArray()) if ("lsh-".indexOf(ch) < 0) throw new IllegalArgumentException("unknown curve flag `" + ch + "`");
            return new Curve(f[0], Double.parseDouble(f[1]), Double.parseDouble(f[2]), f[3].contains("l"),
                             f[3].contains("s") ? SMOOTH : f[3].contains("h") ? HOLD : LINEAR, x, y);
        } catch (NumberFormatException e) { throw new IllegalArgumentException("bad number in curve `" + s + "`"); }
    }
    /** What is wrong with this curve as the k-th (from 0) of n on a clip of `type`; null when it is fine. */
    public String problem(int type, int k, int n) {
        if (isChain()) return chainTo <= k || chainTo >= n ? "curve " + (k + 1) + " can only move a later curve (c" + (k + 2) + " on), not " + target : null;
        if (isVolume()) return null;
        if (isFader()) return "curve on `fader`: the fader is a track's, so only a lane can move it";
        int pi = idxOf(type, target);
        if (pi < 0) return "curve on `" + target + "`: " + TYPE_NAMES[type] + " has no such param";
        return curveTarget(type, pi) < 0 ? "curve on `" + target + "`: a curve cannot move that param (a switch, a count or a harmonic control)" : null;
    }

    /** A lane: a curve in timeline time, for every clip on a track (track -1: every track). Outside its span it adds
     *  nothing. Chains do not cross into lanes: a lane moves a param or the volume.
     *  File form:  lane <track|all> <start> <dur> <curve token without the crv=> [g=<link>] [s=<shape>]
     *  The last two are the lab's (2026-12-24) and change nothing that sounds: lanes of one link are one curve on several
     *  tracks, lanes of one shape name are drawn from the same points. A reader that does not know them skips them. */
    public static final class Lane {
        public final int track; public final double start, dur; public final Curve curve;
        public final int group; public final String shape;   // 0 / null: none
        public Lane(int track, double start, double dur, Curve curve) { this(track, start, dur, curve, 0, null); }
        public Lane(int track, double start, double dur, Curve curve, int group, String shape) {
            this.track = track; this.start = start; this.dur = Math.max(0.001, dur); this.curve = curve; this.group = group; this.shape = shape;
        }
        public Lane at(int track, double start, double dur) { return new Lane(track, start, dur, curve, group, shape); }
        public Lane with(Curve c) { return new Lane(track, start, dur, c, group, shape); }
        public Lane linked(int g) { return new Lane(track, start, dur, curve, g, shape); }
        public Lane named(String s) { return new Lane(track, start, dur, curve, group, s); }
        public double end() { return start + dur; }
        public boolean covers(Clip c) { return !curve.isFader() && (track < 0 || track == c.track) && c.start < end() && c.end() > start && (curve.isVolume() || curve.paramIdx(c.type) >= 0); }
        /** A fader lane's gain at timeline time t: 1 outside its stretch, never below 0. */
        public double faderAt(double t) {
            if (t < start || t >= end()) return 1;
            return Math.max(0, 1 + curve.depth * curve.at(curve.phase((t - start) / (curve.len > 0 ? curve.len : dur))));
        }
        /** A fader lane that turns a stretch of a track by `db` (0.02 s ramps inside its ends, so nothing clicks): the
         *  stretch should begin a ramp before the first note it is for. */
        public static Lane trim(int track, double start, double dur, double db) {
            double e = Math.min(0.25, 0.02 / Math.max(0.001, dur));
            return new Lane(track, start, dur, new Curve(FADER, Math.pow(10, db / 20) - 1, 0, false, LINEAR, new double[]{0, e, 1 - e, 1}, new double[]{0, 1, 1, 0}));
        }
        /** The dB a flat fader lane turns its track by (its depth at y = 1). */
        public double trimDb() { return 20 * Math.log10(Math.max(1e-6, 1 + curve.depth)); }
        public String line() { return String.format(Locale.ROOT, "lane %s %.4f %.4f %s%s%s%n", track < 0 ? "all" : String.valueOf(track), start, dur, curve.token().substring(4), group > 0 ? " g=" + group : "", shape != null ? " s=" + shape : ""); }
        public static Lane parse(String[] t) {
            if (t.length < 5) throw new IllegalArgumentException("a lane line needs: lane track|all start dur curve");
            try {
                Curve c = Curve.parse(t[4]);
                if (c.isChain()) throw new IllegalArgumentException("a lane moves a param or the volume, not another curve");
                int g = 0; String sh = null;
                for (int i = 5; i < t.length; i++) if (t[i].startsWith("g=")) g = Math.max(0, Integer.parseInt(t[i].substring(2))); else if (t[i].startsWith("s=") && t[i].length() > 2) sh = t[i].substring(2);
                return new Lane(t[1].equals("all") ? -1 : Integer.parseInt(t[1]), Double.parseDouble(t[2]), Double.parseDouble(t[3]), c, g, sh);
            } catch (NumberFormatException e) { throw new IllegalArgumentException("bad number in lane line"); }
        }
    }
    /** The fader lanes by track (an `all` lane on every one), for Engine.faders; null when there are none. */
    public static Lane[][] faders(List<Lane> lanes) {
        Lane[][] out = null;
        if (lanes != null) for (Lane l : lanes) {
            if (!l.curve.isFader()) continue;
            if (out == null) out = new Lane[TRACKS][];
            for (int tr = 0; tr < TRACKS; tr++) {
                if (l.track >= 0 && l.track != tr) continue;
                out[tr] = out[tr] == null ? new Lane[]{l} : Arrays.copyOf(out[tr], out[tr].length + 1);
                out[tr][out[tr].length - 1] = l;
            }
        }
        return out;
    }
    /** Hangs each lane on the clips it covers (Clip.lanes), replacing what was there. Call after loading a project and
     *  after any edit that moves clips or lanes. */
    public static void attach(List<Clip> clips, List<Lane> lanes) {
        for (Clip c : clips) {
            Lane[] hit = null; int n = 0;
            if (lanes != null) for (Lane l : lanes) if (l.covers(c)) { if (hit == null) hit = new Lane[lanes.size()]; hit[n++] = l; }
            Lane[] now = hit == null ? null : Arrays.copyOf(hit, n);
            if (!Arrays.equals(now, c.lanes)) c.lanes = now;
        }
    }
}
