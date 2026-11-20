package cz.nyoncode.stopar.core.text;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** One-line exports laid out for reading. */
class PrettyTest {

    @Test
    @DisplayName("XML: an element per line, short text kept with its element")
    void xml() {
        assertEquals(Arrays.asList(
                "<?xml version=\"1.0\"?>",
                "<faktury>",
                "  <faktura cislo=\"a>b\">",
                "    <castka>12</castka>",
                "    <pozn/>",
                "    <prazdna></prazdna>",
                "  </faktura>",
                "</faktury>"),
                Pretty.xml("<?xml version=\"1.0\"?><faktury><faktura cislo=\"a>b\"> <castka>12</castka><pozn/>"
                        + "<prazdna></prazdna></faktura></faktury>"));
    }

    @Test
    @DisplayName("XML: a fragment cut out of the middle comes through")
    void xmlFragment() {
        assertTrue(Pretty.xml("ka>12</castka></faktura><faktura><castka>13").size() >= 3);
    }

    @Test
    @DisplayName("JSON: members on their own lines, nesting indented, strings untouched")
    void json() {
        assertEquals(Arrays.asList(
                "{",
                "  \"a\": 1,",
                "  \"b\": [",
                "    \"x, {y}\",",
                "    {}",
                "  ]",
                "}"),
                Pretty.json("{\"a\":1,\"b\":[\"x, {y}\",{}]}"));
    }
}
