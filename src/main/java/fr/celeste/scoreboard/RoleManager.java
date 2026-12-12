package fr.celeste.scoreboard;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Grades (roles.yml) : poids, couleur, permissions, hierarchie. */
final class RoleManager implements Listener {

    private static final String VANISH_MIN_ROLE = "modo";
    private static final String MANAGE_MIN_ROLE = "helper";
    private static final String MOD_MIN_ROLE = "modo";
    private static final String ADMIN_MIN_ROLE = "admin";
    private static final String DEFAULT_ROLE = "joueur";

    private static final String DEFAULT = """
            # Grades de Celeste SMP (poids plus eleve = plus haut dans la hierarchie)
            # Chaque grade herite des permissions des grades plus bas.
            # prefix : format MiniMessage (degrades, gras...) affiche dans le chat et le tab
            # icon   : petit symbole affiche sur le scoreboard
            roles:
              joueur:
                name: "Joueur"
                color: "#8FD3FF"
                icon: ""
                prefix: "<gradient:#8FD3FF:#E6F6FF:#8FD3FF><bold>JOUEUR"
                weight: 0
                permissions: []
              vip:
                name: "VIP"
                color: "#FFC01E"
                icon: "♛"
                prefix: "<gradient:#FFD60A:#FFF3B0:#FF9500><bold>♛ VIP"
                weight: 10
                permissions:
                  - "celeste.vip"
              vipplus:
                name: "VIP+"
                color: "#B388FF"
                icon: "❖"
                prefix: "<gradient:#B388FF:#E0D0FF:#5B8CFF><bold>❖ VIP+"
                weight: 20
                permissions:
                  - "celeste.vip"
              helper:
                name: "Helper"
                color: "#00E5D0"
                icon: "●"
                prefix: "<gradient:#00E5FF:#C0FFF0:#00FFB0><bold>● HELPER"
                weight: 50
                permissions: []
              modo:
                name: "Modérateur"
                color: "#2E9BFF"
                icon: "◆"
                prefix: "<gradient:#2E9BFF:#B3E0FF:#00D4FF><bold>◆ MODÉRATEUR"
                weight: 60
                permissions:
                  - "celeste.modbypass"
                  - "celeste.acbypass"
                  - "celeste.modprobe"
              admin:
                name: "Admin"
                color: "#FF5A36"
                icon: "✦"
                prefix: "<gradient:#FF3B30:#FFC0A0:#FF9500><bold>✦ ADMIN"
                weight: 90
                permissions: []
              owner:
                name: "Owner"
                color: "#FF4FA3"
                icon: "❀"
                prefix: "<gradient:#FF2D95:#FFB3D9:#FF9500><bold>❀ OWNER"
                weight: 100
                permissions: []
            """;

    record Role(String id, String name, TextColor color, String icon, String prefix, int weight, List<String> perms) {}

    private final JavaPlugin plugin;
    private final Data data;
    private final Map<String, Role> roles = new LinkedHashMap<>();
    private final Map<UUID, PermissionAttachment> attachments = new HashMap<>();

    RoleManager(JavaPlugin plugin, Data data) {
        this.plugin = plugin;
        this.data = data;
    }

    void enable() {
        load();
        Bukkit.getPluginManager().registerEvents(this, plugin);
        for (Player p : Bukkit.getOnlinePlayers()) apply(p);
    }

    void load() {
        File file = new File(plugin.getDataFolder(), "roles.yml");
        if (!file.exists()) {
            try {
                plugin.getDataFolder().mkdirs();
                Files.writeString(file.toPath(), DEFAULT, StandardCharsets.UTF_8);
            } catch (IOException ex) {
                plugin.getLogger().warning("Impossible de creer roles.yml : " + ex.getMessage());
            }
        }
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(file);
        roles.clear();
        ConfigurationSection rs = cfg.getConfigurationSection("roles");
        if (rs != null) {
            for (String id : rs.getKeys(false)) {
                ConfigurationSection r = rs.getConfigurationSection(id);
                if (r == null) continue;
                TextColor color = TextColor.fromHexString(r.getString("color", "#FFFFFF"));
                roles.put(id.toLowerCase(Locale.ROOT), new Role(id.toLowerCase(Locale.ROOT),
                        r.getString("name", id), color != null ? color : TextColor.color(0xFFFFFF),
                        r.getString("icon", ""), r.getString("prefix", ""), r.getInt("weight", 0), r.getStringList("permissions")));
            }
        }
        if (!roles.containsKey(DEFAULT_ROLE)) {
            roles.put(DEFAULT_ROLE, new Role(DEFAULT_ROLE, "Joueur", TextColor.color(0xB0B0B0), "", "", 0, List.of()));
        }
        for (Player p : Bukkit.getOnlinePlayers()) apply(p);
    }

    Collection<Role> all() {
        return roles.values();
    }

    Role role(String id) {
        return id == null ? null : roles.get(id.toLowerCase(Locale.ROOT));
    }

    Role top(UUID id) {
        Role r = role(data.cfg().getString("roles." + id));
        return r != null ? r : roles.get(DEFAULT_ROLE);
    }

    /** Poids du role le plus haut d'un joueur (pour la hierarchie de la moderation). */
    public int weightOf(UUID id) {
        return top(id).weight();
    }

    int minWeight(String roleId) {
        Role r = roles.get(roleId);
        return r == null ? Integer.MAX_VALUE : r.weight();
    }

    boolean setRole(UUID id, String roleId) {
        Role r = role(roleId);
        if (r == null) return false;
        data.cfg().set("roles." + id, r.id());
        data.save();
        Player p = Bukkit.getPlayer(id);
        if (p != null) apply(p);
        return true;
    }

    Component rankDisplay(UUID id) {
        Role r = top(id);
        if (r.prefix().isEmpty()) return Component.text(r.name(), r.color());
        return MiniMessage.miniMessage().deserialize(r.prefix());
    }

    Component display(Role r) {
        if (r.prefix().isEmpty()) return Component.text(r.name(), r.color());
        return MiniMessage.miniMessage().deserialize(r.prefix());
    }

    /** Les pseudos restent toujours blancs. */
    TextColor nameColor(UUID id) {
        return TextColor.color(0xFFFFFF);
    }

    /** Version courte pour le scoreboard : icone + nom du grade, dans la couleur du grade. */
    Component rankShort(UUID id) {
        Role r = top(id);
        String icon = r.icon().isEmpty() ? "" : r.icon() + " ";
        return Component.text(icon + r.name(), r.color()).decorate(net.kyori.adventure.text.format.TextDecoration.BOLD);
    }

    void apply(Player p) {
        PermissionAttachment old = attachments.remove(p.getUniqueId());
        if (old != null) p.removeAttachment(old);
        PermissionAttachment att = p.addAttachment(plugin);
        int w = weightOf(p.getUniqueId());
        for (Role r : roles.values()) {
            if (r.weight() <= w) {
                for (String perm : r.perms()) att.setPermission(perm, true);
            }
        }
        if (w >= minWeight(VANISH_MIN_ROLE)) att.setPermission("celeste.vanish", true);
        if (w >= minWeight(MANAGE_MIN_ROLE)) att.setPermission("celeste.helper", true);
        if (w >= minWeight(MOD_MIN_ROLE)) att.setPermission("celeste.mod", true);
        if (w >= minWeight(ADMIN_MIN_ROLE)) att.setPermission("celeste.admin", true);
        attachments.put(p.getUniqueId(), att);
    }

    List<String> ids() {
        return new ArrayList<>(roles.keySet());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent e) {
        apply(e.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        PermissionAttachment a = attachments.remove(e.getPlayer().getUniqueId());
        if (a != null) e.getPlayer().removeAttachment(a);
    }
}
