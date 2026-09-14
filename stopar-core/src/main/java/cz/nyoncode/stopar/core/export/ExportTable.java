package cz.nyoncode.stopar.core.export;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.model.FileResult;
import cz.nyoncode.stopar.core.model.Hit;
import cz.nyoncode.stopar.core.util.Lists;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * The rows every export format writes: one per file (its first hit) or one per hit. The formats
 * differ only in how they put these rows on disk, so the columns cannot drift between CSV and XLSX.
 */
@Immutable
public final class ExportTable {

    private static final List<String> ALL_HEADERS = Lists.of(
            "Soubor", "Typ", "Nálezů", "Umístění", "Náhled", "Změněno", "Vytvořeno", "Velikost", "Složka", "Poznámka");

    /**
     * The one column that carries text out of the document itself. It can be left out — and it is left
     * out whole, not filled with blanks: an empty column reads as a fault rather than as a decision.
     */
    private static final int PREVIEW_COLUMN = 4;

    private final List<String> headers;
    private final List<List<String>> rows;

    private ExportTable(List<String> headers, List<List<String>> rows) {
        this.headers = headers;
        this.rows = rows;
    }

    public static ExportTable of(Iterable<FileResult> results, boolean allHits, boolean withText) {
        List<String> headers = withText ? ALL_HEADERS : without(ALL_HEADERS);
        List<List<String>> rows = new ArrayList<>();
        for (FileResult result : results) {
            if (allHits) {
                int written = 0;
                for (Hit hit : result.hits()) {
                    written++;
                    // The note goes on the first row of the file, where it is read.
                    rows.add(row(result, hit, written == 1 ? note(result) : "", withText));
                }
                if (written == 0) {
                    rows.add(row(result, null, note(result), withText));
                }
            } else {
                rows.add(row(result, result.firstHit(), note(result), withText));
            }
        }
        return new ExportTable(headers, rows);
    }

    public List<String> headers() {
        return headers;
    }

    public List<List<String>> rows() {
        return rows;
    }

    /**
     * Says so when the file holds more matches than the sheet lists. Without it the count column and
     * the number of rows disagree, and the file looks wrong rather than trimmed.
     */
    private static String note(FileResult result) {
        int kept = result.keptMatches();
        if (kept >= result.hitCount()) {
            return "";
        }
        return "vypsáno prvních " + kept + " z " + result.hitCount() + " výskytů";
    }

    private static List<String> row(FileResult result, @Nullable Hit hit, String note, boolean withText) {
        List<String> row = Lists.of(
                result.fileName(),
                result.type(),
                String.valueOf(result.hitCount()),
                hit == null ? "" : hit.location(),
                hit == null ? "" : hit.previewMarked(),
                time(result.modified()),
                time(result.created()),
                result.sizeText(),
                result.folder(),
                note);
        return withText ? row : without(row);
    }

    private static List<String> without(List<String> row) {
        List<String> copy = new ArrayList<>(row);
        copy.remove(PREVIEW_COLUMN);
        return Lists.copyOf(copy);
    }

    /** "dd.MM.yyyy HH:mm", blank for an unknown time. */
    public static String time(long millis) {
        if (millis == FileResult.UNKNOWN_TIME) {
            return "";
        }
        return new SimpleDateFormat("dd.MM.yyyy HH:mm").format(new Date(millis));
    }
}
