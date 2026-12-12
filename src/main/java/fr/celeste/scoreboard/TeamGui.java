package fr.celeste.scoreboard;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Menu de team en coffre : chaque objet change un parametre de la team. */
final class TeamGui implements Listener {

    private enum Kind { MAIN, MEMBERS, INVITE, COLOR, COLOR2, STYLE, NOTEAM, LIST }

    private static final class Holder implements InventoryHolder {
        final Kind kind;
        Inventory inv;

        Holder(Kind k) {
            this.kind = k;
        }

        @Override
        public Inventory getInventory() {
            return inv;
        }
    }

    private static final String[][] COLORS = {
            {"RED_WOOL", "red"}, {"RED_TERRACOTTA", "dark_red"}, {"ORANGE_WOOL", "gold"}, {"YELLOW_WOOL", "yellow"},
            {"LIME_WOOL", "green"}, {"GREEN_WOOL", "dark_green"}, {"CYAN_WOOL", "dark_aqua"}, {"LIGHT_BLUE_WOOL", "aqua"},
            {"BLUE_WOOL", "blue"}, {"PURPLE_WOOL", "dark_purple"}, {"PINK_WOOL", "light_purple"}, {"WHITE_WOOL", "white"},
            {"LIGHT_GRAY_WOOL", "gray"}, {"GRAY_WOOL", "dark_gray"}};

    private final JavaPlugin plugin;
    private final Teams teams;
    private final Map<UUID, String> prompt = new ConcurrentHashMap<>();

    TeamGui(JavaPlugin plugin, Teams teams) {
        this.plugin = plugin;
        this.teams = teams;
    }

    void enable() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    void open(Player p) {
        String t = teams.teamOf(p.getUniqueId());
        if (t == null) noTeam(p);
        else main(p, t);
    }

    private Inventory make(Player p, Kind k, int rows, Component title) {
        Holder h = new Holder(k);
        Inventory inv = Bukkit.createInventory(h, rows * 9, title);
        h.inv = inv;
        Gui.fill(inv);
        return inv;
    }

    // ---------------------------------------------------------------- MENUS

    private void main(Player p, String t) {
        UUID id = p.getUniqueId();
        boolean leader = teams.roleOf(t, id).equals("LEADER");
        boolean mgr = teams.canManage(t, id);
        Inventory inv = make(p, Kind.MAIN, 3, Component.text("Team " + t));
        ItemStack banner = Gui.item(Material.WHITE_BANNER, teams.tagOf(t),
                Component.text(teams.displayName(t), teams.colorOf(t)),
                Component.text("Membres : " + teams.membersOf(t).size() + "/" + teams.maxMembers(), NamedTextColor.GRAY),
                Component.text("Ton rôle : " + teams.roleOf(t, id), NamedTextColor.GRAY));
        inv.setItem(4, banner);
        inv.setItem(10, Gui.item(Material.PLAYER_HEAD, "Membres", NamedTextColor.YELLOW, "Voir et gérer les membres"));
        inv.setItem(11, Gui.item(Material.WRITABLE_BOOK, "Inviter un joueur", NamedTextColor.GREEN,
                mgr ? "Choisir un joueur en ligne" : "Réservé au chef / officiers"));
        boolean ff = teams.ffireOf(t);
        inv.setItem(12, Gui.item(ff ? Material.IRON_SWORD : Material.SHIELD, "Tirs amis : " + (ff ? "activés" : "désactivés"),
                ff ? NamedTextColor.RED : NamedTextColor.GREEN, mgr ? "Clique pour changer" : "Réservé au chef / officiers"));
        boolean chat = teams.inChat(id);
        inv.setItem(13, Gui.item(Material.OAK_SIGN, "Chat de team : " + (chat ? "activé" : "désactivé"),
                chat ? NamedTextColor.GREEN : NamedTextColor.GRAY, "Tes messages ne vont qu'à ta team"));
        inv.setItem(14, Gui.item(Material.CYAN_DYE, "Couleur du tag", NamedTextColor.AQUA,
                leader ? "Choisir une couleur brillante" : "Réservé au chef"));
        inv.setItem(15, Gui.item(Material.PAINTING, "Style du nom", NamedTextColor.LIGHT_PURPLE,
                leader ? "Police, gras, brillance, couleurs, nom" : "R\u00E9serv\u00E9 au chef"));
        inv.setItem(18, Gui.item(Material.OAK_DOOR, "Quitter la team", NamedTextColor.RED, "Clique pour quitter"));
        if (leader) inv.setItem(26, Gui.item(Material.TNT, "Dissoudre la team", NamedTextColor.DARK_RED, "Shift + clic pour confirmer"));
        p.openInventory(inv);
    }

    private void members(Player p, String t) {
        List<UUID> list = teams.membersOf(t);
        Inventory inv = make(p, Kind.MEMBERS, 4, Component.text("Membres de " + t));
        int i = 0;
        for (UUID m : list) {
            if (i >= 27) break;
            String n = teams.nameOfUuid(m);
            inv.setItem(i++, Gui.head(m, n, Component.text(n, NamedTextColor.WHITE),
                    Component.text(teams.roleOf(t, m), NamedTextColor.YELLOW),
                    Component.text("Clic gauche : promouvoir officier", NamedTextColor.GRAY),
                    Component.text("Clic droit : rétrograder", NamedTextColor.GRAY),
                    Component.text("Shift : exclure", NamedTextColor.GRAY),
                    Component.text("Q : donner le chef", NamedTextColor.GRAY)));
        }
        inv.setItem(31, Gui.item(Material.ARROW, "Retour", NamedTextColor.GRAY));
        p.openInventory(inv);
    }

    private void invite(Player p) {
        Inventory inv = make(p, Kind.INVITE, 4, Component.text("Inviter un joueur"));
        int i = 0;
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (i >= 27) break;
            if (teams.teamOf(o.getUniqueId()) != null || !p.canSee(o)) continue;
            inv.setItem(i++, Gui.head(o.getUniqueId(), o.getName(), Component.text(o.getName(), NamedTextColor.WHITE),
                    Component.text("Clique pour inviter", NamedTextColor.GRAY)));
        }
        inv.setItem(31, Gui.item(Material.ARROW, "Retour", NamedTextColor.GRAY));
        p.openInventory(inv);
    }

    private void colors(Player p, String t) {
        Inventory inv = make(p, Kind.COLOR, 3, Component.text("Couleurs du tag"));
        inv.setItem(4, Gui.item(Material.WHITE_BANNER, teams.tagOf(t), teams.nameOf(t),
                Component.text("Clic gauche : couleur 1", NamedTextColor.GRAY),
                Component.text("Clic droit : couleur 2", NamedTextColor.GRAY)));
        int slot = 2;
        for (String[] c : COLORS) {
            if (slot == 9) slot = 11;
            if (slot == 16) slot = 20;
            net.kyori.adventure.text.format.TextColor tc = NamedTextColor.NAMES.value(c[1]);
            int rgb = tc.value();
            Component name = Ui.gradient(t, true, rgb, Ui.lighten(rgb, 0.7), rgb);
            inv.setItem(slot++, Gui.item(Material.valueOf(c[0]), name,
                    Component.text("Clic gauche : couleur 1", NamedTextColor.GRAY),
                    Component.text("Clic droit : couleur 2", NamedTextColor.GRAY)));
        }
        inv.setItem(22, Gui.item(Material.ARROW, "Retour", NamedTextColor.GRAY));
        p.openInventory(inv);
    }

    private ItemStack onOff(Material m, String label, boolean on, String hint) {
        return Gui.item(m, label + " : " + (on ? "oui" : "non"), on ? NamedTextColor.GREEN : NamedTextColor.GRAY, hint);
    }

    private void style(Player p, String t) {
        Inventory inv = make(p, Kind.STYLE, 3, Component.text("Style de " + t));
        inv.setItem(4, Gui.item(Material.WHITE_BANNER, teams.tagOf(t), teams.nameOf(t),
                Component.text("Aper\u00E7u", NamedTextColor.GRAY)));
        inv.setItem(10, onOff(Material.IRON_INGOT, "Gras", teams.flag(t, "bold", true), "Clique pour changer"));
        inv.setItem(11, onOff(Material.FEATHER, "Italique", teams.flag(t, "italic", false), "Clique pour changer"));
        inv.setItem(12, onOff(Material.STICK, "Soulign\u00E9", teams.flag(t, "underline", false), "Clique pour changer"));
        inv.setItem(13, onOff(Material.GLOWSTONE_DUST, "Brillance", teams.shineOf(t), "Reflet qui d\u00E9file"));
        String f = teams.fontOf(t).replace("minecraft:", "");
        inv.setItem(14, Gui.item(Material.ENCHANTED_BOOK, "Police : " + f, NamedTextColor.AQUA,
                "Clique pour changer", "default / uniform / illageralt / alt"));
        inv.setItem(15, Gui.item(Material.MAGENTA_DYE, "Couleurs du d\u00E9grad\u00E9", NamedTextColor.LIGHT_PURPLE, "Couleur 1 et 2 dans le m\u00EAme menu"));
        inv.setItem(16, Gui.item(Material.NAME_TAG, "Renommer la team", NamedTextColor.YELLOW, "\u00C9cris le nouveau nom dans le chat"));
        inv.setItem(17, Gui.item(Material.OAK_SIGN, "Changer le tag", NamedTextColor.YELLOW, "2 \u00E0 5 lettres, \u00E9cris-le dans le chat"));
        inv.setItem(22, Gui.item(Material.ARROW, "Retour", NamedTextColor.GRAY));
        p.openInventory(inv);
    }

    private void colors2(Player p, String t) {
        Inventory inv = make(p, Kind.COLOR2, 3, Component.text("Couleur 2 du tag"));
        int slot = 2;
        for (String[] c : COLORS) {
            if (slot == 9) slot = 11;
            if (slot == 16) slot = 20;
            int rgb = NamedTextColor.NAMES.value(c[1]).value();
            Component name = Ui.gradient(t, true, rgb, Ui.lighten(rgb, 0.7), rgb);
            inv.setItem(slot++, Gui.item(Material.valueOf(c[0]), name, Component.text("Clique pour choisir", NamedTextColor.GRAY)));
        }
        inv.setItem(22, Gui.item(Material.ARROW, "Retour", NamedTextColor.GRAY));
        p.openInventory(inv);
    }

    private void noTeam(Player p) {
        Inventory inv = make(p, Kind.NOTEAM, 3, Component.text("Team"));
        inv.setItem(11, Gui.item(Material.WHITE_BANNER, "Créer une team", NamedTextColor.GREEN,
                "Clique, écris le tag (2 à 5 lettres)", "puis le nom de la team"));
        inv.setItem(15, Gui.item(Material.BOOK, "Liste des teams", NamedTextColor.YELLOW, "Voir toutes les teams"));
        String inv0 = teams.pendingInvite(p.getUniqueId());
        if (inv0 != null) {
            inv.setItem(12, Gui.item(Material.LIME_DYE, Component.text("Accepter l'invitation ", NamedTextColor.GREEN).append(teams.tagOf(inv0))));
            inv.setItem(14, Gui.item(Material.RED_DYE, "Refuser l'invitation", NamedTextColor.RED));
        }
        p.openInventory(inv);
    }

    private void list(Player p) {
        Inventory inv = make(p, Kind.LIST, 4, Component.text("Teams du serveur"));
        int i = 0;
        for (String t : teams.allTags()) {
            if (i >= 27) break;
            inv.setItem(i++, Gui.item(Material.WHITE_BANNER, teams.tagOf(t),
                    Component.text(teams.displayName(t), teams.colorOf(t)),
                    Component.text(teams.membersOf(t).size() + " membres", NamedTextColor.GRAY)));
        }
        inv.setItem(31, Gui.item(Material.ARROW, "Retour", NamedTextColor.GRAY));
        p.openInventory(inv);
    }

    // ---------------------------------------------------------------- CLICS

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Holder) e.setCancelled(true);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Holder h)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (e.getClickedInventory() != e.getInventory()) return;
        ItemStack it = e.getCurrentItem();
        if (it == null || it.getType() == Material.AIR || it.getType() == Material.GRAY_STAINED_GLASS_PANE) return;
        int s = e.getSlot();
        UUID id = p.getUniqueId();
        String t = teams.teamOf(id);
        Gui.click(p);

        switch (h.kind) {
            case MAIN -> {
                if (t == null) return;
                switch (s) {
                    case 10 -> members(p, t);
                    case 11 -> {
                        if (teams.canManage(t, id)) invite(p);
                    }
                    case 12 -> {
                        teams.ffire(p);
                        main(p, t);
                    }
                    case 13 -> {
                        teams.toggleChat(id);
                        main(p, t);
                    }
                    case 14 -> {
                        if (teams.roleOf(t, id).equals("LEADER")) colors(p, t);
                    }
                    case 15 -> {
                        if (teams.roleOf(t, id).equals("LEADER")) style(p, t);
                    }
                    case 18 -> {
                        p.closeInventory();
                        teams.leave(p);
                    }
                    case 26 -> {
                        if (e.isShiftClick()) {
                            p.closeInventory();
                            teams.disband(p);
                        }
                    }
                    default -> {
                    }
                }
            }
            case MEMBERS -> {
                if (t == null) return;
                if (s == 31) {
                    main(p, t);
                    return;
                }
                String n = Gui.skullName(it);
                if (n == null) return;
                String[] a = {n};
                if (e.getClick() == ClickType.DROP) teams.owner(p, a);
                else if (e.isShiftClick()) teams.kick(p, a);
                else if (e.isRightClick()) teams.promote(p, false, a);
                else teams.promote(p, true, a);
                if (teams.teamOf(id) != null) members(p, teams.teamOf(id));
                else p.closeInventory();
            }
            case INVITE -> {
                if (s == 31) {
                    if (t != null) main(p, t);
                    return;
                }
                String n = Gui.skullName(it);
                if (n == null) return;
                teams.invite(p, new String[]{n});
                if (t != null) main(p, t);
            }
            case COLOR -> {
                if (t == null) return;
                if (s == 22) {
                    main(p, t);
                    return;
                }
                for (String[] c : COLORS) {
                    if (c[0].equals(it.getType().name())) {
                        if (e.isRightClick()) teams.color2(p, c[1]);
                        else teams.color(p, c[1]);
                        colors(p, t);
                        return;
                    }
                }
            }
            case STYLE -> {
                if (t == null) return;
                switch (s) {
                    case 10 -> teams.toggle(p, "bold");
                    case 11 -> teams.toggle(p, "italic");
                    case 12 -> teams.toggle(p, "underline");
                    case 13 -> teams.toggle(p, "shine");
                    case 14 -> teams.cycleFont(p);
                    case 15 -> {
                        colors(p, t);
                        return;
                    }
                    case 16 -> {
                        p.closeInventory();
                        prompt.put(id, "rename");
                        p.sendMessage(Ui.info("\u00C9cris le nouveau nom de la team dans le chat. \u00C9cris 'annuler' pour stopper."));
                        return;
                    }
                    case 17 -> {
                        p.closeInventory();
                        prompt.put(id, "retag");
                        p.sendMessage(Ui.info("\u00C9cris le nouveau tag (2 \u00E0 5 lettres) dans le chat. \u00C9cris 'annuler' pour stopper."));
                        return;
                    }
                    case 22 -> {
                        main(p, t);
                        return;
                    }
                    default -> {
                        return;
                    }
                }
                style(p, t);
            }
            case COLOR2 -> {
                if (t == null) return;
                if (s == 22) {
                    style(p, t);
                    return;
                }
                for (String[] c : COLORS) {
                    if (c[0].equals(it.getType().name())) {
                        teams.color2(p, c[1]);
                        colors2(p, t);
                        return;
                    }
                }
            }
            case NOTEAM -> {
                switch (s) {
                    case 11 -> {
                        p.closeInventory();
                        prompt.put(id, "create");
                        p.sendMessage(Ui.info("Écris le TAG de ta team dans le chat (2 à 5 lettres ou chiffres). Écris 'annuler' pour stopper."));
                    }
                    case 12 -> {
                        teams.accept(p);
                        open(p);
                    }
                    case 14 -> {
                        teams.deny(p);
                        open(p);
                    }
                    case 15 -> list(p);
                    default -> {
                    }
                }
            }
            case LIST -> {
                if (s == 31) open(p);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncChatEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        String what = prompt.remove(id);
        if (what == null) return;
        e.setCancelled(true);
        String msg = PlainTextComponentSerializer.plainText().serialize(e.message()).trim();
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (msg.equalsIgnoreCase("annuler")) {
                p.sendMessage(Ui.info("Annulé."));
                return;
            }
            if (what.equals("create")) {
                String tag = msg.split("\\s+")[0];
                String err = teams.tagError(tag);
                if (err != null) {
                    p.sendMessage(Ui.err(err));
                    return;
                }
                prompt.put(id, "name:" + tag);
                p.sendMessage(Ui.info("Tag " + tag.toUpperCase() + " valide. Écris maintenant le NOM de la team (24 caractères max)."));
                return;
            }
            if (what.startsWith("name:")) {
                teams.create(p, new String[]{what.substring(5), msg});
                open(p);
                return;
            }
            if (what.equals("rename")) teams.rename(p, msg);
            else if (what.equals("retag")) teams.retag(p, msg.split("\\s+")[0]);
            else teams.create(p, msg.split("\\s+"));
            open(p);
        });
    }
}
