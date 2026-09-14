package cz.nyoncode.stopar.testkit.office;

/** An OpenDocument package: paragraphs and headings in content.xml, and paragraphs in styles.xml. */
public final class Odf {

    private static final String DECLARATION = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>";
    private static final String NAMESPACES = "xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\" "
            + "xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\" "
            + "xmlns:table=\"urn:oasis:names:tc:opendocument:xmlns:table:1.0\" "
            + "xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\"";

    private final String mimeType;
    private final StringBuilder content = new StringBuilder();
    private final StringBuilder styles = new StringBuilder();
    private boolean encrypted;

    private Odf(String mimeType) {
        this.mimeType = mimeType;
    }

    public static Odf text() {
        return new Odf("application/vnd.oasis.opendocument.text");
    }

    public static Odf spreadsheet() {
        return new Odf("application/vnd.oasis.opendocument.spreadsheet");
    }

    public static Odf presentation() {
        return new Odf("application/vnd.oasis.opendocument.presentation");
    }

    public Odf paragraph(String text) {
        content.append("<text:p>").append(Bytes.xml(text)).append("</text:p>");
        return this;
    }

    public Odf heading(String text) {
        content.append("<text:h text:outline-level=\"1\">").append(Bytes.xml(text)).append("</text:h>");
        return this;
    }

    /** Raw XML inside the document body. */
    public Odf contentXml(String xml) {
        content.append(xml);
        return this;
    }

    /** A paragraph in styles.xml, where headers and footers live. */
    public Odf stylesParagraph(String text) {
        styles.append("<text:p>").append(Bytes.xml(text)).append("</text:p>");
        return this;
    }

    /** Marks the package as password-protected in its manifest. */
    public Odf encrypted() {
        encrypted = true;
        return this;
    }

    public byte[] build() {
        ZipWriter zip = new ZipWriter()
                .stored("mimetype", mimeType.getBytes(java.nio.charset.StandardCharsets.US_ASCII))
                .add("content.xml", DECLARATION + "<office:document-content " + NAMESPACES + "><office:body><office:text>"
                        + content + "</office:text></office:body></office:document-content>");
        if (styles.length() > 0) {
            zip.add("styles.xml", DECLARATION + "<office:document-styles " + NAMESPACES + "><office:master-styles><style:master-page>"
                    + "<style:header>" + styles + "</style:header></style:master-page></office:master-styles></office:document-styles>");
        }
        if (encrypted) {
            zip.add("META-INF/manifest.xml", DECLARATION
                    + "<manifest:manifest xmlns:manifest=\"urn:oasis:names:tc:opendocument:xmlns:manifest:1.0\">"
                    + "<manifest:file-entry manifest:full-path=\"content.xml\"><manifest:encryption-data/></manifest:file-entry>"
                    + "</manifest:manifest>");
        }
        return zip.build();
    }
}
