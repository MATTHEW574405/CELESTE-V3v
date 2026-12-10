package fr.celeste.scoreboard;

import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Statistic;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Scoreboard anime + tab (en-tete, pied de page, grades tries). */
final class Hud implements Listener {

    private static final String TITLE = "✦ CÉLESTE SMP ✦";
    private static final TextColor SKY = TextColor.color(0x87CEEB);
    private static final TextColor GRAY = TextColor.color(0xAAAAAA);
    private static final int LINES = 14;

    private record Board(Scoreboard sb, Objective obj, Team[] lines) {}

    private final JavaPlugin plugin;
    private final RoleManager roles;
    private final Stats stats;
    private final Teams teams;
    private final Map<UUID, Board> boards = new HashMap<>();
    private int tick;

    Hud(JavaPlugin plugin, RoleManager roles, Stats stats, Teams teams) {
        this.plugin = plugin;
        this.teams = teams;
        this.roles = roles;
        this.stats = stats;
    }

    void enable() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        for (Player p : Bukkit.getOnlinePlayers()) create(p);
        Bukkit.getScheduler().runTaskTimer(plugin, this::run, 2L, 2L);
    }

    void disable() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
        }
        boards.clear();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        create(e.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        boards.remove(e.getPlayer().getUniqueId());
    }

    private static String entry(int i) {
        return "§" + Integer.toHexString(i);
    }

    private void create(Player p) {
        Scoreboard sb = Bukkit.getScoreboardManager().getNewScoreboard();
        Objective obj = sb.registerNewObjective("celeste", Criteria.DUMMY, Component.text(TITLE, SKY));
        obj.setDisplaySlot(DisplaySlot.SIDEBAR);
        obj.numberFormat(NumberFormat.blank());
        Team[] lines = new Team[LINES];
        for (int i = 0; i < LINES; i++) {
            Team t = sb.registerNewTeam("ln" + i);
            t.addEntry(entry(i));
            obj.getScore(entry(i)).setScore(LINES - i);
            lines[i] = t;
        }
        p.setScoreboard(sb);
        boards.put(p.getUniqueId(), new Board(sb, obj, lines));
        refresh(p, boards.get(p.getUniqueId()));
    }

    private void run() {
        tick++;
        for (Player p : Bukkit.getOnlinePlayers()) {
            Board b = boards.get(p.getUniqueId());
            if (b == null) continue;
            b.obj().displayName(title(tick / 2.0));
            if (tick % 10 == 0) refresh(p, b);
        }
    }

    private Component title(double t) {
        double pos = (t * 1.5) % (TITLE.length() + 8) - 4;
        Component c = Component.empty();
        for (int i = 0; i < TITLE.length(); i++) {
            double mix = Math.max(0, 1 - Math.abs(i - pos) / 3.0);
            int r = (int) (0x87 + (0xFF - 0x87) * mix);
            int g = (int) (0xCE + (0xFF - 0xCE) * mix);
            int bl = (int) (0xEB + (0xFF - 0xEB) * mix);
            c = c.append(Component.text(String.valueOf(TITLE.charAt(i)), TextColor.color(r, g, bl))
                    .decorate(TextDecoration.BOLD));
        }
        return c;
    }

    private Component row(String label, String value) {
        return Component.text(label + " ", GRAY).append(Component.text(value, NamedTextColor.WHITE));
    }

    private void refresh(Player p, Board b) {
        UUID id = p.getUniqueId();
        long secs = p.getStatistic(Statistic.PLAY_ONE_MINUTE) / 20L;
        String time = (secs / 3600) + "h " + ((secs % 3600) / 60) + "m";
        Component[] l = new Component[LINES];
        l[0] = Component.empty();
        l[1] = row("» Joueur", p.getName());
        l[2] = Component.text("» Grade ", GRAY).append(roles.rankDisplay(id));
        l[3] = Component.text("\u00BB Team ", GRAY).append(teams.teamOf(id) == null
                ? Component.text("aucune", NamedTextColor.DARK_GRAY) : teams.tag(id));
        l[4] = Component.empty();
        l[5] = row("\u2726 \u00C9toiles", String.valueOf(stats.get(id, "stars")));
        l[6] = row("\u2694 Kills", String.valueOf(stats.get(id, "kills")));
        l[7] = row("\u2620 Morts", String.valueOf(stats.get(id, "deaths")));
        l[8] = row("\uD83D\uDD25 S\u00E9rie", String.valueOf(stats.get(id, "streak")));
        l[9] = Component.empty();
        l[10] = row("\u00BB En ligne", Bukkit.getOnlinePlayers().size() + "/" + Bukkit.getMaxPlayers());
        l[11] = row("\u00BB Temps", time);
        l[12] = Component.empty();
        l[13] = Component.text(plugin.getConfig().getString("server-ip", "play.celestesmp.net"), SKY);
        for (int i = 0; i < LINES; i++) b.lines()[i].prefix(l[i]);

        syncTeams(b.sb());

        double tps = Math.min(20.0, Bukkit.getTPS()[0]);
        Component header = Component.text()
                .append(Component.text("✦ CÉLESTE SMP ✦", SKY).decorate(TextDecoration.BOLD))
                .append(Component.newline())
                .append(Component.text(plugin.getConfig().getString("server-ip", "play.celestesmp.net"), GRAY))
                .build();
        Component footer = Component.text("Ping " + p.getPing() + " ms · TPS " + String.format("%.1f", tps)
                + " · " + Bukkit.getOnlinePlayers().size() + " en ligne", GRAY);
        p.sendPlayerListHeaderAndFooter(header, footer);
    }

    /** Un team par joueur (nom = poids inverse + pseudo) : le tab est trie par grade. */
    private void syncTeams(Scoreboard sb) {
        Set<String> keep = new HashSet<>();
        for (Player t : Bukkit.getOnlinePlayers()) {
            int w = Math.max(0, Math.min(999, 999 - roles.weightOf(t.getUniqueId())));
            String name = String.format("t%03d%s", w, t.getName());
            if (name.length() > 16) name = name.substring(0, 16);
            keep.add(name);
            Team team = sb.getTeam(name);
            if (team == null) team = sb.registerNewTeam(name);
            if (!team.hasEntry(t.getName())) team.addEntry(t.getName());
            Component pre = roles.rankDisplay(t.getUniqueId()).append(Component.space());
            if (teams.teamOf(t.getUniqueId()) != null) pre = pre.append(teams.tag(t.getUniqueId())).append(Component.space());
            team.prefix(pre);
        }
        for (Team team : new ArrayList<>(sb.getTeams())) {
            String n = team.getName();
            if (n.startsWith("t") && !keep.contains(n)) team.unregister();
        }
    }
}
