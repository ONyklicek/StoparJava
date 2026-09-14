package cz.nyoncode.stopar.reader.pdf;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.zip.Deflater;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FiltersTest {

    private static final byte[] TEXT = "BT /F1 12 Tf (Hello, hello, hello world) Tj ET".getBytes(StandardCharsets.US_ASCII);

    @Test
    void flate_round_trip() {
        assertArrayEquals(TEXT, Filters.flate(deflate(TEXT, false)));
    }

    @Test
    void flate_without_zlib_header() {
        assertArrayEquals(TEXT, Filters.flate(deflate(TEXT, true)));
    }

    @Test
    void truncated_flate_keeps_what_inflated() {
        byte[] big = new byte[200_000];
        for (int i = 0; i < big.length; i++) {
            big[i] = (byte) ('a' + (i * 7919 % 26));
        }
        byte[] compressed = deflate(big, false);
        byte[] cut = Arrays.copyOf(compressed, compressed.length / 2);
        byte[] out = Filters.flate(cut);
        assertTrue(out.length > 1000);
        assertArrayEquals(Arrays.copyOf(big, out.length), out);
    }

    @Test
    void garbage_is_not_flate() {
        assertEquals(0, Filters.flate(new byte[]{1, 2, 3, 4, 5, 6, 7, 8}).length);
    }

    @Test
    void png_predictors_of_every_type() {
        // two rows of three columns, filter types 1 (Sub) and 4 (Paeth), then 2 (Up) and 3 (Average)
        byte[] rows = {1, 10, 20, 30, 2, 1, 1, 1, 3, 5, 5, 5, 4, 1, 2, 3, 0, 9, 9, 9};
        PdfDict params = new PdfDict();
        params.put("Predictor", 12L);
        params.put("Columns", 3L);
        byte[] out = Filters.predict(rows, params, Resolver.DIRECT);
        assertArrayEquals(new byte[]{10, 30, 60, 11, 31, 61, 10, 25, 48, 11, 27, 51, 9, 9, 9}, out);
    }

    @Test
    void tiff_predictor() {
        PdfDict params = new PdfDict();
        params.put("Predictor", 2L);
        params.put("Colors", 1L);
        params.put("Columns", 4L);
        assertArrayEquals(new byte[]{5, 6, 8, 11, 1, 1, 1, 1},
                Filters.predict(new byte[]{5, 1, 2, 3, 1, 0, 0, 0}, params, Resolver.DIRECT));
    }

    @Test
    void lzw_with_the_example_from_the_specification() {
        // the example of ISO 32000-1, 7.4.4.2: "-----A---B" as 9-bit codes
        byte[] encoded = {(byte) 0x80, 0x0B, 0x60, 0x50, 0x22, 0x0C, 0x0C, (byte) 0x85, 0x01};
        assertEquals("-----A---B", new String(Filters.lzw(encoded, 1), StandardCharsets.US_ASCII));
    }

    @Test
    void lzw_round_trip_across_code_width_changes() {
        byte[] data = new byte[20_000];
        for (int i = 0; i < data.length; i++) {
            data[i] = (byte) ((i * i) % 251);
        }
        for (int early : new int[]{0, 1}) {
            assertArrayEquals(data, Filters.lzw(lzwEncode(data, early), early), "EarlyChange " + early);
        }
    }

    @Test
    void ascii85() {
        byte[] encoded = "<~87cURD]i,\"Ebo80~>".getBytes(StandardCharsets.US_ASCII);
        assertEquals("Hello World!", new String(Filters.ascii85(encoded), StandardCharsets.US_ASCII));
        assertArrayEquals(new byte[]{0, 0, 0, 0, 'a'}, Filters.ascii85("z@/~>".getBytes(StandardCharsets.US_ASCII)));
    }

    @Test
    void ascii_hex_with_white_space_and_an_odd_digit() {
        assertArrayEquals(new byte[]{0x48, 0x69, 0x70},
                Filters.asciiHex("48 69\n7>".getBytes(StandardCharsets.US_ASCII)));
    }

    @Test
    void run_length() {
        byte[] encoded = {2, 'a', 'b', 'c', (byte) 254, 'x', (byte) 128, 'z'};
        assertEquals("abcxxx", new String(Filters.runLength(encoded), StandardCharsets.US_ASCII));
    }

    @Test
    void a_filter_chain_and_image_filters() {
        PdfDict dict = new PdfDict();
        PdfArray names = new PdfArray();
        names.add(new PdfName("AHx"));
        names.add(new PdfName("Fl"));
        dict.put("Filter", names);
        byte[] compressed = deflate(TEXT, false);
        StringBuilder hex = new StringBuilder();
        for (byte b : compressed) {
            hex.append(String.format("%02x", b & 0xFF));
        }
        byte[] data = hex.append('>').toString().getBytes(StandardCharsets.US_ASCII);
        assertArrayEquals(TEXT, Filters.decode(data, Filters.steps(dict, Resolver.DIRECT), Resolver.DIRECT));

        PdfDict image = new PdfDict();
        image.put("Filter", new PdfName("DCTDecode"));
        assertTrue(Filters.isImage(Filters.steps(image, Resolver.DIRECT)));
        PdfDict unknown = new PdfDict();
        unknown.put("Filter", new PdfName("BrotliDecode"));
        assertNull(Filters.decode(TEXT, Filters.steps(unknown, Resolver.DIRECT), Resolver.DIRECT));
        assertArrayEquals(TEXT, Filters.decode(TEXT, Collections.<Filters.Step>emptyList(), Resolver.DIRECT));
    }

    private static byte[] deflate(byte[] data, boolean raw) {
        Deflater deflater = new Deflater(Deflater.DEFAULT_COMPRESSION, raw);
        deflater.setInput(data);
        deflater.finish();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        while (!deflater.finished()) {
            int n = deflater.deflate(chunk);
            out.write(chunk, 0, n);
        }
        deflater.end();
        return out.toByteArray();
    }

    /** A plain LZW encoder, the counterpart of the decoder, for round trips. */
    private static byte[] lzwEncode(byte[] data, int early) {
        java.util.Map<String, Integer> table = new java.util.HashMap<>();
        BitWriter out = new BitWriter();
        int codeLength = 9;
        int next = 258;
        out.write(256, codeLength);
        for (int i = 0; i < 256; i++) {
            table.put(String.valueOf((char) i), i);
        }
        String current = "";
        for (byte b : data) {
            String extended = current + (char) (b & 0xFF);
            if (table.containsKey(extended)) {
                current = extended;
                continue;
            }
            out.write(table.get(current), codeLength);
            table.put(extended, next++);
            if (next + early > (1 << codeLength) && codeLength < 12) {
                codeLength++;
            }
            if (next >= 4096 - 2) {
                out.write(256, codeLength);
                table.clear();
                for (int i = 0; i < 256; i++) {
                    table.put(String.valueOf((char) i), i);
                }
                next = 258;
                codeLength = 9;
            }
            current = String.valueOf((char) (b & 0xFF));
        }
        out.write(table.get(current), codeLength);
        out.write(257, codeLength);
        return out.bytes();
    }

    private static final class BitWriter {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();
        private long buffer;
        private int count;

        void write(int code, int length) {
            buffer = buffer << length | code;
            count += length;
            while (count >= 8) {
                out.write((int) (buffer >>> (count - 8)));
                count -= 8;
            }
        }

        byte[] bytes() {
            if (count > 0) {
                out.write((int) (buffer << (8 - count)));
            }
            return out.toByteArray();
        }
    }
}
