package cz.nyoncode.stopar.reader.pdf;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;
import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.io.RandomInput;
import cz.nyoncode.stopar.core.util.CancelledException;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One open PDF: its cross-reference information, the objects resolved from it so far, and its
 * decryption. Objects are read lazily and cached.
 *
 * <p>The structure is read the way the specification describes it first — the last
 * cross-reference section and its chain of older ones — and when that fails, the way damaged files
 * need: by scanning the whole file for {@code N G obj}. An object that is not where its entry says
 * is looked up in that scan too.
 *
 * <p>One instance belongs to one read on one thread.
 */
@NotThreadSafe
final class PdfFile implements Resolver {

    /** The raw data of one stream is never read beyond this; a longer one is taken as truncated. */
    static final int MAX_RAW_STREAM = 256 * 1024 * 1024;

    /** How many objects may be in the middle of being resolved at once: references inside references. */
    private static final int MAX_RESOLVE_DEPTH = 48;

    private static final int MAX_SECTIONS = 1024;

    private static final byte[] PDF_HEADER = "%PDF-".getBytes(StandardCharsets.ISO_8859_1);
    private static final byte[] STARTXREF = "startxref".getBytes(StandardCharsets.ISO_8859_1);
    private static final byte[] XREF = "xref".getBytes(StandardCharsets.ISO_8859_1);
    private static final byte[] END = "end".getBytes(StandardCharsets.ISO_8859_1);

    /** Cached for an object that could not be read, so it is not read again. */
    private static final Object MISSING = new Object();

    private final Source source;
    private long headerOffset;
    private Xref xref = new Xref();
    private PdfDict trailer = new PdfDict();
    private @Nullable StandardSecurity security;
    private boolean structureLoaded;
    private boolean recoveredStructure;
    private @Nullable Recovery recovery;
    private boolean compressedRecovered;

    private final Map<Integer, Object> cache = new Lru<>(64 * 1024);
    private final Map<Integer, ObjectStream> objectStreams = new Lru<>(16);
    private final Set<Integer> resolving = new HashSet<>();

    private PdfFile(Source source) {
        this.source = source;
    }

    /**
     * Opens the document: finds the structure, sets up decryption and checks that there is a catalog
     * with a page tree.
     *
     * @throws PdfPasswordException when the document needs a password
     * @throws PdfSyntaxException   when it is not a PDF that can be read
     */
    static PdfFile open(RandomInput input) throws IOException {
        PdfFile file = new PdfFile(new Source(input));
        file.load();
        return file;
    }

    boolean isRecovered() {
        return recoveredStructure;
    }

    // ---------------------------------------------------------------- structure

    private void load() {
        long header = source.indexOf(PDF_HEADER, 0, Math.min(source.length(), 1024 * 1024));
        if (header < 0) {
            throw new PdfSyntaxException("No PDF header");
        }
        headerOffset = header;

        boolean loaded;
        try {
            loaded = loadCrossReferences();
        } catch (UncheckedIOException | PdfPasswordException e) {
            throw e;
        } catch (RuntimeException e) {
            // whatever is wrong with the cross-reference data, the scan below still has a chance
            loaded = false;
        }
        structureLoaded = true;
        if (loaded) {
            setUpSecurity();
            if (catalogPages() != null) {
                return;
            }
        }
        recover();
        setUpSecurity();
        if (catalogPages() == null) {
            throw new PdfSyntaxException("No page tree");
        }
    }

    /** The raw /Pages entry of the catalog, a reference as a rule, or {@code null}. */
    @Nullable Object catalogRoot() {
        PdfDict catalog = trailer.dict("Root", this);
        return catalog == null ? null : catalog.get("Pages");
    }

    /** The root of the page tree, or {@code null} when the catalog or the tree is missing. */
    @Nullable PdfDict catalogPages() {
        PdfDict catalog = trailer.dict("Root", this);
        return catalog == null ? null : catalog.dict("Pages", this);
    }

    private boolean loadCrossReferences() {
        long tailStart = Math.max(headerOffset, source.length() - 64 * 1024);
        long at = source.lastIndexOf(STARTXREF, tailStart, source.length());
        if (at < 0) {
            return false;
        }
        source.seek(at + STARTXREF.length);
        Object offsetToken = new Lexer(source).next();
        if (!(offsetToken instanceof Long)) {
            return false;
        }
        long offset = (Long) offsetToken;
        Set<Long> seen = new HashSet<>();
        PdfDict merged = new PdfDict();
        Xref all = new Xref(source.length());
        int sections = 0;
        boolean first = true;
        while (offset >= 0 && seen.add(offset) && sections++ < MAX_SECTIONS) {
            Section section;
            try {
                section = readSection(offset);
            } catch (UncheckedIOException e) {
                throw e;
            } catch (RuntimeException e) {
                if (first) {
                    throw e;
                }
                // an older section that cannot be read: keep what the newer ones said
                break;
            }
            first = false;
            all.addOlder(section.xref);
            for (Map.Entry<String, Object> entry : section.trailer.entries()) {
                if (!merged.has(entry.getKey())) {
                    merged.put(entry.getKey(), entry.getValue());
                }
            }
            Object prev = section.trailer.get("Prev");
            offset = prev instanceof Number ? ((Number) prev).longValue() : -1;
        }
        xref = all;
        trailer = merged;
        return trailer.get("Root") instanceof PdfRef || trailer.get("Root") instanceof PdfDict;
    }

    /** One cross-reference section with its trailer. */
    private static final class Section {
        final Xref xref;
        final PdfDict trailer;

        Section(Xref xref, PdfDict trailer) {
            this.xref = xref;
            this.trailer = trailer;
        }
    }

    private Section readSection(long offset) {
        PdfSyntaxException failure = null;
        for (long candidate : new long[]{offset, offset + headerOffset}) {
            if (candidate >= source.length() || (candidate != offset && headerOffset == 0)) {
                continue;
            }
            try {
                return readSectionAt(candidate);
            } catch (PdfSyntaxException e) {
                failure = e;
            }
        }
        // startxref pointing a few bytes off is a common producer bug
        long near = source.indexOf(XREF, Math.max(0, offset - 64), offset + 64 + XREF.length);
        if (near >= 0 && near != offset && (near == 0 || !Lexer.isRegular(source.at(near - 1)))) {
            return readSectionAt(near);
        }
        throw failure != null ? failure : new PdfSyntaxException("No cross-reference section at " + offset);
    }

    private Section readSectionAt(long offset) {
        source.seek(offset);
        Lexer lexer = new Lexer(source);
        Object token = lexer.next();
        if (token instanceof Keyword && ((Keyword) token).is("xref")) {
            return readTable(lexer);
        }
        if (token instanceof Long) {
            Object object = readIndirect(offset, -1, false);
            if (object instanceof PdfStream) {
                PdfStream stream = (PdfStream) object;
                Xref section = new Xref(source.length());
                readXrefStream(stream, section, false);
                return new Section(section, stream.dict);
            }
        }
        throw new PdfSyntaxException("No cross-reference section at " + offset);
    }

    private Section readTable(Lexer lexer) {
        Xref section = new Xref(source.length());
        while (true) {
            Object token = lexer.next();
            if (token instanceof Keyword && ((Keyword) token).is("trailer")) {
                break;
            }
            if (!(token instanceof Long)) {
                throw new PdfSyntaxException("Damaged cross-reference table");
            }
            long start = (Long) token;
            Object countToken = lexer.next();
            if (!(countToken instanceof Long)) {
                throw new PdfSyntaxException("Damaged cross-reference table");
            }
            long count = (Long) countToken;
            if (start < 0 || count < 0 || start + count > Xref.MAX_NUMBER + 1L) {
                throw new PdfSyntaxException("Damaged cross-reference table");
            }
            for (long i = 0; i < count; i++) {
                Object offset = lexer.next();
                Object generation = lexer.next();
                Object flag = lexer.next();
                if (!(offset instanceof Long) || !(generation instanceof Long) || !(flag instanceof Keyword)) {
                    throw new PdfSyntaxException("Damaged cross-reference entry");
                }
                String kind = ((Keyword) flag).text;
                if (i == 0 && start == 1 && kind.equals("f") && (Long) offset == 0 && (Long) generation == 65535) {
                    // a table that numbers its first subsection from 1 but starts with object 0
                    start = 0;
                }
                int number = (int) (start + i);
                if (kind.equals("n")) {
                    long value = (Long) offset;
                    if (value > 0) {
                        section.putIfAbsent(number, Xref.OFFSET, value, ((Long) generation).intValue());
                    }
                } else if (kind.equals("f")) {
                    section.putIfAbsent(number, Xref.FREE, 0, 0);
                } else {
                    throw new PdfSyntaxException("Damaged cross-reference entry");
                }
            }
        }
        Object trailerObject = new ObjectParser(lexer, true).next();
        if (!(trailerObject instanceof PdfDict)) {
            throw new PdfSyntaxException("No trailer");
        }
        PdfDict trailerDict = (PdfDict) trailerObject;
        Object hybrid = trailerDict.get("XRefStm");
        if (hybrid instanceof Number) {
            // a hybrid file: the objects in object streams are listed only in this stream
            try {
                Object object = readIndirect(((Number) hybrid).longValue(), -1, false);
                if (object instanceof PdfStream) {
                    readXrefStream((PdfStream) object, section, true);
                }
            } catch (PdfSyntaxException e) {
                // the table alone still describes the uncompressed objects
            }
        }
        return new Section(section, trailerDict);
    }

    /**
     * @param overrideFree whether entries of the stream replace free or missing entries already in
     *                     the section, as the stream of a hybrid file does
     */
    private void readXrefStream(PdfStream stream, Xref section, boolean overrideFree) {
        PdfArray widths = stream.dict.array("W", this);
        if (widths == null || widths.size() < 3) {
            throw new PdfSyntaxException("Cross-reference stream without /W");
        }
        int[] w = new int[3];
        for (int i = 0; i < 3; i++) {
            w[i] = (int) widths.number(i, this, 0);
            if (w[i] < 0 || w[i] > 8) {
                throw new PdfSyntaxException("Bad /W in cross-reference stream");
            }
        }
        byte[] data = rawDecoded(stream, false);
        if (data == null) {
            throw new PdfSyntaxException("Undecodable cross-reference stream");
        }
        PdfArray index = stream.dict.array("Index", this);
        List<long[]> ranges = new ArrayList<>();
        if (index == null || index.size() < 2) {
            ranges.add(new long[]{0, stream.dict.integer("Size", this, 0)});
        } else {
            for (int i = 0; i + 1 < index.size(); i += 2) {
                ranges.add(new long[]{(long) index.number(i, this, 0), (long) index.number(i + 1, this, 0)});
            }
        }
        int entryLength = w[0] + w[1] + w[2];
        if (entryLength == 0) {
            return;
        }
        int pos = 0;
        for (long[] range : ranges) {
            for (long i = 0; i < range[1] && pos + entryLength <= data.length; i++) {
                long type = w[0] == 0 ? 1 : field(data, pos, w[0]);
                long second = field(data, pos + w[0], w[1]);
                long third = field(data, pos + w[0] + w[1], w[2]);
                pos += entryLength;
                long number = range[0] + i;
                if (number < 0 || number > Xref.MAX_NUMBER) {
                    continue;
                }
                int n = (int) number;
                byte present = section.type(n);
                boolean write = present == Xref.NONE || (overrideFree && present == Xref.FREE);
                if (!write) {
                    continue;
                }
                if (type == 0) {
                    section.put(n, Xref.FREE, 0, 0);
                } else if (type == 1) {
                    if (second > 0) {
                        section.put(n, Xref.OFFSET, second, (int) third);
                    }
                } else if (type == 2) {
                    section.put(n, Xref.COMPRESSED, second, (int) third);
                }
                // other types are reserved and mean null
            }
        }
    }

    private static long field(byte[] data, int pos, int width) {
        long value = 0;
        for (int i = 0; i < width; i++) {
            value = value << 8 | data[pos + i] & 0xFF;
        }
        return value;
    }

    private void setUpSecurity() {
        security = null;
        Object encryptRaw = trailer.get("Encrypt");
        if (encryptRaw == null) {
            return;
        }
        Object encryptObject = resolve(encryptRaw);
        PdfDict encrypt = PdfObjects.dict(encryptObject);
        if (encrypt == null) {
            return;
        }
        byte[] firstId = new byte[0];
        PdfArray ids = trailer.array("ID", this);
        if (ids != null && ids.size() > 0 && ids.resolved(0, this) instanceof PdfString) {
            firstId = ((PdfString) ids.get(0)).bytes;
        }
        int encryptNumber = encryptRaw instanceof PdfRef ? ((PdfRef) encryptRaw).number : -1;
        security = StandardSecurity.open(encrypt, firstId, encryptNumber, this);
        // objects resolved before the key was known carry encrypted strings
        cache.clear();
        objectStreams.clear();
    }

    // ---------------------------------------------------------------- recovery

    private void recover() {
        Recovery found = recovery();
        recoveredStructure = true;
        Xref rebuilt = new Xref(source.length());
        for (Map.Entry<Integer, Long> entry : found.objects.entrySet()) {
            rebuilt.put(entry.getKey(), Xref.OFFSET, entry.getValue(), 0);
        }
        // entries the broken cross-reference data still had fill in objects in object streams
        rebuilt.addOlder(xref);
        xref = rebuilt;
        cache.clear();
        objectStreams.clear();
        security = null;

        PdfDict merged = new PdfDict();
        for (int i = found.trailers.size() - 1; i >= 0; i--) {
            source.seek(found.trailers.get(i));
            Lexer lexer = new Lexer(source);
            lexer.next();
            Object dict;
            try {
                dict = new ObjectParser(lexer, true).next();
            } catch (UncheckedIOException e) {
                throw e;
            } catch (RuntimeException e) {
                continue;
            }
            if (dict instanceof PdfDict) {
                mergeInto(merged, (PdfDict) dict);
            }
        }
        if (!(resolve(merged.get("Root")) instanceof PdfDict)) {
            merged.put("Root", PdfNull.INSTANCE);
            findRootByScan(found, merged);
        }
        trailer = merged;
    }

    private static void mergeInto(PdfDict target, PdfDict newer) {
        for (Map.Entry<String, Object> entry : newer.entries()) {
            if (!target.has(entry.getKey()) || target.get(entry.getKey()) == PdfNull.INSTANCE) {
                target.put(entry.getKey(), entry.getValue());
            }
        }
    }

    /** Without a usable trailer: the newest cross-reference stream with a /Root, or the newest catalog. */
    private void findRootByScan(Recovery found, PdfDict merged) {
        PdfRef catalog = null;
        for (Map.Entry<Integer, Long> entry : found.newestFirst()) {
            Object object;
            try {
                object = readIndirect(entry.getValue(), entry.getKey(), false);
            } catch (UncheckedIOException e) {
                throw e;
            } catch (RuntimeException e) {
                continue;
            }
            PdfDict dict = PdfObjects.dict(object);
            if (dict == null) {
                continue;
            }
            if (object instanceof PdfStream && dict.isType("XRef") && dict.get("Root") instanceof PdfRef) {
                mergeInto(merged, dict);
                if (resolve(merged.get("Root")) instanceof PdfDict) {
                    return;
                }
            }
            if (catalog == null && dict.isType("Catalog")) {
                catalog = new PdfRef(entry.getKey(), 0);
            }
        }
        if (catalog != null) {
            merged.put("Root", catalog);
        }
    }

    private Recovery recovery() {
        Recovery found = recovery;
        if (found == null) {
            found = Recovery.scan(source);
            recovery = found;
        }
        return found;
    }

    /**
     * Registers the objects inside every object stream the scan found, for documents whose
     * cross-reference streams are lost. Newer streams win.
     */
    private void recoverCompressed() {
        if (compressedRecovered) {
            return;
        }
        compressedRecovered = true;
        Recovery found = recovery();
        List<Integer> streams = found.objectStreams();
        // oldest first, so that a newer stream overwrites what an older one said
        for (int i = streams.size() - 1; i >= 0; i--) {
            int streamNumber = streams.get(i);
            ObjectStream stream = objectStream(streamNumber);
            if (stream == null) {
                continue;
            }
            for (int k = 0; k < stream.numbers.length; k++) {
                int number = stream.numbers[k];
                byte type = xref.type(number);
                if (type == Xref.NONE || type == Xref.FREE || type == Xref.COMPRESSED) {
                    xref.put(number, Xref.COMPRESSED, streamNumber, k);
                }
            }
        }
    }

    // ---------------------------------------------------------------- objects

    @Override
    public @Nullable Object resolve(@Nullable Object object) {
        if (object instanceof PdfRef) {
            return object(((PdfRef) object).number);
        }
        return object == PdfNull.INSTANCE ? null : object;
    }

    /** The object with this number, or {@code null} when there is none that can be read. */
    @Nullable Object object(int number) {
        if (!structureLoaded) {
            // the cross-reference data is still being read; references cannot be followed yet
            return null;
        }
        Object cached = cache.get(number);
        if (cached != null) {
            return cached == MISSING ? null : cached;
        }
        if (resolving.size() >= MAX_RESOLVE_DEPTH || !resolving.add(number)) {
            return null;
        }
        long savedPosition = source.position();
        try {
            Object value = load(number);
            cache.put(number, value == null ? MISSING : value);
            return value;
        } catch (CancelledException | UncheckedIOException | PdfPasswordException e) {
            throw e;
        } catch (RuntimeException e) {
            cache.put(number, MISSING);
            return null;
        } finally {
            resolving.remove(number);
            source.seek(savedPosition);
        }
    }

    private @Nullable Object load(int number) {
        byte type = xref.type(number);
        if (type == Xref.OFFSET) {
            Object value = readIndirect(xref.value(number), number, true);
            if (value != NOT_FOUND) {
                return value;
            }
        } else if (type == Xref.COMPRESSED) {
            return compressed((int) xref.value(number), xref.extra(number), number);
        } else if (type == Xref.FREE) {
            return null;
        }
        // not where the cross-reference data says, or not listed at all
        Long offset = recovery().objects.get(number);
        if (offset != null && (type != Xref.OFFSET || offset != xref.value(number))) {
            Object value = readIndirect(offset, number, true);
            if (value != NOT_FOUND) {
                return value;
            }
        }
        if (type == Xref.NONE && !compressedRecovered) {
            recoverCompressed();
            if (xref.type(number) == Xref.COMPRESSED) {
                return compressed((int) xref.value(number), xref.extra(number), number);
            }
        }
        return null;
    }

    private static final Object NOT_FOUND = new Object();

    /**
     * Reads {@code N G obj ... endobj} at an offset (or at the offset shifted by junk before the
     * header). With {@code expected} not negative, the object number there must match.
     *
     * @return the object, {@code null} for an empty object, or {@link #NOT_FOUND}
     */
    private @Nullable Object readIndirect(long offset, int expected, boolean tryShifted) {
        for (int attempt = 0; attempt < 2; attempt++) {
            long at = attempt == 0 ? offset : offset + headerOffset;
            if (attempt == 1 && (!tryShifted || headerOffset == 0)) {
                break;
            }
            if (at < 0 || at >= source.length()) {
                continue;
            }
            source.seek(at);
            Lexer lexer = new Lexer(source);
            Object number = lexer.next();
            Object generation = lexer.next();
            Object keyword = lexer.next();
            if (!(number instanceof Long) || !(generation instanceof Long)
                    || !(keyword instanceof Keyword) || !((Keyword) keyword).is("obj")) {
                continue;
            }
            if (expected >= 0 && (Long) number != expected) {
                continue;
            }
            return parseBody(lexer, ((Long) number).intValue(), ((Long) generation).intValue());
        }
        if (expected < 0) {
            throw new PdfSyntaxException("No object at " + offset);
        }
        return NOT_FOUND;
    }

    private @Nullable Object parseBody(Lexer lexer, int number, int generation) {
        Object value = new ObjectParser(lexer, true).next();
        if (value instanceof Keyword) {
            return null;
        }
        if (value instanceof PdfDict) {
            long afterDict = source.position();
            Object next = lexer.next();
            if (next instanceof Keyword && ((Keyword) next).is("stream")) {
                value = stream((PdfDict) value, number, generation);
            } else {
                source.seek(afterDict);
            }
        }
        StandardSecurity handler = security;
        if (handler != null) {
            value = decryptStrings(value, handler, number, generation, 0);
        }
        return value;
    }

    private PdfStream stream(PdfDict dict, int number, int generation) {
        int c = source.read();
        while (c == ' ') {
            c = source.read();
        }
        if (c == '\r') {
            if (source.peek() == '\n') {
                source.read();
            }
        } else if (c != '\n' && c >= 0) {
            source.skip(-1);
        }
        long start = source.position();
        long declared = -1;
        Object lengthObject = dict.get("Length");
        if (lengthObject instanceof PdfRef) {
            lengthObject = resolve(lengthObject);
            source.seek(start);
        }
        if (lengthObject instanceof Number) {
            declared = ((Number) lengthObject).longValue();
        }
        long length;
        if (declared >= 0 && start + declared <= source.length() && endsAt(start + declared)) {
            length = declared;
        } else {
            length = scanLength(start);
        }
        source.seek(start + length);
        return new PdfStream(dict, start, length, number, generation);
    }

    /** Whether {@code endstream} (or {@code endobj}, for producers that forget it) follows at a position. */
    private boolean endsAt(long position) {
        source.seek(position);
        int skipped = 0;
        int c;
        while (Lexer.isWhitespace(c = source.read()) && skipped++ < 64) {
            // skip the end of line before the keyword
        }
        if (c != 'e') {
            return false;
        }
        byte[] rest = source.bytes(source.position() - 1, 9);
        String word = new String(rest, StandardCharsets.ISO_8859_1);
        return word.startsWith("endstream") || word.startsWith("endobj");
    }

    /** The data length when /Length is wrong: up to the next {@code endstream}, without its end of line. */
    private long scanLength(long start) {
        long from = start;
        long end = -1;
        while (from < source.length()) {
            long found = source.indexOf(END, from, source.length());
            if (found < 0) {
                break;
            }
            String word = new String(source.bytes(found, 9), StandardCharsets.ISO_8859_1);
            if (word.startsWith("endstream") || word.startsWith("endobj")) {
                end = found;
                break;
            }
            from = found + 1;
        }
        if (end < 0) {
            end = source.length();
        } else {
            if (end > start && source.at(end - 1) == '\n') {
                end--;
            }
            if (end > start && source.at(end - 1) == '\r') {
                end--;
            }
        }
        return Math.max(0, end - start);
    }

    private static Object decryptStrings(Object value, StandardSecurity handler, int number, int generation, int depth) {
        if (depth > ObjectParser.MAX_DEPTH) {
            return value;
        }
        if (value instanceof PdfString) {
            return new PdfString(handler.decryptString(((PdfString) value).bytes, number, generation));
        }
        if (value instanceof PdfArray) {
            PdfArray array = (PdfArray) value;
            for (int i = 0; i < array.size(); i++) {
                array.set(i, decryptStrings(array.get(i), handler, number, generation, depth + 1));
            }
        } else if (value instanceof PdfDict || value instanceof PdfStream) {
            PdfDict dict = PdfObjects.dict(value);
            if (dict != null) {
                for (Map.Entry<String, Object> entry : dict.entries()) {
                    entry.setValue(decryptStrings(entry.getValue(), handler, number, generation, depth + 1));
                }
            }
        }
        return value;
    }

    // ---------------------------------------------------------------- object streams

    /** The objects packed in one object stream: where each starts in the decoded data. */
    private static final class ObjectStream {
        final byte[] data;
        final int first;
        final int[] numbers;
        final int[] offsets;

        ObjectStream(byte[] data, int first, int[] numbers, int[] offsets) {
            this.data = data;
            this.first = first;
            this.numbers = numbers;
            this.offsets = offsets;
        }
    }

    private @Nullable ObjectStream objectStream(int streamNumber) {
        ObjectStream loaded = objectStreams.get(streamNumber);
        if (loaded != null) {
            return loaded;
        }
        Object object = object(streamNumber);
        if (!(object instanceof PdfStream)) {
            return null;
        }
        PdfStream stream = (PdfStream) object;
        byte[] data = decoded(stream);
        if (data == null) {
            return null;
        }
        long count = stream.dict.integer("N", this, 0);
        long first = stream.dict.integer("First", this, 0);
        if (count < 0 || first < 0 || first > data.length) {
            return null;
        }
        Source header = new Source(data, (int) first);
        Lexer lexer = new Lexer(header);
        int n = (int) Math.min(count, data.length / 2);
        int[] numbers = new int[n];
        int[] offsets = new int[n];
        int read = 0;
        for (; read < n; read++) {
            Object number = lexer.next();
            Object offset = lexer.next();
            if (!(number instanceof Long) || !(offset instanceof Long)) {
                break;
            }
            numbers[read] = (int) Math.max(-1, Math.min(Integer.MAX_VALUE, (Long) number));
            offsets[read] = (int) Math.max(0, Math.min(Integer.MAX_VALUE, (Long) offset));
        }
        if (read < n) {
            int[] shortNumbers = new int[read];
            int[] shortOffsets = new int[read];
            System.arraycopy(numbers, 0, shortNumbers, 0, read);
            System.arraycopy(offsets, 0, shortOffsets, 0, read);
            numbers = shortNumbers;
            offsets = shortOffsets;
        }
        loaded = new ObjectStream(data, (int) first, numbers, offsets);
        objectStreams.put(streamNumber, loaded);
        return loaded;
    }

    private @Nullable Object compressed(int streamNumber, int index, int number) {
        ObjectStream stream = objectStream(streamNumber);
        if (stream == null) {
            return null;
        }
        int at = -1;
        if (index >= 0 && index < stream.numbers.length && stream.numbers[index] == number) {
            at = index;
        } else {
            for (int i = 0; i < stream.numbers.length; i++) {
                if (stream.numbers[i] == number) {
                    at = i;
                    break;
                }
            }
        }
        if (at < 0) {
            return null;
        }
        long offset = (long) stream.first + stream.offsets[at];
        if (offset >= stream.data.length) {
            return null;
        }
        Source inner = new Source(stream.data);
        inner.seek(offset);
        Object value = new ObjectParser(inner, true).next();
        return value instanceof Keyword ? null : value;
    }

    // ---------------------------------------------------------------- stream data

    /**
     * The decoded data of a stream, decrypted when the document is encrypted.
     *
     * @return the bytes, or {@code null} for image data and unknown filters
     */
    byte @Nullable [] decoded(PdfStream stream) {
        return rawDecoded(stream, true);
    }

    private byte @Nullable [] rawDecoded(PdfStream stream, boolean decrypt) {
        List<Filters.Step> steps = Filters.steps(stream.dict, this);
        if (Filters.isImage(steps)) {
            return null;
        }
        int length = (int) Math.min(MAX_RAW_STREAM, stream.length);
        byte[] raw = source.bytes(stream.offset, length);
        StandardSecurity handler = security;
        if (decrypt && handler != null) {
            boolean identity = false;
            for (Filters.Step step : steps) {
                if (step.name.equals("Crypt")) {
                    String name = step.params == null ? null : step.params.name("Name", this);
                    identity = name == null || name.equals("Identity");
                }
            }
            raw = handler.decryptStream(raw, stream.number, stream.generation, stream.dict.name("Type"), identity);
        }
        return Filters.decode(raw, steps, this);
    }

    // ---------------------------------------------------------------- pages

    PageTree pages() {
        return new PageTree(this);
    }

    /** Objects found by scanning the file byte by byte. */
    static final class Recovery {

        private static final int CHUNK = 1024 * 1024;
        private static final int MARGIN = 64;
        private static final byte[] OBJSTM = "/ObjStm".getBytes(StandardCharsets.ISO_8859_1);

        /** Object number to the offset of its last definition. */
        final Map<Integer, Long> objects;
        /** Offsets of the {@code trailer} keywords. */
        final List<Long> trailers;
        /** Offsets of {@code /ObjStm} names, which lie inside the dictionaries of object streams. */
        private final List<Long> objectStreamMarks;

        private Recovery(Map<Integer, Long> objects, List<Long> trailers, List<Long> objectStreamMarks) {
            this.objects = objects;
            this.trailers = trailers;
            this.objectStreamMarks = objectStreamMarks;
        }

        List<Map.Entry<Integer, Long>> newestFirst() {
            List<Map.Entry<Integer, Long>> entries = new ArrayList<>(objects.entrySet());
            entries.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
            return entries;
        }

        /** Numbers of the objects that look like object streams, newest first. */
        List<Integer> objectStreams() {
            List<Map.Entry<Integer, Long>> byOffset = newestFirst();
            List<Integer> result = new ArrayList<>();
            Set<Integer> added = new HashSet<>();
            for (int m = objectStreamMarks.size() - 1; m >= 0; m--) {
                long mark = objectStreamMarks.get(m);
                // the object that starts last before the mark contains it
                for (Map.Entry<Integer, Long> entry : byOffset) {
                    if (entry.getValue() <= mark) {
                        if (added.add(entry.getKey())) {
                            result.add(entry.getKey());
                        }
                        break;
                    }
                }
            }
            return result;
        }

        static Recovery scan(Source source) {
            Map<Integer, Long> objects = new HashMap<>();
            List<Long> trailers = new ArrayList<>();
            List<Long> marks = new ArrayList<>();
            long length = source.length();
            long chunkStart = 0;
            while (chunkStart < length) {
                byte[] chunk = source.bytes(chunkStart, CHUNK);
                if (chunk.length == 0) {
                    break;
                }
                boolean last = chunkStart + chunk.length >= length;
                int from = chunkStart == 0 ? 0 : MARGIN;
                int to = last ? chunk.length : chunk.length - MARGIN;
                for (int i = from; i < to; i++) {
                    byte b = chunk[i];
                    if (b == 'o') {
                        if (i + 2 < chunk.length && chunk[i + 1] == 'b' && chunk[i + 2] == 'j'
                                && (i + 3 >= chunk.length || !Lexer.isRegular(chunk[i + 3] & 0xFF))) {
                            objectStart(chunk, i, chunkStart, objects);
                        }
                    } else if (b == 't') {
                        if (i + 7 <= chunk.length && isTrailer(chunk, i)
                                && (i == 0 || !Lexer.isRegular(chunk[i - 1] & 0xFF))) {
                            trailers.add(chunkStart + i);
                        }
                    } else if (b == '/' && i + OBJSTM.length <= chunk.length
                            && Source.indexOf(chunk, i + OBJSTM.length, OBJSTM, i) == i) {
                        marks.add(chunkStart + i);
                    }
                }
                if (last) {
                    break;
                }
                chunkStart += chunk.length - 2L * MARGIN;
            }
            return new Recovery(objects, trailers, marks);
        }

        private static boolean isTrailer(byte[] chunk, int i) {
            return chunk[i + 1] == 'r' && chunk[i + 2] == 'a' && chunk[i + 3] == 'i' && chunk[i + 4] == 'l'
                    && chunk[i + 5] == 'e' && chunk[i + 6] == 'r';
        }

        /** Walks back from {@code obj} over {@code N G }; records the object when the pattern is there. */
        private static void objectStart(byte[] chunk, int objAt, long chunkStart, Map<Integer, Long> objects) {
            int j = objAt - 1;
            while (j >= 0 && Lexer.isWhitespace(chunk[j] & 0xFF)) {
                j--;
            }
            int genEnd = j;
            while (j >= 0 && chunk[j] >= '0' && chunk[j] <= '9') {
                j--;
            }
            if (j == genEnd || genEnd - j > 5 || j < 0 || !Lexer.isWhitespace(chunk[j] & 0xFF)) {
                return;
            }
            while (j >= 0 && Lexer.isWhitespace(chunk[j] & 0xFF)) {
                j--;
            }
            int numberEnd = j;
            while (j >= 0 && chunk[j] >= '0' && chunk[j] <= '9') {
                j--;
            }
            if (j == numberEnd || numberEnd - j > 10) {
                return;
            }
            if (j >= 0 && Lexer.isRegular(chunk[j] & 0xFF)) {
                return;
            }
            long number = 0;
            for (int k = j + 1; k <= numberEnd; k++) {
                number = number * 10 + (chunk[k] - '0');
            }
            if (number <= Xref.MAX_NUMBER) {
                // a later definition belongs to a later incremental update and wins
                objects.put((int) number, chunkStart + j + 1);
            }
        }
    }
}
