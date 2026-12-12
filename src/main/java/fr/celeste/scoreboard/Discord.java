package fr.celeste.scoreboard;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.Map;

final class Discord {

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    private Discord() {
    }

    /** Lit une URL dans alerts.yml (la ligne est ajoutee automatiquement si elle manque). */
    static String url(JavaPlugin plugin, String key) {
        File file = new File(plugin.getDataFolder(), "alerts.yml");
        try {
            plugin.getDataFolder().mkdirs();
            String text = file.exists() ? Files.readString(file.toPath(), StandardCharsets.UTF_8) : "";
            if (!text.contains(key + ":")) {
                String add = (text.isEmpty() || text.endsWith("\n") ? "" : "\n") + key + ": \"\"\n";
                Files.writeString(file.toPath(), text + add, StandardCharsets.UTF_8);
            }
        } catch (IOException ignored) {
        }
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(file);
        String v = cfg.getString(key, "").trim();
        if (v.isEmpty()) v = cfg.getString("discord-webhook", "").trim();
        return v;
    }

    static void send(JavaPlugin plugin, String url, String title, int color, Map<String, String> fields) {
        if (url == null || url.isEmpty()) return;
        StringBuilder f = new StringBuilder();
        for (Map.Entry<String, String> e : fields.entrySet()) {
            String v = e.getValue().isEmpty() ? "-" : e.getValue();
            if (v.length() > 900) v = v.substring(0, 900);
            if (f.length() > 0) f.append(',');
            f.append("{\"name\":\"").append(esc(e.getKey())).append("\",\"value\":\"")
                    .append(esc(v)).append("\",\"inline\":true}");
        }
        String json = "{\"username\":\"Celeste SMP\",\"allowed_mentions\":{\"parse\":[]},\"embeds\":[{"
                + "\"title\":\"" + esc(title) + "\",\"color\":" + color
                + ",\"fields\":[" + f + "],\"timestamp\":\"" + Instant.now() + "\"}]}";
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                    .build();
            HTTP.sendAsync(req, HttpResponse.BodyHandlers.discarding()).exceptionally(ex -> {
                plugin.getLogger().warning("Webhook Discord : " + ex.getMessage());
                return null;
            });
        } catch (IllegalArgumentException ex) {
            plugin.getLogger().warning("URL de webhook invalide dans alerts.yml");
        }
    }

    private static String esc(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> { }
                case '\t' -> b.append("\\t");
                default -> {
                    if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
                    else b.append(c);
                }
            }
        }
        return b.toString();
    }
}
