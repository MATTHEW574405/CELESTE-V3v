package fr.celeste.scoreboard;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Applique les sanctions : connexion (ban), chat (mute), freeze. */
final class ModListeners implements Listener {

    private static final List<String> MUTE_BLOCKED =
            List.of("msg", "tell", "w", "r", "reply", "whisper", "t", "m", "me", "say", "teammsg", "tm");
    private static final List<String> FREEZE_ALLOWED =
            List.of("msg", "tell", "w", "r", "reply", "whisper", "t", "m");

    private final JavaPlugin plugin;
    private final Store store;

    ModListeners(JavaPlugin plugin, Store store) {
        this.plugin = plugin;
        this.store = store;
    }

    void enable() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            for (UUID id : store.frozenSet()) {
                Player p = Bukkit.getPlayer(id);
                if (p != null) {
                    p.sendActionBar(Component.text("❄ Tu es gelé — ne te déconnecte pas", NamedTextColor.AQUA));
                }
            }
        }, 20L, 20L);
    }

    private boolean frozen(Player p) {
        return store.isFrozen(p.getUniqueId());
    }

    // ============================================================ CONNEXION

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPreLogin(AsyncPlayerPreLoginEvent e) {
        String ip = e.getAddress().getHostAddress();
        store.recordPlayer(e.getUniqueId(), e.getName(), ip);
        Store.Rec ban = store.activeBan(e.getUniqueId(), ip);
        if (ban != null) {
            e.disallow(AsyncPlayerPreLoginEvent.Result.KICK_BANNED, ModCommands.banScreen(ban));
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        if (frozen(e.getPlayer())) {
            e.getPlayer().sendMessage(Component.text(
                    "✦ Tu es toujours gelé. Attends le staff (discord.gg/P7R2bSMwzW).", NamedTextColor.AQUA));
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        if (!frozen(p)) return;
        Component msg = Component.text("✦ " + p.getName() + " s'est déconnecté pendant un freeze !",
                NamedTextColor.RED);
        for (Player s : Bukkit.getOnlinePlayers()) {
            if (s.isOp() || s.hasPermission("celeste.helper")) s.sendMessage(msg);
        }
        Map<String, String> f = new LinkedHashMap<>();
        f.put("Joueur", p.getName());
        f.put("Info", "Déconnexion pendant un freeze");
        Discord.send(plugin, Discord.url(plugin, "webhook-sanctions"), "🚨 Déco en freeze", 0xFF3B30, f);
    }

    // ================================================================= MUTE

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncChatEvent e) {
        Store.Rec m = store.activeMute(e.getPlayer().getUniqueId());
        if (m == null) return;
        e.setCancelled(true);
        e.getPlayer().sendMessage(ModCommands.muteNotice(m));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Player p = e.getPlayer();
        String cmd = e.getMessage().substring(1).split(" ")[0].toLowerCase(Locale.ROOT);
        if (cmd.contains(":")) cmd = cmd.substring(cmd.indexOf(':') + 1);

        Store.Rec m = store.activeMute(p.getUniqueId());
        if (m != null && MUTE_BLOCKED.contains(cmd)) {
            e.setCancelled(true);
            p.sendMessage(ModCommands.muteNotice(m));
            return;
        }
        if (frozen(p) && !FREEZE_ALLOWED.contains(cmd)) {
            e.setCancelled(true);
            p.sendMessage(Component.text("✦ Tu ne peux pas utiliser de commandes pendant un freeze.",
                    NamedTextColor.RED));
        }
    }

    // ============================================================== FREEZE

    @EventHandler
    public void onMove(PlayerMoveEvent e) {
        Player p = e.getPlayer();
        if (!frozen(p)) return;
        Location from = e.getFrom();
        Location to = e.getTo();
        if (from.getX() != to.getX() || from.getY() != to.getY() || from.getZ() != to.getZ()) {
            Location back = from.clone();
            back.setYaw(to.getYaw());
            back.setPitch(to.getPitch());
            e.setTo(back);
        }
    }

    @EventHandler
    public void onBreak(BlockBreakEvent e) {
        if (frozen(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler
    public void onPlace(BlockPlaceEvent e) {
        if (frozen(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        if (frozen(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent e) {
        if (frozen(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler
    public void onPickup(EntityPickupItemEvent e) {
        if (e.getEntity() instanceof Player p && frozen(p)) e.setCancelled(true);
    }

    @EventHandler
    public void onHitDealt(EntityDamageByEntityEvent e) {
        if (e.getDamager() instanceof Player p && frozen(p)) e.setCancelled(true);
    }

    @EventHandler
    public void onHitTaken(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && frozen(p)) e.setCancelled(true);
    }

    @EventHandler
    public void onTeleport(PlayerTeleportEvent e) {
        if (!frozen(e.getPlayer())) return;
        PlayerTeleportEvent.TeleportCause c = e.getCause();
        if (c == PlayerTeleportEvent.TeleportCause.ENDER_PEARL
                || c == PlayerTeleportEvent.TeleportCause.CHORUS_FRUIT) {
            e.setCancelled(true);
        }
    }
}
