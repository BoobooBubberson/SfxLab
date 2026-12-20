import java.util.*;
import java.util.List;
import sfxlab.runtime.*;

/** More tracks and trims (2026-12-20). A project has as many tracks as it uses, up to Sfx.TRACKS: the lab shows and
 *  writes that many, and a track moves, is inserted or removed whole (name, fader, amp, compressor, guitarist, lanes,
 *  `duck from`). A fader lane turns a stretch of a track up or down AFTER its compressor and amp, where a clip's level
 *  only drives them: the format, off is off, the gain inside and outside its stretch, both render paths to the bit,
 *  the lab's trim command, save, reload and undo. Headless, never saves. */
public class TrackCheck {
    static int fails = 0;
    static void check(String what, boolean ok) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }
    static void set(Clip c, String k, double v) { int i = Sfx.idxOf(c.type, k); if (i < 0) throw new IllegalArgumentException(k); c.p[i] = v; }
    static Clip sine(int track, double start, double dur, double level) {
        Clip c = new Clip("s", Sfx.TONE, track, start, dur, 7 + (long) (start * 1000));
        c.p[Sfx.P_PITCH] = 24; c.p[Sfx.P_LEVEL] = level; c.p[Sfx.P_ATT] = 0.001; c.p[Sfx.P_REL] = 0.001;
        set(c, "interval", 0); set(c, "timbre", 2);
        return c;
    }
    static double[][] render(List<Clip> cs, double[][] amps, double[][] comps, Curve.Lane[][] faders, double[] tvol, double secs, boolean blocks) {
        Engine e = new Engine();
        e.amps = amps; e.comps = comps; e.faders = faders;
        int n = (int) (secs * Sfx.SR);
        double[] L = new double[n], R = new double[n], bl = new double[Sfx.BLOCK], br = new double[Sfx.BLOCK], o = new double[2];
        for (int i = 0; i < n; i += Sfx.BLOCK) {
            int m = Math.min(Sfx.BLOCK, n - i);
            if (blocks) { e.renderBlock(cs, null, null, tvol, bl, br, m); System.arraycopy(bl, 0, L, i, m); System.arraycopy(br, 0, R, i, m); }
            else for (int k = 0; k < m; k++) { e.render(cs, null, null, tvol, o); L[i + k] = o[0]; R[i + k] = o[1]; }
        }
        return new double[][]{L, R};
    }
    static double rms(double[] x, double a, double b) {
        int i0 = (int) (a * Sfx.SR), i1 = Math.min(x.length, (int) (b * Sfx.SR));
        double s = 0; for (int i = i0; i < i1; i++) s += x[i] * x[i];
        return Math.sqrt(s / Math.max(1, i1 - i0)) + 1e-12;
    }
    static double db(double v) { return 20 * Math.log10(v + 1e-12); }
    static boolean same(double[][] a, double[][] b) { return Arrays.equals(a[0], b[0]) && Arrays.equals(a[1], b[1]); }
    static double[][] on(int tr, double... p) { double[][] k = new double[Sfx.TRACKS][]; k[tr] = p; return k; }

    public static void main(String[] args) throws Exception {
        System.setProperty("java.awt.headless", "true");
        System.setProperty("sfxlab.noautosave", "true");

        // ---- the format
        Curve.Lane tl = Curve.Lane.trim(3, 1.0, 2.0, -6);
        List<Curve.Lane> back = SfxFormat.parseLanes(List.of(tl.line().trim()));
        check("a trim is a lane line and reads back: " + tl.line().trim(),
              back.size() == 1 && back.get(0).curve.isFader() && back.get(0).track == 3 && Math.abs(back.get(0).trimDb() + 6) < 0.01);
        check("a fader lane hangs on no clip (it is the track's), and a clip's own curve cannot be one",
              !tl.covers(sine(3, 1.2, 0.5, 0.5)) && Curve.parse("fader/-0.5/0/-/0:1;1:1").problem(Sfx.TONE, 0, 1) != null);
        Curve.Lane[][] fl = Curve.faders(back);
        check("Curve.faders: by track, null with none", fl != null && fl[3] != null && fl[3].length == 1 && fl[2] == null && Curve.faders(SfxFormat.parseLanes(List.of("lane 0 0 1 volume/-1/0/-/0:0;1:1"))) == null);
        Curve.Lane[][] all = Curve.faders(SfxFormat.parseLanes(List.of("lane all 0 1 fader/-0.5/0/-/0:1;1:1")));
        check("an `all` fader lane is on every track", all != null && all[0] != null && all[Sfx.TRACKS - 1] != null);

        // ---- off is off; a plain track
        List<Clip> one = List.of(sine(0, 0, 3, 0.5), sine(1, 0.2, 0.5, 0.3));
        check("no fader lanes: an all-null table renders bit-identically to none", same(render(one, null, null, null, null, 3.2, true), render(one, null, null, new Curve.Lane[Sfx.TRACKS][], null, 3.2, true)));
        Curve.Lane[][] f0 = Curve.faders(List.of(Curve.Lane.trim(0, 1.0, 1.0, -6)));
        List<Clip> solo = List.of(sine(0, 0, 3, 0.05));   // quiet: well under the master limiter
        double[][] plain = render(solo, null, null, null, null, 3.2, true), cut = render(solo, null, null, f0, null, 3.2, true);
        double in = db(rms(cut[0], 1.2, 1.8)) - db(rms(plain[0], 1.2, 1.8)), before = db(rms(cut[0], 0.3, 0.9)) - db(rms(plain[0], 0.3, 0.9)), after = db(rms(cut[0], 2.2, 2.8)) - db(rms(plain[0], 2.2, 2.8));
        check(String.format(Locale.ROOT, "a -6 dB trim on a plain track: %.2f dB inside its stretch, %.2f before, %.2f after", in, before, after),
              Math.abs(in + 6) < 0.05 && Math.abs(before) < 0.01 && Math.abs(after) < 0.01);
        double step = 0; for (int i = (int) (0.9 * Sfx.SR); i < (int) (2.1 * Sfx.SR); i++) step = Math.max(step, Math.abs((cut[0][i] - cut[0][i - 1]) - (plain[0][i] - plain[0][i - 1])));
        check(String.format(Locale.ROOT, "its ends ramp: no step in the signal (largest %.5f)", step), step < 0.001);

        // ---- after the amp: the level drives it, the trim turns it down
        double[][] am = on(0, Amp.defaults()); am[0][Amp.GAIN] = 0.9;
        List<Clip> hot = List.of(sine(0, 0, 3, 0.8)), half = List.of(sine(0, 0, 3, 0.4));
        double[][] a1 = render(hot, am, null, null, null, 3.2, true), a2 = render(half, am, null, null, null, 3.2, true), a3 = render(hot, am, null, f0, null, 3.2, true);
        double byLevel = db(rms(a2[0], 1.2, 1.8)) - db(rms(a1[0], 1.2, 1.8)), byTrim = db(rms(a3[0], 1.2, 1.8)) - db(rms(a1[0], 1.2, 1.8));
        check(String.format(Locale.ROOT, "through a driven amp half the level is %.1f dB; a -6 dB trim is %.2f dB, and the tone is the amp's as before", byLevel, byTrim),
              byLevel > -3 && Math.abs(byTrim + 6) < 0.05);
        double[][] km = on(0, Comp.defaults()); km[0][Comp.THRESH] = -40; km[0][Comp.RATIO] = 10;
        double[][] k1 = render(hot, null, km, null, null, 3.2, true), k3 = render(hot, null, km, f0, null, 3.2, true);
        check("and after a compressor alike", Math.abs(db(rms(k3[0], 1.2, 1.8)) - db(rms(k1[0], 1.2, 1.8)) + 6) < 0.05);
        double[] tv = new double[Sfx.TRACKS]; Arrays.fill(tv, 1); tv[0] = 0.5;
        double[][] a4 = render(hot, am, null, f0, tv, 3.2, true);
        check("the fader and the trim multiply", Math.abs(db(rms(a4[0], 1.2, 1.8)) - db(rms(a3[0], 1.2, 1.8)) + 6.02) < 0.15);
        List<Clip> many = new ArrayList<>(hot);
        for (int i = 0; i < 6; i++) many.add(sine(1 + i % 2, 0.3 * i, 0.4, 0.3));
        many.add(sine(20, 0.5, 1.0, 0.4));
        Curve.Lane[][] f2 = Curve.faders(List.of(Curve.Lane.trim(0, 1.0, 1.0, -6), Curve.Lane.trim(1, 0.2, 1.0, 3), Curve.Lane.trim(20, 0.6, 0.5, -12)));
        check("block and sample-by-sample paths agree to the bit with trims, an amp and a compressor", same(render(many, am, on(1, Comp.defaults()), f2, tv, 3.2, true), render(many, am, on(1, Comp.defaults()), f2, tv, 3.2, false)));

        // ---- more tracks in the runtime
        List<Clip> deep = SfxFormat.parseProject(List.of("track 20 0.500 0", "clip a 1 20 0.0 1.0 5 level=0.5", "clip b 1 99 0.0 1.0 5"), new boolean[1], tv, null);
        check("the runtime keeps a clip on track 21 (and its fader); past the last track it clamps", Sfx.TRACKS == 32 && deep.get(0).track == 20 && tv[20] == 0.5 && deep.get(1).track == Sfx.TRACKS - 1);

        // ---- the lab
        SfxLab lab = new SfxLab();
        lab.benchOn = false;   // lab.cfg may remember the bench view (GuiCheck runs first)
        lab.clearWorkspace();
        check("an empty project has 12 tracks and writes 12 track lines", lab.nTracks == 12 && lab.projectText().split("\ntrack ").length - 1 == 12);
        lab.addTrack();
        check("add a track: 13, written, and the lanes can scroll to it", lab.nTracks == 13 && lab.projectText().contains("\ntrack 12 ") && lab.laneShown(12));
        lab.doUndo();
        check("undo: 12 again (" + lab.nTracks + ")", lab.nTracks == 12);
        Clip a = sine(2, 0, 1, 0.5), b = sine(3, 0, 1, 0.5), far = sine(15, 0, 1, 0.5);
        set(b, "duck", 0.5); set(b, "duck_from", 3);   // b listens to track 3 (index 2)
        synchronized (lab.lock) { lab.clips.add(a); lab.clips.add(b); lab.clips.add(far); }
        lab.markEdit();
        check("a clip further down grows the project to hold it", lab.nTracks == 16);
        lab.trackName[2] = "kick"; lab.trackVol[2] = 0.7; lab.trackAmp[2] = Amp.defaults(); lab.trackComp[2] = Comp.defaults();
        lab.lanes.add(Curve.Lane.trim(2, 0.5, 0.5, -3));
        lab.markEdit();
        lab.swapTracks(2, 3);
        int df = Sfx.idxOf(b.type, "duck_from");
        check("a track moves down whole: clips, name, fader, amp, compressor, trim, and what ducked from it follows",
              a.track == 3 && b.track == 2 && "kick".equals(lab.trackName[3]) && lab.trackName[2] == null && lab.trackVol[3] == 0.7 && lab.trackVol[2] == 1
              && lab.trackAmp[3] != null && lab.trackAmp[2] == null && lab.trackComp[3] != null && lab.lanes.get(0).track == 3 && b.p[df] == 4
              && lab.trackFaders != null && lab.trackFaders[3] != null && lab.trackFaders[2] == null);
        lab.doUndo();
        check("undo puts it back", lab.clips.get(0).track == 2 && "kick".equals(lab.trackName[2]) && lab.trackAmp[2] != null && lab.lanes.get(0).track == 2);
        a = lab.clips.get(0); b = lab.clips.get(1);
        lab.insertTrack(1);
        check("insert a track above 2: everything below moves down one, the new one is empty and plain",
              lab.nTracks == 17 && a.track == 3 && b.track == 4 && lab.clips.get(2).track == 16 && "kick".equals(lab.trackName[3]) && lab.trackName[1] == null && lab.trackAmp[1] == null && lab.trackAmp[3] != null && b.p[df] == 4 && lab.trackEmpty(1));
        lab.removeTrack(3);
        check("a track that holds clips is not removed", lab.nTracks == 17 && a.track == 3);
        lab.removeTrack(1);
        check("removing the empty one closes the gap", lab.nTracks == 16 && a.track == 2 && b.track == 3 && "kick".equals(lab.trackName[2]) && b.p[df] == 3 && lab.lanes.get(0).track == 2);
        String txt = lab.projectText();
        SfxLab lab2 = new SfxLab();
        lab2.benchOn = false;
        lab2.clearWorkspace();
        java.nio.file.Path tmp = java.nio.file.Files.createTempFile("trackcheck", ".sfx");
        java.nio.file.Files.writeString(tmp, txt);
        lab2.loadProjectFile(tmp);
        check("save and reload: 16 tracks, the clip on track 16, the trim and its engine table", lab2.nTracks == 16 && lab2.clips.stream().anyMatch(c -> c.track == 15) && lab2.lanes.size() == 1 && lab2.trackFaders != null && lab2.trackFaders[2] != null
              && lab2.projectText().equals(txt));
        java.nio.file.Files.delete(tmp);

        // the trim command
        lab.lanes.clear(); lab.markEdit();
        lab.bpm = 120; lab.meterNum = 4; lab.meterDen = 4;
        lab.setLoopRegion(2.0, 6.0);
        lab.sel = null; lab.multi.clear();
        double[] sp = lab.trimSpan(2, null);
        check("with a region marked a trim goes over it", sp != null && sp[0] == 2.0 && sp[1] == 6.0);
        lab.setTrim(2, sp[0], sp[1], -4.5);
        check("the trim: a fader lane from a ramp before the region to its end, -4.5 dB, in the file",
              lab.lanes.size() == 1 && SfxLab.isTrim(lab.lanes.get(0)) && Math.abs(lab.lanes.get(0).start - 1.98) < 1e-9 && Math.abs(lab.lanes.get(0).end() - 6.0) < 1e-9
              && Math.abs(lab.lanes.get(0).trimDb() + 4.5) < 0.01 && lab.projectText().contains("\nlane 2 1.9800 4.0200 fader/"));
        lab.setTrim(2, sp[0], sp[1], -2);
        check("asking again over the same stretch replaces it", lab.lanes.size() == 1 && Math.abs(lab.lanes.get(0).trimDb() + 2) < 0.01);
        lab.setTrim(2, sp[0], sp[1], 0);
        check("0 dB takes it off", lab.lanes.isEmpty() && lab.trackFaders == null);
        lab.doUndo();
        check("undo brings it back", lab.lanes.size() == 1 && lab.trackFaders != null);

        // ---- ` folds the parameter panel: the lanes take its room
        lab.setSize(1200, 918);
        int v0 = lab.visTracks(), h0 = lab.tracksH();
        lab.toggleParamFold();
        check("the parameter panel folded: " + lab.visTracks() + " lanes show where " + v0 + " did, down to the panel's title line",
              lab.paramFoldOn() && lab.visTracks() > v0 && lab.tracksH() == lab.getHeight() - lab.tracksY() - 34 && lab.panelY() > lab.getHeight() - 30);
        lab.toggleParamFold();
        check("and back", !lab.paramFoldOn() && lab.visTracks() == v0 && lab.tracksH() == h0);

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
