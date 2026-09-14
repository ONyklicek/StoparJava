package cz.nyoncode.stopar.formats.doc;

import cz.nyoncode.stopar.core.extract.BlockSink;
import cz.nyoncode.stopar.core.extract.Extractors;
import cz.nyoncode.stopar.core.extract.ExtractionFailedException;
import cz.nyoncode.stopar.core.extract.ReadContext;
import cz.nyoncode.stopar.core.io.BytesInput;
import cz.nyoncode.stopar.core.model.TextBlock;
import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.testkit.office.CompoundFileWriter;
import cz.nyoncode.stopar.testkit.office.WordBinary;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WordBinaryTest {

    private static List<String> read(byte[] bytes) throws IOException {
        List<TextBlock> blocks = new ArrayList<>();
        new WordBinaryReader().read(".doc", new BytesInput(bytes),
                ReadContext.of(new SearchOptions(), Extractors.standard()), BlockSink.into(blocks));
        List<String> lines = new ArrayList<>();
        for (TextBlock block : blocks) {
            lines.add(block.location() + " = " + block.text());
        }
        return lines;
    }

    private static List<String> paragraphs(String text) {
        List<TextBlock> blocks = new ArrayList<>();
        WordBinaryReader.paragraphs(text, BlockSink.into(blocks));
        List<String> lines = new ArrayList<>();
        for (TextBlock block : blocks) {
            lines.add(block.location() + " = " + block.text());
        }
        return lines;
    }

    @Test
    void pieces_of_both_widths_are_joined() throws IOException {
        assertEquals(Arrays.asList("Odstavec 1 = Zakazka 4471", "Odstavec 2 = Zákazka pro Řezáče"),
                read(WordBinary.of("Zakazka 4471", "Zákazka pro Řezáče")));
    }

    @Test
    void the_piece_table_may_live_in_0table() throws IOException {
        byte[] doc = new WordBinary().zeroTable().bytePiece("první\r").widePiece("druhý\u0007třetí").build();
        assertEquals(Arrays.asList("Odstavec 1 = první", "Odstavec 2 = druhý", "Odstavec 3 = třetí"), read(doc));
    }

    @Test
    void field_codes_and_in_band_markers_are_dropped() {
        assertEquals(Arrays.asList("Odstavec 2 = Strana 7 z celku", "Odstavec 4 = a b c"),
                paragraphs("\rStrana \u0013 PAGE \u00147\u0015 z celku\f\ra\u000Bb\tc\u0001\u0002\u0008\u0000\u001F"));
    }

    @Test
    void text_after_the_last_mark_is_the_next_paragraph() {
        assertEquals(Arrays.asList("Odstavec 1 = jedna", "Odstavec 3 = bez konce"), paragraphs("jedna\r   \rbez konce"));
    }

    @Test
    void a_locked_document_says_so() {
        ExtractionFailedException failure = assertThrows(ExtractionFailedException.class,
                () -> read(new WordBinary().encrypted().bytePiece("tajné\r").build()));
        assertEquals("Dokument Wordu je chráněný heslem.", failure.getMessage());
    }

    @Test
    void word_95_is_not_read() {
        ExtractionFailedException failure = assertThrows(ExtractionFailedException.class,
                () -> read(new WordBinary().version(104).bytePiece("staré\r").build()));
        assertEquals("Dokument Wordu je poškozený nebo v neobvyklém formátu.", failure.getMessage());
        assertNotNull(failure.getCause());
        assertEquals("Formát Word 6/95 není podporován.", failure.getCause().getMessage());
    }

    @Test
    void a_document_without_its_table_stream_is_damaged() {
        byte[] withoutTable = new CompoundFileWriter().stream("WordDocument", new byte[4096]).build();
        ExtractionFailedException failure = assertThrows(ExtractionFailedException.class, () -> read(withoutTable));
        assertEquals("Dokument Wordu je poškozený nebo v neobvyklém formátu.", failure.getMessage());
    }
}
