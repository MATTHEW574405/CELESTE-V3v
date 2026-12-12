package fr.celeste.scoreboard;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;

/** Fichier de donnees (data.yml) : stats, grades, homes, warps, spawn. */
final class Data {

    private final JavaPlugin plugin;
    private final File file;
    private final YamlConfiguration cfg;

    Data(JavaPlugin plugin, String name) {
        this.plugin = plugin;
        plugin.getDataFolder().mkdirs();
        this.file = new File(plugin.getDataFolder(), name);
        this.cfg = YamlConfiguration.loadConfiguration(file);
    }

    YamlConfiguration cfg() {
        return cfg;
    }

    synchronized void save() {
        try {
            cfg.save(file);
        } catch (IOException ex) {
            plugin.getLogger().warning("Impossible d'enregistrer " + file.getName() + " : " + ex.getMessage());
        }
    }
}
