package cz.nyoncode.stopar.testkit.office;

import java.io.ByteArrayOutputStream;

/** Little-endian writing, and XML escaping, for the document builders. */
final class Bytes {

    private Bytes() {
    }

    static void u8(ByteArrayOutputStream out, int value) {
        out.write(value & 0xFF);
    }

    static void u16(ByteArrayOutputStream out, int value) {
        out.write(value & 0xFF);
        out.write((value >>> 8) & 0xFF);
    }

    static void u32(ByteArrayOutputStream out, int value) {
        u16(out, value);
        u16(out, value >>> 16);
    }

    static void f64(ByteArrayOutputStream out, double value) {
        long bits = Double.doubleToLongBits(value);
        u32(out, (int) bits);
        u32(out, (int) (bits >>> 32));
    }

    static void put16(byte[] target, int offset, int value) {
        target[offset] = (byte) value;
        target[offset + 1] = (byte) (value >>> 8);
    }

    static void put32(byte[] target, int offset, int value) {
        put16(target, offset, value);
        put16(target, offset + 2, value >>> 16);
    }

    static String xml(String text) {
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '<':
                    sb.append("&lt;");
                    break;
                case '>':
                    sb.append("&gt;");
                    break;
                case '&':
                    sb.append("&amp;");
                    break;
                case '"':
                    sb.append("&quot;");
                    break;
                default:
                    sb.append(c);
                    break;
            }
        }
        return sb.toString();
    }
}
