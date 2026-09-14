package cz.nyoncode.stopar.core.query;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;
import cz.nyoncode.stopar.core.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * A whole query: rows and how they go together.
 *
 * <p>This is the thing a single expression cannot be. "Contains an invoice number <em>and</em> an
 * amount over a hundred thousand" is two places in the text at once. Evaluating the rows separately
 * makes all, any and not ordinary boolean work.
 */
@NotThreadSafe
public final class Query {

    private final List<QueryRow> rows = new ArrayList<>();
    private Join join = Join.ALL;

    public List<QueryRow> getRows() {
        return rows;
    }

    public Join getJoin() {
        return join;
    }

    public void setJoin(Join join) {
        this.join = join;
    }

    public boolean isEmpty() {
        for (QueryRow row : rows) {
            if (!row.isEmpty()) {
                return false;
            }
        }
        return true;
    }

    /**
     * The expression for the whole query, when there is one. A query of one positive row without a
     * value test is an ordinary expression; anything more has no single-expression form.
     */
    public @Nullable String singlePattern() {
        List<QueryRow> filled = new ArrayList<>();
        for (QueryRow row : rows) {
            if (!row.isEmpty()) {
                filled.add(row);
            }
        }
        if (filled.size() == 1 && !filled.get(0).isNegated() && filled.get(0).getSentence().test() == null) {
            QueryNode node = filled.get(0).getNode();
            return node == null ? null : node.pattern();
        }
        return null;
    }

    /** The query in words, which is the readout the window leads with. */
    public String describe() {
        List<String> wanted = new ArrayList<>();
        List<String> forbidden = new ArrayList<>();
        for (QueryRow row : rows) {
            if (row.isEmpty()) {
                continue;
            }
            String d = row.describe();
            if (d.isEmpty()) {
                continue;
            }
            (row.isNegated() ? forbidden : wanted).add(d);
        }
        if (wanted.isEmpty() && forbidden.isEmpty()) {
            return "";
        }

        String joiner = join == Join.ALL ? " a zároveň " : " nebo ";
        String sentence;
        switch (wanted.size()) {
            case 0:
                sentence = "";
                break;
            case 1:
                sentence = wanted.get(0);
                break;
            default:
                sentence = String.join(", ", wanted.subList(0, wanted.size() - 1)) + joiner + wanted.get(wanted.size() - 1);
        }

        if (!forbidden.isEmpty()) {
            String never = String.join(" ani ", forbidden);
            sentence = sentence.isEmpty() ? never : sentence + " a zároveň " + never;
        }
        return "Najde text, který " + sentence + ".";
    }
}
