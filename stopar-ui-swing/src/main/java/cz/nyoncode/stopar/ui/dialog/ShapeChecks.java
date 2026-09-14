package cz.nyoncode.stopar.ui.dialog;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;
import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.query.Shape;
import cz.nyoncode.stopar.core.search.ExpressionMatcher;
import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.core.util.Texts;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** The rows of the shape editor and what is wrong with them. */
final class ShapeChecks {

    private static final Locale CZECH = new Locale("cs", "CZ");

    /** One row of the editor. {@link Shape} itself is immutable; this is not. */
    @NotThreadSafe
    static final class Draft {
        String name;
        String pattern;
        String example;
        boolean bounded;

        Draft(String name, String pattern, String example, boolean bounded) {
            this.name = name;
            this.pattern = pattern;
            this.example = example;
            this.bounded = bounded;
        }

        static Draft of(Shape shape) {
            return new Draft(shape.name(), shape.pattern(), shape.example(), shape.bounded());
        }

        /** A new row to overwrite: a form that is valid from the start. */
        static Draft fresh() {
            return new Draft("nový tvar", "\\d{4}", "2026", true);
        }

        Shape toShape() {
            return new Shape(Texts.trim(name), Texts.trim(pattern), Texts.trim(example), bounded);
        }
    }

    private ShapeChecks() {
    }

    static List<Draft> drafts(List<Shape> shapes) {
        List<Draft> drafts = new ArrayList<>();
        for (Shape shape : shapes) {
            drafts.add(Draft.of(shape));
        }
        return drafts;
    }

    static List<Shape> shapes(List<Draft> drafts) {
        List<Shape> shapes = new ArrayList<>();
        for (Draft draft : drafts) {
            shapes.add(draft.toShape());
        }
        return shapes;
    }

    /**
     * The first thing wrong with the list, or null. Every row needs a name, an expression that compiles,
     * and an example the expression finds. The example is not decoration: it is the only thing standing
     * between a typo in a form and a search that quietly never matches.
     */
    static @Nullable String firstProblem(List<Draft> drafts) {
        List<String> problems = problems(drafts);
        return problems.isEmpty() ? null : problems.get(0);
    }

    static List<String> problems(List<Draft> drafts) {
        List<String> problems = new ArrayList<>();
        for (Draft draft : drafts) {
            String name = Texts.trim(draft.name);
            if (name.isEmpty()) {
                problems.add("Jeden tvar nemá název.");
                continue;
            }
            String where = "„" + name + "“";
            if (Texts.trim(draft.pattern).isEmpty()) {
                problems.add(where + ": chybí zápis tvaru.");
                continue;
            }
            Shape shape = draft.toShape();
            String pattern = shape.build().pattern();

            SearchOptions options = new SearchOptions();
            options.setQuery(pattern);
            options.setUseRegex(true);
            String problem = ExpressionMatcher.validate(options);
            if (problem != null) {
                problems.add(where + ": " + problem);
                continue;
            }
            if (shape.example().isEmpty()) {
                continue;
            }
            if (!matches(pattern, shape.example())) {
                problems.add(where + ": příklad „" + shape.example() + "“ tomuhle tvaru neodpovídá.");
            }
        }

        Map<String, String> firstSpelling = new LinkedHashMap<>();
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Draft draft : drafts) {
            String name = Texts.trim(draft.name);
            if (name.isEmpty()) {
                continue;
            }
            String key = name.toLowerCase(CZECH);
            firstSpelling.putIfAbsent(key, name);
            counts.merge(key, 1, Integer::sum);
        }
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            if (entry.getValue() > 1) {
                problems.add("Název „" + firstSpelling.get(entry.getKey()) + "“ je v seznamu dvakrát.");
            }
        }
        return problems;
    }

    private static boolean matches(String pattern, String example) {
        SearchOptions options = new SearchOptions();
        options.setQuery(pattern);
        options.setUseRegex(true);
        options.setIgnoreDiacritics(false);
        try {
            return !new ExpressionMatcher(options).matches(example).isEmpty();
        } catch (RuntimeException e) {
            return false;
        }
    }
}
