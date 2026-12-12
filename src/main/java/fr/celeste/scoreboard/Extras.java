package fr.celeste.scoreboard;

import org.bukkit.plugin.java.JavaPlugin;

/** Branche la moderation, l'invsee et l'anti-cheat sur le plugin. */
final class Extras {

    private final JavaPlugin plugin;
    private final Store store;
    private final ModCommands commands;
    private final ModListeners listeners;
    private final InvSee invSee;
    private final AntiCheat antiCheat;

    Extras(JavaPlugin plugin, RoleManager roles) {
        this.plugin = plugin;
        this.store = new Store(plugin);
        this.commands = new ModCommands(plugin, store, roles);
        this.listeners = new ModListeners(plugin, store);
        this.invSee = new InvSee(plugin, roles);
        this.antiCheat = new AntiCheat(plugin);
    }

    Store store() {
        return store;
    }

    void enable() {
        store.load();
        Discord.url(plugin, "webhook-sanctions");   // cree la ligne dans alerts.yml
        Discord.url(plugin, "webhook-anticheat");
        commands.enable();
        listeners.enable();
        invSee.enable();
        antiCheat.enable();
    }

    void disable() {
        commands.disable();
        invSee.disable();
        store.save();
    }
}
