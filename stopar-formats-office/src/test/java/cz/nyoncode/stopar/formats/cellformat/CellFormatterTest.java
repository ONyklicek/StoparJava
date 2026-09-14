package cz.nyoncode.stopar.formats.cellformat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CellFormatterTest {

    private static final double JANUARY_12_2026 = 46034;

    private static String format(double value, String code) {
        return new CellFormatter(false).format(value, 164, code).replace('\u00A0', ' ');
    }

    private static String date(double value, String code) {
        return new CellFormatter(false).format(value, 164, code);
    }

    // ---------------------------------------------------------------- General

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "4471|4471",
            "0|0",
            "0.5|0,5",
            "-12.25|-12,25",
            "1234567.891|1234567,891",
            "0.30000000000000004|0,3",
            "3.14159265358979|3,141592654",
            "123456789012|1,23457E+11",
            "0.00000000001|1E-11",
            "12345678901.5|12345678902"})
    void general_shows_what_excel_shows(double value, String expected) {
        assertEquals(expected, CellFormatter.general(value));
        assertEquals(expected, format(value, "General"));
    }

    // ---------------------------------------------------------------- numbers

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "12.5|0|13",
            "3.14159|0.00|3,14",
            "1234567|'#,##0'|1 234 567",
            "-1234.5|'#,##0.00'|-1 234,50",
            "0.256|0%|26%",
            "0.12345|0.00%|12,35%",
            "12345|0.00E+00|1,23E+04",
            "0.000123|0.00E+00|1,23E-04",
            "12345|##0.0E+0|12,3E+3",
            "7|000|007",
            "1.5|0.0#|1,5",
            "1.567|0.0#|1,57",
            "2|0.0#|2,0",
            "0.5|#.##|,5",
            "12345|'0,'|12",
            "123456789|'#,##0,,'|123",
            "1234.5|'#,##0.00\\ \"Kč\"'|1 234,50 Kč",
            "1234.5|'#,##0.00 [$€-1]'|1 234,50 €",
            "1234.5|'[$Kč-405] #,##0'|Kč 1 235",
            "-5|'[Red]#,##0;-#,##0'|-5",
            "5|'[Red]#,##0;-#,##0'|5",
            "0|'#,##0;(#,##0);\"-\"'|-",
            "-5|'#,##0;(#,##0);\"-\"'|(5)",
            "42|@|42",
            "1500|'[<1000]0;[>=1000]0.0,\" tis.\"'|1,5 tis.",
            "1234.5|'_(\"$\"* #,##0.00_);_(\"$\"* (#,##0.00);_(\"$\"* \"-\"??_);_(@_)'|' $1 234,50 '",
            "1.5|# ?/?|1 1/2"})
    void a_number_format_is_applied_in_czech(double value, String code, String expected) {
        assertEquals(expected, format(value, code));
    }

    @Test
    void a_fraction_without_a_whole_part_and_with_wider_placeholders() {
        assertEquals("3/4", format(0.75, "# ??/??").trim());
        assertEquals("5/2", format(2.5, "?/?"));
        assertEquals("3/8", format(0.375, "?/8"));
    }

    @Test
    void a_code_with_no_place_for_the_number_shows_the_number() {
        assertEquals("46034", format(46034, "\"roku\" d. mmmm yyyy"));
    }

    @Test
    void the_builtin_amount_format_uses_czech_separators() {
        assertEquals("12\u00A0480,50", new CellFormatter(false).format(12480.5, 4, BuiltinFormats.get(4)));
    }

    // ---------------------------------------------------------------- dates

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "46034|dd.mm.yyyy|12.01.2026",
            "46034|d. mmmm yyyy|12. ledna 2026",
            "46034|mmmm yyyy|leden 2026",
            "46034|d. mmm yy|12. led 26",
            "46034|dddd d. m.|pondělí 12. 1.",
            "46034|ddd|po",
            "46034|mmmmm|l",
            "46034.5|dd.mm.yyyy h:mm|12.01.2026 12:00",
            "46034.75|h:mm AM/PM|6:00 odp.",
            "46034.25|h:mm AM/PM|6:00 dop.",
            "0.50005787037037|h:mm:ss|12:00:05",
            "1.25|[h]:mm|30:00",
            "0.000694444444444444|mm:ss|01:00",
            "46034.5|yyyy-mm-dd hh:mm|2026-01-12 12:00",
            "59|dd.mm.yyyy|28.02.1900",
            "61|dd.mm.yyyy|01.03.1900",
            "46034|[$-405]d. mmmm yyyy;@|12. ledna 2026",
            "46034|m/d/yy|1/12/26"})
    void a_date_is_shown_as_a_czech_excel_shows_it(double value, String code, String expected) {
        assertEquals(expected, date(value, code));
    }

    @Test
    void the_formats_left_to_the_machine_are_czech() {
        assertEquals("dd.mm.yyyy", Czech.datePatternFor(14));
        assertEquals("d. mmm yy", Czech.datePatternFor(15));
        assertEquals("d. mmm", Czech.datePatternFor(16));
        assertEquals("mmm yy", Czech.datePatternFor(17));
        assertEquals("dd.mm.yyyy h:mm", Czech.datePatternFor(22));
        assertNull(Czech.datePatternFor(4));
        assertEquals("12.01.2026", new CellFormatter(false).format(JANUARY_12_2026, 14, Czech.datePatternFor(14)));
    }

    @Test
    void a_workbook_counting_from_1904_shows_its_own_dates() {
        assertEquals("01.01.1904", new CellFormatter(true).format(0, 14, "dd.mm.yyyy"));
        assertEquals("12.01.2026", new CellFormatter(true).format(JANUARY_12_2026 - 1462, 14, "dd.mm.yyyy"));
    }

    @Test
    void a_negative_number_in_a_date_format_is_shown_as_a_number() {
        assertEquals("-5", date(-5, "dd.mm.yyyy"));
    }

    @Test
    void date_formats_are_recognised() {
        assertTrue(DateFormats.isDateFormat(164, "dd.mm.yyyy"));
        assertTrue(DateFormats.isDateFormat(164, "[h]:mm:ss"));
        assertTrue(DateFormats.isDateFormat(164, "[$-405]d. mmmm yyyy"));
        assertTrue(DateFormats.isDateFormat(164, "dd\\.mm\\.yyyy;@"));
        assertTrue(DateFormats.isDateFormat(14, ""));
        assertTrue(DateFormats.isDateFormat(46, null));
        assertFalse(DateFormats.isDateFormat(164, "#,##0"));
        assertFalse(DateFormats.isDateFormat(164, "\"Kč\"#,##0"));
        assertFalse(DateFormats.isDateFormat(0, "General"));
        assertFalse(DateFormats.isDateFormat(164, null));
    }

    @Test
    void the_builtin_table_matches_excel() {
        assertEquals("General", BuiltinFormats.get(0));
        assertEquals("#,##0.00", BuiltinFormats.get(4));
        assertEquals("m/d/yy", BuiltinFormats.get(14));
        assertNull(BuiltinFormats.get(23));
        assertEquals("#,##0_);(#,##0)", BuiltinFormats.get(37));
        assertEquals("@", BuiltinFormats.get(49));
        assertNull(BuiltinFormats.get(50));
        assertNull(BuiltinFormats.get(-1));
    }
}
