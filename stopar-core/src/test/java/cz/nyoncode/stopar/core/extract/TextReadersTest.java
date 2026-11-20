package cz.nyoncode.stopar.core.extract;

import cz.nyoncode.stopar.core.io.BytesInput;
import cz.nyoncode.stopar.core.model.TextBlock;
import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.core.util.Charsets;
import cz.nyoncode.stopar.core.util.Lists;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Ported from FormatTests, the formats the core reads itself: plain text and source, markup, RTF,
 * saved e-mail and the crude scan. The Office, OpenDocument, PDF and ZIP cases live with their readers.
 */
class TextReadersTest {

    /** What every fixture hides somewhere inside itself. */
    private static final String NEEDLE = "Zakazka 4471";

    private static List<TextBlock> blocks(String extension, byte[] bytes) throws IOException {
        SearchOptions options = new SearchOptions();
        options.setSearchZip(true);
        Extractors extractors = Extractors.standard();
        return extractors.extractAll(extension, new BytesInput(bytes), ReadContext.of(options, extractors));
    }

    private static boolean contains(List<TextBlock> blocks, String text) {
        return blocks.stream().anyMatch(b -> b.text().contains(text));
    }

    private static byte[] richText(String text) {
        return ("{\\rtf1\\ansi\\ansicpg1250{\\fonttbl{\\f0 Arial;}}\\f0 Vazeny pane,\\par " + text + "\\par}")
                .getBytes(Charsets.ANSI);
    }

    /** An e-mail as a client saves one, with a line written the way a client writes an accented letter. */
    private static byte[] email(String text) {
        return ("From: podatelna@nemocnice.cz\r\n"
                + "Subject: Nabidka\r\n"
                + "Content-Transfer-Encoding: quoted-printable\r\n"
                + "\r\n"
                + text + " p=C5=99evzata\r\n").getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] markup(String text) {
        return ("<html><head><style>b{color:red}</style></head><body><!-- pozn -->"
                + "<div>" + text + "</div><script>var tajne = 1;</script></body></html>").getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] plainText(String text) {
        return ("prvni radek\n" + text + "\ntreti radek\n").getBytes(StandardCharsets.UTF_8);
    }

    /** A message as Outlook writes one: subject and body two bytes per character, amid binary structure. */
    private static byte[] compoundFile(String text) {
        byte[] subject = "Nabidka pro nemocnici".getBytes(StandardCharsets.UTF_16LE);
        byte[] body = text.getBytes(StandardCharsets.UTF_16LE);
        byte[] file = new byte[4096];
        file[0] = (byte) 0xD0;
        file[1] = (byte) 0xCF;
        file[2] = 0x11;
        file[3] = (byte) 0xE0;
        System.arraycopy(subject, 0, file, 1024, subject.length);
        System.arraycopy(body, 0, file, 2048, body.length);
        return file;
    }

    /** The binary workbook keeps its text in the package as it is; only the crude scan reaches it. */
    private static byte[] binaryWorkbook(String text) {
        byte[] bytes = text.getBytes(Charsets.ANSI);
        byte[] file = new byte[512 + bytes.length];
        file[0] = 0x50;
        file[1] = 0x4B;
        file[2] = 0x03;
        file[3] = 0x04;
        System.arraycopy(bytes, 0, file, 256, bytes.length);
        return file;
    }

    static Stream<String> textExtensions() {
        return TextReaders.PLAIN.stream();
    }

    static Stream<String> markupExtensions() {
        return TextReaders.MARKUP.stream();
    }

    static Stream<String> crudeExtensions() {
        return TextReaders.BINARY_ONLY.stream();
    }

    @ParameterizedTest
    @MethodSource("textExtensions")
    @DisplayName("Every text format gives up its text")
    void everyTextFormatGivesUpItsText(String extension) throws IOException {
        List<TextBlock> blocks = blocks(extension, plainText(NEEDLE));
        assertTrue(blocks.stream().anyMatch(b -> b.location().equals("Řádek 2") && b.text().contains(NEEDLE)), blocks.toString());
    }

    @ParameterizedTest
    @MethodSource("markupExtensions")
    @DisplayName("Every markup format gives up its text")
    void everyMarkupFormatGivesUpItsText(String extension) throws IOException {
        assertTrue(contains(blocks(extension, markup(NEEDLE)), NEEDLE));
    }

    @ParameterizedTest
    @MethodSource("crudeExtensions")
    @DisplayName("Every format of the crude scan gives up its text")
    void everyCrudeFormatGivesUpItsText(String extension) throws IOException {
        byte[] bytes = extension.equals(".xlsb") ? binaryWorkbook(NEEDLE) : compoundFile(NEEDLE);
        assertTrue(contains(blocks(extension, bytes), NEEDLE));
    }

    @Test
    @DisplayName("RTF and e-mail give up their text")
    void rtfAndEmailGiveUpTheirText() throws IOException {
        assertTrue(contains(blocks(".rtf", richText(NEEDLE)), NEEDLE));
        assertTrue(contains(blocks(".eml", email(NEEDLE)), NEEDLE));
    }

    /**
     * The list above against the one the core answers questions with. A format added to the readers
     * and not tried here fails the build rather than being taken on trust.
     */
    @Test
    @DisplayName("Every format the core offers is tried here")
    void everyFormatTheCoreOffersIsTriedHere() {
        Set<String> tried = new LinkedHashSet<>();
        tried.addAll(TextReaders.PLAIN);
        tried.addAll(TextReaders.MARKUP);
        tried.addAll(TextReaders.XML);
        tried.addAll(TextReaders.BINARY_ONLY);
        tried.addAll(Arrays.asList(".rtf", ".eml"));

        assertEquals(tried, new TextReaders().extensions());
        assertTrue(Extractors.standard().supportedExtensions().containsAll(tried));
    }

    // ---------------------------------------------------------------- where it was

    @Test
    @DisplayName("A text file says which line")
    void aTextFileSaysWhichLine() throws IOException {
        List<TextBlock> blocks = blocks(".txt", plainText(NEEDLE));

        assertEquals(Lists.of(new TextBlock("Řádek 1", "prvni radek"), new TextBlock("Řádek 2", NEEDLE),
                new TextBlock("Řádek 3", "treti radek")), blocks);
    }

    @Test
    @DisplayName("Line numbers count blank lines and every kind of line end")
    void lineNumbersCountBlankLinesAndEveryLineEnd() throws IOException {
        List<TextBlock> blocks = blocks(".log", "a\r\n\r\nb\rc\n\nd".getBytes(StandardCharsets.UTF_8));

        assertEquals(Lists.of(new TextBlock("Řádek 1", "a"), new TextBlock("Řádek 3", "b"),
                new TextBlock("Řádek 4", "c"), new TextBlock("Řádek 6", "d")), blocks);
    }

    @Test
    @DisplayName("An old format says that the place is only approximate")
    void anOldFormatSaysThatThePlaceIsOnlyApproximate() throws IOException {
        // Nothing in a .ppt or a .msg says where the text sat, so the column says so.
        List<TextBlock> blocks = blocks(".msg", compoundFile("Zákazka 4471 pro Řezáče"));

        assertTrue(blocks.stream().allMatch(b -> b.location().startsWith("Hrubé prohledání")));
        // Outlook writes two bytes per character, which is why the scan decodes every file twice.
        assertTrue(contains(blocks, "Řezáče"));
        assertTrue(contains(blocks, "Nabidka pro nemocnici"));
        assertTrue(new TextReaders().hasBinaryFallback(".msg"));
        assertFalse(new TextReaders().hasBinaryFallback(".txt"));
    }

    // ---------------------------------------------------------------- what a format can still do

    @Test
    @DisplayName("Text in the local code page is read without a byte-order mark")
    void textInTheLocalCodePageIsRead() throws IOException {
        List<TextBlock> blocks = blocks(".txt", "Zákazka číslo 4471 pro Řezáče\r\n".getBytes(Charsets.ANSI));
        assertEquals("Zákazka číslo 4471 pro Řezáče", blocks.get(0).text());
    }

    @Test
    @DisplayName("Text with a byte-order mark is read in the encoding the mark names")
    void textWithAByteOrderMarkIsRead() throws IOException {
        byte[] utf16 = "﻿Řezáč\n".getBytes(StandardCharsets.UTF_16LE);
        assertEquals("Řezáč", blocks(".txt", utf16).get(0).text());
        byte[] utf16be = "﻿Řezáč\n".getBytes(StandardCharsets.UTF_16BE);
        assertEquals("Řezáč", blocks(".txt", utf16be).get(0).text());
        byte[] utf8 = "﻿Řezáč\n".getBytes(StandardCharsets.UTF_8);
        assertEquals("Řezáč", blocks(".txt", utf8).get(0).text());
    }

    @Test
    @DisplayName("A UTF-8 letter cut by the end of the probe does not turn the file into CP1250")
    void aLetterCutByTheEndOfTheProbeDoesNotChangeTheEncoding() throws IOException {
        StringBuilder sb = new StringBuilder();
        // 'ř' is two bytes; 65535 bytes of 'x' put its first byte last in the 64 kB probe.
        for (int i = 0; i < 65535; i++) {
            sb.append('x');
        }
        sb.append("řádek\n");
        List<TextBlock> blocks = blocks(".txt", sb.toString().getBytes(StandardCharsets.UTF_8));

        // The 64 kB line limit splits the text between ř and á; together the pieces read as written.
        StringBuilder joined = new StringBuilder();
        for (TextBlock block : blocks) {
            joined.append(block.text());
        }
        assertTrue(joined.toString().endsWith("xřádek"), blocks.get(blocks.size() - 1).text());
    }

    @Test
    @DisplayName("RTF decodes the bytes through the code page it declares")
    void rtfDecodesTheBytesThroughTheDeclaredCodePage() throws IOException {
        List<TextBlock> blocks = blocks(".rtf",
                "{\\rtf1\\ansi\\ansicpg1250{\\fonttbl{\\f0 Arial;}}{\\info{\\title Tajny titulek}}\\f0 Z\\'e1kazka \\'d8ez\\'e1\\'e8e\\par dal\\u353?\\u237? \\{v z\\'e1vork\\'e1ch\\}\\par}"
                        .getBytes(StandardCharsets.US_ASCII));

        assertEquals(Lists.of(new TextBlock("Řádek 1", "Zákazka Řezáče"), new TextBlock("Řádek 2", "další {v závorkách}")), blocks);
    }

    @Test
    @DisplayName("Markup arrives without its tags")
    void markupArrivesWithoutItsTags() throws IOException {
        List<TextBlock> blocks = blocks(".html", markup(NEEDLE));

        assertTrue(contains(blocks, NEEDLE));
        assertFalse(contains(blocks, "tajne"));
        assertFalse(contains(blocks, "color:red"));
        assertFalse(contains(blocks, "pozn"));
    }

    @Test
    @DisplayName("XML data is found in attributes too")
    void xmlDataIsFoundInAttributesToo() throws IOException {
        // An export is XML, and XML keeps as much in attributes as it does between tags.
        List<TextBlock> blocks = blocks(".xml", ("<?xml version=\"1.0\"?><faktury xmlns=\"urn:test\"><faktura cislo=\"Zakazka 4471\" "
                + "stav=\"uhrazeno\"><poznamka>bez poznamky</poznamka></faktura></faktury>").getBytes(StandardCharsets.UTF_8));

        assertTrue(contains(blocks, NEEDLE));
        assertTrue(contains(blocks, "uhrazeno"));
        assertTrue(contains(blocks, "bez poznamky"));

        // Data XML is searched as it is written: whoever looks through a web.config for connectionString,
        // or an export for an element, means the names as much as the values.
        assertTrue(contains(blocks, "faktura"));
        assertTrue(contains(blocks, "stav"));
    }

    @Test
    @DisplayName("Data XML is read line by line, numbered as in the file")
    void xmlKeepsItsLineNumbers() throws IOException {
        List<TextBlock> blocks = blocks(".config", ("<configuration>\n\n  <appSettings>\n    <add key=\"x\" value=\""
                + NEEDLE + "\"/>\n  </appSettings>\n</configuration>\n").getBytes(StandardCharsets.UTF_8));

        assertEquals("Řádek 4", blocks.get(2).location());
        assertTrue(blocks.get(2).text().contains(NEEDLE));
        assertTrue(blocks.get(2).text().startsWith("    <add"), "indentation kept");
    }

    @Test
    @DisplayName("XML arrives written the way it reads")
    void xmlArrivesWrittenTheWayItReads() throws IOException {
        List<TextBlock> blocks = blocks(".xml", ("<?xml version=\"1.0\"?><zaznam klient=\"M&#252;ller &amp; syn\">"
                + "<mesto>&#268;esk&#233; Bud&#x11B;jovice &euro;</mesto></zaznam>").getBytes(StandardCharsets.UTF_8));

        assertTrue(contains(blocks, "Müller & syn"));
        assertTrue(contains(blocks, "České Budějovice €"));
    }

    @Test
    @DisplayName("A web page keeps its plumbing out of the results")
    void aWebPageKeepsItsPlumbingOutOfTheResults() throws IOException {
        List<TextBlock> blocks = blocks(".html", ("<html><body><a href=\"https://tajna-adresa.example/faktura\" class=\"odkaz\" "
                + "title=\"Zakazka 4471\">Klikni</a></body></html>").getBytes(StandardCharsets.UTF_8));

        assertTrue(contains(blocks, "Klikni"));
        assertFalse(contains(blocks, "tajna-adresa"));
        assertFalse(contains(blocks, "odkaz"));
    }

    @Test
    @DisplayName("A long value in an attribute is not cut short")
    void aLongValueInAnAttributeIsNotCutShort() throws IOException {
        StringBuilder note = new StringBuilder();
        for (int i = 0; i < 900; i++) {
            note.append('x');
        }
        note.append(' ').append(NEEDLE);

        assertTrue(contains(blocks(".xml", ("<?xml version=\"1.0\"?><zaznam poznamka=\"" + note + "\"/>")
                .getBytes(StandardCharsets.UTF_8)), NEEDLE));
    }

    @Test
    @DisplayName("An unknown or unterminated entity is left as it was written")
    void anUnknownEntityIsLeftAsWritten() throws IOException {
        List<TextBlock> blocks = blocks(".html", "<p>R&amp;D &neznam; &#xZZ; a &amp</p>".getBytes(StandardCharsets.UTF_8));

        assertEquals("R&D &neznam; &#xZZ; a &amp", blocks.get(0).text());
    }

    @Test
    @DisplayName("An e-mail arrives decoded")
    void anEmailArrivesDecoded() throws IOException {
        // A mail client writes an accented letter as =C5=99; left as it is, "převzata" cannot be found.
        List<TextBlock> blocks = blocks(".eml", email(NEEDLE));

        assertTrue(contains(blocks, "převzata"));
    }

    @Test
    @DisplayName("A soft line break in an e-mail joins the line it breaks")
    void aSoftLineBreakJoinsTheLine() throws IOException {
        byte[] mail = ("Content-Transfer-Encoding: quoted-printable\r\n\r\nZ=C3=A1kaz=\r\nka 4471\r\n")
                .getBytes(StandardCharsets.US_ASCII);

        assertTrue(contains(blocks(".eml", mail), "Zákazka 4471"));
    }

    @Test
    @DisplayName("A file with no extension is read when it holds text")
    void aFileWithNoExtensionIsReadWhenItHoldsText() throws IOException {
        // Dockerfile, Makefile, LICENSE: no extension to go by, so the content decides.
        assertTrue(contains(blocks("", plainText(NEEDLE)), NEEDLE));

        // And a file that is not text is left alone, whatever it is called.
        byte[] binary = new byte[512];
        binary[11] = 3;
        assertTrue(blocks("", binary).isEmpty());
        assertTrue(blocks(".neznama", binary).isEmpty());
        assertTrue(contains(blocks(".neznama", plainText(NEEDLE)), NEEDLE));
    }

    @Test
    @DisplayName("A run of control characters gives a binary away even without a NUL")
    void aRunOfControlCharactersGivesABinaryAway() throws IOException {
        byte[] bytes = new byte[400];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) (i % 3 == 0 ? 0x01 : 'a');
        }
        assertTrue(blocks("", bytes).isEmpty());
        assertTrue(blocks("", new byte[0]).isEmpty());
    }

    @Test
    @DisplayName("An archive is not read when archives are switched off")
    void anArchiveIsNotReadWhenSwitchedOff() throws IOException {
        Extractors extractors = Extractors.standard();
        SearchOptions options = new SearchOptions();
        List<TextBlock> blocks = new ArrayList<>();

        extractors.extract(".ZIP", new BytesInput(plainText(NEEDLE)), ReadContext.of(options, extractors), BlockSink.into(blocks));

        assertTrue(blocks.isEmpty());
        assertFalse(extractors.canRead(".zip", options));
        assertTrue(extractors.canRead(".txt", options));
    }

    @Test
    @DisplayName("A reader with a higher priority takes the extension over")
    void aReaderWithAHigherPriorityTakesTheExtensionOver() throws IOException {
        DocumentReader loud = new DocumentReader() {
            @Override
            public String id() {
                return "loud";
            }

            @Override
            public Set<String> extensions() {
                return new LinkedHashSet<>(Arrays.asList(".TXT", ".dwg"));
            }

            @Override
            public int priority() {
                return 1;
            }

            @Override
            public void read(String extension, cz.nyoncode.stopar.core.io.RandomInput input, ReadContext context,
                             BlockSink sink) {
                sink.accept("Hlasite", extension);
            }
        };
        Extractors extractors = new Extractors(Lists.of(loud));

        List<TextBlock> blocks = extractors.extractAll(".txt", new BytesInput(plainText(NEEDLE)),
                ReadContext.of(new SearchOptions(), extractors));

        assertEquals(Lists.of(new TextBlock("Hlasite", ".txt")), blocks);
        assertTrue(extractors.isSupported(".DWG"));
        assertEquals(2, extractors.readers().size());
    }

    @Test
    @DisplayName("A prefixed sink puts the prefix in front of every location")
    void aPrefixedSinkPrefixesEveryLocation() {
        List<TextBlock> blocks = new ArrayList<>();
        BlockSink sink = BlockSink.into(blocks);

        sink.prefixed("[zip] a.txt → ").accept("Řádek 1", "x");
        sink.prefixed("").accept("Řádek 2", "y");

        assertEquals(Lists.of(new TextBlock("[zip] a.txt → Řádek 1", "x"), new TextBlock("Řádek 2", "y")), blocks);
    }

    // ---------------------------------------------------------------- splitting into lines

    /** The line splitter as it was, a character at a time: what the faster one has to agree with. */
    private static List<String> referenceLines(String text) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        boolean afterCarriageReturn = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n' && afterCarriageReturn) {
                afterCarriageReturn = false;
                continue;
            }
            afterCarriageReturn = c == '\r';
            if (c == '\n' || c == '\r') {
                lines.add(line.toString());
                line.setLength(0);
                continue;
            }
            line.append(c);
            if (line.length() >= TextReaders.MAX_LINE_CHARS) {
                lines.add(line.toString());
                line.setLength(0);
            }
        }
        if (line.length() > 0) {
            lines.add(line.toString());
        }
        return lines;
    }

    private static List<String> rawLines(String text) throws IOException {
        List<String> lines = new ArrayList<>();
        TextReaders.rawLines(new BytesInput(text.getBytes(StandardCharsets.UTF_8)), lines::add);
        return lines;
    }

    @Test
    @DisplayName("Lines split by ranges agree with splitting a character at a time, across chunk edges and at the length cap")
    void lineSplittingAgreesWithTheReference() throws IOException {
        java.util.Random random = new java.util.Random(4471);
        String[] pieces = {"\r", "\n", "\r\n", "\n\r", "\r\r", "a", "ž", "zakazka 4471 ", ""};
        for (int round = 0; round < 60; round++) {
            StringBuilder text = new StringBuilder();
            int target = round < 20 ? random.nextInt(200) : 16384 * (1 + random.nextInt(6)) + random.nextInt(50) - 25;
            while (text.length() < target) {
                if (random.nextInt(400) == 0) {
                    // a line at, just under or just over the cap
                    int length = TextReaders.MAX_LINE_CHARS + random.nextInt(3) - 1;
                    for (int i = 0; i < length; i++) {
                        text.append('x');
                    }
                } else {
                    text.append(pieces[random.nextInt(pieces.length)]);
                }
            }
            String sample = text.toString();
            assertEquals(referenceLines(sample), rawLines(sample), "round " + round);
        }
    }

    @Test
    @DisplayName("A CR/LF pair split exactly at the chunk edge is one line end")
    void carriageReturnAtTheChunkEdge() throws IOException {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 16383; i++) {
            text.append('a');
        }
        text.append("\r\nb\r\n\r\nc");
        assertEquals(referenceLines(text.toString()), rawLines(text.toString()));
        assertEquals(4, rawLines(text.toString()).size());
    }

    @Test
    @DisplayName("Decoding straight from the input gives what InputStreamReader gives, whatever the bytes and the read sizes")
    void decodingReaderAgreesWithInputStreamReader() throws IOException {
        java.util.Random random = new java.util.Random(4471);
        java.nio.charset.Charset[] charsets = {StandardCharsets.UTF_8, Charsets.ANSI, StandardCharsets.UTF_16LE, StandardCharsets.UTF_16BE};
        String czech = "Příliš žluťoučký kůň úpěl ďábelské ódy \uD83D\uDE00 ";
        for (int round = 0; round < 400; round++) {
            java.nio.charset.Charset charset = charsets[round % charsets.length];
            byte[] bytes;
            if (round % 3 == 0) {
                bytes = new byte[random.nextInt(20000)];
                random.nextBytes(bytes);
            } else {
                StringBuilder text = new StringBuilder();
                int target = random.nextInt(round % 2 == 0 ? 40 : 30000);
                while (text.length() < target) {
                    text.append(czech, 0, 1 + random.nextInt(czech.length() - 1));
                }
                bytes = text.toString().getBytes(charset);
                if (bytes.length > 3 && random.nextBoolean()) {
                    bytes[random.nextInt(bytes.length)] = (byte) random.nextInt(256);
                }
            }
            String expected = drain(new java.io.InputStreamReader(new java.io.ByteArrayInputStream(bytes), decoder(charset)), 16384);
            int readSize = 1 + random.nextInt(round % 5 == 0 ? 3 : 20000);
            String actual = drain(new DecodingReader(new BytesInput(bytes), 0, bytes.length, decoder(charset)), readSize);
            assertEquals(expected, actual, "round " + round + " " + charset + " " + bytes.length + " bytes, read " + readSize);
        }
    }

    private static java.nio.charset.CharsetDecoder decoder(java.nio.charset.Charset charset) {
        return charset.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPLACE)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPLACE);
    }

    private static String drain(java.io.Reader reader, int readSize) throws IOException {
        StringBuilder sb = new StringBuilder();
        char[] buffer = new char[readSize];
        int n;
        while ((n = reader.read(buffer, 0, buffer.length)) != -1) {
            sb.append(buffer, 0, n);
        }
        return sb.toString();
    }

    @Test
    @DisplayName("UTF-8 is recognised on the bytes exactly as the JDK's strict decoder recognises it")
    void utf8CheckAgreesWithTheStrictDecoder() {
        java.util.Random random = new java.util.Random(4471);
        // Leads and continuations at the edges of every rule: overlong, surrogate, beyond U+10FFFF, cut off.
        int[] interesting = {0x00, 0x7F, 0x80, 0x8F, 0x90, 0x9F, 0xA0, 0xBF, 0xC0, 0xC1, 0xC2, 0xDF, 0xE0, 0xE1,
                0xEC, 0xED, 0xEE, 0xEF, 0xF0, 0xF1, 0xF3, 0xF4, 0xF5, 0xFF, 0x41};
        int checked = 0;
        for (int a : interesting) {
            for (int b : interesting) {
                for (int c : interesting) {
                    for (int d : interesting) {
                        byte[] bytes = {(byte) a, (byte) b, (byte) c, (byte) d};
                        for (int length = 1; length <= 4; length++) {
                            assertUtf8CheckAgrees(bytes, length);
                            checked++;
                        }
                    }
                }
            }
        }
        for (int round = 0; round < 20000; round++) {
            byte[] bytes;
            if (round % 2 == 0) {
                bytes = new byte[random.nextInt(40)];
                random.nextBytes(bytes);
            } else {
                StringBuilder text = new StringBuilder();
                for (int i = random.nextInt(20); i > 0; i--) {
                    text.appendCodePoint(random.nextInt(4) == 0 ? 0x10000 + random.nextInt(0xFFFF) : random.nextInt(0xD7FF));
                }
                bytes = text.toString().getBytes(StandardCharsets.UTF_8);
                if (bytes.length > 0 && random.nextBoolean()) {
                    bytes[random.nextInt(bytes.length)] = (byte) random.nextInt(256);
                }
            }
            assertUtf8CheckAgrees(bytes, bytes.length);
            checked++;
        }
        assertTrue(checked > 400_000);
    }

    private static void assertUtf8CheckAgrees(byte[] bytes, int length) {
        boolean decodes;
        try {
            StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                    .decode(java.nio.ByteBuffer.wrap(bytes, 0, length));
            decodes = true;
        } catch (java.nio.charset.CharacterCodingException e) {
            decodes = false;
        }
        if (decodes != TextDecoding.isUtf8(bytes, length)) {
            assertEquals(decodes, TextDecoding.isUtf8(bytes, length), Arrays.toString(Arrays.copyOf(bytes, length)));
        }
    }
}
