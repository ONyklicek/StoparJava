package cz.nyoncode.stopar.formats.support;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A document part that unpacks into more than any real one is given up instead of filling the memory. */
class XmlCursorLimitTest {

    private static byte[] part(int textBytes) {
        StringBuilder xml = new StringBuilder("<w:document xmlns:w=\"urn:w\"><w:p><w:t>");
        for (int i = 0; i < textBytes; i++) {
            xml.append('x');
        }
        return xml.append("</w:t></w:p></w:document>").toString().getBytes(StandardCharsets.UTF_8);
    }

    private static void readAll(XmlCursor cursor) throws Exception {
        try (XmlCursor c = cursor) {
            while (c.next() != XmlCursor.DONE) {
                // reading through
            }
        }
    }

    @Test
    @DisplayName("Under the cap it reads; over it the read fails instead of growing without end")
    void partIsCapped() throws Exception {
        readAll(XmlCursor.open(new ByteArrayInputStream(part(50_000)), 1_000_000));
        IOException failure = assertThrows(IOException.class,
                () -> readAll(XmlCursor.open(new ByteArrayInputStream(part(2_000_000)), 1_000_000)));
        assertTrue(failure.getMessage().contains("po rozbalení"), failure.getMessage());
    }
}
