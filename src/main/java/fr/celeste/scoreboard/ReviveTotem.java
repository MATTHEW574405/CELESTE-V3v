package fr.celeste.scoreboard;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.UUID;

/** Revive Totem : 4 lingots de netherite + 4 blocs de diamant + 1 trident. Clic droit = ressusciter un mort. */
final class ReviveTotem implements Listener {

    private static final class Holder implements InventoryHolder {
        Inventory inv;

        @Override
        public Inventory getInventory() {
            return inv;
        }
    }

    private final JavaPlugin plugin;
    private final Store store;
    private final NamespacedKey key;
    private final NamespacedKey recipeKey;

    ReviveTotem(JavaPlugin plugin, Store store) {
        this.plugin = plugin;
        this.store = store;
        this.key = new NamespacedKey(plugin, "revive_totem");
        this.recipeKey = new NamespacedKey(plugin, "revive_totem_recipe");
    }

    void enable() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        ShapedRecipe r = new ShapedRecipe(recipeKey, create());
        r.shape("NDN", "DTD", "NDN");
        r.setIngredient('N', Material.NETHERITE_INGOT);
        r.setIngredient('D', Material.DIAMOND_BLOCK);
        r.setIngredient('T', Material.TRIDENT);
        Bukkit.removeRecipe(recipeKey);
        Bukkit.addRecipe(r);
        for (Player p : Bukkit.getOnlinePlayers()) p.discoverRecipe(recipeKey);
    }

    void disable() {
        Bukkit.removeRecipe(recipeKey);
    }

    /** Ressemble a un totem d'immortalite, mais n'en a pas l'effet (base : etoile du Nether). */
    ItemStack create() {
        ItemStack it = new ItemStack(Material.NETHER_STAR);
        it.editMeta(m -> {
            m.displayName(Ui.gradient("Revive Totem", true, 0xFFD54F, 0xFFF3B0, 0xFFB300)
                    .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
            m.lore(List.of(
                    Gui.plain("Clic droit : choisir un joueur mort", NamedTextColor.GRAY),
                    Gui.plain("pour le ressusciter.", NamedTextColor.GRAY)));
            m.setItemModel(NamespacedKey.minecraft("totem_of_undying"));
            m.setEnchantmentGlintOverride(true);
            m.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
        });
        return it;
    }

    boolean isTotem(ItemStack it) {
        return it != null && it.getType() == Material.NETHER_STAR && it.hasItemMeta()
                && it.getItemMeta().getPersistentDataContainer().has(key, PersistentDataType.BYTE);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        e.getPlayer().discoverRecipe(recipeKey);
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player p = e.getPlayer();
        if (!isTotem(p.getInventory().getItemInMainHand())) return;
        e.setCancelled(true);
        open(p);
    }

    private void open(Player p) {
        List<Store.Rec> dead = store.deadList();
        Holder h = new Holder();
        Inventory inv = Bukkit.createInventory(h, 54, Component.text("Revive Totem - joueurs morts"));
        h.inv = inv;
        int i = 0;
        for (Store.Rec r : dead) {
            if (i >= 54) break;
            inv.setItem(i++, Gui.head(r.target, r.targetName, Component.text(r.targetName, NamedTextColor.WHITE),
                    Component.text("Mort le " + Store.formatDate(r.created), NamedTextColor.GRAY),
                    Component.text("Clique pour le ressusciter", NamedTextColor.GREEN)));
        }
        if (dead.isEmpty()) p.sendMessage(Ui.info("Personne n'est mort pour le moment."));
        p.openInventory(inv);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Holder) e.setCancelled(true);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Holder)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || e.getClickedInventory() != e.getInventory()) return;
        String name = Gui.skullName(e.getCurrentItem());
        if (name == null) return;
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (!isTotem(hand)) {
            p.closeInventory();
            return;
        }
        UUID target = null;
        for (Store.Rec r : store.deadList()) {
            if (r.targetName.equalsIgnoreCase(name)) target = r.target;
        }
        if (target == null) {
            p.sendMessage(Ui.err("Ce joueur n'est plus mort."));
            p.closeInventory();
            return;
        }
        store.revokeDeath(target, p.getName());
        hand.setAmount(hand.getAmount() - 1);
        p.closeInventory();
        Bukkit.broadcast(Component.text(name + " a été ressuscité par " + p.getName() + " !", NamedTextColor.GOLD));
        for (Player o : Bukkit.getOnlinePlayers()) o.playSound(o.getLocation(), Sound.ITEM_TOTEM_USE, 1f, 1f);
        p.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, p.getLocation().add(0, 1, 0), 60, 0.5, 1, 0.5, 0.3);
    }
}
