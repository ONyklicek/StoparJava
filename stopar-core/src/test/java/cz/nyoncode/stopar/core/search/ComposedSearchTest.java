package cz.nyoncode.stopar.core.search;

import cz.nyoncode.stopar.core.model.FileResult;
import cz.nyoncode.stopar.core.model.Hit;
import cz.nyoncode.stopar.core.query.Join;
import cz.nyoncode.stopar.core.query.Query;
import cz.nyoncode.stopar.core.query.QueryRow;
import cz.nyoncode.stopar.core.query.Relation;
import cz.nyoncode.stopar.core.query.Sentence;
import cz.nyoncode.stopar.core.query.Shapes;
import cz.nyoncode.stopar.core.query.Subject;
import cz.nyoncode.stopar.core.testing.Searches;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Ported from ComposedSearchTests: a composed query driven through the real engine over real files.
 * "Obsahuje fakturu a zároveň částku nad sto tisíc" is two places in one line, and a single
 * expression can only ever find one of them.
 */
class ComposedSearchTest {

    @TempDir
    Path root;

    @BeforeEach
    void files() throws IOException {
        write("velka.txt", "Faktura 2026/14 ze dne 5. 4. 2026, celkem 112 400 Kč");
        write("mala.txt", "Faktura 2026/15 ze dne 3. 2. 2026, celkem 88 900 Kč");
        write("storno.txt", "Faktura 2026/16, celkem 150 000 Kč, storno");
        write("objednavka.txt", "Objednávka 2026/17, celkem 200 000 Kč");
    }

    private void write(String name, String text) throws IOException {
        Searches.write(root.resolve(name), text + "\n");
    }

    private static QueryRow row(Subject subject, Relation relation, String value) {
        return QueryRow.from(new Sentence(subject, relation, value));
    }

    private static QueryRow shaped(String name) {
        Sentence sentence = new Sentence(Subject.SHAPE, Relation.ANY, "");
        sentence.setShape(Shapes.named(Shapes.BUILT_IN, name));
        return QueryRow.from(sentence);
    }

    private SearchOptions composed(Join join, QueryRow... rows) {
        Query query = new Query();
        query.setJoin(join);
        query.getRows().addAll(Arrays.asList(rows));
        SearchOptions options = Searches.options(root, "");
        options.setComposed(query);
        return options;
    }

    private List<String> search(Join join, QueryRow... rows) {
        return Searches.run(composed(join, rows)).names();
    }

    @Test
    @DisplayName("Two conditions at once over real files")
    void twoConditionsAtOnce() {
        assertEquals(Arrays.asList("storno.txt", "velka.txt"),
                search(Join.ALL,
                        row(Subject.TEXT, Relation.CONTAINS, "faktura"),
                        row(Subject.NUMBER, Relation.GREATER_THAN, "100000")));
    }

    @Test
    @DisplayName("And the one that must not be there")
    void andTheOneThatMustNotBeThere() {
        assertEquals(Arrays.asList("velka.txt"),
                search(Join.ALL,
                        row(Subject.TEXT, Relation.CONTAINS, "faktura"),
                        row(Subject.NUMBER, Relation.GREATER_THAN, "100000"),
                        row(Subject.TEXT, Relation.NOT_CONTAINS, "storno")));
    }

    @Test
    @DisplayName("Any widens it again")
    void anyWidensItAgain() {
        assertEquals(Arrays.asList("mala.txt", "objednavka.txt", "storno.txt", "velka.txt"),
                search(Join.ANY,
                        row(Subject.TEXT, Relation.CONTAINS, "faktura"),
                        row(Subject.TEXT, Relation.CONTAINS, "objednávka")));
    }

    @Test
    @DisplayName("A date in the text can be compared over real files")
    void aDateCanBeComparedOverRealFiles() {
        assertEquals(Arrays.asList("velka.txt"), search(Join.ALL, row(Subject.DATE, Relation.GREATER_THAN, "1.3.2026")));
    }

    @Test
    @DisplayName("A shape on its own finds everything that has one")
    void aShapeOnItsOwnFindsEverythingThatHasOne() {
        assertEquals(Arrays.asList("mala.txt", "objednavka.txt", "storno.txt", "velka.txt"),
                search(Join.ALL, shaped("číslo zakázky")));
    }

    @Test
    @DisplayName("The highlight lands on what was asked for")
    void theHighlightLandsOnWhatWasAskedFor() {
        SearchOptions options = composed(Join.ALL,
                row(Subject.TEXT, Relation.CONTAINS, "faktura"),
                row(Subject.NUMBER, Relation.GREATER_THAN, "100000"));

        FileResult file = Searches.run(options).single("velka.txt");
        List<String> shown = new ArrayList<>();
        for (Hit hit : file.hits()) {
            shown.add(hit.preview().substring(hit.previewMatchStart(), hit.previewMatchStart() + hit.previewMatchLength()));
        }

        // Both rows, in the order they stand in the line — not the whole line.
        assertEquals(Arrays.asList("Faktura", "112 400"), shown);
    }

    @Test
    @DisplayName("A typed query still works exactly as before")
    void aTypedQueryStillWorks() {
        assertEquals(Arrays.asList("mala.txt", "storno.txt", "velka.txt"),
                Searches.run(Searches.options(root, "faktura")).names());
    }

    @Test
    @DisplayName("An empty composed query falls back to what was typed")
    void anEmptyComposedQueryFallsBackToWhatWasTyped() {
        SearchOptions options = Searches.options(root, "objednávka");
        options.setComposed(new Query());

        assertEquals(Arrays.asList("objednavka.txt"), Searches.run(options).names());
    }
}
