package cz.nyoncode.stopar.formats.doc;

import cz.nyoncode.stopar.core.annotation.ThreadSafe;
import cz.nyoncode.stopar.core.extract.BlockSink;
import cz.nyoncode.stopar.core.extract.DocumentReader;
import cz.nyoncode.stopar.core.extract.ExtractionFailedException;
import cz.nyoncode.stopar.core.extract.ReadContext;
import cz.nyoncode.stopar.core.io.LittleEndian;
import cz.nyoncode.stopar.core.io.RandomInput;
import cz.nyoncode.stopar.core.util.Chars;
import cz.nyoncode.stopar.core.util.Charsets;
import cz.nyoncode.stopar.core.util.Texts;
import cz.nyoncode.stopar.formats.cfb.CompoundFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Reads the text of a Word 97-2003 document straight out of the compound file. The FIB in the
 * WordDocument stream points at the CLX in the table stream, the CLX holds the piece descriptors, and
 * each piece says where its characters live and whether they are 8-bit or UTF-16.
 */
@ThreadSafe
public final class WordBinaryReader implements DocumentReader {

    static final String DAMAGED = "Dokument Wordu je poškozený nebo v neobvyklém formátu.";
    static final String LOCKED = "Dokument Wordu je chráněný heslem.";

    private static final Set<String> EXTENSIONS = Collections.unmodifiableSet(
            new LinkedHashSet<>(Arrays.asList(".doc", ".dot")));

    private static final int STREAM_LIMIT = Integer.MAX_VALUE - 8;

    /** Word 97's code page for 8-bit pieces, byte by byte; the five holes stay control characters as .NET decodes them. */
    private static final char[] WINDOWS_1252 = new char[256];

    static {
        byte[] all = new byte[256];
        for (int i = 0; i < 256; i++) {
            all[i] = (byte) i;
        }
        String decoded = new String(all, Charsets.WINDOWS_1252);
        for (int i = 0; i < 256; i++) {
            char c = decoded.length() == 256 ? decoded.charAt(i) : (char) i;
            WINDOWS_1252[i] = c == '\uFFFD' ? (char) i : c;
        }
    }

    @Override
    public String id() {
        return "doc";
    }

    @Override
    public Set<String> extensions() {
        return EXTENSIONS;
    }

    @Override
    public boolean hasBinaryFallback(String extension) {
        return true;
    }

    @Override
    public void read(String extension, RandomInput input, ReadContext context, BlockSink sink) throws IOException {
        String text;
        try {
            text = readText(input);
        } catch (ExtractionFailedException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            // Damaged or unusual .doc files are common; the engine retries with the crude scan.
            throw new ExtractionFailedException(DAMAGED, e);
        }
        paragraphs(text, sink);
    }

    static String readText(RandomInput input) throws IOException {
        CompoundFile file = CompoundFile.open(input);

        byte[] document = stream(file, "WordDocument");
        if (document.length < 68 || LittleEndian.u16(document, 0) != 0xA5EC) {
            throw new IOException("Chybí podpis FIB.");
        }
        int version = LittleEndian.u16(document, 2);
        if (version < 193) {
            throw new IOException("Formát Word 6/95 není podporován.");
        }
        int flags = LittleEndian.u16(document, 0x0A);
        if ((flags & 0x0100) != 0) {
            // fEncrypted: the text is ciphered and no amount of reading gets it out.
            throw ExtractionFailedException.locked(LOCKED);
        }
        byte[] table = stream(file, (flags & 0x0200) != 0 ? "1Table" : "0Table");

        int[] clx = findClx(document);
        int clxOffset = clx[0];
        int clxLength = clx[1];
        if (clxLength <= 0 || clxOffset < 0 || (long) clxOffset + clxLength > table.length) {
            throw new IOException("Tabulka částí (CLX) je mimo rozsah.");
        }
        return assemblePieces(document, table, clxOffset, clxLength);
    }

    private static byte[] stream(CompoundFile file, String name) throws IOException {
        CompoundFile.Entry entry = file.find(name);
        if (entry == null || !entry.isStream()) {
            throw new IOException("Missing stream " + name);
        }
        return file.read(entry, STREAM_LIMIT);
    }

    /**
     * Walks the variable-length FIB to the 34th entry of rgFcLcb97, which is fcClx/lcbClx. The arrays
     * before it are sized by their own count fields, so nothing here is a hard-coded offset beyond the FIB base.
     */
    private static int[] findClx(byte[] document) throws IOException {
        int position = 32;
        int csw = LittleEndian.u16(document, position);
        position += 2 + csw * 2;
        int cslw = LittleEndian.u16(document, position);
        position += 2 + cslw * 4;
        int pairs = LittleEndian.u16(document, position);
        position += 2;

        int clxIndex = 33;
        if (pairs <= clxIndex || position + (clxIndex + 1) * 8 > document.length) {
            throw new IOException("FIB neobsahuje fcClx.");
        }
        int entry = position + clxIndex * 8;
        return new int[] {LittleEndian.i32(document, entry), LittleEndian.i32(document, entry + 4)};
    }

    private static String assemblePieces(byte[] document, byte[] table, int clxOffset, int clxLength) throws IOException {
        int position = clxOffset;
        int end = clxOffset + clxLength;

        // The CLX is a run of property blocks (0x01) followed by the piece table (0x02).
        while (position < end) {
            int kind = table[position];
            if (kind == 0x01) {
                int size = LittleEndian.i32(table, position + 1);
                if (size < 0) {
                    break;
                }
                position += 5 + size;
                continue;
            }
            if (kind != 0x02) {
                break;
            }
            int plcLength = LittleEndian.i32(table, position + 1);
            return pieceText(document, table, position + 5, plcLength);
        }
        throw new IOException("Tabulka částí neobsahuje PlcPcd.");
    }

    private static String pieceText(byte[] document, byte[] table, int plcOffset, int plcLength) throws IOException {
        // PlcPcd: (n+1) character positions, then n eight-byte descriptors.
        int count = (plcLength - 4) / 12;
        if (count <= 0) {
            throw new IOException("Prázdná tabulka částí.");
        }
        long descriptors = plcOffset + (count + 1L) * 4;
        if (descriptors + count * 8L > table.length) {
            throw new IOException("Tabulka částí je mimo rozsah.");
        }
        StringBuilder sb = new StringBuilder();

        for (int i = 0; i < count; i++) {
            long from = LittleEndian.u32(table, plcOffset + i * 4);
            long to = LittleEndian.u32(table, plcOffset + (i + 1) * 4);
            if (to <= from) {
                continue;
            }
            long characters = to - from;
            long raw = LittleEndian.u32(table, (int) descriptors + i * 8 + 2);

            // Bit 30 marks 8-bit storage; the remaining bits are the byte offset, halved.
            boolean compressed = (raw & 0x40000000L) != 0;
            long offset = raw & 0x3FFFFFFFL;
            long length;
            if (compressed) {
                offset /= 2;
                length = characters;
            } else {
                length = characters * 2;
            }
            if (offset + length > document.length) {
                continue;
            }
            if (sb.length() + characters > document.length) {
                // More text than the document has bytes: pieces pointing at the same bytes over and over.
                throw new IOException("Části se překrývají.");
            }
            if (compressed) {
                for (int k = 0; k < length; k++) {
                    sb.append(WINDOWS_1252[document[(int) offset + k] & 0xFF]);
                }
            } else {
                sb.append(new String(document, (int) offset, (int) length, StandardCharsets.UTF_16LE));
            }
        }
        return sb.toString();
    }

    /**
     * Splits the raw text on paragraph marks and drops Word's in-band markers: field instructions,
     * picture anchors and the like would otherwise show up in previews.
     */
    static void paragraphs(String text, BlockSink sink) {
        StringBuilder sb = new StringBuilder();
        int number = 0;
        boolean inFieldCode = false;

        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\u0013') {
                // field begin: the instruction follows
                inFieldCode = true;
                continue;
            }
            if (c == '\u0014') {
                // field separator: the result follows
                inFieldCode = false;
                continue;
            }
            if (c == '\u0015' || inFieldCode) {
                continue;
            }
            switch (c) {
                case '\r':
                case '\u0007':
                case '\f':
                    // paragraph, cell or row mark, page break
                    number++;
                    if (Texts.hasText(sb)) {
                        sink.accept("Odstavec " + number, sb.toString());
                    }
                    sb.setLength(0);
                    break;
                case '\u000B':
                case '\t':
                    sb.append(' ');
                    break;
                default:
                    if (!Chars.isControl(c)) {
                        sb.append(c);
                    }
                    break;
            }
        }
        if (Texts.hasText(sb)) {
            sink.accept("Odstavec " + (number + 1), sb.toString());
        }
    }
}
