package cz.nyoncode.stopar.formats.ooxml;

import cz.nyoncode.stopar.core.io.ZipArchive;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Finding and reading the parts of a package. */
final class Parts {

    private Parts() {
    }

    /**
     * The parts whose path starts and ends as given, ordered by the number in their name and then by
     * path: header2 before header10, which plain sorting would not give.
     */
    static List<ZipArchive.Entry> ordered(ZipArchive zip, String prefix, String suffix) {
        List<ZipArchive.Entry> found = new ArrayList<>();
        for (ZipArchive.Entry entry : zip.entries()) {
            String name = entry.fullName();
            if (name.regionMatches(true, 0, prefix, 0, prefix.length())
                    && name.length() >= suffix.length()
                    && name.regionMatches(true, name.length() - suffix.length(), suffix, 0, suffix.length())) {
                found.add(entry);
            }
        }
        // A stable sort keeps the archive's own order among equals, as LINQ's OrderBy did.
        Collections.sort(found, (a, b) -> {
            int byNumber = Integer.compare(numberIn(a.name()), numberIn(b.name()));
            return byNumber != 0 ? byNumber : String.CASE_INSENSITIVE_ORDER.compare(a.fullName(), b.fullName());
        });
        return found;
    }

    /** Every digit of a name read as one number: 3 for "slide3.xml", 0 when there is none or it does not fit. */
    static int numberIn(String name) {
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (Character.isDigit(c)) {
                digits.append(c);
            }
        }
        if (digits.length() == 0 || digits.length() > 10) {
            return 0;
        }
        long value = 0;
        for (int i = 0; i < digits.length(); i++) {
            char c = digits.charAt(i);
            if (c < '0' || c > '9') {
                return 0;
            }
            value = value * 10 + (c - '0');
        }
        return value > Integer.MAX_VALUE ? 0 : (int) value;
    }
}
