import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A player's saved duel settings ("My defaults"), kept in a text file on their own device.
 * <p>
 * Settings that belong to a player are stored from the owner's point of view, "me" (the player who made the default)
 * and "opp" (whoever they are playing against), never as host/guest. When a default is loaded in a lobby,
 * {@link Preset#toWire(int)} turns them into the host/guest keys of Duel's SET for the seat the owner is in.
 * <p>
 * The file is plain text and can be edited by hand: a line "[name]" starts a default, then "key = value" lines.
 * Unknown keys are ignored; missing ones keep the normal lobby values.
 */
public class DuelDefaults {
    /** Symbols: as drawn, or the owner always X / always O (display only, like the lobby setting). */
    static final int LOOK_DRAWN = 0, LOOK_ME_X = 1, LOOK_ME_O = 2;

    public static class Preset {
        String name = "";
        int myBase = 30, myInc = 0, oppBase = 30, oppInc = 0;
        int myPen = 0, oppPen = 0;
        String list = Duel.DEFAULT_LIST, points = "";
        int gapMode = Duel.GAP_ONE_NEXT, gapSec = 3;
        /** As DuelScreen.END_NAMES: (played to the end ? 2 : 0) + (no move limit ? 1 : 0). */
        int endMode = 0;
        int look = LOOK_DRAWN;
        int atkBonus, atkInc, defBonus, defInc;
        boolean engine = true;
        boolean playAll;
        boolean noForced;

        Preset copy() {
            Preset p = new Preset();
            p.name = name;
            p.myBase = myBase; p.myInc = myInc; p.oppBase = oppBase; p.oppInc = oppInc;
            p.myPen = myPen; p.oppPen = oppPen;
            p.list = list; p.points = points;
            p.gapMode = gapMode; p.gapSec = gapSec; p.endMode = endMode; p.look = look;
            p.atkBonus = atkBonus; p.atkInc = atkInc; p.defBonus = defBonus; p.defInc = defInc;
            p.engine = engine;
            p.playAll = playAll;
            p.noForced = noForced;
            return p;
        }

        /** The lobby's current settings, seen from the player in seat {@code me}. */
        static Preset fromState(Duel.State s, int me) {
            Preset p = new Preset();
            int op = 1 - me;
            p.myBase = s.baseSec[me]; p.myInc = s.incSec[me]; p.oppBase = s.baseSec[op]; p.oppInc = s.incSec[op];
            p.myPen = s.penalty[me]; p.oppPen = s.penalty[op];
            p.list = s.list; p.points = s.points;
            p.gapMode = s.gapMode; p.gapSec = s.gapSec;
            p.endMode = (s.toEnd ? 2 : 0) + (s.noLimit ? 1 : 0);
            if (s.look == Duel.LOOK_DRAWN) p.look = LOOK_DRAWN;
            else p.look = s.fixedSymbol(me) == 0 ? LOOK_ME_X : LOOK_ME_O;
            p.atkBonus = s.atkBonus; p.atkInc = s.atkInc; p.defBonus = s.defBonus; p.defInc = s.defInc;
            p.engine = s.defEngine;
            p.playAll = s.playAll;
            p.noForced = s.noForced;
            return p;
        }

        /** Duel's SET keys and values for the owner sitting in seat {@code me} (0 = host, 1 = guest). */
        Map<String, String> toSettings(int me) {
            int op = 1 - me;
            Map<String, String> m = new LinkedHashMap<>();
            m.put("base" + me, "" + myBase);
            m.put("inc" + me, "" + myInc);
            m.put("base" + op, "" + oppBase);
            m.put("inc" + op, "" + oppInc);
            m.put("pen" + me, "" + myPen);
            m.put("pen" + op, "" + oppPen);
            m.put("list", list);
            m.put("points", points);
            m.put("gapmode", "" + gapMode);
            m.put("gapsec", "" + gapSec);
            m.put("endmode", "" + endMode);
            int hostX = me == 0 ? Duel.LOOK_HOST_X : Duel.LOOK_HOST_O;   // "I'm always X" from the host's seat
            m.put("look", "" + (look == LOOK_DRAWN ? Duel.LOOK_DRAWN
                    : look == LOOK_ME_X ? hostX : (hostX == Duel.LOOK_HOST_X ? Duel.LOOK_HOST_O : Duel.LOOK_HOST_X)));
            m.put("atkbonus", "" + atkBonus);
            m.put("atkinc", "" + atkInc);
            m.put("defbonus", "" + defBonus);
            m.put("definc", "" + defInc);
            m.put("engine", engine ? "1" : "0");
            m.put("playall", playAll ? "1" : "0");
            m.put("noforced", noForced ? "1" : "0");
            return m;
        }

        /** The LOAD message's settings part: "key=value&..." with URL-encoded values. */
        String toWire(int me) {
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, String> e : toSettings(me).entrySet()) {
                if (sb.length() > 0) sb.append('&');
                sb.append(Duel.enc(e.getKey())).append('=').append(Duel.enc(e.getValue()));
            }
            return sb.toString();
        }

        /** Why this default can't be saved, or null if it's fine. */
        String problem() {
            if (name.trim().isEmpty()) return "Give the default a name.";
            int[] l;
            try {
                l = Duel.parseList(list);
            } catch (IllegalArgumentException e) {
                return "Puzzle lengths: " + e.getMessage();
            }
            try {
                if (!points.trim().isEmpty()) Duel.parsePoints(points, l.length);
            } catch (IllegalArgumentException e) {
                return "Points: " + e.getMessage();
            }
            return null;
        }

        /** Every setting, one readable line each (for "Show settings"). */
        List<String> describe() {
            List<String> out = new ArrayList<>();
            out.add("Your time: " + myBase + " s + " + myInc + " s per move");
            out.add("Opponent's time: " + oppBase + " s + " + oppInc + " s per move");
            out.add("Puzzle lengths: " + list);
            out.add("Points: " + (points.trim().isEmpty() ? "1 for every minigame" : points));
            out.add("Your penalty: +" + myPen + " moves on every puzzle you attack");
            out.add("Opponent's penalty: +" + oppPen + " moves on every puzzle they attack");
            out.add("Between minigames: " + Duel.GAP_NAMES[clamp(gapMode, 0, Duel.GAP_NAMES.length - 1)] + ", then a " + gapSec + " s timer");
            out.add("A minigame ends: " + DuelScreen.END_NAMES[clamp(endMode, 0, 3)]);
            out.add("Symbols: " + LOOK_TEXT[clamp(look, 0, 2)]);
            out.add("Attacker bonus: +" + atkBonus + " s per puzzle + " + atkInc + " s per move");
            out.add("Defender bonus: +" + defBonus + " s per puzzle + " + defInc + " s per move");
            out.add("The defender can see the engine: " + (engine ? "yes" : "no"));
            out.add("Play every minigame, even once the match is decided: " + (playAll ? "yes" : "no"));
            out.add("Skip puzzles with only one first move that doesn't lose at once: " + (noForced ? "yes" : "no"));
            return out;
        }
    }

    static final String[] LOOK_TEXT = {"As drawn (can change every minigame)", "You always X, opponent always O",
            "You always O, opponent always X"};

    static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    // =====================================================================
    // The file
    // =====================================================================

    /** Where the defaults are kept: ~/.three-in-a-row/duel-defaults.txt (the property "threeinarow.defaults" overrides it). */
    static File file() {
        String over = System.getProperty("threeinarow.defaults");
        if (over != null && !over.isEmpty()) return new File(over);
        return new File(new File(System.getProperty("user.home", "."), ".three-in-a-row"), "duel-defaults.txt");
    }

    static List<Preset> load() {
        List<Preset> out = new ArrayList<>();
        File f = file();
        if (!f.isFile()) return out;
        try {
            return parse(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        } catch (IOException e) {
            return out;
        }
    }

    static void save(List<Preset> presets) throws IOException {
        File f = file();
        File dir = f.getAbsoluteFile().getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) throw new IOException("Couldn't make the folder " + dir);
        Files.write(f.toPath(), format(presets).getBytes(StandardCharsets.UTF_8));
    }

    static String format(List<Preset> presets) {
        StringBuilder sb = new StringBuilder();
        sb.append("# Three in a Row: my duel defaults (written by the game; \"my\" = you, \"opp\" = your opponent)\n");
        for (Preset p : presets) {
            sb.append('\n').append('[').append(p.name.replace("\n", " ").replace("]", ")")).append("]\n");
            line(sb, "myBase", p.myBase);
            line(sb, "myInc", p.myInc);
            line(sb, "oppBase", p.oppBase);
            line(sb, "oppInc", p.oppInc);
            line(sb, "myPenalty", p.myPen);
            line(sb, "oppPenalty", p.oppPen);
            line(sb, "list", p.list);
            line(sb, "points", p.points);
            line(sb, "gapMode", p.gapMode);
            line(sb, "gapSec", p.gapSec);
            line(sb, "endMode", p.endMode);
            line(sb, "symbols", p.look == LOOK_ME_X ? "me X" : p.look == LOOK_ME_O ? "me O" : "drawn");
            line(sb, "attackerBonus", p.atkBonus);
            line(sb, "attackerInc", p.atkInc);
            line(sb, "defenderBonus", p.defBonus);
            line(sb, "defenderInc", p.defInc);
            line(sb, "defenderEngine", p.engine ? "yes" : "no");
            line(sb, "playEveryMinigame", p.playAll ? "yes" : "no");
            line(sb, "skipOneSafeMove", p.noForced ? "yes" : "no");
        }
        return sb.toString();
    }

    private static void line(StringBuilder sb, String k, Object v) {
        sb.append(k).append(" = ").append(String.valueOf(v).replace("\n", " ")).append('\n');
    }

    static List<Preset> parse(String text) {
        List<Preset> out = new ArrayList<>();
        Preset cur = null;
        for (String raw : text.split("\r?\n")) {
            String l = raw.trim();
            if (l.isEmpty() || l.startsWith("#")) continue;
            if (l.startsWith("[") && l.endsWith("]")) {
                cur = new Preset();
                cur.name = l.substring(1, l.length() - 1).trim();
                out.add(cur);
                continue;
            }
            int eq = l.indexOf('=');
            if (cur == null || eq < 0) continue;
            String k = l.substring(0, eq).trim(), v = l.substring(eq + 1).trim();
            try {
                switch (k) {
                    case "myBase": cur.myBase = clamp(Integer.parseInt(v), 1, 3600); break;
                    case "myInc": cur.myInc = clamp(Integer.parseInt(v), 0, 600); break;
                    case "oppBase": cur.oppBase = clamp(Integer.parseInt(v), 1, 3600); break;
                    case "oppInc": cur.oppInc = clamp(Integer.parseInt(v), 0, 600); break;
                    case "myPenalty": cur.myPen = clamp(Integer.parseInt(v), 0, Duel.MAX_PENALTY); break;
                    case "oppPenalty": cur.oppPen = clamp(Integer.parseInt(v), 0, Duel.MAX_PENALTY); break;
                    case "list": cur.list = v; break;
                    case "points": cur.points = v; break;
                    case "gapMode": cur.gapMode = clamp(Integer.parseInt(v), Duel.GAP_TIMER, Duel.GAP_BOTH_NEXT); break;
                    case "gapSec": cur.gapSec = clamp(Integer.parseInt(v), 0, Duel.MAX_GAP_SEC); break;
                    case "endMode": cur.endMode = clamp(Integer.parseInt(v), 0, 3); break;
                    case "symbols": cur.look = v.equalsIgnoreCase("me X") ? LOOK_ME_X : v.equalsIgnoreCase("me O") ? LOOK_ME_O : LOOK_DRAWN; break;
                    case "attackerBonus": cur.atkBonus = clamp(Integer.parseInt(v), 0, Duel.MAX_BONUS_SEC); break;
                    case "attackerInc": cur.atkInc = clamp(Integer.parseInt(v), 0, Duel.MAX_BONUS_INC); break;
                    case "defenderBonus": cur.defBonus = clamp(Integer.parseInt(v), 0, Duel.MAX_BONUS_SEC); break;
                    case "defenderInc": cur.defInc = clamp(Integer.parseInt(v), 0, Duel.MAX_BONUS_INC); break;
                    case "defenderEngine": cur.engine = !v.equalsIgnoreCase("no"); break;
                    case "playEveryMinigame": cur.playAll = v.equalsIgnoreCase("yes"); break;
                    case "skipOneSafeMove": cur.noForced = v.equalsIgnoreCase("yes"); break;
                    default: break;
                }
            } catch (NumberFormatException ignored) {
                // a bad number keeps the normal value
            }
        }
        return out;
    }
}
