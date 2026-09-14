package cz.nyoncode.stopar.reader.pdf;

import cz.nyoncode.stopar.core.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * The stream filters that can carry text: Flate and LZW with their predictors, ASCII85, ASCIIHex
 * and RunLength. Image codecs are recognised and refused, since no text is in them.
 *
 * <p>Every decoder keeps what it produced before damage stopped it: a truncated Flate stream of a
 * page still holds the text of that page up to the cut, and viewers show it too.
 */
final class Filters {

    /** No stream decodes to more than this; a zip bomb stops here. */
    static final int MAX_DECODED = 256 * 1024 * 1024;

    private Filters() {
    }

    /** Filter names with their parameters, abbreviations expanded, a Crypt filter left in. */
    static final class Step {
        final String name;
        final @Nullable PdfDict params;

        Step(String name, @Nullable PdfDict params) {
            this.name = name;
            this.params = params;
        }
    }

    static List<Step> steps(PdfDict dict, Resolver resolver) {
        Object filter = dict.resolved("Filter", resolver);
        if (filter == null) {
            filter = dict.resolved("F", resolver);
        }
        Object params = dict.resolved("DecodeParms", resolver);
        if (params == null) {
            params = dict.resolved("DP", resolver);
        }
        List<Step> steps = new ArrayList<>();
        if (filter instanceof PdfName) {
            steps.add(new Step(fullName(((PdfName) filter).value), PdfObjects.dict(params)));
        } else if (filter instanceof PdfArray) {
            PdfArray names = (PdfArray) filter;
            PdfArray paramsArray = params instanceof PdfArray ? (PdfArray) params : null;
            for (int i = 0; i < names.size(); i++) {
                String name = PdfObjects.name(names.resolved(i, resolver));
                if (name == null) {
                    continue;
                }
                PdfDict stepParams = paramsArray == null ? null : PdfObjects.dict(paramsArray.resolved(i, resolver));
                steps.add(new Step(fullName(name), stepParams));
            }
        }
        return steps;
    }

    private static String fullName(String name) {
        switch (name) {
            case "Fl":
                return "FlateDecode";
            case "LZW":
                return "LZWDecode";
            case "A85":
                return "ASCII85Decode";
            case "AHx":
                return "ASCIIHexDecode";
            case "RL":
                return "RunLengthDecode";
            case "DCT":
                return "DCTDecode";
            case "CCF":
                return "CCITTFaxDecode";
            default:
                return name;
        }
    }

    /** Whether any step is an image codec, whose output is never text. */
    static boolean isImage(List<Step> steps) {
        for (Step step : steps) {
            switch (step.name) {
                case "DCTDecode":
                case "JPXDecode":
                case "CCITTFaxDecode":
                case "JBIG2Decode":
                    return true;
                default:
                    break;
            }
        }
        return false;
    }

    /**
     * Runs the data through the steps.
     *
     * @return the decoded bytes, or {@code null} when a step is an image codec or unknown
     */
    static byte @Nullable [] decode(byte[] data, List<Step> steps, Resolver resolver) {
        byte[] current = data;
        for (Step step : steps) {
            switch (step.name) {
                case "FlateDecode":
                    current = predict(flate(current), step.params, resolver);
                    break;
                case "LZWDecode":
                    int early = step.params == null ? 1 : (int) step.params.integer("EarlyChange", resolver, 1);
                    current = predict(lzw(current, early), step.params, resolver);
                    break;
                case "ASCII85Decode":
                    current = ascii85(current);
                    break;
                case "ASCIIHexDecode":
                    current = asciiHex(current);
                    break;
                case "RunLengthDecode":
                    current = runLength(current);
                    break;
                case "Crypt":
                    // decryption happened before the filters ran
                    break;
                default:
                    return null;
            }
        }
        return current;
    }

    // ---------------------------------------------------------------- Flate

    static byte[] flate(byte[] data) {
        ByteBuilder out = new ByteBuilder(Math.max(1024, Math.min(data.length, MAX_DECODED / 4) * 4), MAX_DECODED);
        boolean failedAtOnce = inflate(data, false, out);
        if (failedAtOnce && out.size() == 0) {
            // no zlib header: some producers write a raw deflate stream
            byte[] padded = new byte[data.length + 1];
            System.arraycopy(data, 0, padded, 0, data.length);
            inflate(padded, true, out);
        }
        return out.toArray();
    }

    /** @return whether the data was rejected as corrupt */
    private static boolean inflate(byte[] data, boolean raw, ByteBuilder out) {
        Inflater inflater = new Inflater(raw);
        try {
            inflater.setInput(data);
            byte[] chunk = new byte[64 * 1024];
            int idle = 0;
            while (!inflater.finished() && !out.full()) {
                int n;
                try {
                    n = inflater.inflate(chunk);
                } catch (DataFormatException e) {
                    return true;
                }
                if (n > 0) {
                    out.append(chunk, 0, n);
                    idle = 0;
                } else if (inflater.needsInput() || inflater.needsDictionary() || ++idle > 16) {
                    break;
                }
            }
            return false;
        } finally {
            inflater.end();
        }
    }

    // ---------------------------------------------------------------- predictors

    static byte[] predict(byte[] data, @Nullable PdfDict params, Resolver resolver) {
        if (params == null) {
            return data;
        }
        int predictor = (int) params.integer("Predictor", resolver, 1);
        if (predictor < 2) {
            return data;
        }
        int colors = clamp((int) params.integer("Colors", resolver, 1), 1, 32);
        int bits = clamp((int) params.integer("BitsPerComponent", resolver, 8), 1, 16);
        int columns = clamp((int) params.integer("Columns", resolver, 1), 1, 1 << 24);
        int bytesPerPixel = Math.max(1, (colors * bits + 7) / 8);
        int rowLength = (int) Math.min(Integer.MAX_VALUE / 2, ((long) colors * bits * columns + 7) / 8);
        if (predictor == 2) {
            return tiff(data, colors, bits, rowLength);
        }
        return png(data, bytesPerPixel, rowLength);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static byte[] png(byte[] data, int bytesPerPixel, int rowLength) {
        ByteBuilder out = new ByteBuilder(data.length, MAX_DECODED);
        byte[] previous = new byte[rowLength];
        byte[] row = new byte[rowLength];
        int pos = 0;
        while (pos < data.length && !out.full()) {
            int type = data[pos++] & 0xFF;
            int n = Math.min(rowLength, data.length - pos);
            System.arraycopy(data, pos, row, 0, n);
            for (int i = n; i < rowLength; i++) {
                row[i] = 0;
            }
            pos += n;
            for (int i = 0; i < rowLength; i++) {
                int left = i >= bytesPerPixel ? row[i - bytesPerPixel] & 0xFF : 0;
                int up = previous[i] & 0xFF;
                int upLeft = i >= bytesPerPixel ? previous[i - bytesPerPixel] & 0xFF : 0;
                int value = row[i] & 0xFF;
                switch (type) {
                    case 1:
                        value += left;
                        break;
                    case 2:
                        value += up;
                        break;
                    case 3:
                        value += (left + up) >>> 1;
                        break;
                    case 4:
                        value += paeth(left, up, upLeft);
                        break;
                    default:
                        // 0 is no filter; an unknown type is treated the same rather than failing
                        break;
                }
                row[i] = (byte) value;
            }
            out.append(row, 0, n);
            byte[] swap = previous;
            previous = row;
            row = swap;
        }
        return out.toArray();
    }

    private static int paeth(int a, int b, int c) {
        int p = a + b - c;
        int pa = Math.abs(p - a);
        int pb = Math.abs(p - b);
        int pc = Math.abs(p - c);
        if (pa <= pb && pa <= pc) {
            return a;
        }
        return pb <= pc ? b : c;
    }

    private static byte[] tiff(byte[] data, int colors, int bits, int rowLength) {
        byte[] out = data.clone();
        for (int rowStart = 0; rowStart < out.length; rowStart += rowLength) {
            int rowEnd = Math.min(out.length, rowStart + rowLength);
            if (bits == 8) {
                for (int i = rowStart + colors; i < rowEnd; i++) {
                    out[i] = (byte) (out[i] + out[i - colors]);
                }
            } else if (bits == 16) {
                int step = 2 * colors;
                for (int i = rowStart + step; i + 1 < rowEnd; i += 2) {
                    int value = ((out[i] & 0xFF) << 8 | out[i + 1] & 0xFF)
                            + ((out[i - step] & 0xFF) << 8 | out[i - step + 1] & 0xFF);
                    out[i] = (byte) (value >> 8);
                    out[i + 1] = (byte) value;
                }
            } else {
                tiffBits(out, rowStart, rowEnd, colors, bits);
            }
        }
        return out;
    }

    /** Horizontal differencing for samples narrower than a byte, one sample at a time. */
    private static void tiffBits(byte[] row, int start, int end, int colors, int bits) {
        long totalBits = (long) (end - start) * 8;
        int mask = (1 << bits) - 1;
        int[] previous = new int[colors];
        int component = 0;
        for (long bit = 0; bit + bits <= totalBits; bit += bits) {
            int value = (readBits(row, start, bit, bits) + previous[component]) & mask;
            writeBits(row, start, bit, bits, value);
            previous[component] = value;
            component = (component + 1) % colors;
        }
    }

    private static int readBits(byte[] data, int start, long bit, int count) {
        int value = 0;
        for (int i = 0; i < count; i++) {
            long b = bit + i;
            int byteValue = data[start + (int) (b >>> 3)] & 0xFF;
            value = value << 1 | (byteValue >>> (7 - (int) (b & 7))) & 1;
        }
        return value;
    }

    private static void writeBits(byte[] data, int start, long bit, int count, int value) {
        for (int i = 0; i < count; i++) {
            long b = bit + i;
            int index = start + (int) (b >>> 3);
            int shift = 7 - (int) (b & 7);
            int v = (value >>> (count - 1 - i)) & 1;
            data[index] = (byte) ((data[index] & ~(1 << shift)) | v << shift);
        }
    }

    // ---------------------------------------------------------------- LZW

    static byte[] lzw(byte[] data, int earlyChange) {
        int early = earlyChange == 0 ? 0 : 1;
        ByteBuilder out = new ByteBuilder(data.length * 3, MAX_DECODED);
        int[] prefix = new int[4096];
        byte[] suffix = new byte[4096];
        byte[] first = new byte[4096];
        int[] length = new int[4096];
        for (int i = 0; i < 256; i++) {
            prefix[i] = -1;
            suffix[i] = (byte) i;
            first[i] = (byte) i;
            length[i] = 1;
        }
        byte[] scratch = new byte[4096];
        int next = 258;
        int codeLength = 9;
        int previous = -1;
        long bitBuffer = 0;
        int bitCount = 0;
        int pos = 0;
        while (!out.full()) {
            while (bitCount < codeLength && pos < data.length) {
                bitBuffer = bitBuffer << 8 | data[pos++] & 0xFF;
                bitCount += 8;
            }
            if (bitCount < codeLength) {
                break;
            }
            int code = (int) (bitBuffer >>> (bitCount - codeLength)) & ((1 << codeLength) - 1);
            bitCount -= codeLength;
            if (code == 256) {
                next = 258;
                codeLength = 9;
                previous = -1;
                continue;
            }
            if (code == 257) {
                break;
            }
            if (previous < 0) {
                if (code > 255) {
                    break;
                }
                out.append(code);
                previous = code;
                continue;
            }
            int firstByte;
            if (code < next) {
                firstByte = first[code] & 0xFF;
                emit(code, prefix, suffix, length, scratch, out);
            } else if (code == next) {
                firstByte = first[previous] & 0xFF;
                emit(previous, prefix, suffix, length, scratch, out);
                out.append(firstByte);
            } else {
                // a code that cannot exist yet: the data is damaged from here on
                break;
            }
            if (next < 4096) {
                prefix[next] = previous;
                suffix[next] = (byte) firstByte;
                first[next] = first[previous];
                length[next] = Math.min(4095, length[previous] + 1);
                next++;
                int threshold = next + early;
                if ((threshold & (threshold - 1)) == 0 && codeLength < 12) {
                    codeLength++;
                }
            }
            previous = code;
        }
        return out.toArray();
    }

    private static void emit(int code, int[] prefix, byte[] suffix, int[] length, byte[] scratch, ByteBuilder out) {
        int n = length[code];
        int c = code;
        for (int i = n - 1; i >= 0 && c >= 0; i--) {
            scratch[i] = suffix[c];
            c = prefix[c];
        }
        out.append(scratch, 0, n);
    }

    // ---------------------------------------------------------------- ASCII filters

    static byte[] ascii85(byte[] data) {
        ByteBuilder out = new ByteBuilder(data.length);
        int start = 0;
        if (data.length >= 2 && data[0] == '<' && data[1] == '~') {
            start = 2;
        }
        long group = 0;
        int count = 0;
        for (int i = start; i < data.length; i++) {
            int c = data[i] & 0xFF;
            if (c == '~') {
                break;
            }
            if (c == 'z' && count == 0) {
                for (int k = 0; k < 4; k++) {
                    out.append(0);
                }
                continue;
            }
            if (c < '!' || c > 'u') {
                continue;
            }
            group = group * 85 + (c - '!');
            if (++count == 5) {
                for (int k = 3; k >= 0; k--) {
                    out.append((int) (group >>> (8 * k)));
                }
                group = 0;
                count = 0;
            }
        }
        if (count > 1) {
            for (int k = count; k < 5; k++) {
                group = group * 85 + 84;
            }
            for (int k = 0; k < count - 1; k++) {
                out.append((int) (group >>> (8 * (3 - k))));
            }
        }
        return out.toArray();
    }

    static byte[] asciiHex(byte[] data) {
        ByteBuilder out = new ByteBuilder(data.length / 2 + 1);
        int high = -1;
        for (byte b : data) {
            if (b == '>') {
                break;
            }
            int value = Lexer.hexValue(b & 0xFF);
            if (value < 0) {
                continue;
            }
            if (high < 0) {
                high = value;
            } else {
                out.append(high * 16 + value);
                high = -1;
            }
        }
        if (high >= 0) {
            out.append(high * 16);
        }
        return out.toArray();
    }

    static byte[] runLength(byte[] data) {
        ByteBuilder out = new ByteBuilder(data.length * 2, MAX_DECODED);
        int pos = 0;
        while (pos < data.length && !out.full()) {
            int n = data[pos++] & 0xFF;
            if (n == 128) {
                break;
            }
            if (n < 128) {
                int count = Math.min(n + 1, data.length - pos);
                out.append(data, pos, count);
                pos += count;
            } else if (pos < data.length) {
                int value = data[pos++] & 0xFF;
                for (int k = 0; k < 257 - n; k++) {
                    out.append(value);
                }
            }
        }
        return out.toArray();
    }
}
