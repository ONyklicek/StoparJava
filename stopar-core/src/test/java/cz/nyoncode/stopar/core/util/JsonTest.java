package cz.nyoncode.stopar.core.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The small JSON codec behind the settings file. */
class JsonTest {

    private static String nested(int depth) {
        return Texts.repeat("[", depth) + Texts.repeat("]", depth);
    }

    @Test
    @DisplayName("Integers come back as Long, anything with a fraction or exponent as Double")
    void numbersKeepTheirKind() {
        assertEquals(12L, Json.parse("12"));
        assertEquals(-7L, Json.parse("-7"));
        assertEquals(1.5, Json.parse("1.5"));
        assertEquals(1000.0, Json.parse("1e3"));
        assertEquals(-2.5e-3, Json.parse("-2.5E-3"));
        assertEquals(0.0, Json.parse("0.0"));
        // Too long for a long: read as a double rather than overflowing.
        assertInstanceOf(Double.class, Json.parse("12345678901234567890"));
    }

    @Test
    @DisplayName("Doubles are written so they read back as doubles")
    void doublesAreWrittenSoTheyReadBackAsDoubles() {
        assertEquals("1280.0\n", Json.write(1280.0));
        assertEquals("0.5\n", Json.write(0.5));
        assertEquals("-3.0\n", Json.write(-3.0));
        assertEquals(1.0E20, Json.parse(Json.write(1.0E20).trim()));
        assertEquals(1024.5, Json.parse(Json.write(1024.5).trim()));
        assertInstanceOf(Double.class, Json.parse(Json.write(3.0).trim()));
    }

    @Test
    @DisplayName("A number JSON cannot hold is written as null")
    void aNumberJsonCannotHoldIsWrittenAsNull() {
        assertEquals("null\n", Json.write(Double.NaN));
        assertEquals("null\n", Json.write(Double.POSITIVE_INFINITY));
    }

    @ParameterizedTest
    @ValueSource(strings = {"01x", "-", "1.", ".5", "1e", "+1", "1.5.5"})
    @DisplayName("A malformed number is refused")
    void aMalformedNumberIsRefused(String text) {
        assertThrows(Json.JsonException.class, () -> Json.parse(text));
    }

    @Test
    @DisplayName("Nesting up to the limit is read")
    void nestingUpToTheLimitIsRead() {
        Object parsed = Json.parse(nested(Json.MAX_DEPTH));
        for (int i = 0; i < Json.MAX_DEPTH - 1; i++) {
            assertInstanceOf(List.class, parsed);
            parsed = ((List<?>) parsed).get(0);
        }
        assertEquals(new ArrayList<>(), parsed);
    }

    @Test
    @DisplayName("Nesting past the limit is refused, not followed into a stack overflow")
    void nestingPastTheLimitIsRefused() {
        assertThrows(Json.JsonException.class, () -> Json.parse(nested(Json.MAX_DEPTH + 2)));
        assertThrows(Json.JsonException.class, () -> Json.parse(nested(100_000)));
        String objects = Texts.repeat("{\"a\":", 1000) + "1" + Texts.repeat("}", 1000);
        assertThrows(Json.JsonException.class, () -> Json.parse(objects));
    }

    @Test
    @DisplayName("A string longer than the limit is refused")
    void aStringLongerThanTheLimitIsRefused() {
        String fits = "\"" + Texts.repeat("x", Json.MAX_STRING) + "\"";
        assertEquals(Json.MAX_STRING, ((String) Json.parse(fits)).length());

        String tooLong = "\"" + Texts.repeat("x", Json.MAX_STRING + 1) + "\"";
        assertThrows(Json.JsonException.class, () -> Json.parse(tooLong));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "{", "[1,", "{\"a\" 1}", "{a: 1}", "[1 2]", "\"a\nb\"", "\"\\x\"", "\"\\u12G4\"",
            "tru", "nul", "{} {}", "[1],", "'a'"})
    @DisplayName("Malformed JSON is refused")
    void malformedJsonIsRefused(String text) {
        assertThrows(Json.JsonException.class, () -> Json.parse(text));
    }

    @Test
    @DisplayName("Strings come back with their escapes decoded")
    void stringsComeBackWithTheirEscapesDecoded() {
        assertEquals("a\"b\\c/d\b\f\n\r\tž€", Json.parse("\"a\\\"b\\\\c\\/d\\b\\f\\n\\r\\t\\u017e\\u20AC\""));
    }

    @Test
    @DisplayName("Whatever is written reads back the same")
    void whateverIsWrittenReadsBackTheSame() {
        Map<String, Object> inner = new LinkedHashMap<>();
        inner.put("prázdný", new LinkedHashMap<String, Object>());
        inner.put("seznam", Arrays.asList("a", 1L, 2.5, true, null));
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("Theme", "Dark \"noc\"\n\t\u0001\u2028");
        map.put("Folders", Arrays.asList("S:\\Zakázky", "\\\\nas\\archiv"));
        map.put("Nested", inner);
        map.put("Empty", new ArrayList<>());

        String written = Json.write(map);

        assertEquals(map, Json.parse(written));
        assertTrue(written.startsWith("{\n  \"Theme\": "), written);
        assertTrue(written.contains("\\u0001") && written.contains("\\u2028"), written);
    }

    @Test
    @DisplayName("Keys keep their order and a repeated key keeps its last value")
    void keysKeepTheirOrder() {
        Object parsed = Json.parse(" { \"b\": 1, \"a\": 2, \"b\": 3 } ");

        assertInstanceOf(Map.class, parsed);
        assertEquals(Arrays.asList("b", "a"), new ArrayList<>(((Map<?, ?>) parsed).keySet()));
        assertEquals(3L, ((Map<?, ?>) parsed).get("b"));
    }

    @Test
    @DisplayName("Literals are read")
    void literalsAreRead() {
        assertEquals(Boolean.TRUE, Json.parse("true"));
        assertEquals(Boolean.FALSE, Json.parse("false"));
        assertNull(Json.parse("null"));
    }

    @Test
    @DisplayName("A value the codec does not know is refused when written")
    void anUnknownValueIsRefusedWhenWritten() {
        assertThrows(IllegalArgumentException.class, () -> Json.write(new Object()));
    }
}
