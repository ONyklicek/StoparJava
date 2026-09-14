package cz.nyoncode.stopar.core.query;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.search.Regexes;
import cz.nyoncode.stopar.core.util.Lists;
import cz.nyoncode.stopar.core.util.Texts;

import java.util.ArrayList;
import java.util.List;

/** The node kinds of the query tree. */
public final class Nodes {

    private Nodes() {
    }

    // ---------------------------------------------------------------- leaves

    /** Text taken exactly as it is typed. */
    public static final class TextNode extends QueryNode {
        private String text = "";

        public TextNode() {
        }

        public TextNode(String text) {
            this.text = text;
        }

        public String getText() {
            return text;
        }

        public void setText(String text) {
            this.text = text;
        }

        @Override
        public String pattern() {
            return Regexes.escape(text);
        }

        @Override
        public String describe() {
            return text.isEmpty() ? "napsaný text" : "text „" + text + "“";
        }
    }

    /** One character out of a set, or one that is not in it. */
    public static final class CharsNode extends QueryNode {
        private String characters = "";
        private boolean negated;

        public CharsNode() {
        }

        public CharsNode(String characters, boolean negated) {
            this.characters = characters;
            this.negated = negated;
        }

        public String getCharacters() {
            return characters;
        }

        public void setCharacters(String characters) {
            this.characters = characters;
        }

        public boolean isNegated() {
            return negated;
        }

        public void setNegated(boolean negated) {
            this.negated = negated;
        }

        @Override
        public String pattern() {
            if (characters.isEmpty()) {
                return "";
            }
            return (negated ? "[^" : "[") + Regexes.escapeClass(characters) + "]";
        }

        @Override
        public String describe() {
            if (characters.isEmpty()) {
                return negated ? "cokoli kromě zadaných znaků" : "jeden ze zadaných znaků";
            }
            return negated ? "cokoli kromě „" + characters + "“" : "jeden ze znaků „" + characters + "“";
        }
    }

    public enum CharKind {
        DIGIT, NOT_DIGIT, LETTER, WORD_CHAR, NOT_WORD_CHAR, WHITESPACE, NOT_WHITESPACE, ANY
    }

    /** A kind of character rather than a particular one. */
    public static final class KindNode extends QueryNode {
        private CharKind kind = CharKind.DIGIT;

        public KindNode() {
        }

        public KindNode(CharKind kind) {
            this.kind = kind;
        }

        public CharKind getKind() {
            return kind;
        }

        public void setKind(CharKind kind) {
            this.kind = kind;
        }

        @Override
        public String pattern() {
            switch (kind) {
                case DIGIT:
                    return "\\d";
                case NOT_DIGIT:
                    return "\\D";
                case LETTER:
                    return "\\p{L}";
                case WORD_CHAR:
                    return "\\w";
                case NOT_WORD_CHAR:
                    return "\\W";
                case WHITESPACE:
                    return "\\s";
                case NOT_WHITESPACE:
                    return "\\S";
                default:
                    return ".";
            }
        }

        @Override
        public String describe() {
            switch (kind) {
                case DIGIT:
                    return "číslice";
                case NOT_DIGIT:
                    return "cokoli kromě číslice";
                case LETTER:
                    return "písmeno";
                case WORD_CHAR:
                    return "písmeno nebo číslice";
                case NOT_WORD_CHAR:
                    return "cokoli kromě písmene a číslice";
                case WHITESPACE:
                    return "mezera";
                case NOT_WHITESPACE:
                    return "cokoli kromě mezery";
                default:
                    return "jakýkoli znak";
            }
        }
    }

    public enum AnchorKind {
        START, END, WORD_BOUNDARY, NOT_WORD_BOUNDARY
    }

    /** A place rather than a character. Start and end mean one line, cell or paragraph. */
    public static final class AnchorNode extends QueryNode {
        private AnchorKind kind = AnchorKind.START;

        public AnchorNode() {
        }

        public AnchorNode(AnchorKind kind) {
            this.kind = kind;
        }

        public AnchorKind getKind() {
            return kind;
        }

        public void setKind(AnchorKind kind) {
            this.kind = kind;
        }

        @Override
        public String pattern() {
            switch (kind) {
                case START:
                    return "^";
                case END:
                    return "$";
                case WORD_BOUNDARY:
                    return "\\b";
                default:
                    return "\\B";
            }
        }

        @Override
        public String describe() {
            switch (kind) {
                case START:
                    return "začátek textu";
                case END:
                    return "konec textu";
                case WORD_BOUNDARY:
                    return "okraj slova";
                default:
                    return "uvnitř slova";
            }
        }

        @Override
        public boolean isSingleToken() {
            return true;
        }
    }

    /** The same text that a named group matched earlier. */
    public static final class BackreferenceNode extends QueryNode {
        private String name = "";

        public BackreferenceNode() {
        }

        public BackreferenceNode(String name) {
            this.name = name;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        @Override
        public String pattern() {
            if (name.isEmpty()) {
                return "";
            }
            boolean digits = true;
            for (int i = 0; i < name.length(); i++) {
                char c = name.charAt(i);
                if (c < '0' || c > '9') {
                    digits = false;
                    break;
                }
            }
            return digits ? "\\" + name : "\\k<" + name + ">";
        }

        @Override
        public String describe() {
            return name.isEmpty() ? "totéž co dřív" : "totéž co „" + name + "“";
        }

        @Override
        public boolean isSingleToken() {
            return true;
        }
    }

    /** A piece of expression written by hand; whatever the editor has no button for goes in here. */
    public static final class RawNode extends QueryNode {
        private String fragment = "";

        public RawNode() {
        }

        public RawNode(String fragment) {
            this.fragment = fragment;
        }

        public String getFragment() {
            return fragment;
        }

        public void setFragment(String fragment) {
            this.fragment = fragment;
        }

        @Override
        public String pattern() {
            return fragment;
        }

        @Override
        public String describe() {
            return fragment.isEmpty() ? "vlastní výraz" : "vlastní výraz „" + fragment + "“";
        }

        @Override
        public boolean isSingleToken() {
            return isOneToken(fragment);
        }
    }

    // ---------------------------------------------------------------- branches

    /** One node after another. */
    public static final class SequenceNode extends QueryNode {
        private final List<QueryNode> parts = new ArrayList<>();

        public SequenceNode() {
        }

        public SequenceNode(QueryNode... parts) {
            for (QueryNode part : parts) {
                this.parts.add(part);
            }
        }

        public List<QueryNode> getParts() {
            return parts;
        }

        @Override
        public List<QueryNode> children() {
            return parts;
        }

        @Override
        public String pattern() {
            StringBuilder sb = new StringBuilder();
            for (QueryNode part : parts) {
                sb.append(part.pattern());
            }
            return sb.toString();
        }

        @Override
        public String describe() {
            List<String> described = new ArrayList<>();
            for (QueryNode part : parts) {
                String d = part.describe();
                if (!d.isEmpty()) {
                    described.add(d);
                }
            }
            return String.join(", pak ", described);
        }

        @Override
        public boolean isSingleToken() {
            int filled = 0;
            for (QueryNode part : parts) {
                if (!part.pattern().isEmpty()) {
                    filled++;
                }
            }
            return filled <= 1 && isOneToken(pattern());
        }
    }

    /** Any one of several. */
    public static final class ChoiceNode extends QueryNode {
        private final List<QueryNode> options = new ArrayList<>();

        public ChoiceNode() {
        }

        public ChoiceNode(List<? extends QueryNode> options) {
            this.options.addAll(options);
        }

        public List<QueryNode> getOptions() {
            return options;
        }

        @Override
        public List<QueryNode> children() {
            return options;
        }

        @Override
        public String pattern() {
            List<String> patterns = new ArrayList<>();
            for (QueryNode option : options) {
                String p = option.pattern();
                if (!p.isEmpty()) {
                    patterns.add(p);
                }
            }
            switch (patterns.size()) {
                case 0:
                    return "";
                case 1:
                    return patterns.get(0);
                default:
                    // Always bracketed: alternation binds loosest.
                    return "(?:" + String.join("|", patterns) + ")";
            }
        }

        @Override
        public String describe() {
            List<String> described = new ArrayList<>();
            for (QueryNode option : options) {
                String d = option.describe();
                if (!d.isEmpty()) {
                    described.add(d);
                }
            }
            switch (described.size()) {
                case 0:
                    return "";
                case 1:
                    return described.get(0);
                default:
                    return "buď " + String.join(", nebo ", described);
            }
        }
    }

    public enum RepeatKind {
        ONCE, OPTIONAL, ZERO_OR_MORE, ONE_OR_MORE, EXACTLY, AT_LEAST, BETWEEN
    }

    /** How many times the node inside is allowed to happen. */
    public static final class RepeatNode extends QueryNode {
        private QueryNode inner = new TextNode();
        private RepeatKind kind = RepeatKind.ONCE;
        private int minimum = 1;
        private int maximum = 3;
        private boolean shortest;

        public RepeatNode() {
        }

        public RepeatNode(QueryNode inner, RepeatKind kind, int minimum, int maximum) {
            this.inner = inner;
            this.kind = kind;
            this.minimum = minimum;
            this.maximum = maximum;
        }

        public QueryNode getInner() {
            return inner;
        }

        public void setInner(QueryNode inner) {
            this.inner = inner;
        }

        public RepeatKind getKind() {
            return kind;
        }

        public void setKind(RepeatKind kind) {
            this.kind = kind;
        }

        public int getMinimum() {
            return minimum;
        }

        public void setMinimum(int minimum) {
            this.minimum = minimum;
        }

        public int getMaximum() {
            return maximum;
        }

        public void setMaximum(int maximum) {
            this.maximum = maximum;
        }

        /** Take as little as possible rather than as much: the difference between a*? and a*. */
        public boolean isShortest() {
            return shortest;
        }

        public void setShortest(boolean shortest) {
            this.shortest = shortest;
        }

        @Override
        public List<QueryNode> children() {
            return Lists.of(inner);
        }

        @Override
        public String pattern() {
            String innerPattern = inner.pattern();
            if (innerPattern.isEmpty()) {
                return "";
            }
            String quantifier = quantifier();
            if (quantifier.isEmpty()) {
                return innerPattern;
            }
            String body = inner.isSingleToken() ? innerPattern : "(?:" + innerPattern + ")";
            return body + quantifier + (shortest ? "?" : "");
        }

        private String quantifier() {
            int least = Math.max(0, minimum);
            int most = Math.max(least, maximum);
            switch (kind) {
                case OPTIONAL:
                    return "?";
                case ZERO_OR_MORE:
                    return "*";
                case ONE_OR_MORE:
                    return "+";
                case EXACTLY:
                    return "{" + least + "}";
                case AT_LEAST:
                    return "{" + least + ",}";
                case BETWEEN:
                    return "{" + least + "," + most + "}";
                default:
                    return "";
            }
        }

        @Override
        public String describe() {
            String innerText = inner.describe();
            if (innerText.isEmpty()) {
                return "";
            }
            String times;
            switch (kind) {
                case OPTIONAL:
                    times = "nemusí být";
                    break;
                case ZERO_OR_MORE:
                    times = "nemusí být, klidně i vícekrát";
                    break;
                case ONE_OR_MORE:
                    times = "jednou i vícekrát";
                    break;
                case EXACTLY:
                    times = Math.max(0, minimum) + "×";
                    break;
                case AT_LEAST:
                    times = "aspoň " + Math.max(0, minimum) + "×";
                    break;
                case BETWEEN:
                    times = Math.max(0, minimum) + "× až " + Math.max(minimum, maximum) + "×";
                    break;
                default:
                    times = "";
            }
            if (times.isEmpty()) {
                return innerText;
            }
            if (shortest) {
                times += ", co nejkratší";
            }
            return innerText + " (" + times + ")";
        }

        @Override
        public boolean isSingleToken() {
            return false;
        }
    }

    /** A bracket. Naming one is what lets a value be picked out afterwards. */
    public static final class GroupNode extends QueryNode {
        private QueryNode inner = new SequenceNode();
        private @Nullable String name;

        public GroupNode() {
        }

        public GroupNode(QueryNode inner, @Nullable String name) {
            this.inner = inner;
            this.name = name;
        }

        public QueryNode getInner() {
            return inner;
        }

        public void setInner(QueryNode inner) {
            this.inner = inner;
        }

        public @Nullable String getName() {
            return name;
        }

        public void setName(@Nullable String name) {
            this.name = name;
        }

        @Override
        public List<QueryNode> children() {
            return Lists.of(inner);
        }

        @Override
        public String pattern() {
            String innerPattern = inner.pattern();
            if (innerPattern.isEmpty()) {
                return "";
            }
            return Texts.isBlank(name) ? "(?:" + innerPattern + ")" : "(?<" + name + ">" + innerPattern + ")";
        }

        @Override
        public String describe() {
            String innerText = inner.describe();
            if (innerText.isEmpty()) {
                return "";
            }
            return Texts.isBlank(name) ? "celek (" + innerText + ")" : innerText + " — zapamatovat jako „" + name + "“";
        }

        @Override
        public boolean isSingleToken() {
            return !pattern().isEmpty();
        }
    }

    /** Something that has to be true around the match without being part of it. */
    public static final class LookNode extends QueryNode {
        private QueryNode inner = new TextNode();
        private boolean behind;
        private boolean negative;

        public LookNode() {
        }

        public LookNode(QueryNode inner, boolean behind, boolean negative) {
            this.inner = inner;
            this.behind = behind;
            this.negative = negative;
        }

        public QueryNode getInner() {
            return inner;
        }

        public void setInner(QueryNode inner) {
            this.inner = inner;
        }

        public boolean isBehind() {
            return behind;
        }

        public void setBehind(boolean behind) {
            this.behind = behind;
        }

        public boolean isNegative() {
            return negative;
        }

        public void setNegative(boolean negative) {
            this.negative = negative;
        }

        @Override
        public List<QueryNode> children() {
            return Lists.of(inner);
        }

        @Override
        public String pattern() {
            String innerPattern = inner.pattern();
            if (innerPattern.isEmpty()) {
                return "";
            }
            String opening = !behind ? (!negative ? "(?=" : "(?!") : (!negative ? "(?<=" : "(?<!");
            return opening + innerPattern + ")";
        }

        @Override
        public String describe() {
            String innerText = inner.describe();
            if (innerText.isEmpty()) {
                return "";
            }
            if (!behind) {
                return (negative ? "za tím nesmí následovat " : "za tím musí následovat ") + innerText;
            }
            return (negative ? "před tím nesmí být " : "před tím musí být ") + innerText;
        }

        @Override
        public boolean isSingleToken() {
            return !pattern().isEmpty();
        }
    }
}
