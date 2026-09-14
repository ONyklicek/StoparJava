package cz.nyoncode.stopar.export.xlsx;

import cz.nyoncode.stopar.core.annotation.ThreadSafe;
import cz.nyoncode.stopar.core.export.ExportTable;
import cz.nyoncode.stopar.core.export.ResultWriter;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * The results as an Excel workbook: one sheet "Nálezy", a bold header row frozen in place, every
 * value a string, and columns as wide as their text up to a cap.
 *
 * <p>Written straight as SpreadsheetML into a ZIP — a workbook of one sheet needs six small parts,
 * and no library is needed for that. Cells are inline strings, which Excel never evaluates, so a
 * value that starts with "=" stays text.
 */
@ThreadSafe
public final class XlsxResultWriter implements ResultWriter {

    /** Excel refuses cells longer than 32 767 characters; the original cut at 32 000. */
    static final int CELL_LIMIT = 32_000;

    /** Fixed time stamp for the parts, so identical results give identical files. */
    private static final long ENTRY_TIME = 1767225600000L;

    @Override
    public String id() {
        return "xlsx";
    }

    @Override
    public String extension() {
        return ".xlsx";
    }

    @Override
    public String description() {
        return "Sešit Excelu";
    }

    @Override
    public void write(ExportTable table, OutputStream out) throws IOException {
        ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8);
        part(zip, "[Content_Types].xml", CONTENT_TYPES);
        part(zip, "_rels/.rels", ROOT_RELS);
        part(zip, "xl/workbook.xml", WORKBOOK);
        part(zip, "xl/_rels/workbook.xml.rels", WORKBOOK_RELS);
        part(zip, "xl/styles.xml", STYLES);

        zip.putNextEntry(entry("xl/worksheets/sheet1.xml"));
        Writer writer = new BufferedWriter(new OutputStreamWriter(zip, StandardCharsets.UTF_8), 65536);
        sheet(table, writer);
        writer.flush();
        zip.closeEntry();
        zip.finish();
    }

    private static void sheet(ExportTable table, Writer w) throws IOException {
        List<String> headers = table.headers();

        // Widths are worked out from how long the text is. Measuring with a real font is what made the
        // original's first version take minutes on forty thousand rows; counting characters gets to a
        // column wide enough to read for nothing.
        int[] widest = new int[headers.size()];
        for (int i = 0; i < headers.size(); i++) {
            widest[i] = headers.get(i).length();
        }
        for (List<String> row : table.rows()) {
            for (int i = 0; i < row.size() && i < widest.length; i++) {
                widest[i] = Math.max(widest[i], Math.min(CELL_LIMIT, row.get(i).length()));
            }
        }

        w.write("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n");
        w.write("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">");
        w.write("<sheetViews><sheetView workbookViewId=\"0\"><pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/>");
        w.write("<selection pane=\"bottomLeft\"/></sheetView></sheetViews>");
        w.write("<sheetFormatPr defaultRowHeight=\"15\"/>");
        if (headers.size() > 0) {
            w.write("<cols>");
            for (int i = 0; i < headers.size(); i++) {
                int width = Math.min(widest[i] + 3, 60);
                w.write("<col min=\"" + (i + 1) + "\" max=\"" + (i + 1) + "\" width=\"" + width + "\" customWidth=\"1\"/>");
            }
            w.write("</cols>");
        }
        w.write("<sheetData>");
        row(w, 1, headers, 1);
        int number = 2;
        for (List<String> row : table.rows()) {
            row(w, number++, row, 0);
        }
        w.write("</sheetData></worksheet>");
    }

    private static void row(Writer w, int number, List<String> values, int style) throws IOException {
        w.write("<row r=\"" + number + "\">");
        for (int i = 0; i < values.size(); i++) {
            String text = values.get(i);
            if (text.length() > CELL_LIMIT) {
                text = text.substring(0, CELL_LIMIT);
            }
            w.write("<c r=\"");
            w.write(column(i));
            w.write(Integer.toString(number));
            w.write('"');
            if (style != 0) {
                w.write(" s=\"" + style + "\"");
            }
            w.write(" t=\"inlineStr\"><is><t xml:space=\"preserve\">");
            escape(w, text);
            w.write("</t></is></c>");
        }
        w.write("</row>");
    }

    /**
     * XML escaping plus what the cell text type needs: characters XML 1.0 cannot carry are written as
     * {@code _xHHHH_}, and a literal {@code _xHHHH_} in the text gets its underscore escaped so Excel
     * does not decode it.
     */
    static void escape(Writer w, String text) throws IOException {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '&':
                    w.write("&amp;");
                    break;
                case '<':
                    w.write("&lt;");
                    break;
                case '>':
                    w.write("&gt;");
                    break;
                case '_':
                    if (isEscapeSequence(text, i)) {
                        w.write("_x005F_");
                    } else {
                        w.write('_');
                    }
                    break;
                default:
                    if ((c < 0x20 && c != '\t' && c != '\n' && c != '\r') || c == 0xFFFE || c == 0xFFFF) {
                        w.write(String.format("_x%04X_", (int) c));
                    } else if (Character.isHighSurrogate(c) && (i + 1 >= text.length() || !Character.isLowSurrogate(text.charAt(i + 1)))) {
                        w.write("_xFFFD_");
                    } else if (Character.isLowSurrogate(c) && (i == 0 || !Character.isHighSurrogate(text.charAt(i - 1)))) {
                        w.write("_xFFFD_");
                    } else {
                        w.write(c);
                    }
            }
        }
    }

    private static boolean isEscapeSequence(String text, int i) {
        if (i + 7 > text.length() || text.charAt(i + 1) != 'x' || text.charAt(i + 6) != '_') {
            return false;
        }
        for (int k = i + 2; k < i + 6; k++) {
            if (Character.digit(text.charAt(k), 16) < 0) {
                return false;
            }
        }
        return true;
    }

    /** Zero-based column index to letters: 0 → A, 26 → AA. */
    static String column(int index) {
        StringBuilder sb = new StringBuilder(3);
        int n = index + 1;
        while (n > 0) {
            int rem = (n - 1) % 26;
            sb.append((char) ('A' + rem));
            n = (n - 1) / 26;
        }
        return sb.reverse().toString();
    }

    private static ZipEntry entry(String name) {
        ZipEntry entry = new ZipEntry(name);
        entry.setTime(ENTRY_TIME);
        return entry;
    }

    private static void part(ZipOutputStream zip, String name, String content) throws IOException {
        zip.putNextEntry(entry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static final String CONTENT_TYPES = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
            + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
            + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
            + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
            + "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>"
            + "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>"
            + "<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>"
            + "</Types>";

    private static final String ROOT_RELS = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
            + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
            + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>"
            + "</Relationships>";

    private static final String WORKBOOK = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
            + "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" "
            + "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">"
            + "<sheets><sheet name=\"Nálezy\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>";

    private static final String WORKBOOK_RELS = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
            + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
            + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>"
            + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>"
            + "</Relationships>";

    private static final String STYLES = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
            + "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
            + "<fonts count=\"2\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font>"
            + "<font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts>"
            + "<fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill></fills>"
            + "<borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>"
            + "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>"
            + "<cellXfs count=\"2\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>"
            + "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/></cellXfs>"
            + "<cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles>"
            + "</styleSheet>";
}
