package cz.nyoncode.stopar.core.testing;

import cz.nyoncode.stopar.core.model.FileResult;
import cz.nyoncode.stopar.core.model.SearchMode;
import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.core.util.Charsets;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * A folder of documents the core reads on its own: text in CP1250 without a byte-order mark, UTF-8
 * with one, RTF, a web page, a saved e-mail and a ZIP archive. The original tree held Office files;
 * those belong to the modules that read them, and every case here is about the engine rather than
 * about a format.
 */
public final class SampleTree {

    private final Path root;
    private final Path folder;

    private SampleTree(Path root) {
        this.root = root;
        this.folder = root.resolve("Zakazka 2026");
    }

    public static SampleTree create(Path root) throws IOException {
        SampleTree tree = new SampleTree(root);
        Path folder = tree.folder;

        Searches.write(folder.resolve("poznamka.txt"),
                "prvni radek\r\nZákazka číslo 4471 pro Řezáče\r\ntreti radek\r\n", Charsets.ANSI);

        byte[] bom = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
        byte[] utf8 = "řádek jedna\nfaktura 2026 splatná\n".getBytes(StandardCharsets.UTF_8);
        byte[] withBom = new byte[bom.length + utf8.length];
        System.arraycopy(bom, 0, withBom, 0, bom.length);
        System.arraycopy(utf8, 0, withBom, bom.length, utf8.length);
        Searches.write(folder.resolve("utf8.txt"), withBom);

        Searches.write(folder.resolve("dopis.rtf"),
                "{\\rtf1\\ansi\\ansicpg1250{\\fonttbl{\\f0 Arial;}}\\f0 Vazeny pane,\\par Z\\'e1kazka byla prevzata.\\par}",
                Charsets.ANSI);

        Searches.write(folder.resolve("stranka.html"),
                "<html><head><title>Web</title></head><body><p>Úvod</p><p>Zákazka 4471 na webu</p></body></html>");

        Searches.write(folder.resolve("zprava.eml"),
                "From: podatelna@nemocnice.cz\r\nSubject: Nabidka\r\nContent-Transfer-Encoding: quoted-printable\r\n\r\n"
                        + "Z=C3=A1kazka 4471 p=C5=99evzata\r\n", StandardCharsets.US_ASCII);

        Searches.write(folder.resolve("archiv.zip"), zip("vnitrni.txt", "Skrytá zákazka v archivu"));

        // Matches on its name only; the contents are not a PDF at all.
        Searches.write(folder.resolve("faktura-2026-0042.pdf"), "not a real pdf");

        // Matches on its name while its contents are perfectly readable and simply do not match —
        // a different case from a file that could not be opened at all.
        Searches.write(folder.resolve("faktura-2026-0099.txt"), "tenhle soubor uvnitr hledane slovo nema");

        // Several matches inside one block, to exercise the grouping.
        Searches.write(folder.resolve("opakovani.txt"),
                "zakazka zakazka zakazka na jednom radku\ndalsi radek se zakazka jednou\n");
        return tree;
    }

    public Path root() {
        return root;
    }

    public Path folder() {
        return folder;
    }

    public Path pathTo(String name) {
        return folder.resolve(name);
    }

    public SearchOptions options(String query) {
        return options(query, SearchMode.CONTENT);
    }

    public SearchOptions options(String query, SearchMode mode) {
        SearchOptions options = Searches.options(root, query);
        options.setMode(mode);
        options.setSearchZip(true);
        return options;
    }

    public List<FileResult> search(String query) {
        return search(query, SearchMode.CONTENT);
    }

    public List<FileResult> search(String query, SearchMode mode) {
        return Searches.run(options(query, mode)).results;
    }

    /** A deflated archive with one text entry. */
    public static byte[] zip(String name, String text) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry(name));
            zip.write(text.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return bytes.toByteArray();
    }
}
