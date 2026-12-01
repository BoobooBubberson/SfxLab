import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.List;
import sfxlab.runtime.*;

/** Headless checks of the timeline's music features: tempo and grid, the loop region, and instruments (the format,
 *  filling notes in from their instrument, turning a scripted piece into instruments without changing a sample of it,
 *  edits that reach every note following the instrument and none that override it, undo). Never saves.
 *  Args: the music fixtures folder (tests/fixtures/music), a scratch folder for renders. */
public class MusicCheck {
    static int fails = 0;
    static void check(String what, boolean ok) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }

    static List<String> wholeLines(List<Clip> cs) {
        ArrayList<String> out = new ArrayList<>();
        for (Clip c : cs) out.add(SfxFormat.clipLine(c));
        return out;
    }
    static String md5(Path f) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(Files.readAllBytes(f)));
    }

    public static void main(String[] a) throws Exception {
        System.setProperty("java.awt.headless", "true");
        System.setProperty("sfxlab.noautosave", "true");
        Path music = Paths.get(a.length > 0 ? a[0] : "tests/fixtures/music");
        Path out = Paths.get(a.length > 1 ? a[1] : ".build/test/music");
        Files.createDirectories(out);

        // ---- old projects: the instrument-aware loader returns exactly what the runtime's parser does
        List<Path> projects = new ArrayList<>();
        try (var st = Files.walk(SfxLab.PROJECTS_DIR)) { st.filter(p -> p.toString().endsWith(".sfx")).sorted().forEach(projects::add); }
        try (var st = Files.list(music)) { st.filter(p -> p.toString().endsWith(".sfx")).sorted().forEach(projects::add); }
        for (Path p : projects) {
            List<String> lines = Files.readAllLines(p);
            if (lines.stream().anyMatch(x -> x.startsWith("inst "))) continue;
            List<Clip> rt = SfxFormat.parseProject(lines, new boolean[1], null, null);
            List<Clip> lab = SfxLab.parseProject(p, new boolean[1], null, null);
            check("plain project loads as the runtime parses it: " + p.getFileName() + " (" + rt.size() + " clips)", wholeLines(rt).equals(wholeLines(lab)));
        }

        // ---- an instrument file written by sfxsong.py: notes take the patch, keep their own pitch / level / release
        Map<String, Clip> si = new LinkedHashMap<>();
        List<Clip> sn = SfxLab.parseProject(Files.readAllLines(music.resolve("inst_song.sfx")), new boolean[1], null, null, si);
        Clip pl = si.get("pluck");
        int ci = Sfx.idxOf(Sfx.TONE, "cutoff"), ri = Sfx.idxOf(Sfx.TONE, "resonance"), ti = Sfx.idxOf(Sfx.TONE, "timbre");
        boolean filled = sn.size() == 3 && pl != null && sn.stream().allMatch(c -> c.p[ci] == 0.28 && c.p[ri] == 0.45 && c.p[ti] == 1);
        check("sfxsong's inst / note lines: every note plays the patch", filled);
        check("...with its own pitch, level and release where its line gives them", sn.get(0).p[Sfx.P_PITCH] == 12 && sn.get(1).p[Sfx.P_LEVEL] == 0.5
              && sn.get(0).p[Sfx.P_LEVEL] == new Clip("d", Sfx.TONE, 0, 0, 1, 0).p[Sfx.P_LEVEL] && sn.get(0).p[Sfx.P_REL] == 0.2 && sn.get(2).p[Sfx.P_REL] == 0.48);

        SfxLab lab = new SfxLab();
        if (lab.benchOn) lab.toggleBench();   // lab.cfg may remember the bench view (GuiCheck runs first): the timeline
        check("the lab is on the timeline", !lab.benchOn);
        lab.loadProjectFile(music.resolve("inst_song.sfx"));
        check("its tempo line gives the lab 120 BPM in 3/4", lab.bpm == 120 && lab.meterNum == 3 && lab.meterDen == 4);

        // ---- a project with neither tempo nor instruments saves without the new lines
        Path pyr = SfxLab.PROJECTS_DIR.resolve("pyretic_synth.sfx");
        lab.loadProjectFile(pyr);
        String txt = lab.projectText();
        check("a project without tempo or instruments writes no tempo / loopr / inst lines",
              !txt.contains("\ntempo ") && !txt.contains("\nloopr ") && !txt.contains("\ninst "));
        List<Clip> back = SfxLab.parseProject(Arrays.asList(txt.split("\n")), new boolean[1], null, null, null);
        check("...and its clips survive the round trip", wholeLines(back).equals(wholeLines(SfxLab.parseProject(pyr, new boolean[1], null, null))));

        // ---- tempo, grid, bar.beat
        lab.setTempo(120, 4, 4, false);
        check("120 BPM: a beat is 0.5 s, a bar 2 s", Math.abs(lab.beatS() - 0.5) < 1e-12 && Math.abs(lab.barS() - 2) < 1e-12);
        check("bar.beat.16th of 0 s is 1.1.1, of 2.75 s is 2.2.3", lab.barBeat(0).equals("1.1.1") && lab.barBeat(2.75).equals("2.2.3"));
        lab.gridIdx = 5; lab.snapOn = true;
        check("the default grid is 1/16 in 4/4, an eighth-note triplet is 1/8T", lab.gridName(5).equals("1/16") && lab.gridName(4).equals("1/8T"));
        java.awt.event.MouseEvent noShift = new java.awt.event.MouseEvent(lab, java.awt.event.MouseEvent.MOUSE_DRAGGED, 0, 0, 0, 0, 1, false);
        check("a drag snaps to the 1/16 grid (0.13 s → 0.125 s)", Math.abs(lab.snap(0.13, noShift) - 0.125) < 1e-12);
        check("arrows step a grid cell, shift a bar", Math.abs(lab.nudgeStep(false) - 0.125) < 1e-12 && Math.abs(lab.nudgeStep(true) - 2) < 1e-12);
        lab.gridIdx = 4;
        check("triplet grid: 1/8T is a third of a beat", Math.abs(lab.gridS(4) - 0.5 / 3) < 1e-12);
        lab.setTempo(120, 7, 8, false);
        check("7/8: a bar is 7 beats and the half-beat grid is 1/16", lab.meterNum == 7 && lab.gridName(3).equals("1/16"));
        lab.setTempo(120, 4, 4, false);
        double s0;
        Clip first;
        synchronized (lab.lock) { first = lab.clips.get(0); }
        s0 = first.start;
        lab.setTempo(60, 4, 4, true);
        check("halving the tempo with 'move the clips' doubles every start", Math.abs(first.start - 2 * s0) < 1e-9);
        lab.doUndo();
        synchronized (lab.lock) { first = lab.clips.get(0); }
        check("undo brings the tempo and the clips back", lab.bpm == 120 && Math.abs(first.start - s0) < 1e-9);
        lab.setLoopRegion(2, 4);
        String t2 = lab.projectText();
        check("tempo and loop region are written", t2.contains("\ntempo 120 4/4\n") && t2.contains("\nloopr 2.0000 4.0000\n"));
        lab.loadMusic(Arrays.asList(t2.split("\n")));
        check("...and read back", lab.bpm == 120 && lab.meterNum == 4 && lab.loopA == 2 && lab.loopB == 4);
        double[] l = new double[Sfx.BLOCK], r = new double[Sfx.BLOCK];
        lab.addClick(0, l, r, Sfx.BLOCK);
        double pk = 0; for (double v : l) pk = Math.max(pk, Math.abs(v));
        check("the metronome clicks on the downbeat", pk > 0.05);

        // ---- a scripted piece becomes instruments without changing a single clip
        for (String piece : new String[]{"kit_audition.sfx", "meow_audition.sfx", "lantern_market.sfx"}) {
            Path f = music.resolve(piece);
            lab.loadProjectFile(f);
            List<String> before;
            synchronized (lab.lock) { before = wholeLines(lab.clips); }
            lab.instrumentsFromNames();
            int ni = lab.insts.size();
            String conv = lab.projectText();
            Map<String, Clip> ins = new LinkedHashMap<>();
            List<Clip> re = SfxLab.parseProject(Arrays.asList(conv.split("\n")), new boolean[1], null, null, ins);
            check(piece + ": " + ni + " instruments; every clip expands back to exactly what it was", ni > 0 && wholeLines(re).equals(before) && ins.size() == ni);
            long origBytes = Files.size(f), convBytes = conv.getBytes().length;
            check(String.format(Locale.ROOT, "%s: the file shrinks with instruments (%d → %d bytes)", piece, origBytes, convBytes), convBytes < origBytes);
            if (piece.equals("kit_audition.sfx")) {   // and renders to the same samples
                Path conF = out.resolve("kit_inst.sfx");
                Files.writeString(conF, conv);
                double[] tv = new double[Sfx.TRACKS]; Arrays.fill(tv, 1.0);
                SfxLab.renderFile(SfxLab.parseProject(f, new boolean[1], tv.clone(), new boolean[Sfx.TRACKS]), tv, new boolean[Sfx.TRACKS], out.resolve("kit_orig.wav"), false, false, false, true, 0);
                SfxLab.renderFile(SfxLab.parseProject(conF, new boolean[1], tv.clone(), new boolean[Sfx.TRACKS]), tv, new boolean[Sfx.TRACKS], out.resolve("kit_inst.wav"), false, false, false, true, 0);
                check("kit_audition renders bit-identical from its instrument form", md5(out.resolve("kit_orig.wav")).equals(md5(out.resolve("kit_inst.wav"))));
            }
        }

        // ---- editing an instrument: followers move, overrides stay, pitch is the note's, undo
        Clip in = null; int pi = -1;
        search:
        for (Clip c : lab.insts.values()) {
            List<Clip> ns = lab.notesOf(c);
            if (ns.size() < 3) continue;
            for (int i = 0; i < c.p.length; i++) {
                if (i == Sfx.P_PITCH || Sfx.discrete(c.type, i)) continue;
                final int fi = i; final Clip fc = c;
                long own = ns.stream().filter(n -> lab.overrides(n, fc, fi)).count();
                if (own > 0 && own < ns.size()) { in = c; pi = i; break search; }
            }
        }
        check("lantern_market has an instrument with both followers and overrides on one param", in != null);
        if (in != null) {
            List<Clip> ns = lab.notesOf(in);
            final Clip fin = in; final int fpi = pi;
            List<Clip> fol = ns.stream().filter(n -> !lab.overrides(n, fin, fpi)).toList(), own = ns.stream().filter(n -> lab.overrides(n, fin, fpi)).toList();
            double[] ownBefore = own.stream().mapToDouble(n -> n.p[fpi]).toArray();
            Clip selF = fol.get(0);
            lab.sel = selF; lab.editInst = true;
            Sfx.PSpec s = Sfx.spec(in.type, pi);
            double v = in.p[pi] + (s.max() - in.p[pi]) * 0.37;
            double orig = in.p[pi];
            lab.pushUndo("");
            lab.writeParam(selF, pi, v);
            boolean allF = fol.stream().allMatch(n -> n.p[fpi] == v);
            boolean ownSame = true; for (int k = 0; k < own.size(); k++) ownSame &= own.get(k).p[fpi] == ownBefore[k];
            check(in.name + "." + s.name() + ": the instrument edit reaches all " + fol.size() + " followers", allF && in.p[pi] == v);
            check("...and none of the " + own.size() + " notes that override it", ownSame);
            Clip oneNote = fol.get(1);
            lab.sel = oneNote; lab.editInst = false;
            lab.writeParam(oneNote, pi, s.min());
            check("with edits going to the note, only that note changes and it now overrides", oneNote.p[pi] == s.min() && in.p[pi] == v && lab.overrides(oneNote, in, pi) && fol.get(2).p[pi] == v);
            double p0 = selF.p[Sfx.P_PITCH], ip = in.p[Sfx.P_PITCH];
            lab.sel = selF; lab.editInst = true;
            lab.writeParam(selF, Sfx.P_PITCH, p0 + 3);
            check("pitch stays the note's even when edits go to the instrument", selF.p[Sfx.P_PITCH] == p0 + 3 && in.p[Sfx.P_PITCH] == ip);
            lab.pushToInst(oneNote, pi);
            check("push: the instrument takes the note's value and the followers come along", in.p[pi] == s.min() && fol.get(2).p[pi] == s.min() && !lab.overrides(oneNote, in, pi));
            lab.doUndo(); lab.doUndo();   // the push, then the slider edits
            Clip in2 = lab.insts.get(fin.name);
            boolean folBack = true;
            for (Clip n : lab.notesOf(in2)) folBack &= n.p[fpi] != v;
            check("undo takes the instrument and its notes back to before the edits", in2.p[fpi] == orig && folBack);

            // a sweep of a discrete param must not capture a note whose override it passes over
            Clip dIn = null; int di = -1;
            for (Clip c : lab.insts.values()) {
                if (lab.notesOf(c).size() < 2) continue;
                for (int i = 0; i < c.p.length; i++) if (Sfx.discrete(c.type, i) && Sfx.spec(c.type, i).max() - Sfx.spec(c.type, i).min() >= 2) { dIn = c; di = i; break; }
                if (dIn != null) break;
            }
            if (dIn != null) {
                List<Clip> dn = lab.notesOf(dIn);
                Sfx.PSpec ds = Sfx.spec(dIn.type, di);
                double lo = ds.min();
                lab.pushUndo("");
                for (Clip n : dn) n.p[di] = lo;
                dIn.p[di] = lo;
                Clip over = dn.get(dn.size() - 1);
                over.p[di] = lo + 1;                       // overrides at the next step up
                lab.sel = dn.get(0); lab.editInst = true;
                lab.writeParam(dn.get(0), di, lo + 1);     // a drag passing through that value...
                lab.writeParam(dn.get(0), di, lo + 2);     // ...and on past it
                check("a drag across " + ds.name() + " leaves the note overriding at the step it passed", over.p[di] == lo + 1 && dn.get(0).p[di] == lo + 2);
                lab.doUndo();
            }
        }

        // ---- placing notes
        lab.clearWorkspace();
        lab.setTempo(100, 4, 4, false);
        Clip src = new Clip("bell", Sfx.TONE, 0, 0, 1, 7);
        src.p[Sfx.P_PITCH] = 12;
        synchronized (lab.lock) { lab.clips.add(src); }
        lab.sel = src;
        lab.makeInstrument("bell", Sfx.TONE, src);
        lab.gridIdx = 5; lab.snapOn = true;
        lab.lastPitch.put("bell", 15.0);
        lab.placeNote(2, 1.0);
        Clip placed = lab.sel;
        double cell = 0.6 / 4;
        check("a placed note lands on the grid cell under the click, the instrument's typical length, at its last pitch",
              placed != src && placed.track == 2 && Math.abs(placed.start - Math.floor(1.0 / cell) * cell) < 1e-9
              && Math.abs(placed.dur - src.dur) < 1e-9 && placed.p[Sfx.P_PITCH] == 15 && lab.instOf(placed) != null);
        lab.transposeSel(12);
        check("ctrl+up with shift: an octave", placed.p[Sfx.P_PITCH] == 27);
        String nt = lab.projectText();
        String noteLn = Arrays.stream(nt.split("\n")).filter(x -> x.startsWith("clip bell") && x.contains(" 2 ")).findFirst().orElse("");
        check("a note's line carries only what differs (here just its pitch): " + noteLn.trim(),
              noteLn.contains("pitch=27") && !noteLn.contains("level=") && !noteLn.contains("cutoff="));

        Clip shortc = new Clip("x", Sfx.TONE, 0, 0, 0.19, 1);
        shortc.p[Sfx.P_REL] = 0.45; shortc.p[Sfx.idxOf(Sfx.TONE, "env_curve")] = 0.6;
        check(String.format(Locale.ROOT, "the short-envelope warning: the README's 0.19 s snare with release 0.45 peaks ~26 dB down (%.1f)", SfxLab.shortEnvDb(shortc)),
              Math.abs(SfxLab.shortEnvDb(shortc) - 26) < 1.5 && SfxLab.shortEnvDb(src) == 0);

        // ---- the bank: a piece's instruments in, back out as the same patches
        Files.deleteIfExists(SfxLab.INST_BANK);
        SfxLab.bankProjects(List.of(music.resolve("kit_audition.sfx").toString()));
        Map<String, Clip> bank = SfxLab.loadBank();
        check("--bank: kit_audition's " + bank.size() + " clip names become bank instruments, each with a typical length",
              bank.size() == 9 && bank.values().stream().allMatch(b -> b.dur > 0) && bank.get("kick").type == Sfx.NOISE);
        lab.addFromBank(bank.get("snare"));
        check("an instrument from the bank joins the project as the current one", lab.insts.containsKey("snare") && "snare".equals(lab.curInst));
        Files.deleteIfExists(SfxLab.INST_BANK);

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
