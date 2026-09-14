package cz.nyoncode.stopar.testkit.office;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/**
 * One real file of every office format the search claims to read, built at run time — the Java
 * counterpart of the original test suite's fixtures. Built rather than committed: a binary in the
 * repository is a thing nobody can review.
 */
public final class OfficeSamples {

    /** What every sample hides somewhere inside itself. */
    public static final String NEEDLE = "Zakazka 4471";

    private OfficeSamples() {
    }

    public static byte[] wordOpenXml(String text) {
        return new Docx().document("Uvodni odstavec.", text).build();
    }

    /**
     * The document as Word actually stores one: the paragraph is a run of runs, split in the middle of
     * a word. Searching the XML finds nothing; the phrase is not in the file as a phrase.
     */
    public static byte[] wordOpenXmlSplitRuns() {
        return new Docx().documentXml("<w:p><w:r><w:t xml:space=\"preserve\">Zaka</w:t></w:r><w:r><w:rPr><w:b/></w:rPr>"
                + "<w:t xml:space=\"preserve\">zka </w:t></w:r><w:r><w:t>4471</w:t></w:r></w:p>").build();
    }

    /** A workbook with the text in List1!C14 through the shared strings. */
    public static byte[] excelOpenXml(String text) {
        Xlsx xlsx = new Xlsx();
        xlsx.sheet("List1").text("C14", text);
        return xlsx.build();
    }

    public static byte[] powerPointOpenXml(String text) {
        return new Pptx().slide("Nadpis snimku").slide(text).build();
    }

    public static byte[] openDocument(String text) {
        return Odf.text().paragraph("Uvodni odstavec.").paragraph(text).build();
    }

    /** A Word 97 document mixing one-byte and two-byte pieces. */
    public static byte[] wordBinary(String ansi, String unicode) {
        return WordBinary.of(ansi, unicode);
    }

    public static byte[] wordBinary() {
        return wordBinary(NEEDLE, "Zákazka pro Řezáče");
    }

    /** A workbook with the text in List1!B7. */
    public static byte[] excelBinary(String text) {
        return Xls.of("List1", 6, 1, text);
    }

    /** A message as Outlook writes one: the subject and the body in streams of their own, two bytes per character. */
    public static byte[] compoundFile(String text) {
        return new CompoundFileWriter()
                .stream("__substg1.0_0037001F", "Nabidka pro nemocnici".getBytes(StandardCharsets.UTF_16LE))
                .stream("__substg1.0_1000001F", text.getBytes(StandardCharsets.UTF_16LE))
                .build();
    }

    /** The binary flavour of Excel: a package whose parts are not text. */
    public static byte[] binaryWorkbook(String text) {
        return new ZipWriter().stored("xl/workbook.bin", text.getBytes(Charset.forName("windows-1250"))).build();
    }

    /** An archive with one text entry. */
    public static byte[] archive(String text) {
        return new ZipWriter().add("uvnitr.txt", text).build();
    }
}
