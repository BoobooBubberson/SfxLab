import java.util.*;
import java.util.List;
import sfxlab.runtime.*;

/** The track amp (Amp) and the pluck's `feedback` / `pick pos` (2026-12-14): the `amp` line's format; no amp anywhere
 *  renders exactly as before; the block (parallel) and sample-by-sample paths agree to the bit with amps and feedback;
 *  output level; the gate; balance; the sends; feedback sustaining a held note and doing nothing without an amp; and
 *  the lab saving, reloading and undoing an amp. Headless, never saves. */
public class AmpCheck {
    static int fails = 0;
    static void check(String what, boolean ok) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }

    static Clip pluck(int track, double start, double dur, double pitch, double level) {
        Clip c = new Clip("gtr", Sfx.PLUCK, track, start, dur, 4242 + (long) (start * 1000) + track * 7);
        c.p[Sfx.P_PITCH] = pitch; c.p[Sfx.P_LEVEL] = level; c.p[Sfx.P_REL] = 0.05;
        set(c, "damp", 0.3); set(c, "sustain", 0.97); set(c, "interval", 7);
        return c;
    }
    static void set(Clip c, String k, double v) { int i = Sfx.idxOf(c.type, k); if (i < 0) throw new IllegalArgumentException(k); c.p[i] = v; }

    /** Renders in blocks (the parallel path when it can), or sample by sample. */
    static double[][] render(List<Clip> cs, double[][] amps, double secs, boolean blocks) {
        Engine e = new Engine();
        e.amps = amps;
        int n = (int) (secs * Sfx.SR);
        double[] L = new double[n], R = new double[n], bl = new double[Sfx.BLOCK], br = new double[Sfx.BLOCK], o = new double[2];
        for (int i = 0; i < n; i += Sfx.BLOCK) {
            int m = Math.min(Sfx.BLOCK, n - i);
            if (blocks) { e.renderBlock(cs, null, null, null, bl, br, m); System.arraycopy(bl, 0, L, i, m); System.arraycopy(br, 0, R, i, m); }
            else for (int k = 0; k < m; k++) { e.render(cs, null, null, null, o); L[i + k] = o[0]; R[i + k] = o[1]; }
        }
        return new double[][]{L, R};
    }
    static double rms(double[] x, double a, double b) {
        int i0 = (int) (a * Sfx.SR), i1 = Math.min(x.length, (int) (b * Sfx.SR));
        double s = 0; for (int i = i0; i < i1; i++) s += x[i] * x[i];
        return Math.sqrt(s / Math.max(1, i1 - i0));
    }
    static double db(double v) { return 20 * Math.log10(v + 1e-12); }
    static boolean same(double[][] a, double[][] b) { return Arrays.equals(a[0], b[0]) && Arrays.equals(a[1], b[1]); }
    static double[][] ampsOn(int... tracks) { double[][] a = new double[Sfx.TRACKS][]; for (int t : tracks) a[t] = Amp.defaults(); return a; }

    public static void main(String[] args) throws Exception {
        System.setProperty("java.awt.headless", "true");
        System.setProperty("sfxlab.noautosave", "true");

        // ---- the format
        double[] p = Amp.defaults(); p[Amp.GAIN] = 0.83; p[Amp.CAB] = 2; p[Amp.MID] = -0.75;
        String line = Amp.line(3, p);
        double[][] back = Amp.parse(List.of("track 3 1.000 0", line.trim()));
        check("an amp line round-trips: " + line.trim(), back[3] != null && Arrays.equals(back[3], p) && back[2] == null);
        double[][] odd = Amp.parse(List.of("amp 1 gain=7 wobble=3 level=0.5", "amp 99 gain=0.1", "amp x gain=0.1"));
        check("out-of-range values clamp, unknown keys and bad tracks are skipped, missing keys take the defaults",
              odd[1] != null && odd[1][Amp.GAIN] == 1 && odd[1][Amp.LEVEL] == 0.5 && odd[1][Amp.TIGHT] == Amp.SPECS[Amp.TIGHT].def()
              && Arrays.stream(odd).filter(Objects::nonNull).count() == 1);
        List<Clip> rt = SfxFormat.parseProject(List.of("clip a 4 0 0.0 1.0 5 level=0.5", line.trim()), new boolean[1], null, null);
        check("the runtime's project parser ignores amp lines (old builds load new files)", rt.size() == 1);

        // ---- a riff: power chords on tracks 0 and 1 (panned apart), a held note on track 2
        ArrayList<Clip> cs = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            Clip a = pluck(0, i * 0.25, 0.12, -5, 0.8); a.p[Sfx.P_PAN] = -0.9; cs.add(a);
            Clip b = pluck(1, i * 0.25 + 0.004, 0.12, -5, 0.8); b.p[Sfx.P_PAN] = 0.9; cs.add(b);
        }
        Clip lead = pluck(2, 0.1, 4.0, 19, 0.8);
        set(lead, "interval", 0); set(lead, "sustain", 1); set(lead, "damp", 0.15); set(lead, "pick_pos", 0.12);
        cs.add(lead);

        double[][] none = render(cs, null, 2.2, true), allNull = render(cs, new double[Sfx.TRACKS][], 2.2, true);
        check("no amp: an all-null amp table renders bit-identically to none", same(none, allNull));

        double[][] amps = ampsOn(0, 1, 2);
        double[][] blk = render(cs, amps, 2.2, true), smp = render(cs, amps, 2.2, false);
        check("with amps: the block path and the sample-by-sample path agree to the bit", same(blk, smp));
        set(lead, "feedback", 0.6);
        double[][] blkF = render(cs, amps, 2.2, true), smpF = render(cs, amps, 2.2, false);
        check("with amps and feedback: the two paths still agree to the bit (strings hear the amp 12 ms back)", same(blkF, smpF));
        check("feedback changes the sound when the track has an amp", !same(blk, blkF));
        double[][] noAmpF = render(cs, null, 2.2, true);
        check("feedback without an amp on the track does nothing", same(none, noAmpF));
        set(lead, "feedback", 0);

        // ---- level and balance
        double riffL = rms(blk[0], 0, 2), riffR = rms(blk[1], 0, 2);
        check(String.format(Locale.ROOT, "the doubled riff sits at a sane level (%.1f dBFS, L %.1f / R %.1f)", db(Math.hypot(riffL, riffR) / Math.sqrt(2)), db(riffL), db(riffR)),
              db(riffL) > -30 && db(riffL) < -8 && Math.abs(db(riffL) - db(riffR)) < 3);
        ArrayList<Clip> left = new ArrayList<>(cs.subList(0, 16).stream().filter(c -> c.track == 0).toList());
        double[][] lo = render(left, ampsOn(0), 2.0, true);
        check(String.format(Locale.ROOT, "a hard-left clip comes out of its amp on the left (L/R %.1f dB)", db(rms(lo[0], 0, 2)) - db(rms(lo[1], 0, 2))),
              db(rms(lo[0], 0, 2)) - db(rms(lo[1], 0, 2)) > 12);
        double[] lv = Amp.defaults(); lv[Amp.LEVEL] = 0.5;
        double[][] half = new double[Sfx.TRACKS][]; half[0] = lv;
        double[][] loH = render(left, half, 2.0, true);
        check("level 0.5 is about 6 dB down", Math.abs(db(rms(loH[0], 0, 2)) - db(rms(lo[0], 0, 2)) + 6) < 1);

        // ---- the gate: after a palm-muted hit, the rest is quiet
        ArrayList<Clip> chug = new ArrayList<>();
        Clip ch = pluck(0, 0, 0.45, -5, 0.8); set(ch, "damp", 0.5); set(ch, "sustain", 0.6); set(ch, "mute", 1); chug.add(ch);   // the clip lasts into the rest: its string rings down there
        double[] gOn = Amp.defaults(), gOff = Amp.defaults(); gOff[Amp.GATE] = 0;
        double[][] ga = new double[Sfx.TRACKS][], gb = new double[Sfx.TRACKS][]; ga[0] = gOn; gb[0] = gOff;
        double[][] gated = render(chug, ga, 0.6, true), open = render(chug, gb, 0.6, true);
        double hitL = rms(gated[0], 0.01, 0.08), restG = rms(gated[0], 0.25, 0.4), restO = rms(open[0], 0.25, 0.4);
        check(String.format(Locale.ROOT, "the gate: the rest after a chug %.0f dB under the hit (%.0f dB ungated)", db(restG) - db(hitL), db(restO) - db(hitL)),
              db(restG) - db(hitL) < -40 && db(restG) < db(restO) - 10);

        // ---- sends: the room hears the amp (a tail after the last hit), and only when the clips send
        ArrayList<Clip> wet = new ArrayList<>();
        for (Clip c : left) { Clip d = Sfx.copyClip(c); d.p[d.p.length - Sfx.N_TAIL + 6] = 0.6; wet.add(d); }
        double[][] dry = render(left, ampsOn(0), 3.0, true), rv = render(wet, ampsOn(0), 3.0, true);
        check(String.format(Locale.ROOT, "reverb on an amped track: a tail after the riff (%.0f dB vs %.0f dry)", db(rms(rv[0], 2.2, 2.8)), db(rms(dry[0], 2.2, 2.8))),
              rms(rv[0], 2.2, 2.8) > 10 * rms(dry[0], 2.2, 2.8));

        // ---- feedback: a held note keeps its level; without, it fades
        ArrayList<Clip> one = new ArrayList<>();
        Clip held = pluck(2, 0, 6.0, 19, 0.8); set(held, "interval", 0); set(held, "sustain", 0.97); set(held, "damp", 0.2); one.add(held);
        double[][] a2 = ampsOn(2);
        double[][] f0 = render(one, a2, 6.0, true);
        set(held, "feedback", 0.5);
        double[][] f5 = render(one, a2, 6.0, true);
        double d0 = db(rms(f0[0], 5.0, 5.8)) - db(rms(f0[0], 0.5, 1.0)), d5 = db(rms(f5[0], 5.0, 5.8)) - db(rms(f5[0], 0.5, 1.0));
        check(String.format(Locale.ROOT, "feedback 0.5 holds a 6 s note (%+.1f dB from 0.5 s to 5 s; without: %+.1f dB)", d5, d0),
              Math.abs(d5) < 2 && d0 < d5 - 4);
        set(held, "feedback", 1);
        double[][] f1 = render(one, a2, 6.0, true);
        double mx = 0; for (double v : f1[0]) mx = Math.max(mx, Math.abs(v));
        check(String.format(Locale.ROOT, "feedback 1 stays bounded (peak %.2f)", mx), mx < 1 && Double.isFinite(mx));

        // ---- pick position: off is the old string; on changes the tone
        ArrayList<Clip> pp = new ArrayList<>();
        Clip pa = pluck(0, 0, 1, 7, 0.8); pp.add(pa);
        double[][] p0 = render(pp, null, 1, true);
        ArrayList<Clip> pm = new ArrayList<>(); Clip pmc = pluck(0, 0, 1, -5, 0.8); pm.add(pmc);
        double[][] open0 = render(pm, null, 1, true);
        set(pmc, "mute", 1);
        double[][] muted = render(pm, null, 1, true);
        double dOpen = db(rms(open0[0], 0.15, 0.2)) - db(rms(open0[0], 0.0, 0.05)), dMute = db(rms(muted[0], 0.15, 0.2)) - db(rms(muted[0], 0.0, 0.05));
        check(String.format(Locale.ROOT, "mute 1: a low E is %.0f dB down at 0.15 s (%.0f dB unmuted)", dMute, dOpen), dMute < -30 && dOpen > -15);
        set(pa, "pick_pos", 0.1);
        double[][] p1 = render(pp, null, 1, true);
        check("pick pos changes the string's tone", !same(p0, p1));

        // ---- the lab: an amp saves, reloads, and undoes
        SfxLab lab = new SfxLab();
        lab.clearWorkspace();
        double[][] ta = new double[Sfx.TRACKS][]; ta[4] = Amp.defaults(); ta[4][Amp.GAIN] = 0.9;
        lab.trackAmp = ta;
        String txt = lab.projectText();
        check("the lab writes the amp line", txt.contains("\namp 4 gain=0.9 "));
        lab.trackAmp = new double[Sfx.TRACKS][];
        lab.loadMusic(Arrays.asList(txt.split("\n")));
        check("and reads it back", lab.trackAmp[4] != null && lab.trackAmp[4][Amp.GAIN] == 0.9 && lab.trackAmp[3] == null);
        lab.pushUndo("");
        lab.trackAmp[4][Amp.GAIN] = 0.2;
        lab.doUndo();
        check("undo brings the amp's settings back", lab.trackAmp[4] != null && lab.trackAmp[4][Amp.GAIN] == 0.9);
        lab.clearWorkspace();
        check("a cleared workspace has no amps", Arrays.stream(lab.trackAmp).allMatch(Objects::isNull));

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
