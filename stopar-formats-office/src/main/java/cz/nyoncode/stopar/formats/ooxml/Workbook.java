package cz.nyoncode.stopar.formats.ooxml;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.extract.BlockSink;
import cz.nyoncode.stopar.core.extract.ExtractionFailedException;
import cz.nyoncode.stopar.core.extract.ReadContext;
import cz.nyoncode.stopar.core.io.ZipArchive;
import cz.nyoncode.stopar.core.util.FileNames;
import cz.nyoncode.stopar.core.util.Texts;
import cz.nyoncode.stopar.formats.cellformat.BuiltinFormats;
import cz.nyoncode.stopar.formats.cellformat.CellFormatter;
import cz.nyoncode.stopar.formats.cellformat.Czech;
import cz.nyoncode.stopar.formats.support.Containers;
import cz.nyoncode.stopar.formats.support.MalformedXmlException;
import cz.nyoncode.stopar.formats.support.Numbers;
import cz.nyoncode.stopar.formats.support.ParagraphWalker;
import cz.nyoncode.stopar.formats.support.XmlCursor;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A .xlsx: every cell of every sheet in workbook order as {@code List1!C14}, a formula as a block of its
 * own after its value, then the cell comments.
 */
final class Workbook {

    private static final String RELATIONSHIPS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final Set<String> COMMENT_TEXT = new HashSet<>(Arrays.asList("text", "si"));

    private Workbook() {
    }

    /** The number format one cell style points at: the built-in id and the code. */
    private static final class Style {
        final int id;
        String code = "";

        Style(int id) {
            this.id = id;
        }
    }

    private static final class Sheet {
        final String name;
        final String part;

        Sheet(String name, String part) {
            this.name = name;
            this.part = part;
        }
    }

    static void read(ZipArchive zip, ReadContext context, BlockSink sink) throws IOException {
        List<String> shared = sharedStrings(zip);
        List<Style> styles = cellFormats(zip);
        boolean[] date1904 = {false};
        List<Sheet> sheets = sheetParts(zip, date1904);

        // Czech whoever is running the application; see Czech.
        CellFormatter formatter = new CellFormatter(date1904[0]);

        for (Sheet sheet : sheets) {
            ZipArchive.Entry entry = zip.entry(sheet.part);
            if (entry == null) {
                continue;
            }
            context.token().throwIfCancelled();
            sheetCells(zip, entry, shared, sheet.name, styles, formatter, sink);
        }

        for (ZipArchive.Entry entry : Parts.ordered(zip, "xl/comments", ".xml")) {
            context.token().throwIfCancelled();
            ParagraphWalker.read(zip, entry, COMMENT_TEXT, n -> "Komentář", sink);
        }
    }

    // ---------------------------------------------------------------- parts read in full

    private static XmlCursor strict(ZipArchive zip, ZipArchive.Entry entry) throws IOException {
        try {
            return XmlCursor.open(zip.open(entry));
        } catch (MalformedXmlException e) {
            throw new ExtractionFailedException(Containers.DAMAGED, e);
        }
    }

    private static int next(XmlCursor cursor) throws IOException {
        try {
            return cursor.next();
        } catch (MalformedXmlException e) {
            throw new ExtractionFailedException(Containers.DAMAGED, e);
        }
    }

    private static List<String> sharedStrings(ZipArchive zip) throws IOException {
        List<String> result = new ArrayList<>();
        ZipArchive.Entry entry = zip.entry("xl/sharedStrings.xml");
        if (entry == null) {
            return result;
        }
        try (XmlCursor cursor = strict(zip, entry)) {
            StringBuilder sb = new StringBuilder();
            boolean inItem = false;
            int node;
            while ((node = next(cursor)) != XmlCursor.DONE) {
                if (node == XmlCursor.START && "si".equals(cursor.localName())) {
                    inItem = true;
                    sb.setLength(0);
                } else if (node == XmlCursor.TEXT && inItem) {
                    sb.append(cursor.text());
                } else if (node == XmlCursor.END && "si".equals(cursor.localName())) {
                    result.add(sb.toString());
                    inItem = false;
                }
            }
        }
        return result;
    }

    /** Sheet display names in workbook order, paired with their part path. */
    private static List<Sheet> sheetParts(ZipArchive zip, boolean[] date1904) throws IOException {
        List<Sheet> sheets = new ArrayList<>();

        Map<String, String> relations = new HashMap<>();
        ZipArchive.Entry rels = zip.entry("xl/_rels/workbook.xml.rels");
        if (rels != null) {
            try (XmlCursor cursor = strict(zip, rels)) {
                int node;
                while ((node = next(cursor)) != XmlCursor.DONE) {
                    if (node != XmlCursor.START || !"Relationship".equals(cursor.localName())) {
                        continue;
                    }
                    String id = cursor.attribute("Id");
                    String target = cursor.attribute("Target");
                    if (id != null && target != null) {
                        relations.put(id, target);
                    }
                }
            }
        }

        ZipArchive.Entry workbook = zip.entry("xl/workbook.xml");
        if (workbook != null) {
            try (XmlCursor cursor = strict(zip, workbook)) {
                int node;
                while ((node = next(cursor)) != XmlCursor.DONE) {
                    if (node != XmlCursor.START) {
                        continue;
                    }
                    if ("workbookPr".equals(cursor.localName())) {
                        String flag = cursor.attribute("date1904");
                        date1904[0] = "1".equals(flag) || "true".equalsIgnoreCase(flag);
                        continue;
                    }
                    if (!"sheet".equals(cursor.localName())) {
                        continue;
                    }
                    @Nullable String name = cursor.attribute("name");
                    if (name == null) {
                        name = "List" + (sheets.size() + 1);
                    }
                    String id = cursor.attribute(RELATIONSHIPS, "id");
                    @Nullable String target = id == null ? null : relations.get(id);
                    String part;
                    if (target != null) {
                        part = target.startsWith("/") ? trimSlashes(target) : "xl/" + target.replace("../", "");
                    } else {
                        part = "xl/worksheets/sheet" + (sheets.size() + 1) + ".xml";
                    }
                    sheets.add(new Sheet(name, part));
                }
            }
        }

        if (sheets.isEmpty()) {
            for (ZipArchive.Entry entry : Parts.ordered(zip, "xl/worksheets/sheet", ".xml")) {
                sheets.add(new Sheet(FileNames.withoutExtension(entry.name()), entry.fullName()));
            }
        }
        return sheets;
    }

    private static String trimSlashes(String target) {
        int start = 0;
        while (start < target.length() && target.charAt(start) == '/') {
            start++;
        }
        return target.substring(start);
    }

    /**
     * The number format each cell style points at. A date is stored as a plain number and only the
     * format says otherwise, which is why a search for "12.01.2026" used to find nothing in a sheet that
     * plainly shows that date. A damaged styles part leaves the formats read so far.
     */
    private static List<Style> cellFormats(ZipArchive zip) throws IOException {
        List<Style> styles = new ArrayList<>();
        ZipArchive.Entry entry = zip.entry("xl/styles.xml");
        if (entry == null) {
            return styles;
        }
        Map<Integer, String> custom = new HashMap<>();
        XmlCursor cursor;
        try {
            cursor = XmlCursor.open(zip.open(entry));
        } catch (MalformedXmlException e) {
            return styles;
        }
        try {
            String section = "";
            int node;
            while ((node = cursor.next()) != XmlCursor.DONE) {
                String name = cursor.localName();
                if (node == XmlCursor.END) {
                    if (isSection(name)) {
                        section = "";
                    }
                    continue;
                }
                if (node != XmlCursor.START) {
                    continue;
                }
                // The same element names sit under dxfs and cellStyleXfs, which are not what a cell points at.
                if (isSection(name)) {
                    section = name;
                } else if ("numFmt".equals(name) && "numFmts".equals(section)) {
                    Integer declared = Numbers.parseInt(cursor.attribute("numFmtId"));
                    if (declared != null) {
                        String code = cursor.attribute("formatCode");
                        custom.put(declared, code == null ? "" : code);
                    }
                } else if ("xf".equals(name) && "cellXfs".equals(section)) {
                    Integer used = Numbers.parseInt(cursor.attribute("numFmtId"));
                    styles.add(new Style(used == null ? 0 : used));
                }
            }
        } catch (MalformedXmlException e) {
            // keep what was read
        } finally {
            cursor.close();
        }

        // Resolved afterwards, so the order of the two sections in the file does not matter.
        for (Style style : styles) {
            String code = custom.get(style.id);
            if (code == null) {
                // The formats Excel ships with are not spelled out in the file, only numbered.
                code = Czech.datePatternFor(style.id);
                if (code == null) {
                    code = BuiltinFormats.get(style.id);
                }
            }
            if (code != null) {
                style.code = code;
            }
        }
        return styles;
    }

    private static boolean isSection(String name) {
        return "numFmts".equals(name) || "cellXfs".equals(name) || "cellStyleXfs".equals(name) || "dxfs".equals(name);
    }

    /**
     * A stored number turned into what the cell shows. Numbers in the general format are left exactly as
     * they are stored: nobody types a thousands separator into a plain cell.
     */
    private static String display(String stored, @Nullable String style, List<Style> styles, CellFormatter formatter) {
        if (styles.isEmpty() || stored.isEmpty()) {
            return stored;
        }
        Integer index = Numbers.parseInt(style);
        if (index == null || index < 0 || index >= styles.size()) {
            return stored;
        }
        Style format = styles.get(index);
        if (format.id == 0) {
            return stored;
        }
        Double number = Numbers.parseDouble(stored);
        if (number == null) {
            return stored;
        }
        String shown = formatter.format(number, format.id, format.code);
        return shown.isEmpty() ? stored : shown;
    }

    private static void sheetCells(ZipArchive zip, ZipArchive.Entry entry, List<String> shared, String sheetName,
                                   List<Style> styles, CellFormatter formatter, BlockSink sink) throws IOException {
        try (XmlCursor cursor = strict(zip, entry)) {
            String reference = "?";
            String type = "";
            @Nullable String style = null;
            StringBuilder value = new StringBuilder();
            StringBuilder formula = new StringBuilder();
            boolean inValue = false;
            boolean inFormula = false;
            boolean inInline = false;

            int node;
            while ((node = next(cursor)) != XmlCursor.DONE) {
                String name = cursor.localName();
                if (node == XmlCursor.START) {
                    if ("c".equals(name)) {
                        String r = cursor.attribute("r");
                        String t = cursor.attribute("t");
                        reference = r == null ? "?" : r;
                        type = t == null ? "" : t;
                        style = cursor.attribute("s");
                        value.setLength(0);
                        formula.setLength(0);
                        inValue = false;
                        inFormula = false;
                        inInline = false;
                    } else if ("v".equals(name)) {
                        inValue = true;
                    } else if ("f".equals(name)) {
                        inFormula = true;
                    } else if ("is".equals(name)) {
                        inInline = true;
                    }
                } else if (node == XmlCursor.TEXT) {
                    if (inValue || inInline) {
                        value.append(cursor.text());
                    } else if (inFormula) {
                        formula.append(cursor.text());
                    }
                } else if ("v".equals(name)) {
                    inValue = false;
                } else if ("f".equals(name)) {
                    inFormula = false;
                } else if ("is".equals(name)) {
                    inInline = false;
                } else if ("c".equals(name)) {
                    String text = value.toString();
                    Integer index = "s".equals(type) ? Numbers.parseInt(text) : null;
                    if (index != null && index >= 0 && index < shared.size()) {
                        text = shared.get(index);
                    } else if (type.isEmpty() || "n".equals(type)) {
                        text = display(text, style, styles, formatter);
                    }
                    if (Texts.hasText(text)) {
                        sink.accept(sheetName + "!" + reference, text);
                    }
                    if (formula.length() > 0) {
                        sink.accept(sheetName + "!" + reference + " (vzorec)", "=" + formula);
                    }
                }
            }
        }
    }
}
