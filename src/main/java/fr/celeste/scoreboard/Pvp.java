package fr.celeste.scoreboard;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Statistiques seulement (kills, morts, serie) : aucun changement du gameplay vanilla. */
final class Pvp implements Listener, CommandExecutor, TabCompleter {

    private final JavaPlugin plugin;
    private final Stats stats;

    Pvp(JavaPlugin plugin, Stats stats) {
        this.plugin = plugin;
        this.stats = stats;
    }

    void enable() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        for (String n : List.of("stats", "top")) {
            if (plugin.getCommand(n) != null) {
                plugin.getCommand(n).setExecutor(this);
                plugin.getCommand(n).setTabCompleter(this);
            }
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        stats.name(e.getPlayer().getUniqueId(), e.getPlayer().getName());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        Player victim = e.getEntity();
        stats.add(victim.getUniqueId(), "deaths", 1);
        stats.set(victim.getUniqueId(), "streak", 0);
        Player killer = victim.getKiller();
        if (killer != null && !killer.equals(victim)) {
            stats.add(killer.getUniqueId(), "kills", 1);
            stats.add(killer.getUniqueId(), "streak", 1);
        }
    }

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        if (c.getName().equals("top")) {
            String what = a.length > 0 ? a[0].toLowerCase(Locale.ROOT) : "kills";
            String key = switch (what) {
                case "morts", "deaths" -> "deaths";
                case "serie", "streak" -> "streak";
                default -> "kills";
            };
            s.sendMessage(Ui.header("Top " + key));
            int i = 1;
            for (Map.Entry<String, Integer> en : stats.top(key, 10)) {
                NamedTextColor medal = i == 1 ? NamedTextColor.GOLD : i == 2 ? NamedTextColor.GRAY
                        : i == 3 ? NamedTextColor.YELLOW : NamedTextColor.DARK_GRAY;
                s.sendMessage(Component.text("  #" + i++ + " ", medal)
                        .append(Component.text(en.getKey(), NamedTextColor.WHITE))
                        .append(Component.text("  " + en.getValue(), Ui.SKY)));
            }
            if (i == 1) s.sendMessage(Ui.info("Aucune donnée pour l'instant."));
            return true;
        }
        UUID id = a.length > 0
                ? (Bukkit.getPlayerExact(a[0]) != null ? Bukkit.getPlayerExact(a[0]).getUniqueId() : stats.find(a[0]))
                : (s instanceof Player p ? p.getUniqueId() : null);
        if (id == null) {
            s.sendMessage(Ui.err("Joueur introuvable."));
            return true;
        }
        int k = stats.get(id, "kills"), d = stats.get(id, "deaths");
        s.sendMessage(Ui.header(stats.nameOf(id)));
        s.sendMessage(Ui.line("Kills", String.valueOf(k)));
        s.sendMessage(Ui.line("Morts", String.valueOf(d)));
        s.sendMessage(Ui.line("K/D", String.format(Locale.ROOT, "%.2f", d == 0 ? k : (double) k / d)));
        s.sendMessage(Ui.line("Série", String.valueOf(stats.get(id, "streak"))));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String label, String[] a) {
        List<String> out = new ArrayList<>();
        if (a.length != 1) return out;
        if (c.getName().equals("top")) return List.of("kills", "morts", "serie");
        for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
        return out;
    }
}
