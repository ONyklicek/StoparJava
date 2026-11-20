package cz.nyoncode.stopar.ui.theme;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.text.LogLevel;
import cz.nyoncode.stopar.core.text.TokenKind;

import java.awt.Color;

/**
 * The inks of code, data and logs, one set for each theme. Muted rather than loud: a log is read for
 * minutes at a time, and only errors and warnings are meant to shout. Every ink keeps a contrast of at
 * least 4.5:1 against the surface it is drawn on.
 */
public final class SyntaxColors {

    private SyntaxColors() {
    }

    /** The ink of a kind of token, or null for the ordinary text colour. */
    public static @Nullable Color of(TokenKind kind) {
        Palette p = Theme.palette();
        boolean dark = p.dark;
        Color ink;
        switch (kind) {
            case TAG:
            case KEY:
                ink = dark ? new Color(0x7AB0FF) : new Color(0x1F57A8);
                break;
            case ATTRIBUTE:
                ink = dark ? new Color(0xC9A2FF) : new Color(0x7B3FB0);
                break;
            case STRING:
                ink = dark ? new Color(0x8DD694) : new Color(0x1E7A2F);
                break;
            case NUMBER:
            case ENTITY:
                ink = dark ? new Color(0xF2A866) : new Color(0xA44A00);
                break;
            case CONSTANT:
            case KEYWORD:
                ink = dark ? new Color(0xFF8FC8) : new Color(0x9C2468);
                break;
            case COMMENT:
            case STACK:
            case LEVEL_TRACE:
                ink = dark ? new Color(0x8B939C) : new Color(0x6B7280);
                break;
            case PUNCTUATION:
                ink = dark ? new Color(0x9AA3AD) : new Color(0x5B6470);
                break;
            case TIMESTAMP:
                ink = dark ? new Color(0x5FC8B9) : new Color(0x0B6E63);
                break;
            case LEVEL_ERROR:
            case EXCEPTION:
                ink = dark ? new Color(0xFF7B7B) : new Color(0xC21F1F);
                break;
            case LEVEL_WARNING:
                ink = dark ? new Color(0xFFBE5C) : new Color(0x9A5800);
                break;
            case LEVEL_INFO:
            case URL:
                ink = dark ? new Color(0x6CB8FF) : new Color(0x1559B5);
                break;
            case LEVEL_DEBUG:
                ink = dark ? new Color(0xA7AFB8) : new Color(0x59616B);
                break;
            case THREAD:
                ink = dark ? new Color(0xB7A3E8) : new Color(0x66489E);
                break;
            case LOGGER:
                ink = dark ? new Color(0x67C2B5) : new Color(0x0E6C64);
                break;
            default:
                return null;
        }
        return Contrast.readable(ink, p.surface);
    }

    /** Whether a kind is drawn in bold. */
    public static boolean bold(TokenKind kind) {
        return kind == TokenKind.LEVEL_ERROR || kind == TokenKind.LEVEL_WARNING;
    }

    /** Whether a kind is drawn in italics. */
    public static boolean italic(TokenKind kind) {
        return kind == TokenKind.COMMENT;
    }

    /** The tint behind a whole log line of this level, or null for none. */
    public static @Nullable Color rowTint(@Nullable LogLevel level) {
        if (level == null) {
            return null;
        }
        boolean dark = Theme.palette().dark;
        switch (level) {
            case ERROR:
                return dark ? new Color(0x3B2226) : new Color(0xFDEDED);
            case WARNING:
                return dark ? new Color(0x3A3121) : new Color(0xFFF6E3);
            default:
                return null;
        }
    }

    /** The colour of the stripe at the left edge of a log line. */
    public static @Nullable Color stripe(@Nullable LogLevel level) {
        return level == null ? null : of(level.kind());
    }
}
