package cz.nyoncode.stopar.testkit.office;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * An Excel package: sheets with shared strings, inline strings, numbers with styles and formulas with
 * their cached values, number formats, and comments.
 */
public final class Xlsx {

    private static final String DECLARATION = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>";
    private static final String MAIN = "xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"";

    private final List<Sheet> sheets = new ArrayList<>();
    private final List<String> shared = new ArrayList<>();
    private final Map<Integer, String> numberFormats = new LinkedHashMap<>();
    private final List<Integer> cellXfs = new ArrayList<>();
    private final List<String> comments = new ArrayList<>();
    private final Map<String, String> extra = new LinkedHashMap<>();
    private boolean date1904;

    public Xlsx() {
        cellXfs.add(0);
    }

    /** A sheet of its own, in workbook order. */
    public Sheet sheet(String name) {
        Sheet sheet = new Sheet(name, sheets.size() + 1);
        sheets.add(sheet);
        return sheet;
    }

    /** Declares a custom number format in styles.xml. */
    public Xlsx numberFormat(int id, String code) {
        numberFormats.put(id, code);
        return this;
    }

    /** Adds a cell style pointing at a number format; returns its index for {@code s="..."}. */
    public int style(int numberFormatId) {
        cellXfs.add(numberFormatId);
        return cellXfs.size() - 1;
    }

    public Xlsx date1904() {
        date1904 = true;
        return this;
    }

    /** A comments part with one comment per text. */
    public Xlsx comments(String... texts) {
        for (String text : texts) {
            comments.add(text);
        }
        return this;
    }

    /** Any other part, or one replacing what the builder writes. */
    public Xlsx part(String name, String content) {
        extra.put(name, content);
        return this;
    }

    public byte[] build() {
        Map<String, String> parts = new LinkedHashMap<>();
        parts.put("[Content_Types].xml", Docx.TYPES);

        StringBuilder workbook = new StringBuilder(DECLARATION).append("<workbook ").append(MAIN)
                .append(" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">");
        if (date1904) {
            workbook.append("<workbookPr date1904=\"1\"/>");
        }
        workbook.append("<sheets>");
        StringBuilder rels = new StringBuilder(DECLARATION)
                .append("<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">");
        for (Sheet sheet : sheets) {
            workbook.append("<sheet name=\"").append(Bytes.xml(sheet.name)).append("\" sheetId=\"").append(sheet.number)
                    .append("\" r:id=\"rId").append(sheet.number).append("\"/>");
            rels.append("<Relationship Id=\"rId").append(sheet.number)
                    .append("\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet")
                    .append(sheet.number).append(".xml\"/>");
        }
        parts.put("xl/workbook.xml", workbook.append("</sheets></workbook>").toString());
        parts.put("xl/_rels/workbook.xml.rels", rels.append("</Relationships>").toString());

        if (!shared.isEmpty()) {
            StringBuilder sst = new StringBuilder(DECLARATION).append("<sst ").append(MAIN).append('>');
            for (String text : shared) {
                sst.append("<si><t xml:space=\"preserve\">").append(Bytes.xml(text)).append("</t></si>");
            }
            parts.put("xl/sharedStrings.xml", sst.append("</sst>").toString());
        }

        StringBuilder styles = new StringBuilder(DECLARATION).append("<styleSheet ").append(MAIN).append('>');
        if (!numberFormats.isEmpty()) {
            styles.append("<numFmts count=\"").append(numberFormats.size()).append("\">");
            for (Map.Entry<Integer, String> format : numberFormats.entrySet()) {
                styles.append("<numFmt numFmtId=\"").append(format.getKey()).append("\" formatCode=\"")
                        .append(Bytes.xml(format.getValue())).append("\"/>");
            }
            styles.append("</numFmts>");
        }
        styles.append("<cellStyleXfs count=\"1\"><xf numFmtId=\"0\"/></cellStyleXfs><cellXfs count=\"")
                .append(cellXfs.size()).append("\">");
        for (int id : cellXfs) {
            styles.append("<xf numFmtId=\"").append(id).append("\" xfId=\"0\"/>");
        }
        parts.put("xl/styles.xml", styles.append("</cellXfs></styleSheet>").toString());

        for (Sheet sheet : sheets) {
            parts.put("xl/worksheets/sheet" + sheet.number + ".xml", DECLARATION + "<worksheet " + MAIN + "><sheetData>"
                    + sheet.cells + "</sheetData></worksheet>");
        }

        if (!comments.isEmpty()) {
            StringBuilder xml = new StringBuilder(DECLARATION).append("<comments ").append(MAIN)
                    .append("><authors><author>Autor</author></authors><commentList>");
            for (String text : comments) {
                xml.append("<comment ref=\"A1\" authorId=\"0\"><text><r><t>").append(Bytes.xml(text)).append("</t></r></text></comment>");
            }
            parts.put("xl/comments1.xml", xml.append("</commentList></comments>").toString());
        }

        parts.putAll(extra);
        ZipWriter zip = new ZipWriter();
        for (Map.Entry<String, String> part : parts.entrySet()) {
            zip.add(part.getKey(), part.getValue());
        }
        return zip.build();
    }

    /** The cells of one sheet, written in the order they are added. */
    public final class Sheet {
        private final String name;
        private final int number;
        private final StringBuilder cells = new StringBuilder();

        private Sheet(String name, int number) {
            this.name = name;
            this.number = number;
        }

        /** Text through the shared strings table. */
        public Sheet text(String reference, String value) {
            int index = shared.indexOf(value);
            if (index < 0) {
                shared.add(value);
                index = shared.size() - 1;
            }
            return raw("<c r=\"" + reference + "\" t=\"s\"><v>" + index + "</v></c>");
        }

        /** Text stored in the cell itself. */
        public Sheet inline(String reference, String value) {
            return raw("<c r=\"" + reference + "\" t=\"inlineStr\"><is><t>" + Bytes.xml(value) + "</t></is></c>");
        }

        /** A number as it is stored, without a style. */
        public Sheet number(String reference, String stored) {
            return raw("<c r=\"" + reference + "\"><v>" + stored + "</v></c>");
        }

        /** A number as it is stored, with a style index from {@link Xlsx#style}. */
        public Sheet number(String reference, String stored, int style) {
            return raw("<c r=\"" + reference + "\" s=\"" + style + "\"><v>" + stored + "</v></c>");
        }

        /** A formula without its equals sign, and the value it last came to. */
        public Sheet formula(String reference, String formula, String cached) {
            return raw("<c r=\"" + reference + "\"><f>" + Bytes.xml(formula) + "</f><v>" + cached + "</v></c>");
        }

        /** A cell or anything else inside {@code <sheetData>}, as XML. */
        public Sheet raw(String xml) {
            cells.append("<row>").append(xml).append("</row>");
            return this;
        }

        /** Back to the workbook. */
        public Xlsx workbook() {
            return Xlsx.this;
        }
    }
}
