import java.nio.file.*;
import java.util.*;
import sfxlab.runtime.*;

/** What the track effects cost: the amp, its `double`, the compressor (2026-12-19). SongCost times clips only; the
 *  amps and compressors run after them, one track after another on the thread that mixes the block, so no number of
 *  workers shares them out.
 *    javac -d /tmp/fxcost $(find runtime -name "*.java") SfxLab.java tools/bench/FxCost.java
 *    java -Djava.awt.headless=true -cp /tmp/fxcost FxCost [project.sfx ...]
 *  First a table from a synthetic track (one held osc note), on one thread, in cores (seconds of work per second of
 *  audio): the note alone, then what each effect adds. Then each project given, played as the game plays it
 *  (Engine.renderBlock, clips over the worker pool) with its effects and without: the mean as a share of real time
 *  and the slowest block against the 5.8 ms a block lasts. */
public class FxCost {
    static double[] run(List<Clip> cs, double[][] amps, double[][] comps, double[] tvol, boolean[] mute, double secs) {
        double best = 1e9, worst = 0;
        for (int pass = 0; pass < 3; pass++) {   // the first warms the JIT; the better of the next two
            Engine e = new Engine();
            e.amps = amps; e.comps = comps;
            double[] l = new double[Sfx.BLOCK], r = new double[Sfx.BLOCK];
            int blocks = (int) (secs * Sfx.SR / Sfx.BLOCK);
            ArrayList<Clip> live = new ArrayList<>();
            long t0 = System.nanoTime(); double w = 0;
            for (int b = 0; b < blocks; b++) {
                double t = e.t, t1 = t + Sfx.BLOCK / (double) Sfx.SR;
                live.clear();
                for (Clip c : cs) if (c.start < t1 && c.end() + 0.02 > t) live.add(c);   // as the game's player hands the engine a block's clips
                e.voices.keySet().removeIf(c -> !live.contains(c));
                long b0 = System.nanoTime();
                e.renderBlock(live, null, mute, tvol, l, r, Sfx.BLOCK);
                w = Math.max(w, (System.nanoTime() - b0) / 1e6);
            }
            double cores = (System.nanoTime() - t0) / 1e9 / (blocks * Sfx.BLOCK / (double) Sfx.SR);
            if (pass > 0 && cores < best) { best = cores; worst = w; }
        }
        return new double[]{best, worst};
    }
    static Clip note(int track, double dur) {
        Clip c = new Clip("n", Sfx.OSC, track, 0, dur, 11 + track);
        c.p[Sfx.P_PITCH] = -5 + 2 * track; c.p[Sfx.P_LEVEL] = 0.6; c.p[Sfx.P_CUT] = 0.6;
        c.p[Sfx.NCOMMON + Sfx.OS_MIX] = 0.4;
        return c;
    }
    static double[][] on(double[] p, int... tracks) { double[][] a = new double[Sfx.TRACKS][]; for (int t : tracks) a[t] = p.clone(); return a; }

    public static void main(String[] args) throws Exception {
        System.setProperty("java.awt.headless", "true");
        Samples.loader = SfxLab::decodeSample;
        double S = 20;
        List<Clip> one = List.of(note(0, S));
        double[] dbl = Amp.defaults(); dbl[Amp.DOUBLE] = 0.85;
        double base = run(one, null, null, null, null, S)[0];
        double empty = run(List.of(), null, null, null, null, S)[0];
        System.out.println("one thread, cores (1.00 = a whole core for as long as the music plays)");
        System.out.printf(Locale.ROOT, "  %-58s %.4f%n", "nothing: the echo, the room and the limiter", empty);
        System.out.printf(Locale.ROOT, "  %-58s %.4f%n", "one osc note (both oscillators), with the above", base);
        Object[][] rows = {
            {"an amp on its track", on(Amp.defaults(), 0), null},
            {"an amp with `double` (two amps, and the note twice)", on(dbl, 0), null},
            {"a compressor on its track", null, on(Comp.defaults(), 0)},
            {"a compressor, then an amp", on(Amp.defaults(), 0), on(Comp.defaults(), 0)},
            {"an amp on a track where nothing is playing", on(Amp.defaults(), 5), null},
            {"a doubled amp on a track where nothing is playing", on(dbl, 5), null},
            {"a compressor on a track where nothing is playing", null, on(Comp.defaults(), 5)},
        };
        for (Object[] r : rows)
            System.out.printf(Locale.ROOT, "  + %-56s %+.4f%n", r[0], run(one, (double[][]) r[1], (double[][]) r[2], null, null, S)[0] - base);
        ArrayList<Clip> twelve = new ArrayList<>();
        int[] all = new int[12];   // twelve of the tracks (all there were until 2026-12-20), so the figures compare with the earlier ones
        for (int t = 0; t < 12; t++) { twelve.add(note(t, S)); all[t] = t; }
        double b12 = run(twelve, null, null, null, null, S)[0];
        System.out.printf(Locale.ROOT, "  %-58s %.4f%n", "twelve tracks, a note on each (wall time, clips on the pool)", b12);
        double[] w;
        w = run(twelve, on(Amp.defaults(), all), null, null, null, S);
        System.out.printf(Locale.ROOT, "  + %-56s %+.4f   slowest block %.2f ms of 5.8%n", "an amp on every one", w[0] - b12, w[1]);
        w = run(twelve, on(dbl, all), on(Comp.defaults(), all), null, null, S);
        System.out.printf(Locale.ROOT, "  + %-56s %+.4f   slowest block %.2f ms of 5.8%n", "a compressor and a doubled amp on every one", w[0] - b12, w[1]);

        for (String f : args) {
            List<String> lines = Files.readAllLines(Path.of(f));
            double[] tvol = new double[Sfx.TRACKS]; Arrays.fill(tvol, 1);
            boolean[] mute = new boolean[Sfx.TRACKS];
            List<Clip> cs = SfxFormat.parseProjectNotes(lines, new boolean[1], tvol, mute, null);
            cs = Guitarist.performProject(lines, cs);
            double[][] amps = Amp.parse(lines), comps = Comp.parse(lines);
            int na = 0, nd = 0, nc = 0;
            for (int t = 0; t < Sfx.TRACKS; t++) { if (amps[t] != null) { na++; if (amps[t][Amp.DOUBLE] > 0) nd++; } if (comps[t] != null) nc++; }
            double end = Sfx.timelineEnd(cs);
            for (Clip c : cs) { if (c.type == Sfx.PARTIALS && c.file != null) Partials.partials(c, true); if (Sfx.sampled(c)) Samples.sample(c.file); }
            double[] with = run(cs, amps, comps, tvol, mute, end), without = run(cs, null, null, tvol, mute, end);
            System.out.printf(Locale.ROOT, "%n%s: %d clips, %.0f s, %d amps (%d doubled), %d compressors, %d workers%n", Path.of(f).getFileName(), cs.size(), end, na, nd, nc, Engine.POOL_N);
            System.out.printf(Locale.ROOT, "  as written:           %.2f of real time, slowest block %.1f ms of 5.8%n", with[0], with[1]);
            System.out.printf(Locale.ROOT, "  without its effects:  %.2f of real time, slowest block %.1f ms of 5.8%n", without[0], without[1]);
        }
        System.exit(0);
    }
}
