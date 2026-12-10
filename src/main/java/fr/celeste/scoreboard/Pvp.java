package fr.celeste.scoreboard;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Twist PvP : etoiles, kills, series, primes, combat tag, protection de respawn. */
final class Pvp implements Listener, CommandExecutor, TabCompleter {

    private static final TextColor SKY = TextColor.color(0x87CEEB);
    private static final TextColor GOLD = TextColor.color(0xFFD60A);
    private static final List<String> COMBAT_BLOCKED =
            List.of("spawn", "home", "tpa", "tpaccept", "warp", "rtp", "back", "enderchest", "ec", "workbench", "wb", "ender");

    private final JavaPlugin plugin;
    private final Stats stats;
    private final Map<UUID, Long> tag = new ConcurrentHashMap<>();
    private final Map<UUID, Long> protect = new ConcurrentHashMap<>();
    private final Map<String, Long> farm = new ConcurrentHashMap<>();

    Pvp(JavaPlugin plugin, Stats stats) {
        this.plugin = plugin;
        this.stats = stats;
    }

    void enable() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        for (String n : List.of("etoiles", "pay", "top", "bounty")) {
            if (plugin.getCommand(n) != null) {
                plugin.getCommand(n).setExecutor(this);
                plugin.getCommand(n).setTabCompleter(this);
            }
        }
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            long now = System.currentTimeMillis();
            for (Map.Entry<UUID, Long> en : tag.entrySet()) {
                Player p = Bukkit.getPlayer(en.getKey());
                if (en.getValue() <= now) {
                    tag.remove(en.getKey());
                    if (p != null) p.sendActionBar(Component.text("✦ Tu n'es plus en combat.", NamedTextColor.GREEN));
                } else if (p != null) {
                    long left = (en.getValue() - now) / 1000 + 1;
                    p.sendActionBar(Component.text("⚔ En combat : " + left + "s", NamedTextColor.RED));
                }
            }
        }, 10L, 10L);
    }

    boolean inCombat(Player p) {
        Long t = tag.get(p.getUniqueId());
        return t != null && t > System.currentTimeMillis();
    }

    private long combatMs() {
        return plugin.getConfig().getInt("combat-seconds", 15) * 1000L;
    }

    // ============================================================ EVENEMENTS

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        stats.name(e.getPlayer().getUniqueId(), e.getPlayer().getName());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onProtect(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        Long t = protect.get(p.getUniqueId());
        if (t != null && t > System.currentTimeMillis()) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim)) return;
        Player attacker = null;
        if (e.getDamager() instanceof Player p) attacker = p;
        else if (e.getDamager() instanceof Projectile pr && pr.getShooter() instanceof Player p) attacker = p;
        if (attacker == null || attacker.equals(victim)) return;
        long until = System.currentTimeMillis() + combatMs();
        tag.put(victim.getUniqueId(), until);
        tag.put(attacker.getUniqueId(), until);
        protect.remove(attacker.getUniqueId());
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        long s = plugin.getConfig().getInt("respawn-protection", 5);
        if (s > 0) protect.put(e.getPlayer().getUniqueId(), System.currentTimeMillis() + s * 1000L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        if (inCombat(p) && !p.isDead()) {
            Bukkit.broadcast(Component.text("✦ " + p.getName() + " s'est déconnecté en combat !", NamedTextColor.RED));
            p.setHealth(0);
        }
        tag.remove(p.getUniqueId());
        protect.remove(p.getUniqueId());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Player p = e.getPlayer();
        if (!inCombat(p) || p.hasPermission("celeste.helper")) return;
        String cmd = e.getMessage().substring(1).split(" ")[0].toLowerCase(Locale.ROOT);
        if (cmd.contains(":")) cmd = cmd.substring(cmd.indexOf(':') + 1);
        if (COMBAT_BLOCKED.contains(cmd)) {
            e.setCancelled(true);
            p.sendMessage(Component.text("✦ Impossible pendant un combat.", NamedTextColor.RED));
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        Player victim = e.getEntity();
        UUID vid = victim.getUniqueId();
        stats.add(vid, "deaths", 1);
        int lost = stats.get(vid, "streak");
        stats.set(vid, "streak", 0);
        tag.remove(vid);

        Player killer = victim.getKiller();
        if (killer == null || killer.equals(victim)) return;
        UUID kid = killer.getUniqueId();
        tag.remove(kid);
        stats.add(kid, "kills", 1);
        int streak = stats.add(kid, "streak", 1);

        long now = System.currentTimeMillis();
        String key = kid + ":" + vid;
        Long last = farm.get(key);
        boolean sameIp = killer.getAddress() != null && victim.getAddress() != null
                && killer.getAddress().getAddress().equals(victim.getAddress().getAddress());
        if ((last != null && now - last < 180_000) || sameIp) {
            killer.sendMessage(Component.text("✦ Pas de récompense (même cible ou même IP).", NamedTextColor.GRAY));
            return;
        }
        farm.put(key, now);

        int bounty = stats.get(vid, "bounty");
        stats.set(vid, "bounty", 0);
        int reward = 10 + Math.min(10, streak) * 2 + bounty;
        stats.add(kid, "stars", reward);

        e.deathMessage(Component.text()
                .append(Component.text("☠ ", NamedTextColor.RED))
                .append(Component.text(victim.getName(), NamedTextColor.WHITE))
                .append(Component.text(" ⚔ ", NamedTextColor.GRAY))
                .append(Component.text(killer.getName(), NamedTextColor.WHITE))
                .append(Component.text(" (+" + reward + " ✦)", GOLD))
                .build());
        if (bounty > 0) {
            Bukkit.broadcast(Component.text("✦ " + killer.getName() + " a touché la prime de " + bounty
                    + " ✦ sur " + victim.getName() + " !", GOLD));
        }
        if (streak == 3 || streak == 5 || streak % 10 == 0) {
            Bukkit.broadcast(Component.text("✦ " + killer.getName() + " est en série de " + streak + " kills !", SKY));
        }
        if (lost >= 5) {
            Bukkit.broadcast(Component.text("✦ " + killer.getName() + " a stoppé la série de " + lost
                    + " de " + victim.getName() + ".", SKY));
        }
    }

    // ============================================================ COMMANDES

    private Component msg(String s) {
        return Component.text("✦ " + s, SKY);
    }

    private Component err(String s) {
        return Component.text("✦ " + s, NamedTextColor.RED);
    }

    private UUID resolve(String name) {
        Player p = Bukkit.getPlayerExact(name);
        return p != null ? p.getUniqueId() : stats.find(name);
    }

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        switch (c.getName()) {
            case "etoiles" -> stars(s, a);
            case "pay" -> pay(s, a);
            case "top" -> top(s, a);
            case "bounty" -> bounty(s, a);
            default -> { }
        }
        return true;
    }

    private void stars(CommandSender s, String[] a) {
        boolean admin = !(s instanceof Player p) || p.isOp() || p.hasPermission("celeste.admin");
        if (a.length >= 3 && admin && List.of("give", "take", "set").contains(a[0].toLowerCase(Locale.ROOT))) {
            UUID id = resolve(a[1]);
            int n;
            try {
                n = Integer.parseInt(a[2]);
            } catch (NumberFormatException ex) {
                s.sendMessage(err("Nombre invalide."));
                return;
            }
            if (id == null || n < 0) {
                s.sendMessage(err("Joueur introuvable ou nombre négatif."));
                return;
            }
            switch (a[0].toLowerCase(Locale.ROOT)) {
                case "give" -> stats.add(id, "stars", n);
                case "take" -> stats.add(id, "stars", -n);
                default -> stats.set(id, "stars", n);
            }
            s.sendMessage(msg(stats.nameOf(id) + " a maintenant " + stats.get(id, "stars") + " ✦"));
            return;
        }
        UUID id = a.length > 0 ? resolve(a[0]) : (s instanceof Player p ? p.getUniqueId() : null);
        if (id == null) {
            s.sendMessage(err("Joueur introuvable."));
            return;
        }
        s.sendMessage(msg(stats.nameOf(id) + " : " + stats.get(id, "stars") + " ✦ · "
                + stats.get(id, "kills") + " kills · " + stats.get(id, "deaths") + " morts · série "
                + stats.get(id, "streak")));
    }

    private void pay(CommandSender s, String[] a) {
        if (!(s instanceof Player p)) {
            s.sendMessage(err("Commande réservée aux joueurs."));
            return;
        }
        if (a.length < 2) {
            p.sendMessage(err("Usage : /pay <joueur> <montant>"));
            return;
        }
        UUID to = resolve(a[0]);
        int n;
        try {
            n = Integer.parseInt(a[1]);
        } catch (NumberFormatException ex) {
            p.sendMessage(err("Montant invalide."));
            return;
        }
        if (to == null || to.equals(p.getUniqueId()) || n < 1) {
            p.sendMessage(err("Joueur introuvable, toi-même, ou montant < 1."));
            return;
        }
        if (!stats.take(p.getUniqueId(), "stars", n)) {
            p.sendMessage(err("Tu n'as pas assez d'étoiles."));
            return;
        }
        stats.add(to, "stars", n);
        p.sendMessage(msg("Tu as donné " + n + " ✦ à " + stats.nameOf(to) + "."));
        Player t = Bukkit.getPlayer(to);
        if (t != null) t.sendMessage(msg(p.getName() + " t'a donné " + n + " ✦."));
    }

    private void top(CommandSender s, String[] a) {
        String what = a.length > 0 ? a[0].toLowerCase(Locale.ROOT) : "kills";
        String key = switch (what) {
            case "etoiles", "stars" -> "stars";
            case "serie", "streak" -> "streak";
            default -> "kills";
        };
        s.sendMessage(msg("Top " + key + " (kills, etoiles, serie)"));
        int i = 1;
        for (Map.Entry<String, Integer> en : stats.top(key, 10)) {
            s.sendMessage(Component.text("  " + i++ + ". " + en.getKey() + " — " + en.getValue(), NamedTextColor.WHITE));
        }
    }

    private void bounty(CommandSender s, String[] a) {
        if (a.length == 1 && a[0].equalsIgnoreCase("list")) {
            s.sendMessage(msg("Primes en cours"));
            for (Map.Entry<String, Integer> en : stats.top("bounty", 10)) {
                s.sendMessage(Component.text("  " + en.getKey() + " — " + en.getValue() + " ✦", GOLD));
            }
            return;
        }
        if (!(s instanceof Player p)) {
            s.sendMessage(err("Commande réservée aux joueurs."));
            return;
        }
        if (a.length < 2) {
            p.sendMessage(err("Usage : /bounty <joueur> <montant>  ou  /bounty list"));
            return;
        }
        UUID t = resolve(a[0]);
        int n;
        try {
            n = Integer.parseInt(a[1]);
        } catch (NumberFormatException ex) {
            p.sendMessage(err("Montant invalide."));
            return;
        }
        if (t == null || t.equals(p.getUniqueId()) || n < 10) {
            p.sendMessage(err("Joueur introuvable, toi-même, ou prime < 10."));
            return;
        }
        if (!stats.take(p.getUniqueId(), "stars", n)) {
            p.sendMessage(err("Tu n'as pas assez d'étoiles."));
            return;
        }
        int total = stats.add(t, "bounty", n);
        Bukkit.broadcast(Component.text("✦ " + p.getName() + " met une prime de " + n + " ✦ sur "
                + stats.nameOf(t) + " (total " + total + " ✦) !", GOLD));
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String label, String[] a) {
        List<String> out = new ArrayList<>();
        if (c.getName().equals("top") && a.length == 1) return List.of("kills", "etoiles", "serie");
        if (a.length == 1) {
            for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
            if (c.getName().equals("bounty")) out.add("list");
        }
        return out;
    }
}
