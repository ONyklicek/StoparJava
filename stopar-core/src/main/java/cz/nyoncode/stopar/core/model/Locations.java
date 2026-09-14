package cz.nyoncode.stopar.core.model;

/**
 * Where a match sat when it was not in the text of the document at all. The engine writes these and
 * the preview reads them back, so the wording in the panel cannot drift away from the list.
 */
public final class Locations {

    public static final String FILE_NAME = "Název souboru";
    public static final String FOLDER_NAME = "Název složky";

    private Locations() {
    }
}
