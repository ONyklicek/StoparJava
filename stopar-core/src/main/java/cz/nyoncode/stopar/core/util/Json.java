package cz.nyoncode.stopar.core.util;

import cz.nyoncode.stopar.core.annotation.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Minimal JSON codec for the settings file and the update server's answer.
 *
 * <p>Objects, arrays, strings, numbers, booleans and null. Parsing is defensive: bounded nesting
 * depth and string length, trailing content and unescaped control characters are rejected. Integers
 * come back as {@link Long}, numbers with a fraction or exponent as {@link Double}; a repeated key
 * keeps its last value. Output is deterministic: keys keep insertion order, two-space indentation.
 */
public final class Json {

    public static final int MAX_DEPTH = 32;
    public static final int MAX_STRING = 100_000;

    private static final char LINE_SEPARATOR = (char) 0x2028;
    private static final char PARAGRAPH_SEPARATOR = (char) 0x2029;

    private Json() {
    }

    // ------------------------------------------------------------------ writing

    public static String write(@Nullable Object value) {
        StringBuilder sb = new StringBuilder();
        write(sb, value, 0);
        return sb.append('\n').toString();
    }

    private static void write(StringBuilder sb, @Nullable Object value, int indent) {
        if (value == null) {
            sb.append("null");
        } else if (value instanceof String) {
            String s = (String) value;
            string(sb, s);
        } else if (value instanceof Boolean) {
            Boolean b = (Boolean) value;
            sb.append(b);
        } else if (value instanceof Long) {
            Long l = (Long) value;
            sb.append(l);
        } else if (value instanceof Integer) {
            Integer i = (Integer) value;
            sb.append(i);
        } else if (value instanceof Double) {
            double d = (Double) value;
            if (Double.isNaN(d) || Double.isInfinite(d)) {
                sb.append("null");
            } else if (d == Math.rint(d) && Math.abs(d) < 1e15) {
                sb.append((long) d).append(".0");
            } else {
                sb.append(d);
            }
        } else if (value instanceof Map) {
            Map<?, ?> map = (Map<?, ?>) value;
            container(sb, '{', '}', map.entrySet(), indent, (entry, level) -> {
                string(sb, String.valueOf(entry.getKey()));
                sb.append(": ");
                write(sb, entry.getValue(), level);
            });
        } else if (value instanceof List) {
            List<?> list = (List<?>) value;
            container(sb, '[', ']', list, indent, (item, level) -> write(sb, item, level));
        } else {
            throw new IllegalArgumentException("Unsupported JSON value: " + value.getClass().getName());
        }
    }

    @FunctionalInterface
    private interface ItemWriter<T> {
        void write(T item, int indent);
    }

    private static <T> void container(StringBuilder sb, char open, char close, Iterable<T> items, int indent,
                                      ItemWriter<T> writer) {
        sb.append(open);
        boolean empty = true;
        for (T item : items) {
            sb.append(empty ? "\n" : ",\n");
            empty = false;
            sb.append(Texts.repeat("  ", indent + 1));
            writer.write(item, indent + 1);
        }
        if (!empty) {
            sb.append('\n').append(Texts.repeat("  ", indent));
        }
        sb.append(close);
    }

    private static void string(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':
                    sb.append('\\').append('"');
                    break;
                case '\\':
                    sb.append('\\').append('\\');
                    break;
                case '\n':
                    sb.append('\\').append('n');
                    break;
                case '\r':
                    sb.append('\\').append('r');
                    break;
                case '\t':
                    sb.append('\\').append('t');
                    break;
                default:
                    if (c < 0x20 || c == LINE_SEPARATOR || c == PARAGRAPH_SEPARATOR) {
                        sb.append('\\').append('u').append(String.format("%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        sb.append('"');
    }

    // ------------------------------------------------------------------ parsing

    /** @throws JsonException with the character offset of the problem */
    public static @Nullable Object parse(String text) {
        Parser p = new Parser(text);
        p.skipWhitespace();
        Object value = p.value(0);
        p.skipWhitespace();
        if (p.pos != text.length()) {
            throw p.error("Unexpected content after the JSON value");
        }
        return value;
    }

    /** Malformed JSON. */
    public static final class JsonException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        JsonException(String message) {
            super(message);
        }
    }

    private static final class Parser {
        private final String s;
        private int pos;

        Parser(String s) {
            this.s = s;
        }

        @Nullable Object value(int depth) {
            if (depth > MAX_DEPTH) {
                throw error("Nesting too deep");
            }
            if (pos >= s.length()) {
                throw error("Unexpected end of input");
            }
            char c = s.charAt(pos);
            switch (c) {
                case '{':
                    return object(depth);
                case '[':
                    return array(depth);
                case '"':
                    return string();
                case 't':
                    return literal("true", Boolean.TRUE);
                case 'f':
                    return literal("false", Boolean.FALSE);
                case 'n':
                    return literal("null", null);
                default:
                    if (c == '-' || (c >= '0' && c <= '9')) {
                        return number();
                    }
                    throw error("Unexpected character");
            }
        }

        private Map<String, Object> object(int depth) {
            pos++;
            Map<String, Object> map = new LinkedHashMap<>();
            skipWhitespace();
            if (peek('}')) {
                pos++;
                return map;
            }
            while (true) {
                skipWhitespace();
                if (!peek('"')) {
                    throw error("Expected a string key");
                }
                String key = string();
                skipWhitespace();
                expect(':');
                skipWhitespace();
                Object value = value(depth + 1);
                map.put(key, value);
                skipWhitespace();
                if (peek(',')) {
                    pos++;
                } else if (peek('}')) {
                    pos++;
                    return map;
                } else {
                    throw error("Expected ',' or '}'");
                }
            }
        }

        private List<Object> array(int depth) {
            pos++;
            List<Object> list = new ArrayList<>();
            skipWhitespace();
            if (peek(']')) {
                pos++;
                return list;
            }
            while (true) {
                skipWhitespace();
                list.add(value(depth + 1));
                skipWhitespace();
                if (peek(',')) {
                    pos++;
                } else if (peek(']')) {
                    pos++;
                    return list;
                } else {
                    throw error("Expected ',' or ']'");
                }
            }
        }

        private String string() {
            expect('"');
            StringBuilder sb = new StringBuilder();
            while (true) {
                if (pos >= s.length()) {
                    throw error("Unterminated string");
                }
                char c = s.charAt(pos++);
                if (c == '"') {
                    return sb.toString();
                }
                if (c < 0x20) {
                    throw error("Unescaped control character in string");
                }
                if (c == '\\') {
                    sb.append(escape());
                } else {
                    sb.append(c);
                }
                if (sb.length() > MAX_STRING) {
                    throw error("String too long");
                }
            }
        }

        private char escape() {
            if (pos >= s.length()) {
                throw error("Unterminated escape");
            }
            char e = s.charAt(pos++);
            switch (e) {
                case '"':
                    return '"';
                case '\\':
                    return '\\';
                case '/':
                    return '/';
                case 'b':
                    return '\b';
                case 'f':
                    return '\f';
                case 'n':
                    return '\n';
                case 'r':
                    return '\r';
                case 't':
                    return '\t';
                case 'u': {
                    if (pos + 4 > s.length()) {
                        throw error("Invalid unicode escape");
                    }
                    int code = 0;
                    for (int i = 0; i < 4; i++) {
                        int digit = Character.digit(s.charAt(pos + i), 16);
                        if (digit < 0) {
                            throw error("Invalid unicode escape");
                        }
                        code = code * 16 + digit;
                    }
                    pos += 4;
                    return (char) code;
                }
                default:
                    throw error("Invalid escape");
            }
        }

        private Object number() {
            int start = pos;
            if (peek('-')) {
                pos++;
            }
            int digits = pos;
            while (pos < s.length() && s.charAt(pos) >= '0' && s.charAt(pos) <= '9') {
                pos++;
            }
            if (pos == digits) {
                throw error("Invalid number");
            }
            boolean integral = true;
            if (peek('.')) {
                integral = false;
                pos++;
                int fraction = pos;
                while (pos < s.length() && s.charAt(pos) >= '0' && s.charAt(pos) <= '9') {
                    pos++;
                }
                if (pos == fraction) {
                    throw error("Invalid number");
                }
            }
            if (peek('e') || peek('E')) {
                integral = false;
                pos++;
                if (peek('+') || peek('-')) {
                    pos++;
                }
                int exponent = pos;
                while (pos < s.length() && s.charAt(pos) >= '0' && s.charAt(pos) <= '9') {
                    pos++;
                }
                if (pos == exponent) {
                    throw error("Invalid number");
                }
            }
            String text = s.substring(start, pos);
            if (integral && pos - digits <= 18) {
                return Long.parseLong(text);
            }
            return Double.parseDouble(text);
        }

        private @Nullable Object literal(String word, @Nullable Object value) {
            if (!s.startsWith(word, pos)) {
                throw error("Invalid literal");
            }
            pos += word.length();
            return value;
        }

        void skipWhitespace() {
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                    pos++;
                } else {
                    break;
                }
            }
        }

        private boolean peek(char c) {
            return pos < s.length() && s.charAt(pos) == c;
        }

        private void expect(char c) {
            if (!peek(c)) {
                throw error("Expected '" + c + "'");
            }
            pos++;
        }

        JsonException error(String message) {
            return new JsonException(message + " (offset " + pos + ")");
        }
    }
}
