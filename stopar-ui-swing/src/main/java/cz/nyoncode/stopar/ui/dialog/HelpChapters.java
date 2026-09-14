package cz.nyoncode.stopar.ui.dialog;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.annotation.Nullable;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** The chapters of the help, in order: what the table of contents lists and the main window can ask for. */
final class HelpChapters {

    @Immutable
    static final class Chapter {
        final String id;
        final String title;

        Chapter(String id, String title) {
            this.id = id;
            this.title = title;
        }

        @Override
        public String toString() {
            return title;
        }
    }

    static final List<Chapter> ALL = Collections.unmodifiableList(Arrays.asList(
            new Chapter("start", "Rychlý start"),
            new Chapter("modes", "Režimy hledání"),
            new Chapter("options", "Přepínače a filtry"),
            new Chapter("regex", "Regulární výrazy"),
            new Chapter("locations", "Kde se nález našel"),
            new Chapter("formats", "Podporované formáty"),
            new Chapter("results", "Práce s výsledky"),
            new Chapter("export", "Export"),
            new Chapter("privacy", "Citlivá data"),
            new Chapter("errors", "Chyby a omezení"),
            new Chapter("keys", "Klávesové zkratky"),
            new Chapter("about", "O aplikaci")));

    private HelpChapters() {
    }

    /** The position of a chapter; null, blank or unknown means the top. Case does not matter. */
    static int indexOf(@Nullable String id) {
        if (id == null) {
            return 0;
        }
        String wanted = id.trim().toLowerCase(Locale.ROOT);
        for (int i = 0; i < ALL.size(); i++) {
            if (ALL.get(i).id.equals(wanted)) {
                return i;
            }
        }
        return 0;
    }
}
