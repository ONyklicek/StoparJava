package cz.nyoncode.stopar.formats.ooxml;

import cz.nyoncode.stopar.core.extract.BlockSink;
import cz.nyoncode.stopar.core.extract.ReadContext;
import cz.nyoncode.stopar.core.io.ZipArchive;
import cz.nyoncode.stopar.formats.support.ParagraphWalker;

import java.io.IOException;
import java.util.Collections;
import java.util.Set;

/** A .docx: the body first, then headers, footers, footnotes, endnotes and comments, each numbered on its own. */
final class WordDocument {

    private static final Set<String> PARAGRAPH = Collections.singleton("p");

    private WordDocument() {
    }

    static void read(ZipArchive zip, ReadContext context, BlockSink sink) throws IOException {
        ParagraphWalker.read(zip, zip.entry("word/document.xml"), PARAGRAPH, n -> "Odstavec " + n, sink);

        for (ZipArchive.Entry entry : Parts.ordered(zip, "word/header", ".xml")) {
            context.token().throwIfCancelled();
            String label = "Záhlaví " + Parts.numberIn(entry.name());
            ParagraphWalker.read(zip, zip.entry(entry.fullName()), PARAGRAPH, n -> label, sink);
        }
        for (ZipArchive.Entry entry : Parts.ordered(zip, "word/footer", ".xml")) {
            context.token().throwIfCancelled();
            String label = "Zápatí " + Parts.numberIn(entry.name());
            ParagraphWalker.read(zip, zip.entry(entry.fullName()), PARAGRAPH, n -> label, sink);
        }

        context.token().throwIfCancelled();
        ParagraphWalker.read(zip, zip.entry("word/footnotes.xml"), PARAGRAPH, n -> "Poznámka pod čarou " + n, sink);
        ParagraphWalker.read(zip, zip.entry("word/endnotes.xml"), PARAGRAPH, n -> "Vysvětlivka " + n, sink);
        ParagraphWalker.read(zip, zip.entry("word/comments.xml"), PARAGRAPH, n -> "Komentář " + n, sink);
    }
}
