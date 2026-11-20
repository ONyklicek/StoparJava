package cz.nyoncode.stopar.ui.util;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.ui.theme.FlatButtonUI;
import cz.nyoncode.stopar.ui.theme.FlatTextFieldUI;
import cz.nyoncode.stopar.ui.theme.Fonts;
import cz.nyoncode.stopar.ui.theme.Icons;
import cz.nyoncode.stopar.ui.theme.Theme;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JRootPane;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.JTextComponent;
import java.awt.Color;
import java.awt.Font;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.function.Supplier;

/** Small factories so every window builds its controls the same way. */
public final class Ui {

    private Ui() {
    }

    /** An uppercase section caption: "KDE HLEDAT". */
    /**
     * Text from a file — a file name, a sheet name, a passage — made safe for a Swing label, button or
     * tooltip. Swing renders any text that starts with {@code <html>} as HTML, and that HTML can load
     * images: a workbook with a sheet called {@code <html><img src="file://server/x">} would make
     * Windows connect to that server and hand it the user's credentials just by being previewed. A
     * zero-width space in front keeps it plain text and changes nothing that can be seen.
     */
    public static String plain(@Nullable String text) {
        if (text == null) {
            return "";
        }
        int i = 0;
        while (i < text.length() && Character.isWhitespace(text.charAt(i))) {
            i++;
        }
        return text.regionMatches(true, i, "<html", 0, 5) ? "\u200B" + text : text;
    }

    public static JLabel caption(String text) {
        JLabel label = new ThemedLabel(text, () -> Theme.palette().muted);
        label.setFont(Fonts.caption());
        return label;
    }

    /** Ordinary text in the muted colour. */
    public static JLabel muted(String text) {
        return new ThemedLabel(text, () -> Theme.palette().muted);
    }

    /** Small notes in the faint colour. */
    public static JLabel faint(String text) {
        JLabel label = new ThemedLabel(text, () -> Theme.palette().faint);
        label.setFont(Fonts.ui(12f));
        return label;
    }

    public static JLabel heading(String text, float size) {
        JLabel label = new ThemedLabel(text, () -> Theme.palette().text);
        label.setFont(Fonts.semibold(size));
        return label;
    }

    public static JButton button(String text, @Nullable String variant, ActionListener action) {
        JButton button = new JButton(text);
        if (variant != null) {
            button.putClientProperty(FlatButtonUI.VARIANT, variant);
            button.updateUI();
        }
        button.addActionListener(action);
        return button;
    }

    public static JButton iconButton(Icons.Glyph glyph, String tooltip, @Nullable String variant, ActionListener action) {
        JButton button = new JButton(Icons.glyph(glyph, 16));
        button.setToolTipText(tooltip);
        button.getAccessibleContext().setAccessibleName(tooltip);
        if (variant != null) {
            button.putClientProperty(FlatButtonUI.VARIANT, variant);
        }
        button.updateUI();
        button.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        button.addActionListener(action);
        return button;
    }

    public static JCheckBox check(String text, boolean selected) {
        JCheckBox box = new JCheckBox(text, selected);
        box.setOpaque(false);
        box.setIconTextGap(8);
        return box;
    }

    public static JTextField field(int columns, @Nullable String placeholder, boolean clearable) {
        JTextField field = new JTextField(columns);
        if (placeholder != null) {
            field.putClientProperty(FlatTextFieldUI.PLACEHOLDER, placeholder);
        }
        if (clearable) {
            field.putClientProperty(FlatTextFieldUI.CLEAR_BUTTON, Boolean.TRUE);
        }
        return field;
    }

    /** Runs the action whenever the text changes, however it changed. */
    public static void onChange(JTextComponent field, Runnable action) {
        field.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                action.run();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                action.run();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                action.run();
            }
        });
    }

    /** Binds a key anywhere in the window. */
    public static void key(JRootPane root, String stroke, String name, Runnable action) {
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(stroke), name);
        root.getActionMap().put(name, new AbstractAction() {
            private static final long serialVersionUID = 1L;

            @Override
            public void actionPerformed(ActionEvent e) {
                action.run();
            }
        });
    }

    public static Font withStyle(Font font, int style) {
        return font.deriveFont(style);
    }

    /** A label whose colour comes from the theme at paint time, so switching themes needs no bookkeeping. */
    public static final class ThemedLabel extends JLabel {
        private static final long serialVersionUID = 1L;

        private final transient Supplier<Color> colour;

        public ThemedLabel(String text, Supplier<Color> colour) {
            super(text);
            this.colour = colour;
        }

        @Override
        public Color getForeground() {
            return colour == null ? super.getForeground() : colour.get();
        }
    }

    /** The given icon, or none. */
    public static @Nullable Icon icon(Icons.@Nullable Glyph glyph, int size) {
        return glyph == null ? null : Icons.glyph(glyph, size);
    }
}
