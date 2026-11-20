package cz.nyoncode.stopar.core.text;

import java.util.ArrayList;
import java.util.List;

/**
 * Breaks a long one-line export into indented lines, for reading. A web service answer or a bank
 * statement is often a single line of a few megabytes; the preview shows a window of it laid out the
 * way an editor's "format" would.
 *
 * <p>Works on fragments: the window is cut out of the middle of a document, so a closing tag without
 * its opening one, or a string cut in half, has to come through without complaint.
 */
public final class Pretty {

    private static final String INDENT = "  ";

    /** No more lines than this from one window; a preview shows a few dozen at most. */
    static final int MAX_LINES = 2000;

    private Pretty() {
    }

    /** XML laid out one element per line, text kept on the line of its element. */
    public static List<String> xml(String fragment) {
        List<String> tokens = xmlTokens(fragment);
        List<String> lines = new ArrayList<>();
        int depth = 0;
        for (int i = 0; i < tokens.size() && lines.size() < MAX_LINES; i++) {
            String token = tokens.get(i);
            if (token.startsWith("<")) {
                boolean closing = token.startsWith("</");
                boolean special = token.startsWith("<?") || token.startsWith("<!");
                boolean selfClosing = token.endsWith("/>") || special;
                if (closing) {
                    depth = Math.max(0, depth - 1);
                    lines.add(indent(depth) + token);
                    continue;
                }
                // <a>text</a> stays on one line.
                if (!selfClosing && i + 2 < tokens.size() && !tokens.get(i + 1).startsWith("<")
                        && tokens.get(i + 2).startsWith("</")) {
                    lines.add(indent(depth) + token + tokens.get(i + 1) + tokens.get(i + 2));
                    i += 2;
                    continue;
                }
                if (!selfClosing && i + 1 < tokens.size() && tokens.get(i + 1).startsWith("</")) {
                    lines.add(indent(depth) + token + tokens.get(i + 1));
                    i += 1;
                    continue;
                }
                lines.add(indent(depth) + token);
                if (!selfClosing) {
                    depth++;
                }
            } else {
                lines.add(indent(depth) + token);
            }
        }
        return lines;
    }

    /** Tags, comments and text runs; whitespace between tags is dropped, text is trimmed. */
    static List<String> xmlTokens(String fragment) {
        List<String> tokens = new ArrayList<>();
        int i = 0;
        int n = fragment.length();
        while (i < n) {
            char c = fragment.charAt(i);
            if (c == '<') {
                int end;
                if (fragment.startsWith("<!--", i)) {
                    int close = fragment.indexOf("-->", i + 4);
                    end = close < 0 ? n : close + 3;
                } else if (fragment.startsWith("<![CDATA[", i)) {
                    int close = fragment.indexOf("]]>", i + 9);
                    end = close < 0 ? n : close + 3;
                } else {
                    end = tagEnd(fragment, i);
                }
                tokens.add(fragment.substring(i, end));
                i = end;
                continue;
            }
            int next = fragment.indexOf('<', i);
            int end = next < 0 ? n : next;
            String text = fragment.substring(i, end).trim();
            if (!text.isEmpty()) {
                tokens.add(text);
            }
            i = end;
        }
        return tokens;
    }

    /** Just past the {@code >} of a tag, skipping any inside quoted attribute values. */
    private static int tagEnd(String text, int open) {
        char quote = 0;
        for (int i = open + 1; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '>') {
                return i + 1;
            }
        }
        return text.length();
    }

    /** JSON with one member per line and nested objects indented. */
    public static List<String> json(String fragment) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        int depth = 0;
        boolean inString = false;
        int n = fragment.length();
        for (int i = 0; i < n && lines.size() < MAX_LINES; i++) {
            char c = fragment.charAt(i);
            if (inString) {
                line.append(c);
                if (c == '\\' && i + 1 < n) {
                    line.append(fragment.charAt(++i));
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            switch (c) {
                case '"':
                    inString = true;
                    line.append(c);
                    break;
                case '{':
                case '[':
                    char close = c == '{' ? '}' : ']';
                    int next = nextSignificant(fragment, i + 1);
                    if (next < n && fragment.charAt(next) == close) {
                        line.append(c).append(close);
                        i = next;
                        break;
                    }
                    line.append(c);
                    flush(lines, line);
                    depth++;
                    line.append(indent(depth));
                    break;
                case '}':
                case ']':
                    flush(lines, line);
                    depth = Math.max(0, depth - 1);
                    line.append(indent(depth)).append(c);
                    break;
                case ',':
                    line.append(c);
                    flush(lines, line);
                    line.append(indent(depth));
                    break;
                case ':':
                    line.append(": ");
                    break;
                default:
                    if (!Character.isWhitespace(c)) {
                        line.append(c);
                    }
            }
        }
        flush(lines, line);
        return lines;
    }

    private static int nextSignificant(String text, int from) {
        int i = from;
        while (i < text.length() && Character.isWhitespace(text.charAt(i))) {
            i++;
        }
        return i;
    }

    private static void flush(List<String> lines, StringBuilder line) {
        if (line.toString().trim().length() > 0) {
            lines.add(rtrim(line));
        }
        line.setLength(0);
    }

    private static String rtrim(StringBuilder line) {
        int end = line.length();
        while (end > 0 && Character.isWhitespace(line.charAt(end - 1))) {
            end--;
        }
        return line.substring(0, end);
    }

    private static String indent(int depth) {
        StringBuilder sb = new StringBuilder(depth * INDENT.length());
        for (int i = 0; i < Math.min(depth, 40); i++) {
            sb.append(INDENT);
        }
        return sb.toString();
    }
}
