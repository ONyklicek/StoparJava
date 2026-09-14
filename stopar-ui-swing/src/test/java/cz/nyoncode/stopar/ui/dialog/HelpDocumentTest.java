package cz.nyoncode.stopar.ui.dialog;

import cz.nyoncode.stopar.core.help.HelpContent;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HelpDocumentTest {

    @Test
    void theChaptersTheMainWindowCanAskFor() {
        List<String> ids = new ArrayList<>();
        for (HelpChapters.Chapter chapter : HelpChapters.ALL) {
            ids.add(chapter.id);
        }
        assertEquals(Arrays.asList("start", "modes", "options", "regex", "locations", "formats", "results", "export",
                "privacy", "errors", "keys", "about"), ids);
        assertEquals("Rychlý start", HelpChapters.ALL.get(0).title);
        assertEquals("Citlivá data", HelpChapters.ALL.get(8).title);
        assertEquals("O aplikaci", HelpChapters.ALL.get(11).title);
    }

    @Test
    void anUnknownOrMissingChapterMeansTheTop() {
        assertEquals(0, HelpChapters.indexOf(null));
        assertEquals(0, HelpChapters.indexOf(""));
        assertEquals(0, HelpChapters.indexOf("updates"));
        assertEquals(3, HelpChapters.indexOf("regex"));
        assertEquals(3, HelpChapters.indexOf("Regex"));
        assertEquals(11, HelpChapters.indexOf("about"));
    }

    @Test
    void everyChapterHasItsSectionAndSomethingInIt() {
        List<HelpDocument.Section> sections = HelpDocument.sections();
        assertEquals(HelpChapters.ALL.size(), sections.size());
        for (int i = 0; i < sections.size(); i++) {
            assertEquals(HelpChapters.ALL.get(i).id, sections.get(i).chapter.id);
            assertFalse(sections.get(i).blocks.isEmpty(), sections.get(i).chapter.id);
        }
    }

    @Test
    void theReferenceTablesAreTheSharedLists() {
        assertTrue(tables("regex").contains(HelpContent.REGEX_SYNTAX));
        assertTrue(tables("regex").contains(HelpContent.REGEX_EXAMPLES));
        assertTrue(tables("modes").contains(HelpContent.WILDCARDS));
        assertTrue(tables("formats").contains(HelpContent.FORMATS));
        assertTrue(tables("keys").contains(HelpContent.SHORTCUTS));
    }

    @Test
    void theJavaEditionIsDescribedAsItIs() {
        String all = allText().toLowerCase(new Locale("cs", "CZ"));
        assertFalse(all.contains("aktualiz"), "no updates in this edition");
        assertFalse(all.contains("nová verze"), "no updates in this edition");
        assertTrue(all.contains("settings-java.json"));
        assertTrue(all.contains("stopar.portable"));
        assertTrue(all.contains("zabalit do zip"));
        assertTrue(all.contains("nalezy.csv"));
        assertTrue(all.contains("java neumí zkopírovaný text z historie schránky"));
        assertTrue(text("formats").contains("jen v hodnotách buněk"));
    }

    @Test
    void theAboutLineSaysWhichCopyThisIs() {
        assertEquals("verze 1.2.3", HelpDocument.aboutVersion("1.2.3", false));
        assertEquals("verze 1.2.3 · přenosná verze", HelpDocument.aboutVersion("1.2.3", true));
    }

    private static List<List<HelpContent.Row>> tables(String id) {
        List<List<HelpContent.Row>> tables = new ArrayList<>();
        for (HelpDocument.Block block : section(id).blocks) {
            if (block.kind == HelpDocument.Kind.TABLE) {
                tables.add(block.rows);
            }
        }
        return tables;
    }

    private static HelpDocument.Section section(String id) {
        return HelpDocument.sections().get(HelpChapters.indexOf(id));
    }

    private static String text(String id) {
        StringBuilder sb = new StringBuilder();
        for (HelpDocument.Block block : section(id).blocks) {
            sb.append(block.text).append('\n');
            for (HelpContent.Row row : block.rows) {
                sb.append(row.term()).append(' ').append(row.meaning()).append(' ').append(row.example()).append('\n');
            }
        }
        return sb.toString();
    }

    private static String allText() {
        StringBuilder sb = new StringBuilder();
        for (HelpChapters.Chapter chapter : HelpChapters.ALL) {
            sb.append(chapter.title).append('\n').append(text(chapter.id));
        }
        return sb.toString();
    }
}
