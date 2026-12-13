import java.nio.file.*;
import java.util.*;
import sfxlab.runtime.*;

/** What a timeline project costs to play live, and where the cost is (an authoring aid: measure before pruning).
 *    javac -d /tmp/songcost $(find runtime -name "*.java") SfxLab.java tools/bench/SongCost.java
 *    java -Djava.awt.headless=true -cp /tmp/songcost SongCost projects/hen_raid_v2.sfx [--top 25]
 *  Plays the project twice on one thread (the first pass warms the JIT and is thrown away), block by block as
 *  Engine.renderBlock does, and times every clip's block on its own. Cost is in cores: seconds of one thread's work
 *  per second of audio. The game spreads the clips of a block over up to 8 workers and waits for the slowest, so the
 *  sum here over the worker count is the best it can do, and a busy second's peak matters more than the mean.
 *  Prints the whole, the busiest seconds, then the cost by clip type, by track and by instrument (clip name), each
 *  with its mean voices sounding and what one voice of it costs. The slowest single clip block is the floor under
 *  a block's wall time however many workers there are: one clip is never split. */
public class SongCost {
    static final class Sum { double ns; long voiceBlocks; int clips; }
    public static void main(String[] args) throws Exception {
        System.setProperty("java.awt.headless", "true");
        Path file = Path.of(args[0]);
        int top = 25;
        for (int i = 1; i < args.length; i++) if (args[i].equals("--top")) top = Integer.parseInt(args[++i]);
        Samples.loader = SfxLab::decodeSample;
        List<String> lines = Files.readAllLines(file);
        String[] trackName = new String[Sfx.TRACKS];
        for (String l : lines) {
            String[] t = l.trim().split("\\s+");
            if (t[0].equals("track")) for (String x : t) if (x.startsWith("name=")) trackName[Integer.parseInt(t[1])] = x.substring(5);
        }
        double[] tvol = new double[Sfx.TRACKS]; Arrays.fill(tvol, 1);
        boolean[] mute = new boolean[Sfx.TRACKS];
        List<Clip> cs = SfxFormat.parseProjectNotes(lines, new boolean[1], tvol, mute, null);
        double end = 0;
        for (Clip c : cs) end = Math.max(end, c.end());
        int blocks = (int) Math.ceil(end * Sfx.SR / Sfx.BLOCK);
        int secs = (int) Math.ceil(end);
        ArrayList<Clip> sorted = new ArrayList<>(cs);
        sorted.sort(Comparator.comparingDouble(c -> c.start));

        double[] perClip = null; double[] perSec = null; double[] postSec = null; int[] voicesSec = null; double slowest = 0, slowestAt = 0, slowClip = 0, slowClipAt = 0; Clip slowC = null;
        for (int pass = 0; pass < 2; pass++) {
            Engine e = new Engine();
            perClip = new double[cs.size()]; perSec = new double[secs + 1]; postSec = new double[secs + 1]; voicesSec = new int[secs + 1];
            slowest = 0; slowClip = 0;
            IdentityHashMap<Clip, Integer> index = new IdentityHashMap<>();
            for (int i = 0; i < cs.size(); i++) index.put(cs.get(i), i);
            double[] o = new double[6], out = new double[2];
            double[][] buf = new double[64][6 * Sfx.BLOCK]; boolean[][] on = new boolean[64][Sfx.BLOCK];
            ArrayList<Clip> act = new ArrayList<>();
            int next = 0;
            double[] ts = new double[Sfx.BLOCK + 1];
            for (int b = 0; b < blocks; b++) {
                ts[0] = e.t;
                for (int i = 0; i < Sfx.BLOCK; i++) ts[i + 1] = ts[i] + 1.0 / Sfx.SR;
                while (next < sorted.size() && sorted.get(next).start < ts[Sfx.BLOCK]) { Clip c = sorted.get(next++); if (!mute[c.track]) act.add(c); }
                final double t0 = ts[0];
                act.removeIf(c -> c.end() <= t0);
                int m = act.size();
                if (buf.length < m) { buf = new double[m * 2][6 * Sfx.BLOCK]; on = new boolean[m * 2][Sfx.BLOCK]; }
                int sec = (int) ts[0];
                double blockNs = 0;
                for (int k = 0; k < m; k++) {
                    Clip c = act.get(k); Voice v = e.voices.computeIfAbsent(c, Voice::new);
                    long n0 = System.nanoTime();
                    for (int i = 0; i < Sfx.BLOCK; i++) {
                        double lt = ts[i] - c.start;
                        if (lt < 0 || lt >= c.dur || !e.clipSample(c, v, lt, tvol, o)) { on[k][i] = false; continue; }
                        on[k][i] = true;
                        System.arraycopy(o, 0, buf[k], 6 * i, 6);
                    }
                    double ns = System.nanoTime() - n0;
                    perClip[index.get(c)] += ns; perSec[sec] += ns; blockNs += ns;
                    if (ns > slowClip) { slowClip = ns; slowClipAt = ts[0]; slowC = c; }
                }
                voicesSec[sec] += m;
                long n0 = System.nanoTime();
                for (int i = 0; i < Sfx.BLOCK; i++) {
                    double mixL = 0, mixR = 0, sendL = 0, sendR = 0, rvL = 0, rvR = 0;
                    for (int k = 0; k < m; k++) {
                        if (!on[k][i]) continue;
                        double[] q = buf[k]; int j = 6 * i;
                        mixL += q[j]; mixR += q[j + 1]; sendL += q[j + 2]; sendR += q[j + 3]; rvL += q[j + 4]; rvR += q[j + 5];
                    }
                    e.post(mixL, mixR, sendL, sendR, rvL, rvR, out);
                }
                double pn = System.nanoTime() - n0;
                postSec[sec] += pn; blockNs += pn;
                if (blockNs > slowest) { slowest = blockNs; slowestAt = ts[0]; }
            }
        }
        double total = 0, post = 0;
        for (int s = 0; s <= secs; s++) { total += perSec[s]; post += postSec[s]; }
        double blockS = Sfx.BLOCK / (double) Sfx.SR, bps = 1 / blockS;
        System.out.printf("%s: %d clips, %.1f s%n", file.getFileName(), cs.size(), end);
        System.out.printf("whole: %.2f cores mean on one thread (clips %.2f + mix and effects %.2f); slowest block %.1f ms for %.1f ms of audio, at %.1f s%n",
                (total + post) / 1e9 / end, total / 1e9 / end, post / 1e9 / end, slowest / 1e6, blockS * 1e3, slowestAt);
        System.out.printf("slowest single clip block: %.2f ms at %.1f s (%s %s, track %d)%n", slowClip / 1e6, slowClipAt,
                Sfx.TYPE_NAMES[slowC.type], slowC.type == Sfx.SAMPLE ? slowC.file : slowC.name, slowC.track);
        Integer[] order = new Integer[secs]; for (int i = 0; i < secs; i++) order[i] = i;
        final double[] ps = perSec; final double[] pp = postSec;
        Arrays.sort(order, (a, b) -> Double.compare(ps[b] + pp[b], ps[a] + pp[a]));
        System.out.print("busiest seconds (cores, voices):");
        for (int i = 0; i < Math.min(8, secs); i++) System.out.printf("  %d s %.2f, %.0f", order[i], (ps[order[i]] + pp[order[i]]) / 1e9, voicesSec[order[i]] / bps);
        System.out.println();
        System.out.print("by 4 s:");
        for (int s = 0; s < secs; s += 4) { double x = 0; for (int i = s; i < Math.min(secs, s + 4); i++) x += ps[i] + pp[i]; System.out.printf(" %.2f", x / 1e9 / Math.min(4, secs - s)); }
        System.out.println();

        Map<String, Sum> byType = new TreeMap<>(), byTrack = new TreeMap<>(), byInst = new TreeMap<>();
        for (int i = 0; i < cs.size(); i++) {
            Clip c = cs.get(i);
            if (mute[c.track]) continue;
            String tr = String.format("%2d %s", c.track, trackName[c.track] == null ? "" : trackName[c.track]);
            String nm = c.type == Sfx.SAMPLE ? "sample " + c.file : Sfx.TYPE_NAMES[c.type] + " " + c.name;
            for (Sum s : List.of(byType.computeIfAbsent(Sfx.TYPE_NAMES[c.type], k -> new Sum()), byTrack.computeIfAbsent(tr, k -> new Sum()),
                    byInst.computeIfAbsent(nm + "  (track " + tr.trim() + ")", k -> new Sum()))) {
                s.ns += perClip[i]; s.voiceBlocks += Math.round(c.dur / blockS); s.clips++;
            }
        }
        table("by type", byType, total, end, blockS, 99);
        table("by track", byTrack, total, end, blockS, 99);
        table("by instrument", byInst, total, end, blockS, top);
    }
    static void table(String title, Map<String, Sum> m, double total, double end, double blockS, int top) {
        System.out.printf("%n%s%n  %-58s %7s %6s %7s %8s %10s%n", title, "", "cores", "share", "clips", "voices", "per voice");
        ArrayList<Map.Entry<String, Sum>> es = new ArrayList<>(m.entrySet());
        es.sort((a, b) -> Double.compare(b.getValue().ns, a.getValue().ns));
        double shown = 0;
        for (int i = 0; i < Math.min(top, es.size()); i++) {
            Sum s = es.get(i).getValue();
            double voiceS = s.voiceBlocks * blockS;
            String k = es.get(i).getKey(); if (k.length() > 58) k = k.substring(0, 58);
            System.out.printf("  %-58s %7.3f %5.1f%% %7d %8.2f %10.4f%n", k, s.ns / 1e9 / end, 100 * s.ns / total, s.clips, voiceS / end, s.ns / 1e9 / Math.max(1e-9, voiceS));
            shown += s.ns;
        }
        if (es.size() > top) System.out.printf("  %-58s %7.3f %5.1f%%%n", "the other " + (es.size() - top), (total - shown) / 1e9 / end, 100 * (total - shown) / total);
    }
}
