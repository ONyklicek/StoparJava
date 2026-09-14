package cz.nyoncode.stopar.ui.theme;

import cz.nyoncode.stopar.core.annotation.Immutable;

import java.awt.Color;

/**
 * The colours of one theme. The mark on a match and the accent are the two that must not be left to
 * the system: the mark is the same amber pen in both themes, laid down thinner on white and opaque on
 * a dark pane, and the accent is the ink of the theme — near-black on a light window, near-white on a
 * dark one — so the Hledat button reads in both.
 */
@Immutable
public final class Palette {

    public final boolean dark;

    /** The window behind the panes. */
    public final Color window;
    /** A pane laid on the window: the cards, the table, the preview. */
    public final Color surface;
    /** A strip raised above the pane: the occurrence bar, the mode switch, a hovered row. */
    public final Color raised;
    /** Hairlines between rows and around panes. */
    public final Color border;
    /** The border of an input field. */
    public final Color inputBorder;
    /** Background of an input field. */
    public final Color input;

    public final Color text;
    /** Section captions, column headers, the path of a file. */
    public final Color muted;
    /** Context around a passage, placeholders, notes. */
    public final Color faint;
    public final Color disabled;

    public final Color accent;
    public final Color accentHover;
    public final Color accentPressed;
    public final Color onAccent;

    /** The mark behind a match. */
    public final Color highlight;
    /** The current match, and the occurrence map. */
    public final Color signal;
    /** Text written on the mark. */
    public final Color highlightInk;

    /** The selected row: the brand green, barely there. */
    public final Color selection;
    /** The bar at the left edge of the selected row. */
    public final Color selectionEdge;
    public final Color hover;
    /** Something that needs attention: errors, "Zastavit". */
    public final Color caution;
    public final Color focus;

    private Palette(boolean dark, int window, int surface, int raised, int border, int inputBorder, int input,
                    int text, int muted, int faint, int disabled,
                    int accent, int accentHover, int accentPressed, int onAccent,
                    int highlightArgb, int signal, int highlightInk,
                    int selection, int selectionEdge, int hover, int caution, int focus) {
        this.dark = dark;
        this.window = new Color(window);
        this.surface = new Color(surface);
        this.raised = new Color(raised);
        this.border = new Color(border);
        this.inputBorder = new Color(inputBorder);
        this.input = new Color(input);
        this.text = new Color(text);
        this.muted = new Color(muted);
        this.faint = new Color(faint);
        this.disabled = new Color(disabled);
        this.accent = new Color(accent);
        this.accentHover = new Color(accentHover);
        this.accentPressed = new Color(accentPressed);
        this.onAccent = new Color(onAccent);
        this.highlight = new Color(highlightArgb, true);
        this.signal = new Color(signal);
        this.highlightInk = new Color(highlightInk);
        this.selection = new Color(selection);
        this.selectionEdge = new Color(selectionEdge);
        this.hover = new Color(hover);
        this.caution = new Color(caution);
        this.focus = new Color(focus);
    }

    /** A wash over white; the text under it stays the black it already was. */
    public static final Palette LIGHT = new Palette(false,
            0xF3F3F3, 0xFFFFFF, 0xF3F3F3, 0xE5E5E5, 0xCFCFCF, 0xFFFFFF,
            0x1A1A1A, 0x565656, 0x666666, 0xA0A0A0,
            0x1B1B1B, 0x303030, 0x454545, 0xFFFFFF,
            0x66E7A33C, 0xE7A33C, 0x1A1A1A,
            0xE3EFEA, 0x2F7A63, 0xF5F5F5, 0xC42B1C, 0x2F7A63);

    /**
     * The mark is opaque here on purpose. Translucent amber over a dark pane is a brown nothing reads
     * on, and how dark that brown comes out would depend on whichever row is behind it.
     */
    public static final Palette DARK = new Palette(true,
            0x202020, 0x2B2B2B, 0x3A3A3A, 0x3C3C3C, 0x555555, 0x323232,
            0xF2F2F2, 0xCCCCCC, 0xB0B0B0, 0x7A7A7A,
            0xF0F0F0, 0xFFFFFF, 0xD2D2D2, 0x1A1A1A,
            0xFFC28B39, 0xE7A33C, 0x1A1A1A,
            0x2F3D37, 0x5FB897, 0x333333, 0xFF99A4, 0x5FB897);

    public static Palette of(boolean dark) {
        return dark ? DARK : LIGHT;
    }
}
