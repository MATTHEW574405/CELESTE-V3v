package fr.celeste.scoreboard;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

final class ModCommands {

    private static final TextColor SKY = TextColor.color(0x87CEEB);
    private static final String DISCORD = "discord.gg/P7R2bSMwzW";

    // nom de la commande, type, niveau (m = Moderateur, h = Helper)
    private static final String[][] COMMANDS = {
            {"ban", "ban", "m"}, {"tempban", "tempban", "m"}, {"ipban", "ipban", "m"},
            {"unban", "unban", "m"}, {"pardon", "unban", "m"},
            {"mute", "mute", "m"}, {"tempmute", "tempmute", "m"}, {"unmute", "unmute", "m"},
            {"warn", "warn", "h"}, {"unwarn", "unwarn", "m"}, {"kick", "kick", "m"},
            {"freeze", "freeze", "m"}, {"unfreeze", "unfreeze", "m"},
            {"history", "history", "h"}, {"check", "check", "h"},
            {"banlist", "banlist", "m"}, {"mutelist", "mutelist", "m"},
            {"alts", "alts", "m"}, {"clearchat", "clearchat", "m"}
    };

    private record T(UUID id, String name, Player online) {}

    private final JavaPlugin plugin;
    private final Store store;
    private final RoleManager roles;

    ModCommands(JavaPlugin plugin, Store store, RoleManager roles) {
        this.plugin = plugin;
        this.store = store;
        this.roles = roles;
    }

    /** Enregistre une commande en remplacant une commande de meme nom (ex : /ban de Minecraft). */
    static void put(Command c) {
        Bukkit.getCommandMap().getKnownCommands().remove(c.getName());
        Bukkit.getCommandMap().register("celeste", c);
    }

    void enable() {
        for (String[] c : COMMANDS) put(new Cmd(c[0], c[1], c[2].equals("m")));
    }

    void disable() {
        Bukkit.getCommandMap().getKnownCommands().values().removeIf(c -> c instanceof Cmd);
    }

    final class Cmd extends Command {
        private final String kind;
        private final boolean modOnly;

        Cmd(String name, String kind, boolean modOnly) {
            super(name);
            this.kind = kind;
            this.modOnly = modOnly;
            setPermission(modOnly ? "celeste.mod" : "celeste.helper");
            setDescription("Moderation Celeste SMP");
        }

        @Override
        public boolean execute(CommandSender s, String label, String[] args) {
            run(kind, modOnly, s, label, args);
            return true;
        }

        @Override
        public List<String> tabComplete(CommandSender s, String alias, String[] args) {
            return complete(kind, args);
        }
    }

    private void run(String kind, boolean modOnly, CommandSender s, String label, String[] a) {
        if (!allowed(s, modOnly)) {
            s.sendMessage(err("Tu n'as pas la permission."));
            return;
        }
        switch (kind) {
            case "ban", "tempban", "ipban", "mute", "tempmute" -> punish(s, kind, label, a);
            case "unban", "unmute" -> revoke(s, kind, label, a);
            case "warn" -> warn(s, label, a);
            case "unwarn" -> unwarn(s, label, a);
            case "kick" -> kick(s, label, a);
            case "freeze", "unfreeze" -> freeze(s, kind, label, a);
            case "history" -> history(s, label, a);
            case "check" -> check(s, label, a);
            case "banlist" -> list(s, "BAN", "Bannis");
            case "mutelist" -> list(s, "MUTE", "Muets");
            case "alts" -> alts(s, label, a);
            case "clearchat" -> clearChat(s);
            default -> { }
        }
    }

    // ============================================================ SANCTIONS

    private void punish(CommandSender s, String kind, String label, String[] a) {
        boolean ban = kind.endsWith("ban");
        boolean temp = kind.startsWith("temp");
        if (a.length < (temp ? 2 : 1)) {
            s.sendMessage(err("Usage : /" + label + " <joueur>" + (temp ? " <durée>" : " [durée]") + " [raison]"));
            return;
        }
        T t = target(s, a[0]);
        if (t == null || !outranks(s, t)) return;

        long dur = a.length > 1 ? Store.parseDuration(a[1]) : -1;
        int from = 1;
        if (dur > 0) {
            from = 2;
        } else if (temp) {
            s.sendMessage(err("Durée invalide (exemples : 30m, 2h, 7d, 1mo)."));
            return;
        } else {
            dur = 0;
        }
        String reason = a.length > from ? String.join(" ", Arrays.copyOfRange(a, from, a.length)) : "Aucune raison";

        boolean byIp = kind.equals("ipban");
        String ip = byIp ? store.lastIp(t.id()) : "";
        if (byIp && ip.isEmpty()) {
            s.sendMessage(err("IP inconnue pour ce joueur."));
            return;
        }
        String type = ban ? "BAN" : "MUTE";
        boolean already = ban ? store.activeBan(t.id(), "") != null : store.activeMute(t.id()) != null;
        if (already) {
            s.sendMessage(err(t.name() + " est déjà " + (ban ? "banni" : "muet") + "."));
            return;
        }

        Store.Rec rec = store.add(type, t.id(), t.name(), who(s), reason, dur, ip);
        String d = dur == 0 ? "définitif" : Store.formatDuration(dur);
        announce(s, ban ? "a banni" : "a muté", t.name(), d + " : " + reason);
        log(ban ? "🔨 Bannissement" : "🔇 Mute", ban ? 0xFF3B30 : 0xFF9500,
                t.name(), who(s), byIp ? "IPBAN" : type, d, reason);

        Player on = t.online();
        if (on != null) {
            if (ban) on.kick(banScreen(rec));
            else on.sendMessage(muteNotice(rec));
        }
    }

    private void revoke(CommandSender s, String kind, String label, String[] a) {
        if (a.length < 1) {
            s.sendMessage(err("Usage : /" + label + " <joueur> [raison]"));
            return;
        }
        T t = target(s, a[0]);
        if (t == null) return;
        boolean ban = kind.equals("unban");
        if (!store.revoke(t.id(), ban ? "BAN" : "MUTE", who(s))) {
            s.sendMessage(err(t.name() + " n'est pas " + (ban ? "banni" : "muet") + "."));
            return;
        }
        String reason = a.length > 1 ? String.join(" ", Arrays.copyOfRange(a, 1, a.length)) : "-";
        announce(s, ban ? "a débanni" : "a rendu la parole à", t.name(), reason);
        log(ban ? "✅ Débannissement" : "🔊 Unmute", 0x87CEEB, t.name(), who(s),
                ban ? "UNBAN" : "UNMUTE", "-", reason);
        if (!ban && t.online() != null) {
            t.online().sendMessage(Component.text("✦ Tu peux de nouveau parler.", SKY));
        }
    }

    private void warn(CommandSender s, String label, String[] a) {
        if (a.length < 2) {
            s.sendMessage(err("Usage : /" + label + " <joueur> <raison>"));
            return;
        }
        T t = target(s, a[0]);
        if (t == null || !outranks(s, t)) return;
        String reason = String.join(" ", Arrays.copyOfRange(a, 1, a.length));
        store.add("WARN", t.id(), t.name(), who(s), reason, 0, "");
        int count = store.activeWarns(t.id()).size();
        announce(s, "a averti", t.name(), "warn n°" + count + " : " + reason);
        log("⚠️ Avertissement", 0xFFD60A, t.name(), who(s), "WARN n°" + count, "-", reason);
        Player on = t.online();
        if (on != null) {
            on.sendMessage(Component.text("✦ Avertissement : " + reason, NamedTextColor.YELLOW));
            on.showTitle(Title.title(Component.text("⚠ Avertissement", NamedTextColor.YELLOW),
                    Component.text(reason, NamedTextColor.WHITE)));
        }
    }

    private void unwarn(CommandSender s, String label, String[] a) {
        if (a.length < 1) {
            s.sendMessage(err("Usage : /" + label + " <joueur>"));
            return;
        }
        T t = target(s, a[0]);
        if (t == null) return;
        if (!store.revokeLatest(t.id(), "WARN", who(s))) {
            s.sendMessage(err(t.name() + " n'a aucun avertissement actif."));
            return;
        }
        announce(s, "a retiré un avertissement à", t.name(), "unwarn");
        log("🧼 Unwarn", 0x87CEEB, t.name(), who(s), "UNWARN", "-", "-");
    }

    private void kick(CommandSender s, String label, String[] a) {
        if (a.length < 1) {
            s.sendMessage(err("Usage : /" + label + " <joueur> [raison]"));
            return;
        }
        Player on = Bukkit.getPlayerExact(a[0]);
        if (on == null) {
            s.sendMessage(err("Ce joueur n'est pas en ligne."));
            return;
        }
        T t = new T(on.getUniqueId(), on.getName(), on);
        if (!outranks(s, t)) return;
        String reason = a.length > 1 ? String.join(" ", Arrays.copyOfRange(a, 1, a.length)) : "Aucune raison";
        store.add("KICK", t.id(), t.name(), who(s), reason, 0, "");
        announce(s, "a expulsé", t.name(), reason);
        log("👢 Expulsion", 0x00C6FF, t.name(), who(s), "KICK", "-", reason);
        on.kick(Component.text()
                .append(Component.text("✦ CÉLESTE SMP ✦", SKY).decorate(TextDecoration.BOLD))
                .append(Component.newline()).append(Component.newline())
                .append(Component.text("Tu as été expulsé.", NamedTextColor.RED))
                .append(Component.newline())
                .append(Component.text("Raison : ", NamedTextColor.GRAY))
                .append(Component.text(reason, NamedTextColor.WHITE))
                .build());
    }

    private void freeze(CommandSender s, String kind, String label, String[] a) {
        if (a.length < 1) {
            s.sendMessage(err("Usage : /" + label + " <joueur>"));
            return;
        }
        T t = target(s, a[0]);
        if (t == null) return;
        boolean want = kind.equals("freeze") && !store.isFrozen(t.id());
        if (want) {
            if (t.online() == null) {
                s.sendMessage(err("Ce joueur doit être en ligne pour être gelé."));
                return;
            }
            if (!outranks(s, t)) return;
        }
        store.setFrozen(t.id(), want);
        announce(s, want ? "a gelé" : "a dégelé", t.name(), "freeze");
        log(want ? "❄️ Freeze" : "🔥 Unfreeze", 0x00C6FF, t.name(), who(s),
                want ? "FREEZE" : "UNFREEZE", "-", "-");
        Player on = t.online();
        if (on != null) {
            if (want) {
                on.sendMessage(Component.text("✦ Tu as été gelé par le staff. Ne te déconnecte pas et rejoins le Discord : "
                        + DISCORD, NamedTextColor.AQUA));
                on.showTitle(Title.title(Component.text("❄ Gelé", NamedTextColor.AQUA),
                        Component.text("Ne bouge pas, le staff arrive", NamedTextColor.WHITE)));
            } else {
                on.sendMessage(Component.text("✦ Tu as été dégelé.", SKY));
            }
        }
    }

    // ================================================== INFORMATIONS

    private void history(CommandSender s, String label, String[] a) {
        if (a.length < 1) {
            s.sendMessage(err("Usage : /" + label + " <joueur> [page]"));
            return;
        }
        T t = target(s, a[0]);
        if (t == null) return;
        List<Store.Rec> list = store.history(t.id());
        int per = 8;
        int pages = Math.max(1, (list.size() + per - 1) / per);
        int page = 1;
        if (a.length > 1) {
            try {
                page = Math.max(1, Math.min(pages, Integer.parseInt(a[1])));
            } catch (NumberFormatException ignored) {
            }
        }
        s.sendMessage(Component.text("✦ Historique de " + t.name() + " (" + list.size()
                + ") · page " + page + "/" + pages, SKY).decorate(TextDecoration.BOLD));
        for (int i = (page - 1) * per; i < Math.min(list.size(), page * per); i++) {
            Store.Rec r = list.get(i);
            String len = r.expires == 0 ? "" : " · " + Store.formatDuration(r.expires - r.created);
            NamedTextColor base = r.live() ? NamedTextColor.WHITE : NamedTextColor.DARK_GRAY;
            s.sendMessage(Component.text()
                    .append(Component.text("#" + r.id + " ", NamedTextColor.GRAY))
                    .append(Component.text(r.type, typeColor(r.type)).decorate(TextDecoration.BOLD))
                    .append(Component.text(" " + Store.formatDate(r.created) + len + " · par " + r.staff
                            + " · " + r.reason + (r.live() ? "" : " [terminé]"), base))
                    .build());
        }
    }

    private void check(CommandSender s, String label, String[] a) {
        if (a.length < 1) {
            s.sendMessage(err("Usage : /" + label + " <joueur>"));
            return;
        }
        T t = target(s, a[0]);
        if (t == null) return;
        Store.Rec ban = store.activeBan(t.id(), "");
        Store.Rec mute = store.activeMute(t.id());
        s.sendMessage(Component.text("✦ " + t.name() + (t.online() != null ? " (en ligne)" : " (hors ligne)"), SKY)
                .decorate(TextDecoration.BOLD));
        s.sendMessage(line("Ban", ban == null ? "non" : ban.reason + " · " + untilText(ban)));
        s.sendMessage(line("Mute", mute == null ? "non" : mute.reason + " · " + untilText(mute)));
        s.sendMessage(line("Avertissements", String.valueOf(store.activeWarns(t.id()).size())));
        s.sendMessage(line("Gelé", store.isFrozen(t.id()) ? "oui" : "non"));
    }

    private void list(CommandSender s, String type, String title) {
        List<Store.Rec> l = store.live(type);
        s.sendMessage(Component.text("✦ " + title + " (" + l.size() + ")", SKY).decorate(TextDecoration.BOLD));
        int n = 0;
        for (Store.Rec r : l) {
            if (n++ >= 15) break;
            s.sendMessage(line(r.targetName, r.reason + " · " + untilText(r)));
        }
    }

    private void alts(CommandSender s, String label, String[] a) {
        if (a.length < 1) {
            s.sendMessage(err("Usage : /" + label + " <joueur>"));
            return;
        }
        T t = target(s, a[0]);
        if (t == null) return;
        List<String> l = store.alts(t.id());
        s.sendMessage(ok(l.isEmpty()
                ? "Aucun autre compte (même IP) pour " + t.name() + "."
                : "Comptes liés à " + t.name() + " : " + String.join(", ", l)));
    }

    private void clearChat(CommandSender s) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.isOp() || p.hasPermission("celeste.helper")) continue;
            for (int i = 0; i < 100; i++) p.sendMessage(Component.empty());
        }
        announce(s, "a nettoyé le chat", "", "clearchat");
    }

    // ================================================================ OUTILS

    private boolean allowed(CommandSender s, boolean modOnly) {
        if (!(s instanceof Player p) || p.isOp()) return true;
        return p.hasPermission(modOnly ? "celeste.mod" : "celeste.helper");
    }

    private boolean outranks(CommandSender s, T t) {
        if (!(s instanceof Player p) || p.isOp()) return true;
        if (roles.weightOf(p.getUniqueId()) > roles.weightOf(t.id())) return true;
        s.sendMessage(err("Tu ne peux pas sanctionner ce joueur (rang égal ou supérieur)."));
        return false;
    }

    private T target(CommandSender s, String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) return new T(online.getUniqueId(), online.getName(), online);
        UUID id = store.find(name);
        if (id == null) {
            OfflinePlayer o = Bukkit.getOfflinePlayerIfCached(name);
            if (o != null) id = o.getUniqueId();
        }
        if (id == null) {
            s.sendMessage(err("Joueur introuvable (il doit s'être déjà connecté au serveur)."));
            return null;
        }
        String n = store.nameOf(id);
        return new T(id, n != null ? n : name, null);
    }

    private String who(CommandSender s) {
        return s instanceof Player p ? p.getName() : "Console";
    }

    private String untilText(Store.Rec r) {
        return r.expires == 0 ? "définitif" : "jusqu'au " + Store.formatDate(r.expires);
    }

    private NamedTextColor typeColor(String type) {
        return switch (type) {
            case "BAN" -> NamedTextColor.RED;
            case "MUTE" -> NamedTextColor.GOLD;
            case "WARN" -> NamedTextColor.YELLOW;
            default -> NamedTextColor.AQUA;
        };
    }

    private Component line(String key, String value) {
        return Component.text()
                .append(Component.text("  " + key + " : ", NamedTextColor.GRAY))
                .append(Component.text(value, NamedTextColor.WHITE))
                .build();
    }

    private Component ok(String msg) {
        return Component.text()
                .append(Component.text("✦ ", SKY))
                .append(Component.text(msg, NamedTextColor.WHITE))
                .build();
    }

    private Component err(String msg) {
        return Component.text("✦ " + msg, NamedTextColor.RED);
    }

    private void announce(CommandSender s, String verb, String target, String detail) {
        Component c = Component.text()
                .append(Component.text("✦ ", SKY))
                .append(Component.text(who(s), NamedTextColor.WHITE).decorate(TextDecoration.BOLD))
                .append(Component.text(" " + verb + " ", NamedTextColor.GRAY))
                .append(Component.text(target, NamedTextColor.WHITE).decorate(TextDecoration.BOLD))
                .append(Component.text(" (" + detail + ")", NamedTextColor.GRAY))
                .build();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.isOp() || p.hasPermission("celeste.helper")) p.sendMessage(c);
        }
        Bukkit.getConsoleSender().sendMessage(c);
    }

    private void log(String title, int color, String player, String staff, String type,
                     String duration, String reason) {
        Map<String, String> f = new LinkedHashMap<>();
        f.put("Joueur", player);
        f.put("Staff", staff);
        f.put("Type", type);
        f.put("Durée", duration);
        f.put("Raison", reason);
        Discord.send(plugin, Discord.url(plugin, "webhook-sanctions"), title, color, f);
    }

    private List<String> complete(String kind, String[] a) {
        List<String> out = new ArrayList<>();
        String cur = a.length == 0 ? "" : a[a.length - 1].toLowerCase(Locale.ROOT);
        if (a.length == 1) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().toLowerCase(Locale.ROOT).startsWith(cur)) out.add(p.getName());
            }
        } else if (a.length == 2 && (kind.equals("ban") || kind.equals("tempban") || kind.equals("ipban")
                || kind.equals("mute") || kind.equals("tempmute"))) {
            for (String d : List.of("30m", "1h", "6h", "1d", "7d", "30d")) {
                if (d.startsWith(cur)) out.add(d);
            }
        }
        return out;
    }

    // ============================================== ECRANS (utilises ailleurs)

    static Component banScreen(Store.Rec r) {
        String time = r.expires == 0
                ? "Définitif"
                : "Jusqu'au " + Store.formatDate(r.expires) + " (" + Store.formatDuration(r.expires - System.currentTimeMillis()) + ")";
        return Component.text()
                .append(Component.text("✦ CÉLESTE SMP ✦", SKY).decorate(TextDecoration.BOLD))
                .append(Component.newline()).append(Component.newline())
                .append(Component.text("Tu es banni du serveur.", NamedTextColor.RED))
                .append(Component.newline())
                .append(Component.text("Raison : ", NamedTextColor.GRAY))
                .append(Component.text(r.reason, NamedTextColor.WHITE))
                .append(Component.newline())
                .append(Component.text("Durée : ", NamedTextColor.GRAY))
                .append(Component.text(time, NamedTextColor.WHITE))
                .append(Component.newline()).append(Component.newline())
                .append(Component.text("Contestation : " + DISCORD, SKY))
                .build();
    }

    static Component muteNotice(Store.Rec r) {
        String left = r.expires == 0
                ? "définitif"
                : Store.formatDuration(r.expires - System.currentTimeMillis()) + " restant";
        return Component.text("✦ Tu es muet (" + left + ") : " + r.reason, NamedTextColor.RED);
    }
}
