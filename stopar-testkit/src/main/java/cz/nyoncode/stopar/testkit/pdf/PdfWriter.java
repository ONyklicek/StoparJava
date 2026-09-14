package cz.nyoncode.stopar.testkit.pdf;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.Deflater;

/**
 * Writes numbered PDF objects into a file with correct offsets: a classic cross-reference table, or
 * a cross-reference stream with the dictionaries packed into an object stream. Optionally
 * encrypted. Object bodies are PDF syntax as text; when a document is encrypted they must not hold
 * strings, since only stream data is encrypted here.
 */
public final class PdfWriter {

    /** How the cross-reference information is written. */
    public enum Xref {
        /** {@code xref} table and {@code trailer}. */
        TABLE,
        /** A cross-reference stream (with a PNG predictor) and an object stream for the dictionaries. */
        STREAM
    }

    private static final class Obj {
        final String body;
        final byte[] data;

        Obj(String body, byte[] data) {
            this.body = body;
            this.data = data;
        }
    }

    private final Map<Integer, Obj> objects = new TreeMap<>();
    private int next = 1;
    private Xref xref = Xref.TABLE;
    private PdfEncryption encryption;
    private String junk = "";
    private final byte[] id = {1, 35, 69, 103, (byte) 137, (byte) 171, (byte) 205, (byte) 239,
            16, 50, 84, 118, (byte) 152, (byte) 186, (byte) 220, (byte) 254};

    private long startxref;
    private int size;

    public PdfWriter xref(Xref style) {
        this.xref = style;
        return this;
    }

    public PdfWriter encryption(PdfEncryption value) {
        this.encryption = value;
        return this;
    }

    /** Bytes written before the {@code %PDF} header, which some mail gateways add. */
    public PdfWriter junkBeforeHeader(String text) {
        this.junk = text;
        return this;
    }

    public int reserve() {
        return next++;
    }

    public int add(String body) {
        int number = reserve();
        set(number, body);
        return number;
    }

    public void set(int number, String body) {
        objects.put(number, new Obj(body, null));
    }

    /**
     * A stream object.
     *
     * @param dict     entries of its dictionary without /Length (and without /Filter when compressed)
     * @param compress whether to Flate-compress the data
     */
    public int addStream(String dict, byte[] data, boolean compress) {
        int number = reserve();
        setStream(number, dict, data, compress);
        return number;
    }

    public void setStream(int number, String dict, byte[] data, boolean compress) {
        if (compress) {
            objects.put(number, new Obj(dict + "/Filter/FlateDecode", deflate(data)));
        } else {
            objects.put(number, new Obj(dict, data));
        }
    }

    /** The offset of the last cross-reference section, for an incremental update. */
    public long startxref() {
        return startxref;
    }

    /** The /Size of the written document. */
    public int size() {
        return size;
    }

    public byte[] build(int catalog) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        write(out, junk);
        write(out, "%PDF-1.7\n");
        out.write(0x25);
        out.write(0xE2);
        out.write(0xE3);
        out.write(0xCF);
        out.write(0xD3);
        out.write('\n');

        int encryptObject = -1;
        if (encryption != null) {
            encryption.init(id);
            encryptObject = reserve();
            set(encryptObject, encryption.dictionary());
        }
        String idArray = "[" + PdfEncryption.hex(id) + PdfEncryption.hex(id) + "]";
        String encryptEntry = encryptObject > 0 ? "/Encrypt " + encryptObject + " 0 R" : "";

        if (xref == Xref.TABLE) {
            size = next;
            long[] offsets = new long[size];
            for (Map.Entry<Integer, Obj> entry : objects.entrySet()) {
                offsets[entry.getKey()] = out.size();
                writeObject(out, entry.getKey(), entry.getValue(), entry.getKey() != encryptObject);
            }
            startxref = out.size();
            StringBuilder table = new StringBuilder("xref\n0 " + size + "\n0000000000 65535 f\r\n");
            for (int n = 1; n < size; n++) {
                table.append(offsets[n] == 0 ? "0000000000 00000 f\r\n" : String.format("%010d 00000 n\r\n", offsets[n]));
            }
            table.append("trailer\n<</Size ").append(size).append("/Root ").append(catalog).append(" 0 R")
                    .append(encryptEntry).append("/ID ").append(idArray).append(">>\nstartxref\n")
                    .append(startxref).append("\n%%EOF\n");
            write(out, table.toString());
            return out.toByteArray();
        }

        // dictionaries into one object stream; streams and the encryption dictionary stay direct
        List<Integer> packed = new ArrayList<>();
        StringBuilder header = new StringBuilder();
        StringBuilder bodies = new StringBuilder();
        for (Map.Entry<Integer, Obj> entry : objects.entrySet()) {
            if (entry.getValue().data == null && entry.getKey() != encryptObject) {
                packed.add(entry.getKey());
                header.append(entry.getKey()).append(' ').append(bodies.length()).append(' ');
                bodies.append(entry.getValue().body).append('\n');
            }
        }
        int objectStream = reserve();
        byte[] streamData = (header.toString() + bodies).getBytes(StandardCharsets.ISO_8859_1);
        setStream(objectStream, "/Type/ObjStm/N " + packed.size() + "/First " + header.length(), streamData, true);
        int xrefNumber = reserve();
        size = next;
        long[] offsets = new long[size];
        for (Map.Entry<Integer, Obj> entry : objects.entrySet()) {
            if (packed.contains(entry.getKey())) {
                continue;
            }
            offsets[entry.getKey()] = out.size();
            writeObject(out, entry.getKey(), entry.getValue(), entry.getKey() != encryptObject);
        }
        startxref = out.size();
        offsets[xrefNumber] = startxref;
        int columns = 1 + 4 + 2;
        byte[] rows = new byte[size * columns];
        for (int n = 0; n < size; n++) {
            int at = n * columns;
            int index = packed.indexOf(n);
            if (n == 0) {
                rows[at] = 0;
                rows[at + 5] = (byte) 0xFF;
                rows[at + 6] = (byte) 0xFF;
            } else if (index >= 0) {
                rows[at] = 2;
                putInt(rows, at + 1, objectStream);
                rows[at + 5] = (byte) (index >> 8);
                rows[at + 6] = (byte) index;
            } else {
                rows[at] = 1;
                putInt(rows, at + 1, (int) offsets[n]);
            }
        }
        byte[] predicted = pngUp(rows, columns);
        byte[] compressed = deflate(predicted);
        write(out, xrefNumber + " 0 obj\n<</Type/XRef/Size " + size + "/W[1 4 2]/Root " + catalog + " 0 R"
                + encryptEntry + "/ID " + idArray + "/Filter/FlateDecode/DecodeParms<</Predictor 12/Columns "
                + columns + ">>/Length " + compressed.length + ">>\nstream\n");
        out.write(compressed, 0, compressed.length);
        write(out, "\nendstream\nendobj\nstartxref\n" + startxref + "\n%%EOF\n");
        return out.toByteArray();
    }

    private void writeObject(ByteArrayOutputStream out, int number, Obj obj, boolean mayEncrypt) {
        write(out, number + " 0 obj\n");
        if (obj.data == null) {
            write(out, obj.body);
        } else {
            byte[] data = obj.data;
            boolean plainMetadata = obj.body.contains("/Type/Metadata") && !encryptsMetadata();
            if (encryption != null && mayEncrypt && !plainMetadata) {
                data = encryption.encrypt(number, 0, data);
            }
            write(out, "<<" + obj.body + "/Length " + data.length + ">>\nstream\n");
            out.write(data, 0, data.length);
            write(out, "\nendstream");
        }
        write(out, "\nendobj\n");
    }

    private boolean encryptsMetadata() {
        return encryption == null || encryption.encryptsMetadata();
    }

    private static void putInt(byte[] rows, int at, int value) {
        rows[at] = (byte) (value >> 24);
        rows[at + 1] = (byte) (value >> 16);
        rows[at + 2] = (byte) (value >> 8);
        rows[at + 3] = (byte) value;
    }

    /** PNG "Up" prediction row by row, the way Acrobat writes cross-reference streams. */
    private static byte[] pngUp(byte[] rows, int columns) {
        int count = rows.length / columns;
        byte[] out = new byte[count * (columns + 1)];
        for (int r = 0; r < count; r++) {
            out[r * (columns + 1)] = 2;
            for (int c = 0; c < columns; c++) {
                int above = r == 0 ? 0 : rows[(r - 1) * columns + c];
                out[r * (columns + 1) + 1 + c] = (byte) (rows[r * columns + c] - above);
            }
        }
        return out;
    }

    public static byte[] deflate(byte[] data) {
        Deflater deflater = new Deflater();
        try {
            deflater.setInput(data);
            deflater.finish();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            while (!deflater.finished()) {
                int n = deflater.deflate(chunk);
                out.write(chunk, 0, n);
            }
            return out.toByteArray();
        } finally {
            deflater.end();
        }
    }

    static void write(ByteArrayOutputStream out, String text) {
        byte[] bytes = text.getBytes(StandardCharsets.ISO_8859_1);
        out.write(bytes, 0, bytes.length);
    }
}
