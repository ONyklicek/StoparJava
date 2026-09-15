package cz.nyoncode.stopar.reader.pdf;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;
import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.util.CancellationToken;
import cz.nyoncode.stopar.core.util.CancelledException;

import java.io.UncheckedIOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Runs the content stream of a page, and the form XObjects it draws, keeping only what matters for
 * text: the transformation matrices, the text state and the fonts. Everything it shows goes to a
 * {@link TextCollector}.
 *
 * <p>One extractor serves all pages of one document, so fonts shared by the pages are loaded once.
 */
@NotThreadSafe
final class TextExtractor {

    /** Form XObjects drawing form XObjects are followed this deep. */
    private static final int MAX_FORM_DEPTH = 12;
    private static final int MAX_OPERANDS = 1024;
    private static final int MAX_SAVED_STATES = 1024;
    /** The content of one page, all its streams together, is read up to this size. */
    private static final int MAX_CONTENT = 256 * 1024 * 1024;
    /** A TJ adjustment below this, in thousandths of the font size, is a word space. */
    private static final double TJ_WORD_SPACE = -200;

    private final PdfFile file;
    private final CancellationToken token;
    private final Map<PdfRef, PdfFont> fontsByRef = new Lru<>(512);
    private @Nullable PdfFont fallbackFont;

    TextExtractor(PdfFile file, CancellationToken token) {
        this.file = file;
        this.token = token;
    }

    /** The graphics state as far as text needs it. */
    private static final class State {
        double[] ctm = {1, 0, 0, 1, 0, 0};
        @Nullable PdfFont font;
        double fontSize = 1;
        double charSpacing;
        double wordSpacing;
        double horizontalScale = 1;
        double leading;
        double rise;

        State copy() {
            State copy = new State();
            copy.ctm = ctm.clone();
            copy.font = font;
            copy.fontSize = fontSize;
            copy.charSpacing = charSpacing;
            copy.wordSpacing = wordSpacing;
            copy.horizontalScale = horizontalScale;
            copy.leading = leading;
            copy.rise = rise;
            return copy;
        }
    }

    /** The text of a page. */
    String pageText(PageTree.Page page) {
        TextCollector collector = new TextCollector();
        byte[] content = pageContent(page.dict);
        if (content.length > 0) {
            run(content, page.resources, new State(), collector, 0, new HashSet<Integer>());
        }
        return collector.text();
    }

    private byte[] pageContent(PdfDict page) {
        Object contents = page.resolved("Contents", file);
        if (contents instanceof PdfStream) {
            byte[] data = file.decoded((PdfStream) contents);
            return data == null ? new byte[0] : data;
        }
        if (!(contents instanceof PdfArray)) {
            return new byte[0];
        }
        PdfArray parts = (PdfArray) contents;
        ByteBuilder joined = new ByteBuilder(64 * 1024, MAX_CONTENT);
        for (int i = 0; i < parts.size() && !joined.full(); i++) {
            Object part = parts.resolved(i, file);
            if (!(part instanceof PdfStream)) {
                continue;
            }
            byte[] data;
            try {
                data = file.decoded((PdfStream) part);
            } catch (PdfSyntaxException e) {
                // one damaged stream of several still leaves the others
                continue;
            }
            if (data != null) {
                joined.append(data);
                // operators may not run across the boundary, but tokens must not merge either
                joined.append('\n');
            }
        }
        return joined.toArray();
    }

    private void run(byte[] content, @Nullable PdfDict resources, State initial, TextCollector out, int depth,
                     Set<Integer> forms) {
        ObjectParser parser = new ObjectParser(new Source(content), false);
        List<Object> operands = new ArrayList<>();
        Deque<State> saved = new ArrayDeque<>();
        Map<String, PdfFont> localFonts = new HashMap<>();
        State state = initial;
        double[] tm = identity();
        double[] tlm = identity();
        int operations = 0;
        while (true) {
            Object item;
            try {
                item = parser.next();
            } catch (PdfSyntaxException e) {
                // damaged syntax ends the stream here; what was shown before it stays
                break;
            }
            if (item == Keyword.EOF) {
                break;
            }
            if (!(item instanceof Keyword)) {
                if (operands.size() >= MAX_OPERANDS) {
                    operands.clear();
                }
                operands.add(item);
                continue;
            }
            if ((++operations & 0x3FF) == 0) {
                token.throwIfCancelled();
            }
            String operator = ((Keyword) item).text;
            switch (operator) {
                case "q":
                    if (saved.size() < MAX_SAVED_STATES) {
                        saved.push(state.copy());
                    }
                    break;
                case "Q":
                    if (!saved.isEmpty()) {
                        state = saved.pop();
                    }
                    break;
                case "cm":
                    double[] m = matrix(operands, 0);
                    if (m != null) {
                        state.ctm = multiply(m, state.ctm);
                    }
                    break;
                case "BT":
                    tm = identity();
                    tlm = identity();
                    break;
                case "Tf":
                    if (operands.size() >= 2) {
                        state.font = font(resources, PdfObjects.name(operands.get(operands.size() - 2)), localFonts);
                        state.fontSize = number(operands, operands.size() - 1, state.fontSize);
                    }
                    break;
                case "Tc":
                    state.charSpacing = number(operands, 0, state.charSpacing);
                    break;
                case "Tw":
                    state.wordSpacing = number(operands, 0, state.wordSpacing);
                    break;
                case "Tz":
                    state.horizontalScale = number(operands, 0, state.horizontalScale * 100) / 100;
                    break;
                case "TL":
                    state.leading = number(operands, 0, state.leading);
                    break;
                case "Ts":
                    state.rise = number(operands, 0, state.rise);
                    break;
                case "Td":
                    translateLine(tlm, number(operands, 0, 0), number(operands, 1, 0));
                    tm = tlm.clone();
                    break;
                case "TD":
                    state.leading = -number(operands, 1, 0);
                    translateLine(tlm, number(operands, 0, 0), number(operands, 1, 0));
                    tm = tlm.clone();
                    break;
                case "Tm":
                    double[] text = matrix(operands, 0);
                    if (text != null) {
                        tlm = text;
                        tm = text.clone();
                    }
                    break;
                case "T*":
                    translateLine(tlm, 0, -state.leading);
                    tm = tlm.clone();
                    break;
                case "Tj":
                    show(lastString(operands), state, tm, out);
                    break;
                case "'":
                    translateLine(tlm, 0, -state.leading);
                    tm = tlm.clone();
                    show(lastString(operands), state, tm, out);
                    break;
                case "\"":
                    state.wordSpacing = number(operands, 0, state.wordSpacing);
                    state.charSpacing = number(operands, 1, state.charSpacing);
                    translateLine(tlm, 0, -state.leading);
                    tm = tlm.clone();
                    show(lastString(operands), state, tm, out);
                    break;
                case "TJ":
                    if (!operands.isEmpty() && operands.get(operands.size() - 1) instanceof PdfArray) {
                        showArray((PdfArray) operands.get(operands.size() - 1), state, tm, out);
                    }
                    break;
                case "Do":
                    if (!operands.isEmpty()) {
                        form(PdfObjects.name(operands.get(operands.size() - 1)), resources, state, out, depth, forms);
                    }
                    break;
                case "BI":
                    skipInlineImage(parser);
                    break;
                default:
                    // paths, colours, marked content and the rest draw no text
                    break;
            }
            operands.clear();
        }
    }

    // ---------------------------------------------------------------- showing text

    private void show(byte @Nullable [] string, State state, double[] tm, TextCollector out) {
        if (string == null) {
            return;
        }
        PdfFont font = state.font;
        if (font == null) {
            font = fallback();
        }
        double size = state.fontSize;
        double scale = state.horizontalScale;
        boolean vertical = font.isVertical();
        int pos = 0;
        while (pos < string.length) {
            long packed = font.next(string, pos);
            int length = (int) (packed >>> 32);
            int code = (int) packed;
            pos += Math.max(1, length);
            String text = font.text(code, length);
            boolean wordSpace = length == 1 && code == 32;

            // text rendering matrix without the font size: text space to device space
            double[] m = multiply(tm, state.ctm);
            double x = state.rise * m[2] + m[4];
            double y = state.rise * m[3] + m[5];
            double spacing = state.charSpacing + (wordSpace ? state.wordSpacing : 0);
            if (!vertical) {
                double glyphWidth = font.width(code, length) * size * scale;
                double tx = glyphWidth + spacing * scale;
                double directionLength = length(m[0], m[1]);
                double dirX = directionLength > 0 ? m[0] / directionLength : 1;
                double dirY = directionLength > 0 ? m[1] / directionLength : 0;
                double glyphSize = Math.abs(size) * length(m[2], m[3]) * font.sizeScale();
                // gaps are measured from where the glyph ends, not where character spacing moves the pen:
                // producers that position words one by one also use Tc, and viewers see the gap
                out.glyph(text, x, y, glyphWidth * m[0], glyphWidth * m[1], dirX, dirY, glyphSize);
                tm[4] += tx * tm[0];
                tm[5] += tx * tm[1];
            } else {
                double glyphHeight = font.verticalAdvance(code, length) * size;
                double ty = glyphHeight + spacing;
                double directionLength = length(m[2], m[3]);
                double dirX = directionLength > 0 ? -m[2] / directionLength : 0;
                double dirY = directionLength > 0 ? -m[3] / directionLength : -1;
                double glyphSize = Math.abs(size) * length(m[0], m[1]) * font.sizeScale();
                out.glyph(text, x, y, glyphHeight * m[2], glyphHeight * m[3], dirX, dirY, glyphSize);
                tm[4] += ty * tm[2];
                tm[5] += ty * tm[3];
            }
        }
    }

    private void showArray(PdfArray array, State state, double[] tm, TextCollector out) {
        PdfFont font = state.font;
        boolean vertical = font != null && font.isVertical();
        for (int i = 0; i < array.size(); i++) {
            Object item = array.get(i);
            if (item instanceof PdfString) {
                show(((PdfString) item).bytes, state, tm, out);
            } else if (item instanceof Number) {
                double adjustment = ((Number) item).doubleValue();
                if (vertical) {
                    double ty = -adjustment / 1000 * state.fontSize;
                    tm[4] += ty * tm[2];
                    tm[5] += ty * tm[3];
                } else {
                    double tx = -adjustment / 1000 * state.fontSize * state.horizontalScale;
                    tm[4] += tx * tm[0];
                    tm[5] += tx * tm[1];
                }
                if (adjustment < TJ_WORD_SPACE) {
                    out.requestSpace();
                }
            }
        }
    }

    private static byte @Nullable [] lastString(List<Object> operands) {
        if (operands.isEmpty()) {
            return null;
        }
        Object last = operands.get(operands.size() - 1);
        return last instanceof PdfString ? ((PdfString) last).bytes : null;
    }

    // ---------------------------------------------------------------- resources

    private PdfFont font(@Nullable PdfDict resources, @Nullable String name, Map<String, PdfFont> localFonts) {
        if (resources == null || name == null) {
            return fallback();
        }
        PdfFont local = localFonts.get(name);
        if (local != null) {
            return local;
        }
        PdfDict fonts = resources.dict("Font", file);
        Object raw = fonts == null ? null : fonts.get(name);
        PdfFont font = raw instanceof PdfRef ? fontsByRef.get(raw) : null;
        if (font == null) {
            PdfDict dict = PdfObjects.dict(file.resolve(raw));
            if (dict == null) {
                font = fallback();
            } else {
                try {
                    font = FontLoader.load(dict, file);
                } catch (CancelledException | UncheckedIOException e) {
                    throw e;
                } catch (RuntimeException e) {
                    // a font that cannot be understood still lets the text around it be read
                    font = fallback();
                }
                if (raw instanceof PdfRef) {
                    fontsByRef.put((PdfRef) raw, font);
                }
            }
        }
        localFonts.put(name, font);
        return font;
    }

    private PdfFont fallback() {
        PdfFont font = fallbackFont;
        if (font == null) {
            font = FontLoader.fallback();
            fallbackFont = font;
        }
        return font;
    }

    private void form(@Nullable String name, @Nullable PdfDict resources, State state, TextCollector out, int depth,
                      Set<Integer> forms) {
        if (name == null || resources == null || depth >= MAX_FORM_DEPTH) {
            return;
        }
        PdfDict xobjects = resources.dict("XObject", file);
        Object raw = xobjects == null ? null : xobjects.get(name);
        Object resolved = file.resolve(raw);
        if (!(resolved instanceof PdfStream)) {
            return;
        }
        PdfStream stream = (PdfStream) resolved;
        if (!"Form".equals(stream.dict.name("Subtype", file))) {
            return;
        }
        Integer key = raw instanceof PdfRef ? ((PdfRef) raw).number : null;
        if (key != null && forms.contains(key)) {
            return;
        }
        byte[] data = file.decoded(stream);
        if (data == null || data.length == 0) {
            return;
        }
        State inner = state.copy();
        PdfArray matrixArray = stream.dict.array("Matrix", file);
        if (matrixArray != null && matrixArray.size() == 6) {
            double[] m = new double[6];
            for (int i = 0; i < 6; i++) {
                m[i] = matrixArray.number(i, file, i == 0 || i == 3 ? 1 : 0);
            }
            inner.ctm = multiply(m, state.ctm);
        }
        PdfDict formResources = stream.dict.dict("Resources", file);
        if (key != null) {
            forms.add(key);
        }
        try {
            run(data, formResources != null ? formResources : resources, inner, out, depth + 1, forms);
        } finally {
            if (key != null) {
                forms.remove(key);
            }
        }
    }

    // ---------------------------------------------------------------- inline images

    /**
     * Skips {@code BI <dict> ID <data> EI}. The data is binary and has no length unless the
     * dictionary gives one, so the end is the first {@code EI} between white space that is followed
     * by something that looks like content again.
     */
    private static void skipInlineImage(ObjectParser parser) {
        Lexer lexer = parser.lexer;
        Source source = lexer.source;
        long declared = -1;
        Object previous = null;
        while (true) {
            Object item = parser.next();
            if (item == Keyword.EOF) {
                return;
            }
            if (item instanceof Keyword && ((Keyword) item).is("ID")) {
                break;
            }
            if (previous instanceof PdfName && item instanceof Number
                    && (((PdfName) previous).is("L") || ((PdfName) previous).is("Length"))) {
                declared = ((Number) item).longValue();
            }
            previous = item;
        }
        // a single white-space byte separates ID from the data
        source.read();
        long start = source.position();
        if (declared >= 0 && start + declared <= source.length()) {
            source.seek(start + declared);
            long afterData = source.position();
            lexer.skipWhitespace();
            if (source.read() == 'E' && source.read() == 'I' && !Lexer.isRegular(source.peek())) {
                return;
            }
            source.seek(afterData);
            start = afterData;
        }
        long length = source.length();
        for (long p = start; p + 1 < length; p++) {
            if (source.at(p) != 'E' || source.at(p + 1) != 'I') {
                continue;
            }
            int before = p == start ? ' ' : source.at(p - 1);
            int after = source.at(p + 2);
            if (!(Lexer.isWhitespace(before) || before == '>') || !(after < 0 || Lexer.isWhitespace(after))) {
                continue;
            }
            if (looksLikeContent(source, p + 2)) {
                source.seek(p + 2);
                return;
            }
        }
        source.seek(length);
    }

    private static boolean looksLikeContent(Source source, long from) {
        for (long p = from; p < from + 32; p++) {
            int c = source.at(p);
            if (c < 0) {
                return true;
            }
            if (!(c >= 0x20 && c < 0x7F) && !Lexer.isWhitespace(c)) {
                return false;
            }
        }
        return true;
    }

    // ---------------------------------------------------------------- matrices

    private static double[] identity() {
        return new double[]{1, 0, 0, 1, 0, 0};
    }

    /** {@code a × b} in the PDF convention, where a point is a row vector multiplied from the left. */
    static double[] multiply(double[] a, double[] b) {
        return new double[]{
                a[0] * b[0] + a[1] * b[2],
                a[0] * b[1] + a[1] * b[3],
                a[2] * b[0] + a[3] * b[2],
                a[2] * b[1] + a[3] * b[3],
                a[4] * b[0] + a[5] * b[2] + b[4],
                a[4] * b[1] + a[5] * b[3] + b[5]};
    }

    /** {@code Tlm = [1 0 0 1 tx ty] × Tlm}. */
    private static void translateLine(double[] tlm, double tx, double ty) {
        tlm[4] += tx * tlm[0] + ty * tlm[2];
        tlm[5] += tx * tlm[1] + ty * tlm[3];
    }

    private static double @Nullable [] matrix(List<Object> operands, int from) {
        if (operands.size() < from + 6) {
            return null;
        }
        int start = operands.size() - 6;
        double[] m = new double[6];
        for (int i = 0; i < 6; i++) {
            Object value = operands.get(start + i);
            if (!(value instanceof Number)) {
                return null;
            }
            m[i] = ((Number) value).doubleValue();
            if (Double.isNaN(m[i]) || Double.isInfinite(m[i])) {
                return null;
            }
        }
        return m;
    }

    private static double number(List<Object> operands, int index, double fallback) {
        if (index >= operands.size()) {
            return fallback;
        }
        Object value = operands.get(index);
        return value instanceof Number ? ((Number) value).doubleValue() : fallback;
    }

    /**
     * The length of a vector. {@code Math.hypot} guards against overflow no page matrix comes near and was
     * a tenth of reading a text-heavy PDF.
     */
    private static double length(double x, double y) {
        return Math.sqrt(x * x + y * y);
    }
}
