package fr.celeste.scoreboard;

import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Scoreboard (Profil / Statistiques) + tab. Au-dessus de la tete : seulement le tag de team.
 * Dans le tab : tag, grade qui brille, pseudo blanc.
 */
final class Hud implements Listener {

    private static final TextColor SKY = TextColor.color(0x87CEEB);
    private static final TextColor LABEL = NamedTextColor.GRAY;
    private static final int LINES = 11;
    private static final String IP = "Celestesmp.boxtoplay.com";
    private static final String NAME = "✦ CÉLESTE SMP ✦";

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
        Bukkit.getScheduler().runTaskTimer(plugin, this::run, 4L, 4L);
    }

    void disable() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
            p.playerListName(null);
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
        Component title = title();
        Objective obj = sb.registerNewObjective("celeste", Criteria.DUMMY, title);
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

    /** Toutes les 4 ticks : reflet sur les grades. Toutes les secondes : statistiques et tab. */
    private void run() {
        tick++;
        boolean full = tick % 5 == 0;
        for (Player p : Bukkit.getOnlinePlayers()) {
            Board b = boards.get(p.getUniqueId());
            if (b == null) continue;
            if (full) refresh(p, b);
            else {
                b.lines()[2].prefix(row("Rang", shine(roles.rankShort(p.getUniqueId()))));
                tab(p);
            }
            b.obj().displayName(title());
        }
        for (Player t : Bukkit.getOnlinePlayers()) t.playerListName(listName(t));
    }

    private Component title() {
        return shine(Component.text(NAME, SKY).decorate(TextDecoration.BOLD));
    }

    // ============================================================ REFLET

    /** Un reflet blanc qui traverse le texte du grade. */
    private Component shine(Component c) {
        int len = Math.max(1, plain(c).length());
        double pos = (tick * 0.9) % (len + 8) - 4;
        return shine(c, pos, new int[]{0});
    }

    private String plain(Component c) {
        StringBuilder sb = new StringBuilder();
        if (c instanceof TextComponent tc) sb.append(tc.content());
        for (Component k : c.children()) sb.append(plain(k));
        return sb.toString();
    }

    private Component shine(Component c, double pos, int[] idx) {
        if (!(c instanceof TextComponent tc)) return c;
        TextComponent base = tc.content("").children(List.of());
        Component res = base;
        TextColor own = tc.color() != null ? tc.color() : NamedTextColor.WHITE;
        for (char ch : tc.content().toCharArray()) {
            double d = Math.abs(idx[0]++ - pos);
            res = res.append(base.content(String.valueOf(ch)).color(lighten(own, Math.max(0, 1 - d / 2.5) * 0.8)));
        }
        for (Component k : tc.children()) res = res.append(shine(k, pos, idx));
        return res;
    }

    private TextColor lighten(TextColor c, double t) {
        int r = (int) (c.red() + (255 - c.red()) * t);
        int g = (int) (c.green() + (255 - c.green()) * t);
        int b = (int) (c.blue() + (255 - c.blue()) * t);
        return TextColor.color(r, g, b);
    }

    // ============================================================ SCOREBOARD

    /** Ligne vide tres large : elle elargit le scoreboard. */
    private Component pad() {
        return Component.text(" ".repeat(36));
    }

    private Component section(String s) {
        return Component.text("» ", SKY).append(Component.text(s, NamedTextColor.WHITE).decorate(TextDecoration.BOLD));
    }

    private Component row(String label, Component value) {
        return Component.text(label + " · ", LABEL).append(value);
    }

    private Component white(String s) {
        return Component.text(s, NamedTextColor.WHITE);
    }

    private static String time(long secs) {
        long h = secs / 3600, m = (secs % 3600) / 60, s = secs % 60;
        return h > 0 ? h + "h " + m + "m " + s + "s" : m + "m " + s + "s";
    }

    private void refresh(Player p, Board b) {
        UUID id = p.getUniqueId();
        long secs = p.getStatistic(Statistic.PLAY_ONE_MINUTE) / 20L;
        boolean hasTeam = teams.teamOf(id) != null;

        Component[] l = new Component[LINES];
        l[0] = section("Profil");
        l[1] = row("Pseudo", white(p.getName()));
        l[2] = row("Rang", shine(roles.rankShort(id)));
        l[3] = row("Team", hasTeam ? teams.fullName(id) : Component.text("aucune", NamedTextColor.DARK_GRAY));
        l[4] = pad();
        l[5] = section("Statistiques");
        l[6] = row("Kills", white(String.valueOf(stats.get(id, "kills"))));
        l[7] = row("Morts", white(String.valueOf(stats.get(id, "deaths"))));
        l[8] = row("Temps", white(time(secs)));
        l[9] = pad();
        l[10] = Component.text("✦ ", SKY)
                .append(Component.text(IP, SKY));
        for (int i = 0; i < LINES; i++) b.lines()[i].prefix(l[i]);

        syncTeams(b.sb());
        tab(p);
    }

    // ============================================================ TAB

    private Component dashes() {
        return Component.text("                        ", NamedTextColor.GRAY).decorate(TextDecoration.STRIKETHROUGH);
    }

    private void tab(Player p) {
        String ip = IP;
        String discord = plugin.getConfig().getString("discord", "discord.gg/P7R2bSMwzW");
        Component header = Component.text()
                .append(Component.newline())
                .append(title())
                .append(Component.newline())
                .append(Component.text("Bienvenue, ", NamedTextColor.GRAY))
                .append(Component.text(p.getName(), NamedTextColor.WHITE).decorate(TextDecoration.BOLD))
                .append(Component.newline())
                .append(dashes())
                .build();
        Component footer = Component.text()
                .append(dashes())
                .append(Component.newline())
                .append(Component.text("Joueurs ", NamedTextColor.GRAY))
                .append(Component.text(Bukkit.getOnlinePlayers().size() + "/" + Bukkit.getMaxPlayers(), NamedTextColor.WHITE))
                .append(Component.text("  ✦  ", SKY))
                .append(Component.text("Ping ", NamedTextColor.GRAY))
                .append(Component.text(p.getPing() + " ms", NamedTextColor.WHITE))
                .append(Component.newline()).append(Component.newline())
                .append(Component.text("✦ IP » ", SKY)).append(Component.text(ip, NamedTextColor.WHITE))
                .append(Component.newline())
                .append(Component.text("✦ Discord » ", SKY)).append(Component.text(discord, NamedTextColor.WHITE))
                .append(Component.newline())
                .build();
        p.sendPlayerListHeaderAndFooter(header, footer);
    }

    /** Ligne du tab : [tag] GRADE (qui brille) | pseudo blanc. */
    private Component listName(Player t) {
        UUID id = t.getUniqueId();
        Component c = Component.empty();
        if (teams.teamOf(id) != null) {
            Component full = teams.fullName(id);
            c = c.append(teams.shineOf(teams.teamOf(id)) ? shine(full) : full).append(Component.space());
        }
        return c.append(shine(roles.rankDisplay(id)))
                .append(Component.text(" | ", NamedTextColor.DARK_GRAY))
                .append(Component.text(t.getName(), NamedTextColor.WHITE));
    }

    /**
     * Un team par joueur : sert a trier le tab par grade et a afficher le tag de team et le grade
     * au-dessus de la tete (quand on regarde le joueur). Le pseudo reste blanc.
     */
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
            if (teams.teamOf(t.getUniqueId()) != null) pre = teams.tag(t.getUniqueId()).append(Component.space());
            pre = pre.append(roles.rankDisplay(t.getUniqueId())).append(Component.text(" | ", NamedTextColor.DARK_GRAY));
            team.prefix(pre);
            team.color(NamedTextColor.WHITE);
        }
        for (Team team : new ArrayList<>(sb.getTeams())) {
            String n = team.getName();
            if (n.startsWith("t") && !keep.contains(n)) team.unregister();
        }
    }
}
