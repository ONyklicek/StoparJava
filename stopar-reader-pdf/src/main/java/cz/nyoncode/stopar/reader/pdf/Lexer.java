package cz.nyoncode.stopar.reader.pdf;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;
import cz.nyoncode.stopar.core.annotation.Nullable;

import java.nio.charset.StandardCharsets;

/**
 * Splits PDF syntax into tokens: numbers ({@link Long} or {@link Double}), {@link PdfName},
 * {@link PdfString}, and {@link Keyword} for delimiters and bare words. The same lexer serves the
 * file structure, content streams and CMaps, whose syntax is the same PostScript subset.
 */
@NotThreadSafe
final class Lexer {

    /** A name or a word longer than this is cut; nothing legitimate comes close. */
    private static final int MAX_WORD = 4096;

    final Source source;
    private long tokenStart;
    private final ByteBuilder word = new ByteBuilder(64, MAX_WORD);

    Lexer(Source source) {
        this.source = source;
    }

    /** Where the token returned last began. */
    long tokenStart() {
        return tokenStart;
    }

    static boolean isWhitespace(int c) {
        return c == ' ' || c == '\n' || c == '\r' || c == '\t' || c == '\f' || c == 0;
    }

    static boolean isDelimiter(int c) {
        return c == '(' || c == ')' || c == '<' || c == '>' || c == '[' || c == ']'
                || c == '{' || c == '}' || c == '/' || c == '%';
    }

    static boolean isRegular(int c) {
        return c >= 0 && !isWhitespace(c) && !isDelimiter(c);
    }

    void skipWhitespace() {
        while (true) {
            int c = source.read();
            if (c < 0) {
                return;
            }
            if (c == '%') {
                // a comment runs to the end of the line
                do {
                    c = source.read();
                } while (c >= 0 && c != '\n' && c != '\r');
                continue;
            }
            if (!isWhitespace(c)) {
                source.skip(-1);
                return;
            }
        }
    }

    /** The next token, {@link Keyword#EOF} at the end. */
    Object next() {
        skipWhitespace();
        tokenStart = source.position();
        int c = source.read();
        switch (c) {
            case -1:
                return Keyword.EOF;
            case '/':
                return name();
            case '(':
                return literal();
            case '<':
                if (source.peek() == '<') {
                    source.read();
                    return Keyword.DICT_START;
                }
                return hex();
            case '>':
                if (source.peek() == '>') {
                    source.read();
                    return Keyword.DICT_END;
                }
                return new Keyword(">");
            case '[':
                return Keyword.ARRAY_START;
            case ']':
                return Keyword.ARRAY_END;
            case '{':
                return Keyword.BRACE_START;
            case '}':
                return Keyword.BRACE_END;
            case ')':
                return new Keyword(")");
            default:
                return regular(c);
        }
    }

    private Object regular(int first) {
        word.clear();
        word.append(first);
        int c;
        while (isRegular(c = source.read())) {
            word.append(c);
        }
        if (c >= 0) {
            source.skip(-1);
        }
        if ((first >= '0' && first <= '9') || first == '-' || first == '+' || first == '.') {
            Object number = number(word.buffer(), word.size());
            if (number != null) {
                return number;
            }
        }
        return new Keyword(new String(word.buffer(), 0, word.size(), StandardCharsets.ISO_8859_1));
    }

    /**
     * Parses a PDF number leniently: several leading signs ({@code --5}, written by some producers)
     * count as one minus, and a lone sign or dot is zero. Anything with other characters is not a
     * number and gives {@code null}.
     */
    private static @Nullable Object number(byte[] bytes, int size) {
        int i = 0;
        boolean negative = false;
        while (i < size && (bytes[i] == '-' || bytes[i] == '+')) {
            if (bytes[i] == '-') {
                negative = true;
            }
            i++;
        }
        long integer = 0;
        int digits = 0;
        boolean real = false;
        double fraction = 0;
        double scale = 1;
        for (; i < size; i++) {
            int b = bytes[i];
            if (b >= '0' && b <= '9') {
                if (real) {
                    scale /= 10;
                    fraction += (b - '0') * scale;
                } else {
                    integer = integer * 10 + (b - '0');
                    digits++;
                }
            } else if (b == '.' && !real) {
                real = true;
            } else if ((b == '-' || b == '+') && digits == 0 && !real) {
                // tolerate "-+5"
                continue;
            } else {
                return null;
            }
        }
        if (digits > 18) {
            double value = Double.parseDouble(new String(bytes, 0, size, StandardCharsets.ISO_8859_1)
                    .replaceAll("^[-+]+", ""));
            return negative ? -value : value;
        }
        if (real) {
            double value = integer + fraction;
            return negative ? -value : value;
        }
        return negative ? -integer : integer;
    }

    private PdfName name() {
        word.clear();
        int c;
        while (isRegular(c = source.read())) {
            if (c == '#') {
                int h1 = hexValue(source.peek());
                if (h1 >= 0) {
                    source.read();
                    int h2 = hexValue(source.peek());
                    if (h2 >= 0) {
                        source.read();
                        word.append(h1 * 16 + h2);
                        continue;
                    }
                    word.append('#');
                    word.append(hexDigit(h1));
                    continue;
                }
            }
            word.append(c);
        }
        if (c >= 0) {
            source.skip(-1);
        }
        return new PdfName(new String(word.buffer(), 0, word.size(), StandardCharsets.ISO_8859_1));
    }

    private PdfString literal() {
        ByteBuilder out = new ByteBuilder(32);
        int depth = 1;
        while (true) {
            int c = source.read();
            if (c < 0) {
                break;
            }
            if (c == '(') {
                depth++;
            } else if (c == ')') {
                if (--depth == 0) {
                    break;
                }
            } else if (c == '\\') {
                c = source.read();
                switch (c) {
                    case -1:
                        return new PdfString(out.toArray());
                    case 'n':
                        c = '\n';
                        break;
                    case 'r':
                        c = '\r';
                        break;
                    case 't':
                        c = '\t';
                        break;
                    case 'b':
                        c = '\b';
                        break;
                    case 'f':
                        c = '\f';
                        break;
                    case '\r':
                        // a backslash at the end of a line continues the string on the next one
                        if (source.peek() == '\n') {
                            source.read();
                        }
                        continue;
                    case '\n':
                        continue;
                    default:
                        if (c >= '0' && c <= '7') {
                            int value = c - '0';
                            for (int k = 0; k < 2 && source.peek() >= '0' && source.peek() <= '7'; k++) {
                                value = value * 8 + source.read() - '0';
                            }
                            c = value & 0xFF;
                        }
                        // any other escaped character stands for itself
                        break;
                }
            } else if (c == '\r') {
                // an end of line inside a string is a single line feed whatever the file used
                if (source.peek() == '\n') {
                    source.read();
                }
                c = '\n';
            }
            out.append(c);
        }
        return new PdfString(out.toArray());
    }

    private PdfString hex() {
        ByteBuilder out = new ByteBuilder(32);
        int high = -1;
        while (true) {
            int c = source.read();
            if (c < 0 || c == '>') {
                break;
            }
            int value = hexValue(c);
            if (value < 0) {
                continue;
            }
            if (high < 0) {
                high = value;
            } else {
                out.append(high * 16 + value);
                high = -1;
            }
        }
        if (high >= 0) {
            // an odd final digit is followed by an implied zero
            out.append(high * 16);
        }
        return new PdfString(out.toArray());
    }

    static int hexValue(int c) {
        if (c >= '0' && c <= '9') {
            return c - '0';
        }
        if (c >= 'a' && c <= 'f') {
            return c - 'a' + 10;
        }
        if (c >= 'A' && c <= 'F') {
            return c - 'A' + 10;
        }
        return -1;
    }

    private static int hexDigit(int value) {
        return value < 10 ? '0' + value : 'A' + value - 10;
    }
}
