package fr.celeste.scoreboard;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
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

/** /staff : toute la moderation et l'administration en menus (coffres). */
final class StaffGui implements Listener, CommandExecutor {

    private enum Kind { MAIN, PLAYERS, ACTIONS, BANS, ROLES }

    private static final class Holder implements InventoryHolder {
        final Kind kind;
        final String target;
        Inventory inv;

        Holder(Kind k, String target) {
            this.kind = k;
            this.target = target;
        }

        @Override
        public Inventory getInventory() {
            return inv;
        }
    }

    /** Action en attente d'un texte dans le chat. */
    private record Pending(String kind, String target) {}

    private final JavaPlugin plugin;
    private final RoleManager roles;
    private final Core core;
    private final Store store;
    private final ReviveTotem totem;
    private final Map<UUID, Pending> pending = new ConcurrentHashMap<>();

    StaffGui(JavaPlugin plugin, RoleManager roles, Core core, Store store, ReviveTotem totem) {
        this.plugin = plugin;
        this.roles = roles;
        this.core = core;
        this.store = store;
        this.totem = totem;
    }

    void enable() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        if (plugin.getCommand("staff") != null) plugin.getCommand("staff").setExecutor(this);
    }

    private boolean isStaff(Player p) {
        return p.isOp() || p.hasPermission("celeste.helper");
    }

    private boolean isAdmin(Player p) {
        return p.isOp() || p.hasPermission("celeste.admin");
    }

    @Override
    public boolean onCommand(CommandSender s, Command c, String l, String[] a) {
        if (!(s instanceof Player p)) {
            s.sendMessage("Commande réservée aux joueurs.");
            return true;
        }
        if (!isStaff(p)) {
            p.sendMessage(Ui.err("Tu n'as pas la permission."));
            return true;
        }
        main(p);
        return true;
    }

    private Inventory make(Player p, Kind k, String target, int rows, String title) {
        Holder h = new Holder(k, target);
        Inventory inv = Bukkit.createInventory(h, rows * 9, Component.text(title));
        h.inv = inv;
        Gui.fill(inv);
        return inv;
    }

    private void main(Player p) {
        Inventory inv = make(p, Kind.MAIN, null, 3, "Menu staff");
        inv.setItem(10, Gui.item(Material.PLAYER_HEAD, "Joueurs", NamedTextColor.YELLOW, "Sanctions et actions sur un joueur"));
        inv.setItem(11, Gui.item(Material.IRON_BARS, "Joueurs bannis", NamedTextColor.RED, "Clique sur un joueur pour le débannir"));
        inv.setItem(12, Gui.item(Material.ENDER_EYE, core.isVanished(p) ? "Vanish : activé" : "Vanish : désactivé",
                NamedTextColor.AQUA, "Clique pour changer"));
        inv.setItem(13, Gui.item(Material.GRASS_BLOCK, "Mode de jeu : " + p.getGameMode().name().toLowerCase(),
                NamedTextColor.GREEN, "Clique pour alterner survie / créatif / spectateur"));
        inv.setItem(14, Gui.item(Material.GOLDEN_APPLE, "Se soigner", NamedTextColor.GOLD, "Vie et faim au maximum"));
        inv.setItem(15, Gui.item(Material.BELL, "Annonce", NamedTextColor.YELLOW, "Écrire un message pour tout le monde"));
        if (isAdmin(p)) {
            inv.setItem(16, Gui.item(Material.NAME_TAG, "Grades", NamedTextColor.LIGHT_PURPLE, "Changer le grade d'un joueur"));
            inv.setItem(21, Gui.item(Material.COMPARATOR, "Recharger", NamedTextColor.GRAY, "Config et grades"));
            inv.setItem(22, Gui.item(Material.NETHER_STAR, "Obtenir un Revive Totem", NamedTextColor.GOLD, "Pour toi"));
        }
        p.openInventory(inv);
    }

    private void players(Player p, Kind next) {
        Inventory inv = make(p, Kind.PLAYERS, next.name(), 4, next == Kind.ROLES ? "Grades : choisir un joueur" : "Choisir un joueur");
        int i = 0;
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (i >= 27) break;
            inv.setItem(i++, Gui.head(o.getUniqueId(), o.getName(), Component.text(o.getName(), NamedTextColor.WHITE),
                    roles.rankDisplay(o.getUniqueId())));
        }
        inv.setItem(31, Gui.item(Material.ARROW, "Retour", NamedTextColor.GRAY));
        p.openInventory(inv);
    }

    private void actions(Player p, String target) {
        Inventory inv = make(p, Kind.ACTIONS, target, 3, "Actions : " + target);
        inv.setItem(9, Gui.item(Material.PAPER, "Avertir", NamedTextColor.YELLOW, "Raison dans le chat"));
        inv.setItem(10, Gui.item(Material.LEATHER_BOOTS, "Expulser", NamedTextColor.GOLD, "Raison dans le chat"));
        inv.setItem(11, Gui.item(Material.CLOCK, "Muet 1 heure", NamedTextColor.RED, "Raison dans le chat"));
        inv.setItem(12, Gui.item(Material.CLOCK, "Muet 1 jour", NamedTextColor.RED, "Raison dans le chat"));
        inv.setItem(13, Gui.item(Material.BARRIER, "Bannir 1 jour", NamedTextColor.DARK_RED, "Raison dans le chat"));
        inv.setItem(14, Gui.item(Material.BARRIER, "Bannir 7 jours", NamedTextColor.DARK_RED, "Raison dans le chat"));
        inv.setItem(15, Gui.item(Material.TNT, "Bannir définitivement", NamedTextColor.DARK_RED, "Raison dans le chat"));
        inv.setItem(16, Gui.item(Material.PACKED_ICE, "Geler / dégeler", NamedTextColor.AQUA, "Clique pour changer"));
        inv.setItem(20, Gui.item(Material.CHEST, "Inventaire", NamedTextColor.GREEN, "Ouvrir son inventaire"));
        inv.setItem(21, Gui.item(Material.ENDER_CHEST, "Ender chest", NamedTextColor.DARK_PURPLE, "Ouvrir son ender chest"));
        inv.setItem(22, Gui.item(Material.BOOK, "Historique", NamedTextColor.WHITE, "Sanctions passées"));
        inv.setItem(23, Gui.item(Material.SPYGLASS, "Vérifier", NamedTextColor.WHITE, "Infos et comptes liés"));
        inv.setItem(26, Gui.item(Material.ARROW, "Retour", NamedTextColor.GRAY));
        p.openInventory(inv);
    }

    private void bans(Player p) {
        Inventory inv = make(p, Kind.BANS, null, 4, "Joueurs bannis");
        int i = 0;
        for (Store.Rec r : store.live("BAN")) {
            if (i >= 27) break;
            String when = r.expires == 0 ? "définitif" : Store.formatDuration(r.expires - System.currentTimeMillis()) + " restant";
            inv.setItem(i++, Gui.head(r.target, r.targetName, Component.text(r.targetName, NamedTextColor.WHITE),
                    Component.text("Raison : " + r.reason, NamedTextColor.GRAY),
                    Component.text("Durée : " + when, NamedTextColor.GRAY),
                    Component.text("Clique pour débannir", NamedTextColor.GREEN)));
        }
        inv.setItem(31, Gui.item(Material.ARROW, "Retour", NamedTextColor.GRAY));
        p.openInventory(inv);
    }

    private void rolesMenu(Player p, String target) {
        Inventory inv = make(p, Kind.ROLES, target, 3, "Grade de " + target);
        int i = 0;
        for (RoleManager.Role r : roles.all()) {
            if (i >= 18) break;
            inv.setItem(i++, Gui.item(Material.NAME_TAG, roles.display(r), Component.text("Poids : " + r.weight(), NamedTextColor.GRAY),
                    Component.text("Clique pour donner ce grade", NamedTextColor.GREEN)));
        }
        inv.setItem(26, Gui.item(Material.ARROW, "Retour", NamedTextColor.GRAY));
        p.openInventory(inv);
    }

    // ---------------------------------------------------------------- CLICS

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Holder) e.setCancelled(true);
    }

    private void ask(Player p, String kind, String target, String what) {
        p.closeInventory();
        pending.put(p.getUniqueId(), new Pending(kind, target));
        p.sendMessage(Ui.info(what + " Écris 'annuler' pour stopper."));
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Holder h)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || e.getClickedInventory() != e.getInventory()) return;
        if (!isStaff(p)) {
            p.closeInventory();
            return;
        }
        ItemStack it = e.getCurrentItem();
        if (it == null || it.getType() == Material.AIR || it.getType() == Material.GRAY_STAINED_GLASS_PANE) return;
        int s = e.getSlot();
        Gui.click(p);

        switch (h.kind) {
            case MAIN -> {
                switch (s) {
                    case 10 -> players(p, Kind.ACTIONS);
                    case 11 -> bans(p);
                    case 12 -> {
                        core.toggleVanish(p);
                        main(p);
                    }
                    case 13 -> {
                        GameMode g = p.getGameMode();
                        p.setGameMode(g == GameMode.SURVIVAL ? GameMode.CREATIVE
                                : g == GameMode.CREATIVE ? GameMode.SPECTATOR : GameMode.SURVIVAL);
                        main(p);
                    }
                    case 14 -> {
                        p.setHealth(p.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue());
                        p.setFoodLevel(20);
                        p.setSaturation(20f);
                        p.sendMessage(Ui.ok("Tu es soigné."));
                    }
                    case 15 -> ask(p, "announce", null, "Écris ton annonce dans le chat.");
                    case 16 -> {
                        if (isAdmin(p)) players(p, Kind.ROLES);
                    }
                    case 21 -> {
                        if (isAdmin(p)) {
                            plugin.reloadConfig();
                            roles.load();
                            p.sendMessage(Ui.ok("Config et grades rechargés."));
                        }
                    }
                    case 22 -> {
                        if (isAdmin(p)) p.getInventory().addItem(totem.create());
                    }
                    default -> {
                    }
                }
            }
            case PLAYERS -> {
                if (s == 31) {
                    main(p);
                    return;
                }
                String n = Gui.skullName(it);
                if (n == null) return;
                if (h.target.equals(Kind.ROLES.name())) {
                    if (isAdmin(p)) rolesMenu(p, n);
                } else actions(p, n);
            }
            case ACTIONS -> {
                String t = h.target;
                if (t.equalsIgnoreCase(p.getName()) && s >= 9 && s <= 16) {
                    p.sendMessage(Ui.err("Tu ne peux pas te sanctionner toi-m\u00EAme."));
                    return;
                }
                switch (s) {
                    case 9 -> ask(p, "warn", t, "Écris la raison de l'avertissement.");
                    case 10 -> ask(p, "kick", t, "Écris la raison de l'expulsion.");
                    case 11 -> ask(p, "tempmute 1h", t, "Écris la raison du mute (1 heure).");
                    case 12 -> ask(p, "tempmute 1d", t, "Écris la raison du mute (1 jour).");
                    case 13 -> ask(p, "tempban 1d", t, "Écris la raison du ban (1 jour).");
                    case 14 -> ask(p, "tempban 7d", t, "Écris la raison du ban (7 jours).");
                    case 15 -> ask(p, "ban", t, "Écris la raison du ban définitif.");
                    case 16 -> {
                        Player o = Bukkit.getPlayerExact(t);
                        UUID id = o != null ? o.getUniqueId() : store.find(t);
                        boolean frozen = id != null && store.isFrozen(id);
                        Bukkit.dispatchCommand(p, (frozen ? "unfreeze " : "freeze ") + t);
                    }
                    case 20 -> {
                        p.closeInventory();
                        Bukkit.dispatchCommand(p, "invsee " + t);
                    }
                    case 21 -> {
                        p.closeInventory();
                        Bukkit.dispatchCommand(p, "endersee " + t);
                    }
                    case 22 -> {
                        p.closeInventory();
                        Bukkit.dispatchCommand(p, "history " + t);
                    }
                    case 23 -> {
                        p.closeInventory();
                        Bukkit.dispatchCommand(p, "check " + t);
                    }
                    case 26 -> players(p, Kind.ACTIONS);
                    default -> {
                    }
                }
            }
            case BANS -> {
                if (s == 31) {
                    main(p);
                    return;
                }
                String n = Gui.skullName(it);
                if (n == null) return;
                Bukkit.dispatchCommand(p, "unban " + n);
                bans(p);
            }
            case ROLES -> {
                if (s == 26) {
                    players(p, Kind.ROLES);
                    return;
                }
                if (!isAdmin(p)) return;
                RoleManager.Role r = null;
                int i = 0;
                for (RoleManager.Role x : roles.all()) {
                    if (i++ == s) r = x;
                }
                if (r == null) return;
                UUID tid = Bukkit.getPlayerExact(h.target) != null ? Bukkit.getPlayerExact(h.target).getUniqueId() : store.find(h.target);
                if (tid == null) {
                    p.sendMessage(Ui.err("Joueur introuvable."));
                    return;
                }
                if (!p.isOp()) {
                    int mine = roles.weightOf(p.getUniqueId());
                    if (r.weight() >= mine || roles.weightOf(tid) >= mine) {
                        p.sendMessage(Ui.err("Tu ne peux pas donner ou changer un grade égal ou supérieur au tien."));
                        return;
                    }
                }
                roles.setRole(tid, r.id());
                p.sendMessage(Ui.ok(h.target + " est maintenant " + r.name() + "."));
                rolesMenu(p, h.target);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncChatEvent e) {
        Pending pe = pending.remove(e.getPlayer().getUniqueId());
        if (pe == null) return;
        e.setCancelled(true);
        String msg = PlainTextComponentSerializer.plainText().serialize(e.message()).trim();
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (msg.isEmpty() || msg.equalsIgnoreCase("annuler")) {
                p.sendMessage(Ui.info("Annulé."));
                return;
            }
            if (!isStaff(p)) return;
            if (pe.kind().equals("announce")) {
                Bukkit.broadcast(Component.text("✦ ", Ui.SKY).append(Component.text(msg, NamedTextColor.WHITE)));
            } else {
                Bukkit.dispatchCommand(p, pe.kind() + " " + pe.target() + " " + msg);
            }
        });
    }
}
