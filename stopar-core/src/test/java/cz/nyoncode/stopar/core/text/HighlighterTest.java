package cz.nyoncode.stopar.core.text;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What each kind of line is coloured as. */
class HighlighterTest {

    /** The kind of the character at the start of {@code part} in {@code text}. */
    private static TokenKind kindAt(List<Token> tokens, String text, String part) {
        int at = text.indexOf(part);
        for (Token token : tokens) {
            if (token.start() <= at && at < token.end()) {
                return token.kind();
            }
        }
        return TokenKind.PLAIN;
    }

    @Test
    @DisplayName("XML: tags, attributes, values, entities and comments")
    void xml() {
        String line = "<faktura cislo=\"2026/14\">Novák &amp; syn</faktura> <!-- pozn -->";
        List<Token> tokens = Highlighter.line(Syntax.XML, line);
        assertEquals(TokenKind.TAG, kindAt(tokens, line, "faktura"));
        assertEquals(TokenKind.ATTRIBUTE, kindAt(tokens, line, "cislo"));
        assertEquals(TokenKind.STRING, kindAt(tokens, line, "2026/14"));
        assertEquals(TokenKind.PLAIN, kindAt(tokens, line, "Novák"));
        assertEquals(TokenKind.ENTITY, kindAt(tokens, line, "&amp;"));
        assertEquals(TokenKind.COMMENT, kindAt(tokens, line, "pozn"));
    }

    @Test
    @DisplayName("XML: a comment and a tag carry over into the next line")
    void xmlAcrossLines() {
        Highlighter.State state = new Highlighter.State();
        Highlighter.line(Syntax.XML, "<a x=\"1\" <!-- not a comment", state);
        String second = "   y=\"2\">text";
        List<Token> tokens = Highlighter.line(Syntax.XML, second, state);
        assertEquals(TokenKind.ATTRIBUTE, kindAt(tokens, second, "y"));
        assertEquals(TokenKind.PLAIN, kindAt(tokens, second, "text"));

        Highlighter.State comment = new Highlighter.State();
        Highlighter.line(Syntax.XML, "<!-- start", comment);
        String inside = "still <b>comment</b> -->  <c/>";
        List<Token> next = Highlighter.line(Syntax.XML, inside, comment);
        assertEquals(TokenKind.COMMENT, kindAt(next, inside, "still"));
        assertEquals(TokenKind.TAG, kindAt(next, inside, "c/"));
    }

    @Test
    @DisplayName("JSON: keys apart from string values, numbers and constants")
    void json() {
        String line = "  \"cislo\": \"2026/14\", \"castka\": -12.5, \"zaplaceno\": true";
        List<Token> tokens = Highlighter.line(Syntax.JSON, line);
        assertEquals(TokenKind.KEY, kindAt(tokens, line, "\"cislo\""));
        assertEquals(TokenKind.STRING, kindAt(tokens, line, "\"2026/14\""));
        assertEquals(TokenKind.NUMBER, kindAt(tokens, line, "-12.5"));
        assertEquals(TokenKind.CONSTANT, kindAt(tokens, line, "true"));
    }

    @Test
    @DisplayName("Configuration: sections, keys, values and comments")
    void keyValue() {
        assertEquals(TokenKind.TAG, Highlighter.line(Syntax.KEY_VALUE, "[database]").get(0).kind());
        assertEquals(TokenKind.COMMENT, Highlighter.line(Syntax.KEY_VALUE, "  # poznamka").get(0).kind());
        String line = "db.url=jdbc:sqlserver://srv";
        List<Token> tokens = Highlighter.line(Syntax.KEY_VALUE, line);
        assertEquals(TokenKind.KEY, kindAt(tokens, line, "db.url"));
        String yaml = "port: 8080";
        assertEquals(TokenKind.NUMBER, kindAt(Highlighter.line(Syntax.KEY_VALUE, yaml), yaml, "8080"));
    }

    @Test
    @DisplayName("Code: keywords, strings, comments, also a block comment over lines")
    void code() {
        String line = "public int x = 42; // hotovo";
        List<Token> tokens = Highlighter.line(Syntax.CODE, line);
        assertEquals(TokenKind.KEYWORD, kindAt(tokens, line, "public"));
        assertEquals(TokenKind.NUMBER, kindAt(tokens, line, "42"));
        assertEquals(TokenKind.COMMENT, kindAt(tokens, line, "hotovo"));

        Highlighter.State state = new Highlighter.State();
        Highlighter.line(Syntax.CODE, "/* zacatek", state);
        String end = "konec */ return \"a\";";
        List<Token> next = Highlighter.line(Syntax.CODE, end, state);
        assertEquals(TokenKind.COMMENT, kindAt(next, end, "konec"));
        assertEquals(TokenKind.KEYWORD, kindAt(next, end, "return"));
        assertEquals(TokenKind.STRING, kindAt(next, end, "\"a\""));

        String sql = "SELECT * FROM faktury -- vse";
        List<Token> sqlTokens = Highlighter.line(Syntax.SQL, sql);
        assertEquals(TokenKind.KEYWORD, kindAt(sqlTokens, sql, "SELECT"));
        assertEquals(TokenKind.COMMENT, kindAt(sqlTokens, sql, "vse"));
    }

    @Test
    @DisplayName("Log: stamp, level, thread, logger, exception and stack frames")
    void log() {
        String line = "2026-11-20 14:03:22,481 ERROR [http-nio-8080-exec-3] cz.firma.fakturace.Ulozeni"
                + " - Nepodarilo se ulozit: java.io.IOException: disk plny";
        List<Token> tokens = Highlighter.line(Syntax.LOG, line);
        assertEquals(TokenKind.TIMESTAMP, kindAt(tokens, line, "2026-11-20"));
        assertEquals(TokenKind.LEVEL_ERROR, kindAt(tokens, line, "ERROR"));
        assertEquals(TokenKind.THREAD, kindAt(tokens, line, "[http-nio"));
        assertEquals(TokenKind.LOGGER, kindAt(tokens, line, "cz.firma"));
        assertEquals(TokenKind.EXCEPTION, kindAt(tokens, line, "java.io.IOException"));
        assertEquals(TokenKind.PLAIN, kindAt(tokens, line, "Nepodarilo"));

        String frame = "\tat cz.firma.fakturace.Ulozeni.uloz(Ulozeni.java:42)";
        assertEquals(TokenKind.STACK, kindAt(Highlighter.line(Syntax.LOG, frame), frame, "at "));
        assertTrue(Highlighter.continuesEntry(frame));
        assertTrue(Highlighter.continuesEntry("Caused by: java.lang.NullPointerException"));
        assertFalse(Highlighter.continuesEntry(line));
    }

    @Test
    @DisplayName("Log levels as loggers write them, and not words in the message")
    void levels() {
        assertEquals(LogLevel.ERROR, Highlighter.level("2026-11-20 14:03 ERROR start"));
        assertEquals(LogLevel.WARNING, Highlighter.level("[2026-11-20 14:03:01] [warn] disk"));
        assertEquals(LogLevel.INFO, Highlighter.level("20.11.2026 14:03:22 INFO  Spusteno"));
        assertEquals(LogLevel.DEBUG, Highlighter.level("ts=1 level=debug msg=x"));
        assertEquals(LogLevel.ERROR, Highlighter.level("SEVERE: Servlet failed"));
        assertEquals(LogLevel.TRACE, Highlighter.level("{\"level\":\"trace\",\"msg\":\"x\"}"));
        assertNull(Highlighter.level("2026-11-20 14:03 uzivatel opravil error v textu"));
        assertNull(Highlighter.level("ErrorHandler zaregistrovan"));
    }
}
