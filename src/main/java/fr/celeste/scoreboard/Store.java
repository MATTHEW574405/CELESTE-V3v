package fr.celeste.scoreboard;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Sanctions, IP connues et joueurs geles (fichier sanctions.yml). */
final class Store {

    static final class Rec {
        final int id;
        final String type;
        final UUID target;
        final String targetName;
        final String staff;
        final String reason;
        final long created;
        final long expires;
        final String ip;
        boolean active = true;
        String revokedBy = "";

        Rec(int id, String type, UUID target, String targetName, String staff,
            String reason, long created, long expires, String ip) {
            this.id = id;
            this.type = type;
            this.target = target;
            this.targetName = targetName;
            this.staff = staff;
            this.reason = reason;
            this.created = created;
            this.expires = expires;
            this.ip = ip;
        }

        boolean live() {
            return active && (expires == 0 || System.currentTimeMillis() < expires);
        }
    }

    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZoneId.systemDefault());
    private static final Pattern DURATION = Pattern.compile("(\\d{1,6})(mo|y|w|d|h|m|s)");

    private final JavaPlugin plugin;
    private final File file;
    private final List<Rec> records = new ArrayList<>();
    private final Map<UUID, String> names = new HashMap<>();
    private final Map<UUID, List<String>> ips = new HashMap<>();
    private final Set<UUID> frozen = new HashSet<>();
    private int nextId = 1;

    Store(JavaPlugin plugin) {
        this.plugin = plugin;
        plugin.getDataFolder().mkdirs();
        this.file = new File(plugin.getDataFolder(), "sanctions.yml");
    }

    // ------------------------------------------------------------ OUTILS

    static long parseDuration(String s) {
        Matcher m = DURATION.matcher(s.toLowerCase(Locale.ROOT));
        long total = 0;
        int end = 0;
        while (m.find()) {
            if (m.start() != end) return -1;
            long n = Long.parseLong(m.group(1));
            long unit = switch (m.group(2)) {
                case "s" -> 1000L;
                case "m" -> 60_000L;
                case "h" -> 3_600_000L;
                case "d" -> 86_400_000L;
                case "w" -> 604_800_000L;
                case "mo" -> 2_592_000_000L;
                default -> 31_536_000_000L;
            };
            total += n * unit;
            end = m.end();
        }
        return end == s.length() && total > 0 ? total : -1;
    }

    static String formatDuration(long ms) {
        long s = Math.max(0, ms / 1000);
        long d = s / 86400, h = (s % 86400) / 3600, m = (s % 3600) / 60;
        if (d > 0) return d + "j " + h + "h";
        if (h > 0) return h + "h " + m + "m";
        if (m > 0) return m + "m";
        return Math.max(1, s) + "s";
    }

    static String formatDate(long ms) {
        return DATE.format(Instant.ofEpochMilli(ms));
    }

    // -------------------------------------------------------- SANCTIONS

    synchronized Rec add(String type, UUID target, String name, String staff,
                         String reason, long durationMs, String ip) {
        long now = System.currentTimeMillis();
        Rec r = new Rec(nextId++, type, target, name, staff, reason, now,
                durationMs > 0 ? now + durationMs : 0, ip);
        records.add(r);
        save();
        return r;
    }

    synchronized boolean revoke(UUID target, String type, String by) {
        boolean any = false;
        for (Rec r : records) {
            if (r.type.equals(type) && r.target.equals(target) && r.live()) {
                r.active = false;
                r.revokedBy = by;
                any = true;
            }
        }
        if (any) save();
        return any;
    }

    synchronized boolean revokeLatest(UUID target, String type, String by) {
        for (int i = records.size() - 1; i >= 0; i--) {
            Rec r = records.get(i);
            if (r.type.equals(type) && r.target.equals(target) && r.live()) {
                r.active = false;
                r.revokedBy = by;
                save();
                return true;
            }
        }
        return false;
    }

    synchronized List<Rec> history(UUID target) {
        List<Rec> out = new ArrayList<>();
        for (int i = records.size() - 1; i >= 0; i--) {
            if (records.get(i).target.equals(target)) out.add(records.get(i));
        }
        return out;
    }

    synchronized List<Rec> live(String type) {
        List<Rec> out = new ArrayList<>();
        for (int i = records.size() - 1; i >= 0; i--) {
            Rec r = records.get(i);
            if (r.type.equals(type) && r.live()) out.add(r);
        }
        return out;
    }

    synchronized Rec activeBan(UUID id, String ip) {
        for (Rec r : records) {
            if (!r.type.equals("BAN") || !r.live()) continue;
            if (r.target.equals(id) || (!r.ip.isEmpty() && r.ip.equals(ip))) return r;
        }
        return null;
    }

    static final String DEATH = "Mort";

    /** Joueurs actuellement bannis pour cause de mort (les plus recents d'abord). */
    synchronized List<Rec> deadList() {
        List<Rec> out = new ArrayList<>();
        for (int i = records.size() - 1; i >= 0; i--) {
            Rec r = records.get(i);
            if (r.type.equals("BAN") && r.staff.equals(DEATH) && r.live()) out.add(r);
        }
        return out;
    }

    /** Leve uniquement le ban de mort (pas les vrais bans du staff). */
    synchronized boolean revokeDeath(UUID target, String by) {
        boolean any = false;
        for (Rec r : records) {
            if (r.type.equals("BAN") && r.staff.equals(DEATH) && r.target.equals(target) && r.live()) {
                r.active = false;
                r.revokedBy = by;
                any = true;
            }
        }
        if (any) save();
        return any;
    }

    synchronized Rec activeMute(UUID id) {
        for (Rec r : records) {
            if (r.type.equals("MUTE") && r.target.equals(id) && r.live()) return r;
        }
        return null;
    }

    synchronized List<Rec> activeWarns(UUID id) {
        List<Rec> out = new ArrayList<>();
        for (Rec r : records) {
            if (r.type.equals("WARN") && r.target.equals(id) && r.live()) out.add(r);
        }
        return out;
    }

    // ------------------------------------------------- JOUEURS ET IP

    synchronized void recordPlayer(UUID id, String name, String ip) {
        names.put(id, name);
        List<String> list = ips.computeIfAbsent(id, k -> new ArrayList<>());
        list.remove(ip);
        list.add(ip);
        while (list.size() > 10) list.remove(0);
        save();
    }

    synchronized String lastIp(UUID id) {
        List<String> list = ips.get(id);
        return list == null || list.isEmpty() ? "" : list.get(list.size() - 1);
    }

    synchronized List<String> alts(UUID id) {
        List<String> mine = ips.getOrDefault(id, List.of());
        List<String> out = new ArrayList<>();
        for (Map.Entry<UUID, List<String>> e : ips.entrySet()) {
            if (e.getKey().equals(id)) continue;
            for (String ip : e.getValue()) {
                if (mine.contains(ip)) {
                    out.add(names.getOrDefault(e.getKey(), e.getKey().toString()));
                    break;
                }
            }
        }
        return out;
    }

    synchronized UUID find(String name) {
        for (Map.Entry<UUID, String> e : names.entrySet()) {
            if (e.getValue().equalsIgnoreCase(name)) return e.getKey();
        }
        return null;
    }

    synchronized String nameOf(UUID id) {
        return names.get(id);
    }

    // ------------------------------------------------------------ FREEZE

    synchronized boolean isFrozen(UUID id) {
        return frozen.contains(id);
    }

    synchronized void setFrozen(UUID id, boolean value) {
        if (value) frozen.add(id);
        else frozen.remove(id);
        save();
    }

    synchronized Set<UUID> frozenSet() {
        return new HashSet<>(frozen);
    }

    // ---------------------------------------------------------- FICHIER

    synchronized void load() {
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(file);
        nextId = cfg.getInt("next-id", 1);
        ConfigurationSection rs = cfg.getConfigurationSection("records");
        if (rs != null) {
            for (String k : rs.getKeys(false)) {
                ConfigurationSection r = rs.getConfigurationSection(k);
                if (r == null) continue;
                try {
                    Rec rec = new Rec(Integer.parseInt(k), r.getString("type", "WARN"),
                            UUID.fromString(r.getString("uuid", "")), r.getString("name", "?"),
                            r.getString("staff", "?"), r.getString("reason", ""),
                            r.getLong("created"), r.getLong("expires"), r.getString("ip", ""));
                    rec.active = r.getBoolean("active", true);
                    rec.revokedBy = r.getString("revoked-by", "");
                    records.add(rec);
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        ConfigurationSection ps = cfg.getConfigurationSection("players");
        if (ps != null) {
            for (String k : ps.getKeys(false)) {
                try {
                    UUID id = UUID.fromString(k);
                    names.put(id, ps.getString(k + ".name", "?"));
                    ips.put(id, new ArrayList<>(ps.getStringList(k + ".ips")));
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        for (String s : cfg.getStringList("frozen")) {
            try {
                frozen.add(UUID.fromString(s));
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    synchronized void save() {
        YamlConfiguration cfg = new YamlConfiguration();
        cfg.set("next-id", nextId);
        for (Rec r : records) {
            String p = "records." + r.id + ".";
            cfg.set(p + "type", r.type);
            cfg.set(p + "uuid", r.target.toString());
            cfg.set(p + "name", r.targetName);
            cfg.set(p + "staff", r.staff);
            cfg.set(p + "reason", r.reason);
            cfg.set(p + "created", r.created);
            cfg.set(p + "expires", r.expires);
            cfg.set(p + "ip", r.ip);
            cfg.set(p + "active", r.active);
            cfg.set(p + "revoked-by", r.revokedBy);
        }
        for (Map.Entry<UUID, String> e : names.entrySet()) {
            cfg.set("players." + e.getKey() + ".name", e.getValue());
            cfg.set("players." + e.getKey() + ".ips", ips.getOrDefault(e.getKey(), List.of()));
        }
        List<String> fz = new ArrayList<>();
        for (UUID id : frozen) fz.add(id.toString());
        cfg.set("frozen", fz);
        try {
            cfg.save(file);
        } catch (IOException ex) {
            plugin.getLogger().warning("Impossible d'enregistrer sanctions.yml : " + ex.getMessage());
        }
    }
}
