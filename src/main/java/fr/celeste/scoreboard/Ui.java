package fr.celeste.scoreboard;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;

/** Style des messages : sobre, proche du jeu de base. */
final class Ui {

    static final int C1 = 0x6EC6FF;
    static final int C2 = 0xB388FF;
    static final TextColor SKY = TextColor.color(0x87CEEB);
    static final TextColor OK = NamedTextColor.GREEN;
    static final TextColor BAD = NamedTextColor.RED;
    static final TextColor GOLD = NamedTextColor.GOLD;

    private Ui() {
    }

    /** Texte en degrade de couleur entre deux couleurs. */
    static Component gradient(String text, int from, int to, boolean bold) {
        Component out = Component.empty();
        int n = Math.max(1, text.length() - 1);
        for (int i = 0; i < text.length(); i++) {
            double t = (double) i / n;
            int r = (int) (((from >> 16) & 255) + ((((to >> 16) & 255) - ((from >> 16) & 255)) * t));
            int g = (int) (((from >> 8) & 255) + ((((to >> 8) & 255) - ((from >> 8) & 255)) * t));
            int b = (int) ((from & 255) + (((to & 255) - (from & 255)) * t));
            Component c = Component.text(String.valueOf(text.charAt(i)), TextColor.color(r, g, b));
            out = out.append(bold ? c.decorate(TextDecoration.BOLD) : c);
        }
        return out;
    }

    /** Degrade sur plusieurs couleurs (au moins deux). */
    static Component gradient(String text, boolean bold, int... stops) {
        if (stops.length == 1) stops = new int[]{stops[0], stops[0]};
        Component out = Component.empty();
        int n = Math.max(1, text.length() - 1);
        for (int i = 0; i < text.length(); i++) {
            double pos = (double) i / n * (stops.length - 1);
            int a = Math.min(stops.length - 2, (int) pos);
            double t = pos - a;
            int c1 = stops[a], c2 = stops[a + 1];
            int r = (int) (((c1 >> 16) & 255) + ((((c2 >> 16) & 255) - ((c1 >> 16) & 255)) * t));
            int g = (int) (((c1 >> 8) & 255) + ((((c2 >> 8) & 255) - ((c1 >> 8) & 255)) * t));
            int b = (int) ((c1 & 255) + (((c2 & 255) - (c1 & 255)) * t));
            Component c = Component.text(String.valueOf(text.charAt(i)), TextColor.color(r, g, b));
            out = out.append(bold ? c.decorate(TextDecoration.BOLD) : c);
        }
        return out;
    }

    /** Eclaircit une couleur (t entre 0 et 1). */
    static int lighten(int rgb, double t) {
        int r = (int) (((rgb >> 16) & 255) + (255 - ((rgb >> 16) & 255)) * t);
        int g = (int) (((rgb >> 8) & 255) + (255 - ((rgb >> 8) & 255)) * t);
        int b = (int) ((rgb & 255) + (255 - (rgb & 255)) * t);
        return (r << 16) | (g << 8) | b;
    }

    static Component info(String s) {
        return Component.text(s, NamedTextColor.GRAY);
    }

    static Component ok(String s) {
        return Component.text(s, NamedTextColor.GREEN);
    }

    static Component err(String s) {
        return Component.text(s, NamedTextColor.RED);
    }

    /** Titre de section, comme dans le jeu de base : --- Titre --- */
    static Component header(String title) {
        return Component.text("--- " + title + " ---", NamedTextColor.YELLOW);
    }

    /** Ligne "cle: valeur". */
    static Component line(String key, String value) {
        return Component.text("  " + key + ": ", NamedTextColor.GRAY).append(Component.text(value, NamedTextColor.WHITE));
    }
}
