package cz.nyoncode.stopar.formats.ooxml;

import cz.nyoncode.stopar.core.extract.BlockSink;
import cz.nyoncode.stopar.core.extract.ReadContext;
import cz.nyoncode.stopar.core.io.ZipArchive;
import cz.nyoncode.stopar.formats.support.ParagraphWalker;

import java.io.IOException;
import java.util.Collections;
import java.util.Set;

/** A .pptx: every slide in the order of its number, then the speaker notes. */
final class Presentation {

    private static final Set<String> PARAGRAPH = Collections.singleton("p");

    private Presentation() {
    }

    static void read(ZipArchive zip, ReadContext context, BlockSink sink) throws IOException {
        for (ZipArchive.Entry entry : Parts.ordered(zip, "ppt/slides/slide", ".xml")) {
            context.token().throwIfCancelled();
            String label = "Snímek " + Parts.numberIn(entry.name());
            ParagraphWalker.read(zip, entry, PARAGRAPH, n -> label, sink);
        }
        for (ZipArchive.Entry entry : Parts.ordered(zip, "ppt/notesSlides/notesSlide", ".xml")) {
            context.token().throwIfCancelled();
            String label = "Poznámky ke snímku " + Parts.numberIn(entry.name());
            ParagraphWalker.read(zip, entry, PARAGRAPH, n -> label, sink);
        }
    }
}
