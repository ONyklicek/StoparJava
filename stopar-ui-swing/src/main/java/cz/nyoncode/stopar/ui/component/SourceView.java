package cz.nyoncode.stopar.ui.component;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.model.MatchSpan;
import cz.nyoncode.stopar.core.preview.SourceSlice;
import cz.nyoncode.stopar.core.text.Highlighter;
import cz.nyoncode.stopar.core.text.Syntax;
import cz.nyoncode.stopar.core.text.Token;
import cz.nyoncode.stopar.core.text.TokenKind;
import cz.nyoncode.stopar.ui.theme.Contrast;
import cz.nyoncode.stopar.ui.theme.Fonts;
import cz.nyoncode.stopar.ui.theme.Palette;
import cz.nyoncode.stopar.ui.theme.SyntaxColors;
import cz.nyoncode.stopar.ui.theme.Theme;

import javax.swing.BorderFactory;
import javax.swing.JTextPane;
import javax.swing.JViewport;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultStyledDocument;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import java.awt.Color;
import java.awt.Container;
import java.awt.Font;
import java.awt.Rectangle;
import java.util.List;

/**
 * A text file's own lines around a match: numbered, indented as written, coloured by what they are —
 * markup, data, configuration, code or a log — with the matches marked over the colours. Lines do not
 * wrap; a long one scrolls sideways, as it would in an editor.
 */
public final class SourceView extends JTextPane {

    private static final long serialVersionUID = 1L;

    private final float fontSize;
    private transient @Nullable SourceSlice slice;
    private int current;
    private int currentStart = -1;
    private int targetStart = -1;

    public SourceView(float fontSize) {
        this.fontSize = fontSize;
        setEditable(false);
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(8, 6, 8, 12));
    }

    /** Shows the lines, with match {@code current} of the target line as the one being looked at. */
    public void show(SourceSlice value, int currentMatch) {
        slice = value;
        current = currentMatch;
        rebuild();
    }

    @Override
    public void updateUI() {
        super.updateUI();
        if (slice != null) {
            rebuild();
        }
    }

    /** Lines keep their length; the view grows sideways instead of wrapping them. */
    @Override
    public boolean getScrollableTracksViewportWidth() {
        Container parent = getParent();
        return parent instanceof JViewport && getUI().getPreferredSize(this).width <= parent.getWidth();
    }

    /** Where the match being looked at is, for scrolling it into view. */
    public @Nullable Rectangle currentBounds() {
        int offset = currentStart >= 0 ? currentStart : Math.max(0, targetStart);
        try {
            return modelToView(offset);
        } catch (BadLocationException e) {
            return null;
        }
    }

    private void rebuild() {
        SourceSlice value = slice;
        DefaultStyledDocument doc = new DefaultStyledDocument();
        currentStart = -1;
        targetStart = -1;
        if (value == null) {
            setDocument(doc);
            return;
        }
        Palette p = Theme.palette();
        Font mono = Fonts.mono(fontSize);
        int widest = 1;
        for (SourceSlice.Line line : value.lines()) {
            widest = Math.max(widest, String.valueOf(line.number()).length());
        }
        Color gutter = p.dark ? Contrast.mix(p.faint, p.surface, 0.3) : Contrast.mix(p.faint, p.surface, 0.25);
        try {
            if (value.reformatted()) {
                doc.insertString(doc.getLength(), "Řádek " + value.reformattedLine()
                        + " je velmi dlouhý – zobrazen naformátovaný výřez kolem nálezu.\n",
                        style(mono, p.faint, null, false, true, -1f));
            }
            Highlighter.State state = new Highlighter.State();
            List<SourceSlice.Line> lines = value.lines();
            for (int i = 0; i < lines.size(); i++) {
                SourceSlice.Line line = lines.get(i);
                boolean target = i == value.target();
                String number = line.number() > 0 ? String.valueOf(line.number()) : "·";
                StringBuilder padded = new StringBuilder();
                for (int k = number.length(); k < widest; k++) {
                    padded.append(' ');
                }
                padded.append(number).append("  ");
                if (target) {
                    targetStart = doc.getLength();
                }
                doc.insertString(doc.getLength(), padded.toString(),
                        style(mono, target ? p.text : gutter, null, target, false, -1f));
                addLine(doc, line, value.syntax(), state, target, mono, p);
                if (i < lines.size() - 1) {
                    doc.insertString(doc.getLength(), "\n", style(mono, p.text, null, false, false, 0));
                }
            }
        } catch (BadLocationException e) {
            // offsets come from the document itself
        }
        setDocument(doc);
    }

    /** One line: each character takes the ink of its token, and a match its marker over that. */
    private void addLine(DefaultStyledDocument doc, SourceSlice.Line line, Syntax syntax, Highlighter.State state,
                         boolean target, Font mono, Palette p) throws BadLocationException {
        String text = line.text();
        if (text.isEmpty()) {
            return;
        }
        TokenKind[] kinds = new TokenKind[text.length()];
        for (Token token : Highlighter.line(syntax, text, state)) {
            for (int k = token.start(); k < token.end() && k < kinds.length; k++) {
                kinds[k] = token.kind();
            }
        }
        int[] mark = new int[text.length()];
        List<MatchSpan> matches = line.matches();
        int currentMatch = Math.max(0, Math.min(current, matches.size() - 1));
        for (int m = 0; m < matches.size(); m++) {
            MatchSpan span = matches.get(m);
            for (int k = Math.max(0, span.start()); k < span.end() && k < mark.length; k++) {
                mark[k] = target && m == currentMatch ? 2 : 1;
            }
        }
        int start = 0;
        while (start < text.length()) {
            int end = start + 1;
            while (end < text.length() && kinds[end] == kinds[start] && mark[end] == mark[start]) {
                end++;
            }
            if (mark[start] == 2 && currentStart < 0) {
                currentStart = doc.getLength();
            }
            TokenKind kind = kinds[start];
            Color ink = kind == null ? null : SyntaxColors.of(kind);
            SimpleAttributeSet set;
            if (mark[start] == 2) {
                set = style(mono, p.highlightInk, p.signal, true, false, 0);
            } else if (mark[start] == 1) {
                set = style(mono, p.highlightInk, p.highlight, false, false, 0);
            } else {
                set = style(mono, ink == null ? p.text : ink, null, kind != null && SyntaxColors.bold(kind),
                        kind != null && SyntaxColors.italic(kind), 0);
            }
            doc.insertString(doc.getLength(), text.substring(start, end), set);
            start = end;
        }
    }

    private static SimpleAttributeSet style(Font font, Color foreground, @Nullable Color background, boolean bold,
                                            boolean italic, float sizeDelta) {
        SimpleAttributeSet set = new SimpleAttributeSet();
        StyleConstants.setFontFamily(set, font.getFamily());
        StyleConstants.setFontSize(set, Math.round(font.getSize2D() + sizeDelta));
        StyleConstants.setForeground(set, foreground);
        if (background != null) {
            StyleConstants.setBackground(set, Contrast.flatten(background, Theme.palette().surface));
        }
        StyleConstants.setBold(set, bold);
        StyleConstants.setItalic(set, italic);
        return set;
    }
}
