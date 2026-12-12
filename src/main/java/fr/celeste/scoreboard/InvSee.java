package fr.celeste.scoreboard;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** /invsee : liste de tetes a cliquer, puis inventaire en direct (on peut prendre des objets). */
final class InvSee implements Listener {

    private static final TextColor SKY = TextColor.color(0x87CEEB);

    private static final class ListHolder implements InventoryHolder {
        Inventory inv;

        @Override
        public Inventory getInventory() {
            return inv;
        }
    }

    private final JavaPlugin plugin;
    private final RoleManager roles;
    private final Map<UUID, Long> webhookCd = new ConcurrentHashMap<>();

    InvSee(JavaPlugin plugin, RoleManager roles) {
        this.plugin = plugin;
        this.roles = roles;
    }

    void enable() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        ModCommands.put(new Cmd("invsee", false));
        ModCommands.put(new Cmd("inv", false));
        ModCommands.put(new Cmd("endersee", true));
        ModCommands.put(new Cmd("ender", true));
    }

    void disable() {
        Bukkit.getCommandMap().getKnownCommands().values().removeIf(c -> c instanceof Cmd);
    }

    final class Cmd extends Command {
        private final boolean ender;

        Cmd(String name, boolean ender) {
            super(name);
            this.ender = ender;
            setPermission("celeste.mod");
            setDescription("Voir l'inventaire d'un joueur");
        }

        @Override
        public boolean execute(CommandSender s, String label, String[] a) {
            if (!(s instanceof Player p)) {
                s.sendMessage(Component.text("Commande réservée aux joueurs.", NamedTextColor.RED));
                return true;
            }
            if (!allowed(p)) {
                p.sendMessage(Component.text("✦ Tu n'as pas la permission.", NamedTextColor.RED));
                return true;
            }
            if (a.length == 0) {
                if (ender) p.sendMessage(Component.text("✦ Usage : /" + label + " <joueur>", NamedTextColor.RED));
                else openList(p);
                return true;
            }
            open(p, Bukkit.getPlayerExact(a[0]), ender);
            return true;
        }

        @Override
        public List<String> tabComplete(CommandSender s, String alias, String[] a) {
            List<String> out = new ArrayList<>();
            if (a.length == 1) {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (p.getName().toLowerCase(Locale.ROOT).startsWith(a[0].toLowerCase(Locale.ROOT))) out.add(p.getName());
                }
            }
            return out;
        }
    }

    private boolean allowed(Player p) {
        return p.isOp() || p.hasPermission("celeste.mod");
    }

    private void openList(Player staff) {
        List<Player> list = new ArrayList<>(Bukkit.getOnlinePlayers());
        int size = Math.max(9, Math.min(54, ((list.size() + 8) / 9) * 9));
        ListHolder holder = new ListHolder();
        Inventory inv = Bukkit.createInventory(holder, size, Component.text("✦ Inventaires", SKY));
        holder.inv = inv;
        for (Player t : list) {
            if (inv.firstEmpty() == -1) break;
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            head.editMeta(SkullMeta.class, m -> {
                m.setOwningPlayer(t);
                m.displayName(Component.text(t.getName(), NamedTextColor.WHITE).decoration(TextDecoration.ITALIC, false));
            });
            inv.addItem(head);
        }
        staff.openInventory(inv);
    }

    private void open(Player staff, Player target, boolean ender) {
        if (target == null) {
            staff.sendMessage(Component.text("✦ Joueur hors ligne ou introuvable.", NamedTextColor.RED));
            return;
        }
        if (!staff.isOp() && !target.equals(staff)
                && roles.weightOf(staff.getUniqueId()) <= roles.weightOf(target.getUniqueId())) {
            staff.sendMessage(Component.text("✦ Tu ne peux pas ouvrir l'inventaire d'un joueur de rang égal ou supérieur.",
                    NamedTextColor.RED));
            return;
        }
        staff.openInventory(ender ? target.getEnderChest() : target.getInventory());
        staff.sendMessage(Component.text("✦ " + (ender ? "Ender chest" : "Inventaire") + " de " + target.getName(), SKY));
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player staff)) return;
        Inventory top = e.getView().getTopInventory();

        if (top.getHolder() instanceof ListHolder) {
            e.setCancelled(true);
            ItemStack it = e.getCurrentItem();
            if (e.getRawSlot() < top.getSize() && it != null && it.getType() == Material.PLAYER_HEAD
                    && it.getItemMeta() instanceof SkullMeta m && m.getOwningPlayer() != null) {
                Player t = Bukkit.getPlayer(m.getOwningPlayer().getUniqueId());
                Bukkit.getScheduler().runTask(plugin, () -> open(staff, t, false));
            }
            return;
        }

        if (top.getHolder() instanceof Player owner && !owner.equals(staff) && e.getRawSlot() < top.getSize()) {
            ItemStack it = e.getCurrentItem();
            if (it == null || it.getType().isAir()) return;
            String what = it.getAmount() + "x " + it.getType().name();
            plugin.getLogger().info("[invsee] " + staff.getName() + " manipule " + what + " chez " + owner.getName());
            long now = System.currentTimeMillis();
            Long last = webhookCd.get(staff.getUniqueId());
            if (last == null || now - last > 3000) {
                webhookCd.put(staff.getUniqueId(), now);
                Map<String, String> f = new LinkedHashMap<>();
                f.put("Staff", staff.getName());
                f.put("Joueur", owner.getName());
                f.put("Objet", what);
                Discord.send(plugin, Discord.url(plugin, "webhook-sanctions"), "📦 Invsee", 0x87CEEB, f);
            }
        }
    }

    /** Shift + clic droit sur un joueur, main vide. */
    @EventHandler
    public void onInteract(PlayerInteractAtEntityEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || !(e.getRightClicked() instanceof Player target)) return;
        Player staff = e.getPlayer();
        if (!staff.isSneaking() || !allowed(staff)) return;
        if (!staff.getInventory().getItemInMainHand().getType().isAir()) return;
        e.setCancelled(true);
        open(staff, target, false);
    }
}
