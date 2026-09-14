package cz.nyoncode.stopar.formats.odf;

import cz.nyoncode.stopar.core.annotation.ThreadSafe;
import cz.nyoncode.stopar.core.extract.BlockSink;
import cz.nyoncode.stopar.core.extract.DocumentReader;
import cz.nyoncode.stopar.core.extract.ExtractionFailedException;
import cz.nyoncode.stopar.core.extract.ReadContext;
import cz.nyoncode.stopar.core.io.BytesInput;
import cz.nyoncode.stopar.core.io.RandomInput;
import cz.nyoncode.stopar.core.io.ZipArchive;
import cz.nyoncode.stopar.formats.support.Containers;
import cz.nyoncode.stopar.formats.support.Guard;
import cz.nyoncode.stopar.formats.support.ParagraphWalker;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * OpenDocument text, spreadsheet and presentation. All three keep their text in {@code text:p} and
 * {@code text:h}, so they are read alike: the content first, then what the styles part holds
 * (headers and footers).
 */
@ThreadSafe
public final class OpenDocumentReader implements DocumentReader {

    private static final Set<String> EXTENSIONS = Collections.unmodifiableSet(
            new LinkedHashSet<>(Arrays.asList(".odt", ".ods", ".odp")));

    private static final Set<String> PARAGRAPHS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList("p", "h")));

    private static final int MANIFEST_LIMIT = 1024 * 1024;

    @Override
    public String id() {
        return "odf";
    }

    @Override
    public Set<String> extensions() {
        return EXTENSIONS;
    }

    @Override
    public void read(String extension, RandomInput input, ReadContext context, BlockSink sink) throws IOException {
        Guard.run(Containers.DAMAGED, sink, guarded -> {
            ZipArchive zip = Containers.open(input);
            if (isEncrypted(zip)) {
                // The parts are there but ciphered: reading them gives nothing or noise.
                throw ExtractionFailedException.locked(Containers.LOCKED);
            }
            for (String part : new String[] {"content.xml", "styles.xml"}) {
                context.token().throwIfCancelled();
                ParagraphWalker.read(zip, zip.entry(part), PARAGRAPHS, n -> "Odstavec " + n, guarded);
            }
        });
    }

    /** A password-protected document says so in its manifest, next to every ciphered part. */
    private static boolean isEncrypted(ZipArchive zip) throws IOException {
        ZipArchive.Entry manifest = zip.entry("META-INF/manifest.xml");
        if (manifest == null || manifest.size() > MANIFEST_LIMIT) {
            return false;
        }
        byte[] bytes;
        try (InputStream in = zip.open(manifest)) {
            bytes = BytesInput.copyOf(in, MANIFEST_LIMIT).readAll(MANIFEST_LIMIT);
        }
        return new String(bytes, StandardCharsets.UTF_8).contains("encryption-data");
    }
}
