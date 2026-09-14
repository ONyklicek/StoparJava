package cz.nyoncode.stopar.testkit.office;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * A Word 97 document as Word wrote them: a compound file whose text lives in pieces, each piece saying for
 * itself whether it is stored one byte per character or two. The FIB carries just enough to find the piece
 * table: the signature, the version, the flags and fcClx/lcbClx.
 */
public final class WordBinary {

    private static final Charset WINDOWS_1252 = Charset.forName("windows-1252");

    private final List<String> texts = new ArrayList<>();
    private final List<Boolean> compressed = new ArrayList<>();
    private int version = 200;
    private boolean encrypted;
    private boolean zeroTable;

    /** The document of the original fixture: one 8-bit piece and one UTF-16 piece, each ending a paragraph. */
    public static byte[] of(String ansi, String unicode) {
        return new WordBinary().bytePiece(ansi + "\r").widePiece(unicode + "\r").build();
    }

    /** A piece stored one byte per character in Windows-1252. */
    public WordBinary bytePiece(String text) {
        texts.add(text);
        compressed.add(true);
        return this;
    }

    /** A piece stored as UTF-16LE. */
    public WordBinary widePiece(String text) {
        texts.add(text);
        compressed.add(false);
        return this;
    }

    /** nFib; Word 97 and later write 193 or more, Word 6 and 95 around 101 to 105. */
    public WordBinary version(int nFib) {
        this.version = nFib;
        return this;
    }

    /** Sets fEncrypted in the FIB. */
    public WordBinary encrypted() {
        this.encrypted = true;
        return this;
    }

    /** Keeps the piece table in 0Table instead of 1Table. */
    public WordBinary zeroTable() {
        this.zeroTable = true;
        return this;
    }

    public byte[] build() {
        int textAt = 2048;
        ByteArrayOutputStream text = new ByteArrayOutputStream();
        int[] offsets = new int[texts.size()];
        int[] characters = new int[texts.size() + 1];
        for (int i = 0; i < texts.size(); i++) {
            byte[] bytes = texts.get(i).getBytes(compressed.get(i) ? WINDOWS_1252 : StandardCharsets.UTF_16LE);
            offsets[i] = textAt + text.size();
            text.write(bytes, 0, bytes.length);
            characters[i + 1] = characters[i] + texts.get(i).length();
        }
        byte[] document = new byte[Math.max(4096, textAt + text.size())];
        System.arraycopy(text.toByteArray(), 0, document, textAt, text.size());

        Bytes.put16(document, 0, 0xA5EC);
        Bytes.put16(document, 2, version);
        Bytes.put16(document, 0x0A, (zeroTable ? 0 : 0x0200) | (encrypted ? 0x0100 : 0));
        // The three arrays the FIB carries before fcClx; empty is a legal size for the first two.
        Bytes.put16(document, 32, 0);
        Bytes.put16(document, 34, 0);
        Bytes.put16(document, 36, 40);
        int clxAt = 38 + 33 * 8;

        int pieces = texts.size();
        int plcLength = (pieces + 1) * 4 + pieces * 8;
        byte[] table = new byte[5 + plcLength];
        table[0] = 0x02;
        Bytes.put32(table, 1, plcLength);
        for (int i = 0; i <= pieces; i++) {
            Bytes.put32(table, 5 + i * 4, characters[i]);
        }
        int descriptors = 5 + (pieces + 1) * 4;
        for (int i = 0; i < pieces; i++) {
            // Bit 30 marks one byte per character, and the offset is then written doubled.
            int fc = compressed.get(i) ? (offsets[i] * 2) | 0x40000000 : offsets[i];
            Bytes.put32(table, descriptors + i * 8 + 2, fc);
        }
        Bytes.put32(document, clxAt, 0);
        Bytes.put32(document, clxAt + 4, table.length);

        return new CompoundFileWriter()
                .stream("WordDocument", document)
                .stream(zeroTable ? "0Table" : "1Table", table)
                .build();
    }
}
