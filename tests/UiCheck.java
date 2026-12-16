import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import sfxlab.runtime.*;

/** Headless checks of the 2026-12-15 UI pass: the hotbar (automatic, pinned, number keys, saved and re-read, skipped by
 *  the runtime's parser), the instrument browser (sections, kinds, filter, adding from the bank, a drop on a lane),
 *  saving to and deleting from the bank, the key table behind the hint line / F1 / ctrl+K, and the menu shortcut
 *  column. Never saves the project; edits the bank, so it runs only with SFXLAB_DIR set (tests/run.sh's scratch workspace). Writes a bank of its
 *  own into the scratch workspace when it has none, and leaves screenshots in the folder given as the first argument. */
public class UiCheck {
    static int fails = 0;
    static void check(String what, boolean ok) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }
    static void layoutAll(Component c) { c.doLayout(); if (c instanceof Container ct) for (Component k : ct.getComponents()) layoutAll(k); }
    static int clipCount(SfxLab lab) { synchronized (lab.lock) { return lab.clips.size(); } }

    public static void main(String[] a) throws Exception {
        if (System.getenv("SFXLAB_DIR") == null) {   // it deletes from the bank: only ever in the scratch workspace tests/run.sh sets up
            System.out.println("FAIL UiCheck edits the instrument bank: run it through tests/run.sh (SFXLAB_DIR is unset)");
            System.exit(1);
        }
        System.setProperty("java.awt.headless", "true");
        System.setProperty("sfxlab.noautosave", "true");
        Path shots = Paths.get(a.length > 1 ? a[1] : ".");
        Files.createDirectories(shots);
        if (!Files.exists(SfxLab.INST_BANK))   // a bank to browse: two plain instruments
            Files.writeString(SfxLab.INST_BANK, "inst felt_test 1 level=0.30000 pitch=12.00000\ninst flute_test 1 level=0.30000 pitch=24.00000\n");
        SfxLab lab = new SfxLab();
        lab.setSize(1200, 918);
        lab.loadProjectFile(Paths.get(a[0]));

        // the automatic hotbar
        String[] auto = lab.hotSlots();
        check("no hotbar line: the slots follow the project's instruments " + Arrays.toString(auto), !lab.hotbarSet && auto[0] != null && lab.insts.containsKey(auto[0]));
        HashSet<String> distinct = new HashSet<>();
        for (String u : auto) if (u != null) { check("a slot holds a drum's head, never a layer: " + u, lab.drumHead(u) == null || lab.drumHead(u).equals(u)); distinct.add(u); }

        // the browser
        SfxLab.InstBrowser b = new SfxLab.InstBrowser(lab);
        lab.instBrowser = b;
        b.refresh();
        SfxLab.InstBrowser.Entry pick = null;
        int rows = 0, songRows = 0;
        for (int i = 1; i < b.model.size() && b.model.get(i).header() == null; i++) songRows++;
        boolean songFirst = b.model.size() > 0 && "in this song".equals(b.model.get(0).header());
        for (int i = 0; i < b.model.size(); i++) {
            var e = b.model.get(i);
            if (e.header() != null) continue;
            rows++;
            if (pick == null && e.kit() == null && e.name() != null && !lab.insts.containsKey(e.name()) && !SfxLab.drummy(e.name())) pick = e;
        }
        check("the browser lists the song's instruments first (" + songRows + "), then the bank (" + rows + " rows in all)", songFirst && songRows > 0 && rows > songRows);
        check("a bank instrument the song lacks to add", pick != null);
        check("kinds: flute winds, violin strings, felt_piano keys, meow cats, kick drums, glint fx",
                SfxLab.InstBrowser.kindOf("flute", 1).equals("winds") && SfxLab.InstBrowser.kindOf("violin", 1).equals("strings")
                && SfxLab.InstBrowser.kindOf("felt_piano", 1).equals("keys") && SfxLab.InstBrowser.kindOf("meow", 5).equals("cats")
                && SfxLab.InstBrowser.kindOf("kick", 2).equals("drums") && SfxLab.InstBrowser.kindOf("glint", 3).equals("fx and other"));
        String q = pick.name().substring(0, Math.min(4, pick.name().length()));
        b.filter.setText(q);
        int hits = 0; boolean pickShown = false;
        for (int i = 0; i < b.model.size(); i++) { var e = b.model.get(i); if (e.header() == null) { hits++; if (pick.name().equals(e.name())) pickShown = true; } }
        check("the filter \"" + q + "\" narrows the list (" + hits + " of " + rows + ") and keeps " + pick.name(), pickShown && hits < rows);
        b.filter.setText("");

        // pinning, adding from the bank, the number keys
        lab.pinHot(8, null);
        check("emptying slot 9 makes the hotbar explicit", lab.hotbarSet && lab.hotbar[8] == null);
        check("adding from the bank makes it current", b.add(pick) && lab.insts.containsKey(pick.name()) && pick.name().equals(lab.curInst));
        int free = -1;
        for (int k = 0; k < SfxLab.HOT; k++) if (pick.name().equals(lab.hotbar[k])) free = k;
        check("...and it takes the first free slot", free >= 0);
        int n0 = clipCount(lab);
        lab.selTrack = 3; lab.playPos = 2.0;
        lab.hotKey(free, false);
        check("its number key places a note at the playhead on the selected track", clipCount(lab) == n0 + 1 && pick.name().equals(lab.sel.name) && lab.sel.track == 3);
        lab.hotKey(0, true);
        check("shift+1 pins the current instrument there, leaving its old slot", pick.name().equals(lab.hotbar[0]) && (free == 0 || lab.hotbar[free] == null));
        int n1 = clipCount(lab);
        lab.pinHot(5, null);
        lab.hotKey(5, false);
        check("an empty slot's key places nothing", clipCount(lab) == n1);

        // saved and read back; the runtime skips the line
        Path tmp = Files.createTempFile("uicheck", ".sfx");
        Files.writeString(tmp, lab.projectText());
        check("the project carries a hotbar line", lab.musicLines().contains("hotbar " + pick.name()));
        SfxLab lab2 = new SfxLab();
        lab2.loadProjectFile(tmp);
        check("the hotbar reads back", lab2.hotbarSet && pick.name().equals(lab2.hotbar[0]) && lab2.hotbar[5] == null);
        List<Clip> rt = SfxFormat.parseProject(Files.readAllLines(tmp), new boolean[1], new double[Sfx.TRACKS], new boolean[Sfx.TRACKS]);
        check("the runtime's parser reads the file clip for clip", rt.size() == clipCount(lab));
        Files.deleteIfExists(tmp);

        // a drop from the browser onto lane 6 places a note there
        int n2 = clipCount(lab);
        SfxLab.InstBrowser.Entry mine = null;
        for (int i = 0; i < b.model.size(); i++) if (pick.name().equals(b.model.get(i).name())) { mine = b.model.get(i); break; }
        lab.dropInst(mine, lab.xOf(4.0) + 3, lab.laneY(5) + 10);
        check("a drop on lane 6 places " + pick.name() + " there", clipCount(lab) == n2 + 1 && lab.sel.track == 5 && pick.name().equals(lab.sel.name));
        int n3 = clipCount(lab);
        lab.dropInst(mine, 5, lab.paletteY() + 5);
        check("a drop off the lanes only makes it current", clipCount(lab) == n3);

        // the bank from the browser: save / update only when it matters, delete (a drum with its layers, a kit with its drums)
        b.refresh();
        check("a bank instrument the song just took is the bank's patch: nothing to save", b.bankState(pick.name()) == 1);
        Clip pin = lab.insts.get(pick.name());
        pin.p[Sfx.P_LEVEL] = pin.p[Sfx.P_LEVEL] * 0.5 + 0.01;
        check("edited in the song: the bank's copy differs", b.bankState(pick.name()) == 2);
        b.saveToBank(pick.name());
        check("...and updating it makes them the same again", b.bankState(pick.name()) == 1);
        String drum = null; int layers = 0;
        for (String n : b.bank.keySet()) { String h = SfxLab.drumHead(n, b.bank.keySet()); if (h != null && h.equals(n)) { int k = SfxLab.drumNames(h, b.bank.keySet()).size(); if (k > layers) { layers = k; drum = n; } } }
        SfxLab.InstBrowser.Entry de = null, ke = null;
        for (var sec : b.sections().values()) for (var e : sec) { if (e.fromBank() && drum != null && drum.equals(e.name())) de = e; if (e.kit() != null && ke == null) ke = e; }
        if (de != null) {
            List<String> gone = SfxLab.drumNames(drum, b.bank.keySet());
            b.deleteFromBank(de);
            check("deleting the drum " + drum + " takes its " + gone.size() + " layers out of the bank", gone.stream().noneMatch(SfxLab.loadBank()::containsKey));
        }
        if (ke != null) {
            String kn = ke.kit();
            b.deleteFromBank(ke);
            check("deleting the " + kn + " kit takes its line and its drums out of the bank",
                    SfxLab.bankKits().stream().noneMatch(k -> k[0].equals(kn)) && !SfxLab.bankDrumsByKit(SfxLab.loadBank(), SfxLab.bankKits()).containsKey(kn));
        }
        check("the song keeps its own copies", lab.insts.containsKey(pick.name()));

        // the key table, the hint line, menus
        long runnable = lab.keyTable().stream().filter(k -> k.run() != null).count();
        check("the key table: " + lab.keyTable().size() + " entries, " + runnable + " ctrl+K can run", lab.keyTable().size() > 100 && runnable > 50);
        HashSet<String> groups = new HashSet<>(Arrays.asList(SfxLab.SHEET_GROUPS));
        check("every entry's group has a place on the F1 sheet", lab.keyTable().stream().allMatch(k -> groups.contains(k.group())));
        lab.mouseX = lab.hotRect(2).x + 4; lab.mouseY = lab.paletteY() + 6;
        check("the hint line over a hotbar slot names its key", lab.hintLine().startsWith("hotbar") && lab.hintLine().contains("3:"));
        lab.mouseX = 20; lab.mouseY = lab.laneY(0) + 10;
        check("the hint line over a track header", lab.hintLine().startsWith("track 1"));
        check("menu shortcuts go to a column of their own", SfxLab.item("copy  (ctrl+C)", () -> {}) instanceof SfxLab.HintItem
                && !(SfxLab.item("rename…", () -> {}) instanceof SfxLab.HintItem) && ((SfxLab.HintItem) SfxLab.item("copy  (ctrl+C)", () -> {})).hint.equals("ctrl+C"));
        check("eight full lanes in the default window", lab.visTracks() == 8);
        lab.showSearch();
        lab.searchQ = "quant"; lab.searchFilter();
        check("ctrl+K: \"quant\" finds quantize first", lab.searchOn && !lab.searchHits.isEmpty() && lab.searchHits.get(0).label().startsWith("quantize"));
        lab.searchQ = pick.name(); lab.searchFilter();
        String want = "instrument " + pick.name();
        check("ctrl+K finds the instrument " + pick.name(), lab.searchHits.stream().anyMatch(hh -> hh.label().equals(want)));
        lab.searchOn = false;

        // screenshots: the window, the F1 sheet, the browser
        lab.mouseX = -1;
        BufferedImage im = new BufferedImage(1200, 918, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = im.createGraphics(); lab.paint(g); g.dispose();
        javax.imageio.ImageIO.write(im, "png", shots.resolve("ui_timeline.png").toFile());
        lab.keySheetOn = true;
        g = im.createGraphics(); lab.paint(g); g.dispose();
        javax.imageio.ImageIO.write(im, "png", shots.resolve("ui_keys.png").toFile());
        lab.keySheetOn = false;
        b.setSize(250, 900); layoutAll(b);
        BufferedImage bi = new BufferedImage(250, 900, BufferedImage.TYPE_INT_RGB);
        g = bi.createGraphics(); b.paint(g); g.dispose();
        javax.imageio.ImageIO.write(bi, "png", shots.resolve("ui_browser.png").toFile());

        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
