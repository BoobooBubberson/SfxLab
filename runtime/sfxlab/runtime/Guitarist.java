package sfxlab.runtime;

import java.util.*;
import static sfxlab.runtime.Sfx.*;

/** A guitarist on a track (2026-12-15): plays the notes written there the way hands on a guitar would. Nothing in the
 *  engine changes; this turns the written clips into the performed ones, and whoever plays a project (the lab, the
 *  exporter, the mod's score player) hands those to the engine instead:
 *
 *    strings   every note is put on a string, at a fret a hand could reach: a chord is voiced across the strings low
 *              to high in the shape with the smallest stretch near where the hand already is (a C, E, G, C, E stack
 *              comes out as the open C chord). A new note on a string cuts the one ringing there, so lines and chords
 *              overlap as a guitar's do, not as a piano's
 *    strum     a chord's notes are spread across the strings: down-strokes low string first, up-strokes high first,
 *              `strum` ms between strings (a little uneven), each string a touch quieter than the one before (`accent`).
 *              `pattern` 0: the strumming hand swings like a pendulum on the track's grid (eighths, or sixteenths if
 *              chords come that close), down on the beat, up between; 1: down-strokes only (chugs)
 *    ring      0: notes as written; 1: each note rings until its string is played again (at most 3 s more)
 *    scratch   a muted strum ("chk") where a chord lets go before the next, this loud (0 off; plucks only)
 *    tuning    0 standard, 1 drop D, 2 D standard, 3 drop C
 *    legato    0: every note is picked. Above: in a run of single notes on one string, a note that comes within this
 *              part of a beat of the one before it (0.25: sixteenths and faster) at another fret is hammered on or
 *              pulled off: not picked (its pick layer is left out), it carries on from that string's note alone, so
 *              chords and other strings ring on under the run. A chord, a note on a new string, and the same note
 *              again are always picked. Notes written legato (the lab's B) stay as written
 *    anchor    (2026-12-21, plucks with a `pick pos`) 0: the pick is at the instrument's `pick pos` of whatever length
 *              of string sounds, so the same harmonics are loud on every note. 1: the picking hand stays where it is,
 *              `pick pos` of the open string from the bridge: fretting higher leaves a shorter string under the same
 *              hand, so the pick is further along it (an octave up: twice) and the comb stays put in Hz on each
 *              string, a formant the notes move through
 *    wander    (the same notes) the hand does not stay exactly put: it drifts along the string over a few bars and
 *              lands a little differently each stroke, up to half an octave of `pick pos` either way at 1. A chord's
 *              strings share the stroke's place
 *
 *  Settings per track as `guitar <track> key=value...` (0-based); older builds skip the line. A Performer keeps the
 *  performed clips the same objects from call to call (the engine's voices are keyed by clip), updated in place. */
public final class Guitarist {
    public static final PSpec[] SPECS = {
        new PSpec("strum", 0, 15, 5),
        new PSpec("pattern", 0, 1, 0),
        new PSpec("accent", 0, 1, 0.5),
        new PSpec("ring", 0, 1, 0),
        new PSpec("scratch", 0, 1, 0),
        new PSpec("tuning", 0, 3, 0),
        new PSpec("legato", 0, 1, 0),
        new PSpec("anchor", 0, 1, 0),
        new PSpec("wander", 0, 1, 0),
    };
    public static final int STRUM = 0, PATTERN = 1, ACCENT = 2, RING = 3, SCRATCH = 4, TUNING = 5, LEGATO = 6, ANCHOR = 7, WANDER = 8;
    static final double HAMMER = 0.15;       // the `legato` a hammered note is given (under 0.4: no slide)
    static final double STRIKE_S = 0.1;      // a noise layer shorter than this is the pick: a hammered note has none
    public static final String[] TUNING_NAMES = {"standard", "drop D", "D standard", "drop C"};
    public static final String[] PATTERN_NAMES = {"pendulum", "downs"};
    /** Open strings, low to high, in semitones from A2 (the pitch param's zero). */
    static final int[][] TUNINGS = {{-5, 0, 5, 10, 14, 19}, {-7, 0, 5, 10, 14, 19}, {-7, -2, 3, 8, 12, 17}, {-9, -2, 3, 8, 12, 17}};
    static final int FRETS = 22;
    static final int PICK_POS = NCOMMON + 5;   // the pluck's `pick pos`
    static final double SPECS_PICK_MAX = 0.5;  // its top: the middle of the string
    static final double WANDER_OCT = 0.5;      // `wander` 1: the pick up to this many octaves of position either way
    static final double DRIFT_BEATS = 8;       // the hand's drift: a new place to head for every this many beats
    /** Where the hand has drifted to at t, -1..1: smooth between a place hashed for each DRIFT_BEATS on the track. */
    static double drift(int track, double t, double beat) {
        double x = t / (DRIFT_BEATS * beat);
        long i = (long) Math.floor(x);
        double f = x - i; f = f * f * (3 - 2 * f);
        double a = h01(track * 7919L + i, 43) * 2 - 1, b = h01(track * 7919L + i + 1, 43) * 2 - 1;
        return a + (b - a) * f;
    }
    static final double CHORD_WIN = 0.03;   // notes starting this close together are one chord

    public static boolean discrete(int i) { return i == PATTERN || i == TUNING; }
    public static String key(int i) { return SPECS[i].name(); }
    public static double[] defaults() {
        double[] p = new double[SPECS.length];
        for (int i = 0; i < p.length; i++) p[i] = SPECS[i].def();
        return p;
    }
    public static String line(int tr, double[] p) {
        StringBuilder sb = new StringBuilder("guitar ").append(tr);
        for (int i = 0; i < SPECS.length; i++) sb.append(' ').append(key(i)).append('=').append(Amp.fmt(p[i]));
        return sb.append('\n').toString();
    }
    /** Every track's guitarist from a project's lines: null where a track has none. */
    public static double[][] parse(List<String> lines) {
        double[][] out = new double[TRACKS][];
        for (String line : lines) {
            String[] t = line.trim().split("\\s+");
            if (t.length < 2 || !t[0].equals("guitar")) continue;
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
    /** A project's tempo (its `tempo` line), or 0. */
    public static double bpm(List<String> lines) {
        for (String line : lines) {
            String[] t = line.trim().split("\\s+");
            if (t.length >= 2 && t[0].equals("tempo")) try { return Double.parseDouble(t[1]); } catch (NumberFormatException ignored) {}
        }
        return 0;
    }
    /** For a score player: a project's clips as its guitarists play them (the clips as they are where there are none). */
    public static List<Clip> performProject(List<String> lines, List<Clip> clips) {
        double[][] g = parse(lines);
        for (double[] p : g) if (p != null) return new Performer().perform(clips, g, bpm(lines), 0);
        return clips;
    }

    /** One note as voiced: its clip, string (-1: none fits) and fret. */
    public record Voiced(Clip c, int string, int fret) {}

    /** Voices one chord (or a single note): notes low to high onto strings low to high, every fret within reach. Among
     *  the shapes that fit, the one with the least stretch, lowest on the neck and nearest the hand's last position.
     *  Notes that fit no string (more notes than strings, or out of range) get string -1 and are played as written. */
    public static List<Voiced> voice(List<Clip> notes, int[] open, double[] hand) {
        int k = notes.size(), n = open.length;
        ArrayList<Clip> byPitch = new ArrayList<>(notes);
        byPitch.sort(Comparator.comparingDouble((Clip c) -> c.p[P_PITCH]).thenComparingDouble(c -> c.start));
        int[] best = null; double bestCost = Double.MAX_VALUE;
        if (k <= n) {
            int[] pick = new int[k];
            // every increasing choice of k strings out of n (at most 6 choose 3 = 20)
            int[] idx = new int[k];
            for (int i = 0; i < k; i++) idx[i] = i;
            while (true) {
                boolean ok = true; int lo = 99, hi = -1; double sum = 0; int fretted = 0;
                for (int i = 0; i < k && ok; i++) {
                    int f = (int) Math.round(byPitch.get(i).p[P_PITCH]) - open[idx[i]];
                    if (f < 0 || f > FRETS) ok = false;
                    else if (f > 0) { lo = Math.min(lo, f); hi = Math.max(hi, f); sum += f; fretted++; }
                    pick[i] = f;
                }
                if (ok) {
                    int span = fretted > 0 ? hi - lo : 0;
                    if (span <= 4) {   // a hand spans four or five frets
                        double pos = fretted > 0 ? sum / fretted : 0;
                        double cost = 2.0 * span + 0.15 * pos + (hand[0] >= 0 && fretted > 0 ? 0.25 * Math.abs(pos - hand[0]) : 0);
                        // strings skipped inside the chord are hard to strum past: a small cost each
                        cost += 0.6 * (idx[k - 1] - idx[0] + 1 - k);
                        if (cost < bestCost) { bestCost = cost; best = idx.clone(); }
                    }
                }
                int i = k - 1;
                while (i >= 0 && idx[i] == n - k + i) i--;
                if (i < 0) break;
                idx[i]++;
                for (int j = i + 1; j < k; j++) idx[j] = idx[j - 1] + 1;
            }
        }
        ArrayList<Voiced> out = new ArrayList<>();
        if (best == null) {   // greedily: each note, low to high, on the lowest free string it fits
            boolean[] used = new boolean[n];
            for (Clip c : byPitch) {
                int pitch = (int) Math.round(c.p[P_PITCH]), s = -1, f = 0;
                for (int j = 0; j < n; j++) {
                    int fr = pitch - open[j];
                    if (!used[j] && fr >= 0 && fr <= FRETS && (hand[0] < 0 || Math.abs(fr - hand[0]) <= 7 || fr == 0)) { s = j; f = fr; break; }
                }
                if (s >= 0) used[s] = true;
                out.add(new Voiced(c, s, f));
            }
            return out;
        }
        double sum = 0; int fretted = 0;
        for (int i = 0; i < k; i++) {
            int f = (int) Math.round(byPitch.get(i).p[P_PITCH]) - open[best[i]];
            out.add(new Voiced(byPitch.get(i), best[i], f));
            if (f > 0) { sum += f; fretted++; }
        }
        if (fretted > 0) hand[0] = sum / fretted;
        return out;
    }

    /** Keeps the performed clips across calls: the same objects, updated in place, as long as their notes exist. */
    public static final class Performer {
        final IdentityHashMap<Clip, Clip> copies = new IdentityHashMap<>();
        final IdentityHashMap<Clip, ArrayList<Clip>> scratches = new IdentityHashMap<>();
        List<Clip> last = List.of();
        long lastSeq = Long.MIN_VALUE; int lastSize = -1; double lastBpm = -1; String lastSet = "";
        /** The clip performing note c, or c itself when its track has no guitarist. */
        public Clip performed(Clip c) { Clip p = copies.get(c); return p != null ? p : c; }
        public boolean active() { return !copies.isEmpty(); }

        /** The clips as played: those on a guitarist's track replaced by their performed copies, the scratches added.
         *  seq: anything that changes whenever a note changes (the lab's edit counter); with the same seq, settings,
         *  tempo and clip count the last answer comes back as it was. 0 recomputes every time. */
        public List<Clip> perform(List<Clip> clips, double[][] guitar, double bpm, long seq) {
            boolean any = false;
            if (guitar != null) for (double[] p : guitar) if (p != null) { any = true; break; }
            if (!any) { copies.clear(); scratches.clear(); last = clips; return clips; }
            String set = Arrays.deepToString(guitar);
            if (seq != 0 && seq == lastSeq && clips.size() == lastSize && bpm == lastBpm && set.equals(lastSet)) return last;
            lastSeq = seq; lastSize = clips.size(); lastBpm = bpm; lastSet = set;
            double beat = 60.0 / (bpm > 0 ? bpm : 120);
            ArrayList<Clip> out = new ArrayList<>(clips.size() + 16);
            IdentityHashMap<Clip, Boolean> live = new IdentityHashMap<>();
            ArrayList<ArrayList<Clip>> byTrack = new ArrayList<>();
            for (int i = 0; i < TRACKS; i++) byTrack.add(new ArrayList<>());
            for (Clip c : clips) {
                if (c.track >= 0 && c.track < TRACKS && guitar[c.track] != null) byTrack.get(c.track).add(c);
                else out.add(c);
            }
            for (int tr = 0; tr < TRACKS; tr++) {
                ArrayList<Clip> notes = byTrack.get(tr);
                if (notes.isEmpty()) continue;
                performTrack(notes, guitar[tr], beat, out, live);
            }
            copies.keySet().removeIf(c -> !live.containsKey(c));
            scratches.keySet().removeIf(c -> !live.containsKey(c));
            last = out;
            return out;
        }

        Clip copyOf(Clip src) {
            Clip d = copies.get(src);
            if (d == null) { d = new Clip(src.name, src.type, src.track, src.start, src.dur, src.seed); copies.put(src, d); }
            sync(d, src);
            return d;
        }
        static void sync(Clip d, Clip src) {
            d.name = src.name; d.type = src.type; d.track = src.track; d.seed = src.seed; d.start = src.start; d.dur = src.dur;
            if (d.p == null || d.p.length != src.p.length) d.p = src.p.clone(); else System.arraycopy(src.p, 0, d.p, 0, src.p.length);
            d.file = src.file; d.keyed = src.keyed; d.curves = src.curves; d.lanes = src.lanes; d.mod = src.mod;
            d.pa = src.pa; d.paFloor = src.paFloor; d.paMin = src.paMin; d.id = src.id;
            d.legPrev = null;
        }

        static int notesIn(List<Clip> ch) { int n = 0; for (Clip c : ch) if (c.type != NOISE) n++; return n; }
        void performTrack(ArrayList<Clip> notes, double[] g, double beat, ArrayList<Clip> out, IdentityHashMap<Clip, Boolean> live) {
            notes.sort(Comparator.comparingDouble((Clip c) -> c.start));
            int[] open = TUNINGS[(int) Math.round(g[TUNING])];
            // chords: notes starting within CHORD_WIN of the first of them
            ArrayList<ArrayList<Clip>> chords = new ArrayList<>();
            for (Clip c : notes) {
                if (!chords.isEmpty()) {
                    ArrayList<Clip> lastCh = chords.get(chords.size() - 1);
                    if (c.start - lastCh.get(0).start < CHORD_WIN) { lastCh.add(c); continue; }
                }
                ArrayList<Clip> ch = new ArrayList<>(); ch.add(c); chords.add(ch);
            }
            // the strumming hand's grid: sixteenths if two chords ever come a sixteenth apart, else eighths
            double unit = beat / 2;
            for (int i = 1; i < chords.size(); i++)
                if (notesIn(chords.get(i)) > 1 && notesIn(chords.get(i - 1)) > 1 && chords.get(i).get(0).start - chords.get(i - 1).get(0).start < beat * 0.375) { unit = beat / 4; break; }
            double strum = g[STRUM] / 1000.0, accent = g[ACCENT], ring = g[RING], scratch = g[SCRATCH];
            boolean downsOnly = g[PATTERN] >= 0.5;
            double[] hand = {-1};
            // per string, the performed notes in time order, for the cuts
            ArrayList<ArrayList<Clip>> onString = new ArrayList<>();
            IdentityHashMap<Clip, Double> mutedAt = new IdentityHashMap<>();   // a scratch's hand mutes its chord there
            IdentityHashMap<Clip, Boolean> lone = new IdentityHashMap<>();     // performed notes played alone, not in a chord
            IdentityHashMap<Clip, ArrayList<Clip>> clicks = new IdentityHashMap<>();   // a performed note's pick layers
            for (int s = 0; s < open.length; s++) onString.add(new ArrayList<>());
            double legT = g.length > LEGATO ? g[LEGATO] * beat : 0;
            double anchor = g.length > ANCHOR ? g[ANCHOR] : 0, wander = g.length > WANDER ? g[WANDER] : 0;
            List<Voiced> prevVs = null;
            for (int ci = 0; ci < chords.size(); ci++) {
                ArrayList<Clip> all = chords.get(ci), ch = new ArrayList<>(), riders = new ArrayList<>();
                // a noise clip is no note: a layered instrument's pick click or breath. It takes no string and cuts
                // nothing; it goes with a note of its chord (below), and a chord is its notes alone
                for (Clip c : all) (c.type == NOISE ? riders : ch).add(c);
                if (ch.isEmpty()) { for (Clip r : riders) { out.add(copyOf(r)); live.put(r, Boolean.TRUE); } continue; }
                IdentityHashMap<Clip, ArrayList<Clip>> ride = new IdentityHashMap<>();
                if (!riders.isEmpty()) {   // each with the note it is a layer of (sg_lead_pick: an sg_lead), one each while they last
                    ArrayList<Clip> free = new ArrayList<>(ch);
                    for (Clip r : riders) {
                        if (free.isEmpty()) free.addAll(ch);
                        Clip to = free.get(0);
                        for (Clip f : free) if (r.name.startsWith(f.name + "_") && !r.name.startsWith(to.name + "_")) { to = f; break; }
                        free.remove(to);
                        ride.computeIfAbsent(to, x -> new ArrayList<>()).add(r);
                    }
                }
                List<Voiced> vs = null;
                if (legT > 0 && ch.size() == 1 && prevVs != null) {
                    // a run: a lone note right after a note that ends as it starts stays on that note's string when
                    // the hand reaches (the nearest in pitch, after a chord), so the run can be hammered along it
                    Clip c = ch.get(0); Voiced from = null;
                    int pitch = (int) Math.round(c.p[P_PITCH]);
                    for (Voiced pv : prevVs) {
                        Clip q = pv.c();
                        if (pv.string() < 0 || c.start - q.start > legT + 0.002 || Math.abs(q.end() - c.start) > 0.03) continue;
                        int f = pitch - open[pv.string()];
                        if (f < 0 || f > FRETS || Math.abs(f - pv.fret()) > 5 || f == pv.fret()) continue;
                        if (from == null || Math.abs(q.p[P_PITCH] - pitch) < Math.abs(from.c().p[P_PITCH] - pitch)) from = pv;
                    }
                    if (from != null) {
                        int f = pitch - open[from.string()];
                        vs = List.of(new Voiced(c, from.string(), f));
                        if (f > 0) hand[0] = f;
                    }
                }
                if (vs == null) vs = voice(ch, open, hand);
                prevVs = vs;
                double t0 = ch.get(0).start;
                boolean up = !downsOnly && ch.size() > 1 && (Math.round(t0 / unit) & 1) == 1;
                // strum order: by string (unstrung notes at their pitch's place), low to high down, high to low up
                ArrayList<Voiced> order = new ArrayList<>(vs);
                order.sort(Comparator.comparingDouble((Voiced v) -> v.string() >= 0 ? v.string() : v.c().p[P_PITCH] / 5.0));
                if (up) Collections.reverse(order);
                double at = 0;
                int nStr = order.size();
                // where this stroke's pick lands, in octaves of `pick pos` off the hand's place: the drift, and the stroke's own
                double strokeOct = wander > 0 ? wander * WANDER_OCT * (0.7 * drift(ch.get(0).track, t0, beat) + 0.3 * (h01(ch.get(0).seed, 41) * 2 - 1)) : 0;
                for (int i = 0; i < nStr; i++) {
                    Voiced v = order.get(i);
                    Clip src = v.c();
                    Clip d = copyOf(src);
                    live.put(src, Boolean.TRUE);
                    if (src.type == PLUCK && (anchor > 0 || wander > 0) && src.p[PICK_POS] > 0) {
                        double oct = strokeOct + (v.string() >= 0 ? anchor * v.fret() / 12.0 : 0);
                        d.p[PICK_POS] = Math.min(SPECS_PICK_MAX, src.p[PICK_POS] * Math.pow(2, oct));
                    }
                    if (nStr > 1) {
                        if (i > 0) at += strum * (0.75 + 0.5 * h01(src.seed, 7 + i));
                        double lv = Math.pow(1 - 0.12 * accent, i) * (up ? 0.85 : 1);
                        if (up && nStr > 3 && i >= 4) lv *= 0.5;   // an up-stroke barely catches the low strings
                        d.p[P_LEVEL] = src.p[P_LEVEL] * lv;
                        double shift = Math.min(at, Math.max(0, src.dur - 0.02));
                        d.start = src.start + shift; d.dur = src.dur - shift;
                    }
                    if (v.string() >= 0) onString.get(v.string()).add(d);
                    out.add(d);
                    if (nStr == 1) lone.put(d, Boolean.TRUE);
                    ArrayList<Clip> rs = ride.get(src);
                    if (rs != null) for (Clip r : rs) {   // its click: when and as hard as the string is struck
                        Clip rd = copyOf(r);
                        live.put(r, Boolean.TRUE);
                        rd.start = r.start + (d.start - src.start);
                        if (src.p[P_LEVEL] > 1e-9) rd.p[P_LEVEL] = r.p[P_LEVEL] * d.p[P_LEVEL] / src.p[P_LEVEL];
                        out.add(rd);
                        if (r.dur < STRIKE_S) clicks.computeIfAbsent(d, x -> new ArrayList<>()).add(rd);
                    }
                }
                // a muted strum where the chord lets go before the next one comes (plucks: `mute` and the pick)
                ArrayList<Clip> scr = scratches.computeIfAbsent(ch.get(0), x -> new ArrayList<>());
                int made = 0;
                if (scratch > 0.001 && ch.size() > 1 && ci + 1 < chords.size()) {   // not after the last chord
                    double endW = 0;
                    for (Clip c : ch) endW = Math.max(endW, c.end());
                    double next = ci + 1 < chords.size() ? chords.get(ci + 1).get(0).start : Double.MAX_VALUE;
                    if (next - endW >= beat / 4 - 1e-6) {
                        for (Voiced v : vs) mutedAt.put(copies.get(v.c()), endW);
                        ArrayList<Voiced> so = new ArrayList<>(vs);
                        so.sort(Comparator.comparingDouble((Voiced v) -> -v.string()));   // the hand comes back up
                        double st = 0;
                        for (int i = 0; i < so.size(); i++) {
                            Clip src = so.get(i).c();
                            if (src.type != PLUCK) continue;
                            if (made == scr.size()) scr.add(new Clip("scratch", PLUCK, src.track, 0, 0, 0));
                            Clip k = scr.get(made++);
                            sync(k, src);
                            k.name = "scratch"; k.seed = src.seed * 31 + 17; k.curves = null;
                            k.start = endW + st; k.dur = 0.07;
                            k.p[P_LEVEL] = src.p[P_LEVEL] * 0.45 * scratch * Math.pow(0.9, i);
                            k.p[P_ATT] = 0.001; k.p[P_REL] = 0.02;
                            k.p[NCOMMON + 2] = 0.35;            // pick: soft
                            k.p[NCOMMON + 3] = 0;               // interval: one string
                            k.p[NCOMMON + 4] = 0;               // feedback
                            k.p[NCOMMON + 6] = 1;               // mute
                            k.p[NCOMMON + 7] = 0;               // legato
                            st += strum * 0.6;
                            out.add(k);
                        }
                        live.put(ch.get(0), Boolean.TRUE);
                    }
                }
                while (scr.size() > made) scr.remove(scr.size() - 1);
            }
            // legato: a lone note close after another fret on its string is hammered on (pulled off) from it
            if (legT > 0) {
                IdentityHashMap<Clip, Boolean> drop = new IdentityHashMap<>();
                for (ArrayList<Clip> ss : onString) {
                    ss.sort(Comparator.comparingDouble((Clip c) -> c.start));
                    for (int i = 1; i < ss.size(); i++) {
                        Clip d = ss.get(i), q = ss.get(i - 1);
                        if (!lone.containsKey(d) || d.type != q.type || (d.type != PLUCK && d.type != OSC)) continue;
                        int li = NCOMMON + (d.type == PLUCK ? 7 : OS_LEG);
                        if (d.p[li] > 0) continue;                                             // written legato: as written
                        if (d.start - q.start > legT + 0.002) continue;                         // not that fast: picked
                        if (ring <= 0 && d.start > q.end() + 0.03) continue;                    // the string has stopped
                        if (Math.round(d.p[P_PITCH]) == Math.round(q.p[P_PITCH])) continue;     // the same fret again: picked
                        if (q.type == PLUCK && q.p[NCOMMON + 6] >= 0.5) continue;               // off a palm-muted note: picked
                        d.p[li] = HAMMER; d.legPrev = q;
                        ArrayList<Clip> ck = clicks.get(d);
                        if (ck != null) for (Clip k : ck) drop.put(k, Boolean.TRUE);
                    }
                }
                if (!drop.isEmpty()) out.removeIf(drop::containsKey);
            }
            // a new note on a string cuts the one before; with `ring`, notes ring on toward the next on their string
            for (ArrayList<Clip> ss : onString) {
                ss.sort(Comparator.comparingDouble((Clip c) -> c.start));
                for (int i = 0; i < ss.size(); i++) {
                    Clip d = ss.get(i);
                    double next = i + 1 < ss.size() ? ss.get(i + 1).start : Double.MAX_VALUE;
                    double end = d.end();
                    boolean muted = d.type == PLUCK && d.p[NCOMMON + 6] >= 0.5;   // palm-muted notes don't ring on
                    if (ring > 0 && !muted) {
                        double target = Math.min(next + 0.005, end + 3.0);   // up to the next note on its string, which cuts it
                        if (target > end) end += ring * (target - end);
                    }
                    Double mt = mutedAt.get(d);
                    if (mt != null && end > mt + 0.005) { end = mt + 0.005; d.p[P_REL] = Math.min(d.p[P_REL], 0.008); }   // the chk mutes it
                    if (end > next) {   // cut: out over 8 ms, overlapping the new note by 5 (a legato note takes over there)
                        end = next + 0.005;
                        d.p[P_REL] = Math.min(d.p[P_REL], 0.008);
                    }
                    d.dur = Math.max(0.01, end - d.start);
                }
            }
        }
    }

    static double h01(long seed, int salt) {
        long z = seed * 0x9E3779B97F4A7C15L + salt * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L; z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL; z ^= z >>> 31;
        return (z >>> 11) / (double) (1L << 53);
    }
}
