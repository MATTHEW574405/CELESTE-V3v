package fr.celeste.scoreboard;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Minecart;
import org.bukkit.entity.Player;
import org.bukkit.entity.Shulker;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerVelocityEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Verifications de mouvement : fly, speed, step, ground, jesus, phase. */
final class AcMove implements Listener {

    private static final class St {
        Location safe;
        double airStartY;
        int airMoves, hover, speedBuf, spoof, jesus, phase;
        long lastMoveNs, exemptUntil;
        boolean wasGround;
    }

    private final JavaPlugin plugin;
    private final AntiCheat ac;
    private final Map<UUID, St> states = new ConcurrentHashMap<>();

    AcMove(JavaPlugin plugin, AntiCheat ac) {
        this.plugin = plugin;
        this.ac = ac;
    }

    void enable() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    private St st(Player p) {
        return states.computeIfAbsent(p.getUniqueId(), k -> new St());
    }

    private void exempt(Player p, long ms) {
        st(p).exemptUntil = System.currentTimeMillis() + ms;
    }

    private void reset(St s) {
        s.airMoves = 0;
        s.hover = 0;
        s.speedBuf = 0;
        s.spoof = 0;
        s.jesus = 0;
        s.phase = 0;
    }

    // ------------------------------------------------ ETATS QUI DISPENSENT DE VERIFIER

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        st(e.getPlayer()).safe = e.getPlayer().getLocation();
        exempt(e.getPlayer(), 3000);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        states.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onVelocity(PlayerVelocityEvent e) {
        exempt(e.getPlayer(), 2500);
    }

    @EventHandler
    public void onTeleport(PlayerTeleportEvent e) {
        if (System.currentTimeMillis() - ac.lastSetback() < 500) return;
        St s = st(e.getPlayer());
        exempt(e.getPlayer(), 2500);
        s.safe = e.getTo();
        reset(s);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        exempt(e.getPlayer(), 3000);
    }

    @EventHandler
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p) exempt(p, 1500);
    }

    // ------------------------------------------------------------------ MOUVEMENT

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Player p = e.getPlayer();
        Location from = e.getFrom();
        Location to = e.getTo();
        double dx = to.getX() - from.getX();
        double dy = to.getY() - from.getY();
        double dz = to.getZ() - from.getZ();
        if (dx == 0 && dy == 0 && dz == 0) return;

        St s = st(p);
        long now = System.currentTimeMillis();
        boolean ground = nearGround(to);

        Material under = to.clone().subtract(0, 0.1, 0).getBlock().getType();
        if (under == Material.SLIME_BLOCK || under == Material.HONEY_BLOCK || Tag.BEDS.isTagged(under)) {
            s.exemptUntil = now + 3000; // rebonds
        }

        boolean skip = now < s.exemptUntil || ac.exemptAll(p) || p.getAllowFlight() || p.isFlying()
                || p.isGliding() || p.isRiptiding() || p.isInsideVehicle() || p.isDead();
        if (skip) {
            reset(s);
            s.lastMoveNs = System.nanoTime();
            s.wasGround = ground;
            if (ground) s.safe = to.clone();
            return;
        }

        Material feetType = to.getBlock().getType();
        boolean liquid = to.getBlock().isLiquid() || from.getBlock().isLiquid();
        boolean climb = Tag.CLIMBABLE.isTagged(feetType) || feetType == Material.COBWEB
                || feetType == Material.SWEET_BERRY_BUSH || feetType == Material.POWDER_SNOW
                || feetType == Material.BUBBLE_COLUMN;
        boolean effects = p.hasPotionEffect(PotionEffectType.LEVITATION)
                || p.hasPotionEffect(PotionEffectType.SLOW_FALLING);
        int jump = level(p, PotionEffectType.JUMP_BOOST);

        // ---- FLY (montee anormale, vol stationnaire)
        if (ground) {
            s.airMoves = 0;
            s.hover = 0;
            s.spoof = 0;
            s.safe = to.clone();
        } else if (!liquid && !climb && !effects) {
            s.airMoves++;
            if (s.airMoves == 1) s.airStartY = from.getY();
            double rise = to.getY() - s.airStartY;
            if (rise > 1.65 + 0.6 * jump && dy > -0.04 && !onEntity(p)) {
                ac.flag(p, "fly", String.format("montée de %.2f blocs en l'air", rise), 3);
                back(p, s);
                s.airMoves = 0;
            }
            if (Math.abs(dy) < 0.03) s.hover++;
            else s.hover = 0;
            if (s.hover >= 10 && !onEntity(p)) {
                ac.flag(p, "fly", "vol stationnaire", 2.5);
                back(p, s);
                s.hover = 0;
            }
        } else {
            s.airMoves = 0;
            s.hover = 0;
        }

        // ---- STEP (grimper trop haut d'un coup)
        if (s.wasGround && dy > 0.62 + 0.4 * jump && !climb && !liquid) {
            ac.flag(p, "step", String.format("montée de %.2f blocs d'un coup", dy), 1.5);
            back(p, s);
        }

        // ---- GROUND / NOFALL (client dit "au sol" alors qu'il tombe)
        if (p.isOnGround() && !ground && !liquid && !climb && dy < -0.08) {
            if (++s.spoof >= 3 && !onEntity(p)) {
                ac.flag(p, "ground", "onGround falsifié en chute", 2);
                back(p, s);
                s.spoof = 0;
            }
        } else {
            s.spoof = 0;
        }

        // ---- SPEED
        long nowNs = System.nanoTime();
        double dt = s.lastMoveNs == 0 ? 1 : Math.min(5.0, Math.max(1.0, (nowNs - s.lastMoveNs) / 50_000_000.0));
        s.lastMoveNs = nowNs;
        double speed = Math.hypot(dx, dz) / dt;
        double limit = 0.42;
        int sp = level(p, PotionEffectType.SPEED);
        if (sp > 0) limit *= 1 + 0.2 * sp;
        if (p.getWalkSpeed() > 0.2f) limit *= p.getWalkSpeed() / 0.2;
        if (Tag.ICE.isTagged(under) || under == Material.SOUL_SAND || under == Material.SOUL_SOIL) limit *= 2.2;
        if (speed > limit) s.speedBuf++;
        else if (s.speedBuf > 0) s.speedBuf--;
        if (s.speedBuf >= 6) {
            ac.flag(p, "speed", String.format("%.2f blocs/tick (max %.2f)", speed, limit), 2);
            back(p, s);
            s.speedBuf = 2;
        }

        // ---- JESUS (marcher sur l'eau ou la lave)
        Material water = to.clone().subtract(0, 0.05, 0).getBlock().getType();
        boolean onLiquid = (water == Material.WATER || water == Material.LAVA) && !to.getBlock().isLiquid() && !ground;
        if (onLiquid && Math.abs(dy) < 0.05 && Math.hypot(dx, dz) > 0.05) {
            if (++s.jesus >= 8) {
                ac.flag(p, "jesus", "marche sur le liquide", 2);
                back(p, s);
                s.jesus = 0;
            }
        } else {
            s.jesus = 0;
        }

        // ---- PHASE (dans deux blocs pleins)
        Block feet = to.getBlock();
        Block head = to.clone().add(0, 1, 0).getBlock();
        if (feet.getType().isOccluding() && head.getType().isOccluding()) {
            if (++s.phase >= 5) {
                ac.flag(p, "phase", "dans un bloc plein", 3);
                back(p, s);
                s.phase = 0;
            }
        } else {
            s.phase = 0;
        }

        s.wasGround = ground;
    }

    // --------------------------------------------------------------------- OUTILS

    private void back(Player p, St s) {
        ac.setback(p, s.safe);
    }

    private int level(Player p, PotionEffectType type) {
        PotionEffect pe = p.getPotionEffect(type);
        return pe == null ? 0 : pe.getAmplifier() + 1;
    }

    /** Un bloc solide sous les pieds (ou une cloture, un muret, un nenuphar, un tapis). */
    private boolean nearGround(Location l) {
        Material feet = l.getBlock().getType();
        if (feet == Material.LILY_PAD || Tag.WOOL_CARPETS.isTagged(feet)) return true;
        double[] offs = {-0.3, 0, 0.3};
        for (double ox : offs) {
            for (double oz : offs) {
                if (!l.clone().add(ox, -0.1, oz).getBlock().isPassable()) return true;
                Material m = l.clone().add(ox, -0.6, oz).getBlock().getType();
                if (Tag.FENCES.isTagged(m) || Tag.WALLS.isTagged(m) || Tag.FENCE_GATES.isTagged(m)) return true;
            }
        }
        return false;
    }

    private boolean onEntity(Player p) {
        for (Entity en : p.getNearbyEntities(0.9, 1.6, 0.9)) {
            if (en instanceof Boat || en instanceof Shulker || en instanceof Minecart) return true;
        }
        return false;
    }
}
