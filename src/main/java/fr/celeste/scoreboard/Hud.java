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
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Scoreboard anime + tab (en-tete, pied de page, grades tries, tag de team). */
final class Hud implements Listener {

    private static final String TITLE = "✦ CÉLESTE SMP ✦";
    private static final TextColor DIM = TextColor.color(0x7C8798);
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
        this.roles = roles;
        this.stats = stats;
        this.teams = teams;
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
        Objective obj = sb.registerNewObjective("celeste", Criteria.DUMMY, title(0));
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
        Board b = new Board(sb, obj, lines);
        boards.put(p.getUniqueId(), b);
        refresh(p, b);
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

    /** Titre en degrade ciel/lavande avec un reflet blanc qui traverse le texte. */
    private Component title(double t) {
        double pos = (t * 1.5) % (TITLE.length() + 8) - 4;
        Component c = Component.empty();
        int n = TITLE.length() - 1;
        for (int i = 0; i < TITLE.length(); i++) {
            double k = (double) i / n;
            int r = (int) (((Ui.C1 >> 16) & 255) * (1 - k) + ((Ui.C2 >> 16) & 255) * k);
            int g = (int) (((Ui.C1 >> 8) & 255) * (1 - k) + ((Ui.C2 >> 8) & 255) * k);
            int bl = (int) ((Ui.C1 & 255) * (1 - k) + (Ui.C2 & 255) * k);
            double mix = Math.max(0, 1 - Math.abs(i - pos) / 3.0);
            r += (int) ((255 - r) * mix);
            g += (int) ((255 - g) * mix);
            bl += (int) ((255 - bl) * mix);
            c = c.append(Component.text(String.valueOf(TITLE.charAt(i)), TextColor.color(r, g, bl))
                    .decorate(TextDecoration.BOLD));
        }
        return c;
    }

    private Component row(String icon, TextColor iconColor, String label, Component value) {
        return Component.text(icon + " ", iconColor).append(Component.text(label + " ", DIM)).append(value);
    }

    private Component white(String s) {
        return Component.text(s, NamedTextColor.WHITE);
    }

    private void refresh(Player p, Board b) {
        UUID id = p.getUniqueId();
        long secs = p.getStatistic(Statistic.PLAY_ONE_MINUTE) / 20L;
        String time = (secs / 3600) + "h " + ((secs % 3600) / 60) + "m";
        int k = stats.get(id, "kills");
        int d = stats.get(id, "deaths");
        String kd = String.format(Locale.ROOT, "%.2f", d == 0 ? k : (double) k / d);
        boolean hasTeam = teams.teamOf(id) != null;

        Component[] l = new Component[LINES];
        l[0] = Component.text("━━━━━━━━━━━━", NamedTextColor.DARK_GRAY);
        l[1] = row("»", Ui.SKY, "Joueur", Component.text(p.getName(), roles.nameColor(id)));
        l[2] = row("»", Ui.SKY, "Grade", roles.rankDisplay(id));
        l[3] = row("»", Ui.SKY, "Team", hasTeam ? teams.tag(id) : Component.text("aucune", NamedTextColor.DARK_GRAY));
        l[4] = Component.empty();
        l[5] = row("⚔", TextColor.color(0xFF6B6B), "Kills", white(String.valueOf(k)));
        l[6] = row("☠", TextColor.color(0xB388FF), "Morts", white(String.valueOf(d)));
        l[7] = row("✦", Ui.GOLD, "K/D", white(kd));
        l[8] = row("★", TextColor.color(0xFF9500), "Série", white(String.valueOf(stats.get(id, "streak"))));
        l[9] = Component.empty();
        l[10] = row("▶", Ui.OK, "En ligne", white(Bukkit.getOnlinePlayers().size() + "/" + Bukkit.getMaxPlayers()));
        l[11] = row("⌚", Ui.SKY, "Temps", white(time));
        l[12] = Component.text("━━━━━━━━━━━━", NamedTextColor.DARK_GRAY);
        l[13] = Ui.gradient(plugin.getConfig().getString("server-ip", "play.celestesmp.net"), Ui.C1, Ui.C2, false);
        for (int i = 0; i < LINES; i++) b.lines()[i].prefix(l[i]);

        syncTeams(b.sb());

        double tps = Math.min(20.0, Bukkit.getTPS()[0]);
        TextColor tpsColor = tps >= 19 ? Ui.OK : tps >= 15 ? Ui.GOLD : Ui.BAD;
        int ping = p.getPing();
        TextColor pingColor = ping < 80 ? Ui.OK : ping < 160 ? Ui.GOLD : Ui.BAD;
        Component header = Component.text()
                .append(Component.newline())
                .append(Ui.gradient(TITLE, Ui.C1, Ui.C2, true))
                .append(Component.newline())
                .append(Component.text(plugin.getConfig().getString("server-ip", "play.celestesmp.net"), DIM))
                .append(Component.newline())
                .build();
        Component footer = Component.text()
                .append(Component.newline())
                .append(Component.text("Ping ", DIM)).append(Component.text(ping + " ms", pingColor))
                .append(Component.text("  │  ", NamedTextColor.DARK_GRAY))
                .append(Component.text("TPS ", DIM)).append(Component.text(String.format(Locale.ROOT, "%.1f", tps), tpsColor))
                .append(Component.text("  │  ", NamedTextColor.DARK_GRAY))
                .append(Component.text(Bukkit.getOnlinePlayers().size() + " en ligne", DIM))
                .append(Component.newline())
                .build();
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
            Component pre = Component.empty();
            if (teams.teamOf(t.getUniqueId()) != null) pre = pre.append(teams.tag(t.getUniqueId())).append(Component.space());
            pre = pre.append(roles.rankDisplay(t.getUniqueId())).append(Component.space());
            team.prefix(pre);
            team.color(nearest(roles.nameColor(t.getUniqueId())));
        }
        for (Team team : new ArrayList<>(sb.getTeams())) {
            String n = team.getName();
            if (n.startsWith("t") && !keep.contains(n)) team.unregister();
        }
    }

    private NamedTextColor nearest(TextColor c) {
        return NamedTextColor.nearestTo(c);
    }
}
