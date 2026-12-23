import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import sfxlab.runtime.*;

/** The step grid's rows (the pads) and the timeline's drums stay together (2026-12-22): a drum with hits gets a row, a
 *  partial swap keeps the old one's, undo carries the pads, no two rows for one drum, matching, and removing the
 *  instruments without notes. Reads the bank through SFXLAB_DIR. Args: the bank, a drum project, a shots folder. */
public class PadCheck {
    static int fails = 0;
    static void check(String what, boolean ok) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }
    static SfxLab lab;
    static long n(String name) { return lab.clips.stream().filter(c -> c.name.equals(name)).count(); }
    static void load(String f) throws Exception { lab.loadProjectFile(Paths.get(f)); lab.refreshKits(); Arrays.fill(lab.pads, null); lab.matchPads(); }
    public static void main(String[] a) throws Exception {
        if (System.getenv("SFXLAB_DIR") == null) { System.out.println("FAIL PadCheck writes the bank it reads: run it through tests/run.sh"); System.exit(1); }
        Files.copy(Paths.get(a[0]), SfxLab.INST_BANK, StandardCopyOption.REPLACE_EXISTING);
        lab = new SfxLab(); lab.setSize(1400, 931);
        load(a[1]);
        List<String> ds = lab.drumsInSong();
        boolean all = true; for (int i = 0; i < Math.min(ds.size(), SfxLab.NPADS); i++) all &= ds.get(i).equals(lab.padHead(i));
        check("matched rows are the song's drums " + ds, all && ds.size() > 3 && ds.get(0).equals("tr_kick"));

        // some of the hats swapped: both have rows
        List<Clip> hats = lab.clips.stream().filter(c -> c.name.startsWith("tr_hat")).sorted(Comparator.comparingDouble(c -> c.start)).toList();
        Arrays.fill(lab.pads, null); lab.pads[2] = lab.unitSpec("tr_hat");
        String before = Arrays.toString(lab.pads);
        lab.doSwap("tr_hat", "brass_hat", hats.subList(0, hats.size() / 2));
        check("half the hats swapped: the old hat keeps its row and the new one gets one", n("tr_hat") > 0 && n("brass_hat") > 0 && lab.padOf("tr_hat") == 2 && lab.padOf("brass_hat") >= 0);
        lab.doUndo();
        check("undo gives the pads back with the notes", n("brass_hat") == 0 && before.equals(Arrays.toString(lab.pads)));
        lab.doSwap("tr_hat", "brass_hat", null);
        check("all of them swapped: the row follows", n("tr_hat") == 0 && lab.padOf("brass_hat") == 2 && lab.padOf("tr_hat") < 0);
        lab.pads[4] = lab.unitSpec("tr_open_hat");
        lab.doSwap("tr_open_hat", "brass_hat", null);
        long rows = java.util.stream.IntStream.range(0, SfxLab.NPADS).filter(i -> "brass_hat".equals(lab.padHead(i))).count();
        check("one drum swapped into another that has a row: one row, not two", rows == 1);

        // a drum whose pads line knows nothing of it (a script, an old file)
        load(a[1]);
        int k = lab.padOf("tr_kick"); lab.ensureUnit("studio_kick", SfxLab.loadBank());
        lab.pads[k] = lab.unitSpec("studio_kick");
        lab.pads[9] = null;   // the kit fills all ten: one free for the kick (the drum that was there is left out)
        lab.clips.removeIf(c -> c.name.startsWith("tr_cowbell"));
        lab.removeUnits(List.of("tr_cowbell"));
        lab.stepsOn = false; lab.toggleSteps();
        check("opening the grid seats a drum with hits and no row, leaving the others", lab.padOf("tr_kick") >= 0 && lab.padOf("studio_kick") == k);
        BufferedImage img = new BufferedImage(1400, 931, BufferedImage.TYPE_INT_RGB); lab.paint(img.createGraphics());
        javax.imageio.ImageIO.write(img, "png", Paths.get(a[2]).resolve("pads-grid.png").toFile());
        for (int i = 0; i < SfxLab.NPADS; i++) if (lab.pads[i] == null || lab.padHead(i).equals("tr_kick")) lab.pads[i] = lab.unitSpec("studio_kick");
        check("with every pad taken it says how many are left out", lab.seatDrums() >= 1);
        lab.matchPads();
        check("matching drops the rows without hits", lab.padOf("studio_kick") < 0 && lab.padOf("tr_kick") == 0);

        // unused instruments
        int clips = lab.clips.size(), was = lab.insts.size();
        List<String> un = lab.unusedUnits();
        lab.pads[9] = lab.unitSpec("studio_kick");
        lab.insts.get("studio_kick").p[Sfx.P_LEVEL] *= 0.5;
        check("unused: " + un + "; one changed here is named as not in the bank", un.equals(List.of("studio_kick")) && lab.onlyHere(un, SfxLab.loadBank()).equals(un));
        lab.removeUnits(un);
        check("they go, layers and pad with them; no clip does", lab.unusedUnits().isEmpty() && !lab.insts.containsKey("studio_kick_thump") && lab.pads[9] == null && lab.clips.size() == clips);
        lab.doUndo();
        check("undo brings them back", lab.insts.size() == was && lab.insts.containsKey("studio_kick_thump") && lab.padOf("studio_kick") == 9);
        System.out.println(fails == 0 ? "ALL PASS" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
