package fr.celeste.scoreboard;

import org.bukkit.plugin.java.JavaPlugin;

public final class CelesteScoreboard extends JavaPlugin {

    private Data data;
    private RoleManager roleManager;
    private Extras extras;
    private Hud hud;
    private ReviveTotem totem;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        data = new Data(this, "data.yml");
        Stats stats = new Stats(data);

        roleManager = new RoleManager(this, data);
        roleManager.enable();
        extras = new Extras(this, roleManager);
        extras.enable();
        Store store = extras.store();

        new Pvp(this, stats).enable();
        Core core = new Core(this, roleManager, data, stats);
        Teams teams = new Teams(this, data, stats);
        core.teams = teams;
        core.enable();
        teams.enable();
        new ModBlocker(this).enable();

        new DeathBan(this, store).enable();
        totem = new ReviveTotem(this, store);
        totem.enable();
        new StaffGui(this, roleManager, core, store, totem).enable();

        new Infos(this, roleManager, stats, teams).enable();

        hud = new Hud(this, roleManager, stats, teams);
        hud.enable();

        getServer().getScheduler().runTaskTimer(this, data::save, 6000L, 6000L);
        getLogger().info("Celeste SMP active.");
    }

    @Override
    public void onDisable() {
        if (totem != null) totem.disable();
        if (extras != null) extras.disable();
        if (hud != null) hud.disable();
        if (data != null) data.save();
    }
}
