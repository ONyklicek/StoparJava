package cz.nyoncode.stopar.core.query;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;
import cz.nyoncode.stopar.core.util.Lists;

import java.util.List;

/**
 * One piece of a composed expression.
 *
 * <p>The tree is the whole model: the sentence editor and the finished shapes are ways of putting
 * nodes into it. Every node can say what it matches ({@link #pattern()}) and what it means in Czech
 * ({@link #describe()}), and {@link RawNode} covers whatever nobody thought of.
 */
@NotThreadSafe
public abstract class QueryNode {

    /** The regular expression this node contributes. */
    public abstract String pattern();

    /** The same thing in words, which is what the reader is meant to check. */
    public abstract String describe();

    public List<QueryNode> children() {
        return Lists.of();
    }

    /**
     * Whether a quantifier can be stuck straight onto this node's pattern. A quantifier binds to the
     * last token only, so anything longer has to be wrapped first.
     */
    public boolean isSingleToken() {
        return isOneToken(pattern());
    }

    static boolean isOneToken(String pattern) {
        switch (pattern.length()) {
            case 0:
            case 1:
                return true;
            case 2:
                if (pattern.charAt(0) == '\\') {
                    return true;
                }
                break;
            default:
                break;
        }
        return (pattern.startsWith("[") && pattern.endsWith("]") && !pattern.contains("]["))
                || (pattern.startsWith("\\p{") && pattern.endsWith("}"))
                || wrapped(pattern);
    }

    /** Whether the pattern is one bracketed group with nothing hanging off it. */
    private static boolean wrapped(String pattern) {
        if (!pattern.startsWith("(") || !pattern.endsWith(")")) {
            return false;
        }
        int depth = 0;
        for (int i = 0; i < pattern.length(); i++) {
            char c = pattern.charAt(i);
            if (c == '\\') {
                i++;
                continue;
            }
            if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
                // Closed before the end, so the group is only a part of it: (a)(b).
                if (depth == 0 && i != pattern.length() - 1) {
                    return false;
                }
            }
        }
        return depth == 0;
    }
}
