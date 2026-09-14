package cz.nyoncode.stopar.formats.xls;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;
import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.extract.ExtractionFailedException;
import cz.nyoncode.stopar.core.io.LittleEndian;
import cz.nyoncode.stopar.core.io.RandomInput;
import cz.nyoncode.stopar.formats.cellformat.BuiltinFormats;
import cz.nyoncode.stopar.formats.cellformat.CellFormatter;
import cz.nyoncode.stopar.formats.cellformat.Czech;
import cz.nyoncode.stopar.formats.cfb.CompoundFile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The records of an Excel 97-2003 workbook stream (BIFF8): the globals — sheet names, shared strings,
 * number formats, cell styles, the date system — and where each sheet's records lie. Cell values are read
 * a sheet at a time.
 */
@NotThreadSafe
final class BiffWorkbook {

    static final String LOCKED = "Sešit Excelu je chráněný heslem.";

    private static final int BOF = 0x0809;
    private static final int EOF = 0x000A;
    private static final int FILEPASS = 0x002F;
    private static final int BOUNDSHEET = 0x0085;
    private static final int SST = 0x00FC;
    private static final int FORMAT = 0x041E;
    private static final int XF = 0x00E0;
    private static final int DATEMODE = 0x0022;

    private static final int LABELSST = 0x00FD;
    private static final int LABEL = 0x0204;
    private static final int RSTRING = 0x00D6;
    private static final int NUMBER = 0x0203;
    private static final int RK = 0x027E;
    private static final int MULRK = 0x00BD;
    private static final int BOOLERR = 0x0205;
    private static final int FORMULA = 0x0006;
    private static final int STRING = 0x0207;

    private static final int BIFF8 = 0x0600;
    private static final int GLOBALS = 0x0005;
    private static final int WORKSHEET = 0x0010;

    private static final int STREAM_LIMIT = Integer.MAX_VALUE - 8;

    private final byte[] data;
    private final List<String> strings = new ArrayList<>();
    private final Map<Integer, String> formats = new HashMap<>();
    private final List<Integer> styles = new ArrayList<>();
    private final List<Sheet> sheets = new ArrayList<>();
    private boolean date1904;

    /** One worksheet: its name and the range of its records in the stream. */
    static final class Sheet {
        final String name;
        final int start;
        final int end;

        Sheet(String name, int start, int end) {
            this.name = name;
            this.start = start;
            this.end = end;
        }
    }

    /** One cell as the sheet shows it. */
    static final class Cell {
        final int row;
        final int column;
        final String text;

        Cell(int row, int column, String text) {
            this.row = row;
            this.column = column;
            this.text = text;
        }
    }

    private BiffWorkbook(byte[] data) {
        this.data = data;
    }

    /**
     * Reads the globals and finds every worksheet. The whole record structure is walked here, so a
     * truncated or garbled stream fails before a single block has been handed out.
     *
     * @throws ExtractionFailedException when the workbook is locked with a password
     * @throws IOException               when it is damaged or not BIFF8
     */
    static BiffWorkbook open(RandomInput input) throws IOException {
        CompoundFile file = CompoundFile.open(input);
        CompoundFile.Entry entry = file.find("Workbook");
        if (entry == null || !entry.isStream()) {
            entry = file.find("Book");
        }
        if (entry == null || !entry.isStream()) {
            throw new IOException("No workbook stream");
        }
        BiffWorkbook workbook = new BiffWorkbook(file.read(entry, STREAM_LIMIT));
        workbook.readGlobals();
        return workbook;
    }

    boolean date1904() {
        return date1904;
    }

    List<Sheet> sheets() {
        return sheets;
    }

    private int type(int at) {
        return LittleEndian.u16(data, at);
    }

    private int length(int at) throws IOException {
        if (at + 4 > data.length) {
            throw new IOException("Record header past the end of the stream");
        }
        int length = LittleEndian.u16(data, at + 2);
        if (at + 4 + length > data.length) {
            throw new IOException("Record runs past the end of the stream");
        }
        return length;
    }

    private void readGlobals() throws IOException {
        int at = 0;
        if (length(at) < 4 || type(at) != BOF || LittleEndian.u16(data, 4) != BIFF8 || LittleEndian.u16(data, 6) != GLOBALS) {
            throw new IOException("Not a BIFF8 workbook");
        }
        List<String> names = new ArrayList<>();
        List<Integer> kinds = new ArrayList<>();
        boolean ended = false;
        at += 4 + length(at);
        while (at + 4 <= data.length) {
            int type = type(at);
            int length = length(at);
            int body = at + 4;
            switch (type) {
                case FILEPASS:
                    throw ExtractionFailedException.locked(LOCKED);
                case BOUNDSHEET: {
                    Continued record = Continued.at(data, at);
                    record.skip(4);
                    record.u8();
                    kinds.add(record.u8());
                    int chars = record.u8();
                    boolean wide = (record.u8() & 0x01) != 0;
                    names.add(record.characters(chars, wide));
                    break;
                }
                case SST:
                    readStrings(Continued.at(data, at));
                    break;
                case FORMAT: {
                    Continued record = Continued.at(data, at);
                    int id = record.u16();
                    int chars = record.u16();
                    boolean wide = (record.u8() & 0x01) != 0;
                    formats.put(id, record.characters(chars, wide));
                    break;
                }
                case XF:
                    if (length >= 4) {
                        styles.add(LittleEndian.u16(data, body + 2));
                    }
                    break;
                case DATEMODE:
                    if (length >= 2) {
                        date1904 = LittleEndian.u16(data, body) != 0;
                    }
                    break;
                default:
                    break;
            }
            at += 4 + length;
            if (type == EOF) {
                ended = true;
                break;
            }
        }
        if (!ended) {
            throw new IOException("Workbook globals without an end");
        }

        // The sheets follow one after another, in the order of their names. Charts embedded in a sheet are
        // substreams of their own inside it, hence the depth.
        int index = 0;
        while (at + 4 <= data.length && type(at) == BOF) {
            int start = at;
            int kind = length(at) >= 4 ? LittleEndian.u16(data, at + 6) : 0;
            int depth = 0;
            int end = -1;
            while (at + 4 <= data.length) {
                int type = type(at);
                at += 4 + length(at);
                if (type == BOF) {
                    depth++;
                } else if (type == EOF && --depth == 0) {
                    end = at;
                    break;
                }
            }
            if (end < 0) {
                throw new IOException("Sheet without an end");
            }
            if (index < names.size() && kinds.get(index) == 0 && kind == WORKSHEET) {
                sheets.add(new Sheet(names.get(index), start, end));
            }
            index++;
        }
        if (index < names.size()) {
            throw new IOException("Fewer sheets than sheet names");
        }
    }

    private void readStrings(Continued record) throws IOException {
        record.i32();
        long unique = record.i32() & 0xFFFFFFFFL;
        for (long i = 0; i < unique && !record.atEnd(); i++) {
            int chars = record.u16();
            int options = record.u8();
            int runs = (options & 0x08) != 0 ? record.u16() : 0;
            long extension = (options & 0x04) != 0 ? record.i32() & 0xFFFFFFFFL : 0;
            strings.add(record.characters(chars, (options & 0x01) != 0));
            record.skip(runs * 4L);
            record.skip(extension);
        }
    }

    /**
     * Every cell of a sheet with something in it, rows ascending and cells in a row by column. When a cell
     * turns up twice, the later record wins, as it did in the original reader.
     */
    List<Cell> cells(Sheet sheet, CellFormatter formatter) throws IOException {
        CellList cells = new CellList();
        int at = sheet.start;
        int depth = 0;
        long pendingKey = -1;

        while (at < sheet.end) {
            int type = type(at);
            int length = length(at);
            int body = at + 4;
            if (type == BOF) {
                depth++;
            } else if (type == EOF) {
                depth--;
            }
            if (depth != 1) {
                at += 4 + length;
                continue;
            }
            switch (type) {
                case LABELSST: {
                    need(length, 10);
                    long index = LittleEndian.u32(data, body + 6);
                    if (index < strings.size()) {
                        cells.put(row(body), column(body), strings.get((int) index));
                    }
                    pendingKey = -1;
                    break;
                }
                case LABEL:
                case RSTRING: {
                    Continued record = Continued.at(data, at);
                    record.skip(6);
                    int chars = record.u16();
                    boolean wide = (record.u8() & 0x01) != 0;
                    cells.put(row(body), column(body), record.characters(chars, wide));
                    pendingKey = -1;
                    break;
                }
                case NUMBER:
                    need(length, 14);
                    cells.put(row(body), column(body), number(LittleEndian.f64(data, body + 6), style(body), formatter));
                    pendingKey = -1;
                    break;
                case RK:
                    need(length, 10);
                    cells.put(row(body), column(body), number(rk(LittleEndian.i32(data, body + 6)), style(body), formatter));
                    pendingKey = -1;
                    break;
                case MULRK: {
                    need(length, 6);
                    int row = row(body);
                    int column = column(body);
                    for (int p = body + 4; p + 6 <= body + length - 2; p += 6) {
                        cells.put(row, column++, number(rk(LittleEndian.i32(data, p + 2)), LittleEndian.u16(data, p), formatter));
                    }
                    pendingKey = -1;
                    break;
                }
                case BOOLERR:
                    need(length, 8);
                    cells.put(row(body), column(body), LittleEndian.u8(data, body + 7) != 0
                            ? error(LittleEndian.u8(data, body + 6))
                            : LittleEndian.u8(data, body + 6) != 0 ? "TRUE" : "FALSE");
                    pendingKey = -1;
                    break;
                case FORMULA:
                    need(length, 20);
                    pendingKey = -1;
                    // Only the value the formula last came to; the formula itself is not read.
                    if (LittleEndian.u16(data, body + 12) != 0xFFFF) {
                        cells.put(row(body), column(body), number(LittleEndian.f64(data, body + 6), style(body), formatter));
                    } else {
                        int kind = LittleEndian.u8(data, body + 6);
                        int value = LittleEndian.u8(data, body + 8);
                        if (kind == 0) {
                            pendingKey = CellList.key(row(body), column(body));
                        } else if (kind == 1) {
                            cells.put(row(body), column(body), value != 0 ? "TRUE" : "FALSE");
                        } else if (kind == 2) {
                            cells.put(row(body), column(body), error(value));
                        }
                    }
                    break;
                case STRING:
                    if (pendingKey >= 0) {
                        Continued record = Continued.at(data, at);
                        int chars = record.u16();
                        boolean wide = (record.u8() & 0x01) != 0;
                        cells.put(CellList.row(pendingKey), CellList.column(pendingKey), record.characters(chars, wide));
                        pendingKey = -1;
                    }
                    break;
                default:
                    break;
            }
            at += 4 + length;
        }
        return cells.sorted();
    }

    private static void need(int length, int minimum) throws IOException {
        if (length < minimum) {
            throw new IOException("Cell record too short");
        }
    }

    private int row(int body) {
        return LittleEndian.u16(data, body);
    }

    private int column(int body) {
        return LittleEndian.u16(data, body + 2);
    }

    private int style(int body) {
        return LittleEndian.u16(data, body + 4);
    }

    /** An RK number: 30 bits of an integer or of the top of a double, optionally divided by a hundred. */
    static double rk(int rk) {
        double value;
        if ((rk & 0x02) != 0) {
            value = rk >> 2;
        } else {
            value = Double.longBitsToDouble((rk & 0xFFFFFFFCL) << 32);
        }
        return (rk & 0x01) != 0 ? value / 100 : value;
    }

    /**
     * What a numeric cell shows. Format ids 14 to 17 and 22 mean "whatever short date this machine uses";
     * left to the built-in table, 12 January would come out as "1.12.26", which is a different day.
     */
    private String number(double value, int style, CellFormatter formatter) {
        int formatId = style < styles.size() ? styles.get(style) : 0;
        String pattern = Czech.datePatternFor(formatId);
        if (pattern != null) {
            String shown = formatter.format(value, formatId, pattern);
            if (!shown.isEmpty()) {
                return shown;
            }
        }
        @Nullable String code = formats.get(formatId);
        if (code == null) {
            code = BuiltinFormats.get(formatId);
        }
        return formatter.format(value, formatId, code);
    }

    private static String error(int code) {
        switch (code) {
            case 0x00:
                return "#NULL!";
            case 0x07:
                return "#DIV/0!";
            case 0x0F:
                return "#VALUE!";
            case 0x17:
                return "#REF!";
            case 0x1D:
                return "#NAME?";
            case 0x24:
                return "#NUM!";
            case 0x2A:
                return "#N/A";
            case 0x2B:
                return "#GETTING_DATA";
            default:
                return "";
        }
    }
}
