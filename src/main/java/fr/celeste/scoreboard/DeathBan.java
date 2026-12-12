package fr.celeste.scoreboard;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Mort = ban de 3 jours + bruit de Wither. /unbandeath pour lever le ban d'un mort. */
final class DeathBan implements Listener, CommandExecutor, TabCompleter {

    private final JavaPlugin plugin;
    private final Store store;

    DeathBan(JavaPlugin plugin, Store store) {
        this.plugin = plugin;
        this.store = store;
    }

    void enable() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        var cmd = plugin.getCommand("unbandeath");
        if (cmd != null) {
            cmd.setExecutor(this);
            cmd.setTabCompleter(this);
        }
    }

    private boolean exempt(Player p) {
        return plugin.getConfig().getBoolean("death-ban-exempt-admins", true)
                && (p.isOp() || p.hasPermission("celeste.admin"));
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        for (Player o : Bukkit.getOnlinePlayers()) {
            o.playSound(o.getLocation(), Sound.ENTITY_WITHER_SPAWN, 1f, 1f);
        }
        if (exempt(p)) return;
        long hours = plugin.getConfig().getLong("death-ban-hours", 72);
        String ip = "";
        Store.Rec rec = store.add("BAN", p.getUniqueId(), p.getName(), Store.DEATH,
                "Tu es mort ! Ban de " + (hours / 24 >= 1 && hours % 24 == 0 ? (hours / 24) + " jours" : hours + " h"),
                hours * 3_600_000L, ip);
        e.deathMessage(Component.text(p.getName() + " est mort et disparaît pour " + hours / 24 + " jours.", NamedTextColor.RED));
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) p.kick(ModCommands.banScreen(rec));
        }, 60L);
        String url = Discord.url(plugin, "webhook-sanctions");
        if (url != null && !url.isEmpty()) {
            Map<String, String> f = new LinkedHashMap<>();
            f.put("Joueur", p.getName());
            f.put("Durée", hours + " h");
            Discord.send(plugin, url, "☠ Mort", 0xAA0000, f);
        }
    }

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        boolean ok = !(s instanceof Player p) || p.isOp() || p.hasPermission("celeste.mod");
        if (!ok) {
            s.sendMessage(Ui.err("Tu n'as pas la permission."));
            return true;
        }
        if (a.length == 0) {
            s.sendMessage(Ui.err("Utilisation : /unbandeath <joueur>"));
            return true;
        }
        for (Store.Rec r : store.deadList()) {
            if (r.targetName.equalsIgnoreCase(a[0])) {
                store.revokeDeath(r.target, s.getName());
                s.sendMessage(Ui.ok(r.targetName + " a été débanni."));
                return true;
            }
        }
        s.sendMessage(Ui.err("Aucun mort banni de ce nom."));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String l, String[] a) {
        List<String> out = new ArrayList<>();
        if (a.length != 1) return out;
        for (Store.Rec r : store.deadList()) {
            if (r.targetName.toLowerCase(Locale.ROOT).startsWith(a[0].toLowerCase(Locale.ROOT))) out.add(r.targetName);
        }
        return out;
    }
}
