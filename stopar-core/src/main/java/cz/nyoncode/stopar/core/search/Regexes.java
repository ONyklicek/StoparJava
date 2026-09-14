package cz.nyoncode.stopar.core.search;

import java.util.regex.Pattern;

/** Expression helpers shared by the matcher and the query tree. */
public final class Regexes {

    /**
     * The flags every search expression runs with. {@code \w}, {@code \d} and {@code \b} have to know
     * Czech letters, and a dot has to cross a line break inside a block.
     */
    public static final int BASE_FLAGS = Pattern.UNICODE_CHARACTER_CLASS | Pattern.DOTALL;

    private Regexes() {
    }

    /**
     * Escapes text the way .NET {@code Regex.Escape} does: the metacharacters, the hash and white
     * space. The query tree shows these patterns to people, so the spelling is kept identical.
     */
    public static String escape(String text) {
        StringBuilder sb = new StringBuilder(text.length() + 8);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '\\':
                case '*':
                case '+':
                case '?':
                case '|':
                case '{':
                case '[':
                case '(':
                case ')':
                case '^':
                case '$':
                case '.':
                case '#':
                case ' ':
                    sb.append('\\').append(c);
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\f':
                    sb.append("\\f");
                    break;
                default:
                    sb.append(c);
            }
        }
        return sb.toString();
    }

    /**
     * Escapes the characters that carry meaning inside a character class. The hyphen is left alone on
     * purpose: "a-z" typed into the box is somebody asking for a range. Java also reads {@code [} and
     * {@code &&} inside a class, so those are escaped too.
     */
    public static String escapeClass(String value) {
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == ']' || c == '\\' || c == '^' || c == '[' || c == '&') {
                sb.append('\\');
            }
            sb.append(c);
        }
        return sb.toString();
    }

    /**
     * Text an expression runs over, with a clock. Java expressions cannot be given a time limit, but
     * they read their input one character at a time, so the input can end the match instead.
     */
    static final class Deadline implements CharSequence {
        private final CharSequence text;
        private final long deadline;
        private int calls;

        Deadline(CharSequence text, long deadlineNanos) {
            this.text = text;
            this.deadline = deadlineNanos;
        }

        @Override
        public int length() {
            return text.length();
        }

        @Override
        public char charAt(int index) {
            if ((++calls & 0xFFF) == 0 && System.nanoTime() > deadline) {
                throw new TimeUp();
            }
            return text.charAt(index);
        }

        @Override
        public CharSequence subSequence(int start, int end) {
            return text.subSequence(start, end);
        }

        @Override
        public String toString() {
            return text.toString();
        }
    }

    /** Thrown out of the middle of a match when the clock ran out. */
    static final class TimeUp extends RuntimeException {
        private static final long serialVersionUID = 1L;

        TimeUp() {
            super(null, null, false, false);
        }
    }
}
