package fr.celeste.scoreboard;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Chat (grade | pseudo » message), chat de team, messages de connexion, vanish. */
final class Core implements Listener {

    private final JavaPlugin plugin;
    private final RoleManager roles;
    private final Stats stats;
    private final Set<UUID> vanished = new HashSet<>();
    Teams teams;

    Core(JavaPlugin plugin, RoleManager roles, Data data, Stats stats) {
        this.plugin = plugin;
        this.roles = roles;
        this.stats = stats;
    }

    void enable() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    boolean isVanished(Player p) {
        return vanished.contains(p.getUniqueId());
    }

    /** Active ou desactive l'invisibilite. Renvoie true si le joueur est maintenant invisible. */
    boolean toggleVanish(Player p) {
        boolean on = vanished.add(p.getUniqueId());
        if (!on) vanished.remove(p.getUniqueId());
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (o.equals(p) || o.hasPermission("celeste.vanish")) continue;
            if (on) o.hidePlayer(plugin, p);
            else o.showPlayer(plugin, p);
        }
        return on;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        stats.name(p.getUniqueId(), p.getName());
        for (UUID id : vanished) {
            Player v = Bukkit.getPlayer(id);
            if (v != null && !p.hasPermission("celeste.vanish")) p.hidePlayer(plugin, v);
        }
        e.joinMessage(Component.text(p.getName() + " a rejoint la partie", NamedTextColor.YELLOW));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        if (vanished.remove(p.getUniqueId())) {
            e.quitMessage(null);
            return;
        }
        e.quitMessage(Component.text(p.getName() + " a quitté la partie", NamedTextColor.YELLOW));
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onChat(AsyncChatEvent e) {
        UUID pid = e.getPlayer().getUniqueId();
        String myTeam = teams == null ? null : teams.teamOf(pid);

        if (myTeam != null && teams.inChat(pid)) {
            e.viewers().removeIf(a -> a instanceof Player v && !myTeam.equals(teams.teamOf(v.getUniqueId())));
            e.renderer((source, name, message, viewer) -> Component.text()
                    .append(Component.text("(Team) ", NamedTextColor.GOLD))
                    .append(Component.text(source.getName(), NamedTextColor.WHITE))
                    .append(Component.text(" » ", NamedTextColor.GRAY))
                    .append(message.color(NamedTextColor.WHITE))
                    .build());
            return;
        }

        e.renderer((source, name, message, viewer) -> {
            UUID id = source.getUniqueId();
            boolean hasTeam = teams != null && teams.teamOf(id) != null;
            return Component.text()
                    .append(hasTeam ? teams.tag(id) : Component.empty())
                    .append(hasTeam ? Component.space() : Component.empty())
                    .append(roles.rankDisplay(id))
                    .append(Component.text(" | ", NamedTextColor.DARK_GRAY))
                    .append(Component.text(source.getName(), roles.nameColor(id)))
                    .append(Component.text(" » ", NamedTextColor.GRAY))
                    .append(message.color(NamedTextColor.WHITE))
                    .build();
        });
    }
}
