package dev.wiktorfila.filascope.ui;

/** Allocation-free number formatting into a reusable builder. Canvas text accepts the builder directly. */
final class Fmt {
    private final StringBuilder builder = new StringBuilder(32);

    StringBuilder clear() {
        builder.setLength(0);
        return builder;
    }

    /** Milliseconds with precision that adapts to magnitude: 0.42, 6.94, 16.7, 142. */
    StringBuilder ms(double millis) {
        clear();
        return appendMs(builder, millis);
    }

    StringBuilder fixed(double value, int decimals) {
        clear();
        return appendFixed(builder, value, decimals);
    }

    StringBuilder integer(long value) {
        clear();
        return appendGrouped(builder, value);
    }

    StringBuilder text(CharSequence value) {
        clear();
        return builder.append(value);
    }

    static StringBuilder appendMs(StringBuilder out, double millis) {
        double magnitude = Math.abs(millis);
        return appendFixed(out, millis, magnitude < 10 ? 2 : magnitude < 100 ? 1 : 0);
    }

    static StringBuilder appendFixed(StringBuilder out, double value, int decimals) {
        if (!Double.isFinite(value)) return out.append('–');
        long scale = decimals == 0 ? 1 : decimals == 1 ? 10 : decimals == 2 ? 100 : 1000;
        long scaled = Math.round(Math.abs(value) * scale);
        if (value < 0 && scaled != 0) out.append('−');
        appendGrouped(out, scaled / scale);
        if (decimals > 0) {
            out.append('.');
            long fraction = scaled % scale;
            for (long digit = scale / 10; digit > 0; digit /= 10) {
                out.append((char) ('0' + fraction / digit % 10));
            }
        }
        return out;
    }

    static StringBuilder appendGrouped(StringBuilder out, long value) {
        if (value < 0) {
            out.append('−');
            value = -value;
        }
        if (value < 1000) return out.append(value);
        appendGrouped(out, value / 1000);
        long rest = value % 1000;
        out.append(',');
        if (rest < 100) out.append('0');
        if (rest < 10) out.append('0');
        return out.append(rest);
    }

    static StringBuilder appendBytes(StringBuilder out, long bytes) {
        if (bytes < 0) return out.append('–');
        double mib = bytes / (1024.0 * 1024.0);
        if (mib >= 1024) return appendFixed(out, mib / 1024, 2).append(" GiB");
        return appendFixed(out, mib, mib < 100 ? 1 : 0).append(" MiB");
    }

    static StringBuilder appendDuration(StringBuilder out, double seconds) {
        if (seconds < 60) return appendFixed(out, seconds, 1).append(" s");
        long whole = (long) seconds;
        out.append(whole / 60).append(':');
        if (whole % 60 < 10) out.append('0');
        return out.append(whole % 60);
    }
}
