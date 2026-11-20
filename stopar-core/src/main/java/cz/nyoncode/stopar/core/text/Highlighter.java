package cz.nyoncode.stopar.core.text;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;
import cz.nyoncode.stopar.core.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Colours lines of text one at a time. Line by line because that is how both the preview and the log
 * reader have them; a comment or a tag that runs on over the end of a line is carried in the
 * {@link State} to the next one.
 *
 * <p>Deliberately forgiving: it never fails on what it does not understand, it only stops colouring
 * it. A slice of a file starts mid-way, so it cannot know what came before.
 */
public final class Highlighter {

    private static final TokenKind[] KINDS = TokenKind.values();

    private static final Set<String> CODE_KEYWORDS = new HashSet<>(Arrays.asList(
            "abstract", "as", "async", "await", "break", "case", "catch", "class", "const", "continue", "def",
            "default", "do", "else", "enum", "export", "extends", "final", "finally", "fn", "for", "foreach",
            "from", "func", "function", "go", "if", "impl", "implements", "import", "in", "instanceof",
            "interface", "internal", "is", "let", "match", "module", "namespace", "new", "override", "package",
            "private", "protected", "public", "readonly", "return", "sealed", "static", "struct", "super",
            "switch", "this", "throw", "throws", "trait", "try", "type", "typeof", "using", "val", "var",
            "virtual", "void", "when", "where", "while", "with", "yield", "int", "long", "double", "float",
            "boolean", "bool", "char", "byte", "short", "string", "object", "echo", "elif", "lambda", "not",
            "and", "or", "pass", "raise", "self", "then", "fi", "done", "esac", "local", "set", "end"));

    private static final Set<String> CONSTANTS = new HashSet<>(Arrays.asList(
            "true", "false", "null", "nil", "none", "undefined", "yes", "no", "on", "off", "True", "False",
            "None", "NULL", "TRUE", "FALSE"));

    private static final Set<String> SQL_KEYWORDS = new HashSet<>(Arrays.asList(
            "select", "from", "where", "and", "or", "not", "insert", "into", "values", "update", "set", "delete",
            "create", "alter", "drop", "table", "view", "index", "join", "left", "right", "inner", "outer", "full",
            "on", "as", "group", "by", "order", "having", "limit", "offset", "union", "all", "distinct", "case",
            "when", "then", "else", "end", "is", "null", "in", "like", "between", "exists", "primary", "key",
            "foreign", "references", "default", "begin", "commit", "rollback", "transaction", "procedure",
            "function", "returns", "return", "declare", "if", "while", "with", "top", "asc", "desc", "go", "exec",
            "execute", "trigger", "grant", "revoke", "cascade", "constraint", "unique", "check", "varchar",
            "nvarchar", "int", "integer", "bigint", "decimal", "numeric", "date", "datetime", "timestamp", "text",
            "boolean", "bit", "char", "float", "double"));

    /** ISO, Czech, syslog and Apache stamps; what log lines start with. */
    private static final Pattern TIMESTAMP = Pattern.compile(
            "\\d{4}-\\d{2}-\\d{2}[T ]\\d{1,2}:\\d{2}(?::\\d{2})?(?:[.,]\\d{1,9})?(?:Z|[+-]\\d{2}:?\\d{2})?"
                    + "|\\d{4}/\\d{2}/\\d{2}[ T]\\d{1,2}:\\d{2}(?::\\d{2})?(?:[.,]\\d{1,9})?"
                    + "|\\d{1,2}\\.\\s?\\d{1,2}\\.\\s?\\d{4}(?:[ T]+\\d{1,2}:\\d{2}(?::\\d{2})?(?:[.,]\\d{1,9})?)?"
                    + "|\\d{2}/[A-Z][a-z]{2}/\\d{4}:\\d{2}:\\d{2}:\\d{2}(?: [+-]\\d{4})?"
                    + "|[A-Z][a-z]{2} [A-Z][a-z]{2} +\\d{1,2} \\d{2}:\\d{2}:\\d{2}(?: \\d{4})?"
                    + "|[A-Z][a-z]{2} +\\d{1,2} \\d{2}:\\d{2}:\\d{2}"
                    + "|\\d{4}-\\d{2}-\\d{2}"
                    + "|\\d{1,2}:\\d{2}:\\d{2}(?:[.,]\\d{1,9})?");

    /** A level word on its own: {@code ERROR}, {@code [warn]}, {@code <Info>}, {@code level=error}. */
    private static final Pattern LEVEL = Pattern.compile(
            "(?<![\\w.-])(FATAL|ERROR|ERR|SEVERE|CRITICAL|CRIT|ALERT|EMERG|WARN|WARNING|INFO|INFORMATION|NOTICE"
                    + "|DEBUG|DBG|FINEST|FINER|FINE|CONFIG|TRACE|VERBOSE)(?![\\w-])"
                    + "|(?<=[\\[<(|]|level=|lvl=|severity=|\"level\":\"|\"level\": \")"
                    + "(fatal|error|err|severe|critical|crit|warn|warning|info|notice|debug|trace|verbose"
                    + "|Fatal|Error|Severe|Critical|Warn|Warning|Info|Information|Notice|Debug|Trace|Verbose)"
                    + "(?=[\\]>)|\"\\s,])");

    private static final Pattern THREAD = Pattern.compile("\\[[^\\[\\]]{1,80}\\]");

    private static final Pattern LOGGER = Pattern.compile("(?<![\\w.$])(?:[a-z_][\\w$]*\\.){2,}[A-Za-z_$][\\w$]*(?![\\w(])");

    private static final Pattern EXCEPTION = Pattern.compile(
            "(?<![\\w.$])(?:[a-z_][\\w$]*\\.)*[A-Z][\\w$]*(?:Exception|Error|Throwable|Fault)\\b|Caused by:|Suppressed:"
                    + "|Traceback \\(most recent call last\\):");

    private static final Pattern STACK = Pattern.compile(
            "^\\s+(?:at\\s+\\S.*|\\.\\.\\.\\s+\\d+\\s+(?:more|common frames omitted).*)$"
                    + "|^\\s+File \".*\", line \\d+.*$");

    private static final Pattern FRAME_SOURCE = Pattern.compile("\\(([^()]*:\\d+)\\)");

    private static final Pattern URL = Pattern.compile("\\b(?:https?|ftp|file)://[^\\s\"'<>]+");

    private static final Pattern QUOTED = Pattern.compile("\"(?:[^\"\\\\]|\\\\.){0,400}\"");

    /** What is still open at the end of a line. */
    @NotThreadSafe
    public static final class State {
        /** Inside a block comment of code or SQL, or a markup comment. */
        boolean comment;
        /** Inside a CDATA section. */
        boolean cdata;
        /** Inside a markup tag, between its name and its {@code >}. */
        boolean tag;
        /** Inside a quoted attribute value of a tag, and which quote closes it. */
        char quote;
    }

    private Highlighter() {
    }

    /** The runs of one line, in order, covering every character that is not plain. */
    public static List<Token> line(Syntax syntax, String text, State state) {
        if (text.isEmpty()) {
            return Collections.emptyList();
        }
        byte[] kinds = new byte[text.length()];
        switch (syntax) {
            case XML:
                markup(text, kinds, state);
                break;
            case JSON:
                json(text, kinds);
                break;
            case KEY_VALUE:
                keyValue(text, kinds);
                break;
            case CODE:
                code(text, kinds, state, "//", true, CODE_KEYWORDS, false);
                break;
            case SCRIPT:
                code(text, kinds, state, "#", false, CODE_KEYWORDS, false);
                break;
            case SQL:
                code(text, kinds, state, "--", true, SQL_KEYWORDS, true);
                break;
            case LOG:
                log(text, kinds);
                break;
            default:
                return Collections.emptyList();
        }
        return runs(kinds);
    }

    /** One line, without anything carried over from the line before. */
    public static List<Token> line(Syntax syntax, String text) {
        return line(syntax, text, new State());
    }

    /**
     * The level a log line declares, looked for near its start where loggers put it, or null. A line
     * without one — the second line of a message, a stack frame — belongs to the entry above it.
     */
    public static @Nullable LogLevel level(String line) {
        String head = line.length() > 160 ? line.substring(0, 160) : line;
        Matcher m = LEVEL.matcher(head);
        if (m.find()) {
            return LogLevel.named(m.group(1) != null ? m.group(1) : m.group(2));
        }
        return null;
    }

    /** Whether a log line carries on the entry above it rather than starting one. */
    public static boolean continuesEntry(String line) {
        if (line.isEmpty()) {
            return true;
        }
        char first = line.charAt(0);
        if (first == ' ' || first == '\t') {
            return true;
        }
        return line.startsWith("Caused by:") || line.startsWith("Suppressed:")
                || (EXCEPTION.matcher(line).lookingAt() && !TIMESTAMP.matcher(line).lookingAt());
    }

    // ---------------------------------------------------------------- logs

    private static void log(String text, byte[] kinds) {
        if (STACK.matcher(text).matches()) {
            paint(kinds, 0, text.length(), TokenKind.STACK);
            Matcher frame = FRAME_SOURCE.matcher(text);
            while (frame.find()) {
                paint(kinds, frame.start(1), frame.end(1), TokenKind.LOGGER);
            }
            return;
        }
        paintAll(QUOTED, text, kinds, TokenKind.STRING);
        paintAll(LOGGER, text, kinds, TokenKind.LOGGER);
        paintAll(EXCEPTION, text, kinds, TokenKind.EXCEPTION);
        paintAll(URL, text, kinds, TokenKind.URL);

        String head = text.length() > 200 ? text.substring(0, 200) : text;
        Matcher stamp = TIMESTAMP.matcher(head);
        int stampEnd = 0;
        if (stamp.find() && stamp.start() <= 40) {
            paint(kinds, stamp.start(), stamp.end(), TokenKind.TIMESTAMP);
            stampEnd = stamp.end();
        }
        Matcher level = LEVEL.matcher(head.length() > 160 ? head.substring(0, 160) : head);
        int levelEnd = -1;
        if (level.find()) {
            String word = level.group(1) != null ? level.group(1) : level.group(2);
            LogLevel named = LogLevel.named(word);
            if (named != null) {
                int start = level.group(1) != null ? level.start(1) : level.start(2);
                int end = level.group(1) != null ? level.end(1) : level.end(2);
                paint(kinds, start, end, named.kind());
                levelEnd = end;
            }
        }
        // A bracketed name next to the stamp or the level is the thread.
        Matcher thread = THREAD.matcher(head);
        int from = Math.max(stampEnd, 0);
        while (thread.find(from)) {
            if (thread.start() > Math.max(stampEnd, levelEnd) + 40) {
                break;
            }
            if (kinds[thread.start() + 1] == 0) {
                paint(kinds, thread.start(), thread.end(), TokenKind.THREAD);
            }
            from = thread.end();
        }
    }

    // ---------------------------------------------------------------- markup

    private static void markup(String text, byte[] kinds, State state) {
        int n = text.length();
        int i = 0;
        while (i < n) {
            if (state.comment) {
                int end = text.indexOf("-->", i);
                int stop = end < 0 ? n : end + 3;
                paint(kinds, i, stop, TokenKind.COMMENT);
                state.comment = end < 0;
                i = stop;
                continue;
            }
            if (state.cdata) {
                int end = text.indexOf("]]>", i);
                int stop = end < 0 ? n : end + 3;
                paint(kinds, i, stop, TokenKind.STRING);
                state.cdata = end < 0;
                i = stop;
                continue;
            }
            if (state.tag) {
                i = insideTag(text, kinds, i, state);
                continue;
            }
            char c = text.charAt(i);
            if (c == '<') {
                if (text.startsWith("<!--", i)) {
                    state.comment = true;
                    continue;
                }
                if (text.startsWith("<![CDATA[", i)) {
                    paint(kinds, i, i + 9, TokenKind.PUNCTUATION);
                    state.cdata = true;
                    i += 9;
                    continue;
                }
                if (i + 1 < n && (text.charAt(i + 1) == '?' || text.charAt(i + 1) == '!')) {
                    int end = text.indexOf('>', i);
                    int stop = end < 0 ? n : end + 1;
                    paint(kinds, i, stop, TokenKind.ENTITY);
                    i = stop;
                    continue;
                }
                int nameStart = i + 1;
                if (nameStart < n && text.charAt(nameStart) == '/') {
                    nameStart++;
                }
                int nameEnd = nameStart;
                while (nameEnd < n && isNameChar(text.charAt(nameEnd))) {
                    nameEnd++;
                }
                if (nameEnd == nameStart) {
                    i++;
                    continue;
                }
                paint(kinds, i, nameStart, TokenKind.PUNCTUATION);
                paint(kinds, nameStart, nameEnd, TokenKind.TAG);
                state.tag = true;
                i = nameEnd;
                continue;
            }
            if (c == '&') {
                int end = text.indexOf(';', i);
                if (end > i && end - i <= 10) {
                    paint(kinds, i, end + 1, TokenKind.ENTITY);
                    i = end + 1;
                    continue;
                }
            }
            i++;
        }
    }

    /** Attributes up to the {@code >} that closes the tag; returns where it stopped. */
    private static int insideTag(String text, byte[] kinds, int from, State state) {
        int n = text.length();
        int i = from;
        while (i < n) {
            if (state.quote != 0) {
                int end = text.indexOf(state.quote, i);
                int stop = end < 0 ? n : end + 1;
                paint(kinds, i, stop, TokenKind.STRING);
                if (end >= 0) {
                    state.quote = 0;
                }
                i = stop;
                continue;
            }
            char c = text.charAt(i);
            if (c == '>') {
                paint(kinds, i, i + 1, TokenKind.PUNCTUATION);
                state.tag = false;
                return i + 1;
            }
            if (c == '/' && i + 1 < n && text.charAt(i + 1) == '>') {
                paint(kinds, i, i + 2, TokenKind.PUNCTUATION);
                state.tag = false;
                return i + 2;
            }
            if (c == '"' || c == '\'') {
                paint(kinds, i, i + 1, TokenKind.STRING);
                state.quote = c;
                i++;
                continue;
            }
            if (c == '=') {
                paint(kinds, i, i + 1, TokenKind.PUNCTUATION);
                i++;
                continue;
            }
            if (isNameChar(c)) {
                int end = i;
                while (end < n && isNameChar(text.charAt(end))) {
                    end++;
                }
                paint(kinds, i, end, TokenKind.ATTRIBUTE);
                i = end;
                continue;
            }
            i++;
        }
        return n;
    }

    private static boolean isNameChar(char c) {
        return Character.isLetterOrDigit(c) || c == ':' || c == '-' || c == '_' || c == '.';
    }

    // ---------------------------------------------------------------- data

    private static void json(String text, byte[] kinds) {
        int n = text.length();
        int i = 0;
        while (i < n) {
            char c = text.charAt(i);
            if (c == '"') {
                int end = stringEnd(text, i, '"');
                int after = end;
                while (after < n && Character.isWhitespace(text.charAt(after))) {
                    after++;
                }
                paint(kinds, i, end, after < n && text.charAt(after) == ':' ? TokenKind.KEY : TokenKind.STRING);
                i = end;
                continue;
            }
            if (c == '{' || c == '}' || c == '[' || c == ']' || c == ',' || c == ':') {
                paint(kinds, i, i + 1, TokenKind.PUNCTUATION);
                i++;
                continue;
            }
            if (c == '-' || Character.isDigit(c)) {
                int end = i + 1;
                while (end < n && "0123456789.eE+-".indexOf(text.charAt(end)) >= 0) {
                    end++;
                }
                paint(kinds, i, end, TokenKind.NUMBER);
                i = end;
                continue;
            }
            if (Character.isLetter(c)) {
                int end = i;
                while (end < n && Character.isLetter(text.charAt(end))) {
                    end++;
                }
                if (CONSTANTS.contains(text.substring(i, end))) {
                    paint(kinds, i, end, TokenKind.CONSTANT);
                }
                i = end;
                continue;
            }
            i++;
        }
    }

    private static void keyValue(String text, byte[] kinds) {
        int n = text.length();
        int start = 0;
        while (start < n && Character.isWhitespace(text.charAt(start))) {
            start++;
        }
        if (start >= n) {
            return;
        }
        char first = text.charAt(start);
        if (first == '#' || first == ';' || text.startsWith("//", start)) {
            paint(kinds, start, n, TokenKind.COMMENT);
            return;
        }
        if (first == '[') {
            int end = text.indexOf(']', start);
            paint(kinds, start, end < 0 ? n : end + 1, TokenKind.TAG);
            return;
        }
        if (text.startsWith("---", start) || text.startsWith("...", start)) {
            paint(kinds, start, n, TokenKind.PUNCTUATION);
            return;
        }
        int keyStart = start;
        if (first == '-' && start + 1 < n && text.charAt(start + 1) == ' ') {
            paint(kinds, start, start + 1, TokenKind.PUNCTUATION);
            keyStart = start + 2;
        }
        int separator = -1;
        for (int i = keyStart; i < n; i++) {
            char c = text.charAt(i);
            if (c == '=' || (c == ':' && (i + 1 == n || text.charAt(i + 1) == ' '))) {
                separator = i;
                break;
            }
            if (c == '"' || c == '\'' || c == ' ' && text.indexOf('=', i) < 0 && text.indexOf(": ", i) < 0) {
                break;
            }
        }
        int valueStart = keyStart;
        if (separator > keyStart) {
            paint(kinds, keyStart, separator, TokenKind.KEY);
            paint(kinds, separator, separator + 1, TokenKind.PUNCTUATION);
            valueStart = separator + 1;
        }
        value(text, kinds, valueStart);
    }

    /** The value part of a configuration line: a string, a number, a constant, a trailing comment. */
    private static void value(String text, byte[] kinds, int from) {
        int n = text.length();
        int i = from;
        while (i < n && Character.isWhitespace(text.charAt(i))) {
            i++;
        }
        while (i < n) {
            char c = text.charAt(i);
            if (c == '"' || c == '\'') {
                int end = stringEnd(text, i, c);
                paint(kinds, i, end, TokenKind.STRING);
                i = end;
                continue;
            }
            if (c == '#' && i > 0 && Character.isWhitespace(text.charAt(i - 1))) {
                paint(kinds, i, n, TokenKind.COMMENT);
                return;
            }
            i++;
        }
        String rest = text.substring(from).trim();
        int restStart = text.indexOf(rest, from);
        if (rest.isEmpty() || kinds[restStart] != 0) {
            return;
        }
        if (CONSTANTS.contains(rest)) {
            paint(kinds, restStart, restStart + rest.length(), TokenKind.CONSTANT);
        } else if (rest.matches("-?\\d+(?:[.,]\\d+)?")) {
            paint(kinds, restStart, restStart + rest.length(), TokenKind.NUMBER);
        }
    }

    // ---------------------------------------------------------------- code

    private static void code(String text, byte[] kinds, State state, String lineComment, boolean blockComments,
                             Set<String> keywords, boolean anyCase) {
        int n = text.length();
        int i = 0;
        while (i < n) {
            if (state.comment) {
                int end = text.indexOf("*/", i);
                int stop = end < 0 ? n : end + 2;
                paint(kinds, i, stop, TokenKind.COMMENT);
                state.comment = end < 0;
                i = stop;
                continue;
            }
            char c = text.charAt(i);
            if (text.startsWith(lineComment, i) && (!lineComment.equals("#") || i == 0
                    || !Character.isLetterOrDigit(text.charAt(i - 1)))) {
                paint(kinds, i, n, TokenKind.COMMENT);
                return;
            }
            if (blockComments && text.startsWith("/*", i)) {
                state.comment = true;
                continue;
            }
            if (c == '"' || c == '\'' || c == '`') {
                int end = stringEnd(text, i, c);
                paint(kinds, i, end, TokenKind.STRING);
                i = end;
                continue;
            }
            if (c == '@' && i + 1 < n && Character.isJavaIdentifierStart(text.charAt(i + 1)) && !anyCase) {
                int end = i + 1;
                while (end < n && Character.isJavaIdentifierPart(text.charAt(end))) {
                    end++;
                }
                paint(kinds, i, end, TokenKind.ATTRIBUTE);
                i = end;
                continue;
            }
            if (Character.isDigit(c) && (i == 0 || !Character.isJavaIdentifierPart(text.charAt(i - 1)))) {
                int end = i + 1;
                while (end < n && (Character.isLetterOrDigit(text.charAt(end)) || text.charAt(end) == '.'
                        || text.charAt(end) == '_')) {
                    end++;
                }
                paint(kinds, i, end, TokenKind.NUMBER);
                i = end;
                continue;
            }
            if (Character.isJavaIdentifierStart(c)) {
                int end = i + 1;
                while (end < n && Character.isJavaIdentifierPart(text.charAt(end))) {
                    end++;
                }
                String word = text.substring(i, end);
                String key = anyCase ? word.toLowerCase(Locale.ROOT) : word;
                if (keywords.contains(key)) {
                    paint(kinds, i, end, TokenKind.KEYWORD);
                } else if (CONSTANTS.contains(word)) {
                    paint(kinds, i, end, TokenKind.CONSTANT);
                }
                i = end;
                continue;
            }
            i++;
        }
    }

    // ---------------------------------------------------------------- helpers

    /** Just past the closing quote, honouring backslash escapes; the end of the line if it never closes. */
    private static int stringEnd(String text, int open, char quote) {
        int i = open + 1;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == '\\') {
                i += 2;
                continue;
            }
            if (c == quote) {
                return i + 1;
            }
            i++;
        }
        return text.length();
    }

    private static void paintAll(Pattern pattern, String text, byte[] kinds, TokenKind kind) {
        Matcher m = pattern.matcher(text);
        while (m.find()) {
            if (m.end() > m.start()) {
                paint(kinds, m.start(), m.end(), kind);
            }
        }
    }

    private static void paint(byte[] kinds, int from, int to, TokenKind kind) {
        int end = Math.min(to, kinds.length);
        for (int i = Math.max(0, from); i < end; i++) {
            kinds[i] = (byte) kind.ordinal();
        }
    }

    private static List<Token> runs(byte[] kinds) {
        List<Token> tokens = new ArrayList<>();
        int i = 0;
        while (i < kinds.length) {
            byte kind = kinds[i];
            int end = i + 1;
            while (end < kinds.length && kinds[end] == kind) {
                end++;
            }
            if (kind != 0) {
                tokens.add(new Token(i, end, KINDS[kind]));
            }
            i = end;
        }
        return tokens;
    }

    /** Whether a log line marks a whole new entry: it has a stamp or a level of its own. */
    public static boolean startsEntry(String line) {
        if (continuesEntry(line)) {
            return false;
        }
        String head = line.length() > 60 ? line.substring(0, 60) : line;
        Matcher stamp = TIMESTAMP.matcher(head);
        return (stamp.find() && stamp.start() <= 8) || level(line) != null;
    }
}
