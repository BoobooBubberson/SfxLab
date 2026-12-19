import java.awt.event.MouseEvent;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import sfxlab.runtime.*;

/** Headless checks of layered instruments: `layers` lines in the bank and the project, a melodic layer following its
 *  head's pitch (placing, the roll), the roll editing a hit whole, the jam keys, a layered instrument made from stacked
 *  clips, filling layers in, taking a layer off (the project overriding the bank), undo, and the lines saved and read
 *  back. Runs on a copy of the repo's instrument-bank.sfx (the first argument) in tests/run.sh's scratch workspace,
 *  putting the workspace's own bank back after. Never saves the project. */
public class LayerCheck {
    static int fails = 0;
    static void check(String what, boolean ok) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }
    static List<Clip> named(SfxLab lab, String n) { synchronized (lab.lock) { return lab.clips.stream().filter(c -> c.name.equals(n)).toList(); } }
    static int count(SfxLab lab) { synchronized (lab.lock) { return lab.clips.size(); } }

    public static void main(String[] a) throws Exception {
        if (System.getenv("SFXLAB_DIR") == null) { System.out.println("FAIL LayerCheck swaps the bank: run it through tests/run.sh"); System.exit(1); }
        System.setProperty("java.awt.headless", "true");
        System.setProperty("sfxlab.noautosave", "true");
        Path bankFile = SfxLab.INST_BANK;
        String keep = Files.exists(bankFile) ? Files.readString(bankFile) : null;
        Files.writeString(bankFile, Files.readString(Paths.get(a[0])));
        try { run(a); } finally { if (keep != null) Files.writeString(bankFile, keep); else Files.deleteIfExists(bankFile); }
        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }

    static void run(String[] a) throws Exception {
        SfxLab lab = new SfxLab();
        lab.setSize(1200, 918);
        lab.loadProjectFile(Paths.get(a[1]));
        lab.bpm = 120;
        LinkedHashMap<String, Clip> bank = SfxLab.loadBank();
        check("the bank layers fretless_body under fretless and flute_breath under flute",
                "fretless".equals(SfxLab.drumHead("fretless_body", bank.keySet())) && "flute".equals(SfxLab.drumHead("flute_breath", bank.keySet())));
        check("meow_choir stays an instrument of its own (no line, not a drum)", SfxLab.drumHead("meow_choir", bank.keySet()) == null);
        check("the kits don't take the layered instruments for drums", SfxLab.bankDrumsByKit(bank, SfxLab.bankKits()).values().stream().flatMap(List::stream).noneMatch(n -> n.startsWith("fretless") || n.startsWith("flute")));

        // fretless from the bank: both instruments and the line come in
        SfxLab.InstBrowser b = new SfxLab.InstBrowser(lab);
        lab.instBrowser = b;
        b.refresh();
        SfxLab.InstBrowser.Entry fe = null;
        for (var sec : b.sections().values()) for (var e : sec) if (e.fromBank() && "fretless".equals(e.name())) fe = e;
        check("the browser lists fretless once, as 2 layers", fe != null && fe.detail().contains("2 layers"));
        check("...and not fretless_body on its own", b.sections().values().stream().flatMap(List::stream).noneMatch(e -> "fretless_body".equals(e.name())));
        b.add(fe);
        check("adding it brings both instruments and the project's layers line", lab.insts.containsKey("fretless") && lab.insts.containsKey("fretless_body")
                && "layers fretless fretless_body".equals(lab.projLayerLine("fretless")) && lab.layered("fretless"));

        // placing: the body keeps its interval to the head
        Clip hi = lab.insts.get("fretless"), bi = lab.insts.get("fretless_body");
        double interval = bi.p[Sfx.P_PITCH] - hi.p[Sfx.P_PITCH];
        lab.lastPitch.put("fretless", hi.p[Sfx.P_PITCH] + 5);
        lab.curInst = "fretless";
        int n0 = count(lab);
        lab.placeNote(2, 1.0);
        List<Clip> hit = lab.hitOf(lab.sel);
        check("a double-click places both layers as one hit", count(lab) == n0 + 2 && hit.size() == 2);
        Clip body = hit.stream().filter(c -> c.name.equals("fretless_body")).findFirst().orElse(null);
        check("played 5 up, the body is 5 up too (interval " + interval + " st kept)", body != null && Math.abs(body.p[Sfx.P_PITCH] - (bi.p[Sfx.P_PITCH] + 5)) < 1e-9);

        // the roll shows the head and edits the hit whole
        lab.sel = hit.get(0); lab.multi.clear();
        lab.toggleRoll();
        check("the roll shows the hit as one note", lab.rollNotes().stream().filter(c -> Math.abs(c.start - 1.0) < 1e-6).count() == 1);
        int n1 = count(lab);
        int mx = lab.xOf(3.0) + 4, my = 0;
        for (int y = lab.tracksY() + 4; y < lab.tracksY() + lab.rollH(); y += 2) if (Math.round(lab.pitchAt(y)) == Math.round(hi.p[Sfx.P_PITCH] + 7)) { my = y + 1; break; }
        MouseEvent press = new MouseEvent(lab, MouseEvent.MOUSE_PRESSED, 0, 0, mx, my, 1, false, MouseEvent.BUTTON1);
        lab.chordIdx = 0;
        lab.rollPress(press, mx, my);
        lab.dragMode = 0;
        List<Clip> placed = lab.hitOf(lab.sel);
        Clip pb = placed.stream().filter(c -> c.name.equals("fretless_body")).findFirst().orElse(null);
        check("a click in the roll places both layers", count(lab) == n1 + 2 && placed.size() == 2);
        check("...the body at its interval below the clicked row", pb != null && Math.abs(pb.p[Sfx.P_PITCH] - (lab.sel.p[Sfx.P_PITCH] + interval)) < 1e-9);
        int n2 = count(lab);
        Clip headNote = placed.get(0);
        java.awt.Rectangle r = lab.rollRect(headNote);
        MouseEvent rclick = new MouseEvent(lab, MouseEvent.MOUSE_PRESSED, 0, java.awt.event.InputEvent.BUTTON3_DOWN_MASK, r.x + 2, r.y + 2, 1, true, MouseEvent.BUTTON3);
        lab.rollPress(rclick, r.x + 2, r.y + 2);
        check("a right-click deletes the hit, layers and all", count(lab) == n2 - 2);
        lab.toggleRoll();

        // jam keys play the whole instrument
        lab.jamKeys = null; lab.curInst = "fretless_body";
        lab.autoKeys();
        check("the jam keys play fretless with its body", "fretless+fretless_body".equals(lab.jamKeys));

        // a layered instrument from scratch: two clips stacked at the playhead
        lab.playPos = 4.0; lab.selTrack = 5;
        lab.addFromPalette(SfxLab.PRIMS[2]);   // pluck
        Clip pl = lab.sel;
        lab.addFromPalette(SfxLab.PRIMS[0]);   // tones
        Clip tn = lab.sel;
        pl.name = "zither"; tn.p[Sfx.P_PITCH] = pl.p[Sfx.P_PITCH] + 12;
        lab.multi.clear(); lab.multi.add(pl); lab.multi.add(tn); lab.sel = pl;
        check("two clips starting together can be layered", lab.layerable(lab.selection()));
        lab.makeLayeredFromSel();
        check("made: zither leads, the tones clip is its layer zither_tones", lab.insts.containsKey("zither") && "zither_tones".equals(tn.name)
                && "layers zither zither_tones".equals(lab.projLayerLine("zither")) && lab.hitOf(pl).size() == 2);
        lab.lastPitch.put("zither", pl.p[Sfx.P_PITCH] - 2);
        lab.curInst = "zither";
        lab.placeNote(5, 6.0);
        Clip zt = lab.hitOf(lab.sel).stream().filter(c -> c.name.equals("zither_tones")).findFirst().orElse(null);
        check("its notes place both, the octave above kept", zt != null && Math.abs(zt.p[Sfx.P_PITCH] - (lab.sel.p[Sfx.P_PITCH] + 12)) < 1e-9);

        // fill layers into a bare head note
        Clip bare = SfxLab.twin(lab.insts.get("zither"));
        bare.track = 6; bare.start = 8.0; bare.dur = 0.5;
        synchronized (lab.lock) { lab.clips.add(bare); }
        lab.fillLayers("zither");
        check("give every note its layers: the bare zither note gets its tones", lab.hitOf(bare).size() == 2);

        // saved and read back
        Path tmp = Files.createTempFile("layers", ".sfx");
        Files.writeString(tmp, lab.projectText());
        SfxLab lab2 = new SfxLab();
        lab2.loadProjectFile(tmp);
        check("the layers lines read back", "layers zither zither_tones".equals(lab2.projLayerLine("zither")) && lab2.layered("fretless") && lab2.layered("zither"));
        check("the runtime's parser reads the file clip for clip", SfxFormat.parseProject(Files.readAllLines(tmp), new boolean[1], new double[Sfx.TRACKS], new boolean[Sfx.TRACKS]).size() == count(lab));
        Files.deleteIfExists(tmp);

        // take the bank's layer off in this project, then undo
        lab.unlayer("fretless", "fretless_body");
        check("taking fretless_body off: the project says so over the bank", !lab.layered("fretless") && "layers fretless -".equals(lab.projLayerLine("fretless")));
        lab.doUndo();
        check("ctrl+Z puts the layering back", lab.layered("fretless") && "layers fretless fretless_body".equals(lab.projLayerLine("fretless")));

        // ---- strike layers (2026-12-19): a layer under 0.1 s long (a guitar's pick) keeps its own length
        SfxLab.InstBrowser.Entry ge = null;
        b.refresh();
        for (var sec : b.sections().values()) for (var e : sec) if (e.fromBank() && "sg_lead".equals(e.name())) ge = e;
        check("the bank has the synth guitars: sg_lead, 2 layers", ge != null && ge.detail().contains("2 layers"));
        b.add(ge);
        Clip gi = lab.insts.get("sg_lead"), pi = lab.insts.get("sg_lead_pick");
        check("its pick is a strike layer (" + (pi == null ? "-" : pi.dur + " s") + "), its head is not", pi != null && lab.strikeInst(pi) && !lab.strikeInst(gi));
        check("the voices' and fretless's layers are body layers", !lab.strikeInst(lab.insts.get("fretless_body")));
        lab.curInst = "sg_lead"; lab.lastNoteLen.remove("sg_lead"); lab.lastPitch.put("sg_lead", 19.0);
        lab.placeNote(5, 2.0);
        List<Clip> gh = lab.hitOf(lab.sel);
        Clip gp = gh.stream().filter(c -> c.name.equals("sg_lead_pick")).findFirst().orElse(null), gn = gh.get(0);
        check("placed on the timeline: the head first, the pick its own length under a longer note (" + gn.dur + " s)",
              gh.size() == 2 && gn.name.equals("sg_lead") && gn.type == Sfx.OSC && gn.track == 5 && gp.track == 5 && gp.dur == pi.dur && gn.dur > 0.2);
        check("the pick's filter stays where its instrument has it, whatever the note", gp.p[Sfx.P_CUT] == pi.p[Sfx.P_CUT] && gn.p[Sfx.P_PITCH] == 19.0);
        // a click on the pick (drawn over the note's first pixels) takes the note
        lab.pps = 130; lab.scroll = 0; lab.multi.clear(); lab.sel = null;
        java.awt.Rectangle cr = lab.clipRect(gp);
        MouseEvent tp = new MouseEvent(lab, MouseEvent.MOUSE_PRESSED, 0, java.awt.event.InputEvent.BUTTON1_DOWN_MASK, cr.x + 1, cr.y + cr.height / 2, 1, false, MouseEvent.BUTTON1);
        for (var ml : lab.getMouseListeners()) ml.mousePressed(tp);
        for (var ml : lab.getMouseListeners()) ml.mouseReleased(new MouseEvent(lab, MouseEvent.MOUSE_RELEASED, 0, 0, cr.x + 1, cr.y + cr.height / 2, 1, false, MouseEvent.BUTTON1));
        check("a click where the pick lies over the note selects the note, the pick with it", lab.sel == gn && lab.multi.contains(gp) && "sg_lead".equals(lab.curInst));
        // the roll: places the oscillator and the pick on the roll's track, and a longer note leaves the pick alone
        lab.toggleRoll();
        check("ctrl+P opens the note's own track", lab.rollTrack == 5 && lab.rollTemplate() == gi);
        int g0 = count(lab);
        mx = lab.xOf(4.0) + 4;
        for (int y = lab.tracksY() + 4; y < lab.tracksY() + lab.rollH(); y += 2) if (Math.round(lab.pitchAt(y)) == 24) { my = y + 1; break; }
        lab.rollPress(new MouseEvent(lab, MouseEvent.MOUSE_PRESSED, 0, 0, mx, my, 1, false, MouseEvent.BUTTON1), mx, my);
        List<Clip> rh = lab.hitOf(lab.sel);
        Clip rn = rh.get(0), rp = rh.stream().filter(c -> c.name.equals("sg_lead_pick")).findFirst().orElse(null);
        check("a click in the roll places the oscillator at the row and its pick, both on the roll's track",
              count(lab) == g0 + 2 && rn.type == Sfx.OSC && rn.p[Sfx.P_PITCH] == 24 && rn.track == 5 && rp != null && rp.track == 5 && rp.dur == pi.dur);
        int x2 = lab.xOf(rn.start + 2.0);
        for (var mm : lab.getMouseMotionListeners()) mm.mouseDragged(new MouseEvent(lab, MouseEvent.MOUSE_DRAGGED, 0, java.awt.event.InputEvent.BUTTON1_DOWN_MASK, x2, my, 1, false, MouseEvent.BUTTON1));
        lab.dragMode = 0;
        check("dragged out to " + rn.dur + " s, the pick is still " + rp.dur + " s", rn.dur > 1.5 && rp.dur == pi.dur);
        check("the roll shows the note once, at its row", lab.rollNotes().stream().filter(c -> c.name.startsWith("sg_") && Math.abs(c.start - rn.start) < 1e-6).toList().equals(List.of(rn)));
        lab.toggleRoll();
        // the timeline's right edge: the body layers of a voice go with the head, a strike stays
        lab.curInst = "fretless"; lab.placeNote(6, 2.0);
        List<Clip> fh = lab.hitOf(lab.sel);
        java.awt.Rectangle fr = lab.clipRect(fh.get(0));
        MouseEvent ep = new MouseEvent(lab, MouseEvent.MOUSE_PRESSED, 0, java.awt.event.InputEvent.BUTTON1_DOWN_MASK, fr.x + fr.width - 2, fr.y + fr.height / 2, 1, false, MouseEvent.BUTTON1);
        for (var ml : lab.getMouseListeners()) ml.mousePressed(ep);
        int x3 = lab.xOf(fh.get(0).start + 3.0);
        for (var mm : lab.getMouseMotionListeners()) mm.mouseDragged(new MouseEvent(lab, MouseEvent.MOUSE_DRAGGED, 0, java.awt.event.InputEvent.BUTTON1_DOWN_MASK, x3, fr.y + fr.height / 2, 1, false, MouseEvent.BUTTON1));
        for (var ml : lab.getMouseListeners()) ml.mouseReleased(new MouseEvent(lab, MouseEvent.MOUSE_RELEASED, 0, 0, x3, fr.y + fr.height / 2, 1, false, MouseEvent.BUTTON1));
        check("dragging a layered note's right edge on the timeline lengthens every body layer (" + fh.get(0).dur + ", " + fh.get(1).dur + ")",
              fh.size() == 2 && fh.get(0).dur > 2.5 && fh.get(0).dur == fh.get(1).dur);

        // the drums are still drums
        check("drums still layer by name (snare_body under snare)", "snare".equals(SfxLab.drumHead("snare_body", List.of("snare", "snare_body"))));
    }
}
