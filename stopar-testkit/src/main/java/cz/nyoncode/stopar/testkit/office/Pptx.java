package cz.nyoncode.stopar.testkit.office;

import java.util.LinkedHashMap;
import java.util.Map;

/** A PowerPoint package: slides and speaker notes, each paragraph a {@code a:p}. */
public final class Pptx {

    private static final String DECLARATION = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>";
    private static final String NAMESPACES = "xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\" "
            + "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\"";

    private final Map<String, String> parts = new LinkedHashMap<>();
    private int slides;

    public Pptx() {
        parts.put("[Content_Types].xml", Docx.TYPES);
    }

    /** The next slide, numbered from 1. */
    public Pptx slide(String... paragraphs) {
        slides++;
        parts.put("ppt/slides/slide" + slides + ".xml", DECLARATION + "<p:sld " + NAMESPACES + "><p:cSld><p:spTree><p:sp><p:txBody>"
                + paragraphs(paragraphs) + "</p:txBody></p:sp></p:spTree></p:cSld></p:sld>");
        return this;
    }

    /** Speaker notes for a slide. */
    public Pptx notes(int slide, String... paragraphs) {
        parts.put("ppt/notesSlides/notesSlide" + slide + ".xml", DECLARATION + "<p:notes " + NAMESPACES
                + "><p:cSld><p:spTree><p:sp><p:txBody>" + paragraphs(paragraphs) + "</p:txBody></p:sp></p:spTree></p:cSld></p:notes>");
        return this;
    }

    private static String paragraphs(String... texts) {
        StringBuilder sb = new StringBuilder();
        for (String text : texts) {
            sb.append("<a:p><a:r><a:t>").append(Bytes.xml(text)).append("</a:t></a:r></a:p>");
        }
        return sb.toString();
    }

    public byte[] build() {
        ZipWriter zip = new ZipWriter();
        for (Map.Entry<String, String> part : parts.entrySet()) {
            zip.add(part.getKey(), part.getValue());
        }
        return zip.build();
    }
}
