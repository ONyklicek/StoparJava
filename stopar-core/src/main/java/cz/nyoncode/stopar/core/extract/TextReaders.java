package cz.nyoncode.stopar.core.extract;

import cz.nyoncode.stopar.core.annotation.ThreadSafe;
import cz.nyoncode.stopar.core.io.RandomInput;
import cz.nyoncode.stopar.core.util.Charsets;
import cz.nyoncode.stopar.core.util.Chars;
import cz.nyoncode.stopar.core.text.Syntax;
import cz.nyoncode.stopar.core.util.Lists;
import cz.nyoncode.stopar.core.util.Texts;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The readers that need nothing but the bytes: plain text and source code, markup, RTF, saved
 * e-mail, and the binary formats that only the crude scan can get anything out of.
 */
@ThreadSafe
public final class TextReaders implements DocumentReader {

    /**
     * Anything whose bytes are text. Source and configuration files belong here as much as .txt does:
     * a project folder is full of them, and a search that silently skips .php looks broken.
     */
    public static final List<String> PLAIN = Lists.of(
            // documents and data
            ".txt", ".csv", ".tsv", ".log", ".md", ".json", ".jsonl", ".ndjson", ".sql",
            // configuration
            ".ini", ".cfg", ".conf", ".properties", ".yml", ".yaml", ".toml", ".env", ".out", ".err", ".dtd",
            // web and scripting
            ".php", ".js", ".mjs", ".cjs", ".ts", ".tsx", ".jsx", ".css", ".scss", ".less",
            ".py", ".rb", ".pl", ".lua", ".sh", ".ps1", ".psm1", ".bat", ".cmd",
            // compiled languages
            ".cs", ".vb", ".java", ".kt", ".go", ".rs", ".swift", ".c", ".h", ".cpp", ".hpp",
            // project and build files
            ".sln", ".gradle", ".gradle.kts",
            ".cmake", ".make", ".mk", ".gemspec", ".podspec", ".cabal",
            // more languages
            ".kts", ".scala", ".clj", ".cljs", ".ex", ".exs", ".erl", ".dart", ".r", ".jl",
            ".groovy", ".f90", ".pas", ".asm", ".vbs", ".ahk", ".m",
            // infrastructure and schemas
            ".tf", ".tfvars", ".hcl", ".proto", ".graphql", ".gql", ".prisma", ".dbml",
            // patches, notebooks and prose
            ".patch", ".diff", ".ipynb", ".rst", ".adoc", ".tex", ".bib", ".mdx", ".markdown",
            // dotfiles: the extension of a dotfile is its whole name
            ".gitignore", ".gitattributes", ".gitmodules", ".dockerignore", ".editorconfig",
            ".npmrc", ".nvmrc", ".prettierrc", ".eslintrc", ".babelrc", ".htaccess",
            // no extension at all: Dockerfile, Makefile, LICENSE, CHANGELOG
            "");

    /** Read through the tag stripper, so the markup itself does not end up in previews. */
    public static final List<String> MARKUP = Lists.of(
            ".htm", ".html", ".xhtml", ".svg", ".vue", ".svelte", ".astro",
            ".jsp", ".asp", ".aspx", ".cshtml", ".razor", ".phtml",
            ".twig", ".erb", ".haml", ".pug", ".hbs", ".mustache", ".ejs", ".tpl");

    /**
     * XML that holds data rather than a page: exports, configuration, project files. Read line by line
     * as it is written, element names and attributes included, with entities decoded — whoever searches
     * a web.config for {@code connectionString} means the attribute, and an invoice for "Novák &amp; syn"
     * means the text. Locations are the real line numbers, so the preview can show the lines themselves.
     */
    public static final List<String> XML = Lists.copyOf(Syntax.xmlExtensions());

    /** Binary formats nothing reads structurally; the crude scan digs their text out. */
    public static final List<String> BINARY_ONLY = Lists.of(".ppt", ".pps", ".msg", ".xlsb");

    /**
     * The longest run of characters treated as one line. A minified script or a one-line export has no
     * line breaks at all, and without this the whole file would arrive as a single block.
     */
    static final int MAX_LINE_CHARS = 64 * 1024;

    private static final Set<String> MARKUP_BREAKS = new HashSet<>(Arrays.asList(
            "br", "hr", "/p", "/div", "/tr", "/li", "/td", "/th", "/section", "/article",
            "/blockquote", "/h1", "/h2", "/h3", "/h4", "/h5", "/h6", "/table", "/ul", "/ol",
            "/title", "/option", "/label", "/figcaption", "/pre", "/dd", "/dt"));

    private static final Set<String> SKIPPED_DESTINATIONS = new HashSet<>(Arrays.asList(
            "fonttbl", "colortbl", "stylesheet", "pict", "info", "themedata", "colorschememapping",
            "latentstyles", "datastore", "generator", "listtable", "listoverridetable", "rsidtbl",
            "mmathPr", "objdata", "xmlnstbl", "filetbl", "revtbl"));

    private static final Pattern ANSI_CODE_PAGE = Pattern.compile("\\\\ansicpg(\\d+)");

    private static final Set<String> EXTENSIONS;

    static {
        Set<String> all = new LinkedHashSet<>();
        all.addAll(PLAIN);
        all.addAll(MARKUP);
        all.addAll(XML);
        all.addAll(BINARY_ONLY);
        all.add(".rtf");
        all.add(".eml");
        EXTENSIONS = Collections.unmodifiableSet(all);
    }

    @Override
    public String id() {
        return "text";
    }

    @Override
    public Set<String> extensions() {
        return EXTENSIONS;
    }

    @Override
    public boolean hasBinaryFallback(String extension) {
        return BINARY_ONLY.contains(extension);
    }

    @Override
    public void read(String extension, RandomInput input, ReadContext context, BlockSink sink) throws IOException {
        if (extension.equals(".rtf")) {
            richText(input, sink);
        } else if (extension.isEmpty()) {
            textIfNotBinary(input, sink);
        } else if (PLAIN.contains(extension)) {
            textLines(input, sink);
        } else if (MARKUP.contains(extension)) {
            html(input, false, sink);
        } else if (XML.contains(extension)) {
            xmlLines(input, sink);
        } else if (extension.equals(".eml")) {
            email(input, sink);
        } else {
            BinaryScan.scan(input, sink);
        }
    }

    // ---------------------------------------------------------------- plain text

    /**
     * Dockerfile, Makefile, LICENSE and friends carry no extension, so the opening kilobytes decide. A
     * file that is not text costs one 8 kB read to find that out.
     */
    static void textIfNotBinary(RandomInput input, BlockSink sink) throws IOException {
        if (readsAsText(input)) {
            textLines(input, sink);
        }
    }

    private static boolean readsAsText(RandomInput input) throws IOException {
        byte[] probe = new byte[(int) Math.min(8192, input.length())];
        int read = 0;
        while (read < probe.length) {
            int n = input.read(read, probe, read, probe.length - read);
            if (n <= 0) {
                break;
            }
            read += n;
        }
        return looksLikeText(probe, read);
    }

    /**
     * A NUL byte gives a binary away outright, but plenty of them have none in the first kilobytes —
     * a run of other control characters is the second sign.
     */
    private static boolean looksLikeText(byte[] probe, int read) {
        if (read == 0) {
            return false;
        }
        int odd = 0;
        for (int i = 0; i < read; i++) {
            int b = probe[i] & 0xFF;
            if (b == 0) {
                return false;
            }
            if (b < 0x20 && b != 0x09 && b != 0x0A && b != 0x0D && b != 0x0C) {
                odd++;
            }
        }
        return odd * 20 <= read;
    }

    /**
     * Every line of the file, blanks included, produced as the input goes past. Handles all three line
     * endings and joins a CR/LF pair split across two reads.
     *
     * <p>Most files a search opens are a few kilobytes, and a line almost always ends inside the chunk it
     * began in: the chunk is sized to the file, and such a line becomes a string straight from it. Only
     * a line that runs on into the next chunk goes through the builder.
     */
    public static void rawLines(RandomInput input, Consumer<String> lines) throws IOException {
        TextDecoding decoding = TextDecoding.detect(input);
        try (Reader reader = decoding.open(input)) {
            char[] chunk = new char[chunkSize(input)];
            StringBuilder line = new StringBuilder();
            boolean afterCarriageReturn = false;
            int read;
            while ((read = reader.read(chunk, 0, chunk.length)) > 0) {
                int start = afterCarriageReturn && chunk[0] == '\n' ? 1 : 0;
                afterCarriageReturn = false;
                for (int i = start; i < read; i++) {
                    char c = chunk[i];
                    if (c != '\n' && c != '\r') {
                        continue;
                    }
                    if (line.length() == 0 && i - start < MAX_LINE_CHARS) {
                        lines.accept(new String(chunk, start, i - start));
                    } else {
                        append(line, chunk, start, i, lines);
                        lines.accept(line.toString());
                        line.setLength(0);
                    }
                    if (c == '\r') {
                        if (i + 1 < read) {
                            if (chunk[i + 1] == '\n') {
                                i++;
                            }
                        } else {
                            afterCarriageReturn = true;
                        }
                    }
                    start = i + 1;
                }
                append(line, chunk, start, read, lines);
            }
            if (line.length() > 0) {
                lines.accept(line.toString());
            }
        }
    }

    /** Appends a run of characters, handing a line on each time it reaches {@link #MAX_LINE_CHARS}. */
    private static void append(StringBuilder line, char[] chunk, int from, int to, Consumer<String> lines) {
        while (from < to) {
            int count = Math.min(MAX_LINE_CHARS - line.length(), to - from);
            line.append(chunk, from, count);
            from += count;
            if (line.length() >= MAX_LINE_CHARS) {
                lines.accept(line.toString());
                line.setLength(0);
            }
        }
    }

    /** No more characters than the file has bytes, and never more than 16 kB at a time. */
    private static int chunkSize(RandomInput input) throws IOException {
        return (int) Math.max(16, Math.min(16384, input.length() + 1));
    }

    static void textLines(RandomInput input, BlockSink sink) throws IOException {
        int[] number = {0};
        rawLines(input, line -> {
            number[0]++;
            if (Texts.hasText(line)) {
                sink.accept("Řádek " + number[0], line);
            }
        });
    }

    /** XML as written, a block per line numbered as in the file, entities decoded. */
    static void xmlLines(RandomInput input, BlockSink sink) throws IOException {
        int[] number = {0};
        rawLines(input, line -> {
            number[0]++;
            if (Texts.hasText(line)) {
                sink.accept("Řádek " + number[0], line.indexOf('&') >= 0 ? HtmlEntities.decode(line) : line);
            }
        });
    }

    /** Splits already-assembled text into numbered lines. Only RTF needs this. */
    private static void lines(String text, BlockSink sink) {
        int number = 0;
        int start = 0;
        while (start <= text.length()) {
            int end = text.indexOf('\n', start);
            if (end < 0) {
                end = text.length();
            }
            number++;
            String line = text.substring(start, end);
            if (line.endsWith("\r")) {
                line = line.substring(0, line.length() - 1);
            }
            if (Texts.hasText(line)) {
                sink.accept("Řádek " + number, line);
            }
            start = end + 1;
        }
    }

    // ---------------------------------------------------------------- markup

    /**
     * Strips the markup as the file streams past. Script and style bodies are dropped, comments with
     * them, and entities are decoded once per line.
     */
    static void html(RandomInput input, boolean attributesAreData, BlockSink sink) throws IOException {
        // A tag is normally read only far enough to know its name. Where the attributes are the data,
        // the whole of it has to fit.
        int tagLimit = attributesAreData ? 16384 : 256;
        TextDecoding decoding = TextDecoding.detect(input);

        try (Reader reader = decoding.open(input)) {
            char[] chunk = new char[chunkSize(input)];
            StringBuilder text = new StringBuilder();
            StringBuilder tag = new StringBuilder();
            int number = 1;
            boolean inTag = false;
            boolean inComment = false;
            String skipUntil = null;

            while (true) {
                int read = reader.read(chunk, 0, chunk.length);
                if (read <= 0) {
                    break;
                }
                for (int i = 0; i < read; i++) {
                    char c = chunk[i];

                    if (inComment) {
                        if (c == '>' && tag.length() >= 2 && tag.charAt(tag.length() - 1) == '-'
                                && tag.charAt(tag.length() - 2) == '-') {
                            inComment = false;
                            inTag = false;
                            tag.setLength(0);
                            continue;
                        }
                        if (tag.length() < 8) {
                            tag.append(c);
                        } else {
                            tag.setCharAt(0, tag.charAt(tag.length() - 1));
                            tag.setCharAt(1, c);
                            tag.setLength(2);
                        }
                        continue;
                    }

                    if (inTag) {
                        if (c != '>') {
                            if (tag.length() < tagLimit) {
                                tag.append(c);
                            }
                            if (tag.length() == 3 && tag.charAt(0) == '!' && tag.charAt(1) == '-' && tag.charAt(2) == '-') {
                                inComment = true;
                                tag.setLength(0);
                            }
                            continue;
                        }

                        inTag = false;
                        String name = tagName(tag);
                        boolean selfClosing = tag.length() > 0 && tag.charAt(tag.length() - 1) == '/';

                        if (attributesAreData && skipUntil == null) {
                            attributeValues(tag, text);
                        }
                        tag.setLength(0);

                        if (skipUntil != null) {
                            if (name.equals(skipUntil)) {
                                skipUntil = null;
                            }
                            continue;
                        }
                        if (name.equals("script") || name.equals("style")) {
                            if (!selfClosing) {
                                skipUntil = "/" + name;
                            }
                            continue;
                        }
                        if (MARKUP_BREAKS.contains(name)) {
                            if (Texts.hasText(text)) {
                                sink.accept("Řádek " + number, decode(text));
                                number++;
                            }
                            text.setLength(0);
                        } else if (text.length() > 0 && text.charAt(text.length() - 1) != ' ') {
                            text.append(' ');
                        }
                        continue;
                    }

                    if (c == '<') {
                        inTag = true;
                        tag.setLength(0);
                        continue;
                    }
                    if (skipUntil != null) {
                        continue;
                    }
                    if (c == '\n' || c == '\r') {
                        if (text.length() > 0 && text.charAt(text.length() - 1) != ' ') {
                            text.append(' ');
                        }
                        continue;
                    }
                    text.append(c);
                    if (text.length() >= MAX_LINE_CHARS) {
                        sink.accept("Řádek " + number, decode(text));
                        number++;
                        text.setLength(0);
                    }
                }
            }
            if (Texts.hasText(text)) {
                sink.accept("Řádek " + number, decode(text));
            }
        }
    }

    /**
     * Appends what the attributes of a tag hold, so the value of {@code <faktura cislo="2026/14">} can
     * be found by typing the number. Namespaces are left out: every element carries them.
     */
    private static void attributeValues(StringBuilder tag, StringBuilder text) {
        for (int i = 0; i < tag.length(); i++) {
            if (tag.charAt(i) != '=') {
                continue;
            }
            int nameEnd = i;
            while (nameEnd > 0 && Chars.isWhiteSpace(tag.charAt(nameEnd - 1))) {
                nameEnd--;
            }
            int nameStart = nameEnd;
            while (nameStart > 0 && !Chars.isWhiteSpace(tag.charAt(nameStart - 1))) {
                nameStart--;
            }
            int value = i + 1;
            while (value < tag.length() && Chars.isWhiteSpace(tag.charAt(value))) {
                value++;
            }
            if (value >= tag.length()) {
                break;
            }
            char quote = tag.charAt(value);
            if (quote != '"' && quote != '\'') {
                continue;
            }
            int end = value + 1;
            while (end < tag.length() && tag.charAt(end) != quote) {
                end++;
            }
            if (end > value + 1 && !isNamespace(tag.substring(nameStart, Math.max(nameStart, nameEnd)))) {
                if (text.length() > 0 && text.charAt(text.length() - 1) != ' ') {
                    text.append(' ');
                }
                text.append(tag, value + 1, end);
            }
            i = end;
        }
    }

    private static boolean isNamespace(String name) {
        return Texts.startsWithIgnoreCase(name, "xmlns") || Texts.startsWithIgnoreCase(name, "xsi:");
    }

    private static String decode(StringBuilder text) {
        return Texts.trim(HtmlEntities.decode(text.toString()));
    }

    /** The element name of a tag body, lower-cased, with a closing slash kept. */
    private static String tagName(StringBuilder tag) {
        int end = 0;
        while (end < tag.length() && !Chars.isWhiteSpace(tag.charAt(end)) && !(end > 0 && tag.charAt(end) == '/')) {
            end++;
        }
        StringBuilder name = new StringBuilder(end);
        for (int i = 0; i < end; i++) {
            name.append(Character.toLowerCase(tag.charAt(i)));
        }
        return name.toString();
    }

    // ---------------------------------------------------------------- e-mail

    /**
     * Read line by line. Quoted-printable is switched on once the message says it uses it, which is in
     * the headers and therefore always ahead of the body; a line ending in "=" continues into the next.
     */
    static void email(RandomInput input, BlockSink sink) throws IOException {
        int[] number = {0};
        boolean[] quoted = {false};
        StringBuilder pending = new StringBuilder();

        rawLines(input, raw -> {
            number[0]++;
            if (!quoted[0] && Texts.containsIgnoreCase(raw, "quoted-printable")) {
                quoted[0] = true;
            }
            String line = raw;
            if (quoted[0]) {
                if (line.endsWith("=") && pending.length() < MAX_LINE_CHARS) {
                    pending.append(line, 0, line.length() - 1);
                    return;
                }
                if (pending.length() > 0) {
                    pending.append(line);
                    line = pending.toString();
                    pending.setLength(0);
                }
                line = decodeQuotedPrintable(line);
            }
            if (Texts.hasText(line)) {
                sink.accept("Řádek " + number[0], line);
            }
        });

        if (Texts.hasText(pending)) {
            sink.accept("Řádek " + number[0], decodeQuotedPrintable(pending.toString()));
        }
    }

    private static String decodeQuotedPrintable(String source) {
        StringBuilder sb = new StringBuilder(source.length());
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        for (int i = 0; i < source.length(); i++) {
            if (source.charAt(i) == '=' && i + 2 < source.length()) {
                int hi = Character.digit(source.charAt(i + 1), 16);
                int lo = Character.digit(source.charAt(i + 2), 16);
                if (hi >= 0 && lo >= 0) {
                    bytes.write(hi * 16 + lo);
                    i += 2;
                    continue;
                }
            }
            flush(bytes, sb);
            sb.append(source.charAt(i));
        }
        flush(bytes, sb);
        return sb.toString();
    }

    private static void flush(ByteArrayOutputStream bytes, StringBuilder sb) {
        if (bytes.size() > 0) {
            sb.append(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
            bytes.reset();
        }
    }

    // ---------------------------------------------------------------- RTF

    /**
     * A small RTF reader: control words, {@code \'XX} bytes decoded through the code page declared by
     * {@code \ansicpg}, {@code \\uN} escapes, and the destination groups (font tables, pictures,
     * metadata) skipped wholesale.
     */
    static void richText(RandomInput input, BlockSink sink) throws IOException {
        byte[] raw = input.readAll(Integer.MAX_VALUE);
        String source = new String(raw, Charsets.ANSI);

        int declared = 1252;
        Matcher cp = ANSI_CODE_PAGE.matcher(source);
        if (cp.find()) {
            try {
                declared = Integer.parseInt(cp.group(1));
            } catch (NumberFormatException e) {
                declared = 1252;
            }
        }
        Charset found = Charsets.codePage(declared);
        Charset bytesCharset = found == null ? Charsets.ANSI : found;

        StringBuilder text = new StringBuilder();
        int skipDepth = -1;
        int depth = 0;
        int skipNext = 0;
        ByteArrayOutputStream pending = new ByteArrayOutputStream();

        for (int i = 0; i < source.length(); i++) {
            char c = source.charAt(i);

            if (c == '{') {
                depth++;
                continue;
            }
            if (c == '}') {
                flushBytes(pending, bytesCharset, text);
                if (skipDepth >= 0 && depth <= skipDepth) {
                    skipDepth = -1;
                }
                depth--;
                continue;
            }

            if (c == '\\') {
                if (i + 1 >= source.length()) {
                    break;
                }
                char next = source.charAt(i + 1);

                if (next == '\'' && i + 3 < source.length()) {
                    int hi = Character.digit(source.charAt(i + 2), 16);
                    int lo = Character.digit(source.charAt(i + 3), 16);
                    if (hi >= 0 && lo >= 0) {
                        if (skipDepth < 0 && skipNext == 0) {
                            pending.write(hi * 16 + lo);
                        } else if (skipNext > 0) {
                            skipNext--;
                        }
                    }
                    i += 3;
                    continue;
                }

                if (next == '\\' || next == '{' || next == '}') {
                    if (skipDepth < 0) {
                        flushBytes(pending, bytesCharset, text);
                        text.append(next);
                    }
                    i++;
                    continue;
                }

                // control word: letters, optional signed number, optional single space
                int start = i + 1;
                int end = start;
                while (end < source.length() && Character.isLetter(source.charAt(end))) {
                    end++;
                }
                String word = source.substring(start, end);

                int numberStart = end;
                if (numberStart < source.length() && source.charAt(numberStart) == '-') {
                    numberStart++;
                }
                int numberEnd = numberStart;
                while (numberEnd < source.length() && Character.isDigit(source.charAt(numberEnd))) {
                    numberEnd++;
                }
                boolean hasNumber = numberEnd > numberStart;
                int number = 0;
                if (hasNumber) {
                    try {
                        number = Integer.parseInt(source.substring(end, numberEnd));
                    } catch (NumberFormatException e) {
                        number = 0;
                    }
                }

                i = numberEnd - 1;
                if (numberEnd < source.length() && source.charAt(numberEnd) == ' ') {
                    i = numberEnd;
                }
                flushBytes(pending, bytesCharset, text);

                if (SKIPPED_DESTINATIONS.contains(word) && skipDepth < 0) {
                    skipDepth = depth;
                    continue;
                }
                if (skipDepth >= 0) {
                    continue;
                }

                switch (word) {
                    case "u":
                        if (hasNumber) {
                            int code = number < 0 ? number + 65536 : number;
                            if (code > 0 && code <= 0xFFFF) {
                                text.append((char) code);
                            }
                            skipNext = 1;
                        }
                        break;
                    case "par":
                    case "line":
                    case "sect":
                    case "row":
                        text.append('\n');
                        break;
                    case "tab":
                    case "cell":
                        text.append('\t');
                        break;
                    case "uc":
                        if (hasNumber) {
                            skipNext = 0;
                        }
                        break;
                    default:
                        break;
                }
                continue;
            }

            if (skipDepth >= 0) {
                continue;
            }
            if (c == '\r' || c == '\n') {
                continue;
            }
            if (skipNext > 0) {
                skipNext--;
                continue;
            }
            flushBytes(pending, bytesCharset, text);
            text.append(c);
        }

        flushBytes(pending, bytesCharset, text);
        lines(text.toString(), sink);
    }

    private static void flushBytes(ByteArrayOutputStream pending, Charset charset, StringBuilder text) {
        if (pending.size() > 0) {
            text.append(new String(pending.toByteArray(), charset));
            pending.reset();
        }
    }
}
