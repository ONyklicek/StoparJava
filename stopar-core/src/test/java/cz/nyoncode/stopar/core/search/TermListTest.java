package cz.nyoncode.stopar.core.search;

import cz.nyoncode.stopar.core.model.Locations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** A list of terms from a file: lines from a text, the first column from a CSV. */
class TermListTest {

    @TempDir
    Path temp;

    @Test
    @DisplayName("A text file gives its lines, without blanks and repeats, in order")
    void textGivesLines() {
        assertEquals(Arrays.asList("faktura-2026", "Smlouva Novák", "*.pdf"),
                TermList.parse("faktura-2026\r\n\r\n  Smlouva Novák  \nFAKTURA-2026\n*.pdf\n", false));
    }

    @Test
    @DisplayName("A CSV gives its first column, quotes off, header left out")
    void csvGivesFirstColumn() {
        assertEquals(Arrays.asList("zakazka-1", "Novák; s.r.o.", "say \"hi\""),
                TermList.parse("Název;Počet\nzakazka-1;3\n\"Novák; s.r.o.\";1\n\"say \"\"hi\"\"\";2\n", true));
        assertEquals(Arrays.asList("a", "b"), TermList.parse("a,1\nb,2\n", true));
        assertEquals(Collections.singletonList("a b"), TermList.parse("a b\t1\n", true));
    }

    @Test
    @DisplayName("Czech text saved by old Notepad reads right, as does UTF-8 with a mark")
    void encodings() throws IOException {
        Path ansi = temp.resolve("seznam.txt");
        Files.write(ansi, "Řezáč\nžluťoučký".getBytes(Charset.forName("windows-1250")));
        assertEquals(Arrays.asList("Řezáč", "žluťoučký"), TermList.read(ansi));

        Path utf8 = temp.resolve("seznam.csv");
        Files.write(utf8, "﻿název;x\nŘezáč;1".getBytes(StandardCharsets.UTF_8));
        assertEquals(Collections.singletonList("Řezáč"), TermList.read(utf8));
    }

    @Test
    @DisplayName("The path inside an archive comes back out of a location")
    void archiveEntryFromLocation() {
        assertEquals("a/b.docx", Locations.archiveEntry(Locations.inArchive("a/b.docx") + "Odstavec 5"));
        assertNull(Locations.archiveEntry("Odstavec 5"));
        assertNull(Locations.archiveEntry(Locations.FILE_NAME));
    }
}
