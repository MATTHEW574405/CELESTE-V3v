package fr.celeste.scoreboard;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;

/** Style commun de tous les messages : couleurs, degrades, titres. */
final class Ui {

    static final int C1 = 0x6EC6FF;   // bleu ciel
    static final int C2 = 0xB388FF;   // lavande
    static final TextColor SKY = TextColor.color(0x87CEEB);
    static final TextColor SOFT = TextColor.color(0xB8C4D6);
    static final TextColor OK = TextColor.color(0x7CFC9A);
    static final TextColor BAD = TextColor.color(0xFF6B6B);
    static final TextColor GOLD = TextColor.color(0xFFD60A);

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

    static Component info(String s) {
        return Component.text("✦ ", SKY).append(Component.text(s, SOFT));
    }

    static Component ok(String s) {
        return Component.text("✔ ", OK).append(Component.text(s, SOFT));
    }

    static Component err(String s) {
        return Component.text("✖ ", BAD).append(Component.text(s, TextColor.color(0xFF9A9A)));
    }

    /** Titre de section : ━━━ ✦ Titre ✦ ━━━ */
    static Component header(String title) {
        Component bar = Component.text("━━━ ", NamedTextColor.DARK_GRAY);
        Component bar2 = Component.text(" ━━━", NamedTextColor.DARK_GRAY);
        return bar.append(Component.text("✦ ", SKY)).append(gradient(title, C1, C2, true))
                .append(Component.text(" ✦", SKY)).append(bar2);
    }

    /** Ligne "cle  valeur". */
    static Component line(String key, String value) {
        return Component.text("  ▸ " + key + "  ", NamedTextColor.DARK_GRAY)
                .append(Component.text(value, NamedTextColor.WHITE));
    }
}
