package cz.nyoncode.stopar.testkit.pdf;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A PDF for tests, page by page, line by line. Every line is drawn with one of four fonts, chosen by
 * the method:
 *
 * <ul>
 *   <li>{@link Page#text} — Helvetica with WinAnsiEncoding, no /Widths (a standard 14 font);</li>
 *   <li>{@link Page#czech} — Helvetica with /Differences placing Czech and Slovak letters at 128 and up,
 *       with /Widths;</li>
 *   <li>{@link Page#cid} — a Type 0 font with Identity-H and a ToUnicode CMap;</li>
 *   <li>{@link Page#cidWithoutToUnicode} — a Type 0 font with Identity-H, no ToUnicode, and an
 *       embedded TrueType program whose cmap maps the glyphs back to characters.</li>
 * </ul>
 *
 * <p>The fonts sit in /Resources of the page tree root and are inherited by the pages.
 */
public final class TestPdf {

    /** The pangram every Czech font test uses. */
    public static final String CZECH_PANGRAM = "Příliš žluťoučký kůň úpěl ďábelské ódy";

    /** Letters the /Differences font has, in the order of their codes from 128. */
    private static final String DIFFERENCE_LETTERS = "áčďéěíňóřšťúůýžÁČĎÉĚÍŇÓŘŠŤÚŮÝŽäôľĺŕ";
    private static final String[] DIFFERENCE_NAMES = {
            "aacute", "ccaron", "dcaron", "eacute", "ecaron", "iacute", "ncaron", "oacute", "rcaron", "scaron",
            "tcaron", "uacute", "uring", "yacute", "zcaron", "Aacute", "Ccaron", "Dcaron", "Eacute", "Ecaron",
            "Iacute", "Ncaron", "Oacute", "Rcaron", "Scaron", "Tcaron", "Uacute", "Uring", "Yacute", "Zcaron",
            "adieresis", "ocircumflex", "lcaron", "lacute", "racute"};

    private static final Charset WIN_ANSI = Charset.forName("windows-1252");

    private final List<Page> pages = new ArrayList<>();
    private boolean compress = true;
    private PdfWriter.Xref xref = PdfWriter.Xref.TABLE;
    private PdfEncryption encryption;
    private String junk = "";
    /** Characters of the CID fonts, each with its CID (from 1), shared by both CID fonts. */
    private final Map<Character, Integer> cids = new LinkedHashMap<>();

    private final List<Integer> contentObjects = new ArrayList<>();
    private int catalogObject;
    private long startxref;
    private int size;

    public TestPdf compress(boolean value) {
        this.compress = value;
        return this;
    }

    public TestPdf xref(PdfWriter.Xref value) {
        this.xref = value;
        return this;
    }

    public TestPdf encrypt(PdfEncryption value) {
        this.encryption = value;
        return this;
    }

    public TestPdf junkBeforeHeader(String value) {
        this.junk = value;
        return this;
    }

    public Page page() {
        Page page = new Page();
        pages.add(page);
        return page;
    }

    /** One page's content. Lines go from the top down, 20 points apart. */
    public final class Page {
        private final StringBuilder content = new StringBuilder();
        private final List<byte[]> forms = new ArrayList<>();
        private boolean image;
        private double y = 760;

        /** A line in Helvetica, WinAnsi. */
        public Page text(String line) {
            return line("F1", hex(winAnsi(line)));
        }

        /** A line in the /Differences font. */
        public Page czech(String line) {
            return line("F2", hex(differences(line)));
        }

        /** A line in the Type 0 font with ToUnicode. */
        public Page cid(String line) {
            return line("F3", hex(cidBytes(line)));
        }

        /** A line in the Type 0 font without ToUnicode. */
        public Page cidWithoutToUnicode(String line) {
            return line("F4", hex(cidBytes(line)));
        }

        /**
         * A TJ array in Helvetica: strings and numbers (thousandths of the font size, negative moves
         * right).
         */
        public Page kerned(Object... parts) {
            StringBuilder array = new StringBuilder("[");
            for (Object part : parts) {
                if (part instanceof String) {
                    array.append(hex(winAnsi((String) part)));
                } else {
                    array.append(' ').append(part).append(' ');
                }
            }
            array.append(']');
            content.append("BT /F1 12 Tf 72 ").append(format(y)).append(" Td ").append(array).append(" TJ ET\n");
            y -= 20;
            return this;
        }

        /**
         * Two Tj runs in one text object on one line; the second starts {@code gap} points after the
         * end of the first (negative overlaps it).
         */
        public Page twoRuns(String first, double gap, String second) {
            double advance = HelveticaWidths.width(first, 12) + gap;
            content.append("BT /F1 12 Tf 72 ").append(format(y)).append(" Td ").append(hex(winAnsi(first)))
                    .append(" Tj ").append(format(advance)).append(" 0 Td ").append(hex(winAnsi(second)))
                    .append(" Tj ET\n");
            y -= 20;
            return this;
        }

        /** A Form XObject, placed with a matrix, that shows a line of Helvetica text. */
        public Page form(String line) {
            String name = "Fm" + (forms.size() + 1);
            forms.add(("BT /F1 12 Tf 0 0 Td " + hex(winAnsi(line)) + " Tj ET").getBytes(StandardCharsets.ISO_8859_1));
            content.append("q 1 0 0 1 72 ").append(format(y)).append(" cm /").append(name).append(" Do Q\n");
            y -= 20;
            return this;
        }

        /** An image XObject covering the page, the way a scanner writes one. */
        public Page image() {
            image = true;
            content.append("q 595 0 0 842 0 0 cm /Im1 Do Q\n");
            return this;
        }

        /** An inline image whose binary data contains bytes that look like operators. */
        public Page inlineImage() {
            content.append("q 10 0 0 10 72 ").append(format(y)).append(" cm BI /W 4 /H 4 /BPC 8 /CS /G ID ")
                    .append("(Tj) E").append((char) 1).append("I EIx ]>> ").append((char) 0xFF).append((char) 0)
                    .append(" \nEI Q\n");
            y -= 20;
            return this;
        }

        /** Operators appended as they are. */
        public Page raw(String operators) {
            content.append(operators).append('\n');
            return this;
        }

        private Page line(String font, String string) {
            content.append("BT /").append(font).append(" 12 Tf 72 ").append(format(y)).append(" Td ")
                    .append(string).append(" Tj ET\n");
            y -= 20;
            return this;
        }

        byte[] bytes() {
            return content.toString().getBytes(StandardCharsets.ISO_8859_1);
        }
    }

    /** The object number of a page's content stream, known after {@link #build()}. */
    public int contentObject(int pageIndex) {
        return contentObjects.get(pageIndex);
    }

    public byte[] build() {
        PdfWriter writer = new PdfWriter().xref(xref).junkBeforeHeader(junk);
        if (encryption != null) {
            writer.encryption(encryption);
        }
        int catalog = writer.reserve();
        int pagesNode = writer.reserve();
        int helvetica = writer.add("<</Type/Font/Subtype/Type1/BaseFont/Helvetica/Encoding/WinAnsiEncoding>>");
        int czech = writer.add(czechFont());
        int cidFont = cidFont(writer, true);
        int cidFontPlain = cidFont(writer, false);
        int fonts = writer.add("<</F1 " + helvetica + " 0 R/F2 " + czech + " 0 R/F3 " + cidFont + " 0 R/F4 "
                + cidFontPlain + " 0 R>>");
        int imageObject = writer.addStream("/Type/XObject/Subtype/Image/Width 2/Height 2/ColorSpace/DeviceGray"
                + "/BitsPerComponent 8/Filter/DCTDecode", new byte[]{(byte) 0xFF, (byte) 0xD8, 1, 2, 3, 4}, false);

        StringBuilder kids = new StringBuilder();
        contentObjects.clear();
        for (Page page : pages) {
            int content = writer.addStream("", page.bytes(), compress);
            contentObjects.add(content);
            StringBuilder resources = new StringBuilder();
            if (!page.forms.isEmpty() || page.image) {
                resources.append("/Resources<</Font ").append(fonts).append(" 0 R/XObject<<");
                for (int f = 0; f < page.forms.size(); f++) {
                    int form = writer.addStream("/Type/XObject/Subtype/Form/BBox[0 0 500 50]/Matrix[1 0 0 1 0 0]",
                            page.forms.get(f), compress);
                    resources.append("/Fm").append(f + 1).append(' ').append(form).append(" 0 R");
                }
                if (page.image) {
                    resources.append("/Im1 ").append(imageObject).append(" 0 R");
                }
                resources.append(">>>>");
            }
            int pageObject = writer.add("<</Type/Page/Parent " + pagesNode + " 0 R/MediaBox[0 0 595 842]"
                    + resources + "/Contents " + content + " 0 R>>");
            kids.append(pageObject).append(" 0 R ");
        }
        writer.set(pagesNode, "<</Type/Pages/Kids[" + kids + "]/Count " + pages.size()
                + "/Resources<</Font " + fonts + " 0 R>>>>");
        int metadata = writer.addStream("/Type/Metadata/Subtype/XML", ("<?xpacket begin=\"\" id=\"W5M0MpCehiHzreSzNTczkc9d\"?>"
                + "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\"/><?xpacket end=\"w\"?>").getBytes(StandardCharsets.UTF_8), false);
        writer.set(catalog, "<</Type/Catalog/Pages " + pagesNode + " 0 R/Metadata " + metadata + " 0 R>>");
        byte[] bytes = writer.build(catalog);
        catalogObject = catalog;
        startxref = writer.startxref();
        size = writer.size();
        return bytes;
    }

    /**
     * Appends an incremental update to a document just built by this instance (unencrypted, with a
     * table): the content stream of one page is replaced by one drawing the given Helvetica line.
     */
    public byte[] updatePageText(byte[] original, int pageIndex, String line) {
        int number = contentObject(pageIndex);
        int base = junk.getBytes(StandardCharsets.ISO_8859_1).length;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(original, 0, original.length);
        byte[] data = ("BT /F1 12 Tf 72 700 Td " + hex(winAnsi(line)) + " Tj ET").getBytes(StandardCharsets.ISO_8859_1);
        long offset = out.size() - base;
        PdfWriter.write(out, number + " 0 obj\n<</Length " + data.length + ">>\nstream\n");
        out.write(data, 0, data.length);
        PdfWriter.write(out, "\nendstream\nendobj\n");
        long xrefOffset = out.size() - base;
        PdfWriter.write(out, "xref\n0 1\n0000000000 65535 f\r\n" + number + " 1\n"
                + String.format(Locale.ROOT, "%010d 00000 n\r\n", offset)
                + "trailer\n<</Size " + size + "/Root " + catalogObject + " 0 R/Prev " + startxref
                + ">>\nstartxref\n" + xrefOffset + "\n%%EOF\n");
        return out.toByteArray();
    }

    // ---------------------------------------------------------------- fonts

    private static String czechFont() {
        StringBuilder differences = new StringBuilder("[128");
        for (String name : DIFFERENCE_NAMES) {
            differences.append('/').append(name);
        }
        differences.append(']');
        StringBuilder widths = new StringBuilder("[");
        for (int c = 32; c <= 255; c++) {
            widths.append(HelveticaWidths.width((char) c)).append(' ');
        }
        widths.append(']');
        return "<</Type/Font/Subtype/Type1/BaseFont/Helvetica/FirstChar 32/LastChar 255/Widths" + widths
                + "/Encoding<</Type/Encoding/BaseEncoding/WinAnsiEncoding/Differences" + differences + ">>>>";
    }

    private int cidFont(PdfWriter writer, boolean toUnicode) {
        StringBuilder w = new StringBuilder("[1[");
        for (int i = 0; i < cids.size(); i++) {
            w.append("600 ");
        }
        w.append("]]");
        String descriptorEntries = "/Type/FontDescriptor/FontName/TestSans/Flags 32/FontBBox[0 0 1000 1000]"
                + "/ItalicAngle 0/Ascent 800/Descent -200/CapHeight 700/StemV 80";
        int descriptor;
        if (toUnicode) {
            descriptor = writer.add("<<" + descriptorEntries + ">>");
        } else {
            byte[] program = trueType();
            int programObject = writer.addStream("/Length1 " + program.length, program, compress);
            descriptor = writer.add("<<" + descriptorEntries + "/FontFile2 " + programObject + " 0 R>>");
        }
        int descendant = writer.add("<</Type/Font/Subtype/CIDFontType2/BaseFont/TestSans/CIDSystemInfo"
                + "<</Registry(Adobe)/Ordering(Identity)/Supplement 0>>/FontDescriptor " + descriptor
                + " 0 R/DW 1000/W" + w + "/CIDToGIDMap/Identity>>");
        String unicodeEntry = "";
        if (toUnicode) {
            int cmap = writer.addStream("", toUnicodeCMap(), compress);
            unicodeEntry = "/ToUnicode " + cmap + " 0 R";
        }
        return writer.add("<</Type/Font/Subtype/Type0/BaseFont/TestSans/Encoding/Identity-H/DescendantFonts["
                + descendant + " 0 R]" + unicodeEntry + ">>");
    }

    private byte[] toUnicodeCMap() {
        StringBuilder sb = new StringBuilder();
        sb.append("/CIDInit /ProcSet findresource begin\n12 dict begin\nbegincmap\n")
                .append("/CIDSystemInfo << /Registry (Adobe) /Ordering (UCS) /Supplement 0 >> def\n")
                .append("/CMapName /Adobe-Identity-UCS def\n/CMapType 2 def\n")
                .append("1 begincodespacerange\n<0000> <FFFF>\nendcodespacerange\n");
        List<Map.Entry<Character, Integer>> entries = new ArrayList<>(cids.entrySet());
        // half as bfchar, the rest as one-code ranges in both destination forms
        int half = entries.size() / 2;
        if (half > 0) {
            sb.append(half).append(" beginbfchar\n");
            for (int i = 0; i < half; i++) {
                sb.append(String.format(Locale.ROOT, "<%04X> <%04X>%n", entries.get(i).getValue(),
                        (int) entries.get(i).getKey()));
            }
            sb.append("endbfchar\n");
        }
        if (entries.size() > half) {
            sb.append(entries.size() - half).append(" beginbfrange\n");
            for (int i = half; i < entries.size(); i++) {
                int cid = entries.get(i).getValue();
                int character = entries.get(i).getKey();
                String format = i % 2 == 0 ? "<%04X> <%04X> <%04X>%n" : "<%04X> <%04X> [<%04X>]%n";
                sb.append(String.format(Locale.ROOT, format, cid, cid, character));
            }
            sb.append("endbfrange\n");
        }
        sb.append("endcmap\nCMapName currentdict /CMap defineresource pop\nend\nend\n");
        return sb.toString().getBytes(StandardCharsets.ISO_8859_1);
    }

    private byte[] trueType() {
        Map<Integer, Integer> map = new LinkedHashMap<>();
        for (Map.Entry<Character, Integer> entry : cids.entrySet()) {
            map.put((int) entry.getKey(), entry.getValue());
        }
        return MiniTrueType.withCmap(map);
    }

    // ---------------------------------------------------------------- encodings

    private byte[] cidBytes(String line) {
        byte[] out = new byte[line.length() * 2];
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            Integer cid = cids.get(c);
            if (cid == null) {
                cid = cids.size() + 1;
                cids.put(c, cid);
            }
            out[2 * i] = (byte) (cid >> 8);
            out[2 * i + 1] = cid.byteValue();
        }
        return out;
    }

    private static byte[] differences(String line) {
        byte[] out = new byte[line.length()];
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            int index = DIFFERENCE_LETTERS.indexOf(c);
            out[i] = index >= 0 ? (byte) (128 + index) : c < 128 ? (byte) c : (byte) '?';
        }
        return out;
    }

    public static byte[] winAnsi(String line) {
        return line.getBytes(WIN_ANSI);
    }

    static String hex(byte[] bytes) {
        return PdfEncryption.hex(bytes);
    }

    private static String format(double value) {
        if (value == Math.rint(value)) {
            return Long.toString((long) value);
        }
        return String.format(Locale.ROOT, "%.3f", value);
    }
}
