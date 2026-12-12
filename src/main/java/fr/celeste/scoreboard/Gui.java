package fr.celeste.scoreboard;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Petits outils communs aux menus en coffre. */
final class Gui {

    private Gui() {
    }

    static Component plain(String s, NamedTextColor c) {
        return Component.text(s, c).decoration(TextDecoration.ITALIC, false);
    }

    static ItemStack item(Material m, Component name, Component... lore) {
        ItemStack it = new ItemStack(m);
        it.editMeta(meta -> {
            meta.displayName(name.decoration(TextDecoration.ITALIC, false));
            if (lore.length > 0) {
                List<Component> l = new ArrayList<>();
                for (Component c : lore) l.add(c.decoration(TextDecoration.ITALIC, false));
                meta.lore(l);
            }
        });
        return it;
    }

    static ItemStack item(Material m, String name, NamedTextColor c, String... lore) {
        Component[] l = new Component[lore.length];
        for (int i = 0; i < lore.length; i++) l[i] = Component.text(lore[i], NamedTextColor.GRAY);
        return item(m, Component.text(name, c), l);
    }

    static ItemStack head(UUID id, String name, Component title, Component... lore) {
        ItemStack it = item(Material.PLAYER_HEAD, title, lore);
        it.editMeta(SkullMeta.class, m -> {
            OfflinePlayer op = org.bukkit.Bukkit.getOfflinePlayer(id);
            m.setOwningPlayer(op);
        });
        return it;
    }

    static ItemStack filler() {
        return item(Material.GRAY_STAINED_GLASS_PANE, Component.text(" "));
    }

    static void fill(org.bukkit.inventory.Inventory inv) {
        for (int i = 0; i < inv.getSize(); i++) inv.setItem(i, filler());
    }

    /** Nom du joueur lu sur une tete (tete creee par head()). */
    static String skullName(ItemStack it) {
        if (it == null || !(it.getItemMeta() instanceof SkullMeta m) || m.getOwningPlayer() == null) return null;
        return m.getOwningPlayer().getName();
    }

    static void click(Player p) {
        p.playSound(p.getLocation(), org.bukkit.Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
    }
}
