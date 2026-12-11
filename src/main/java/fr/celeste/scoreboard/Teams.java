package fr.celeste.scoreboard;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Systeme de teams : creation, invitations, roles, chat, home, friendly fire.
 * Le tag de la team est visible dans le chat, le tab, au-dessus de la tete et sur le scoreboard.
 */
final class Teams implements Listener, CommandExecutor, TabCompleter {

    private static final TextColor SKY = TextColor.color(0x87CEEB);
    private static final Pattern TAG = Pattern.compile("[A-Za-z0-9]{2,5}");
    private static final List<String> SUB = List.of("create", "invite", "accept", "deny", "leave", "kick", "promote",
            "demote", "owner", "disband", "info", "list", "ffire", "sethome", "home", "color", "chat");

    private record Invite(String tag, long time) {}

    private final JavaPlugin plugin;
    private final Data data;
    private final Stats stats;
    private final Core core;
    private final Map<UUID, String> index = new ConcurrentHashMap<>();
    private final Map<UUID, Invite> invites = new ConcurrentHashMap<>();

    Teams(JavaPlugin plugin, Data data, Stats stats, Core core) {
        this.plugin = plugin;
        this.data = data;
        this.stats = stats;
        this.core = core;
    }

    void enable() {
        rebuild();
        Bukkit.getPluginManager().registerEvents(this, plugin);
        for (String n : List.of("team", "tc")) {
            if (plugin.getCommand(n) != null) {
                plugin.getCommand(n).setExecutor(this);
                plugin.getCommand(n).setTabCompleter(this);
            }
        }
    }

    // ============================================================ DONNEES

    private void rebuild() {
        index.clear();
        ConfigurationSection ts = data.cfg().getConfigurationSection("teams");
        if (ts == null) return;
        for (String tag : ts.getKeys(false)) {
            ConfigurationSection ms = ts.getConfigurationSection(tag + ".members");
            if (ms == null) continue;
            for (String id : ms.getKeys(false)) {
                try {
                    index.put(UUID.fromString(id), tag);
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
    }

    private String base(String tag) {
        return "teams." + tag;
    }

    private boolean exists(String tag) {
        return data.cfg().getConfigurationSection(base(tag)) != null;
    }

    String teamOf(UUID id) {
        return index.get(id);
    }

    private String roleOf(String tag, UUID id) {
        return data.cfg().getString(base(tag) + ".members." + id, "");
    }

    private List<UUID> members(String tag) {
        List<UUID> out = new ArrayList<>();
        ConfigurationSection ms = data.cfg().getConfigurationSection(base(tag) + ".members");
        if (ms == null) return out;
        for (String k : ms.getKeys(false)) {
            try {
                out.add(UUID.fromString(k));
            } catch (IllegalArgumentException ignored) {
            }
        }
        return out;
    }

    private TextColor color(String tag) {
        TextColor c = NamedTextColor.NAMES.value(data.cfg().getString(base(tag) + ".color", "aqua"));
        return c != null ? c : NamedTextColor.AQUA;
    }

    private void setMember(String tag, UUID id, String role) {
        data.cfg().set(base(tag) + ".members." + id, role);
        if (role == null) index.remove(id);
        else index.put(id, tag);
        data.save();
    }

    /** Le tag colore, avec une infobulle (nom de la team et effectif). Vide si pas de team. */
    Component tag(UUID id) {
        String t = index.get(id);
        if (t == null) return Component.empty();
        String name = data.cfg().getString(base(t) + ".name", t);
        return Component.text("‹" + t + "›", color(t)).hoverEvent(HoverEvent.showText(
                Component.text(name + " · " + members(t).size() + " membres", color(t))));
    }

    /** Nom complet de la team, dans sa couleur (vide si pas de team). */
    Component fullName(UUID id) {
        String t = index.get(id);
        if (t == null) return Component.empty();
        return Component.text(data.cfg().getString(base(t) + ".name", t), color(t));
    }

    private int max() {
        return plugin.getConfig().getInt("team-max-members", 8);
    }

    private void tell(String tag, Component c) {
        for (UUID id : members(tag)) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) p.sendMessage(c);
        }
    }

    private Component msg(String s) {
        return Ui.info(s);
    }

    private Component err(String s) {
        return Ui.err(s);
    }

    private boolean canManage(String tag, UUID id) {
        String r = roleOf(tag, id);
        return r.equals("LEADER") || r.equals("OFFICER");
    }

    // ============================================================ COMMANDES

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        if (!(s instanceof Player p)) {
            s.sendMessage(err("Commande réservée aux joueurs."));
            return true;
        }
        if (c.getName().equals("tc")) {
            chat(p, a);
            return true;
        }
        if (a.length == 0) {
            p.sendMessage(Ui.header("Teams"));
            p.sendMessage(Ui.line("Créer", "/team create <TAG> [nom]"));
            p.sendMessage(Ui.line("Inviter", "/team invite <joueur>"));
            p.sendMessage(Ui.line("Gérer", "kick, promote, demote, owner, color, ffire, disband"));
            p.sendMessage(Ui.line("Infos", "/team info [tag|joueur], /team list"));
            p.sendMessage(Ui.line("Home", "/team sethome, /team home"));
            p.sendMessage(Ui.line("Chat", "/tc <message>"));
            return true;
        }
        String[] rest = Arrays.copyOfRange(a, 1, a.length);
        switch (a[0].toLowerCase(Locale.ROOT)) {
            case "create" -> create(p, rest);
            case "invite" -> invite(p, rest);
            case "accept" -> accept(p, rest);
            case "deny" -> {
                invites.remove(p.getUniqueId());
                p.sendMessage(msg("Invitation refusée."));
            }
            case "leave" -> leave(p);
            case "kick" -> kick(p, rest);
            case "promote", "demote" -> promote(p, a[0].equalsIgnoreCase("promote"), rest);
            case "owner" -> owner(p, rest);
            case "disband" -> disband(p);
            case "info" -> info(p, rest);
            case "list" -> list(p);
            case "ffire" -> ffire(p);
            case "sethome" -> sethome(p);
            case "home" -> {
                String t = index.get(p.getUniqueId());
                if (t == null) p.sendMessage(err("Tu n'as pas de team."));
                else core.teleport(p, data.cfg().getLocation(base(t) + ".home"), "Home de team");
            }
            case "color" -> color(p, rest);
            case "chat" -> chat(p, rest);
            default -> p.sendMessage(err("Sous-commande inconnue. Tape /team pour la liste."));
        }
        return true;
    }

    private void create(Player p, String[] a) {
        if (index.containsKey(p.getUniqueId())) {
            p.sendMessage(err("Tu es déjà dans une team."));
            return;
        }
        if (a.length == 0 || !TAG.matcher(a[0]).matches()) {
            p.sendMessage(err("Usage : /team create <TAG> [nom]  (TAG : 2 à 5 lettres ou chiffres)"));
            return;
        }
        String tag = a[0].toUpperCase(Locale.ROOT);
        if (exists(tag)) {
            p.sendMessage(err("Ce tag est déjà pris."));
            return;
        }
        String name = a.length > 1 ? String.join(" ", Arrays.copyOfRange(a, 1, a.length)) : tag;
        if (name.length() > 24) name = name.substring(0, 24);
        data.cfg().set(base(tag) + ".name", name);
        data.cfg().set(base(tag) + ".color", "aqua");
        data.cfg().set(base(tag) + ".ffire", false);
        setMember(tag, p.getUniqueId(), "LEADER");
        Bukkit.broadcast(Ui.gradient("✦ Nouvelle team", Ui.C1, Ui.C2, true).append(Component.text(" » ", NamedTextColor.DARK_GRAY)).append(tag(p.getUniqueId()))
                .append(Component.text(" " + name + " (chef : " + p.getName() + ")", NamedTextColor.WHITE)));
    }

    private void invite(Player p, String[] a) {
        String t = index.get(p.getUniqueId());
        if (t == null || !canManage(t, p.getUniqueId())) {
            p.sendMessage(err("Il faut être chef ou officier d'une team."));
            return;
        }
        Player target = a.length > 0 ? Bukkit.getPlayerExact(a[0]) : null;
        if (target == null || !p.canSee(target)) {
            p.sendMessage(err("Usage : /team invite <joueur en ligne>"));
            return;
        }
        if (index.containsKey(target.getUniqueId())) {
            p.sendMessage(err(target.getName() + " est déjà dans une team."));
            return;
        }
        if (members(t).size() >= max()) {
            p.sendMessage(err("Team pleine (" + max() + " membres)."));
            return;
        }
        invites.put(target.getUniqueId(), new Invite(t, System.currentTimeMillis()));
        p.sendMessage(msg("Invitation envoyée à " + target.getName() + "."));
        target.sendMessage(msg(p.getName() + " t'invite dans la team " + t + " : ")
                .append(Component.text("[Accepter]", Ui.OK)
                        .clickEvent(ClickEvent.runCommand("/team accept " + t)))
                .append(Component.text(" "))
                .append(Component.text("[Refuser]", Ui.BAD)
                        .clickEvent(ClickEvent.runCommand("/team deny"))));
    }

    private void accept(Player p, String[] a) {
        Invite inv = invites.remove(p.getUniqueId());
        if (inv == null || System.currentTimeMillis() - inv.time() > 60_000 || !exists(inv.tag())) {
            p.sendMessage(err("Aucune invitation valide."));
            return;
        }
        if (index.containsKey(p.getUniqueId())) {
            p.sendMessage(err("Tu es déjà dans une team."));
            return;
        }
        if (members(inv.tag()).size() >= max()) {
            p.sendMessage(err("Cette team est pleine."));
            return;
        }
        setMember(inv.tag(), p.getUniqueId(), "MEMBER");
        tell(inv.tag(), msg(p.getName() + " a rejoint la team !"));
    }

    private void leave(Player p) {
        String t = index.get(p.getUniqueId());
        if (t == null) {
            p.sendMessage(err("Tu n'as pas de team."));
            return;
        }
        if (roleOf(t, p.getUniqueId()).equals("LEADER")) {
            if (members(t).size() > 1) {
                p.sendMessage(err("Chef : donne la team (/team owner <joueur>) ou dissous-la (/team disband)."));
                return;
            }
            disband(p);
            return;
        }
        setMember(t, p.getUniqueId(), null);
        data.cfg().set(base(t) + ".members." + p.getUniqueId(), null);
        data.save();
        p.sendMessage(msg("Tu as quitté la team " + t + "."));
        tell(t, msg(p.getName() + " a quitté la team."));
    }

    private UUID memberByName(String t, String name) {
        for (UUID id : members(t)) {
            if (stats.nameOf(id).equalsIgnoreCase(name)) return id;
        }
        return null;
    }

    private void kick(Player p, String[] a) {
        String t = index.get(p.getUniqueId());
        if (t == null || !canManage(t, p.getUniqueId())) {
            p.sendMessage(err("Il faut être chef ou officier."));
            return;
        }
        UUID id = a.length > 0 ? memberByName(t, a[0]) : null;
        if (id == null || id.equals(p.getUniqueId())) {
            p.sendMessage(err("Usage : /team kick <membre>"));
            return;
        }
        String r = roleOf(t, id);
        if (r.equals("LEADER") || (r.equals("OFFICER") && !roleOf(t, p.getUniqueId()).equals("LEADER"))) {
            p.sendMessage(err("Tu ne peux pas exclure ce membre."));
            return;
        }
        data.cfg().set(base(t) + ".members." + id, null);
        index.remove(id);
        data.save();
        tell(t, msg(stats.nameOf(id) + " a été exclu de la team."));
        Player on = Bukkit.getPlayer(id);
        if (on != null) on.sendMessage(err("Tu as été exclu de la team " + t + "."));
    }

    private void promote(Player p, boolean up, String[] a) {
        String t = index.get(p.getUniqueId());
        if (t == null || !roleOf(t, p.getUniqueId()).equals("LEADER")) {
            p.sendMessage(err("Réservé au chef de la team."));
            return;
        }
        UUID id = a.length > 0 ? memberByName(t, a[0]) : null;
        if (id == null || id.equals(p.getUniqueId())) {
            p.sendMessage(err("Usage : /team " + (up ? "promote" : "demote") + " <membre>"));
            return;
        }
        data.cfg().set(base(t) + ".members." + id, up ? "OFFICER" : "MEMBER");
        data.save();
        tell(t, msg(stats.nameOf(id) + " est maintenant " + (up ? "officier." : "membre.")));
    }

    private void owner(Player p, String[] a) {
        String t = index.get(p.getUniqueId());
        if (t == null || !roleOf(t, p.getUniqueId()).equals("LEADER")) {
            p.sendMessage(err("Réservé au chef de la team."));
            return;
        }
        UUID id = a.length > 0 ? memberByName(t, a[0]) : null;
        if (id == null || id.equals(p.getUniqueId())) {
            p.sendMessage(err("Usage : /team owner <membre>"));
            return;
        }
        data.cfg().set(base(t) + ".members." + id, "LEADER");
        data.cfg().set(base(t) + ".members." + p.getUniqueId(), "OFFICER");
        data.save();
        tell(t, msg(stats.nameOf(id) + " est le nouveau chef de la team."));
    }

    private void disband(Player p) {
        String t = index.get(p.getUniqueId());
        if (t == null || !roleOf(t, p.getUniqueId()).equals("LEADER")) {
            p.sendMessage(err("Réservé au chef de la team."));
            return;
        }
        tell(t, err("La team " + t + " a été dissoute."));
        for (UUID id : members(t)) index.remove(id);
        data.cfg().set(base(t), null);
        data.save();
    }

    private void info(Player p, String[] a) {
        String t;
        if (a.length == 0) {
            t = index.get(p.getUniqueId());
        } else {
            t = a[0].toUpperCase(Locale.ROOT);
            if (!exists(t)) {
                Player o = Bukkit.getPlayerExact(a[0]);
                UUID id = o != null ? o.getUniqueId() : stats.find(a[0]);
                t = id == null ? null : index.get(id);
            }
        }
        if (t == null || !exists(t)) {
            p.sendMessage(err("Team introuvable (/team info [tag ou joueur])."));
            return;
        }
        List<UUID> ms = members(t);
        int kills = 0;
        StringBuilder sb = new StringBuilder();
        for (UUID id : ms) {
            kills += stats.get(id, "kills");
            boolean on = Bukkit.getPlayer(id) != null;
            String r = roleOf(t, id);
            if (sb.length() > 0) sb.append(", ");
            sb.append(r.equals("LEADER") ? "★" : r.equals("OFFICER") ? "☆" : "").append(stats.nameOf(id))
                    .append(on ? " (en ligne)" : "");
        }
        p.sendMessage(Ui.header("Team " + t));
        p.sendMessage(Ui.line("Nom", data.cfg().getString(base(t) + ".name", t)));
        p.sendMessage(Ui.line("Membres", ms.size() + "/" + max()));
        p.sendMessage(Ui.line("Liste", sb.toString()));
        p.sendMessage(Ui.line("Kills cumulés", String.valueOf(kills)));
        p.sendMessage(Ui.line("Tirs amis", data.cfg().getBoolean(base(t) + ".ffire") ? "activés" : "désactivés"));
    }

    private void list(Player p) {
        ConfigurationSection ts = data.cfg().getConfigurationSection("teams");
        if (ts == null || ts.getKeys(false).isEmpty()) {
            p.sendMessage(msg("Aucune team pour l'instant. /team create <TAG>"));
            return;
        }
        p.sendMessage(Ui.header("Teams"));
        for (String t : ts.getKeys(false)) {
            p.sendMessage(Component.text("  ‹" + t + "› ", color(t))
                    .append(Component.text(ts.getString(t + ".name", t) + " — " + members(t).size() + " membres",
                            NamedTextColor.WHITE)));
        }
    }

    private void ffire(Player p) {
        String t = index.get(p.getUniqueId());
        if (t == null || !canManage(t, p.getUniqueId())) {
            p.sendMessage(err("Il faut être chef ou officier."));
            return;
        }
        boolean v = !data.cfg().getBoolean(base(t) + ".ffire");
        data.cfg().set(base(t) + ".ffire", v);
        data.save();
        tell(t, msg("Tirs amis : " + (v ? "activés" : "désactivés")));
    }

    private void sethome(Player p) {
        String t = index.get(p.getUniqueId());
        if (t == null || !canManage(t, p.getUniqueId())) {
            p.sendMessage(err("Il faut être chef ou officier."));
            return;
        }
        data.cfg().set(base(t) + ".home", p.getLocation());
        data.save();
        tell(t, msg("Home de team défini (/team home)."));
    }

    private void color(Player p, String[] a) {
        String t = index.get(p.getUniqueId());
        if (t == null || !roleOf(t, p.getUniqueId()).equals("LEADER")) {
            p.sendMessage(err("Réservé au chef de la team."));
            return;
        }
        String n = a.length > 0 ? a[0].toLowerCase(Locale.ROOT) : "";
        if (NamedTextColor.NAMES.value(n) == null) {
            p.sendMessage(err("Couleurs : " + String.join(", ", NamedTextColor.NAMES.keys())));
            return;
        }
        data.cfg().set(base(t) + ".color", n);
        data.save();
        p.sendMessage(msg("Couleur de la team : " + n));
    }

    private void chat(Player p, String[] a) {
        String t = index.get(p.getUniqueId());
        if (t == null) {
            p.sendMessage(err("Tu n'as pas de team."));
            return;
        }
        if (a.length == 0) {
            p.sendMessage(err("Usage : /tc <message>"));
            return;
        }
        tell(t, Component.text("✦ Team ", color(t)).append(Component.text(p.getName() + " » ", NamedTextColor.GRAY))
                .append(Component.text(String.join(" ", a), NamedTextColor.WHITE)));
    }

    // ============================================================ EVENEMENTS

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim)) return;
        Player attacker = null;
        if (e.getDamager() instanceof Player p) attacker = p;
        else if (e.getDamager() instanceof Projectile pr && pr.getShooter() instanceof Player p) attacker = p;
        if (attacker == null || attacker.equals(victim)) return;
        String a = index.get(attacker.getUniqueId());
        if (a != null && a.equals(index.get(victim.getUniqueId())) && !data.cfg().getBoolean(base(a) + ".ffire")) {
            e.setCancelled(true);
            attacker.sendActionBar(Component.text("✦ C'est un coéquipier (/team ffire pour autoriser).",
                    NamedTextColor.YELLOW));
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        String t = index.get(e.getPlayer().getUniqueId());
        if (t != null) {
            e.getPlayer().sendMessage(Ui.info("Ta team : ").append(tag(e.getPlayer().getUniqueId())));
            for (UUID id : members(t)) {
                Player o = Bukkit.getPlayer(id);
                if (o != null && !o.equals(e.getPlayer())) o.sendMessage(msg(e.getPlayer().getName() + " est en ligne."));
            }
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String label, String[] a) {
        List<String> out = new ArrayList<>();
        if (c.getName().equals("tc")) return out;
        String cur = a[a.length - 1].toLowerCase(Locale.ROOT);
        if (a.length == 1) {
            out.addAll(SUB);
        } else if (List.of("invite", "kick", "promote", "demote", "owner", "info").contains(a[0].toLowerCase(Locale.ROOT))) {
            for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
        } else if (a[0].equalsIgnoreCase("color")) {
            out.addAll(NamedTextColor.NAMES.keys());
        }
        out.removeIf(x -> !x.toLowerCase(Locale.ROOT).startsWith(cur));
        return out;
    }
}
