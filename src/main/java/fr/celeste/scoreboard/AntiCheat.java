package fr.celeste.scoreboard;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Coeur de l'anti-cheat : points de violation (vl), alertes staff, webhook, reglages. */
final class AntiCheat implements Listener {

    private static final TextColor SKY = TextColor.color(0x87CEEB);

    private static final String DEFAULT = """
            # Anti-cheat de Celeste SMP (modifie ce fichier puis redemarre le serveur)
            alert-vl: 3
            kick: false
            kick-vl: 30
            setback: true
            cancel-hits: false
            checks:
              fly: true
              speed: true
              step: true
              ground: true
              jesus: true
              phase: true
              reach: true
              killaura: true
              autoclicker: true
              fastplace: true
              nuker: true
              scaffold: true
              blockreach: true
            """;

    private final JavaPlugin plugin;
    private final Map<UUID, Map<String, Double>> vl = new ConcurrentHashMap<>();
    private final Map<String, Long> alertCd = new ConcurrentHashMap<>();
    private final Map<String, Long> hookCd = new ConcurrentHashMap<>();
    private volatile long lastSetback = 0;
    private YamlConfiguration cfg = new YamlConfiguration();

    AntiCheat(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    void enable() {
        loadConfig();
        Bukkit.getPluginManager().registerEvents(this, plugin);
        new AcMove(plugin, this).enable();
        new AcCombat(plugin, this).enable();
        Bukkit.getScheduler().runTaskTimer(plugin, this::decay, 100L, 100L);
    }

    private void loadConfig() {
        File file = new File(plugin.getDataFolder(), "anticheat.yml");
        if (!file.exists()) {
            try {
                plugin.getDataFolder().mkdirs();
                Files.writeString(file.toPath(), DEFAULT, StandardCharsets.UTF_8);
            } catch (IOException ex) {
                plugin.getLogger().warning("Impossible de creer anticheat.yml : " + ex.getMessage());
            }
        }
        cfg = YamlConfiguration.loadConfiguration(file);
    }

    boolean enabled(String check) {
        return cfg.getBoolean("checks." + check, true);
    }

    boolean setbackEnabled() {
        return cfg.getBoolean("setback", true);
    }

    boolean cancelHits() {
        return cfg.getBoolean("cancel-hits", false);
    }

    long lastSetback() {
        return lastSetback;
    }

    /** Joueurs jamais surveilles : permission celeste.acbypass, creatif, spectateur. */
    boolean exemptAll(Player p) {
        GameMode gm = p.getGameMode();
        return p.hasPermission("celeste.acbypass") || gm == GameMode.CREATIVE || gm == GameMode.SPECTATOR;
    }

    void setback(Player p, Location to) {
        if (!setbackEnabled() || to == null) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!p.isOnline()) return;
            lastSetback = System.currentTimeMillis();
            p.teleport(to);
        });
    }

    void flag(Player p, String check, String detail, double points) {
        if (!enabled(check) || exemptAll(p)) return;
        double v = vl.computeIfAbsent(p.getUniqueId(), k -> new ConcurrentHashMap<>())
                .merge(check, points, Double::sum);
        if (v < cfg.getDouble("alert-vl", 3)) return;

        long now = System.currentTimeMillis();
        String key = p.getUniqueId() + check;

        Long last = alertCd.get(key);
        if (last == null || now - last > 3000) {
            alertCd.put(key, now);
            Component msg = Component.text()
                    .append(Component.text("✦ AC » ", SKY))
                    .append(Component.text(p.getName(), NamedTextColor.WHITE))
                    .append(Component.text(" → " + check + " (vl " + String.format("%.1f", v) + ") ", NamedTextColor.RED))
                    .append(Component.text(detail, NamedTextColor.GRAY))
                    .build();
            for (Player s : Bukkit.getOnlinePlayers()) {
                if (s.isOp() || s.hasPermission("celeste.helper")) s.sendMessage(msg);
            }
            plugin.getLogger().info("[AC] " + p.getName() + " " + check + " vl=" + String.format("%.1f", v) + " " + detail);
        }

        Long hook = hookCd.get(key);
        if (hook == null || now - hook > 20000) {
            hookCd.put(key, now);
            Map<String, String> f = new LinkedHashMap<>();
            f.put("Joueur", p.getName());
            f.put("Check", check);
            f.put("VL", String.format("%.1f", v));
            f.put("Détail", detail);
            f.put("Ping", p.getPing() + " ms");
            Discord.send(plugin, Discord.url(plugin, "webhook-anticheat"), "🛡 Anti-cheat : " + check, 0xFF9500, f);
        }

        if (cfg.getBoolean("kick", false) && v >= cfg.getDouble("kick-vl", 30)) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (p.isOnline()) p.kick(Component.text("Anti-cheat : comportement suspect (" + check + ")", NamedTextColor.RED));
            });
        }
    }

    private void decay() {
        for (Map<String, Double> m : vl.values()) {
            m.replaceAll((k, v) -> v - 1.0);
            m.values().removeIf(v -> v <= 0);
        }
        vl.values().removeIf(Map::isEmpty);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        vl.remove(e.getPlayer().getUniqueId());
    }
}
