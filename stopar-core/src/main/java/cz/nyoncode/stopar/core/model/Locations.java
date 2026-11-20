package cz.nyoncode.stopar.core.model;

import cz.nyoncode.stopar.core.annotation.Nullable;

/**
 * Where a match sat when it was not in the text of the document at all. The engine writes these and
 * the preview reads them back, so the wording in the panel cannot drift away from the list.
 */
public final class Locations {

    public static final String FILE_NAME = "Název souboru";
    public static final String FOLDER_NAME = "Název složky";

    /** What starts the location of a match inside a file in a ZIP archive. */
    public static final String ARCHIVE = "[zip] ";

    /** What separates the path inside the archive from the place in that file. */
    public static final String ARCHIVE_SEPARATOR = " → ";

    private Locations() {
    }

    /** The prefix for everything found in one file of an archive: {@code "[zip] smlouvy/a.docx → "}. */
    public static String inArchive(String entryPath) {
        return ARCHIVE + entryPath + ARCHIVE_SEPARATOR;
    }

    /**
     * The path inside the archive a location points into, or null when the location is not inside an
     * archive. Exporting the found files takes these files out of the archive, not the whole of it.
     */
    public static @Nullable String archiveEntry(@Nullable String location) {
        if (location == null || !location.startsWith(ARCHIVE)) {
            return null;
        }
        int separator = location.indexOf(ARCHIVE_SEPARATOR, ARCHIVE.length());
        if (separator <= ARCHIVE.length()) {
            return null;
        }
        return location.substring(ARCHIVE.length(), separator);
    }
}
