package cz.nyoncode.stopar.testkit.office;

import java.util.LinkedHashMap;
import java.util.Map;

/** A Word package built part by part. Paragraphs are plain text unless given as raw XML. */
public final class Docx {

    static final String W = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"";
    static final String TYPES = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
            + "<Default Extension=\"xml\" ContentType=\"application/xml\"/></Types>";
    private static final String DECLARATION = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>";

    private final Map<String, String> parts = new LinkedHashMap<>();

    public Docx() {
        parts.put("[Content_Types].xml", TYPES);
    }

    /** One paragraph with one run: {@code <w:p><w:r><w:t>text</w:t></w:r></w:p>}. */
    public static String paragraph(String text) {
        return "<w:p><w:r><w:t xml:space=\"preserve\">" + Bytes.xml(text) + "</w:t></w:r></w:p>";
    }

    private static String paragraphs(String... texts) {
        StringBuilder sb = new StringBuilder();
        for (String text : texts) {
            sb.append(paragraph(text));
        }
        return sb.toString();
    }

    /** The body from plain paragraphs. */
    public Docx document(String... paragraphs) {
        return documentXml(paragraphs(paragraphs));
    }

    /** The body from raw XML inside {@code <w:body>}. */
    public Docx documentXml(String bodyXml) {
        return part("word/document.xml", DECLARATION + "<w:document " + W + "><w:body>" + bodyXml + "</w:body></w:document>");
    }

    public Docx header(int number, String... paragraphs) {
        return part("word/header" + number + ".xml", DECLARATION + "<w:hdr " + W + ">" + paragraphs(paragraphs) + "</w:hdr>");
    }

    public Docx footer(int number, String... paragraphs) {
        return part("word/footer" + number + ".xml", DECLARATION + "<w:ftr " + W + ">" + paragraphs(paragraphs) + "</w:ftr>");
    }

    public Docx footnotes(String... paragraphs) {
        return part("word/footnotes.xml", notes("footnotes", "footnote", paragraphs));
    }

    public Docx endnotes(String... paragraphs) {
        return part("word/endnotes.xml", notes("endnotes", "endnote", paragraphs));
    }

    public Docx comments(String... paragraphs) {
        return part("word/comments.xml", notes("comments", "comment", paragraphs));
    }

    private static String notes(String root, String element, String... paragraphs) {
        StringBuilder sb = new StringBuilder(DECLARATION).append("<w:").append(root).append(' ').append(W).append('>');
        int id = 1;
        for (String text : paragraphs) {
            sb.append("<w:").append(element).append(" w:id=\"").append(id++).append("\">")
                    .append(paragraph(text)).append("</w:").append(element).append('>');
        }
        return sb.append("</w:").append(root).append('>').toString();
    }

    /** Any part, as it is. */
    public Docx part(String name, String content) {
        parts.put(name, content);
        return this;
    }

    public byte[] build() {
        ZipWriter zip = new ZipWriter();
        for (Map.Entry<String, String> part : parts.entrySet()) {
            zip.add(part.getKey(), part.getValue());
        }
        return zip.build();
    }
}
