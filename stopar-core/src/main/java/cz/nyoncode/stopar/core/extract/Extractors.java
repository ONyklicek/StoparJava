package cz.nyoncode.stopar.core.extract;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.annotation.ThreadSafe;
import cz.nyoncode.stopar.core.io.RandomInput;
import cz.nyoncode.stopar.core.model.TextBlock;
import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.core.util.Lists;
import cz.nyoncode.stopar.core.util.Texts;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.TreeSet;

/**
 * The registry of readers: which one reads which extension, and what happens to a file nobody
 * listed. Almost everything is worth opening — an extension nobody thought of is decided by what
 * turns out to be inside it, not by a list.
 */
@ThreadSafe
public final class Extractors {

    private static volatile @Nullable Extractors standard;

    private final Map<String, DocumentReader> byExtension;
    private final List<DocumentReader> readers;

    /** The built-in plain-text readers plus the given ones. */
    public Extractors(Collection<? extends DocumentReader> additional) {
        List<DocumentReader> all = new ArrayList<>();
        all.add(new TextReaders());
        all.addAll(additional);
        this.readers = Lists.copyOf(all);
        Map<String, DocumentReader> map = new HashMap<>();
        for (DocumentReader reader : all) {
            for (String extension : reader.extensions()) {
                String key = Texts.lower(extension);
                DocumentReader present = map.get(key);
                if (present == null || reader.priority() > present.priority()) {
                    map.put(key, reader);
                }
            }
        }
        this.byExtension = map;
    }

    /** Every reader on the class path, found once. */
    public static Extractors standard() {
        Extractors result = standard;
        if (result == null) {
            synchronized (Extractors.class) {
                result = standard;
                if (result == null) {
                    List<DocumentReader> found = new ArrayList<>();
                    for (DocumentReader reader : ServiceLoader.load(DocumentReader.class, Extractors.class.getClassLoader())) {
                        found.add(reader);
                    }
                    result = new Extractors(found);
                    standard = result;
                }
            }
        }
        return result;
    }

    public List<DocumentReader> readers() {
        return readers;
    }

    /** Everything the content search can look inside, dots included, lower-case, sorted. */
    public Set<String> supportedExtensions() {
        return Collections.unmodifiableSet(new TreeSet<>(byExtension.keySet()));
    }

    public boolean isSupported(String extension) {
        return byExtension.containsKey(Texts.lower(extension));
    }

    /**
     * Of the extensions the user asked for, the ones whose contents cannot be read. Typing "dwg" into
     * the filter and getting an empty table with no explanation is the failure this prevents.
     */
    public List<String> unreadable(@Nullable Collection<String> requested) {
        if (requested == null) {
            return Lists.of();
        }
        Set<String> result = new LinkedHashSet<>();
        for (String extension : requested) {
            if (!isSupported(extension)) {
                result.add(Texts.lower(extension));
            }
        }
        return new ArrayList<>(result);
    }

    /**
     * Whether this file is worth opening at all in this run. An archive is the exception, because not
     * looking inside archives is a deliberate setting rather than an unknown.
     */
    public boolean canRead(String extension, SearchOptions options) {
        return !".zip".equals(Texts.lower(extension)) || options.isSearchZip();
    }

    /**
     * Whether a file of this extension is going to be read through: a reader of its own claims it. A file
     * nobody claims, or with no extension at all, is first looked at to see whether it is text, and most
     * of those — photos, videos, programs — are not.
     */
    public boolean readsThrough(String extension) {
        String key = Texts.lower(extension);
        return !key.isEmpty() && byExtension.containsKey(key);
    }

    /** Whether a failed structured read of this extension is retried with the crude scan. */
    public boolean hasBinaryFallback(String extension) {
        String key = Texts.lower(extension);
        DocumentReader reader = byExtension.get(key);
        return reader != null && reader.hasBinaryFallback(key);
    }

    /**
     * Dispatches on extension. A file whose extension no reader claims is read as text when its
     * opening kilobytes read as text, and ignored otherwise.
     */
    public void extract(String extension, RandomInput input, ReadContext context, BlockSink sink) throws IOException {
        String key = Texts.lower(extension);
        if (".zip".equals(key) && !context.searchZip()) {
            return;
        }
        DocumentReader reader = byExtension.get(key);
        if (reader == null) {
            TextReaders.textIfNotBinary(input, sink);
            return;
        }
        reader.read(key, input, context, sink);
    }

    /** Every block of a document in a list. For tests and for the preview's small re-reads. */
    public List<TextBlock> extractAll(String extension, RandomInput input, ReadContext context) throws IOException {
        List<TextBlock> blocks = new ArrayList<>();
        extract(extension, input, context, BlockSink.into(blocks));
        return blocks;
    }

    /** The crude scan every binary format falls back to. */
    /** {@code &amp;}, {@code &#x10D;} and the named entities of HTML, as the readers decode them. */
    public static String decodeEntities(String text) {
        return HtmlEntities.decode(text);
    }

    public static void binaryScan(RandomInput input, BlockSink sink) throws IOException {
        BinaryScan.scan(input, sink);
    }
}
