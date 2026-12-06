package dk.pixelsmp.uhc;

import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Hver spiller får sit eget scoreboard. Linjerne opdateres via team-prefix,
 * så scoreboardet ikke flimrer.
 */
public final class ScoreboardHandler {

    private static final int MAX_LINES = 15;

    private static final class Board {
        final Scoreboard scoreboard;
        final Objective objective;
        int used = 0;

        Board(Scoreboard scoreboard, Objective objective) {
            this.scoreboard = scoreboard;
            this.objective = objective;
        }
    }

    private final UHCPlugin plugin;
    private final Map<UUID, Board> boards = new HashMap<>();

    public ScoreboardHandler(UHCPlugin plugin) {
        this.plugin = plugin;
    }

    private static String entry(int i) {
        // Unik, usynlig streng pr. linje
        return "\u00a7" + Integer.toHexString(i) + "\u00a7r";
    }

    private Board create(Player p) {
        Scoreboard sb = Bukkit.getScoreboardManager().getNewScoreboard();
        String titel = plugin.getConfig().getString("scoreboard.titel", "UHC");
        Component title = Component.text(titel, NamedTextColor.GOLD, TextDecoration.BOLD);
        Objective obj = sb.registerNewObjective("uhc", Criteria.DUMMY, title);
        obj.setDisplaySlot(DisplaySlot.SIDEBAR);
        // Skjul de røde tal i højre side
        obj.numberFormat(NumberFormat.blank());
        for (int i = 0; i < MAX_LINES; i++) {
            Team t = sb.registerNewTeam("l" + i);
            t.addEntry(entry(i));
        }
        p.setScoreboard(sb);
        Board b = new Board(sb, obj);
        boards.put(p.getUniqueId(), b);
        return b;
    }

    public void update(Player p, List<Component> lines) {
        Board b = boards.get(p.getUniqueId());
        if (b == null || p.getScoreboard() != b.scoreboard) {
            b = create(p);
        }
        int size = Math.min(lines.size(), MAX_LINES);
        for (int i = 0; i < size; i++) {
            Team t = b.scoreboard.getTeam("l" + i);
            if (t == null) continue;
            t.prefix(lines.get(i));
            b.objective.getScore(entry(i)).setScore(size - i);
        }
        for (int i = size; i < b.used; i++) {
            b.scoreboard.resetScores(entry(i));
        }
        b.used = size;
    }

    public void remove(Player p) {
        boards.remove(p.getUniqueId());
    }

    public void clearAll() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            try {
                if (boards.containsKey(p.getUniqueId())) {
                    p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
                }
            } catch (Exception ignored) {
            }
        }
        boards.clear();
    }
}
