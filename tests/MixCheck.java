import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import sfxlab.runtime.*;

/** Track solo, the meters and safer saves (2026-12-21). Solo: what is heard, and that it is no edit, is not saved and follows
 *  its track through moves and undo. Meters: the engine's peaks after the fader on both render paths, the holds and
 *  resets, a render's own meters, and the loudness against BS.1770's reference tones and gate. Saves: whole or not at
 *  all, the versions kept, their limit, opening one. Headless. It writes projects, so it runs only in the scratch
 *  workspace tests/run.sh sets up; leaves a screenshot in the folder given as the first argument. */
public class MixCheck {
    static int fails = 0;
    static void check(String what, boolean ok) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }
    static double db(double v) { return 20 * Math.log10(v + 1e-12); }
    static Clip sine(int track, double level) {
        Clip c = new Clip("s" + track, Sfx.TONE, track, 0, 3, 7 + track);
        c.p[Sfx.P_PITCH] = 24; c.p[Sfx.P_LEVEL] = level; c.p[Sfx.P_ATT] = 0.001; c.p[Sfx.P_REL] = 0.001;
        c.p[Sfx.idxOf(Sfx.TONE, "interval")] = 0; c.p[Sfx.idxOf(Sfx.TONE, "timbre")] = 2;
        return c;
    }
    static void press(SfxLab lab, int x, int y, int mods) {
        for (int id : new int[]{MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED})
            lab.dispatchEvent(new MouseEvent(lab, id, System.currentTimeMillis(), mods | (id == MouseEvent.MOUSE_PRESSED ? InputEvent.BUTTON1_DOWN_MASK : 0), x, y, 1, false, MouseEvent.BUTTON1));
    }
    static void box(SfxLab lab, int tr, int i, int mods) { Rectangle r = lab.headBox(tr, i); press(lab, r.x + 5, r.y + 5, mods); }
    static double[] tone(double hz, double dbfs, double secs) {
        double[] x = new double[(int) (secs * Sfx.SR)];
        double a = Math.pow(10, dbfs / 20);
        for (int i = 0; i < x.length; i++) x[i] = a * Math.sin(2 * Math.PI * hz * i / Sfx.SR);
        return x;
    }

    public static void main(String[] a) throws Exception {
        if (System.getenv("SFXLAB_DIR") == null) { System.out.println("FAIL MixCheck writes projects: run it through tests/run.sh (SFXLAB_DIR is unset)"); System.exit(1); }
        System.setProperty("sfxlab.noautosave", "true");
        SfxLab lab = new SfxLab();
        lab.setSize(1200, 918);
        List<Clip> cs = List.of(sine(0, 0.5), sine(1, 0.25), sine(2, 0.1));
        lab.clips.clear(); for (Clip c : cs) lab.clips.add(Sfx.copyClip(c));   // moving a track moves its clips: the lab's own
        lab.trackName[1] = "rhythm_guitar_two";
        lab.markEdit();

        // ---- solo, by the mouse
        String before = lab.projectText(); long seq = lab.editSeq; int undo = lab.undoStack.size();
        box(lab, 1, 1, 0);
        check("S solos: only that track is heard", lab.soloed(1) && lab.heard(1) && !lab.heard(0) && !lab.heardMute()[1] && lab.heardMute()[2]);
        box(lab, 2, 1, 0);
        check("a second S adds to it", lab.heard(1) && lab.heard(2) && !lab.heard(0));
        check("solo is no edit: nothing to save, nothing to undo", lab.editSeq == seq && lab.undoStack.size() == undo && lab.projectText().equals(before));
        box(lab, 0, 1, InputEvent.CTRL_DOWN_MASK);
        check("ctrl-click: only this one", lab.soloMask == 1);
        box(lab, 0, 1, InputEvent.CTRL_DOWN_MASK);
        check("...and again: solo off", lab.soloMask == 0 && lab.heardMute() == lab.mute);
        box(lab, 1, 0, 0);
        check("M mutes, and saves as before", lab.mute[1] && lab.soloMask == 0 && lab.projectText().contains("track 1 1.000 1"));
        box(lab, 1, 1, 0);
        check("a muted track that is soloed is heard", lab.heard(1));
        box(lab, 1, 0, 0);
        press(lab, 10, lab.laneY(3) + 9, 0);
        check("a click on the number still mutes", lab.mute[3]);
        press(lab, 10, lab.laneY(3) + 9, 0);
        Rectangle fr = lab.tvolRect(4);
        press(lab, fr.x + fr.width / 2, fr.y + 3, 0);
        check("the fader takes the click under the boxes: " + lab.trackVol[4], !lab.mute[4] && Math.abs(lab.trackVol[4] - 0.625) < 0.02);

        lab.swapTracks(1, 5);
        check("the solo goes with a moved track", lab.soloMask == 1 << 5);
        lab.doUndo();
        check("...and back with its undo", lab.soloMask == 1 << 1);
        lab.insertTrack(0);
        check("a track inserted above it", lab.soloMask == 1 << 2);
        lab.doUndo();
        check("...undone", lab.soloMask == 1 << 1);
        lab.addTrack(); int last = lab.nTracks - 1; lab.soloMask = 1 << last; lab.doUndo();
        check("undoing a track away takes its solo: nothing hidden silences the song", lab.soloMask == 0);

        // ---- the engine's peaks
        double[] tv = new double[Sfx.TRACKS]; Arrays.fill(tv, 1); tv[1] = 0.5;
        double[][] pk = new double[2][];
        double[] bl = new double[Sfx.BLOCK], br = new double[Sfx.BLOCK], o = new double[2];
        for (int path = 0; path < 2; path++) {
            Engine e = new Engine();
            for (int i = 0; i < 200; i++) if (path == 0) e.renderBlock(cs, null, null, tv, bl, br, Sfx.BLOCK); else for (int k = 0; k < Sfx.BLOCK; k++) e.render(cs, null, null, tv, o);
            pk[path] = e.trackPeak.clone();
        }
        check("both render paths meter the same", Arrays.equals(pk[0], pk[1]));
        check(String.format("levels: track 2 at half the level and half the fader is 12 dB under track 1 (%.2f)", db(pk[0][0]) - db(pk[0][1])), Math.abs(db(pk[0][0]) - db(pk[0][1]) - 12.04) < 0.3);
        check("an empty track reads nothing", pk[0][7] == 0);

        // ---- the lab's meters
        Engine e = new Engine();
        for (int i = 0; i < 100; i++) { e.renderBlock(cs, null, null, tv, bl, br, Sfx.BLOCK); lab.meterBlock(e, false, 0, true, false, bl, br); e.inPeak = 0; }
        float top = lab.mMax[0], was0 = lab.mLvl[0];
        check(String.format("a playing track shows its level (%.1f dB), the mix over it", db(top)), Math.abs(top - pk[0][0]) < 0.01 && lab.mLvl[SfxLab.M_MIX] > lab.mLvl[0] && lab.metersMoving);
        for (int i = 0; i < 172; i++) lab.meterBlock(e, false, 0, false, false, bl, br);
        check(String.format("a second after it stops it has fallen 30 dB (%.1f); the hold and the highest stay", db(lab.mLvl[0] / was0)), Math.abs(db(lab.mLvl[0] / was0) + 30) < 0.5 && lab.mHold[0] > 0.5 * top && lab.mMax[0] == top);
        for (int i = 0; i < 1000; i++) lab.meterBlock(e, false, 0, false, false, bl, br);
        check("then they are at rest and the window can idle", !lab.metersMoving && lab.mMax[0] == top);
        lab.meterBlock(e, false, 0, true, true, bl, br);
        check("previewing a clip leaves the song's peaks", lab.mMax[0] == top);
        lab.meterBlock(e, false, 0, false, false, bl, br);
        lab.meterBlock(e, false, 0, true, false, bl, br);
        check("play starts them again", lab.mMax[0] == 0);
        press(lab, 40, lab.rulerY() + 10, 0);
        check("a click on the mix meter asks for a fresh start", lab.meterReset);

        // ---- a render's meters: the same as playing it live to the same place
        e = new Engine(); float[] at = new float[Sfx.TRACKS];
        for (int i = 0; i <= (Sfx.SR + Sfx.BLOCK / 2) / Sfx.BLOCK; i++) {
            Arrays.fill(e.trackPeak, 0); e.inPeak = 0;
            e.renderBlock(cs, null, null, tv, bl, br, Sfx.BLOCK);
        }
        for (int k = 0; k < at.length; k++) at[k] = (float) e.trackPeak[k];
        float atMix = (float) e.inPeak;
        lab.soloMask = 0;
        float[] mix = lab.renderMix(cs, tv, lab.heardMute(), 0);
        lab.cachePk = lab.renderPk; lab.cache = mix; lab.cacheSeq = lab.editSeq; lab.cacheKey = lab.keyOff; lab.cacheSolo = 0;
        lab.meterBlock(e, true, Sfx.SR, false, false, bl, br);
        lab.meterBlock(e, true, Sfx.SR, true, false, bl, br);
        check(String.format("a rendered mix plays with the meters it was rendered with (%.1f dB)", db(lab.mMax[0])), lab.mMax[0] == at[0] && lab.mMax[1] == at[1] && lab.mMax[2] == at[2] && lab.mMax[SfxLab.M_MIX] == atMix && at[0] > 0.01);
        boolean v0 = lab.cacheValid(); lab.toggleSolo(0, false); boolean v1 = lab.cacheValid(); lab.toggleSolo(0, false);
        check("a solo plays live; letting go returns to the render", v0 && !v1 && lab.cacheValid());

        // ---- loudness
        SfxLab.Loudness ld = new SfxLab.Loudness();
        double[] t = tone(997, -23, 10);
        ld.add(t, t, t.length, false);
        check(String.format("997 Hz at -23 dBFS in both channels is -23 LUFS (%.2f, %.2f)", ld.shortT, ld.whole), Math.abs(ld.shortT + 23) < 0.1 && Math.abs(ld.whole + 23) < 0.1);
        double[] zero = new double[Sfx.SR * 20];
        ld.add(zero, zero, zero.length, false);
        check(String.format("silence is gated out of the whole (%.2f)", ld.whole), Math.abs(ld.whole + 23) < 0.2 && ld.shortT < -70);
        double[] q = tone(997, -36, 10);   // under the relative gate (10 LU below the mean)
        ld.reset(); ld.add(t, t, t.length, false); ld.add(q, q, q.length, false);
        check(String.format("a quiet part 13 LU down is gated out (%.2f)", ld.whole), Math.abs(ld.whole + 23) < 0.2);
        ld.reset();
        check("reset forgets", ld.whole == Double.NEGATIVE_INFINITY);

        // ---- painting
        if (a.length > 0) {
            lab.trackAmp[1] = Amp.defaults(); lab.trackComp[1] = Comp.defaults(); lab.mute[2] = true; lab.soloMask = 0;
            e = new Engine(); lab.meterReset = true;
            for (int i = 0; i < 600; i++) { e.renderBlock(cs, null, null, tv, bl, br, Sfx.BLOCK); lab.meterBlock(e, false, 0, true, false, bl, br); e.inPeak = 0; }
            Files.createDirectories(Paths.get(a[0]));
            for (int k = 0; k < 3; k++) {
                if (k == 1) lab.laneH = 18;
                if (k == 2) { lab.laneH = 44; lab.toggleSolo(1, false); }
                BufferedImage im = new BufferedImage(1200, 918, BufferedImage.TYPE_INT_RGB);
                Graphics2D g = im.createGraphics(); lab.paint(g); g.dispose();
                javax.imageio.ImageIO.write(im, "png", Paths.get(a[0], "mix_" + new String[]{"head", "slim", "solo"}[k] + ".png").toFile());
            }
            lab.soloMask = 0; lab.mute[2] = false;
        }

        // ---- saves
        Path dir = SfxLab.PROJECTS_DIR, f = dir.resolve("mixcheck.sfx");
        Files.createDirectories(dir);
        SfxLab.saveVersioned(f, "one\n");
        check("a first save has nothing to keep", Files.readString(f).equals("one\n") && SfxLab.versions(f).isEmpty());
        SfxLab.saveVersioned(f, "one\n");
        check("saving the same again keeps nothing", SfxLab.versions(f).isEmpty());
        SfxLab.saveVersioned(f, "two\n");
        check("a save keeps the one it replaces", Files.readString(f).equals("two\n") && SfxLab.versions(f).size() == 1 && Files.readString(SfxLab.versions(f).get(0)).equals("one\n"));
        for (int i = 0; i < 30; i++) SfxLab.saveVersioned(f, "v" + i + "\n");
        List<Path> vs = SfxLab.versions(f);
        check("the last " + SfxLab.KEEP_VERSIONS + " are kept, in order", vs.size() == SfxLab.KEEP_VERSIONS && Files.readString(vs.get(vs.size() - 1)).equals("v28\n") && Files.readString(vs.get(0)).equals("v9\n"));
        try (var ls = Files.list(dir)) { check("no temporary file is left", ls.noneMatch(p -> p.getFileName().toString().endsWith(".tmp"))); }
        Path sub = dir.resolve("mixcheck_dir"); Files.createDirectories(sub.resolve("x"));   // a save that fails: a folder is in its place
        boolean threw = false;
        try { SfxLab.safeWrite(sub, "no"); } catch (Exception ex) { threw = true; }
        check("a save that fails says so and leaves what was there", threw && Files.isDirectory(sub.resolve("x")) && !Files.exists(dir.resolve(".mixcheck_dir.tmp")));
        Path link = dir.resolve("mixcheck_link.sfx"); Files.deleteIfExists(link); Files.createSymbolicLink(link, f);
        SfxLab.safeWrite(link, "through\n");
        check("a linked project stays a link", Files.isSymbolicLink(link) && Files.readString(f).equals("through\n"));

        // the workspace: one version every so often
        Path ws = SfxLab.PROJECT_FILE;
        SfxLab.safeWrite(ws, "a\n"); SfxLab.keepVersion(ws, "b\n", 600_000); SfxLab.safeWrite(ws, "b\n"); int n1 = SfxLab.versions(ws).size();
        SfxLab.keepVersion(ws, "c\n", 600_000); int n2 = SfxLab.versions(ws).size();
        Files.setLastModifiedTime(ws, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() + 700_000));
        SfxLab.keepVersion(ws, "c\n", 600_000);
        check("the autosave keeps a version every ten minutes at most", n1 >= 1 && n2 == n1 && SfxLab.versions(ws).size() == n1 + 1);

        // opening one
        SfxLab.saveVersioned(f, lab.projectText());
        SfxLab.saveVersioned(f, "# SfxLab project v2: clip name type track start dur seed key=value...\n");
        lab.loadProjectFile(f);
        check("the song as saved last is empty", lab.clips.isEmpty() && "mixcheck.sfx".equals(lab.lastStampName));
        Path pick = null;
        for (Path v : lab.versionList()) if (SfxLab.versionLabel(v).contains("3 clips")) { pick = v; break; }
        check("its versions are listed: " + (pick == null ? "" : SfxLab.versionLabel(pick)), pick != null);
        lab.loadVersion(pick);
        check("a version opens under the song's own name", lab.clips.size() == 3 && "mixcheck.sfx".equals(lab.lastStampName));
        lab.doUndo();
        check("ctrl+Z goes back", lab.clips.isEmpty());

        // N: the workspace it clears is kept, as it stood
        System.setProperty("sfxlab.noautosave", "false");
        lab.clips.addAll(cs); lab.markEdit(); String was = lab.projectText();
        lab.clearWorkspace(); lab.saveProject(true);
        List<Path> wv = SfxLab.versions(ws);
        boolean kept = false; for (Path v : wv) kept |= Files.readString(v).equals(was);
        check("clearing the workspace keeps what was on it", kept && !Files.readString(ws).equals(was));
        int nv = wv.size();
        lab.loadProjectFile(f); lab.saveProject(true);
        check("a workspace nobody edited is not kept again", SfxLab.versions(ws).size() == nv);
        System.setProperty("sfxlab.noautosave", "true");

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
