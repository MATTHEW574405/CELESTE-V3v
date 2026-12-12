package fr.celeste.scoreboard;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Verifications de combat et de blocs : reach, killaura, autoclicker, fastplace, nuker, scaffold. */
final class AcCombat implements Listener {

    private static final class St {
        long lastHit;
        UUID lastTarget;
        int multi, scaffold;
        final Deque<Long> swings = new ArrayDeque<>();
        final Deque<Long> places = new ArrayDeque<>();
        final Deque<Long> breaks = new ArrayDeque<>();
        final List<Long> clicks = new ArrayList<>();
    }

    private final JavaPlugin plugin;
    private final AntiCheat ac;
    private final Map<UUID, St> states = new ConcurrentHashMap<>();

    AcCombat(JavaPlugin plugin, AntiCheat ac) {
        this.plugin = plugin;
        this.ac = ac;
    }

    void enable() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    private St st(Player p) {
        return states.computeIfAbsent(p.getUniqueId(), k -> new St());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        states.remove(e.getPlayer().getUniqueId());
    }

    /** Garde les evenements des dernieres 1000 ms et renvoie leur nombre. */
    private int count(Deque<Long> q, long now) {
        q.addLast(now);
        while (!q.isEmpty() && now - q.peekFirst() > 1000) q.pollFirst();
        return q.size();
    }

    // ================================================================= COUPS

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p) || e.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK) return;
        if (ac.exemptAll(p)) return;

        Entity target = e.getEntity();
        St s = st(p);
        long now = System.currentTimeMillis();
        boolean cancel = false;

        BoundingBox bb = target.getBoundingBox();
        Location eye = p.getEyeLocation();

        // REACH (les lances ont une portee plus longue : ignorees)
        boolean spear = p.getInventory().getItemInMainHand().getType().name().endsWith("_SPEAR");
        double cx = Math.max(bb.getMinX(), Math.min(eye.getX(), bb.getMaxX()));
        double cy = Math.max(bb.getMinY(), Math.min(eye.getY(), bb.getMaxY()));
        double cz = Math.max(bb.getMinZ(), Math.min(eye.getZ(), bb.getMaxZ()));
        double dist = Math.sqrt(Math.pow(eye.getX() - cx, 2) + Math.pow(eye.getY() - cy, 2) + Math.pow(eye.getZ() - cz, 2));
        double max = 3.45 + Math.min(0.6, p.getPing() / 300.0);
        if (!spear && dist > max) {
            ac.flag(p, "reach", String.format("%.2f blocs (max %.2f)", dist, max), 2);
            cancel = true;
        }

        // KILLAURA : coup donne en regardant ailleurs
        Vector toTarget = bb.getCenter().subtract(eye.toVector());
        if (toTarget.lengthSquared() > 1.44) {
            double angle = eye.getDirection().angle(toTarget);
            if (angle > 1.9) {
                ac.flag(p, "killaura", String.format("angle de %.0f°", Math.toDegrees(angle)), 2.5);
                cancel = true;
            }
        }

        // KILLAURA : deux cibles differentes en moins de 45 ms
        if (s.lastTarget != null && !s.lastTarget.equals(target.getUniqueId()) && now - s.lastHit < 45) s.multi++;
        else if (now - s.lastHit > 1000) s.multi = 0;
        s.lastHit = now;
        s.lastTarget = target.getUniqueId();
        if (s.multi >= 2) {
            ac.flag(p, "killaura", "plusieurs cibles dans le même tick", 3);
            s.multi = 0;
            cancel = true;
        }

        if (cancel && ac.cancelHits()) e.setCancelled(true);
    }

    // ============================================================= AUTOCLICK

    @EventHandler
    public void onSwing(PlayerAnimationEvent e) {
        Player p = e.getPlayer();
        if (ac.exemptAll(p)) return;
        St s = st(p);
        long now = System.currentTimeMillis();

        int cps = count(s.swings, now);
        if (cps > 22) ac.flag(p, "autoclicker", cps + " clics/seconde", 1.5);

        s.clicks.add(now);
        if (s.clicks.size() > 21) s.clicks.remove(0);
        if (s.clicks.size() == 21) {
            double sum = 0;
            double[] iv = new double[20];
            for (int i = 0; i < 20; i++) {
                iv[i] = s.clicks.get(i + 1) - s.clicks.get(i);
                sum += iv[i];
            }
            double mean = sum / 20;
            double var = 0;
            for (double v : iv) var += (v - mean) * (v - mean);
            double sd = Math.sqrt(var / 20);
            if (mean < 140 && sd < 2.5) {
                ac.flag(p, "autoclicker", String.format("rythme trop régulier (écart %.1f ms)", sd), 2);
                s.clicks.clear();
            }
        }
    }

    // =================================================================== BLOCS

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Player p = e.getPlayer();
        if (ac.exemptAll(p)) return;
        St s = st(p);
        long now = System.currentTimeMillis();

        if (e.getBlock().getType().getHardness() > 0.5f) {
            int n = count(s.breaks, now);
            if (n > 12) ac.flag(p, "nuker", n + " blocs/seconde", 2);
        }
        double d = eye(p).distance(e.getBlock().getLocation().add(0.5, 0.5, 0.5));
        if (d > 6.3) {
            ac.flag(p, "blockreach", String.format("casse à %.1f blocs", d), 2);
            if (ac.cancelHits()) e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        Player p = e.getPlayer();
        if (ac.exemptAll(p)) return;
        St s = st(p);
        long now = System.currentTimeMillis();

        int n = count(s.places, now);
        if (n > 14) ac.flag(p, "fastplace", n + " blocs/seconde", 2);

        double d = eye(p).distance(e.getBlockPlaced().getLocation().add(0.5, 0.5, 0.5));
        if (d > 6.3) {
            ac.flag(p, "blockreach", String.format("pose à %.1f blocs", d), 2);
            if (ac.cancelHits()) e.setCancelled(true);
        }

        // SCAFFOLD : pose contre un bloc que le joueur ne regarde pas
        if (!p.isInsideVehicle()) {
            RayTraceResult r = p.rayTraceBlocks(6.0);
            boolean looking = r != null && r.getHitBlock() != null && r.getHitBlock().equals(e.getBlockAgainst());
            if (!looking) s.scaffold++;
            else if (s.scaffold > 0) s.scaffold--;
            if (s.scaffold >= 4) {
                ac.flag(p, "scaffold", "pose sans regarder le bloc", 2);
                s.scaffold = 2;
            }
        }
    }

    private Location eye(Player p) {
        return p.getEyeLocation();
    }
}
