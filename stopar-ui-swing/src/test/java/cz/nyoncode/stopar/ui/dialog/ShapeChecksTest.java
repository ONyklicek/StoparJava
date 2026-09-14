package cz.nyoncode.stopar.ui.dialog;

import cz.nyoncode.stopar.core.query.Shape;
import cz.nyoncode.stopar.core.query.Shapes;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShapeChecksTest {

    private static List<ShapeChecks.Draft> list(ShapeChecks.Draft... drafts) {
        return new ArrayList<>(Arrays.asList(drafts));
    }

    @Test
    void theShapesThatShipAreFine() {
        assertNull(ShapeChecks.firstProblem(ShapeChecks.drafts(Shapes.BUILT_IN)));
    }

    @Test
    void aNewRowIsValidFromTheStart() {
        ShapeChecks.Draft fresh = ShapeChecks.Draft.fresh();
        assertEquals("nový tvar", fresh.name);
        assertEquals("\\d{4}", fresh.pattern);
        assertEquals("2026", fresh.example);
        assertTrue(fresh.bounded);
        assertNull(ShapeChecks.firstProblem(list(fresh)));
    }

    @Test
    void aMissingName() {
        assertEquals("Jeden tvar nemá název.",
                ShapeChecks.firstProblem(list(new ShapeChecks.Draft("  ", "\\d+", "12", true))));
    }

    @Test
    void aMissingPattern() {
        assertEquals("„IČO“: chybí zápis tvaru.",
                ShapeChecks.firstProblem(list(new ShapeChecks.Draft(" IČO ", " ", "12", true))));
    }

    @Test
    void aPatternThatDoesNotCompile() {
        String problem = ShapeChecks.firstProblem(list(new ShapeChecks.Draft("kód", "[A-Z", "", true)));
        assertNotNull(problem);
        assertTrue(problem.startsWith("„kód“: Neplatný regulární výraz"), problem);
    }

    @Test
    void anExampleTheShapeDoesNotFind() {
        assertEquals("„PSČ“: příklad „60200x“ tomuhle tvaru neodpovídá.",
                ShapeChecks.firstProblem(list(new ShapeChecks.Draft("PSČ", "\\d{3}\\s?\\d{2}", "60200x", true))));
        // Not bounded, the same example is found inside the longer word.
        assertNull(ShapeChecks.firstProblem(list(new ShapeChecks.Draft("PSČ", "\\d{3}\\s?\\d{2}", "60200x", false))));
    }

    @Test
    void theExampleIsCheckedWithDiacriticsKept() {
        assertEquals("„město“: příklad „Brno“ tomuhle tvaru neodpovídá.",
                ShapeChecks.firstProblem(list(new ShapeChecks.Draft("město", "Brnó", "Brno", true))));
    }

    @Test
    void anEmptyExampleIsNotChecked() {
        assertNull(ShapeChecks.firstProblem(list(new ShapeChecks.Draft("rok", "\\d{4}", " ", true))));
    }

    @Test
    void aNameTwiceRegardlessOfCase() {
        List<ShapeChecks.Draft> drafts = list(
                new ShapeChecks.Draft("Rok", "\\d{4}", "2026", true),
                new ShapeChecks.Draft("rok", "\\d{2}", "26", true));
        assertEquals("Název „Rok“ je v seznamu dvakrát.", ShapeChecks.firstProblem(drafts));
    }

    @Test
    void rowProblemsComeBeforeDuplicates() {
        List<ShapeChecks.Draft> drafts = list(
                new ShapeChecks.Draft("rok", "\\d{4}", "2026", true),
                new ShapeChecks.Draft("ROK", "", "", true));
        List<String> problems = ShapeChecks.problems(drafts);
        assertEquals(Arrays.asList("„ROK“: chybí zápis tvaru.", "Název „rok“ je v seznamu dvakrát."), problems);
    }

    @Test
    void savedShapesAreTrimmed() {
        List<Shape> shapes = ShapeChecks.shapes(list(new ShapeChecks.Draft(" rok ", " \\d{4} ", " 2026 ", false)));
        assertEquals(new Shape("rok", "\\d{4}", "2026", false), shapes.get(0));
    }
}
