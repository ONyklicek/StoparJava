package cz.nyoncode.stopar.formats.support;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.extract.BlockSink;
import cz.nyoncode.stopar.core.io.ZipArchive;
import cz.nyoncode.stopar.core.util.Texts;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.function.IntFunction;

/**
 * Collects every text node inside each paragraph element. Works unchanged for {@code w:p},
 * {@code a:p} and {@code text:p}, because in all three the readable text lives in descendant text
 * nodes and nowhere else.
 */
public final class ParagraphWalker {

    /** Elements that stand for a gap between words rather than for nothing. */
    private static final Set<String> SPACES = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList("tab", "br", "cr", "line-break", "tab-stop")));

    private ParagraphWalker() {
    }

    /** The paragraphs of one part of a package; nothing when the package does not have it. */
    public static void read(ZipArchive zip, ZipArchive.@Nullable Entry entry, Set<String> names,
                            IntFunction<String> label, BlockSink sink) throws IOException {
        if (entry == null) {
            return;
        }
        try (InputStream part = zip.open(entry)) {
            read(part, names, label, sink);
        }
    }

    /**
     * Reads one part. Every paragraph counts towards the number, empty ones included, so "Odstavec 7"
     * is the seventh paragraph of the part whatever the six before it held. A part that stops being
     * well-formed ends quietly after what was read so far.
     *
     * @param names local names of the paragraph elements
     * @param label the location of the n-th paragraph, counted from 1
     * @throws IOException when the bytes underneath fail
     */
    public static void read(InputStream part, Set<String> names, IntFunction<String> label, BlockSink sink)
            throws IOException {
        XmlCursor cursor;
        try {
            cursor = XmlCursor.open(part);
        } catch (MalformedXmlException e) {
            return;
        }
        try {
            StringBuilder sb = new StringBuilder();
            int index = 0;
            boolean inParagraph = false;
            int paragraphDepth = -1;

            while (true) {
                int node = cursor.next();
                if (node == XmlCursor.DONE) {
                    break;
                }
                if (node == XmlCursor.START) {
                    if (!inParagraph && names.contains(cursor.localName())) {
                        inParagraph = true;
                        paragraphDepth = cursor.depth();
                        sb.setLength(0);
                    } else if (inParagraph && SPACES.contains(cursor.localName())) {
                        sb.append(' ');
                    }
                } else if (node == XmlCursor.TEXT) {
                    if (inParagraph) {
                        sb.append(cursor.text());
                    }
                } else if (inParagraph && cursor.depth() == paragraphDepth && names.contains(cursor.localName())) {
                    inParagraph = false;
                    index++;
                    if (Texts.hasText(sb)) {
                        sink.accept(label.apply(index), sb.toString());
                    }
                }
            }
        } catch (MalformedXmlException e) {
            // like the original's yield break: what was read stays, the rest of the part is lost
        } finally {
            cursor.close();
        }
    }
}
