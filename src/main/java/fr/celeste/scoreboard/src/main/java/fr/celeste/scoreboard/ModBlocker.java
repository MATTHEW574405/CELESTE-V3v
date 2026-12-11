package fr.celeste.scoreboard;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerRegisterChannelEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Interdit certains mods en detectant les canaux de plugin qu'ils enregistrent. */
final class ModBlocker implements Listener {

    private static final Map<String, String> BLOCKED_CHANNELS = Map.of(
            "xaerominimap", "Xaero's Minimap",
            "journeymap", "JourneyMap",
            "worldinfo:world_id", "JourneyMap / VoxelMap"
    );

    private final JavaPlugin plugin;
    private final Map<UUID, Boolean> done = new ConcurrentHashMap<>();

    ModBlocker(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    void enable() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    @EventHandler
    public void onRegister(PlayerRegisterChannelEvent e) {
        Player p = e.getPlayer();
        if (p.hasPermission("celeste.modbypass") || p.isOp()) return;
        String ch = e.getChannel().toLowerCase(Locale.ROOT);
        for (Map.Entry<String, String> en : BLOCKED_CHANNELS.entrySet()) {
            if (!ch.startsWith(en.getKey())) continue;
            if (done.putIfAbsent(p.getUniqueId(), true) != null) return;
            String mod = en.getValue();
            File f = new File(plugin.getDataFolder(), "alerts.yml");
            boolean kick = YamlConfiguration.loadConfiguration(f).getBoolean("kick-players", true);

            Map<String, String> fields = new LinkedHashMap<>();
            fields.put("Joueur", p.getName());
            fields.put("Mod", mod);
            fields.put("Canal", ch);
            fields.put("Action", kick ? "Expulsé" : "Alerte seulement");
            Discord.send(plugin, Discord.url(plugin, "webhook-sanctions"), "🚫 Mod interdit", 0xFF3B30, fields);
            plugin.getLogger().info("[ModBlocker] " + p.getName() + " utilise " + mod + " (" + ch + ")");

            if (kick) {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (p.isOnline()) {
                        p.kick(Component.text("Tu ne peux pas te connecter au serveur avec le mod " + mod,
                                NamedTextColor.RED));
                    }
                });
            }
            return;
        }
    }

    @EventHandler
    public void onQuit(org.bukkit.event.player.PlayerQuitEvent e) {
        done.remove(e.getPlayer().getUniqueId());
    }
}
