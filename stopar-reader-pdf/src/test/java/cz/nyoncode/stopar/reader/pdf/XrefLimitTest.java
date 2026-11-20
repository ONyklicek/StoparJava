package cz.nyoncode.stopar.reader.pdf;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A tiny PDF naming object 33 000 000 must not make the table allocate hundreds of megabytes. */
class XrefLimitTest {

    @Test
    @DisplayName("Object numbers beyond what the file could hold are ignored")
    void numbersAreBoundByTheFile() {
        Xref xref = new Xref(4000);
        xref.put(30_000_000, Xref.OFFSET, 10, 0);
        assertEquals(Xref.NONE, xref.type(30_000_000));
        xref.put(12, Xref.OFFSET, 10, 0);
        assertEquals(Xref.OFFSET, xref.type(12));
    }
}
