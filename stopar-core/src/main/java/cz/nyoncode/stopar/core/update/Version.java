package cz.nyoncode.stopar.core.update;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.annotation.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * A version number of two to four numeric parts, compared part by part so 1.10.0 is newer than
 * 1.2.0. A missing part counts as less than zero, as it did in .NET: 1.3.0 is older than 1.3.0.0.
 */
@Immutable
public final class Version implements Comparable<Version> {

    private static final Version CURRENT = readCurrent();

    private final int[] parts;

    private Version(int[] parts) {
        this.parts = parts;
    }

    /** The version this build reports; the About box shows the same number. */
    public static Version current() {
        return CURRENT;
    }

    /** Two to four non-negative numbers separated by dots, or null. */
    public static @Nullable Version parse(@Nullable String text) {
        if (text == null) {
            return null;
        }
        String[] pieces = text.trim().split("\\.", -1);
        if (pieces.length < 2 || pieces.length > 4) {
            return null;
        }
        int[] parts = new int[pieces.length];
        for (int i = 0; i < pieces.length; i++) {
            String piece = pieces[i];
            if (piece.isEmpty() || piece.length() > 9) {
                return null;
            }
            for (int k = 0; k < piece.length(); k++) {
                if (piece.charAt(k) < '0' || piece.charAt(k) > '9') {
                    return null;
                }
            }
            parts[i] = Integer.parseInt(piece);
        }
        return new Version(parts);
    }

    private static Version readCurrent() {
        try (InputStream in = Version.class.getResourceAsStream("version.properties")) {
            if (in != null) {
                Properties properties = new Properties();
                properties.load(in);
                Version parsed = parse(properties.getProperty("version", "").replace("-SNAPSHOT", ""));
                if (parsed != null) {
                    return parsed;
                }
            }
        } catch (IOException e) {
            // fall through to the placeholder
        }
        return new Version(new int[] {0, 0, 0});
    }

    @Override
    public int compareTo(Version other) {
        int length = Math.max(parts.length, other.parts.length);
        for (int i = 0; i < length; i++) {
            int mine = i < parts.length ? parts[i] : -1;
            int theirs = i < other.parts.length ? other.parts[i] : -1;
            if (mine != theirs) {
                return Integer.compare(mine, theirs);
            }
        }
        return 0;
    }

    @Override
    public boolean equals(@Nullable Object o) {
        return o instanceof Version && compareTo((Version) o) == 0;
    }

    @Override
    public int hashCode() {
        return java.util.Arrays.hashCode(parts);
    }

    /** "1.3.0". */
    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) {
                sb.append('.');
            }
            sb.append(parts[i]);
        }
        return sb.toString();
    }

    /** The first three parts, as installers and the About box write a version. */
    public String toShortString() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 3; i++) {
            if (i > 0) {
                sb.append('.');
            }
            sb.append(i < parts.length ? parts[i] : 0);
        }
        return sb.toString();
    }
}
