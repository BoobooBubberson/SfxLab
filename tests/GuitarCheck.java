import java.util.*;
import java.util.List;
import sfxlab.runtime.*;

/** The guitarist (Guitarist, 2026-12-15): voicing chords onto strings, strumming down and up, strings cutting each
 *  other, ring, scratches, the performer keeping its clips, the format, and the lab saving it. Headless. */
public class GuitarCheck {
    static int fails = 0;
    static void check(String what, boolean ok) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }

    static Clip note(int track, double start, double dur, double pitch) {
        Clip c = new Clip("g", Sfx.PLUCK, track, start, dur, 1000 + (long) (start * 997) + (long) (pitch * 13));
        c.p[Sfx.P_PITCH] = pitch; c.p[Sfx.P_LEVEL] = 0.8; c.p[Sfx.P_REL] = 0.05;
        return c;
    }
    static ArrayList<Clip> chord(int track, double start, double dur, int... pitches) {
        ArrayList<Clip> l = new ArrayList<>();
        for (int p : pitches) l.add(note(track, start, dur, p));
        return l;
    }
    static double[][] on(int track, double[] g) { double[][] a = new double[Sfx.TRACKS][]; a[track] = g; return a; }
    static String frets(List<Guitarist.Voiced> vs) {
        String[] s = {"x", "x", "x", "x", "x", "x"};
        for (var v : vs) if (v.string() >= 0) s[v.string()] = String.valueOf(v.fret());
        return String.join("", s);
    }
    static Clip perf(Guitarist.Performer pf, Clip c) { return pf.performed(c); }

    public static void main(String[] args) throws Exception {
        System.setProperty("java.awt.headless", "true");
        System.setProperty("sfxlab.noautosave", "true");
        int[] std = {-5, 0, 5, 10, 14, 19};

        // ---- voicing: pitches are semitones from A2
        String c = frets(Guitarist.voice(chord(0, 0, 1, 3, 7, 10, 15, 19), std, new double[]{-1}));
        check("C E G C E is the open C chord (x32010): " + c, c.equals("x32010"));
        String g = frets(Guitarist.voice(chord(0, 0, 1, -2, 2, 5, 10, 14, 22), std, new double[]{-1}));
        check("G B D G B G is the open G chord (320003): " + g, g.equals("320003"));
        String e5 = frets(Guitarist.voice(chord(0, 0, 1, -5, 2, 7), std, new double[]{-1}));
        check("E B E is the E5 power chord (022xxx): " + e5, e5.equals("022xxx"));
        String bar = frets(Guitarist.voice(chord(0, 0, 1, 3, 10, 15, 19, 22), std, new double[]{-1}));
        check("C G C E G finds a shape without a long stretch (" + bar + ")", !bar.contains("x") || bar.chars().filter(ch -> ch != 'x').count() == 5);
        String dropD = frets(Guitarist.voice(chord(0, 0, 1, -7, 0, 5), new int[]{-7, 0, 5, 10, 14, 19}, new double[]{-1}));
        check("drop D: D A D is all open strings (000xxx): " + dropD, dropD.equals("000xxx"));
        var seven = Guitarist.voice(chord(0, 0, 1, -5, 0, 5, 10, 14, 19, 24), std, new double[]{-1});
        check("seven notes: six fit the strings, one is left as written", seven.stream().filter(v -> v.string() < 0).count() == 1);

        // ---- strumming: down on the beat, up on the off-beat (eighths at 120 BPM: 0.25 s)
        double[] gs = Guitarist.defaults();
        ArrayList<Clip> song = new ArrayList<>();
        ArrayList<Clip> c1 = chord(0, 0.0, 0.25, 3, 7, 10, 15, 19), c2 = chord(0, 0.25, 0.25, 3, 7, 10, 15, 19);
        song.addAll(c1); song.addAll(c2);
        Clip other = note(3, 0, 1, 0); song.add(other);
        Guitarist.Performer pf = new Guitarist.Performer();
        List<Clip> out = pf.perform(song, on(0, gs), 120, 1);
        check("a track without a guitarist keeps its own clips (the same objects)", out.contains(other) && pf.performed(other) == other);
        double[] d1 = c1.stream().mapToDouble(x -> perf(pf, x).start).toArray(), d2 = c2.stream().mapToDouble(x -> perf(pf, x).start - 0.25).toArray();
        boolean downLowFirst = true, upHighFirst = true;
        for (int i = 1; i < 5; i++) { downLowFirst &= d1[i] > d1[i - 1]; upHighFirst &= d2[i] < d2[i - 1]; }
        check(String.format(Locale.ROOT, "on the beat a down-stroke, low string first (%.1f .. %.1f ms)", d1[0] * 1000, d1[4] * 1000), downLowFirst && d1[0] == 0);
        check(String.format(Locale.ROOT, "on the off-beat an up-stroke, high string first (%.1f .. %.1f ms)", d2[4] * 1000, d2[0] * 1000), upHighFirst && Math.abs(d2[4]) < 1e-9);
        double span = (d1[4] - d1[0]) * 1000;
        check(String.format(Locale.ROOT, "strum 5 ms: five strings over %.1f ms (about 20)", span), span > 14 && span < 26);
        check("each string a little quieter, the up-stroke quieter still",
              perf(pf, c1.get(4)).p[Sfx.P_LEVEL] < perf(pf, c1.get(0)).p[Sfx.P_LEVEL] && perf(pf, c2.get(4)).p[Sfx.P_LEVEL] < perf(pf, c1.get(0)).p[Sfx.P_LEVEL]);
        check("the written notes are untouched", c1.get(4).start == 0 && c1.get(4).p[Sfx.P_LEVEL] == 0.8);
        double[] downs = gs.clone(); downs[Guitarist.PATTERN] = 1;
        List<Clip> o2 = new Guitarist.Performer().perform(song, on(0, downs), 120, 0);
        Guitarist.Performer pf2 = new Guitarist.Performer(); pf2.perform(song, on(0, downs), 120, 0);
        check("pattern downs: the off-beat chord is a down-stroke too", pf2.performed(c2.get(0)).start < pf2.performed(c2.get(4)).start);
        // sixteenths: chords a sixteenth apart swing the hand on sixteenths (the second sixteenth is an up)
        ArrayList<Clip> six = new ArrayList<>();
        ArrayList<Clip> s1 = chord(0, 0.0, 0.125, -5, 2, 7), s2 = chord(0, 0.125, 0.125, -5, 2, 7), s3 = chord(0, 0.25, 0.125, -5, 2, 7);
        six.addAll(s1); six.addAll(s2); six.addAll(s3);
        Guitarist.Performer pf3 = new Guitarist.Performer(); pf3.perform(six, on(0, gs), 120, 0);
        check("chords a sixteenth apart: down, up, down",
              pf3.performed(s1.get(0)).start < pf3.performed(s1.get(2)).start && pf3.performed(s2.get(0)).start > pf3.performed(s2.get(2)).start
              && pf3.performed(s3.get(0)).start < pf3.performed(s3.get(2)).start);

        // ---- a new note on a string cuts the old one; ring lets the others ring on
        ArrayList<Clip> line = new ArrayList<>();
        Clip a = note(0, 0, 1.0, 15), b = note(0, 0.5, 0.5, 15);
        line.add(a); line.add(b);
        Guitarist.Performer pl = new Guitarist.Performer(); pl.perform(line, on(0, gs), 120, 0);
        check(String.format(Locale.ROOT, "the same note again on its string cuts the first (it ends at %.3f s)", pl.performed(a).end()), Math.abs(pl.performed(a).end() - 0.505) < 1e-9);
        check("and a cut note fades fast", pl.performed(a).p[Sfx.P_REL] <= 0.008);
        ArrayList<Clip> rg = new ArrayList<>();
        ArrayList<Clip> r1 = chord(0, 0, 0.2, 3, 7, 10, 15, 19);   // open C
        Clip r2 = note(0, 1.0, 0.2, 17);                           // D4: on the B string, 3rd fret
        rg.addAll(r1); rg.add(r2);
        double[] ringy = gs.clone(); ringy[Guitarist.RING] = 1;
        Guitarist.Performer pr = new Guitarist.Performer(); pr.perform(rg, on(0, ringy), 120, 0);
        check(String.format(Locale.ROOT, "ring 1: the C's high E rings on (to %.2f s), its B-string C stops for the D (at %.3f s)", pr.performed(r1.get(4)).end(), pr.performed(r1.get(3)).end()),
              Math.abs(pr.performed(r1.get(4)).end() - 3.2) < 0.01 && Math.abs(pr.performed(r1.get(3)).end() - 1.005) < 1e-6);
        Clip mutedN = note(0, 2, 0.1, -5); mutedN.p[Sfx.idxOf(Sfx.PLUCK, "palm_mute")] = 1;
        ArrayList<Clip> mm = new ArrayList<>(List.of(mutedN));
        Guitarist.Performer pm = new Guitarist.Performer(); pm.perform(mm, on(0, ringy), 120, 0);
        check("palm-muted notes don't ring on", Math.abs(pm.performed(mutedN).dur - 0.1) < 1e-9);

        // ---- scratches: a muted strum where a chord lets go before the next
        double[] scr = gs.clone(); scr[Guitarist.SCRATCH] = 1;
        ArrayList<Clip> sc = new ArrayList<>();
        sc.addAll(chord(0, 0, 0.25, 3, 7, 10, 15, 19)); sc.addAll(chord(0, 1.0, 0.25, 3, 7, 10, 15, 19));
        List<Clip> so = new Guitarist.Performer().perform(sc, on(0, scr), 120, 0);
        long nScr = so.stream().filter(x -> x.name.equals("scratch")).count();
        Clip first = so.stream().filter(x -> x.name.equals("scratch")).findFirst().orElse(null);
        check("scratch: five muted strings after the first chord (none after the last)", nScr == 5 && first != null && first.start >= 0.25 && first.start < 0.3
              && first.p[Sfx.idxOf(Sfx.PLUCK, "palm_mute")] == 1);

        double[] scrRing = scr.clone(); scrRing[Guitarist.RING] = 1;
        Guitarist.Performer psr = new Guitarist.Performer(); psr.perform(sc, on(0, scrRing), 120, 0);
        check(String.format(Locale.ROOT, "a chk mutes its chord even with ring (the C's E stops at %.3f s)", psr.performed(sc.get(4)).end()),
              Math.abs(psr.performed(sc.get(4)).end() - 0.255) < 1e-9);

        // ---- the performer keeps its clips: the same objects, updated in place
        Guitarist.Performer keep = new Guitarist.Performer();
        keep.perform(song, on(0, gs), 120, 5);
        Clip k0 = keep.performed(c1.get(0));
        List<Clip> same = keep.perform(song, on(0, gs), 120, 5);
        c1.get(0).p[Sfx.P_LEVEL] = 0.5;
        keep.perform(song, on(0, gs), 120, 6);
        check("the same performed clip from call to call, and an edit reaches it",
              keep.performed(c1.get(0)) == k0 && k0.p[Sfx.P_LEVEL] == 0.5 && same.contains(k0));
        song.removeAll(c2);
        keep.perform(song, on(0, gs), 120, 7);
        check("a removed note's copy is forgotten", keep.performed(c2.get(0)) == c2.get(0));

        // ---- legato survives the cuts: the note before is still sounding when the legato note takes over
        Clip l1 = note(0, 0, 0.3, 19), l2 = note(0, 0.3, 0.3, 21);
        l2.p[Sfx.idxOf(Sfx.PLUCK, "legato")] = 0.15;
        ArrayList<Clip> lg = new ArrayList<>(List.of(l1, l2));
        Guitarist.Performer plg = new Guitarist.Performer(); plg.perform(lg, on(0, gs), 120, 0);
        check("a legato line: the note before reaches the legato note", plg.performed(l1).end() >= plg.performed(l2).start);

        // ---- format, and a score player's one call
        double[] gp = Guitarist.defaults(); gp[Guitarist.STRUM] = 9; gp[Guitarist.TUNING] = 2;
        String ln = Guitarist.line(4, gp);
        double[][] back = Guitarist.parse(List.of(ln.trim(), "guitar 99 strum=1", "guitar x"));
        check("a guitar line round-trips: " + ln.trim(), back[4] != null && Arrays.equals(back[4], gp) && Arrays.stream(back).filter(Objects::nonNull).count() == 1);
        List<Clip> pp = Guitarist.performProject(List.of("tempo 120 4/4", Guitarist.line(0, gs).trim()), new ArrayList<>(List.of(c1.get(0), c1.get(1))));
        check("performProject plays a project's guitarists", pp.size() == 2 && pp.get(0) != c1.get(0));
        check("performProject without a guitarist hands back the clips", Guitarist.performProject(List.of("tempo 120 4/4"), song) == song);
        check("the runtime's project parser ignores guitar lines",
              SfxFormat.parseProject(List.of("clip a 4 0 0.0 1.0 5 level=0.5", ln.trim()), new boolean[1], null, null).size() == 1);

        // ---- the lab: saves, reloads, undoes; a render plays the guitarist
        SfxLab lab = new SfxLab();
        lab.clearWorkspace();
        double[][] tg = new double[Sfx.TRACKS][]; tg[2] = gp.clone();
        lab.trackGuitar = tg;
        String txt = lab.projectText();
        check("the lab writes the guitar line", txt.contains("\nguitar 2 strum=9 "));
        lab.trackGuitar = new double[Sfx.TRACKS][];
        lab.loadMusic(Arrays.asList(txt.split("\n")));
        check("and reads it back", lab.trackGuitar[2] != null && lab.trackGuitar[2][Guitarist.STRUM] == 9);
        lab.pushUndo("");
        lab.trackGuitar[2][Guitarist.STRUM] = 1;
        lab.doUndo();
        check("undo brings the guitarist's settings back", lab.trackGuitar[2][Guitarist.STRUM] == 9);
        lab.bpm = 120;
        List<Clip> pl2 = lab.performed(chord(2, 0, 0.5, 3, 7, 10, 15, 19));
        check("the lab's renders play the guitarist (strummed starts)", pl2.stream().mapToDouble(x -> x.start).max().orElse(0) > 0.01);
        lab.clearWorkspace();
        check("a cleared workspace has no guitarists", Arrays.stream(lab.trackGuitar).allMatch(Objects::isNull));

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
