package cz.nyoncode.stopar.ui.dialog;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.model.MatchSpan;
import cz.nyoncode.stopar.core.query.Join;
import cz.nyoncode.stopar.core.query.Query;
import cz.nyoncode.stopar.core.query.QueryMatcher;
import cz.nyoncode.stopar.core.query.QueryNode;
import cz.nyoncode.stopar.core.query.QueryRow;
import cz.nyoncode.stopar.core.query.Relation;
import cz.nyoncode.stopar.core.query.Sentence;
import cz.nyoncode.stopar.core.query.Shape;
import cz.nyoncode.stopar.core.query.Subject;
import cz.nyoncode.stopar.core.search.ExpressionMatcher;
import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.core.util.Plural;
import cz.nyoncode.stopar.core.util.Texts;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** What the query builder window decides, without the window: folding the boxes, building, checking, previewing. */
final class QueryBuilding {

    /** The trial text the preview starts with: one of everything the drawer can look for. */
    static final String SAMPLE =
            "Faktura č. 2026/14 ze dne 3. 2. 2026\n"
                    + "Zákazka 4471, Řezáč s.r.o., IČO 27604977\n"
                    + "Celkem 112 400,50 Kč bez DPH\n"
                    + "Kontakt: 606 123 456, rezac@example.cz, 602 00 Brno\n"
                    + "Storno: 88 900 Kč";

    static final String NOTHING_YET = "Zatím nic — napište, co se má v souborech najít.";

    static final String SINGLE_PATTERN_NOTE = "Jedna podmínka, takže se dá zapsat jedním výrazem.";

    static final String SEPARATE_PATTERNS_NOTE = "Víc podmínek nebo porovnání hodnoty — jedním výrazem se to napsat nedá, "
            + "proto je Stopař vyhodnocuje zvlášť.";

    private QueryBuilding() {
    }

    /**
     * What the tick boxes on the front add up to. Beginning and end together are the whole thing, and a
     * beginning already sits on a word boundary — so the boxes cannot be combined into nonsense, they
     * fold into the strongest one that holds.
     */
    static Relation mainRelation(boolean wholeWord, boolean start, boolean end) {
        if (start && end) {
            return Relation.EXACT;
        }
        if (start) {
            return Relation.STARTS_WITH;
        }
        if (end) {
            return Relation.ENDS_WITH;
        }
        return wholeWord ? Relation.WHOLE_WORD : Relation.CONTAINS;
    }

    /** A beginning or an end already pins the word down, so the whole-word box has nothing left to say. */
    static boolean wholeWordAvailable(boolean start, boolean end) {
        return !start && !end;
    }

    /**
     * The query: the box at the top, the exclusion, then the drawer's rows, each only when it has
     * something in it. The sentences are copied, so the window can go on editing its own.
     */
    static Query build(String wanted, Relation relation, boolean exclude, String unwanted, List<Sentence> rows, Join join) {
        Query query = new Query();
        query.setJoin(join);
        String main = Texts.trim(wanted);
        if (!main.isEmpty()) {
            take(query, new Sentence(Subject.TEXT, relation, main));
        }
        String not = Texts.trim(unwanted);
        if (exclude && !not.isEmpty()) {
            take(query, new Sentence(Subject.TEXT, Relation.NOT_CONTAINS, not));
        }
        for (Sentence row : rows) {
            take(query, row.copy());
        }
        return query;
    }

    private static void take(Query query, Sentence sentence) {
        QueryRow row = QueryRow.from(sentence);
        if (!row.isEmpty()) {
            query.getRows().add(row);
        }
    }

    /** Rows that have to be found, as against rows that must not be. The join matters from two of them. */
    static int positives(Query query) {
        int count = 0;
        for (QueryRow row : query.getRows()) {
            if (!row.isEmpty() && !row.isNegated()) {
                count++;
            }
        }
        return count;
    }

    /**
     * The first row the engine would refuse. A row written by hand is the one that can fail, and saying
     * which is better than a red box over the whole thing.
     */
    static @Nullable String firstProblem(Query query) {
        for (QueryRow row : query.getRows()) {
            QueryNode node = row.getNode();
            if (node == null) {
                continue;
            }
            SearchOptions options = new SearchOptions();
            options.setQuery(node.pattern());
            options.setUseRegex(true);
            String problem = ExpressionMatcher.validate(options);
            if (problem != null) {
                return problem;
            }
        }
        return null;
    }

    /** Whether "Použít" can be pressed. */
    static boolean usable(Query query) {
        return !query.isEmpty() && firstProblem(query) == null;
    }

    static String description(Query query) {
        return query.isEmpty() ? NOTHING_YET : query.describe();
    }

    /** The word printed between two conditions. */
    static String joinWord(Join join) {
        return join == Join.ANY ? "NEBO" : "A ZÁROVEŇ";
    }

    /** The expression for the query, or one per row when a single one cannot say it. */
    static String patternText(Query query) {
        String single = query.singlePattern();
        if (single != null) {
            return single;
        }
        List<String> patterns = new ArrayList<>();
        for (QueryRow row : query.getRows()) {
            QueryNode node = row.getNode();
            if (node != null) {
                patterns.add(node.pattern());
            }
        }
        return String.join("\n", patterns);
    }

    static String patternNote(Query query) {
        return query.singlePattern() != null ? SINGLE_PATTERN_NOTE : SEPARATE_PATTERNS_NOTE;
    }

    /** "NÁHLED — 3 SHODY". */
    static String matchCaption(int found) {
        if (found == 0) {
            return "NÁHLED — NIC";
        }
        return "NÁHLED — " + Plural.count(found, "shoda", "shody", "shod").toUpperCase(new Locale("cs", "CZ"));
    }

    /** The note under the preview: it inherits the main window's switches. */
    static String optionsNote(boolean caseSensitive, boolean ignoreDiacritics) {
        return "Náhled počítá s nastavením v hlavním okně: "
                + (caseSensitive ? "rozlišuje velikost písmen" : "nerozlišuje velikost písmen") + ", "
                + (ignoreDiacritics ? "ignoruje háčky a čárky" : "háčky a čárky rozlišuje") + ".";
    }

    /** The placeholder of a row's value box. */
    static String hint(Subject subject, Relation relation) {
        switch (subject) {
            case DATE:
                return "1. 3. 2026";
            case NUMBER:
                return "100000";
            case EXPRESSION:
                return "například \\d{4}/\\d{1,3}";
            default:
                return relation == Relation.ONE_OF ? "možnosti oddělte středníkem" : "hledaný text";
        }
    }

    /** A line under a row when there is something worth saying about it. */
    static String note(Subject subject, @Nullable Shape shape) {
        if (subject == Subject.SHAPE && shape != null) {
            return "například " + shape.example();
        }
        if (subject == Subject.EXPRESSION) {
            return "Píše se jako regulární výraz.";
        }
        return "";
    }

    /** One line of the preview and where it is marked. */
    @Immutable
    static final class PreviewLine {
        final String text;
        final List<MatchSpan> marks;

        PreviewLine(String text, List<MatchSpan> marks) {
            this.text = text;
            this.marks = Collections.unmodifiableList(marks);
        }
    }

    /** The preview of a query over a sample, line by line. */
    @Immutable
    static final class Preview {
        final List<PreviewLine> lines;
        /** Every match, overlapping ones included, which is what the caption counts. */
        final int found;

        Preview(List<PreviewLine> lines, int found) {
            this.lines = Collections.unmodifiableList(lines);
            this.found = found;
        }
    }

    /**
     * Runs the query over each line of the sample with the main window's case and diacritics switches.
     * A line the matcher chokes on is shown unmarked rather than failing the preview.
     */
    static Preview preview(Query query, String sample, boolean caseSensitive, boolean ignoreDiacritics) {
        SearchOptions probe = new SearchOptions();
        probe.setCaseSensitive(caseSensitive);
        probe.setIgnoreDiacritics(ignoreDiacritics);
        @Nullable QueryMatcher matcher;
        try {
            matcher = new QueryMatcher(query, probe);
        } catch (RuntimeException e) {
            matcher = null;
        }
        List<PreviewLine> lines = new ArrayList<>();
        int found = 0;
        for (String line : sample.replace("\r\n", "\n").split("\n", -1)) {
            List<MatchSpan> spans;
            try {
                spans = matcher == null ? Collections.<MatchSpan>emptyList() : matcher.matches(line);
            } catch (RuntimeException e) {
                spans = Collections.emptyList();
            }
            found += spans.size();
            List<MatchSpan> marks = new ArrayList<>();
            int position = 0;
            for (MatchSpan span : spans) {
                if (span.start() < position || span.end() > line.length()) {
                    continue;
                }
                marks.add(span);
                position = span.end();
            }
            lines.add(new PreviewLine(line, marks));
        }
        return new Preview(lines, found);
    }
}
