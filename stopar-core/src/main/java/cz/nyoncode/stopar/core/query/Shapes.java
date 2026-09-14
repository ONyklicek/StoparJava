package cz.nyoncode.stopar.core.query;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.util.Lists;

import java.util.List;

/** The shapes that ship, and looking one up by name. */
public final class Shapes {

    /**
     * What ships. The first four are things anybody might look for; the rest are the ones an office
     * wants. Nothing here is load-bearing — the list is meant to be edited.
     */
    public static final List<Shape> BUILT_IN = Lists.of(
            new Shape("e-mailová adresa", "[\\w.+-]+@[\\w-]+\\.[\\w.-]+", "kdokoli@kdekoli.cz", false),
            new Shape("webová adresa", "(?:https?://|www\\.)[\\w./?=&%#-]+", "www.priklad.cz", false),
            new Shape("telefonní číslo", "(?:\\+420\\s?)?\\d{3}\\s?\\d{3}\\s?\\d{3}", "606 123 456"),
            new Shape("čas", "\\d{1,2}:\\d{2}(?::\\d{2})?", "14:30"),
            new Shape("PSČ", "\\d{3}\\s?\\d{2}", "602 00"),
            new Shape("IČO", "\\d{8}", "27604977"),
            new Shape("DIČ", "CZ\\d{8,10}", "CZ27604977"),
            new Shape("číslo účtu", "\\d{1,6}-?\\d{2,10}/\\d{4}", "19-2000145399/0800"),
            new Shape("IBAN", "CZ\\d{2}\\s?(?:\\d{4}\\s?){4}\\d{4}", "CZ65 0800 0000 1920 0014 5399"),
            new Shape("číslo zakázky", "\\d{4}/\\d{1,3}", "2026/14"),
            new Shape("SPZ", "\\d[A-Z]\\d\\s?\\d{4}", "1B2 3456"));

    private Shapes() {
    }

    /** The shape of that name from the list given, or null when it is not in it. */
    public static @Nullable Shape named(List<Shape> shapes, @Nullable String name) {
        if (name == null) {
            return null;
        }
        for (Shape shape : shapes) {
            if (shape.name().equals(name)) {
                return shape;
            }
        }
        return null;
    }
}
