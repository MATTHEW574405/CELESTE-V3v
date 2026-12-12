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

    /** Prefixes de canaux -> nom du mod. Des prefixes en plus peuvent etre ajoutes dans config.yml (blocked-channels). */
    private static final Map<String, String> BLOCKED_CHANNELS = new LinkedHashMap<>();

    static {
        BLOCKED_CHANNELS.put("xaerominimap", "Xaero's Minimap");
        BLOCKED_CHANNELS.put("xaeroworldmap", "Xaero's World Map");
        BLOCKED_CHANNELS.put("xaero", "Xaero");
        BLOCKED_CHANNELS.put("journeymap", "JourneyMap");
        BLOCKED_CHANNELS.put("voxelmap", "VoxelMap");
        BLOCKED_CHANNELS.put("worldinfo", "JourneyMap / VoxelMap");
        BLOCKED_CHANNELS.put("mapwriter", "MapWriter");
        BLOCKED_CHANNELS.put("minimap", "Minimap");
        BLOCKED_CHANNELS.put("antiquemap", "Minimap");
        BLOCKED_CHANNELS.put("ftbchunks", "FTB Chunks (carte)");
        BLOCKED_CHANNELS.put("ftbchunk", "FTB Chunks (carte)");
    }

    private Map<String, String> all() {
        Map<String, String> m = new LinkedHashMap<>(BLOCKED_CHANNELS);
        for (String extra : plugin.getConfig().getStringList("blocked-channels")) {
            m.put(extra.toLowerCase(Locale.ROOT), "Mod interdit (" + extra + ")");
        }
        return m;
    }

    private final JavaPlugin plugin;
    private final Map<UUID, Boolean> done = new ConcurrentHashMap<>();

    ModBlocker(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    void enable() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    /** Certains mods enregistrent leurs canaux avant que l'ecoute soit active : on reverifie apres la connexion. */
    @EventHandler
    public void onJoin(org.bukkit.event.player.PlayerJoinEvent e) {
        Player p = e.getPlayer();
        for (long delay : new long[]{20L, 60L, 200L}) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!p.isOnline()) return;
                for (String ch : p.getListeningPluginChannels()) handle(p, ch);
            }, delay);
        }
    }

    @EventHandler
    public void onRegister(PlayerRegisterChannelEvent e) {
        handle(e.getPlayer(), e.getChannel());
    }

    private void handle(Player p, String channel) {
        if (p.hasPermission("celeste.modbypass") || p.isOp()) return;
        String ch = channel.toLowerCase(Locale.ROOT);
        for (Map.Entry<String, String> en : all().entrySet()) {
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
