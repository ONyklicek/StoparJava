package cz.nyoncode.stopar.core.extract;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.io.RandomInput;
import cz.nyoncode.stopar.core.util.Charsets;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * The encoding of a text file: byte-order mark first, then a strict UTF-8 attempt over the opening
 * chunk, then CP1250 — the usual local order. Only the opening chunk is looked at, so a large file
 * does not have to be held whole before its first line can be searched.
 */
@Immutable
public final class TextDecoding {

    private static final int PROBE = 64 * 1024;

    private final Charset charset;
    private final int bomLength;

    private TextDecoding(Charset charset, int bomLength) {
        this.charset = charset;
        this.bomLength = bomLength;
    }

    public static TextDecoding detect(RandomInput input) throws IOException {
        long size = input.length();
        byte[] probe = new byte[(int) Math.min(PROBE, size)];
        int read = 0;
        while (read < probe.length) {
            int n = input.read(read, probe, read, probe.length - read);
            if (n <= 0) {
                break;
            }
            read += n;
        }

        if (read >= 3 && (probe[0] & 0xFF) == 0xEF && (probe[1] & 0xFF) == 0xBB && (probe[2] & 0xFF) == 0xBF) {
            return new TextDecoding(StandardCharsets.UTF_8, 3);
        }
        if (read >= 2 && (probe[0] & 0xFF) == 0xFF && (probe[1] & 0xFF) == 0xFE) {
            return new TextDecoding(StandardCharsets.UTF_16LE, 2);
        }
        if (read >= 2 && (probe[0] & 0xFF) == 0xFE && (probe[1] & 0xFF) == 0xFF) {
            return new TextDecoding(StandardCharsets.UTF_16BE, 2);
        }

        int length = read;
        if (read == PROBE && size > PROBE) {
            // A multi-byte sequence can straddle the end of the probe. Trimming it back keeps a good
            // UTF-8 file from being declared CP1250 over where the chunk happened to end.
            while (length > 0 && (probe[length - 1] & 0xC0) == 0x80) {
                length--;
            }
            if (length > 0 && (probe[length - 1] & 0x80) != 0) {
                length--;
            }
        }

        return new TextDecoding(isUtf8(probe, length) ? StandardCharsets.UTF_8 : Charsets.ANSI, 0);
    }

    /**
     * Whether the bytes are well-formed UTF-8, by the rules the JDK's strict decoder applies: no overlong
     * forms, no surrogates, nothing past U+10FFFF, no sequence cut off at the end. Checked on the bytes
     * rather than by decoding them: decoding 64 kB into characters only to throw them away was a fifth
     * of searching a folder of small text files.
     */
    static boolean isUtf8(byte[] bytes, int length) {
        int i = 0;
        while (i < length) {
            int b = bytes[i] & 0xFF;
            if (b < 0x80) {
                i++;
                continue;
            }
            int count;
            int min2 = 0x80;
            int max2 = 0xBF;
            if (b >= 0xC2 && b <= 0xDF) {
                count = 1;
            } else if (b >= 0xE0 && b <= 0xEF) {
                count = 2;
                if (b == 0xE0) {
                    min2 = 0xA0;
                } else if (b == 0xED) {
                    max2 = 0x9F;
                }
            } else if (b >= 0xF0 && b <= 0xF4) {
                count = 3;
                if (b == 0xF0) {
                    min2 = 0x90;
                } else if (b == 0xF4) {
                    max2 = 0x8F;
                }
            } else {
                return false;
            }
            // A sequence cut off by the end is malformed too.
            if (i + count >= length) {
                return false;
            }
            int second = bytes[i + 1] & 0xFF;
            if (second < min2 || second > max2) {
                return false;
            }
            for (int k = 2; k <= count; k++) {
                if ((bytes[i + k] & 0xC0) != 0x80) {
                    return false;
                }
            }
            i += count + 1;
        }
        return true;
    }

    public Charset charset() {
        return charset;
    }

    /** How many bytes of byte-order mark the text starts with. */
    public int bomLength() {
        return bomLength;
    }

    /**
     * A reader over the whole input past the byte-order mark. Closing it leaves the input open. Callers
     * read it in chunks of their own, so it is not buffered again: a 64 kB buffer per file was most of
     * the cost of searching a folder of small text files.
     */
    public Reader open(RandomInput input) throws IOException {
        return new DecodingReader(input, bomLength, input.length(), charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE));
    }
}
