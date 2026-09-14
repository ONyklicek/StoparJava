package cz.nyoncode.stopar.core.util;

import java.util.Locale;

/** File name rules as the original application saw them (.NET {@code Path.GetExtension}). */
public final class FileNames {

    private FileNames() {
    }

    /**
     * The extension with its dot, as written: {@code ".docx"}, {@code ".gitignore"} for a dotfile,
     * empty for {@code Makefile} and for a name ending in a dot.
     */
    public static String extension(String name) {
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        int dot = name.lastIndexOf('.');
        if (dot <= slash || dot == name.length() - 1) {
            return "";
        }
        return name.substring(dot);
    }

    /** Lower-case extension with its dot. */
    public static String lowerExtension(String name) {
        return extension(name).toLowerCase(Locale.ROOT);
    }

    /** The last segment of a path using either separator. */
    public static String name(String path) {
        int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        return path.substring(slash + 1);
    }

    /** The name without its extension. */
    public static String withoutExtension(String name) {
        String ext = extension(name);
        return name.substring(0, name.length() - ext.length());
    }
}
