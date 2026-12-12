package fr.celeste.scoreboard;

import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Etoiles (monnaie), kills, morts, serie et primes. */
final class Stats {

    private final Data data;

    Stats(Data data) {
        this.data = data;
    }

    private String path(UUID id, String key) {
        return "players." + id + "." + key;
    }

    int get(UUID id, String key) {
        return data.cfg().getInt(path(id, key));
    }

    void set(UUID id, String key, int value) {
        data.cfg().set(path(id, key), Math.max(0, value));
    }

    int add(UUID id, String key, int delta) {
        int v = Math.max(0, get(id, key) + delta);
        set(id, key, v);
        return v;
    }

    boolean take(UUID id, String key, int n) {
        if (get(id, key) < n) return false;
        add(id, key, -n);
        return true;
    }

    void name(UUID id, String name) {
        data.cfg().set(path(id, "name"), name);
    }

    String nameOf(UUID id) {
        return data.cfg().getString(path(id, "name"), "?");
    }

    UUID find(String name) {
        ConfigurationSection ps = data.cfg().getConfigurationSection("players");
        if (ps == null) return null;
        for (String k : ps.getKeys(false)) {
            if (name.equalsIgnoreCase(ps.getString(k + ".name", ""))) {
                try {
                    return UUID.fromString(k);
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        return null;
    }

    List<Map.Entry<String, Integer>> top(String key, int n) {
        List<Map.Entry<String, Integer>> out = new ArrayList<>();
        ConfigurationSection ps = data.cfg().getConfigurationSection("players");
        if (ps == null) return out;
        for (String k : ps.getKeys(false)) {
            int v = ps.getInt(k + "." + key);
            if (v > 0) out.add(Map.entry(ps.getString(k + ".name", "?"), v));
        }
        out.sort((a, b) -> b.getValue() - a.getValue());
        return out.size() > n ? out.subList(0, n) : out;
    }

    static String lower(String s) {
        return s.toLowerCase(Locale.ROOT);
    }
}
