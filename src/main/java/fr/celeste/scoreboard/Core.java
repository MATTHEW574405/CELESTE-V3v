package fr.celeste.scoreboard;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Statistic;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;

/** Commandes et fonctions de base : spawn, homes, tpa, warps, rtp, chat, messages, grades... */
final class Core implements Listener, CommandExecutor, TabCompleter {

    private static final TextColor SKY = TextColor.color(0x87CEEB);
    private static final Pattern NAME = Pattern.compile("[a-z0-9_-]{1,16}");
    private static final List<String> COMMANDS = List.of(
            "spawn", "setspawn", "home", "sethome", "delhome", "homes", "back", "tpa", "tpaccept", "tpdeny",
            "warp", "warps", "setwarp", "delwarp", "rtp", "msg", "r", "heal", "feed", "gm", "speed", "vanish",
            "broadcast", "ping", "playtime", "rules", "discord", "workbench", "enderchest", "hat",
            "mettre", "role", "rolesreload", "modreload");

    private final JavaPlugin plugin;
    private final RoleManager roles;
    private final Data data;
    private final Stats stats;

    private final Map<UUID, Location> back = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> tpa = new ConcurrentHashMap<>();
    private final Map<UUID, Long> tpaTime = new ConcurrentHashMap<>();
    private final Map<UUID, Long> rtpCd = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> reply = new ConcurrentHashMap<>();
    private final Set<UUID> vanished = new HashSet<>();
    Teams teams;

    Core(JavaPlugin plugin, RoleManager roles, Data data, Stats stats) {
        this.plugin = plugin;
        this.roles = roles;
        this.data = data;
        this.stats = stats;
    }

    void enable() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        for (String n : COMMANDS) {
            if (plugin.getCommand(n) != null) {
                plugin.getCommand(n).setExecutor(this);
                plugin.getCommand(n).setTabCompleter(this);
            }
        }
    }

    // ============================================================ OUTILS

    private Component msg(String s) {
        return Ui.info(s);
    }

    private Component err(String s) {
        return Ui.err(s);
    }

    private boolean staff(CommandSender s, String perm) {
        if (!(s instanceof Player p) || p.isOp() || p.hasPermission(perm)) return true;
        s.sendMessage(err("Tu n'as pas la permission."));
        return false;
    }

    private Player online(CommandSender s, String name) {
        Player t = Bukkit.getPlayerExact(name);
        if (t == null || (s instanceof Player p && !p.canSee(t))) {
            s.sendMessage(err("Joueur hors ligne ou introuvable."));
            return null;
        }
        return t;
    }

    void teleport(Player p, Location to, String what) {
        if (to == null || to.getWorld() == null) {
            p.sendMessage(err(what + " introuvable."));
            return;
        }
        boolean free = p.hasPermission("celeste.helper") || p.isOp();
        int delay = free ? 0 : plugin.getConfig().getInt("teleport-delay", 3);
        if (delay <= 0) {
            p.teleport(to);
            return;
        }
        Location start = p.getLocation();
        p.sendMessage(msg("Téléportation dans " + delay + "s, ne bouge pas."));
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) return;
            if (!p.getWorld().equals(start.getWorld()) || p.getLocation().distanceSquared(start) > 1.5) {
                p.sendMessage(err("Téléportation annulée."));
                return;
            }
            p.teleport(to);
        }, delay * 20L);
    }

    private String key(String s) {
        return s.toLowerCase(Locale.ROOT);
    }

    private boolean validName(Player p, String n) {
        if (NAME.matcher(n).matches()) return true;
        p.sendMessage(err("Nom invalide (1 à 16 caractères : a-z, 0-9, _ ou -)."));
        return false;
    }

    // ============================================================ COMMANDES

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        String cmd = c.getName();
        switch (cmd) {
            case "rolesreload" -> {
                if (staff(s, "celeste.admin")) {
                    roles.load();
                    s.sendMessage(msg("roles.yml rechargé."));
                }
                return true;
            }
            case "modreload" -> {
                if (staff(s, "celeste.admin")) {
                    plugin.reloadConfig();
                    roles.load();
                    s.sendMessage(msg("Configuration rechargée (alerts.yml est relu automatiquement)."));
                }
                return true;
            }
            case "mettre" -> {
                mettre(s, a);
                return true;
            }
            case "role" -> {
                role(s, a);
                return true;
            }
            case "broadcast" -> {
                if (staff(s, "celeste.mod")) {
                    if (a.length == 0) s.sendMessage(err("Usage : /broadcast <message>"));
                    else Bukkit.broadcast(Ui.gradient("✦ Annonce", 0xFFD60A, 0xFF9500, true).append(Component.text(" » " + String.join(" ", a), NamedTextColor.WHITE)));
                }
                return true;
            }
            default -> { }
        }
        if (!(s instanceof Player p)) {
            s.sendMessage(err("Commande réservée aux joueurs."));
            return true;
        }
        switch (cmd) {
            case "spawn" -> {
                Location l = data.cfg().getLocation("spawn");
                teleport(p, l != null ? l : p.getWorld().getSpawnLocation(), "Spawn");
            }
            case "setspawn" -> {
                if (staff(p, "celeste.admin")) {
                    data.cfg().set("spawn", p.getLocation());
                    data.save();
                    p.sendMessage(msg("Spawn défini."));
                }
            }
            case "home" -> {
                String n = a.length > 0 ? key(a[0]) : "home";
                if (validName(p, n)) teleport(p, data.cfg().getLocation("homes." + p.getUniqueId() + "." + n), "Home " + n);
            }
            case "sethome" -> sethome(p, a);
            case "delhome" -> {
                String n = a.length > 0 ? key(a[0]) : "home";
                if (!validName(p, n)) break;
                String path = "homes." + p.getUniqueId() + "." + n;
                if (data.cfg().get(path) == null) {
                    p.sendMessage(err("Ce home n'existe pas."));
                } else {
                    data.cfg().set(path, null);
                    p.sendMessage(msg("Home " + n + " supprimé."));
                }
            }
            case "homes" -> p.sendMessage(msg("Tes homes : " + keys("homes." + p.getUniqueId())));
            case "back" -> teleport(p, back.get(p.getUniqueId()), "Position précédente");
            case "tpa" -> tpaRequest(p, a);
            case "tpaccept" -> tpaAnswer(p, true);
            case "tpdeny" -> tpaAnswer(p, false);
            case "warp" -> {
                if (a.length == 0) {
                    p.sendMessage(msg("Warps : " + keys("warps")));
                } else if (validName(p, key(a[0]))) {
                    teleport(p, data.cfg().getLocation("warps." + key(a[0])), "Warp " + a[0]);
                }
            }
            case "warps" -> p.sendMessage(msg("Warps : " + keys("warps")));
            case "setwarp" -> {
                if (staff(p, "celeste.admin")) {
                    if (a.length == 0) p.sendMessage(err("Usage : /setwarp <nom>"));
                    else if (validName(p, key(a[0]))) {
                        data.cfg().set("warps." + key(a[0]), p.getLocation());
                        data.save();
                        p.sendMessage(msg("Warp " + key(a[0]) + " créé."));
                    }
                }
            }
            case "delwarp" -> {
                if (staff(p, "celeste.admin")) {
                    if (a.length == 0) p.sendMessage(err("Usage : /delwarp <nom>"));
                    else {
                        data.cfg().set("warps." + key(a[0]), null);
                        data.save();
                        p.sendMessage(msg("Warp supprimé."));
                    }
                }
            }
            case "rtp" -> rtp(p);
            case "msg" -> {
                if (a.length < 2) {
                    p.sendMessage(err("Usage : /msg <joueur> <message>"));
                } else {
                    Player t = online(p, a[0]);
                    if (t != null) pm(p, t, String.join(" ", Arrays.copyOfRange(a, 1, a.length)));
                }
            }
            case "r" -> {
                UUID id = reply.get(p.getUniqueId());
                Player t = id == null ? null : Bukkit.getPlayer(id);
                if (t == null || !p.canSee(t)) p.sendMessage(err("Personne à qui répondre."));
                else if (a.length == 0) p.sendMessage(err("Usage : /r <message>"));
                else pm(p, t, String.join(" ", a));
            }
            case "heal" -> {
                if (!staff(p, "celeste.mod")) break;
                Player t = a.length > 0 ? online(p, a[0]) : p;
                if (t != null) {
                    t.setHealth(t.getMaxHealth());
                    t.setFoodLevel(20);
                    t.setSaturation(20f);
                    p.sendMessage(msg(t.getName() + " soigné."));
                }
            }
            case "feed" -> {
                if (!staff(p, "celeste.mod")) break;
                Player t = a.length > 0 ? online(p, a[0]) : p;
                if (t != null) {
                    t.setFoodLevel(20);
                    t.setSaturation(20f);
                    p.sendMessage(msg(t.getName() + " nourri."));
                }
            }
            case "gm" -> gm(p, a);
            case "speed" -> {
                if (!staff(p, "celeste.mod")) break;
                try {
                    int n = Integer.parseInt(a[0]);
                    if (n < 1 || n > 10) throw new NumberFormatException();
                    if (p.isFlying()) p.setFlySpeed(n / 10f);
                    else p.setWalkSpeed(Math.min(1f, n / 10f * 0.5f + 0.1f));
                    p.sendMessage(msg("Vitesse " + n + "."));
                } catch (RuntimeException ex) {
                    p.sendMessage(err("Usage : /speed <1-10>"));
                }
            }
            case "vanish" -> vanish(p);
            case "ping" -> p.sendMessage(msg("Ping : " + p.getPing() + " ms"));
            case "playtime" -> {
                long secs = p.getStatistic(Statistic.PLAY_ONE_MINUTE) / 20L;
                p.sendMessage(msg("Temps de jeu : " + (secs / 3600) + "h " + ((secs % 3600) / 60) + "m"));
            }
            case "rules" -> {
                p.sendMessage(Ui.header("Règles"));
                int i = 1;
                for (String r : plugin.getConfig().getStringList("rules")) {
                    p.sendMessage(Component.text("  " + i++ + ". ", Ui.SKY).append(Component.text(r, NamedTextColor.WHITE)));
                }
            }
            case "discord" -> p.sendMessage(msg("Discord : discord.gg/P7R2bSMwzW"));
            case "workbench" -> {
                if (p.hasPermission("celeste.vip") || p.isOp()) p.openWorkbench(null, true);
                else p.sendMessage(err("Réservé aux VIP."));
            }
            case "enderchest" -> {
                if (p.hasPermission("celeste.vip") || p.isOp()) p.openInventory(p.getEnderChest());
                else p.sendMessage(err("Réservé aux VIP."));
            }
            case "hat" -> {
                ItemStack hand = p.getInventory().getItemInMainHand();
                if (hand.getType().isAir()) {
                    p.sendMessage(err("Tiens un objet en main."));
                } else {
                    ItemStack oldHelmet = p.getInventory().getHelmet();
                    p.getInventory().setHelmet(hand.clone());
                    p.getInventory().setItemInMainHand(oldHelmet);
                    p.sendMessage(msg("Voilà un joli chapeau."));
                }
            }
            default -> { }
        }
        return true;
    }

    private String keys(String path) {
        ConfigurationSection cs = data.cfg().getConfigurationSection(path);
        if (cs == null || cs.getKeys(false).isEmpty()) return "(aucun)";
        return String.join(", ", cs.getKeys(false));
    }

    private void sethome(Player p, String[] a) {
        String n = a.length > 0 ? key(a[0]) : "home";
        if (!validName(p, n)) return;
        String base = "homes." + p.getUniqueId();
        ConfigurationSection hs = data.cfg().getConfigurationSection(base);
        int count = hs == null ? 0 : hs.getKeys(false).size();
        boolean exists = hs != null && hs.contains(n);
        int max = plugin.getConfig().getInt("max-homes", 3) + (p.hasPermission("celeste.vip") ? 2 : 0);
        if (!exists && count >= max && !p.hasPermission("celeste.helper") && !p.isOp()) {
            p.sendMessage(err("Limite de " + max + " homes atteinte."));
            return;
        }
        data.cfg().set(base + "." + n, p.getLocation());
        data.save();
        p.sendMessage(msg("Home " + n + " défini."));
    }

    private void tpaRequest(Player p, String[] a) {
        if (a.length == 0) {
            p.sendMessage(err("Usage : /tpa <joueur>"));
            return;
        }
        Player t = online(p, a[0]);
        if (t == null) return;
        if (t.equals(p)) {
            p.sendMessage(err("Tu ne peux pas te téléporter à toi-même."));
            return;
        }
        tpa.put(t.getUniqueId(), p.getUniqueId());
        tpaTime.put(t.getUniqueId(), System.currentTimeMillis());
        p.sendMessage(msg("Demande envoyée à " + t.getName() + "."));
        t.sendMessage(msg(p.getName() + " veut se téléporter à toi. /tpaccept ou /tpdeny (60s)"));
    }

    private void tpaAnswer(Player p, boolean accept) {
        UUID from = tpa.remove(p.getUniqueId());
        Long time = tpaTime.remove(p.getUniqueId());
        Player req = from == null ? null : Bukkit.getPlayer(from);
        if (req == null || time == null || System.currentTimeMillis() - time > 60_000) {
            p.sendMessage(err("Aucune demande en attente."));
            return;
        }
        if (!accept) {
            p.sendMessage(msg("Demande refusée."));
            req.sendMessage(err(p.getName() + " a refusé ta demande."));
            return;
        }
        p.sendMessage(msg("Demande acceptée."));
        teleport(req, p.getLocation(), p.getName());
    }

    private void rtp(Player p) {
        World w = p.getWorld();
        boolean free = p.hasPermission("celeste.helper") || p.isOp();
        if (w.getEnvironment() != World.Environment.NORMAL) {
            p.sendMessage(err("Le /rtp marche seulement dans l'Overworld."));
            return;
        }
        Long cd = rtpCd.get(p.getUniqueId());
        if (!free && cd != null && System.currentTimeMillis() - cd < 60_000) {
            p.sendMessage(err("Attends un peu avant de refaire /rtp."));
            return;
        }
        int r = plugin.getConfig().getInt("rtp-radius", 3000);
        Location c = w.getSpawnLocation();
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        for (int i = 0; i < 15; i++) {
            int x = c.getBlockX() + rnd.nextInt(-r, r + 1);
            int z = c.getBlockZ() + rnd.nextInt(-r, r + 1);
            int y = w.getHighestBlockYAt(x, z);
            Material m = w.getBlockAt(x, y, z).getType();
            if (!m.isSolid() || m == Material.MAGMA_BLOCK || m == Material.CACTUS) continue;
            Location l = new Location(w, x + 0.5, y + 1, z + 0.5);
            if (!w.getWorldBorder().isInside(l)) continue;
            rtpCd.put(p.getUniqueId(), System.currentTimeMillis());
            teleport(p, l, "Destination");
            return;
        }
        p.sendMessage(err("Aucun endroit sûr trouvé, réessaie."));
    }

    private void pm(Player from, Player to, String text) {
        from.sendMessage(Component.text("[Moi → " + to.getName() + "] ", NamedTextColor.GRAY)
                .append(Component.text(text, NamedTextColor.WHITE)));
        to.sendMessage(Component.text("[" + from.getName() + " → Moi] ", NamedTextColor.GRAY)
                .append(Component.text(text, NamedTextColor.WHITE)));
        reply.put(from.getUniqueId(), to.getUniqueId());
        reply.put(to.getUniqueId(), from.getUniqueId());
    }

    private void gm(Player p, String[] a) {
        if (!staff(p, "celeste.mod")) return;
        if (a.length == 0) {
            p.sendMessage(err("Usage : /gm <0|1|2|3> [joueur]"));
            return;
        }
        GameMode mode = switch (key(a[0])) {
            case "0", "s", "survival" -> GameMode.SURVIVAL;
            case "1", "c", "creative" -> GameMode.CREATIVE;
            case "2", "a", "adventure" -> GameMode.ADVENTURE;
            case "3", "sp", "spectator" -> GameMode.SPECTATOR;
            default -> null;
        };
        if (mode == null) {
            p.sendMessage(err("Mode invalide (0, 1, 2 ou 3)."));
            return;
        }
        Player t = a.length > 1 ? online(p, a[1]) : p;
        if (t == null) return;
        t.setGameMode(mode);
        p.sendMessage(msg(t.getName() + " : " + mode.name().toLowerCase(Locale.ROOT)));
    }

    private void vanish(Player p) {
        if (!staff(p, "celeste.vanish")) return;
        boolean on = vanished.add(p.getUniqueId());
        if (!on) vanished.remove(p.getUniqueId());
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (o.equals(p) || o.hasPermission("celeste.vanish")) continue;
            if (on) o.hidePlayer(plugin, p);
            else o.showPlayer(plugin, p);
        }
        p.sendMessage(msg(on ? "Tu es invisible." : "Tu es de nouveau visible."));
    }

    private void mettre(CommandSender s, String[] a) {
        if (!staff(s, "celeste.admin")) return;
        if (a.length < 2) {
            s.sendMessage(err("Usage : /mettre <joueur> <" + String.join("|", roles.ids()) + ">"));
            return;
        }
        RoleManager.Role role = roles.role(a[1]);
        if (role == null) {
            s.sendMessage(err("Grade inconnu. Grades : " + String.join(", ", roles.ids())));
            return;
        }
        UUID id;
        String name;
        Player on = Bukkit.getPlayerExact(a[0]);
        if (on != null) {
            id = on.getUniqueId();
            name = on.getName();
        } else {
            id = stats.find(a[0]);
            if (id == null) {
                OfflinePlayer o = Bukkit.getOfflinePlayerIfCached(a[0]);
                if (o != null) id = o.getUniqueId();
            }
            name = a[0];
        }
        if (id == null) {
            s.sendMessage(err("Joueur introuvable (il doit s'être déjà connecté)."));
            return;
        }
        if (s instanceof Player sp && !sp.isOp()) {
            int mine = roles.weightOf(sp.getUniqueId());
            if (role.weight() >= mine || roles.weightOf(id) >= mine) {
                s.sendMessage(err("Tu ne peux pas gérer un grade égal ou supérieur au tien."));
                return;
            }
        }
        roles.setRole(id, role.id());
        s.sendMessage(msg(name + " est maintenant " + role.name() + "."));
        if (on != null) on.sendMessage(msg("Ton grade est maintenant " + role.name() + "."));
    }

    private void role(CommandSender s, String[] a) {
        UUID id = a.length > 0 ? (Bukkit.getPlayerExact(a[0]) != null ? Bukkit.getPlayerExact(a[0]).getUniqueId() : stats.find(a[0]))
                : (s instanceof Player p ? p.getUniqueId() : null);
        if (id == null) {
            s.sendMessage(err("Joueur introuvable."));
            return;
        }
        s.sendMessage(msg(stats.nameOf(id) + " : " + roles.top(id).name()));
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String label, String[] a) {
        List<String> out = new ArrayList<>();
        String cur = a.length == 0 ? "" : key(a[a.length - 1]);
        String n = c.getName();
        if (a.length == 1 && List.of("msg", "tpa", "heal", "feed", "mettre", "role").contains(n)) {
            for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
        } else if (a.length == 1 && n.equals("warp")) {
            ConfigurationSection cs = data.cfg().getConfigurationSection("warps");
            if (cs != null) out.addAll(cs.getKeys(false));
        } else if (a.length == 1 && (n.equals("home") || n.equals("delhome")) && s instanceof Player p) {
            ConfigurationSection cs = data.cfg().getConfigurationSection("homes." + p.getUniqueId());
            if (cs != null) out.addAll(cs.getKeys(false));
        } else if (a.length == 2 && n.equals("mettre")) {
            out.addAll(roles.ids());
        } else if (a.length == 1 && n.equals("gm")) {
            out.addAll(List.of("0", "1", "2", "3"));
        }
        out.removeIf(x -> !key(x).startsWith(cur));
        return out;
    }

    // ============================================================ EVENEMENTS

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        stats.name(p.getUniqueId(), p.getName());
        for (UUID id : vanished) {
            Player v = Bukkit.getPlayer(id);
            if (v != null && !p.hasPermission("celeste.vanish")) p.hidePlayer(plugin, v);
        }
        e.joinMessage(Component.text("+ ", Ui.OK).decorate(net.kyori.adventure.text.format.TextDecoration.BOLD)
                .append(roles.rankDisplay(p.getUniqueId()))
                .append(Component.text(" " + p.getName(), roles.nameColor(p.getUniqueId()))
                        .decoration(net.kyori.adventure.text.format.TextDecoration.BOLD, false))
                .append(Component.text(" a rejoint", NamedTextColor.DARK_GRAY)
                        .decoration(net.kyori.adventure.text.format.TextDecoration.BOLD, false)));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        if (vanished.remove(p.getUniqueId())) {
            e.quitMessage(null);
            return;
        }
        e.quitMessage(Component.text("- ", Ui.BAD).decorate(net.kyori.adventure.text.format.TextDecoration.BOLD)
                .append(Component.text(p.getName(), NamedTextColor.GRAY).decoration(net.kyori.adventure.text.format.TextDecoration.BOLD, false))
                .append(Component.text(" est parti", NamedTextColor.DARK_GRAY).decoration(net.kyori.adventure.text.format.TextDecoration.BOLD, false)));
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onChat(AsyncChatEvent e) {
        e.renderer((source, name, message, viewer) -> {
            UUID id = source.getUniqueId();
            boolean hasTeam = teams != null && teams.teamOf(id) != null;
            return Component.text()
                    .append(hasTeam ? teams.tag(id) : Component.empty())
                    .append(hasTeam ? Component.space() : Component.empty())
                    .append(roles.rankDisplay(id))
                    .append(Component.text(" | ", NamedTextColor.DARK_GRAY))
                    .append(Component.text(source.getName(), roles.nameColor(id)))
                    .append(Component.text(" \u00BB ", NamedTextColor.GRAY))
                    .append(message.color(NamedTextColor.WHITE))
                    .build();
        });
    }

    @EventHandler
    public void onTeleport(PlayerTeleportEvent e) {
        PlayerTeleportEvent.TeleportCause c = e.getCause();
        if (c == PlayerTeleportEvent.TeleportCause.COMMAND || c == PlayerTeleportEvent.TeleportCause.PLUGIN) {
            back.put(e.getPlayer().getUniqueId(), e.getFrom());
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        back.put(e.getEntity().getUniqueId(), e.getEntity().getLocation());
    }
}
