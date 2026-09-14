package cz.nyoncode.stopar.core.export;

import cz.nyoncode.stopar.core.annotation.ThreadSafe;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * CSV the way Czech Excel opens it: UTF-8 with a byte-order mark (without it Excel mangles the
 * diacritics), a semicolon between values and CRLF line ends.
 */
@ThreadSafe
public final class CsvResultWriter implements ResultWriter {

    @Override
    public String id() {
        return "csv";
    }

    @Override
    public String extension() {
        return ".csv";
    }

    @Override
    public String description() {
        return "CSV pro Excel";
    }

    @Override
    public void write(ExportTable table, OutputStream out) throws IOException {
        Writer writer = new BufferedWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8));
        writer.write('\uFEFF');
        line(writer, table.headers());
        for (List<String> row : table.rows()) {
            line(writer, row);
        }
        writer.flush();
    }

    private static void line(Writer writer, List<String> values) throws IOException {
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                writer.write(';');
            }
            writer.write(escape(values.get(i)));
        }
        writer.write("\r\n");
    }

    /**
     * Quotes for the separator and, ahead of that, defuses CSV injection: a value opening with = + @
     * (or a leading minus) is executed as a formula by Excel on open.
     */
    static String escape(String value) {
        String text = value;
        if (!text.isEmpty()) {
            char first = text.charAt(0);
            if (first == '=' || first == '+' || first == '@' || first == '-' || first == '\t' || first == '\r') {
                text = "'" + text;
            }
        }
        if (text.indexOf('"') >= 0) {
            text = text.replace("\"", "\"\"");
        }
        if (text.indexOf(';') >= 0 || text.indexOf('"') >= 0 || text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0) {
            return "\"" + text + "\"";
        }
        return text;
    }
}
