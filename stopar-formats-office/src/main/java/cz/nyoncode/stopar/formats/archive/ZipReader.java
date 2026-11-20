package cz.nyoncode.stopar.formats.archive;

import cz.nyoncode.stopar.core.annotation.ThreadSafe;
import cz.nyoncode.stopar.core.extract.BlockSink;
import cz.nyoncode.stopar.core.extract.DocumentReader;
import cz.nyoncode.stopar.core.extract.ReadContext;
import cz.nyoncode.stopar.core.io.BytesInput;
import cz.nyoncode.stopar.core.io.RandomInput;
import cz.nyoncode.stopar.core.io.ZipArchive;
import cz.nyoncode.stopar.core.model.Locations;
import cz.nyoncode.stopar.core.model.SearchMode;
import cz.nyoncode.stopar.core.model.SkipReason;
import cz.nyoncode.stopar.core.model.TextBlock;
import cz.nyoncode.stopar.core.util.CancelledException;
import cz.nyoncode.stopar.core.util.FileNames;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * A ZIP archive, one level deep: entries are copied into memory and run through the very same readers,
 * with their location prefixed so the origin stays visible in the grid. What is deliberately left unread
 * — a locked entry, one over the size limit, an archive inside the archive — is said out loud.
 */
@ThreadSafe
public final class ZipReader implements DocumentReader {

    private static final Set<String> EXTENSIONS = Collections.singleton(".zip");

    @Override
    public String id() {
        return "zip";
    }

    @Override
    public Set<String> extensions() {
        return EXTENSIONS;
    }

    @Override
    public void read(String extension, RandomInput input, ReadContext context, BlockSink sink) throws IOException {
        ZipArchive zip;
        try {
            zip = ZipArchive.open(input);
        } catch (FileSystemException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            // not an archive after all: nothing inside to read
            return;
        }

        long limit = Math.min(context.maxFileSizeBytes(), Integer.MAX_VALUE - 8L);

        for (ZipArchive.Entry entry : zip.entries()) {
            context.token().throwIfCancelled();
            String name = entry.name();
            String path = entry.fullName();

            // A folder inside the archive, not a file.
            if (name.isEmpty() || entry.isDirectory()) {
                continue;
            }

            // The name of an entry is a name like any other, and it can be read even where the content
            // cannot: a locked entry, one over the size limit, an archive inside the archive.
            if (context.mode() != SearchMode.CONTENT) {
                sink.accept(Locations.inArchive(path) + Locations.FILE_NAME, name);
            }

            if (entry.isEncrypted()) {
                // Reading it hands back the encrypted bytes: nonsense that would answer searches it should not.
                context.notice().skipped("Soubor „" + path + "“ v archivu je chráněný heslem, přečíst ho nejde.",
                        SkipReason.UNREADABLE);
                continue;
            }

            if (entry.size() > context.maxFileSizeBytes()) {
                context.notice().skipped("Soubor „" + path + "“ v archivu je větší než " + context.maxFileSizeMb()
                        + " MB, dovnitř se nedívalo.", SkipReason.TOO_BIG);
                continue;
            }

            if (entry.size() == 0) {
                continue;
            }

            String entryExtension = FileNames.lowerExtension(name);

            // One level deep. Not looking is a decision, and a decision the user never hears about is
            // indistinguishable from a program that looked and found nothing.
            if (".zip".equals(entryExtension)) {
                context.notice().skipped("Archiv „" + path + "“ je uvnitř jiného archivu; hlouběji se nehledá.",
                        SkipReason.UNREADABLE);
                continue;
            }

            byte[] bytes;
            try {
                bytes = zip.read(entry, limit);
            } catch (IOException | RuntimeException e) {
                continue;
            }

            // Collected first: an entry that fails half way contributes nothing rather than half of itself.
            List<TextBlock> blocks = new ArrayList<>();
            try {
                context.extractors().extract(entryExtension, new BytesInput(bytes), context,
                        BlockSink.into(blocks).prefixed(Locations.inArchive(path)));
            } catch (CancelledException e) {
                throw e;
            } catch (IOException | RuntimeException e) {
                continue;
            }
            for (TextBlock block : blocks) {
                sink.accept(block.location(), block.text());
            }
        }
    }
}
