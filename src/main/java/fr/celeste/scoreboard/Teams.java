package fr.celeste.scoreboard;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/** Teams : donnees et actions. Tout se pilote depuis le menu en coffre (/team). */
final class Teams implements Listener, CommandExecutor {

    private static final Pattern TAG = Pattern.compile("[A-Za-z0-9]{2,5}");
    /** Mots que le YAML transformerait en booleen ou en nombre (la team serait alors perdue au rechargement). */
    private static final Pattern YAML_UNSAFE = Pattern.compile("(?i)(yes|no|on|off|true|false|null)|[0-9]+|[0-9]+e[0-9]*");

    private static boolean unsafe(String tag) {
        return YAML_UNSAFE.matcher(tag).matches();
    }

    private record Invite(String tag, long time) {}

    private final JavaPlugin plugin;
    private final Data data;
    private final Stats stats;
    private TeamGui gui;
    private final Map<UUID, String> index = new ConcurrentHashMap<>();
    private final Map<UUID, Invite> invites = new ConcurrentHashMap<>();
    private final Set<UUID> chatMode = ConcurrentHashMap.newKeySet();

    Teams(JavaPlugin plugin, Data data, Stats stats) {
        this.plugin = plugin;
        this.data = data;
        this.stats = stats;
    }

    void enable() {
        rebuild();
        gui = new TeamGui(plugin, this);
        gui.enable();
        Bukkit.getPluginManager().registerEvents(this, plugin);
        if (plugin.getCommand("team") != null) plugin.getCommand("team").setExecutor(this);
    }

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        if (s instanceof Player p) gui.open(p);
        else s.sendMessage("Commande réservée aux joueurs.");
        return true;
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

    String roleOf(String tag, UUID id) {
        return data.cfg().getString(base(tag) + ".members." + id, "");
    }

    boolean canManage(String tag, UUID id) {
        String r = roleOf(tag, id);
        return r.equals("LEADER") || r.equals("OFFICER");
    }

    List<UUID> membersOf(String tag) {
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

    List<String> allTags() {
        ConfigurationSection ts = data.cfg().getConfigurationSection("teams");
        return ts == null ? new ArrayList<>() : new ArrayList<>(ts.getKeys(false));
    }

    TextColor colorOf(String tag) {
        TextColor c = NamedTextColor.NAMES.value(data.cfg().getString(base(tag) + ".color", "aqua"));
        return c != null ? c : NamedTextColor.AQUA;
    }

    String displayName(String tag) {
        return data.cfg().getString(base(tag) + ".name", tag);
    }

    boolean ffireOf(String tag) {
        return data.cfg().getBoolean(base(tag) + ".ffire");
    }

    int maxMembers() {
        return plugin.getConfig().getInt("team-max-members", 8);
    }

    String nameOfUuid(UUID id) {
        return stats.nameOf(id);
    }

    String pendingInvite(UUID id) {
        Invite inv = invites.get(id);
        return inv != null && System.currentTimeMillis() - inv.time() <= 60_000 ? inv.tag() : null;
    }

    boolean inChat(UUID id) {
        return chatMode.contains(id);
    }

    boolean toggleChat(UUID id) {
        boolean on = chatMode.add(id);
        if (!on) chatMode.remove(id);
        return on;
    }

    // ---- style du nom / tag
    boolean flag(String tag, String key, boolean def) {
        return data.cfg().getBoolean(base(tag) + "." + key, def);
    }

    boolean shineOf(String tag) {
        return flag(tag, "shine", true);
    }

    String fontOf(String tag) {
        return data.cfg().getString(base(tag) + ".font", "minecraft:default");
    }

    TextColor color2Of(String tag) {
        String n = data.cfg().getString(base(tag) + ".color2", "");
        TextColor c = n.isEmpty() ? null : NamedTextColor.NAMES.value(n);
        return c != null ? c : colorOf(tag);
    }

    static final List<String> FONTS = List.of("minecraft:default", "minecraft:uniform", "minecraft:illageralt", "minecraft:alt");

    /** Applique gras / italique / souligne / police du style de la team. */
    Component styled(String tag, Component c) {
        c = c.decoration(net.kyori.adventure.text.format.TextDecoration.BOLD, flag(tag, "bold", true))
                .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, flag(tag, "italic", false))
                .decoration(net.kyori.adventure.text.format.TextDecoration.UNDERLINED, flag(tag, "underline", false));
        String f = fontOf(tag);
        if (!f.equals("minecraft:default")) c = c.font(net.kyori.adventure.key.Key.key(f));
        return c;
    }

    private Component paint(String tag, String text) {
        int a = colorOf(tag).value(), b = color2Of(tag).value();
        Component g = shineOf(tag)
                ? Ui.gradient(text, false, a, Ui.lighten(a, 0.7), b, Ui.lighten(b, 0.7), b)
                : Ui.gradient(text, false, a, b);
        return styled(tag, g);
    }

    /** Tag de la team : sans crochets, avec le style choisi (couleurs, brillance, police...). */
    Component tagOf(String tag) {
        return paint(tag, tag).hoverEvent(HoverEvent.showText(
                Component.text(displayName(tag) + " - " + membersOf(tag).size() + " membres", colorOf(tag))));
    }

    /** Nom complet de la team avec son style. */
    Component nameOf(String tag) {
        return paint(tag, displayName(tag));
    }

    private String leaderTeam(Player p) {
        String t = index.get(p.getUniqueId());
        if (t == null || !roleOf(t, p.getUniqueId()).equals("LEADER")) {
            p.sendMessage(Ui.err("Réservé au chef de la team."));
            return null;
        }
        return t;
    }

    void toggle(Player p, String key) {
        String t = leaderTeam(p);
        if (t == null) return;
        boolean def = key.equals("bold") || key.equals("shine");
        data.cfg().set(base(t) + "." + key, !flag(t, key, def));
        data.save();
    }

    void cycleFont(Player p) {
        String t = leaderTeam(p);
        if (t == null) return;
        int i = FONTS.indexOf(fontOf(t));
        data.cfg().set(base(t) + ".font", FONTS.get((i + 1) % FONTS.size()));
        data.save();
    }

    void color2(Player p, String name) {
        String t = leaderTeam(p);
        if (t == null) return;
        data.cfg().set(base(t) + ".color2", name.toLowerCase(Locale.ROOT));
        data.save();
    }

    /** Change le tag (la cle) de la team en gardant tout le reste. */
    void retag(Player p, String newTag) {
        String t = leaderTeam(p);
        if (t == null) return;
        if (!TAG.matcher(newTag).matches() || unsafe(newTag)) {
            p.sendMessage(Ui.err("Tag invalide : 2 \u00E0 5 lettres ou chiffres."));
            return;
        }
        newTag = newTag.toUpperCase(Locale.ROOT);
        if (newTag.equals(t)) return;
        if (exists(newTag)) {
            p.sendMessage(Ui.err("Ce tag est d\u00E9j\u00E0 pris."));
            return;
        }
        ConfigurationSection old = data.cfg().getConfigurationSection(base(t));
        if (old == null) return;
        for (Map.Entry<String, Object> en : old.getValues(true).entrySet()) {
            if (en.getValue() instanceof ConfigurationSection) continue;
            data.cfg().set(base(newTag) + "." + en.getKey(), en.getValue());
        }
        data.cfg().set(base(t), null);
        data.save();
        rebuild();
        tell(newTag, Ui.info("Le tag de la team est maintenant " + newTag + "."));
    }

    void rename(Player p, String name) {
        String t = leaderTeam(p);
        if (t == null) return;
        name = name.trim();
        if (name.isEmpty()) return;
        if (name.length() > 24) name = name.substring(0, 24);
        data.cfg().set(base(t) + ".name", name);
        data.save();
    }

    Component tag(UUID id) {
        String t = index.get(id);
        return t == null ? Component.empty() : tagOf(t);
    }

    /** Nom complet de la team, dans sa couleur (vide si pas de team). */
    Component fullName(UUID id) {
        String t = index.get(id);
        return t == null ? Component.empty() : nameOf(t);
    }

    private void setMember(String tag, UUID id, String role) {
        data.cfg().set(base(tag) + ".members." + id, role);
        if (role == null) index.remove(id);
        else index.put(id, tag);
        data.save();
    }

    private void tell(String tag, Component c) {
        for (UUID id : membersOf(tag)) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) p.sendMessage(c);
        }
    }

    private UUID memberByName(String t, String name) {
        for (UUID id : membersOf(t)) {
            if (stats.nameOf(id).equalsIgnoreCase(name)) return id;
        }
        return null;
    }

    // ============================================================ ACTIONS

    /** Renvoie un message d'erreur si le tag est invalide ou deja pris, sinon null. */
    String tagError(String tag) {
        if (!TAG.matcher(tag).matches() || unsafe(tag)) return "Tag invalide : 2 à 5 lettres (pas un mot réservé ni que des chiffres).";
        if (exists(tag.toUpperCase(Locale.ROOT))) return "Ce tag est d\u00E9j\u00E0 pris.";
        return null;
    }

    void create(Player p, String[] a) {
        if (index.containsKey(p.getUniqueId())) {
            p.sendMessage(Ui.err("Tu es déjà dans une team."));
            return;
        }
        if (a.length == 0 || !TAG.matcher(a[0]).matches() || unsafe(a[0])) {
            p.sendMessage(Ui.err("Tag invalide : 2 à 5 lettres ou chiffres."));
            return;
        }
        String tag = a[0].toUpperCase(Locale.ROOT);
        if (exists(tag)) {
            p.sendMessage(Ui.err("Ce tag est déjà pris."));
            return;
        }
        String name = a.length > 1 ? String.join(" ", java.util.Arrays.copyOfRange(a, 1, a.length)) : tag;
        if (name.length() > 24) name = name.substring(0, 24);
        data.cfg().set(base(tag) + ".name", name);
        data.cfg().set(base(tag) + ".color", "aqua");
        data.cfg().set(base(tag) + ".ffire", false);
        setMember(tag, p.getUniqueId(), "LEADER");
        Bukkit.broadcast(Component.text("Nouvelle team : ", NamedTextColor.GRAY).append(tagOf(tag))
                .append(Component.text(" " + name + " (chef : " + p.getName() + ")", NamedTextColor.WHITE)));
    }

    void invite(Player p, String[] a) {
        String t = index.get(p.getUniqueId());
        if (t == null || !canManage(t, p.getUniqueId())) {
            p.sendMessage(Ui.err("Il faut être chef ou officier d'une team."));
            return;
        }
        Player target = a.length > 0 ? Bukkit.getPlayerExact(a[0]) : null;
        if (target == null || !p.canSee(target)) {
            p.sendMessage(Ui.err("Joueur introuvable ou hors ligne."));
            return;
        }
        if (index.containsKey(target.getUniqueId())) {
            p.sendMessage(Ui.err(target.getName() + " est déjà dans une team."));
            return;
        }
        if (membersOf(t).size() >= maxMembers()) {
            p.sendMessage(Ui.err("Team pleine (" + maxMembers() + " membres)."));
            return;
        }
        invites.put(target.getUniqueId(), new Invite(t, System.currentTimeMillis()));
        p.sendMessage(Ui.ok("Invitation envoyée à " + target.getName() + "."));
        target.sendMessage(Component.text(p.getName() + " t'invite dans la team ", NamedTextColor.GRAY)
                .append(tagOf(t)).append(Component.text(". Ouvre /team pour répondre (60 s).", NamedTextColor.GRAY)));
    }

    void accept(Player p) {
        String tag = pendingInvite(p.getUniqueId());
        invites.remove(p.getUniqueId());
        if (tag == null || !exists(tag)) {
            p.sendMessage(Ui.err("Aucune invitation valide."));
            return;
        }
        if (index.containsKey(p.getUniqueId())) {
            p.sendMessage(Ui.err("Tu es déjà dans une team."));
            return;
        }
        if (membersOf(tag).size() >= maxMembers()) {
            p.sendMessage(Ui.err("Cette team est pleine."));
            return;
        }
        setMember(tag, p.getUniqueId(), "MEMBER");
        tell(tag, Ui.ok(p.getName() + " a rejoint la team !"));
    }

    void deny(Player p) {
        invites.remove(p.getUniqueId());
        p.sendMessage(Ui.info("Invitation refusée."));
    }

    void leave(Player p) {
        String t = index.get(p.getUniqueId());
        if (t == null) {
            p.sendMessage(Ui.err("Tu n'as pas de team."));
            return;
        }
        if (roleOf(t, p.getUniqueId()).equals("LEADER")) {
            if (membersOf(t).size() > 1) {
                p.sendMessage(Ui.err("Chef : donne d'abord la team ou dissous-la."));
                return;
            }
            disband(p);
            return;
        }
        plugin.getLogger().info("[Teams] " + p.getName() + " quitte la team " + t);
        setMember(t, p.getUniqueId(), null);
        chatMode.remove(p.getUniqueId());
        p.sendMessage(Ui.info("Tu as quitté la team."));
        tell(t, Ui.info(p.getName() + " a quitté la team."));
    }

    void kick(Player p, String[] a) {
        String t = index.get(p.getUniqueId());
        if (t == null || !canManage(t, p.getUniqueId())) {
            p.sendMessage(Ui.err("Il faut être chef ou officier."));
            return;
        }
        UUID id = a.length > 0 ? memberByName(t, a[0]) : null;
        if (id == null || id.equals(p.getUniqueId())) {
            p.sendMessage(Ui.err("Membre introuvable."));
            return;
        }
        String r = roleOf(t, id);
        if (r.equals("LEADER") || (r.equals("OFFICER") && !roleOf(t, p.getUniqueId()).equals("LEADER"))) {
            p.sendMessage(Ui.err("Tu ne peux pas exclure ce membre."));
            return;
        }
        setMember(t, id, null);
        chatMode.remove(id);
        tell(t, Ui.info(stats.nameOf(id) + " a été exclu de la team."));
        Player on = Bukkit.getPlayer(id);
        if (on != null) on.sendMessage(Ui.err("Tu as été exclu de ta team."));
    }

    void promote(Player p, boolean up, String[] a) {
        String t = index.get(p.getUniqueId());
        if (t == null || !roleOf(t, p.getUniqueId()).equals("LEADER")) {
            p.sendMessage(Ui.err("Réservé au chef de la team."));
            return;
        }
        UUID id = a.length > 0 ? memberByName(t, a[0]) : null;
        if (id == null || id.equals(p.getUniqueId())) {
            p.sendMessage(Ui.err("Membre introuvable."));
            return;
        }
        data.cfg().set(base(t) + ".members." + id, up ? "OFFICER" : "MEMBER");
        data.save();
        tell(t, Ui.info(stats.nameOf(id) + " est maintenant " + (up ? "officier." : "membre.")));
    }

    void owner(Player p, String[] a) {
        String t = index.get(p.getUniqueId());
        if (t == null || !roleOf(t, p.getUniqueId()).equals("LEADER")) {
            p.sendMessage(Ui.err("Réservé au chef de la team."));
            return;
        }
        UUID id = a.length > 0 ? memberByName(t, a[0]) : null;
        if (id == null || id.equals(p.getUniqueId())) {
            p.sendMessage(Ui.err("Membre introuvable."));
            return;
        }
        data.cfg().set(base(t) + ".members." + id, "LEADER");
        data.cfg().set(base(t) + ".members." + p.getUniqueId(), "OFFICER");
        data.save();
        tell(t, Ui.info(stats.nameOf(id) + " est le nouveau chef de la team."));
    }

    void disband(Player p) {
        String t = index.get(p.getUniqueId());
        if (t == null || !roleOf(t, p.getUniqueId()).equals("LEADER")) {
            p.sendMessage(Ui.err("Réservé au chef de la team."));
            return;
        }
        plugin.getLogger().info("[Teams] " + p.getName() + " dissout la team " + t);
        tell(t, Ui.err("Ta team a été dissoute."));
        for (UUID id : membersOf(t)) {
            index.remove(id);
            chatMode.remove(id);
        }
        data.cfg().set(base(t), null);
        data.save();
    }

    void ffire(Player p) {
        String t = index.get(p.getUniqueId());
        if (t == null || !canManage(t, p.getUniqueId())) {
            p.sendMessage(Ui.err("Il faut être chef ou officier."));
            return;
        }
        boolean v = !ffireOf(t);
        data.cfg().set(base(t) + ".ffire", v);
        data.save();
        tell(t, Ui.info("Tirs amis : " + (v ? "activés" : "désactivés")));
    }

    void color(Player p, String name) {
        String t = index.get(p.getUniqueId());
        if (t == null || !roleOf(t, p.getUniqueId()).equals("LEADER")) {
            p.sendMessage(Ui.err("Réservé au chef de la team."));
            return;
        }
        if (NamedTextColor.NAMES.value(name.toLowerCase(Locale.ROOT)) == null) {
            p.sendMessage(Ui.err("Couleur inconnue."));
            return;
        }
        data.cfg().set(base(t) + ".color", name.toLowerCase(Locale.ROOT));
        data.save();
        tell(t, Ui.info("La couleur de la team a changé."));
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
        if (a != null && a.equals(index.get(victim.getUniqueId())) && !ffireOf(a)) {
            e.setCancelled(true);
            attacker.sendActionBar(Component.text("C'est un coéquipier.", NamedTextColor.YELLOW));
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        String t = index.get(e.getPlayer().getUniqueId());
        if (t == null) return;
        for (UUID id : membersOf(t)) {
            Player o = Bukkit.getPlayer(id);
            if (o != null && !o.equals(e.getPlayer())) o.sendMessage(Ui.info(e.getPlayer().getName() + " est en ligne."));
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        chatMode.remove(e.getPlayer().getUniqueId());
        data.save();
    }
}
