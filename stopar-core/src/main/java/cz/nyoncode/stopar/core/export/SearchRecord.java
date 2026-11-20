package cz.nyoncode.stopar.core.export;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.model.ScanError;
import cz.nyoncode.stopar.core.query.Join;
import cz.nyoncode.stopar.core.query.Query;
import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.core.util.Plural;
import cz.nyoncode.stopar.core.util.Texts;
import cz.nyoncode.stopar.core.util.Version;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * The record of a search packed with what it found: when, where, what for and with which switches,
 * and for each packed file the place it came from. Whoever opens the archive in a year's time still
 * knows what it is an answer to.
 */
public final class SearchRecord {

    private static final String NL = "\r\n";

    private SearchRecord() {
    }

    /**
     * The record as text, with a byte order mark so Notepad reads the accents right.
     *
     * @param packed   pairs of the path in the archive and the place it came from
     * @param listName the name the list of findings has in the archive, or null when there is none
     */
    public static String text(SearchOptions search, int found, List<String[]> packed, List<ScanError> skipped,
                              @Nullable String listName) {
        return text(search, found, packed, skipped, listName, new Date());
    }

    static String text(SearchOptions search, int found, List<String[]> packed, List<ScanError> skipped,
                       @Nullable String listName, Date when) {
        StringBuilder out = new StringBuilder("﻿");
        line(out, "Stopař " + Version.current() + " – záznam o hledání");
        line(out, "");
        line(out, "Datum:        " + new SimpleDateFormat("d. M. yyyy H:mm:ss", new Locale("cs", "CZ")).format(when));
        line(out, "Hledáno:      " + mode(search));
        line(out, "Nastavení:    " + switches(search));
        if (Texts.hasText(search.getExtensions())) {
            line(out, "Přípony:      " + search.getExtensions());
        }
        if (Texts.hasText(search.getExcludedFolders())) {
            line(out, "Bez složek:   " + search.getExcludedFolders());
        }
        if (Texts.hasText(search.getExcludedFiles())) {
            line(out, "Bez souborů:  " + search.getExcludedFiles());
        }
        line(out, "");

        line(out, "Složky:");
        for (String root : search.rootList()) {
            line(out, "  " + root);
        }
        line(out, "");

        Query composed = search.getComposed();
        List<String> terms = search.termList();
        if (composed != null && !composed.isEmpty()) {
            line(out, "Sestavený dotaz:");
            line(out, "  " + composed.describe());
        } else {
            line(out, terms.size() <= 1 ? "Hledaný výraz:"
                    : "Hledané výrazy (" + terms.size() + ", soubor musí obsahovat "
                    + (search.getTermJoin() == Join.ALL ? "všechny" : "kterýkoli z nich") + "):");
            for (String term : terms) {
                line(out, "  " + term);
            }
        }
        line(out, "");

        line(out, "Nalezeno: " + Plural.count(found, "soubor", "soubory", "souborů")
                + ", zabaleno: " + Plural.count(packed.size(), "soubor", "soubory", "souborů") + ".");
        if (listName != null) {
            line(out, "Seznam nálezů s ukázkami je v souboru " + listName + ".");
        }
        line(out, "");
        line(out, "Obsah archivu (cesta v archivu ← původní umístění):");
        for (String[] pair : packed) {
            line(out, "  " + pair[0]);
            line(out, "      ← " + pair[1]);
        }
        if (!skipped.isEmpty()) {
            line(out, "");
            line(out, "Nepodařilo se přidat:");
            for (ScanError error : skipped) {
                line(out, "  " + error.path() + " – " + error.reason());
            }
        }
        return out.toString();
    }

    private static String mode(SearchOptions search) {
        switch (search.getMode()) {
            case FILE_NAMES:
                return search.isSearchZip() ? "v názvech souborů, i uvnitř archivů ZIP" : "v názvech souborů";
            case CONTENT:
                return search.isSearchZip() ? "v obsahu souborů, i uvnitř archivů ZIP" : "v obsahu souborů";
            default:
                return search.isSearchZip() ? "v názvech i v obsahu souborů, i uvnitř archivů ZIP"
                        : "v názvech i v obsahu souborů";
        }
    }

    private static String switches(SearchOptions search) {
        List<String> parts = new ArrayList<>();
        parts.add(search.isCaseSensitive() ? "rozlišovat velikost písmen" : "bez ohledu na velikost písmen");
        parts.add(search.isIgnoreDiacritics() ? "bez ohledu na diakritiku" : "s diakritikou");
        if (search.isWholeWord()) {
            parts.add("celé slovo");
        }
        if (search.isUseRegex()) {
            parts.add("regulární výraz");
        }
        parts.add(search.isIncludeSubfolders() ? "včetně podsložek" : "bez podsložek");
        if (search.isIncludeHidden()) {
            parts.add("i skryté soubory");
        }
        return String.join(", ", parts);
    }

    private static void line(StringBuilder out, String text) {
        out.append(text).append(NL);
    }
}
