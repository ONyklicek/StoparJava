package cz.nyoncode.stopar.core.io;

/** Little-endian reads out of byte arrays, bounds checked by the array itself. */
public final class LittleEndian {

    private LittleEndian() {
    }

    public static int u8(byte[] data, int offset) {
        return data[offset] & 0xFF;
    }

    public static int u16(byte[] data, int offset) {
        return (data[offset] & 0xFF) | ((data[offset + 1] & 0xFF) << 8);
    }

    public static int i16(byte[] data, int offset) {
        return (short) u16(data, offset);
    }

    public static int i32(byte[] data, int offset) {
        return (data[offset] & 0xFF) | ((data[offset + 1] & 0xFF) << 8)
                | ((data[offset + 2] & 0xFF) << 16) | ((data[offset + 3] & 0xFF) << 24);
    }

    public static long u32(byte[] data, int offset) {
        return i32(data, offset) & 0xFFFFFFFFL;
    }

    public static long i64(byte[] data, int offset) {
        return u32(data, offset) | ((long) i32(data, offset + 4) << 32);
    }

    public static double f64(byte[] data, int offset) {
        return Double.longBitsToDouble(i64(data, offset));
    }
}
