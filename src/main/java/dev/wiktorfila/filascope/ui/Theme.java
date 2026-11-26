package dev.wiktorfila.filascope.ui;

import dev.wiktorfila.filamcui.render.Material;
import dev.wiktorfila.filamcui.text.TextStyle;
import dev.wiktorfila.filamcui.text.Typeface;
import net.minecraft.resources.Identifier;

/**
 * FilaScope's visual language: a single sheet of clear, lightly frosted glass with typography and hairlines
 * doing the structural work. Data uses one ice-blue hue. Amber and coral are reserved for slow and stutter
 * frames and always appear with a text label.
 */
final class Theme {
    private Theme() {}

    static final Typeface REGULAR = face("inter_regular");
    static final Typeface MEDIUM = face("inter_medium");
    static final Typeface SEMIBOLD = face("inter_semibold");
    static final Typeface DISPLAY_LIGHT = face("inter_display_light");
    static final Typeface DISPLAY_REGULAR = face("inter_display_regular");

    static final TextStyle HERO = DISPLAY_LIGHT.at(30).withTracking(-0.025f);
    static final TextStyle FIGURE = DISPLAY_REGULAR.at(14).withTracking(-0.01f);
    static final TextStyle TITLE = SEMIBOLD.at(9.5f).withTracking(-0.01f);
    static final TextStyle HEADING = SEMIBOLD.at(7.5f);
    static final TextStyle BODY = REGULAR.at(6.5f);
    static final TextStyle BODY_STRONG = MEDIUM.at(6.5f);
    static final TextStyle VALUE = MEDIUM.at(7);
    static final TextStyle SMALL = REGULAR.at(5.5f);
    static final TextStyle SMALL_STRONG = MEDIUM.at(5.5f);
    static final TextStyle LABEL = SEMIBOLD.at(4.75f).withTracking(0.1f);

    // Ink is white at three levels of emphasis so it adapts to whatever the glass shows.
    static final int INK = 0xFFF3F6FA;
    static final int INK_2 = 0xB3E4ECF5;
    static final int INK_3 = 0x75D5E0EC;
    static final int INK_4 = 0x40D5E0EC;
    static final int HAIRLINE = 0x1CFFFFFF;
    static final int HAIRLINE_STRONG = 0x33FFFFFF;

    static final int SIGNAL = 0xFF6DA7EC;
    static final int SIGNAL_SOFT = 0x996DA7EC;
    static final int SIGNAL_GLOW = 0x336DA7EC;
    static final int SLOW = 0xFFF5B23D;
    static final int STUTTER = 0xFFF0604F;
    static final int RECORD = 0xFFFF5A5F;
    static final int GOOD = 0xFF6FD3A6;

    enum Quality {
        FROSTED("Frosted"), CLEAR("Clear"), SOLID("Solid");

        final String label;

        Quality(String label) { this.label = label; }
    }

    static Material slab(Quality quality) {
        return switch (quality) {
            case FROSTED -> new Material(new Material.Gradient(0xA8262E3D, 0xC70F131B, 112), 1, 0.92f, 0.22f,
                new Material.Border(0.55f, 0x52FFFFFF), new Material.Shadow(26, 0, 12, 0x8C02040A), 0.85f);
            case CLEAR -> new Material(new Material.Gradient(0xD8232A37, 0xEA0F131A, 112), 1, 0, 0.16f,
                new Material.Border(0.55f, 0x4AFFFFFF), new Material.Shadow(22, 0, 10, 0x7A02040A), 0.8f);
            case SOLID -> new Material(new Material.Gradient(0xFF1E2430, 0xFF12161E, 112), 1, 0, 0,
                new Material.Border(0.55f, 0x3DFFFFFF), Material.Shadow.NONE, 0.6f);
        };
    }

    /** The HUD never samples the backdrop. It stays a single clear surface. */
    static Material hud(Quality quality) {
        return switch (quality) {
            case FROSTED, CLEAR -> new Material(new Material.Gradient(0xB0222A36, 0xC8121720, 120), 1, 0, 0.14f,
                new Material.Border(0.5f, 0x3FFFFFFF), Material.Shadow.NONE, 0.75f);
            case SOLID -> new Material(new Material.Gradient(0xF21C222C, 0xF2131820, 120), 1, 0, 0,
                new Material.Border(0.5f, 0x33FFFFFF), Material.Shadow.NONE, 0.5f);
        };
    }

    /** A raised control resting on the slab. Never frosted, so it costs one plain surface. */
    static Material control(int top, int bottom, int border, float light) {
        return new Material(new Material.Gradient(top, bottom, 90), 1, 0, 0, new Material.Border(0.5f, border), Material.Shadow.NONE, light);
    }

    /** The lens that marks a selection: slightly brighter glass with a lit rim. */
    static final Material LENS = new Material(new Material.Gradient(0x38FFFFFF, 0x14FFFFFF, 90), 1, 0, 0.1f,
        new Material.Border(0.5f, 0x5CFFFFFF), new Material.Shadow(5, 0, 1.5f, 0x40000000), 1);

    static final Material WELL = new Material(new Material.Gradient(0x24000000, 0x14000000, 90), 1, 0, 0,
        new Material.Border(0.5f, 0x12FFFFFF), Material.Shadow.NONE, 0);

    static final Material TOOLTIP = new Material(new Material.Gradient(0xF2262D3A, 0xF51A1F29, 90), 1, 0, 0.1f,
        new Material.Border(0.5f, 0x47FFFFFF), new Material.Shadow(10, 0, 4, 0x80000000), 0.8f);

    static int alpha(int argb, float factor) {
        return Math.round((argb >>> 24) * Math.clamp(factor, 0, 1)) << 24 | (argb & 0xFFFFFF);
    }

    private static Typeface face(String name) {
        return new Typeface(Identifier.fromNamespaceAndPath("filascope", "font/" + name + ".ttf"));
    }
}
