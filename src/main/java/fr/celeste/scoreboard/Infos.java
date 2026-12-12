package fr.celeste.scoreboard;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Statistic;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** /discord (lien cliquable et copiable) et /stats (menu en coffre avec plein de statistiques). */
final class Infos implements Listener, CommandExecutor, TabCompleter {

    private static final class Holder implements InventoryHolder {
        Inventory inv;

        @Override
        public Inventory getInventory() {
            return inv;
        }
    }

    private final JavaPlugin plugin;
    private final RoleManager roles;
    private final Stats stats;
    private final Teams teams;

    Infos(JavaPlugin plugin, RoleManager roles, Stats stats, Teams teams) {
        this.plugin = plugin;
        this.roles = roles;
        this.stats = stats;
        this.teams = teams;
    }

    void enable() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        for (String n : List.of("discord", "stats")) {
            var c = plugin.getCommand(n);
            if (c != null) {
                c.setExecutor(this);
                c.setTabCompleter(this);
            }
        }
    }

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        if (c.getName().equalsIgnoreCase("discord")) {
            String raw = plugin.getConfig().getString("discord", "discord.gg/P7R2bSMwzW");
            String url = raw.startsWith("http") ? raw : "https://" + raw;
            s.sendMessage(Component.text("✦ Discord » ", Ui.SKY)
                    .append(Component.text(raw, NamedTextColor.WHITE)
                            .clickEvent(ClickEvent.openUrl(url))
                            .hoverEvent(HoverEvent.showText(Component.text("Clique pour ouvrir", NamedTextColor.GRAY))))
                    .append(Component.text("  [Copier]", NamedTextColor.GREEN)
                            .clickEvent(ClickEvent.copyToClipboard(url))
                            .hoverEvent(HoverEvent.showText(Component.text("Clique pour copier le lien", NamedTextColor.GRAY)))));
            return true;
        }
        if (!(s instanceof Player p)) {
            s.sendMessage("Commande réservée aux joueurs.");
            return true;
        }
        Player target = p;
        if (a.length > 0) {
            target = Bukkit.getPlayerExact(a[0]);
            if (target == null || !p.canSee(target)) {
                p.sendMessage(Ui.err("Joueur introuvable ou hors ligne."));
                return true;
            }
        }
        open(p, target);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String l, String[] a) {
        List<String> out = new ArrayList<>();
        if (!c.getName().equalsIgnoreCase("stats") || a.length != 1) return out;
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (o.getName().toLowerCase(Locale.ROOT).startsWith(a[0].toLowerCase(Locale.ROOT))) out.add(o.getName());
        }
        return out;
    }

    private static String time(long secs) {
        long d = secs / 86400, h = (secs % 86400) / 3600, m = (secs % 3600) / 60;
        return d > 0 ? d + "j " + h + "h " + m + "m" : h + "h " + m + "m";
    }

    private long blocksMined(Player t) {
        long total = 0;
        for (Material m : Material.values()) {
            if (!m.isBlock() || m.isLegacy()) continue;
            try {
                total += t.getStatistic(Statistic.MINE_BLOCK, m);
            } catch (IllegalArgumentException ignored) {
            }
        }
        return total;
    }

    private static Component v(String s) {
        return Component.text(s, NamedTextColor.WHITE);
    }

    private void open(Player viewer, Player t) {
        UUID id = t.getUniqueId();
        Holder h = new Holder();
        Inventory inv = Bukkit.createInventory(h, 36, Component.text("Stats de " + t.getName()));
        h.inv = inv;
        Gui.fill(inv);

        Component team = teams.teamOf(id) == null ? Component.text("aucune", NamedTextColor.DARK_GRAY) : teams.fullName(id);
        inv.setItem(4, Gui.head(id, t.getName(), Component.text(t.getName(), NamedTextColor.WHITE),
                Component.text("Grade : ", NamedTextColor.GRAY).append(roles.rankDisplay(id)),
                Component.text("Team : ", NamedTextColor.GRAY).append(team)));

        int kills = stats.get(id, "kills"), deaths = stats.get(id, "deaths"), streak = stats.get(id, "streak");
        String kd = String.format(Locale.ROOT, "%.2f", deaths == 0 ? (double) kills : (double) kills / deaths);
        long walk = t.getStatistic(Statistic.WALK_ONE_CM) + t.getStatistic(Statistic.SPRINT_ONE_CM);

        inv.setItem(10, Gui.item(Material.DIAMOND_SWORD, Component.text("Kills joueurs", NamedTextColor.RED), v(String.valueOf(kills))));
        inv.setItem(11, Gui.item(Material.SKELETON_SKULL, Component.text("Morts", NamedTextColor.DARK_RED), v(String.valueOf(deaths))));
        inv.setItem(12, Gui.item(Material.BLAZE_POWDER, Component.text("Série de kills", NamedTextColor.GOLD), v(String.valueOf(streak))));
        inv.setItem(13, Gui.item(Material.COMPARATOR, Component.text("Ratio K/D", NamedTextColor.YELLOW), v(kd)));
        inv.setItem(14, Gui.item(Material.CLOCK, Component.text("Temps de jeu", NamedTextColor.YELLOW),
                v(time(t.getStatistic(Statistic.PLAY_ONE_MINUTE) / 20L))));
        inv.setItem(15, Gui.item(Material.ROTTEN_FLESH, Component.text("Monstres tués", NamedTextColor.GREEN),
                v(String.valueOf(t.getStatistic(Statistic.MOB_KILLS)))));
        inv.setItem(16, Gui.item(Material.IRON_SWORD, Component.text("Dégâts infligés", NamedTextColor.RED),
                v((t.getStatistic(Statistic.DAMAGE_DEALT) / 20) + " cœurs")));

        inv.setItem(19, Gui.item(Material.SHIELD, Component.text("Dégâts subis", NamedTextColor.GRAY),
                v((t.getStatistic(Statistic.DAMAGE_TAKEN) / 20) + " cœurs")));
        inv.setItem(20, Gui.item(Material.DIAMOND_PICKAXE, Component.text("Blocs minés", NamedTextColor.AQUA), v(String.valueOf(blocksMined(t)))));
        inv.setItem(21, Gui.item(Material.LEATHER_BOOTS, Component.text("Distance à pied", NamedTextColor.WHITE),
                v(String.format(Locale.ROOT, "%.1f km", walk / 100000.0))));
        inv.setItem(22, Gui.item(Material.RABBIT_FOOT, Component.text("Sauts", NamedTextColor.GREEN), v(String.valueOf(t.getStatistic(Statistic.JUMP)))));
        inv.setItem(23, Gui.item(Material.FISHING_ROD, Component.text("Poissons pêchés", NamedTextColor.BLUE),
                v(String.valueOf(t.getStatistic(Statistic.FISH_CAUGHT)))));
        inv.setItem(24, Gui.item(Material.WHEAT, Component.text("Animaux reproduits", NamedTextColor.GREEN),
                v(String.valueOf(t.getStatistic(Statistic.ANIMALS_BRED)))));
        inv.setItem(25, Gui.item(Material.EMERALD, Component.text("Échanges villageois", NamedTextColor.DARK_GREEN),
                v(String.valueOf(t.getStatistic(Statistic.TRADED_WITH_VILLAGER)))));
        viewer.openInventory(inv);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (e.getInventory().getHolder() instanceof Holder) e.setCancelled(true);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Holder) e.setCancelled(true);
    }
}
