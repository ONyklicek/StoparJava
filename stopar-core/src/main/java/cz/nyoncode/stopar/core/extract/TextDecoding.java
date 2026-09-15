package cz.nyoncode.stopar.core.extract;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.io.RandomInput;
import cz.nyoncode.stopar.core.util.Charsets;

import java.io.IOException;
import java.io.Reader;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * The encoding of a text file: byte-order mark first, then a strict UTF-8 attempt over the opening
 * chunk, then CP1250 — the usual local order. Only the opening chunk is looked at, so a large file
 * does not have to be held whole before its first line can be searched.
 */
@Immutable
final class TextDecoding {

    private static final int PROBE = 64 * 1024;

    private final Charset charset;
    private final int bomLength;

    private TextDecoding(Charset charset, int bomLength) {
        this.charset = charset;
        this.bomLength = bomLength;
    }

    static TextDecoding detect(RandomInput input) throws IOException {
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

        try {
            StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(probe, 0, length));
            return new TextDecoding(StandardCharsets.UTF_8, 0);
        } catch (CharacterCodingException e) {
            return new TextDecoding(Charsets.ANSI, 0);
        }
    }

    Charset charset() {
        return charset;
    }

    /**
     * A reader over the whole input past the byte-order mark. Closing it leaves the input open. Callers
     * read it in chunks of their own, so it is not buffered again: a 64 kB buffer per file was most of
     * the cost of searching a folder of small text files.
     */
    Reader open(RandomInput input) throws IOException {
        return new DecodingReader(input, bomLength, input.length(), charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE));
    }
}
