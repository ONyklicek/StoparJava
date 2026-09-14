package cz.nyoncode.stopar.ui.component;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.model.MatchSpan;
import cz.nyoncode.stopar.core.model.Occurrence;
import cz.nyoncode.stopar.core.model.TextBlock;
import cz.nyoncode.stopar.core.preview.Context;
import cz.nyoncode.stopar.core.preview.Surroundings;
import cz.nyoncode.stopar.core.util.Chars;
import cz.nyoncode.stopar.core.util.Texts;
import cz.nyoncode.stopar.ui.theme.Contrast;
import cz.nyoncode.stopar.ui.theme.Palette;
import cz.nyoncode.stopar.ui.theme.Theme;

import javax.swing.BorderFactory;
import javax.swing.JTextPane;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultStyledDocument;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import java.awt.Color;
import java.awt.Font;
import java.awt.Rectangle;
import java.util.List;

/**
 * The passage of a document that matched, with every match marked and the current one in the signal
 * colour, and — once they have been read back from the file — the blocks around it in a quieter ink,
 * each with a small label saying where it came from. Cells of a spreadsheet row sit on one line.
 */
public final class PassageView extends JTextPane {

    private static final long serialVersionUID = 1L;

    private static final int CONTEXT_CHARS = 300;

    private transient @Nullable Occurrence occurrence;
    private transient @Nullable Surroundings surroundings;
    private int currentIndex = -1;
    private int passageStart = -1;
    private int currentStart = -1;

    public PassageView(float fontSize, float lineSpacing) {
        setEditable(false);
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        setFont(getFont().deriveFont(fontSize));
        SimpleAttributeSet paragraph = new SimpleAttributeSet();
        StyleConstants.setLineSpacing(paragraph, lineSpacing);
        setParagraphAttributes(paragraph, false);
    }

    public void show(@Nullable Occurrence value, int current, @Nullable Surroundings around) {
        this.occurrence = value;
        this.currentIndex = current;
        this.surroundings = around;
        rebuild();
    }

    /** The offset where the matched block starts, for scrolling it into view. */
    public int passageStart() {
        return Math.max(0, passageStart);
    }

    /** The rectangle of the current match, or of the passage start. */
    public @Nullable Rectangle currentBounds() {
        int offset = currentStart >= 0 ? currentStart : passageStart();
        try {
            return modelToView(offset);
        } catch (BadLocationException e) {
            return null;
        }
    }

    @Override
    public void updateUI() {
        super.updateUI();
        if (occurrence != null) {
            rebuild();
        }
    }

    private void rebuild() {
        Palette p = Theme.palette();
        DefaultStyledDocument doc = new DefaultStyledDocument();
        passageStart = -1;
        currentStart = -1;
        Occurrence value = occurrence;
        if (value == null) {
            setDocument(doc);
            return;
        }
        Surroundings around = surroundings;
        boolean sheet = around != null && Context.cell(value.location()) != null;

        try {
            if (around != null) {
                for (TextBlock block : around.before()) {
                    addContext(doc, block, sheet, p);
                }
                if (!around.before().isEmpty()) {
                    passageStart = addLabel(doc, value.location(), sheet, p);
                }
            }
            if (passageStart < 0) {
                passageStart = doc.getLength();
            }

            SimpleAttributeSet plain = attributes(p.text, null, false, 0);
            SimpleAttributeSet mark = attributes(p.highlightInk, p.highlight, false, 0);
            SimpleAttributeSet currentMark = attributes(p.highlightInk, p.signal, true, 0);

            String text = value.text();
            List<MatchSpan> matches = value.matches();
            int position = 0;
            for (int i = 0; i < matches.size(); i++) {
                MatchSpan span = matches.get(i);
                if (span.start() < position || span.end() > text.length()) {
                    continue;
                }
                if (span.start() > position) {
                    doc.insertString(doc.getLength(), text.substring(position, span.start()), plain);
                }
                if (i == currentIndex) {
                    currentStart = doc.getLength();
                }
                doc.insertString(doc.getLength(), text.substring(span.start(), span.end()), i == currentIndex ? currentMark : mark);
                position = span.end();
            }
            if (position < text.length()) {
                doc.insertString(doc.getLength(), text.substring(position), plain);
            }

            if (around != null) {
                for (TextBlock block : around.after()) {
                    addContext(doc, block, sheet, p);
                }
            }
        } catch (BadLocationException e) {
            // offsets are computed from the document itself; cannot happen
        }
        setDocument(doc);
    }

    private void addContext(DefaultStyledDocument doc, TextBlock block, boolean sheet, Palette p) throws BadLocationException {
        addLabel(doc, block.location(), sheet, p);
        doc.insertString(doc.getLength(), collapse(block.text()), attributes(p.faint, null, false, 0));
    }

    /** Adds the location label and returns where the label starts. */
    private int addLabel(DefaultStyledDocument doc, String location, boolean sheet, Palette p) throws BadLocationException {
        if (doc.getLength() > 0) {
            if (sheet) {
                doc.insertString(doc.getLength(), "   ", attributes(p.text, null, false, 0));
            } else if (!doc.getText(doc.getLength() - 1, 1).equals("\n")) {
                doc.insertString(doc.getLength(), "\n", attributes(p.text, null, false, 0));
            }
        }
        int start = doc.getLength();
        Color label = p.dark ? Contrast.mix(p.faint, p.surface, 0.35) : Contrast.mix(p.faint, p.surface, 0.3);
        doc.insertString(start, shortLocation(location, sheet) + "  ", attributes(label, null, false, -1.5f));
        return start;
    }

    private SimpleAttributeSet attributes(Color foreground, @Nullable Color background, boolean bold, float sizeDelta) {
        SimpleAttributeSet set = new SimpleAttributeSet();
        StyleConstants.setForeground(set, foreground);
        if (background != null) {
            StyleConstants.setBackground(set, Contrast.flatten(background, Theme.palette().surface));
        }
        Font font = getFont();
        StyleConstants.setFontFamily(set, font.getFamily());
        StyleConstants.setFontSize(set, Math.round(font.getSize2D() + sizeDelta));
        StyleConstants.setBold(set, bold);
        return set;
    }

    private static String shortLocation(String location, boolean sheet) {
        if (!sheet) {
            return location;
        }
        int bang = location.lastIndexOf('!');
        return bang >= 0 && bang < location.length() - 1 ? location.substring(bang + 1) : location;
    }

    private static String collapse(String text) {
        StringBuilder sb = new StringBuilder(Math.min(text.length(), CONTEXT_CHARS + 1));
        boolean space = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Chars.isWhiteSpace(c) || Chars.isControl(c)) {
                if (!space && sb.length() > 0) {
                    sb.append(' ');
                    space = true;
                }
                continue;
            }
            space = false;
            sb.append(c);
            if (sb.length() >= CONTEXT_CHARS) {
                sb.append('…');
                break;
            }
        }
        return Texts.trimEnd(sb.toString());
    }
}
