import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import javax.swing.*;
import sfxlab.runtime.*;

/** The right-click menus with a full bank (2026-12-22: the swap menu had grown past the screen): in a song that holds
 *  every bank instrument, each menu and submenu of a clip, ctrl+I and a pad fits a laptop's screen; every whole bank
 *  instrument can be picked; a drum's twin in another kit is at the top and swaps; and `fit` folds any menu into any
 *  height without losing an entry. Reads the bank through SFXLAB_DIR. Args: the bank, a drum project, a shots folder. */
public class MenuCheck {
    static int fails = 0;
    static void check(String what, boolean ok) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }
    static int tallest; static String tallestName;
    /** Every entry under m by its path; the tallest popup on the way. */
    static void walk(JPopupMenu m, String path, Map<String, JMenuItem> out) {
        int h = m.getPreferredSize().height;
        if (h > tallest) { tallest = h; tallestName = path; }
        for (Component c : m.getComponents()) {
            if (c instanceof JMenu k) walk(k.getPopupMenu(), path + " > " + k.getText(), out);
            else if (c instanceof JMenuItem i && i.isEnabled()) out.put(path + " > " + i.getText(), i);
        }
    }
    static Map<String, JMenuItem> all(JPopupMenu m, String name) { tallest = 0; LinkedHashMap<String, JMenuItem> o = new LinkedHashMap<>(); walk(m, name, o); return o; }
    static void shot(JPopupMenu m, Path f) throws Exception {
        Dimension d = m.getPreferredSize(); m.setSize(d); m.doLayout();
        BufferedImage img = new BufferedImage(d.width, d.height, BufferedImage.TYPE_INT_RGB); Graphics2D g = img.createGraphics();
        for (Component c : m.getComponents()) { Graphics2D k = (Graphics2D) g.create(c.getX(), c.getY(), c.getWidth(), c.getHeight()); c.paint(k); k.dispose(); }
        g.dispose(); javax.imageio.ImageIO.write(img, "png", f.toFile());
    }

    public static void main(String[] a) throws Exception {
        if (System.getenv("SFXLAB_DIR") == null) { System.out.println("FAIL MenuCheck writes the bank it reads: run it through tests/run.sh"); System.exit(1); }
        Files.copy(Paths.get(a[0]), SfxLab.INST_BANK, StandardCopyOption.REPLACE_EXISTING);
        Path shots = Paths.get(a[2]); Files.createDirectories(shots);
        SfxLab lab = new SfxLab(); lab.setSize(1400, 931);
        lab.loadProjectFile(Paths.get(a[1])); lab.refreshKits();
        LinkedHashMap<String, Clip> bank = SfxLab.loadBank();
        Clip hat = lab.clips.stream().filter(c -> c.name.equals("tr_hat")).findFirst().orElseThrow();
        lab.sel = hat;
        final int SCREEN = 700;
        List<String> units = SfxLab.units(bank);

        shot(lab.clipMenuOf(hat, 300, 300), shots.resolve("menu-clip.png"));
        JMenu sw = lab.swapTargets("swap", "tr_hat", null, bank);
        shot(sw.getPopupMenu(), shots.resolve("menu-swap.png"));
        for (boolean big : new boolean[]{false, true}) {
            if (big) for (Clip b : bank.values()) lab.insts.putIfAbsent(b.name, b);
            String what = big ? "a song holding the whole bank (" + lab.insts.size() + ")" : "the kit's own project";
            all(lab.clipMenuOf(hat, 300, 300), "clip");
            check(what + ": the clip menu and all under it fit " + SCREEN + " px (tallest " + tallest + ": " + tallestName + ")", tallest <= SCREEN);
            all(lab.instrumentMenu(), "ctrl+I");
            check(what + ": the instrument menu too (tallest " + tallest + ": " + tallestName + ")", tallest <= SCREEN);
            lab.pads[0] = lab.unitSpec("tr_hat");
            Map<String, JMenuItem> pm = all(lab.padMenuOf(0, 0, 0), "pad");
            SfxLab.fit(lab.padMenuOf(0, 0, 0), SCREEN);
            check(what + ": a pad's menu names every whole instrument of the song", SfxLab.units(lab.insts).stream().allMatch(u -> pm.keySet().stream().anyMatch(k -> k.contains("> " + u + "  ("))));
        }
        Map<String, JMenuItem> to = all(lab.swapTargets("swap", "tr_hat", null, bank).getPopupMenu(), "swap");
        List<String> lost = units.stream().filter(u -> !u.equals("tr_hat") && to.keySet().stream().noneMatch(k -> !k.contains("in this song") && k.endsWith("> " + (SfxLab.drummy(u) ? SfxLab.kitLabel(lab.kitOf(u)) + " > " + lab.shortDrum(u) : u)))).toList();
        check("every whole bank instrument can be swapped in (" + units.size() + ")" + lost, lost.isEmpty());
        check("a splash, a china and a tick are drums of their kits", to.containsKey("swap > drums > brass kit > splash") && to.containsKey("swap > drums > brass kit > china") && to.containsKey("swap > drums > neon kit > tick"));
        check("no layer is offered on its own", to.keySet().stream().noneMatch(k -> k.contains("noir_slide_wah") || k.contains("brass_hat_body")));

        // the same drum from another kit, picked
        long n = lab.clips.stream().filter(c -> c.name.equals("tr_hat")).count();
        JMenuItem bh = to.get("swap > brass kit's hat");
        check("the brass kit's hat is at the top of a hat's swap menu", bh != null);
        bh.doClick();
        check("picking it swaps every hit (" + n + ")", n > 0 && lab.clips.stream().noneMatch(c -> c.name.equals("tr_hat")) && lab.clips.stream().filter(c -> c.name.equals("brass_hat")).count() == n && lab.clips.stream().anyMatch(c -> c.name.equals("brass_hat_body")));

        lab.doUndo();
        long kicks = lab.clips.stream().filter(c -> c.name.equals("tr_kick")).count();
        lab.swapKit("brass", null);
        check("the whole kit swapped for brass (cymbals only): hats and crash go, the " + kicks + " kicks stay", kicks > 0 && lab.clips.stream().filter(c -> c.name.equals("tr_kick")).count() == kicks
              && lab.clips.stream().anyMatch(c -> c.name.equals("brass_crash")) && lab.clips.stream().noneMatch(c -> c.name.equals("tr_hat") || c.name.equals("tr_open_hat") || c.name.equals("tr_crash")));
        check("a sound just called tick is no drum; neon_tick is", !SfxLab.drummy("tick") && !SfxLab.drummy("splash") && SfxLab.drummy("neon_tick") && SfxLab.drummy("brass_splash_air"));

        // the net under every menu
        JPopupMenu m = new JPopupMenu();
        for (int i = 0; i < 300; i++) { if (i % 40 == 39) m.addSeparator(); m.add(new JMenuItem("entry " + i)); }
        Deque<JPopupMenu> q = new ArrayDeque<>(List.of(m)); boolean ok = true; int levels = 0;
        while (!q.isEmpty()) {   // as opening each in turn does
            JPopupMenu p = q.poll(); SfxLab.fit(p, 500); levels++; ok &= p.getPreferredSize().height <= 500;
            for (Component c : p.getComponents()) if (c instanceof JMenu k) q.add(k.getPopupMenu());
        }
        List<String> got = all(m, "m").keySet().stream().map(k -> k.substring(k.lastIndexOf("> ") + 2)).toList();
        boolean order = got.size() == 300; for (int i = 0; order && i < 300; i++) order = got.get(i).equals("entry " + i);
        check("300 entries fold into 500 px menus (" + levels + " of them), none lost, in order", ok && order);
        JPopupMenu small = new JPopupMenu(); small.add(new JMenuItem("one")); small.add(new JMenuItem("two"));
        check("a menu that fits is left alone", !SfxLab.fit(small, 500) && small.getComponentCount() == 2);
        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
