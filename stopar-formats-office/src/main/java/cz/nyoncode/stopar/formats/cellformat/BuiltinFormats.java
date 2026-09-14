package cz.nyoncode.stopar.formats.cellformat;

import cz.nyoncode.stopar.core.annotation.Nullable;

/**
 * The number formats Excel ships with. A workbook stores only their number, never their code, so
 * the table has to come from somewhere: this is the one Apache POI and NPOI carry.
 */
public final class BuiltinFormats {

    private static final @Nullable String[] FORMATS = {
            "General",
            "0",
            "0.00",
            "#,##0",
            "#,##0.00",
            "\"$\"#,##0_);(\"$\"#,##0)",
            "\"$\"#,##0_);[Red](\"$\"#,##0)",
            "\"$\"#,##0.00_);(\"$\"#,##0.00)",
            "\"$\"#,##0.00_);[Red](\"$\"#,##0.00)",
            "0%",
            "0.00%",
            "0.00E+00",
            "# ?/?",
            "# ??/??",
            "m/d/yy",
            "d-mmm-yy",
            "d-mmm",
            "mmm-yy",
            "h:mm AM/PM",
            "h:mm:ss AM/PM",
            "h:mm",
            "h:mm:ss",
            "m/d/yy h:mm",
            // 0x17 to 0x24 are reserved for international formats and have no code of their own
            null, null, null, null, null, null, null, null, null, null, null, null, null, null,
            "#,##0_);(#,##0)",
            "#,##0_);[Red](#,##0)",
            "#,##0.00_);(#,##0.00)",
            "#,##0.00_);[Red](#,##0.00)",
            "_(* #,##0_);_(* (#,##0);_(* \"-\"_);_(@_)",
            "_(\"$\"* #,##0_);_(\"$\"* (#,##0);_(\"$\"* \"-\"_);_(@_)",
            "_(* #,##0.00_);_(* (#,##0.00);_(* \"-\"??_);_(@_)",
            "_(\"$\"* #,##0.00_);_(\"$\"* (#,##0.00);_(\"$\"* \"-\"??_);_(@_)",
            "mm:ss",
            "[h]:mm:ss",
            "mm:ss.0",
            "##0.0E+0",
            "@"
    };

    private BuiltinFormats() {
    }

    /** The code of a built-in format, or null when the id is not one or is reserved. */
    public static @Nullable String get(int id) {
        return id >= 0 && id < FORMATS.length ? FORMATS[id] : null;
    }
}
