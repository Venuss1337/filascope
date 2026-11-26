package dev.wiktorfila.filascope.ui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.wiktorfila.filamcui.animation.Colors;
import dev.wiktorfila.filamcui.geometry.Corners;
import dev.wiktorfila.filamcui.geometry.Rect;
import dev.wiktorfila.filamcui.render.Canvas;
import dev.wiktorfila.filamcui.render.Material;
import dev.wiktorfila.filamcui.text.TextStyle;
import dev.wiktorfila.filascope.profiling.Profiler;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;

/**
 * Installed mods and sampled stack activity. Shares are samples divided by all samples, unknown buckets
 * included, and the page says so wherever a share appears. Sampled activity is never presented as CPU time.
 */
final class ModsView extends View {
    private static final float ROW = 15;
    private final Scroller scroller = new Scroller();
    private final Ui.Widget sampling = new Ui.Widget();
    private final Ui.Widget clearFilter = new Ui.Widget();
    private final Map<String, Row> rows = new HashMap<>();
    private final List<Row> ordered = new ArrayList<>();
    // Every mod with samples, independent of the list filter, for the summary bar.
    private final List<Row> sampled = new ArrayList<>();
    private final StringBuilder filter = new StringBuilder();
    private final Anim filterShown = new Anim(0, Anim.Character.QUICK);
    private Profiler.Attribution shown;
    private String filterKey = "";
    private String error;
    private int libraries;

    private static final class Row {
        final Profiler.InstalledMod mod;
        final Ui.Widget widget = new Ui.Widget();
        final Anim open = new Anim(0, Anim.Character.GLIDE);
        final Anim share = new Anim(0, Anim.Character.SETTLE);
        final int children;
        long samples;
        boolean expanded;
        List<String> lines;

        Row(Profiler.InstalledMod mod, int children) {
            this.mod = mod;
            this.children = children;
        }
    }

    ModsView(ScopeScreen screen) {
        super(screen);
    }

    @Override
    String title() {
        return "Mods";
    }

    @Override
    void draw(Ui ui, Rect area, boolean active) {
        var profiler = screen.profiler().orElse(null);
        if (profiler == null) {
            LiveView.empty(ui.canvas, area, "FilaScope is starting", "Mods appear once the client has started.");
            return;
        }
        double now = ui.now;
        var attribution = profiler.attribution();
        update(profiler, attribution, now);
        float bandHeight = 50;
        attribution(ui, profiler, attribution, new Rect(area.x(), area.y(), area.width(), bandHeight), now);
        ui.canvas.line(area.x(), area.y() + bandHeight, area.right(), area.y() + bandHeight, 0.5f, Theme.HAIRLINE);
        list(ui, attribution, new Rect(area.x(), area.y() + bandHeight + 6, area.width(), area.height() - bandHeight - 6), now);
    }

    private void update(Profiler profiler, Profiler.Attribution attribution, double now) {
        if (rows.isEmpty()) {
            var children = new HashMap<String, Integer>();
            for (var mod : profiler.installedMods()) mod.parent().ifPresent(parent -> children.merge(parent, 1, Integer::sum));
            for (var mod : profiler.installedMods()) {
                rows.put(mod.id(), new Row(mod, children.getOrDefault(mod.id(), 0)));
                if (mod.parent().isPresent()) libraries++;
            }
        }
        if (attribution.equals(shown) && filterKey.contentEquals(filter)) return;
        shown = attribution;
        filterKey = filter.toString();
        String query = filterKey.toLowerCase(Locale.ROOT);
        ordered.clear();
        sampled.clear();
        for (var row : rows.values()) {
            row.samples = attribution.byMod().getOrDefault(row.mod.id(), 0L);
            double fraction = attribution.samples() > 0 ? (double) row.samples / attribution.samples() : 0;
            row.share.to(fraction, now);
            boolean nested = row.mod.parent().isPresent();
            boolean matches = query.isEmpty() ? !nested || row.samples > 0
                : row.mod.name().toLowerCase(Locale.ROOT).contains(query) || row.mod.id().contains(query);
            if (matches) ordered.add(row);
            if (row.samples > 0) sampled.add(row);
        }
        sampled.sort(Comparator.comparingLong(row -> -row.samples));
        ordered.sort(Comparator.<Row>comparingLong(row -> -row.samples)
            .thenComparing(row -> !row.mod.id().equals("minecraft") && !row.mod.id().equals("java") && !row.mod.id().equals("fabricloader"))
            .thenComparing(row -> row.mod.name().toLowerCase(Locale.ROOT)));
    }

    private void attribution(Ui ui, Profiler profiler, Profiler.Attribution attribution, Rect r, double now) {
        var canvas = ui.canvas;
        var fmt = screen.fmt;
        var config = profiler.config();
        canvas.text(Theme.LABEL, "SAMPLED ACTIVITY", r.x(), r.y() + 5, Theme.INK_3, Canvas.Align.LEFT);
        Rect toggle = new Rect(r.right() - 20, r.y(), 20, 11);
        canvas.text(Theme.SMALL_STRONG, "Sample mod activity", toggle.x() - 6, Ui.baseline(toggle, Theme.SMALL_STRONG), Theme.INK_2, Canvas.Align.RIGHT);
        if (ui.toggle(sampling, toggle, config.modSampling(), config.enabled())) {
            try {
                profiler.configure(new Profiler.Config(config.enabled(), config.historyLimit(), config.captureLimit(), !config.modSampling()));
                error = null;
            } catch (IOException failure) {
                error = "Could not save settings";
            }
        }
        if (error != null) canvas.text(Theme.SMALL, error, toggle.x() - 6, r.y() + 20, Theme.STUTTER, Canvas.Align.RIGHT);

        Rect bar = new Rect(r.x(), r.y() + 22, r.width(), 7);
        float textY = bar.bottom() + 13;
        if (!config.enabled()) {
            canvas.surface(bar, Corners.uniform(3.5f), Theme.WELL);
            canvas.text(Theme.SMALL, "Profiling is off. Turn it on in Settings to sample activity.", r.x(), textY, Theme.INK_3, Canvas.Align.LEFT);
            return;
        }
        if (!attribution.enabled()) {
            canvas.surface(bar, Corners.uniform(3.5f), Theme.WELL);
            canvas.text(Theme.SMALL, "Off. Sampling inspects the client thread ten times a second to see which mod's code is running.",
                r.x(), textY, Theme.INK_3, Canvas.Align.LEFT);
            canvas.text(Theme.SMALL, "It shows observed activity, including waiting, and adds a small cost while enabled.",
                r.x(), textY + 9, Theme.INK_4, Canvas.Align.LEFT);
            return;
        }
        long total = attribution.samples();
        long attributed = total - attribution.unattributed() - attribution.ambiguous();
        boolean sufficient = attribution.sufficient();
        canvas.surface(bar, Corners.uniform(3.5f), Theme.WELL);
        if (total > 0) {
            float alpha = sufficient ? 1 : 0.45f;
            float x = bar.x();
            float gap = 0.8f;
            // Attributed shares in one hue; identity lives in the labels and the list below.
            for (var row : sampled) {
                float w = bar.width() * row.samples / total;
                Rect segment = new Rect(x, bar.y(), Math.max(0.6f, w - gap), bar.height());
                canvas.surface(segment, Corners.uniform(1.5f), Material.solid(Theme.alpha(Theme.SIGNAL, alpha)));
                if (ui.hover(segment)) {
                    var title = fmt.clear().append(row.mod.name()).append(" · ");
                    Fmt.appendFixed(title, 100.0 * row.samples / total, 1).append('%');
                    ui.tip(row, ui.mouseX(), bar.y(), title, row.samples + " of " + total + " samples");
                }
                x += w;
            }
            float ambiguous = bar.width() * attribution.ambiguous() / total;
            if (ambiguous > 0) {
                Rect segment = new Rect(x, bar.y(), Math.max(0.6f, ambiguous - gap), bar.height());
                canvas.surface(segment, Corners.uniform(1.5f), Material.solid(Theme.alpha(0xFFB9C3CF, alpha)));
                if (ui.hover(segment)) ui.tip(segment, ui.mouseX(), bar.y(), "Ambiguous", "The class exists in more than one mod");
                x += ambiguous;
            }
            Rect unknown = new Rect(x, bar.y(), bar.right() - x, bar.height());
            if (unknown.width() > 0.5f) {
                canvas.surface(unknown, Corners.uniform(1.5f), Material.solid(Theme.alpha(0xFF59616D, alpha)));
                if (ui.hover(unknown)) ui.tip(unknown, ui.mouseX(), bar.y(), "Unattributed",
                    "Minecraft, Java, native code or an unknown owner");
            }
        }
        float x = r.x();
        x = legend(canvas, x, textY, Theme.SIGNAL, "Mods", total == 0 ? 0 : 100.0 * attributed / total);
        x = legend(canvas, x + 12, textY, 0xFFB9C3CF, "Ambiguous", total == 0 ? 0 : 100.0 * attribution.ambiguous() / total);
        legend(canvas, x + 12, textY, 0xFF59616D, "Unattributed", total == 0 ? 0 : 100.0 * attribution.unattributed() / total);
        var status = fmt.clear();
        if (!sufficient) {
            status.append("Collecting · ");
            Fmt.appendGrouped(status, total).append(" of 30 samples needed");
        } else {
            Fmt.appendGrouped(status, total).append(" samples · not CPU time");
        }
        canvas.text(Theme.SMALL, status, r.right(), textY, sufficient ? Theme.INK_3 : Theme.SLOW, Canvas.Align.RIGHT);
    }

    private float legend(Canvas canvas, float x, float baseline, int color, String label, double percent) {
        canvas.surface(new Rect(x, baseline - 4.5f, 4.5f, 4.5f), Corners.uniform(1.2f), Material.solid(color));
        var text = screen.fmt.clear().append(label).append(' ');
        // Keep a decimal near both ends so shares that do not reach 0% or 100% never read as such.
        Fmt.appendFixed(text, percent, percent < 10 || percent > 90 ? 1 : 0).append('%');
        canvas.text(Theme.SMALL, text, x + 7, baseline, Theme.INK_2, Canvas.Align.LEFT);
        return x + 7 + Theme.SMALL.width(text);
    }

    private void list(Ui ui, Profiler.Attribution attribution, Rect r, double now) {
        var canvas = ui.canvas;
        var fmt = screen.fmt;
        float shareWidth = Math.min(120, r.width() * 0.26f);
        float samplesX = r.right() - shareWidth - 12;
        float versionX = samplesX - 74;
        float header = r.y() + 5;
        canvas.text(Theme.LABEL, "MOD", r.x() + 4, header, Theme.INK_3, Canvas.Align.LEFT);
        canvas.text(Theme.LABEL, "VERSION", versionX, header, Theme.INK_3, Canvas.Align.LEFT);
        canvas.text(Theme.LABEL, "SAMPLES", samplesX, header, Theme.INK_3, Canvas.Align.RIGHT);
        canvas.text(Theme.LABEL, "SHARE OF ALL SAMPLES", r.right() - 4, header, Theme.INK_3, Canvas.Align.RIGHT);

        float f = filterShown.to(filter.isEmpty() ? 0 : 1, now).unit(now);
        if (f > 0.01f) {
            try (var fade = canvas.transform(0, 0, 1, 1, f)) {
                var label = fmt.clear().append("Filter: ").append(filter);
                float lx = r.x() + 4 + Theme.LABEL.width("MOD") + 10;
                canvas.text(Theme.SMALL_STRONG, label, lx, header + 0.5f, Theme.SIGNAL, Canvas.Align.LEFT);
                Rect clear = new Rect(lx + Theme.SMALL_STRONG.width(label) + 3, header - 6, 9, 9);
                ui.plate(clearFilter, clear, true);
                canvas.line(clear.x() + 2.8f, clear.y() + 2.8f, clear.right() - 2.8f, clear.bottom() - 2.8f, 0.6f, Theme.INK_2);
                canvas.line(clear.x() + 2.8f, clear.bottom() - 2.8f, clear.right() - 2.8f, clear.y() + 2.8f, 0.6f, Theme.INK_2);
                if (ui.click(clear)) filter.setLength(0);
            }
        } else if (ordered.size() > 6) {
            canvas.text(Theme.SMALL, "Type to filter", r.x() + 4 + Theme.LABEL.width("MOD") + 10, header + 0.5f, Theme.INK_4, Canvas.Align.LEFT);
        }

        Rect viewport = new Rect(r.x(), r.y() + 10, r.width(), r.height() - 10);
        float contentHeight = 0;
        for (var row : ordered) contentHeight += ROW + (float) row.open.get(now) * expandedHeight(row, r.width());
        contentHeight += 16;
        scroller.wheel(ui.scroll(viewport), now);
        float offset = (float) scroller.update(now, contentHeight - viewport.height());

        try (var clip = canvas.clip(viewport)) {
            float y = viewport.y() - offset;
            for (var row : ordered) {
                float open = (float) Math.clamp(row.open.to(row.expanded ? 1 : 0, now).get(now), 0, 1.2);
                float extra = open * expandedHeight(row, r.width());
                if (y + ROW + extra >= viewport.y() && y <= viewport.bottom()) {
                    drawRow(ui, row, new Rect(r.x(), y, r.width(), ROW), versionX, samplesX, shareWidth, attribution, open, extra, viewport, now);
                }
                y += ROW + extra;
            }
            if (ordered.isEmpty()) {
                canvas.text(Theme.SMALL, "No mods match the filter", r.x() + r.width() / 2, viewport.y() + 24, Theme.INK_3, Canvas.Align.CENTER);
            } else if (filter.isEmpty() && libraries > 0) {
                var note = fmt.clear();
                Fmt.appendGrouped(note, libraries).append(" nested modules are listed when they have samples or match a filter");
                canvas.text(Theme.SMALL, note, r.x() + 4, y + 10, Theme.INK_4, Canvas.Align.LEFT);
            }
        }
        // Edge fades hint at more content without drawing a scrollbar over the glass.
        if (offset > 0.5f) canvas.surface(new Rect(viewport.x(), viewport.y(), viewport.width(), 1), Corners.uniform(0), Material.solid(Theme.HAIRLINE));
    }

    private float expandedHeight(Row row, float width) {
        if (row.lines == null) row.lines = wrap(Theme.SMALL, row.mod.description().isBlank() ? "No description provided." : row.mod.description(),
            Math.max(80, width - 40), 3);
        return 14 + row.lines.size() * 8.5f;
    }

    private void drawRow(Ui ui, Row row, Rect r, float versionX, float samplesX, float shareWidth, Profiler.Attribution attribution,
                         float open, float extra, Rect viewport, double now) {
        var canvas = ui.canvas;
        var fmt = screen.fmt;
        Rect hit = new Rect(r.x(), r.y(), r.width(), r.height()).intersect(viewport);
        float hover = row.widget.hover.to(ui.hover(hit) ? 1 : 0, now).unit(now);
        if (hover > 0.01f || open > 0.01f) {
            float a = Math.max(hover * 0.06f, open * 0.05f);
            canvas.surface(new Rect(r.x(), r.y(), r.width(), r.height() + extra), Corners.uniform(5), Material.solid(Theme.alpha(0xFFFFFFFF, a)));
        }
        float baseline = Ui.baseline(r, Theme.BODY);
        // A disclosure chevron rotates from right to down as the row opens.
        float cx = r.x() + 6, cy = r.y() + r.height() / 2;
        double angle = open * Math.PI / 2;
        float ax = (float) Math.cos(angle), ay = (float) Math.sin(angle);
        float s = 1.8f;
        canvas.polyline(new float[]{cx - s * ax + s * ay, cy - s * ay - s * ax, cx + s * ax, cy + s * ay, cx - s * ax - s * ay, cy - s * ay + s * ax},
            0.7f, Colors.interpolate(Theme.INK_4, Theme.INK_2, Math.max(hover, open)));
        canvas.text(Theme.BODY_STRONG, row.mod.name(), r.x() + 13, baseline, Theme.INK, Canvas.Align.LEFT);
        if (row.mod.parent().isPresent()) {
            float nameWidth = Theme.BODY_STRONG.width(row.mod.name());
            canvas.text(Theme.SMALL, "in " + row.mod.parent().get(), r.x() + 13 + nameWidth + 5, baseline, Theme.INK_4, Canvas.Align.LEFT);
        }
        canvas.text(Theme.SMALL, row.mod.version(), versionX, baseline, Theme.INK_3, Canvas.Align.LEFT);
        boolean sampling = attribution.enabled();
        canvas.text(Theme.SMALL_STRONG, sampling ? fmt.integer(row.samples) : fmt.text("–"), samplesX, baseline,
            row.samples > 0 ? Theme.INK : Theme.INK_4, Canvas.Align.RIGHT);
        Rect track = new Rect(r.right() - shareWidth, r.y() + r.height() / 2 - 1.25f, shareWidth - 30, 2.5f);
        if (sampling) {
            canvas.surface(track, Corners.uniform(1.25f), Material.solid(0x14FFFFFF));
            float share = (float) Math.clamp(row.share.get(now), 0, 1);
            if (share > 0) {
                canvas.surface(new Rect(track.x(), track.y(), Math.max(2.5f, track.width() * share), track.height()), Corners.uniform(1.25f),
                    Material.solid(Theme.alpha(Theme.SIGNAL, attribution.sufficient() ? 1 : 0.45f)));
            }
            var percent = fmt.clear();
            Fmt.appendFixed(percent, share * 100, share < 0.1 ? 1 : 0).append('%');
            canvas.text(Theme.SMALL, percent, r.right() - 4, baseline, share > 0 ? Theme.INK_2 : Theme.INK_4, Canvas.Align.RIGHT);
        }
        if (open > 0.01f) {
            try (var fade = canvas.transform(0, 0, 1, 1, Math.clamp(open, 0, 1))) {
                float y = r.bottom() + 3;
                var meta = fmt.clear().append(row.mod.id());
                if (row.children > 0) meta.append(" · ").append(row.children).append(" nested modules");
                canvas.text(Theme.SMALL_STRONG, meta, r.x() + 13, y + 4, Theme.INK_3, Canvas.Align.LEFT);
                for (int i = 0; i < row.lines.size(); i++) {
                    canvas.text(Theme.SMALL, row.lines.get(i), r.x() + 13, y + 13 + i * 8.5f, Theme.INK_2, Canvas.Align.LEFT);
                }
            }
        }
        if (ui.click(hit)) row.expanded = !row.expanded;
    }

    /** Greedy word wrap with an ellipsis on the last permitted line. */
    static List<String> wrap(TextStyle style, String text, float width, int maxLines) {
        var lines = new ArrayList<String>();
        var line = new StringBuilder();
        String[] words = text.replace('\n', ' ').trim().split("\\s+");
        for (int i = 0; i < words.length; i++) {
            String candidate = line.isEmpty() ? words[i] : line + " " + words[i];
            if (style.width(candidate) <= width || line.isEmpty()) {
                line.setLength(0);
                line.append(candidate);
                continue;
            }
            if (lines.size() == maxLines - 1) {
                lines.add(ellipsize(style, line + " " + words[i], width));
                return lines;
            }
            lines.add(line.toString());
            line.setLength(0);
            line.append(words[i]);
        }
        if (!line.isEmpty()) lines.add(ellipsize(style, line.toString(), width));
        return lines;
    }

    private static String ellipsize(TextStyle style, String text, float width) {
        if (style.width(text) <= width) return text;
        int end = text.length();
        while (end > 1 && style.width(text.substring(0, end) + "…") > width) end--;
        return text.substring(0, end).stripTrailing() + "…";
    }

    @Override
    boolean keyPressed(KeyEvent event) {
        if (event.key() == InputConstants.KEY_BACKSPACE && !filter.isEmpty()) {
            filter.setLength(event.hasControlDown() ? 0 : filter.length() - 1);
            scroller.reset();
            return true;
        }
        if (event.isEscape() && !filter.isEmpty()) {
            filter.setLength(0);
            return true;
        }
        return false;
    }

    @Override
    boolean charTyped(CharacterEvent event) {
        int codepoint = event.codepoint();
        if (Character.isISOControl(codepoint) || filter.length() >= 32) return false;
        if (filter.isEmpty() && Character.isWhitespace(codepoint)) return false;
        filter.appendCodePoint(codepoint);
        scroller.reset();
        return true;
    }
}
