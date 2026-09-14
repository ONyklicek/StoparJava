package cz.nyoncode.stopar.core.query;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;
import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.query.Nodes.AnchorKind;
import cz.nyoncode.stopar.core.query.Nodes.AnchorNode;
import cz.nyoncode.stopar.core.query.Nodes.ChoiceNode;
import cz.nyoncode.stopar.core.query.Nodes.GroupNode;
import cz.nyoncode.stopar.core.query.Nodes.RawNode;
import cz.nyoncode.stopar.core.query.Nodes.SequenceNode;
import cz.nyoncode.stopar.core.query.Nodes.TextNode;
import cz.nyoncode.stopar.core.util.Lists;
import cz.nyoncode.stopar.core.util.Texts;

import java.util.ArrayList;
import java.util.List;

/**
 * One line of "text — obsahuje — faktura", and the subtree it stands for.
 *
 * <p>A sentence is not a second model beside the node tree: it is a way of putting nodes into it.
 * {@link #build()} makes the subtree, and {@link #stillDescribes} says whether a subtree is still the
 * one this sentence would make.
 */
@NotThreadSafe
public final class Sentence {

    /** The name a shaped subject captures its value under, so a test can read it. */
    public static final String CAPTURED_VALUE = "hodnota";

    /**
     * A number is written with grouped thousands as readily as without. The class holds a no-break
     * space and an ordinary one.
     */
    static final String NUMBER_PATTERN = "-?\\d{1,3}(?:[\u00A0 ]\\d{3})+(?:[.,]\\d+)?|-?\\d+(?:[.,]\\d+)?";

    static final String DATE_PATTERN = "\\d{1,2}\\.\\s?\\d{1,2}\\.\\s?\\d{2,4}";

    private static final List<RelationOption> TEXT_RELATIONS = Lists.of(
            new RelationOption(Relation.CONTAINS, "obsahuje"),
            new RelationOption(Relation.WHOLE_WORD, "obsahuje celé slovo"),
            new RelationOption(Relation.STARTS_WITH, "začíná na"),
            new RelationOption(Relation.ENDS_WITH, "končí na"),
            new RelationOption(Relation.EXACT, "je přesně"),
            new RelationOption(Relation.ONE_OF, "obsahuje jedno z"),
            new RelationOption(Relation.NOT_CONTAINS, "neobsahuje"));

    private static final List<RelationOption> COMPARABLE_RELATIONS = Lists.of(
            new RelationOption(Relation.ANY, "jakékoli"),
            new RelationOption(Relation.IS, "je"),
            new RelationOption(Relation.GREATER_THAN, "je větší než"),
            new RelationOption(Relation.LESS_THAN, "je menší než"),
            new RelationOption(Relation.BETWEEN, "je mezi"));

    private static final List<RelationOption> SHAPE_RELATIONS = Lists.of(
            new RelationOption(Relation.ANY, "jakékoli"),
            new RelationOption(Relation.IS, "je"));

    private static final List<RelationOption> EXPRESSION_RELATIONS = Lists.of(
            new RelationOption(Relation.IS, "odpovídá"));

    private Subject subject = Subject.TEXT;
    private Relation relation = Relation.CONTAINS;
    private String value = "";
    private String upper = "";
    private @Nullable Shape shape;

    public Sentence() {
    }

    public Sentence(Subject subject, Relation relation, String value) {
        this.subject = subject;
        this.relation = relation;
        this.value = value;
    }

    public Subject getSubject() {
        return subject;
    }

    public void setSubject(Subject subject) {
        this.subject = subject;
    }

    public Relation getRelation() {
        return relation;
    }

    public void setRelation(Relation relation) {
        this.relation = relation;
    }

    public String getValue() {
        return value;
    }

    public void setValue(@Nullable String value) {
        this.value = Texts.orEmpty(value);
    }

    /** The upper end of "je mezi". Ignored by every other relation. */
    public String getUpper() {
        return upper;
    }

    public void setUpper(@Nullable String upper) {
        this.upper = Texts.orEmpty(upper);
    }

    /** The form to look for when the subject is {@link Subject#SHAPE}. Held rather than named. */
    public @Nullable Shape getShape() {
        return shape;
    }

    public void setShape(@Nullable Shape shape) {
        this.shape = shape;
    }

    // ---------------------------------------------------------------- the menus

    public static List<RelationOption> relationsFor(Subject subject) {
        switch (subject) {
            case TEXT:
                return TEXT_RELATIONS;
            case NUMBER:
            case DATE:
                return COMPARABLE_RELATIONS;
            case EXPRESSION:
                return EXPRESSION_RELATIONS;
            default:
                return SHAPE_RELATIONS;
        }
    }

    /** Whether the relation makes sense for the subject, so a swap cannot leave nonsense behind. */
    public static boolean fits(Subject subject, Relation relation) {
        for (RelationOption option : relationsFor(subject)) {
            if (option.relation() == relation) {
                return true;
            }
        }
        return false;
    }

    /** The relation to fall back to when the subject changes under one that no longer fits. */
    public static Relation defaultFor(Subject subject) {
        return relationsFor(subject).get(0).relation();
    }

    public boolean needsValue() {
        return relation != Relation.ANY;
    }

    public boolean needsUpper() {
        return relation == Relation.BETWEEN;
    }

    public boolean isFilled() {
        return (subject != Subject.SHAPE || shape != null)
                && (!needsValue() || (!Texts.trim(value).isEmpty() && (!needsUpper() || !Texts.trim(upper).isEmpty())));
    }

    // ---------------------------------------------------------------- building

    /** The subtree this sentence stands for, or null when there is nothing to build yet. */
    public @Nullable QueryNode build() {
        if (!isFilled()) {
            return null;
        }
        if (subject == Subject.TEXT) {
            return buildText();
        }
        if (subject == Subject.EXPRESSION) {
            return new RawNode(Texts.trim(value));
        }
        return buildShaped();
    }

    private @Nullable QueryNode buildText() {
        String v = Texts.trim(value);
        if (v.isEmpty()) {
            return null;
        }
        switch (relation) {
            case CONTAINS:
                return new TextNode(v);
            case WHOLE_WORD:
                return new SequenceNode(new AnchorNode(AnchorKind.WORD_BOUNDARY), new TextNode(v),
                        new AnchorNode(AnchorKind.WORD_BOUNDARY));
            case STARTS_WITH:
                return new SequenceNode(new AnchorNode(AnchorKind.START), new TextNode(v));
            case ENDS_WITH:
                return new SequenceNode(new TextNode(v), new AnchorNode(AnchorKind.END));
            case EXACT:
                return new SequenceNode(new AnchorNode(AnchorKind.START), new TextNode(v), new AnchorNode(AnchorKind.END));
            case ONE_OF: {
                List<QueryNode> options = new ArrayList<>();
                for (String option : split(v)) {
                    options.add(new TextNode(option));
                }
                return new ChoiceNode(options);
            }
            case NOT_CONTAINS:
                // Not a search of its own: the row that carries it narrows the others.
                return null;
            default:
                return new TextNode(v);
        }
    }

    /**
     * A shape, with the interesting part named so a value test can read it afterwards. The expression
     * can describe what an amount looks like but never that it is over a hundred thousand.
     */
    private @Nullable QueryNode buildShaped() {
        QueryNode shaped = shaped();
        if (shaped == null) {
            return null;
        }
        return relation == Relation.ANY ? shaped : new GroupNode(shaped, CAPTURED_VALUE);
    }

    private @Nullable QueryNode shaped() {
        switch (subject) {
            case NUMBER:
                return new SequenceNode(new AnchorNode(AnchorKind.WORD_BOUNDARY),
                        new RawNode(NUMBER_PATTERN), new AnchorNode(AnchorKind.WORD_BOUNDARY));
            case DATE:
                return new RawNode(DATE_PATTERN);
            case SHAPE:
                return shape == null ? null : shape.build();
            default:
                return null;
        }
    }

    /** The comparison to run on the captured value, or null when there is none. */
    public @Nullable ValueTest test() {
        if (subject == Subject.TEXT || relation == Relation.ANY || !isFilled() || subject == Subject.EXPRESSION) {
            return null;
        }
        ValueKind kind = subject == Subject.DATE ? ValueKind.DATE
                : subject == Subject.NUMBER ? ValueKind.NUMBER : ValueKind.TEXT;
        return new ValueTest(CAPTURED_VALUE, kind, relation, Texts.trim(value), Texts.trim(upper));
    }

    // ---------------------------------------------------------------- reading back

    public String describe() {
        String v = Texts.trim(value);
        String u = Texts.trim(upper);
        if (subject == Subject.EXPRESSION) {
            return "odpovídá výrazu „" + v + "“";
        }
        String what = subject == Subject.SHAPE
                ? (shape == null ? "něco ve tvaru" : shape.name())
                : subject.accusative();

        if (subject == Subject.TEXT) {
            switch (relation) {
                case WHOLE_WORD:
                    return "obsahuje celé slovo „" + v + "“";
                case STARTS_WITH:
                    return "začíná na „" + v + "“";
                case ENDS_WITH:
                    return "končí na „" + v + "“";
                case EXACT:
                    return "je přesně „" + v + "“";
                case ONE_OF:
                    return "obsahuje " + listed(v);
                case NOT_CONTAINS:
                    return "neobsahuje „" + v + "“";
                default:
                    return "obsahuje „" + v + "“";
            }
        }

        switch (relation) {
            case IS:
                return "obsahuje " + what + " " + v;
            case GREATER_THAN:
                return "obsahuje " + what + " větší než " + v;
            case LESS_THAN:
                return "obsahuje " + what + " menší než " + v;
            case BETWEEN:
                return "obsahuje " + what + " mezi " + v + " a " + u;
            default:
                return "obsahuje " + what;
        }
    }

    /**
     * Whether the node is still what this sentence would build. Comparing the built expression rather
     * than the shape of the tree keeps the rule simple and honest.
     */
    public boolean stillDescribes(@Nullable QueryNode node) {
        if (node == null) {
            return false;
        }
        QueryNode mine = build();
        return mine != null && mine.pattern().equals(node.pattern());
    }

    public Sentence copy() {
        Sentence s = new Sentence(subject, relation, value);
        s.upper = upper;
        s.shape = shape;
        return s;
    }

    // ---------------------------------------------------------------- helpers

    static List<String> split(String value) {
        return Texts.splitTrimmed(value, ";,|");
    }

    private static String listed(String value) {
        List<String> options = new ArrayList<>();
        for (String option : split(value)) {
            options.add("„" + option + "“");
        }
        switch (options.size()) {
            case 0:
                return "";
            case 1:
                return options.get(0);
            default:
                return String.join(", ", options.subList(0, options.size() - 1)) + " nebo " + options.get(options.size() - 1);
        }
    }
}
