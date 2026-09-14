package cz.nyoncode.stopar.testkit.office;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * An Excel 97-2003 workbook written record by record (BIFF8) into a compound file: shared strings with
 * CONTINUE records, number formats and cell styles, the date system, and cells of every kind the reader
 * knows — LABELSST, LABEL, NUMBER, RK, MULRK, BOOLERR, and FORMULA with its cached value.
 */
public final class Xls {

    /** The style of a cell nobody formatted, as Excel numbers them: 15 default styles come first. */
    public static final int DEFAULT_STYLE = 15;

    private static final int CONTINUE = 0x003C;

    private final List<String> strings = new ArrayList<>();
    private final Map<Integer, String> formats = new LinkedHashMap<>();
    private final List<Integer> styles = new ArrayList<>();
    private final List<Sheet> sheets = new ArrayList<>();
    private boolean date1904;
    private boolean locked;
    private int recordLimit = 8224;

    public Xls() {
        for (int i = 0; i <= DEFAULT_STYLE; i++) {
            styles.add(0);
        }
    }

    /** A workbook with one sheet and one text cell, as the original fixture wrote it with NPOI. */
    public static byte[] of(String sheet, int row, int column, String text) {
        Xls xls = new Xls();
        xls.sheet(sheet).label(row, column, text);
        return xls.build();
    }

    public Sheet sheet(String name) {
        Sheet sheet = new Sheet(name, false);
        sheets.add(sheet);
        return sheet;
    }

    /** A chart sheet: a name and a substream without cells. */
    public Xls chartSheet(String name) {
        sheets.add(new Sheet(name, true));
        return this;
    }

    /** A FORMAT record. */
    public Xls format(int id, String code) {
        formats.put(id, code);
        return this;
    }

    /** An XF record pointing at a number format; returns the style index cells refer to. */
    public int style(int formatId) {
        styles.add(formatId);
        return styles.size() - 1;
    }

    public Xls date1904() {
        date1904 = true;
        return this;
    }

    /** Writes a FILEPASS record: the workbook claims to be encrypted. */
    public Xls locked() {
        locked = true;
        return this;
    }

    /** The most data one record may carry before a CONTINUE; small values force strings across records. */
    public Xls recordLimit(int bytes) {
        recordLimit = bytes;
        return this;
    }

    /** RK for an integer that fits in 30 bits. */
    public static int rkInteger(int value) {
        return (value << 2) | 0x02;
    }

    /** RK for an integer stored as a hundredth: {@code rkCents(1234)} is 12.34. */
    public static int rkCents(int value) {
        return (value << 2) | 0x03;
    }

    /** RK for a double whose low 34 bits are zero. */
    public static int rkDouble(double value) {
        return (int) (Double.doubleToLongBits(value) >>> 32) & ~0x03;
    }

    public byte[] build() {
        return new CompoundFileWriter().stream("Workbook", stream()).build();
    }

    /** Just the workbook stream, without the compound file around it. */
    public byte[] stream() {
        ByteArrayOutputStream globals = new ByteArrayOutputStream();
        record(globals, 0x0809, bof(0x0005));
        if (locked) {
            byte[] filepass = new byte[54];
            Bytes.put16(filepass, 0, 1);
            record(globals, 0x002F, filepass);
        }
        record(globals, 0x0022, new byte[] {(byte) (date1904 ? 1 : 0), 0});
        for (Map.Entry<Integer, String> format : formats.entrySet()) {
            Logical record = new Logical(0x041E);
            ByteArrayOutputStream head = new ByteArrayOutputStream();
            Bytes.u16(head, format.getKey());
            record.atomic(head.toByteArray());
            record.string16(format.getValue());
            record.writeTo(globals);
        }
        for (int format : styles) {
            byte[] xf = new byte[20];
            Bytes.put16(xf, 2, format);
            record(globals, 0x00E0, xf);
        }
        List<Integer> positions = new ArrayList<>();
        for (Sheet sheet : sheets) {
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            Bytes.u32(body, 0);
            Bytes.u8(body, 0);
            Bytes.u8(body, sheet.chart ? 2 : 0);
            boolean wide = isWide(sheet.name);
            Bytes.u8(body, sheet.name.length());
            Bytes.u8(body, wide ? 1 : 0);
            chars(body, sheet.name, wide);
            positions.add(globals.size() + 4);
            record(globals, 0x0085, body.toByteArray());
        }
        if (!strings.isEmpty()) {
            Logical sst = new Logical(0x00FC);
            ByteArrayOutputStream head = new ByteArrayOutputStream();
            Bytes.u32(head, strings.size());
            Bytes.u32(head, strings.size());
            sst.atomic(head.toByteArray());
            for (String text : strings) {
                sst.string16(text);
            }
            sst.writeTo(globals);
        }
        record(globals, 0x000A, new byte[0]);

        byte[] head = globals.toByteArray();
        ByteArrayOutputStream stream = new ByteArrayOutputStream();
        stream.write(head, 0, head.length);
        for (int i = 0; i < sheets.size(); i++) {
            Sheet sheet = sheets.get(i);
            Bytes.put32(head, positions.get(i), stream.size());
            record(stream, 0x0809, bof(sheet.chart ? 0x0020 : 0x0010));
            byte[] cells = sheet.records.toByteArray();
            stream.write(cells, 0, cells.length);
            record(stream, 0x000A, new byte[0]);
        }
        byte[] result = stream.toByteArray();
        System.arraycopy(head, 0, result, 0, head.length);
        return result;
    }

    private static byte[] bof(int kind) {
        byte[] body = new byte[16];
        Bytes.put16(body, 0, 0x0600);
        Bytes.put16(body, 2, kind);
        Bytes.put16(body, 4, 0x0DBB);
        Bytes.put16(body, 6, 0x07CC);
        Bytes.put32(body, 12, 6);
        return body;
    }

    private static void record(ByteArrayOutputStream out, int type, byte[] body) {
        Bytes.u16(out, type);
        Bytes.u16(out, body.length);
        out.write(body, 0, body.length);
    }

    private static boolean isWide(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) > 0xFF) {
                return true;
            }
        }
        return false;
    }

    private static void chars(ByteArrayOutputStream out, String text, boolean wide) {
        for (int i = 0; i < text.length(); i++) {
            if (wide) {
                Bytes.u16(out, text.charAt(i));
            } else {
                Bytes.u8(out, text.charAt(i));
            }
        }
    }

    /** A record that goes on in CONTINUE records once it is full, with the option byte where characters cross over. */
    private final class Logical {
        private final int type;
        private final List<byte[]> parts = new ArrayList<>();
        private ByteArrayOutputStream current = new ByteArrayOutputStream();

        Logical(int type) {
            this.type = type;
        }

        void atomic(byte[] bytes) {
            if (current.size() + bytes.length > recordLimit && current.size() > 0) {
                flush();
            }
            current.write(bytes, 0, bytes.length);
        }

        /** A string with a 16-bit length and an option byte. */
        void string16(String text) {
            boolean wide = isWide(text);
            ByteArrayOutputStream head = new ByteArrayOutputStream();
            Bytes.u16(head, text.length());
            Bytes.u8(head, wide ? 1 : 0);
            atomic(head.toByteArray());
            int width = wide ? 2 : 1;
            for (int i = 0; i < text.length(); i++) {
                if (current.size() + width > recordLimit) {
                    flush();
                    Bytes.u8(current, wide ? 1 : 0);
                }
                if (wide) {
                    Bytes.u16(current, text.charAt(i));
                } else {
                    Bytes.u8(current, text.charAt(i));
                }
            }
        }

        private void flush() {
            parts.add(current.toByteArray());
            current = new ByteArrayOutputStream();
        }

        void writeTo(ByteArrayOutputStream out) {
            flush();
            for (int i = 0; i < parts.size(); i++) {
                record(out, i == 0 ? type : CONTINUE, parts.get(i));
            }
        }
    }

    /** The cells of one sheet, written in the order they are added. */
    public final class Sheet {
        private final String name;
        private final boolean chart;
        private final ByteArrayOutputStream records = new ByteArrayOutputStream();

        private Sheet(String name, boolean chart) {
            this.name = name;
            this.chart = chart;
        }

        private byte[] cell(int row, int column, int style, int extra) {
            byte[] body = new byte[6 + extra];
            Bytes.put16(body, 0, row);
            Bytes.put16(body, 2, column);
            Bytes.put16(body, 4, style);
            return body;
        }

        /** Text through the shared string table (LABELSST). */
        public Sheet label(int row, int column, String text) {
            int index = strings.indexOf(text);
            if (index < 0) {
                strings.add(text);
                index = strings.size() - 1;
            }
            byte[] body = cell(row, column, DEFAULT_STYLE, 4);
            Bytes.put32(body, 6, index);
            record(records, 0x00FD, body);
            return this;
        }

        /** Text in the cell record itself (LABEL). */
        public Sheet inlineLabel(int row, int column, String text) {
            Logical label = new Logical(0x0204);
            label.atomic(cell(row, column, DEFAULT_STYLE, 0));
            label.string16(text);
            label.writeTo(records);
            return this;
        }

        public Sheet number(int row, int column, double value) {
            return number(row, column, value, DEFAULT_STYLE);
        }

        public Sheet number(int row, int column, double value, int style) {
            byte[] body = cell(row, column, style, 8);
            Bytes.put32(body, 6, (int) Double.doubleToLongBits(value));
            Bytes.put32(body, 10, (int) (Double.doubleToLongBits(value) >>> 32));
            record(records, 0x0203, body);
            return this;
        }

        /** An RK record with the raw RK value; see {@link Xls#rkInteger} and friends. */
        public Sheet rk(int row, int column, int rk, int style) {
            byte[] body = cell(row, column, style, 4);
            Bytes.put32(body, 6, rk);
            record(records, 0x027E, body);
            return this;
        }

        /** A MULRK record: RK values in adjacent columns, all in the default style. */
        public Sheet mulrk(int row, int firstColumn, int... rks) {
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            Bytes.u16(body, row);
            Bytes.u16(body, firstColumn);
            for (int rk : rks) {
                Bytes.u16(body, DEFAULT_STYLE);
                Bytes.u32(body, rk);
            }
            Bytes.u16(body, firstColumn + rks.length - 1);
            record(records, 0x00BD, body.toByteArray());
            return this;
        }

        public Sheet bool(int row, int column, boolean value) {
            byte[] body = cell(row, column, DEFAULT_STYLE, 2);
            body[6] = (byte) (value ? 1 : 0);
            record(records, 0x0205, body);
            return this;
        }

        /** An error cell: 0x07 is #DIV/0!, 0x2A is #N/A. */
        public Sheet error(int row, int column, int code) {
            byte[] body = cell(row, column, DEFAULT_STYLE, 2);
            body[6] = (byte) code;
            body[7] = 1;
            record(records, 0x0205, body);
            return this;
        }

        /** A formula (A1+B1) whose cached value is a number. */
        public Sheet formula(int row, int column, double cached, int style) {
            byte[] value = new byte[8];
            long bits = Double.doubleToLongBits(cached);
            Bytes.put32(value, 0, (int) bits);
            Bytes.put32(value, 4, (int) (bits >>> 32));
            formulaRecord(row, column, style, value);
            return this;
        }

        /** A formula whose cached value is text, which follows in a STRING record. */
        public Sheet formulaText(int row, int column, String cached) {
            formulaRecord(row, column, DEFAULT_STYLE, special(0, 0));
            Logical string = new Logical(0x0207);
            string.string16(cached);
            string.writeTo(records);
            return this;
        }

        public Sheet formulaBool(int row, int column, boolean cached) {
            formulaRecord(row, column, DEFAULT_STYLE, special(1, cached ? 1 : 0));
            return this;
        }

        public Sheet formulaError(int row, int column, int code) {
            formulaRecord(row, column, DEFAULT_STYLE, special(2, code));
            return this;
        }

        private byte[] special(int kind, int value) {
            byte[] bytes = new byte[8];
            bytes[0] = (byte) kind;
            bytes[2] = (byte) value;
            bytes[6] = (byte) 0xFF;
            bytes[7] = (byte) 0xFF;
            return bytes;
        }

        private void formulaRecord(int row, int column, int style, byte[] value) {
            // ptgRef A1, ptgRef B1, ptgAdd
            byte[] rgce = {0x24, 0, 0, 0, (byte) 0xC0, 0x24, 0, 0, 1, (byte) 0xC0, 0x03};
            byte[] body = cell(row, column, style, 8 + 2 + 4 + 2 + rgce.length);
            System.arraycopy(value, 0, body, 6, 8);
            Bytes.put16(body, 20, rgce.length);
            System.arraycopy(rgce, 0, body, 22, rgce.length);
            record(records, 0x0006, body);
        }

        /** Any record, as it is. */
        public Sheet raw(int type, byte[] body) {
            record(records, type, body);
            return this;
        }

        public Xls workbook() {
            return Xls.this;
        }
    }
}
