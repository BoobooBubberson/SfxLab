package sfxlab.runtime;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import static sfxlab.runtime.Sfx.*;
import static sfxlab.runtime.Samples.*;
import static sfxlab.runtime.Partials.*;

/** The .sfx line format: timeline clip lines, bench / family files (layer, range, bind, recipe, spell sections). */
public final class SfxFormat {
    private SfxFormat() {}

    public static String clipLine(Clip c) {
        StringBuilder sb = new StringBuilder(String.format(Locale.ROOT, "clip %s %d %d %.4f %.4f %d",
                c.name, c.type, c.track, c.start, c.dur, c.seed));
        for (int i = 0; i < c.p.length; i++)
            sb.append(String.format(Locale.ROOT, " %s=%.5f", key(c.type, i), c.p[i]));
        if (c.file != null) sb.append(" file=").append(c.file);
        if (c.vlink) sb.append(" vlink=1");
        sb.append(" keyed=").append(c.keyed);
        if (c.id != null) sb.append(" id=").append(c.id);   // only bench-born clips carry one: old files re-save byte-identical
        if (c.on != ON_NONE) sb.append(" on=").append(ON_NAMES[c.on]);
        sb.append(curveTokens(c));
        return sb.append('\n').toString();
    }
    /** Whether two curve lists play the same (the same list, or the same curves in the same order). */
    public static boolean sameCurves(Curve[] a, Curve[] b) {
        if (a == b) return true;
        int na = a == null ? 0 : a.length, nb = b == null ? 0 : b.length;
        if (na != nb) return false;
        for (int i = 0; i < na; i++) if (a[i] != b[i] && !a[i].token().equals(b[i].token())) return false;
        return true;
    }
    /** A clip's control curves as crv= tokens, each with a leading space (nothing when it has none). */
    public static String curveTokens(Clip c) {
        Curve[] cv = c.curves;
        if (cv == null) return "";
        StringBuilder sb = new StringBuilder();
        for (Curve u : cv) sb.append(' ').append(u.token());
        return sb.toString();
    }
    /** A project's lanes (`lane` lines): control curves in timeline time. Lines that do not parse are skipped. */
    public static List<Curve.Lane> parseLanes(List<String> lines) {
        ArrayList<Curve.Lane> out = new ArrayList<>();
        for (String line : lines) {
            String[] t = line.trim().split("\\s+");
            if (!t[0].equals("lane")) continue;
            try { out.add(Curve.Lane.parse(t)); } catch (IllegalArgumentException ignored) {}
        }
        return out;
    }

    /** The clips of a timeline project's lines (loop / track lines fill the optional outs). */
    public static List<Clip> parseProject(List<String> lines, boolean[] loopOut, double[] tvolOut, boolean[] muteOut) {
        ArrayList<Clip> out = new ArrayList<>();
        for (String line : lines) {
            String[] t = line.trim().split("\\s+");
            if (t.length == 0 || t[0].isEmpty() || t[0].startsWith("#")) continue;
            if (t[0].equals("loop")) { if (loopOut != null && t.length > 1) loopOut[0] = t[1].equals("1"); continue; }
            if (t[0].equals("track") && t.length > 3) {
                int i = Integer.parseInt(t[1]);
                if (i >= 0 && i < TRACKS) {
                    if (tvolOut != null) tvolOut[i] = Double.parseDouble(t[2]);
                    if (muteOut != null) muteOut[i] = t[3].equals("1");
                }
                continue;
            }
            if (!t[0].equals("clip") || t.length < 7) continue;
            int type = Math.max(0, Math.min(TYPE_NAMES.length - 1, Integer.parseInt(t[2])));
            int track = Math.max(0, Math.min(TRACKS - 1, Integer.parseInt(t[3])));
            Clip c = new Clip(t[1], type, track,
                    Double.parseDouble(t[4]), Double.parseDouble(t[5]), Long.parseLong(t[6]));
            parseTokens(c, t, 7);
            out.add(c);
        }
        return out;
    }


    /** A project's instruments (`inst` lines) as template clips. */
    public static LinkedHashMap<String, Clip> parseInsts(List<String> lines) {
        LinkedHashMap<String, Clip> out = new LinkedHashMap<>();
        for (String line : lines) {
            String[] t = line.trim().split("\\s+");
            if (t.length < 3 || !t[0].equals("inst")) continue;
            try {
                int type = Math.max(0, Math.min(TYPE_NAMES.length - 1, Integer.parseInt(t[2])));
                Clip c = new Clip(t[1], type, 0, 0, 0, 0);
                parseTokens(c, t, 3);
                for (int j = 3; j < t.length; j++) if (t[j].startsWith("len=")) c.dur = Double.parseDouble(t[j].substring(4));
                out.put(t[1], c);
            } catch (NumberFormatException ignored) {}
        }
        return out;
    }
    /** Fills every note in from its instrument: each param, the file and the key-tracking its own line leaves out.
     *  cs is what parseProject made of the same lines, one clip per `clip` line in order. */
    public static void fillNotes(List<String> lines, List<Clip> cs, Map<String, Clip> insts) {
        if (insts.isEmpty()) return;
        int k = 0;
        for (String line : lines) {
            String[] t = line.trim().split("\\s+");
            if (t.length < 7 || !t[0].equals("clip")) continue;   // the same lines SfxFormat.parseProject turns into clips
            Clip c = cs.get(k++);
            Clip in = insts.get(c.name);
            if (in == null || in.type != c.type) continue;
            boolean[] given = new boolean[c.p.length];
            boolean file = false, keyed = false, legacy = false, crv = false;
            for (int j = 7; j < t.length; j++) {
                int eq = t[j].indexOf('=');
                if (eq < 0) { legacy = true; break; }               // positional params: an old whole clip
                String key = t[j].substring(0, eq);
                if (key.equals("file")) file = true;
                else if (key.equals("keyed")) keyed = true;
                else if (key.equals("crv")) crv = true;
                else { int pi = idxOf(c.type, key); if (pi >= 0) given[pi] = true; }
            }
            if (legacy) continue;
            for (int i = 0; i < c.p.length; i++) if (!given[i]) c.p[i] = in.p[i];
            if (!file) c.file = in.file;
            if (!keyed) c.keyed = in.keyed;
            // an instrument's curves play on every note of it, in the note's own time; a note with crv= tokens of its
            // own keeps those instead (2026-12-20: phrasing on one note), `crv=-` meaning none at all
            if (!crv) c.curves = in.curves;
        }
    }
    /** A project as it plays: parseProject, then every note filled in from its instrument (`inst` lines). The lab loads
     *  every project through here, and so does anything else that plays one (the mod's score player). */
    public static List<Clip> parseProjectNotes(List<String> lines, boolean[] loopOut, double[] tvolOut, boolean[] muteOut, Map<String, Clip> instsOut) {
        List<Clip> cs = parseProject(lines, loopOut, tvolOut, muteOut);
        LinkedHashMap<String, Clip> in = parseInsts(lines);
        fillNotes(lines, cs, in);
        Curve.attach(cs, parseLanes(lines));
        if (instsOut != null) { instsOut.clear(); instsOut.putAll(in); }
        return cs;
    }

    /** The key=value tail of a clip or layer line (bare numbers are legacy
     *  positional params). Unknown keys are skipped, so newer files load in
     *  older builds. */
    public static void parseTokens(Clip c, String[] t, int from) {
        int type = c.type;
        for (int i = from; i < t.length; i++) {
            int eq = t[i].indexOf('=');
            String k = eq >= 0 ? t[i].substring(0, eq) : legacyName(type, i - from);
            if (k == null) continue;
            String val = eq >= 0 ? t[i].substring(eq + 1) : t[i];
            switch (k) {
                case "file" -> c.file = val;
                case "vlink" -> c.vlink = val.equals("1");
                case "keyed" -> c.keyed = Integer.parseInt(val) & KEY_BOTH;
                case "id" -> c.id = val;
                case "on" -> c.on = val.equals("lock") ? ON_LOCK : val.equals("unlock") ? ON_UNLOCK : val.equals("accept") ? ON_ACCEPT : ON_NONE;
                case "mute" -> c.lmute = val.equals("1");
                case "crv" -> {
                    try {
                        Curve u = Curve.parse(val);
                        Curve[] old = c.curves;
                        if (old == null) c.curves = new Curve[]{u};
                        else if (old.length < Curve.MAX) { Curve[] nw = Arrays.copyOf(old, old.length + 1); nw[old.length] = u; c.curves = nw; }
                    } catch (IllegalArgumentException ignored) {}   // an unreadable curve is dropped, like an unknown key
                }
                default -> {
                    int pi = idxOf(type, k);
                    if (pi >= 0) c.p[pi] = Double.parseDouble(val);
                }
            }
        }
    }

    public static Bench parseBench(List<String> lines) {
        Bench b = new Bench();
        for (String line : lines) {
            String[] t = line.trim().split("\\s+");
            if (t.length == 0 || t[0].isEmpty()) continue;
            if (t[0].startsWith("#")) { if (!line.trim().startsWith("# SfxLab ")) b.comments.add(line.trim()); continue; }
            switch (t[0]) {
                case "root" -> { if (t.length > 1) b.root = Double.parseDouble(t[1]); }
                case "palette" -> { if (t.length > 1) b.palette = t[1]; }
                case "name" -> b.name = line.trim().length() > 5 ? line.trim().substring(5) : null;
                case "recipe" -> {   // recipe tier=1 [secret=1] [rtol=0.1] X3p1r0.7 Y2p0 ...   (axis, integer ratio, phase in quarters, reach target; @amp is the old spelling of r)
                    ArrayList<RegulatorCore.Comp> cs = new ArrayList<>();
                    for (int i = 1; i < t.length; i++) {
                        if (t[i].startsWith("tier=")) b.tier = Integer.parseInt(t[i].substring(5));
                        else if (t[i].startsWith("secret=")) b.secret = t[i].endsWith("1");
                        else if (t[i].startsWith("rtol=")) b.rtol = Double.parseDouble(t[i].substring(5));
                        else {
                            java.util.regex.Matcher mm = java.util.regex.Pattern.compile("([XYZxyz])(\\d+)p(\\d)(?:[r@]([0-9.]+))?").matcher(t[i]);
                            if (mm.matches()) cs.add(new RegulatorCore.Comp("xyz".indexOf(Character.toLowerCase(mm.group(1).charAt(0))), Integer.parseInt(mm.group(2)), Integer.parseInt(mm.group(3)) % 4, mm.group(4) != null ? Math.max(0.05, Math.min(1, Double.parseDouble(mm.group(4)))) : 1));
                        }
                    }
                    if (b.tier < 1 || b.tier > 3) b.tier = 1;
                    b.comps = cs.toArray(new RegulatorCore.Comp[0]);
                }
                case "note" -> b.notes.add(line.trim().length() > 5 ? line.trim().substring(5) : "");
                case "layer" -> {
                    if (t.length < 6) continue;
                    int type = Math.max(0, Math.min(TYPE_NAMES.length - 1, Integer.parseInt(t[3])));
                    double dur = Double.parseDouble(t[4]);
                    Clip c = new Clip(t[2], type, 0, 0, dur > 0 ? dur : ENDLESS, Long.parseLong(t[5]));
                    c.id = t[1];
                    parseTokens(c, t, 6);
                    if (c.on == ON_NONE) c.dur = ENDLESS;
                    b.layers.add(c);
                }
                case "range" -> {
                    if (t.length < 5) continue;
                    Clip c = b.byId(t[1]);
                    if (c == null) continue;
                    int pi = idxOf(c.type, t[2]);
                    if (pi < 0) continue;
                    if (c.range == null) c.range = new HashMap<>();
                    c.range.put(pi, new double[]{Double.parseDouble(t[3]), Double.parseDouble(t[4])});
                    if (t.length > 5) { if (c.rnote == null) c.rnote = new HashMap<>(); c.rnote.put(pi, String.join(" ", Arrays.copyOfRange(t, 5, t.length))); }
                }
                case "bind" -> {   // bind signal id|* param [lo hi] [rel] [steps=N | scale=name]
                    if (t.length < 4) continue;
                    Bind bd = new Bind(t[1], t[2], t[3], Double.NaN, Double.NaN, false);
                    int nums = 0;
                    for (int i = 4; i < t.length; i++) {
                        if (t[i].equals("rel")) bd.rel = true;
                        else if (t[i].equals("off")) bd.mute = true;
                        else if (t[i].contains("=")) bd.setMap(t[i]);
                        else { try { double v = Double.parseDouble(t[i]); if (nums == 0) bd.lo = v; else if (nums == 1) bd.hi = v; nums++; } catch (NumberFormatException ignored) {} }
                    }
                    if (nums < 2) { bd.lo = Double.NaN; bd.hi = Double.NaN; }
                    b.binds.add(bd);
                }
                default -> {}
            }
        }
        return b;
    }

    public static String benchText(Bench b, double rootHz) { return benchText(b, rootHz, false); }
    /** A bench's lines; as a `section` (a spell inside a family file) without the header, `bench` and `root` lines. */
    public static String benchText(Bench b, double rootHz, boolean section) {
        StringBuilder sb = new StringBuilder();
        if (!section) {
            sb.append("# SfxLab family v2: layer id name type dur seed key=value... (dur 0 = endless) · range id param lo hi [note] · bind signal id|* param [lo hi] [rel] [steps=N | scale=<chord>] · note text · then `spell <id>` sections: name, recipe, the spell's layers at their lock values, its binds and notes\n");
            sb.append("bench ").append(FAMILY_FORMAT).append('\n');
            sb.append(String.format(Locale.ROOT, "root %.4f%n", rootHz));
        }
        for (String c : b.comments) sb.append(c).append('\n');
        if (b.name != null) sb.append("name ").append(b.name).append('\n');
        if (b.comps != null) sb.append(recipeLine(b)).append('\n');
        for (Clip c : b.layers) sb.append(layerLine(c));
        for (Clip c : b.layers)
            if (c.range != null)
                for (int pi : new TreeSet<>(c.range.keySet())) {
                    double[] r = c.range.get(pi);
                    sb.append("range ").append(c.id).append(' ').append(key(c.type, pi)).append(' ').append(fmtNum5(r[0])).append(' ').append(fmtNum5(r[1]));
                    String nt = c.rnote != null ? c.rnote.get(pi) : null;
                    if (nt != null && !nt.isBlank()) sb.append(' ').append(nt.trim());
                    sb.append('\n');
                }
        for (Bind bd : b.binds) sb.append(bd.line()).append('\n');
        for (String n : b.notes) sb.append("note ").append(n).append('\n');
        return sb.toString();
    }

    public static Family parseFamily(List<String> lines) {
        Bench pal = null; ArrayList<Spell> sps = new ArrayList<>();
        ArrayList<String> cur = new ArrayList<>(); String id = null;
        for (int i = 0; i <= lines.size(); i++) {
            String line = i < lines.size() ? lines.get(i) : null, t = line != null ? line.trim() : null;
            if (line == null || t.startsWith("spell ")) {
                Bench b = parseBench(cur);
                if (id == null) pal = b; else sps.add(makeSpell(id, b));
                cur = new ArrayList<>();
                if (line != null) id = t.substring(6).trim();
            } else cur.add(line);
        }
        return new Family(pal, sps);
    }
    public static Spell makeSpell(String id, Bench b) {
        Spell sp = new Spell();
        sp.id = id; sp.bench = b;
        if (b.name == null) b.name = id.replace('_', ' ');
        sp.name = b.name;
        if (b.comps != null && b.comps.length > 0) { sp.recipe = new RegulatorCore.Recipe(id, sp.name, b.tier, "", b.secret, b.comps); sp.recipe.rtol = b.rtol; }
        return sp;
    }
    public static String familyText(Bench pal, java.util.List<Spell> sps, double rootHz) {
        StringBuilder sb = new StringBuilder(benchText(pal, rootHz, false));
        for (Spell sp : sps) sb.append("\nspell ").append(sp.id).append('\n').append(benchText(sp.bench, rootHz, true));
        return sb.toString();
    }

    public static String recipeLine(Bench b) {
        StringBuilder sb = new StringBuilder("recipe tier=" + b.tier + (b.secret ? " secret=1" : "") + (b.rtol != RegulatorCore.DEFAULT_RTOL ? " rtol=" + fmtNum5(b.rtol) : ""));
        for (RegulatorCore.Comp c : b.comps) sb.append(' ').append("XYZ".charAt(c.axis())).append(c.n()).append('p').append(c.phase()).append(c.amp() != 1 ? "r" + fmtNum5(c.amp()) : "");
        return sb.toString();
    }
    public static String layerLine(Clip c) {
        StringBuilder sb = new StringBuilder(String.format(Locale.ROOT, "layer %s %s %d %.4f %d", c.id, c.name, c.type, c.on == ON_NONE ? 0 : c.dur, c.seed));
        for (int i = 0; i < c.p.length; i++) sb.append(String.format(Locale.ROOT, " %s=%.5f", key(c.type, i), c.p[i]));
        if (c.file != null) sb.append(" file=").append(c.file);
        sb.append(" keyed=").append(c.keyed);
        if (c.on != ON_NONE) sb.append(" on=").append(ON_NAMES[c.on]);
        if (c.lmute) sb.append(" mute=1");
        sb.append(curveTokens(c));
        return sb.append('\n').toString();
    }
    /** Why a recipe cannot be built (null when it can): an axis holds one motion at a ratio, never two (two on one
     *  axis at one station cannot be told apart, on the machine or in a reading); ratios run 1..7, reach 0.05..1.
     *  The tier is a label for the spell and limits nothing here: what a given machine can hold is the game's affair. */
    public static String recipeProblem(int tier, RegulatorCore.Comp[] comps) {
        for (int i = 0; i < comps.length; i++) for (int j = i + 1; j < comps.length; j++)
            if (comps[i].axis() == comps[j].axis() && comps[i].n() == comps[j].n())
                return "two motions on " + RegulatorCore.AXIS[comps[i].axis()] + " at ×" + comps[i].n() + " — an axis holds one motion at a ratio";
        for (RegulatorCore.Comp c : comps) if (c.n() < 1 || c.n() > 7) return "ratio ×" + c.n() + " — ratios run 1..7 (×8 is past the crank's cap once friction has its say)";
        for (RegulatorCore.Comp c : comps) if (c.amp() < 0.05 || c.amp() > 1) return "reach " + fmtNum5(c.amp()) + " — reach targets run 0.05..1";
        return null;
    }
    /** Whether two recipes trace the same figure as the machine judges it: the same motions, in one of the phase sets
     *  that are equivalent (see {@link RegulatorCore.Recipe#variants}), with reaches inside each other's tolerance. */
    public static boolean sameFigure(RegulatorCore.Comp[] a, RegulatorCore.Comp[] b) {
        if (a.length != b.length) return false;
        for (RegulatorCore.Comp[] v : new RegulatorCore.Recipe("", "", 1, "", false, a).variants()) {
            boolean all = true;
            for (RegulatorCore.Comp x : v) {
                boolean found = false;
                for (RegulatorCore.Comp y : b) if (x.axis() == y.axis() && x.n() == y.n() && x.phase() == y.phase() && Math.abs(x.amp() - y.amp()) <= RegulatorCore.DEFAULT_RTOL + 1e-9) { found = true; break; }
                if (!found) { all = false; break; }
            }
            if (all) return true;
        }
        return false;
    }
    public static String recipeProblem(Bench r) { return r == null || r.comps == null ? null : recipeProblem(r.tier, r.comps); }

    /** The family format version this runtime writes and reads (the `bench N` line). Version 1 is the format as frozen on
     *  2026-09-28; a change to the lines or keys bumps it, and a reader refuses a newer file (validateFamily). */
    public static final int FAMILY_FORMAT = 1;
    static final Set<String> FAMILY_LINES = Set.of("bench", "root", "palette", "name", "recipe", "note", "layer", "range", "bind", "spell");
    static final Set<String> CLIP_KEYS = Set.of("file", "vlink", "keyed", "id", "on", "mute", "crv");

    /** Everything wrong with a family file that the lenient parser would silently skip or misread: unknown lines and keys,
     *  bad numbers, binds and ranges that point at no layer, param or signal, duplicate ids, spells the machine cannot
     *  build, a file newer than this runtime. Empty = clean. The lab reports these when it loads a family; the mod should
     *  refuse a family that has any. */
    public static List<String> validateFamily(List<String> lines) {
        List<String> out = new ArrayList<>();
        // pass 1: sections, their layers, the spell ids
        List<String> spellIds = new ArrayList<>();
        Map<String, Map<String, Integer>> layers = new LinkedHashMap<>();   // section ("" = palette) -> layer id -> type
        String sec = "";
        layers.put(sec, new LinkedHashMap<>());
        for (int i = 0; i < lines.size(); i++) {
            String[] t = lines.get(i).trim().split("\\s+");
            if (t[0].equals("spell")) {
                sec = t.length > 1 ? t[1] : "?";
                if (spellIds.contains(sec)) out.add("line " + (i + 1) + ": spell " + sec + " appears twice");
                spellIds.add(sec); layers.put(sec, new LinkedHashMap<>());
            } else if (t[0].equals("layer") && t.length >= 6) {
                try {
                    int type = Integer.parseInt(t[3]);
                    if (type < 0 || type >= TYPE_NAMES.length) out.add("line " + (i + 1) + ": layer " + t[1] + " has unknown type " + t[3]);
                    else if (layers.get(sec).put(t[1], type) != null) out.add("line " + (i + 1) + ": layer id " + t[1] + " appears twice in " + (sec.isEmpty() ? "the palette" : "spell " + sec));
                } catch (NumberFormatException e) { out.add("line " + (i + 1) + ": layer " + t[1] + ": type is not a number"); }
            }
        }
        // pass 2: every line
        Map<String, RegulatorCore.Comp[]> recipes = new LinkedHashMap<>();
        sec = ""; boolean recipe = false;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).trim(), at = "line " + (i + 1) + ": ";
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] t = line.split("\\s+");
            if (!FAMILY_LINES.contains(t[0])) { out.add(at + "unknown line type `" + t[0] + "`"); continue; }
            Map<String, Integer> ls = layers.get(sec);
            try {
                switch (t[0]) {
                    case "bench" -> { int v = Integer.parseInt(t[1]); if (v > FAMILY_FORMAT) out.add(at + "written in family format " + v + ", newer than this runtime's " + FAMILY_FORMAT); }
                    case "root" -> { if (Double.parseDouble(t[1]) <= 0) out.add(at + "root must be a frequency above 0"); }
                    case "spell" -> {
                        if (!sec.isEmpty() && !recipe) out.add("spell " + sec + " has no recipe line: the machine cannot tune to it");
                        sec = t[1]; recipe = false;
                    }
                    case "recipe" -> {
                        if (sec.isEmpty()) { out.add(at + "a recipe belongs in a spell section, not the palette"); break; }
                        recipe = true;
                        int tier = 1; List<RegulatorCore.Comp> cs = new ArrayList<>();
                        for (int k = 1; k < t.length; k++) {
                            if (t[k].startsWith("tier=")) tier = Integer.parseInt(t[k].substring(5));
                            else if (t[k].startsWith("secret=")) { if (!t[k].matches("secret=[01]")) out.add(at + "secret takes 0 or 1"); }
                            else if (t[k].startsWith("rtol=")) Double.parseDouble(t[k].substring(5));
                            else {
                                java.util.regex.Matcher m = java.util.regex.Pattern.compile("([XYZxyz])(\\d+)p([0-3])(?:[r@]([0-9.]+))?").matcher(t[k]);
                                if (!m.matches()) { out.add(at + "recipe token `" + t[k] + "` is not a motion (like X3p1r0.7)"); continue; }
                                cs.add(new RegulatorCore.Comp("xyz".indexOf(Character.toLowerCase(m.group(1).charAt(0))), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)), m.group(4) != null ? Double.parseDouble(m.group(4)) : 1));
                            }
                        }
                        if (tier < 1 || tier > 3) out.add(at + "tier " + tier + " — tiers run 1..3");
                        else if (cs.isEmpty()) out.add(at + "the recipe has no motions");
                        else { String p = recipeProblem(tier, cs.toArray(new RegulatorCore.Comp[0])); if (p != null) out.add(at + p); else recipes.put(sec, cs.toArray(new RegulatorCore.Comp[0])); }
                    }
                    case "layer" -> {
                        if (t.length < 6) { out.add(at + "a layer line needs: layer id name type dur seed key=value..."); break; }
                        Double.parseDouble(t[4]); Long.parseLong(t[5]);
                        Integer type = ls.get(t[1]);
                        if (type == null) break;   // reported in pass 1
                        int ncrv = 0, kcrv = 0;
                        for (int k = 6; k < t.length; k++) if (t[k].startsWith("crv=")) ncrv++;
                        if (ncrv > Curve.MAX) out.add(at + "layer " + t[1] + " has " + ncrv + " curves; a clip takes " + Curve.MAX);
                        for (int k = 6; k < t.length; k++) {
                            int eq = t[k].indexOf('=');
                            if (eq < 0) { out.add(at + "layer " + t[1] + ": `" + t[k] + "` is not key=value"); continue; }
                            String key = t[k].substring(0, eq), val = t[k].substring(eq + 1);
                            if (CLIP_KEYS.contains(key)) {
                                if (key.equals("on") && !Arrays.asList(ON_NAMES).contains(val)) out.add(at + "layer " + t[1] + ": on=" + val + " is not one of " + String.join(", ", ON_NAMES));
                                if (key.equals("keyed")) Integer.parseInt(val);
                                if (key.equals("crv")) {
                                    try { String pr = Curve.parse(val).problem(type, kcrv, ncrv); if (pr != null) out.add(at + "layer " + t[1] + ": " + pr); }
                                    catch (IllegalArgumentException e) { out.add(at + "layer " + t[1] + ": " + e.getMessage()); }
                                    kcrv++;
                                }
                            } else if (idxOf(type, key) < 0) out.add(at + "layer " + t[1] + " (" + TYPE_NAMES[type] + ") has no param `" + key + "`");
                            else Double.parseDouble(val);
                        }
                    }
                    case "range" -> {
                        if (t.length < 5) { out.add(at + "a range line needs: range id param lo hi"); break; }
                        Integer type = ls.get(t[1]);
                        if (type == null) out.add(at + "range on `" + t[1] + "`, which is no layer here");
                        else if (idxOf(type, t[2]) < 0) out.add(at + "range on " + t[1] + "." + t[2] + ": no such param");
                        Double.parseDouble(t[3]); Double.parseDouble(t[4]);
                    }
                    case "bind" -> {
                        if (t.length < 4) { out.add(at + "a bind line needs: bind signal layer param [lo hi] [rel] [steps=N | scale=chord] [off]"); break; }
                        String sig = t[1];
                        boolean sigOk = sigIdx(sig) >= 0 || sig.matches("arm[1-3]\\.pitch") || sig.startsWith("score.") && spellIds.contains(sig.substring(6));
                        if (!sigOk) out.add(at + "bind on unknown signal `" + sig + "`");
                        if (t[2].equals(BenchMixer.SPELL_LAYER)) {
                            if (sec.isEmpty()) out.add(at + "`spell` binds belong in a spell section");
                            else if (!t[3].equals(BenchMixer.BLEND_PARAM)) out.add(at + "the spell row takes only `blend`, not `" + t[3] + "`");
                        } else if (t[2].equals("*")) {
                            if (ls.values().stream().noneMatch(ty -> idxOf(ty, t[3]) >= 0)) out.add(at + "bind * " + t[3] + ": no layer here has that param");
                        } else {
                            Integer type = ls.get(t[2]);
                            if (type == null) out.add(at + "bind on `" + t[2] + "`, which is no layer here");
                            else if (idxOf(type, t[3]) < 0) out.add(at + "bind on " + t[2] + "." + t[3] + ": no such param");
                        }
                        int nums = 0;
                        for (int k = 4; k < t.length; k++) {
                            if (t[k].equals("rel") || t[k].equals("off")) continue;
                            if (t[k].contains("=")) { if (!new Bind(sig, t[2], t[3], 0, 0, false).setMap(t[k])) out.add(at + "unknown mapping `" + t[k] + "`"); continue; }
                            Double.parseDouble(t[k]); nums++;
                        }
                        if (nums != 0 && nums != 2) out.add(at + "a bind takes both lo and hi, or neither (auto)");
                    }
                    default -> {}
                }
            } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) { out.add(at + "cannot read `" + line + "` (" + e.getMessage() + ")"); }
        }
        if (!sec.isEmpty() && !recipe) out.add("spell " + sec + " has no recipe line: the machine cannot tune to it");
        // two spells of one family whose recipes trace the same figure: the machine could not tell which it holds
        List<String> ids = new ArrayList<>(recipes.keySet());
        for (int i = 0; i < ids.size(); i++) for (int j = i + 1; j < ids.size(); j++)
            if (sameFigure(recipes.get(ids.get(i)), recipes.get(ids.get(j)))) out.add("spells " + ids.get(i) + " and " + ids.get(j) + " have the same sigil: the machine cannot tell them apart");
        return out;
    }
}
