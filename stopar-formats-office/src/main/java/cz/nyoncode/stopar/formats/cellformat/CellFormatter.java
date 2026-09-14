package cz.nyoncode.stopar.formats.cellformat;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;
import cz.nyoncode.stopar.core.annotation.Nullable;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.Map;

/**
 * A stored number turned into what the cell shows, in Czech: {@code 12 480,50}, {@code 12.01.2026},
 * {@code 15%}. What NPOI's {@code DataFormatter} did for the original application, without the
 * dependence on the thread's culture that made it throw on Czech machines.
 *
 * <p>One instance per workbook: it remembers the compiled formats and whether the workbook counts
 * its dates from 1904.
 */
@NotThreadSafe
public final class CellFormatter {

    private static final MathContext TEN_DIGITS = new MathContext(10, RoundingMode.HALF_UP);
    private static final BigDecimal TEN = BigDecimal.TEN;

    private final boolean date1904;
    private final Map<String, Renderer> compiled = new HashMap<>();

    /** @param date1904 whether serial numbers count days from 1904 rather than from 1900 */
    public CellFormatter(boolean date1904) {
        this.date1904 = date1904;
    }

    /**
     * The value as a cell with this format shows it. Empty when it cannot be rendered — the caller
     * then decides what to show, as the original did.
     *
     * @param formatId the number of the format, built-in or declared by the file
     * @param code     its code, or null or empty when the file does not say
     */
    public String format(double value, int formatId, @Nullable String code) {
        String key = formatId + "\u0000" + (code == null ? "" : code);
        try {
            Renderer renderer = compiled.get(key);
            if (renderer == null) {
                renderer = compile(formatId, code == null ? "" : code);
                compiled.put(key, renderer);
            }
            return renderer.render(value);
        } catch (RuntimeException e) {
            return "";
        }
    }

    private Renderer compile(int formatId, String code) {
        if (code.trim().isEmpty() || "General".equalsIgnoreCase(code) || "@".equals(code)) {
            return CellFormatter::general;
        }
        NumberPattern number = NumberPattern.compile(code);
        if (DateFormats.isDateFormat(formatId, code)) {
            DatePattern date = DatePattern.compile(code);
            return value -> {
                String shown = date.format(value, date1904);
                return shown != null ? shown : number.format(value);
            };
        }
        return number::format;
    }

    @FunctionalInterface
    private interface Renderer {
        String render(double value);
    }

    /**
     * Excel's General format in Czech: at most eleven characters' worth of digits, no trailing zeros,
     * a decimal comma, and scientific notation for the very large and the very small.
     */
    public static String general(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return "";
        }
        double abs = Math.abs(value);
        String sign = value < 0 ? "-" : "";
        if (abs >= 1e11 || (abs <= 1e-10 && abs > 0)) {
            BigDecimal exact = new BigDecimal(abs);
            int magnitude = exact.precision() - exact.scale() - 1;
            BigDecimal mantissa = exact.movePointLeft(magnitude).setScale(5, RoundingMode.HALF_UP);
            if (mantissa.compareTo(TEN) >= 0) {
                magnitude++;
                mantissa = exact.movePointLeft(magnitude).setScale(5, RoundingMode.HALF_UP);
            }
            return sign + plain(mantissa) + "E" + (magnitude < 0 ? "-" : "+") + Math.abs(magnitude);
        }
        if (Math.floor(abs) == abs || abs >= 1e10) {
            return sign + new BigDecimal(abs).setScale(0, RoundingMode.HALF_EVEN).toPlainString();
        }
        return sign + plain(new BigDecimal(abs).round(TEN_DIGITS));
    }

    private static String plain(BigDecimal number) {
        BigDecimal stripped = number.stripTrailingZeros();
        if (stripped.scale() < 0) {
            stripped = stripped.setScale(0);
        }
        return stripped.toPlainString().replace('.', Czech.DECIMAL);
    }
}
