package cz.nyoncode.stopar.core.extract;

import cz.nyoncode.stopar.core.io.RandomInput;
import cz.nyoncode.stopar.core.util.Chars;
import cz.nyoncode.stopar.core.util.Charsets;
import cz.nyoncode.stopar.core.util.Texts;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/**
 * The last resort: decodes the raw bytes twice — as CP1250 and as UTF-16LE — and replaces control
 * characters with spaces. Crude, but it reliably digs text out of .ppt and .msg, and it is what a
 * damaged .doc or .xls falls back to.
 */
final class BinaryScan {

    static final String LOCATION = "Hrubé prohledání";
    static final String LOCATION_WIDE = "Hrubé prohledání (jiné kódování)";

    private static final int LIMIT = 24 * 1024 * 1024;

    /**
     * How much of the file is turned into text at a time. Slice boundaries are even so a UTF-16 pair
     * is never cut in half.
     */
    private static final int SLICE = 256 * 1024;

    private BinaryScan() {
    }

    static void scan(RandomInput input, BlockSink sink) throws IOException {
        byte[] bytes = input.readAll(LIMIT);
        slices(bytes, Charsets.ANSI, LOCATION, sink);
        slices(bytes, StandardCharsets.UTF_16LE, LOCATION_WIDE, sink);
    }

    private static void slices(byte[] bytes, Charset charset, String label, BlockSink sink) {
        for (int offset = 0; offset < bytes.length; offset += SLICE) {
            int length = Math.min(SLICE, bytes.length - offset);
            String text = sanitise(new String(bytes, offset, length, charset));
            if (Texts.hasText(text)) {
                sink.accept(label, text);
            }
        }
    }

    private static String sanitise(String text) {
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            sb.append(Chars.isControl(c) || c == '\uFFFD' || Chars.isNoncharacter(c) ? ' ' : c);
        }
        return sb.toString();
    }
}
