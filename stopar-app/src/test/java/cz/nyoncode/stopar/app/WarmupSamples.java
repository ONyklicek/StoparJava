package cz.nyoncode.stopar.app;

import cz.nyoncode.stopar.testkit.office.Docx;
import cz.nyoncode.stopar.testkit.office.Odf;
import cz.nyoncode.stopar.testkit.office.Pptx;
import cz.nyoncode.stopar.testkit.office.WordBinary;
import cz.nyoncode.stopar.testkit.office.Xls;
import cz.nyoncode.stopar.testkit.office.Xlsx;
import cz.nyoncode.stopar.testkit.office.ZipWriter;
import cz.nyoncode.stopar.testkit.pdf.TestPdf;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The sample documents the start-up warm-up reads, built from the test kit. They are kept in
 * {@code src/main/resources} because the test kit is not there at run time; {@code WarmupTest} checks
 * that the files still match what is built here. Run {@link #main} to write them again.
 */
final class WarmupSamples {

    static final String FOLDER = "src/main/resources/cz/nyoncode/stopar/app/warmup";

    private static final String[] WORDS = ("zakázka faktura smlouva dodávka objednávka platba termín cena množství "
            + "sklad odběratel dodavatel příloha účetnictví ředitel oddělení projekt rozpočet schválení").split(" ");

    private WarmupSamples() {
    }

    /** A line of Czech words and numbers, the same for the same index. */
    static String line(int index) {
        StringBuilder sb = new StringBuilder();
        for (int w = 0; w < 12; w++) {
            sb.append(WORDS[(index * 7 + w * 3) % WORDS.length]).append(' ').append((index * 131 + w * 17) % 10000).append(' ');
        }
        return sb.toString().trim();
    }

    static Map<String, byte[]> build() {
        Map<String, byte[]> samples = new LinkedHashMap<>();

        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            text.append(line(i)).append("\r\n");
        }
        samples.put("ukazka.txt", text.toString().getBytes(StandardCharsets.UTF_8));

        StringBuilder html = new StringBuilder("<html><head><title>Ukázka</title><style>p{margin:0}</style></head><body>");
        for (int i = 0; i < 50; i++) {
            html.append("<p class=\"radek\">").append(line(i).replace("zakázka", "zak&aacute;zka")).append("</p>");
        }
        samples.put("ukazka.html", html.append("</body></html>").toString().getBytes(StandardCharsets.UTF_8));

        StringBuilder mail = new StringBuilder("From: sklad@example.cz\r\nSubject: Zakazka\r\nContent-Type: text/plain; charset=utf-8\r\n"
                + "Content-Transfer-Encoding: quoted-printable\r\n\r\n");
        for (int i = 0; i < 40; i++) {
            mail.append(line(i).replace("á", "=C3=A1")).append("\r\n");
        }
        samples.put("ukazka.eml", mail.toString().getBytes(StandardCharsets.US_ASCII));

        StringBuilder rtf = new StringBuilder("{\\rtf1\\ansi\\ansicpg1250{\\fonttbl{\\f0 Arial;}}\\f0 ");
        for (int i = 0; i < 40; i++) {
            rtf.append(line(i).replace("á", "\\'e1").replace("í", "\\'ed")).append("\\par ");
        }
        samples.put("ukazka.rtf", rtf.append('}').toString().getBytes(StandardCharsets.US_ASCII));

        String[] paragraphs = new String[80];
        for (int i = 0; i < paragraphs.length; i++) {
            paragraphs[i] = line(i);
        }
        samples.put("ukazka.docx", new Docx().document(paragraphs).header(1, line(1)).build());

        Xlsx workbook = new Xlsx();
        Xlsx.Sheet sheet = workbook.sheet("List1");
        for (int row = 1; row <= 100; row++) {
            sheet.text("A" + row, WORDS[row % WORDS.length] + " " + row);
            sheet.number("B" + row, String.valueOf(row * 37));
            sheet.formula("C" + row, "B" + row + "*2", String.valueOf(row * 74));
            sheet.text("D" + row, line(row));
        }
        samples.put("ukazka.xlsx", workbook.build());

        Pptx slides = new Pptx();
        for (int i = 0; i < 8; i++) {
            slides.slide(line(i), line(i + 1), line(i + 2));
        }
        samples.put("ukazka.pptx", slides.notes(1, line(9)).build());

        Odf document = Odf.text();
        for (int i = 0; i < 60; i++) {
            document.paragraph(line(i));
        }
        samples.put("ukazka.odt", document.build());

        WordBinary word = new WordBinary();
        for (int i = 0; i < 40; i++) {
            word.widePiece(line(i) + "\r");
        }
        samples.put("ukazka.doc", word.build());

        Xls legacy = new Xls();
        Xls.Sheet legacySheet = legacy.sheet("List1");
        for (int row = 0; row < 50; row++) {
            legacySheet.label(row, 0, line(row));
            legacySheet.number(row, 1, row * 12.5);
        }
        samples.put("ukazka.xls", legacy.build());

        TestPdf pdf = new TestPdf();
        for (int p = 0; p < 4; p++) {
            TestPdf.Page page = pdf.page();
            for (int l = 0; l < 30; l++) {
                page.text(line(p * 30 + l).replace("á", "a").replace("í", "i").replace("é", "e").replace("ů", "u")
                        .replace("ř", "r").replace("č", "c").replace("ě", "e").replace("ž", "z").replace("ý", "y"));
            }
            page.czech(line(p));
        }
        samples.put("ukazka.pdf", pdf.build());

        samples.put("ukazka.zip", new ZipWriter()
                .add("dopis.txt", text.toString())
                .add("smlouva.docx", samples.get("ukazka.docx"))
                .build());
        return samples;
    }

    public static void main(String[] args) throws IOException {
        Path folder = Files.createDirectories(Paths.get(args.length > 0 ? args[0] : FOLDER));
        for (Map.Entry<String, byte[]> sample : build().entrySet()) {
            Files.write(folder.resolve(sample.getKey()), sample.getValue());
        }
    }
}
