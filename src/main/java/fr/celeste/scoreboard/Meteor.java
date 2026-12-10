package fr.celeste.scoreboard;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.concurrent.ThreadLocalRandom;

/** Twist : une etoile filante tombe regulierement, le premier qui la touche gagne des etoiles. */
final class Meteor implements Listener, CommandExecutor {

    private static final TextColor GOLD = TextColor.color(0xFFD60A);

    private final JavaPlugin plugin;
    private final Stats stats;
    private Location loc;
    private BlockData old;
    private BukkitTask expiry;

    Meteor(JavaPlugin plugin, Stats stats) {
        this.plugin = plugin;
        this.stats = stats;
    }

    void enable() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        if (plugin.getCommand("meteor") != null) plugin.getCommand("meteor").setExecutor(this);
        long period = Math.max(1, plugin.getConfig().getInt("meteor-minutes", 30)) * 1200L;
        Bukkit.getScheduler().runTaskTimer(plugin, this::spawn, period, period);
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (loc == null || loc.getWorld() == null) return;
            loc.getWorld().spawnParticle(Particle.END_ROD, loc.clone().add(0.5, 1.5, 0.5), 12, 0.3, 0.8, 0.3, 0.02);
        }, 10L, 10L);
    }

    void disable() {
        restore();
    }

    private void restore() {
        if (loc != null && old != null) loc.getBlock().setBlockData(old);
        if (expiry != null) expiry.cancel();
        expiry = null;
        loc = null;
        old = null;
    }

    void spawn() {
        if (loc != null || Bukkit.getOnlinePlayers().isEmpty()) return;
        World w = Bukkit.getWorlds().get(0);
        int r = plugin.getConfig().getInt("meteor-radius", 800);
        Location c = w.getSpawnLocation();
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        for (int i = 0; i < 20; i++) {
            int x = c.getBlockX() + rnd.nextInt(-r, r + 1);
            int z = c.getBlockZ() + rnd.nextInt(-r, r + 1);
            int y = w.getHighestBlockYAt(x, z);
            Block b = w.getBlockAt(x, y, z);
            Material m = b.getType();
            if (!m.isSolid() || m == Material.MAGMA_BLOCK || m == Material.CACTUS) continue;
            if (!w.getWorldBorder().isInside(b.getLocation())) continue;
            old = b.getBlockData();
            b.setType(Material.SEA_LANTERN);
            loc = b.getLocation();
            Bukkit.broadcast(Component.text("☄ Une étoile filante est tombée vers X " + x + " Z " + z
                    + " ! Le premier qui fait clic droit dessus gagne des étoiles (10 min).", GOLD));
            expiry = Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (loc != null) {
                    restore();
                    Bukkit.broadcast(Component.text("☄ L'étoile filante s'est éteinte.", NamedTextColor.GRAY));
                }
            }, 12000L);
            return;
        }
    }

    private boolean isMeteor(Block b) {
        return loc != null && b.getLocation().equals(loc);
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getHand() != EquipmentSlot.HAND) return;
        Block b = e.getClickedBlock();
        if (b == null || !isMeteor(b)) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        int reward = ThreadLocalRandom.current().nextInt(100, 251);
        stats.add(p.getUniqueId(), "stars", reward);
        ItemStack dia = new ItemStack(Material.DIAMOND, 3);
        for (ItemStack left : p.getInventory().addItem(dia).values()) {
            p.getWorld().dropItemNaturally(p.getLocation(), left);
        }
        restore();
        Bukkit.broadcast(Component.text("☄ " + p.getName() + " a récupéré l'étoile filante (+" + reward
                + " ✦ et 3 diamants) !", GOLD));
    }

    @EventHandler
    public void onBreak(BlockBreakEvent e) {
        if (isMeteor(e.getBlock())) e.setCancelled(true);
    }

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        boolean admin = !(s instanceof Player p) || p.isOp() || p.hasPermission("celeste.admin");
        if (a.length > 0 && a[0].equalsIgnoreCase("start") && admin) {
            if (loc != null) s.sendMessage(Component.text("✦ Une étoile est déjà tombée.", NamedTextColor.RED));
            else spawn();
            return true;
        }
        if (loc == null) s.sendMessage(Component.text("✦ Aucune étoile filante en ce moment.", NamedTextColor.GRAY));
        else s.sendMessage(Component.text("☄ Étoile filante vers X " + loc.getBlockX() + " Z " + loc.getBlockZ(), GOLD));
        return true;
    }
}
