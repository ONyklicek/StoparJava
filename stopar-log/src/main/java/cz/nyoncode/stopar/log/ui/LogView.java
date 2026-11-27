package cz.nyoncode.stopar.log.ui;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.model.MatchSpan;
import cz.nyoncode.stopar.core.search.TextMatcher;
import cz.nyoncode.stopar.core.text.Highlighter;
import cz.nyoncode.stopar.core.text.LogLevel;
import cz.nyoncode.stopar.core.text.Syntax;
import cz.nyoncode.stopar.core.text.Token;
import cz.nyoncode.stopar.core.text.TokenKind;
import cz.nyoncode.stopar.core.util.Plural;
import cz.nyoncode.stopar.ui.theme.Contrast;
import cz.nyoncode.stopar.ui.theme.Fonts;
import cz.nyoncode.stopar.ui.theme.Palette;
import cz.nyoncode.stopar.ui.theme.SyntaxColors;
import cz.nyoncode.stopar.ui.theme.Theme;

import javax.swing.AbstractAction;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import javax.swing.JViewport;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * The lines of a log, painted directly: only the rows on screen are ever coloured or drawn, so a
 * million lines scroll as smoothly as a hundred. A gutter with line numbers and a stripe in the
 * colour of the entry's level; errors and warnings tinted across the whole row; matches of the search
 * marked; whole lines selected by clicking and dragging. An entry that runs over several lines has a
 * chevron in the gutter that folds it down to its first line.
 */
final class LogView extends JComponent implements Scrollable {

    private static final long serialVersionUID = 1L;

    /** The most of one line that is drawn; the rest is still there for copying. */
    static final int MAX_PAINTED = 4000;

    private static final int STRIPE = 3;
    private static final int GUTTER_PAD = 10;
    private static final int TEXT_PAD = 10;
    /** The column of the chevrons, between the line numbers and the text. */
    private static final int FOLD = 16;

    private final transient LogModel model;
    private Font font = Fonts.mono(12.5f);
    private int rowHeight;
    private int charWidth;
    private int ascent;

    /** Selected rows, inclusive; -1 when none. */
    private int anchor = -1;
    private int lead = -1;
    /** The row of the search hit being looked at, or -1. */
    private int currentHit = -1;
    /** The row whose chevron the mouse is over, or -1. */
    private int hoverFold = -1;
    /** Told when an entry was folded or unfolded here, with the line it starts at. */
    private transient @Nullable IntConsumer onFold;

    LogView(LogModel model) {
        this.model = model;
        setOpaque(true);
        setFocusable(true);
        applyFont();
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                requestFocusInWindow();
                int row = rowAt(e.getY());
                if (row < 0) {
                    return;
                }
                if (SwingUtilities.isLeftMouseButton(e) && onChevron(e.getX(), row)) {
                    // A double click is not two toggles that cancel out.
                    if (e.getClickCount() == 1) {
                        toggle(row);
                    }
                    return;
                }
                if (SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2) {
                    selectEntry(row);
                    return;
                }
                if (e.isShiftDown() && anchor >= 0) {
                    lead = row;
                } else {
                    anchor = row;
                    lead = row;
                }
                repaint();
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                int row = rowAt(e.getY());
                if (row >= 0 && anchor >= 0) {
                    lead = row;
                    scrollRectToVisible(new Rectangle(0, e.getY() - rowHeight, 1, rowHeight * 2));
                    repaint();
                }
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                int row = rowAt(e.getY());
                int over = row >= 0 && onChevron(e.getX(), row) ? row : -1;
                if (over != hoverFold) {
                    hoverFold = over;
                    setCursor(Cursor.getPredefinedCursor(over >= 0 ? Cursor.HAND_CURSOR
                            : Cursor.DEFAULT_CURSOR));
                    repaint(0, 0, gutterWidth(), getHeight());
                }
            }

            @Override
            public void mouseExited(MouseEvent e) {
                if (hoverFold >= 0) {
                    hoverFold = -1;
                    setCursor(null);
                    repaint(0, 0, gutterWidth(), getHeight());
                }
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        foldKey("LEFT", "fold", true);
        foldKey("RIGHT", "unfold", false);
        stepKey("DOWN", "next-entry", 1, false);
        stepKey("UP", "previous-entry", -1, false);
        stepKey("shift DOWN", "extend-next-entry", 1, true);
        stepKey("shift UP", "extend-previous-entry", -1, true);
    }

    /** Up and down go from entry to entry and select each whole; with Shift the selection grows by entries. */
    private void stepKey(String stroke, String name, int direction, boolean extend) {
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(stroke), name);
        getActionMap().put(name, new AbstractAction() {
            private static final long serialVersionUID = 1L;

            @Override
            public void actionPerformed(ActionEvent e) {
                stepEntry(direction, extend);
            }
        });
    }

    /** The entry a row belongs to as rows of the view: {first, last}. */
    int[] entryRows(int row) {
        int head = model.headOf(model.lineAt(row));
        if (head < 0) {
            return new int[] {row, row};
        }
        int first = row;
        while (first > 0 && model.headOf(model.lineAt(first - 1)) == head) {
            first--;
        }
        int last = row;
        int rows = model.visibleCount();
        while (last + 1 < rows && model.headOf(model.lineAt(last + 1)) == head) {
            last++;
        }
        return new int[] {first, last};
    }

    /** Selects the whole entry a row belongs to. */
    void selectEntry(int row) {
        if (row < 0 || row >= model.visibleCount()) {
            return;
        }
        int[] entry = entryRows(row);
        anchor = entry[0];
        lead = entry[1];
        currentHit = -1;
        repaint();
    }

    private void stepEntry(int direction, boolean extend) {
        int rows = model.visibleCount();
        if (rows == 0) {
            return;
        }
        int[] target;
        if (anchor < 0 || lead < 0) {
            // Nothing selected yet: start from what is on screen.
            Rectangle seen = getVisibleRect();
            int row = direction > 0 ? seen.y / rowHeight : (seen.y + seen.height) / rowHeight - 1;
            target = entryRows(Math.max(0, Math.min(rows - 1, row)));
            extend = false;
        } else {
            int from = Math.min(anchor, lead);
            int to = Math.max(anchor, lead);
            int next = direction > 0 ? to + 1 : from - 1;
            if (next < 0 || next >= rows) {
                return;
            }
            target = entryRows(next);
            if (extend) {
                anchor = direction > 0 ? from : to;
                lead = direction > 0 ? target[1] : target[0];
            }
        }
        if (!extend) {
            anchor = target[0];
            lead = target[1];
        }
        currentHit = -1;
        // The whole entry in view if it fits, and its first line in any case.
        Rectangle range = new Rectangle(0, target[0] * rowHeight, 1, (target[1] - target[0] + 1) * rowHeight);
        scrollRectToVisible(range);
        scrollRectToVisible(new Rectangle(0, target[0] * rowHeight, 1, rowHeight));
        repaint();
    }

    /** Left folds the entries of the selected lines, right unfolds them. */
    private void foldKey(String stroke, String name, boolean fold) {
        getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(stroke), name);
        getActionMap().put(name, new AbstractAction() {
            private static final long serialVersionUID = 1L;

            @Override
            public void actionPerformed(ActionEvent e) {
                foldSelection(fold);
            }
        });
    }

    /** Folds or unfolds every entry the selection touches; the selection then covers the same entries. */
    void foldSelection(boolean fold) {
        int rows = model.visibleCount();
        if (anchor < 0 || lead < 0 || rows == 0) {
            return;
        }
        int from = Math.min(anchor, lead);
        int to = Math.min(rows - 1, Math.max(anchor, lead));
        List<Integer> heads = new ArrayList<>();
        for (int row = from; row <= to; row++) {
            int head = model.headOf(model.lineAt(row));
            if (head >= 0 && model.foldable(head) && (heads.isEmpty() || heads.get(heads.size() - 1) != head)) {
                heads.add(head);
            }
        }
        if (heads.isEmpty()) {
            return;
        }
        if (heads.size() == 1) {
            int headRow = model.exactRowOf(heads.get(0));
            setFolded(headRow >= 0 ? headRow : lead, fold);
            return;
        }
        int first = model.lineAt(from);
        int last = model.lineAt(to);
        boolean changed = false;
        for (int head : heads) {
            changed |= model.setFolded(head, fold);
        }
        if (!changed) {
            return;
        }
        int start = model.headOf(first) >= 0 ? model.headOf(first) : first;
        int end = model.entryEnd(last);
        anchor = model.rowOf(start);
        int after = model.rowOf(end + 1);
        lead = (after < 0 ? model.visibleCount() : after) - 1;
        currentHit = -1;
        hoverFold = -1;
        changed();
        if (onFold != null) {
            onFold.accept(heads.get(0));
        }
    }

    void setOnFold(IntConsumer listener) {
        onFold = listener;
    }

    private boolean onChevron(int x, int row) {
        int gutter = gutterWidth();
        return x >= gutter - FOLD - 2 && x < gutter && model.foldable(model.lineAt(row));
    }

    /** Folds or unfolds the entry shown at a row. */
    void toggle(int row) {
        int line = model.lineAt(row);
        setFolded(row, !model.isFolded(line));
    }

    /** Folds or unfolds the entry a row belongs to; the line it starts at is selected afterwards. */
    void setFolded(int row, boolean fold) {
        int line = model.lineAt(row);
        int head = model.headOf(line);
        if (head < 0 || !model.setFolded(line, fold)) {
            return;
        }
        clearSelection();
        hoverFold = -1;
        int headRow = model.exactRowOf(head);
        if (headRow >= 0) {
            selectRow(headRow);
        }
        changed();
        if (onFold != null) {
            onFold.accept(head);
        }
    }

    private void applyFont() {
        FontMetrics metrics = getFontMetrics(font);
        rowHeight = metrics.getHeight() + 3;
        charWidth = Math.max(1, metrics.charWidth('0'));
        ascent = metrics.getAscent() + 1;
    }

    void zoom(float delta) {
        float size = Math.max(9f, Math.min(24f, font.getSize2D() + delta));
        font = Fonts.mono(size);
        applyFont();
        changed();
    }

    int rowHeight() {
        return rowHeight;
    }

    /** The model changed: sizes and the selection are checked again. */
    void changed() {
        int rows = model.visibleCount();
        if (anchor >= rows || lead >= rows) {
            anchor = -1;
            lead = -1;
        }
        if (currentHit >= rows) {
            currentHit = -1;
        }
        revalidate();
        repaint();
    }

    void clearSelection() {
        anchor = -1;
        lead = -1;
        currentHit = -1;
    }

    int rowAt(int y) {
        int row = y / Math.max(1, rowHeight);
        return row >= 0 && row < model.visibleCount() ? row : -1;
    }

    void selectRow(int row) {
        anchor = row;
        lead = row;
        repaint();
    }

    void selectAll() {
        if (model.visibleCount() > 0) {
            anchor = 0;
            lead = model.visibleCount() - 1;
            repaint();
        }
    }

    void setCurrentHit(int row) {
        currentHit = row;
        selectRow(row);
    }

    int currentHit() {
        return currentHit;
    }

    int selectedRow() {
        return lead;
    }

    /**
     * The selected lines, in order, as they are in the file (tabs laid out); a folded entry is copied
     * whole, with the lines folded away under it.
     */
    String selectedText() {
        if (anchor < 0 || lead < 0) {
            return "";
        }
        int from = Math.min(anchor, lead);
        int to = Math.max(anchor, lead);
        StringBuilder sb = new StringBuilder();
        boolean folding = model.foldingApplies();
        for (int row = from; row <= to && row < model.visibleCount(); row++) {
            int line = model.lineAt(row);
            int last = folding && model.isFolded(line) ? model.entryEnd(line) : line;
            appendLines(sb, line, last);
        }
        return sb.toString();
    }

    /** The whole entry a row belongs to, every line of it, folded or filtered away or not. */
    String entryText(int row) {
        int line = model.lineAt(row);
        int head = model.headOf(line);
        int first = head < 0 ? line : head;
        StringBuilder sb = new StringBuilder();
        appendLines(sb, first, model.entryEnd(first));
        return sb.toString();
    }

    private void appendLines(StringBuilder sb, int first, int last) {
        for (int i = first; i <= last && i < model.size(); i++) {
            sb.append(model.line(i)).append(System.lineSeparator());
        }
    }

    Rectangle rowBounds(int row) {
        return new Rectangle(0, row * rowHeight, getWidth(), rowHeight);
    }

    private int gutterWidth() {
        int digits = Math.max(3, String.valueOf(Math.max(1, model.lastNumber())).length());
        return STRIPE + GUTTER_PAD + digits * charWidth + GUTTER_PAD / 2 + FOLD;
    }

    @Override
    public Dimension getPreferredSize() {
        int width = gutterWidth() + TEXT_PAD + model.longest() * charWidth + 40 + charWidth * 14;
        return new Dimension(width, Math.max(rowHeight, model.visibleCount() * rowHeight));
    }

    // ---------------------------------------------------------------- painting

    @Override
    protected void paintComponent(Graphics g) {
        Palette p = Theme.palette();
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            Rectangle clip = g2.getClipBounds();
            if (clip == null) {
                clip = new Rectangle(0, 0, getWidth(), getHeight());
            }
            g2.setColor(p.surface);
            g2.fillRect(clip.x, clip.y, clip.width, clip.height);

            int gutter = gutterWidth();
            Color gutterBack = p.dark ? Contrast.mix(p.surface, p.window, 0.5) : Contrast.mix(p.surface, p.window, 0.6);
            g2.setColor(gutterBack);
            g2.fillRect(0, clip.y, gutter, clip.height);
            g2.setColor(p.border);
            g2.drawLine(gutter - 1, clip.y, gutter - 1, clip.y + clip.height);

            g2.setFont(font);
            FontMetrics metrics = g2.getFontMetrics();
            int first = Math.max(0, clip.y / rowHeight);
            int last = Math.min(model.visibleCount() - 1, (clip.y + clip.height) / rowHeight);
            int selFrom = Math.min(anchor, lead);
            int selTo = Math.max(anchor, lead);
            TextMatcher search = model.search();
            Color number = p.dark ? Contrast.mix(p.faint, p.surface, 0.2) : p.faint;

            for (int row = first; row <= last; row++) {
                int index = model.lineAt(row);
                int y = row * rowHeight;
                LogLevel level = model.level(index);
                boolean selected = anchor >= 0 && row >= selFrom && row <= selTo;

                Color tint = selected ? p.selection : SyntaxColors.rowTint(level);
                if (tint != null) {
                    g2.setColor(Contrast.flatten(tint, p.surface));
                    g2.fillRect(gutter, y, Math.max(getWidth(), clip.x + clip.width) - gutter, rowHeight);
                }
                if (row == currentHit) {
                    g2.setColor(p.selectionEdge);
                    g2.drawRect(gutter, y, Math.max(getWidth(), clip.x + clip.width) - gutter - 1, rowHeight - 1);
                }
                Color stripe = SyntaxColors.stripe(level);
                if (stripe != null) {
                    g2.setColor(stripe);
                    g2.fillRect(0, y, STRIPE, rowHeight);
                }
                long n = model.number(index);
                if (n > 0) {
                    String text = String.valueOf(n);
                    g2.setColor(selected ? p.text : number);
                    g2.drawString(text, gutter - FOLD - GUTTER_PAD / 2 - metrics.stringWidth(text), y + ascent);
                }
                boolean foldable = model.foldable(index);
                boolean isFolded = foldable && model.isFolded(index);
                if (foldable) {
                    Color ink = row == hoverFold ? p.text : isFolded ? p.accent : number;
                    paintChevron(g2, gutter - FOLD / 2 - 1, y + rowHeight / 2, isFolded, ink);
                }

                String line = model.line(index);
                if (line.length() > MAX_PAINTED) {
                    line = line.substring(0, MAX_PAINTED) + " …";
                }
                int end = paintLine(g2, metrics, line, gutter + TEXT_PAD, y, search, p, clip);
                if (isFolded) {
                    paintFoldTag(g2, end + charWidth, y, model.foldedLines(index), p, number);
                }
            }
        } finally {
            g2.dispose();
        }
    }

    /** A small chevron centred on a point: pointing right when folded, down when open. */
    private void paintChevron(Graphics2D g2, int cx, int cy, boolean folded, Color ink) {
        Graphics2D g = (Graphics2D) g2.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            float r = Math.max(2.5f, rowHeight / 6f);
            Path2D.Float path = new Path2D.Float();
            if (folded) {
                path.moveTo(cx - r / 2, cy - r);
                path.lineTo(cx + r / 2, cy);
                path.lineTo(cx - r / 2, cy + r);
            } else {
                path.moveTo(cx - r, cy - r / 2);
                path.lineTo(cx, cy + r / 2);
                path.lineTo(cx + r, cy - r / 2);
            }
            g.setColor(ink);
            g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(path);
        } finally {
            g.dispose();
        }
    }

    /** After a folded entry's first line: how many lines are folded under it. */
    private void paintFoldTag(Graphics2D g2, int x, int y, int count, Palette p, Color ink) {
        String text = "+" + Plural.count(count, "řádek", "řádky", "řádků");
        Font small = font.deriveFont(font.getSize2D() - 1.5f);
        FontMetrics metrics = g2.getFontMetrics(small);
        int width = metrics.stringWidth(text) + 10;
        int height = rowHeight - 4;
        Graphics2D g = (Graphics2D) g2.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(Contrast.mix(p.surface, p.window, 0.5));
            g.fillRoundRect(x, y + 2, width, height, height, height);
            g.setColor(p.border);
            g.drawRoundRect(x, y + 2, width - 1, height - 1, height, height);
            g.setColor(ink);
            g.setFont(small);
            g.drawString(text, x + 5, y + 2 + (height - metrics.getHeight()) / 2 + metrics.getAscent());
        } finally {
            g.dispose();
        }
    }

    /** Paints a line; returns where it ends, or where painting stopped at the right of the clip. */
    private int paintLine(Graphics2D g2, FontMetrics metrics, String line, int x0, int y, @Nullable TextMatcher search,
                          Palette p, Rectangle clip) {
        if (line.isEmpty()) {
            return x0;
        }
        List<MatchSpan> hits = Collections.emptyList();
        if (search != null) {
            try {
                hits = search.matches(line);
            } catch (RuntimeException e) {
                hits = Collections.emptyList();
            }
        }
        TokenKind[] kinds = new TokenKind[line.length()];
        for (Token token : Highlighter.line(Syntax.LOG, line)) {
            for (int k = token.start(); k < token.end() && k < kinds.length; k++) {
                kinds[k] = token.kind();
            }
        }
        boolean[] marked = new boolean[line.length()];
        for (MatchSpan span : hits) {
            for (int k = Math.max(0, span.start()); k < span.end() && k < marked.length; k++) {
                marked[k] = true;
            }
        }
        int x = x0;
        int start = 0;
        int right = clip.x + clip.width;
        while (start < line.length() && x <= right) {
            int end = start + 1;
            while (end < line.length() && kinds[end] == kinds[start] && marked[end] == marked[start]) {
                end++;
            }
            String piece = line.substring(start, end);
            int width = metrics.stringWidth(piece);
            if (x + width >= clip.x) {
                TokenKind kind = kinds[start];
                if (marked[start]) {
                    g2.setColor(Contrast.flatten(p.highlight, p.surface));
                    g2.fillRect(x, y + 1, width, rowHeight - 2);
                    g2.setColor(p.highlightInk);
                    g2.setFont(font);
                } else {
                    Color ink = kind == null ? null : SyntaxColors.of(kind);
                    g2.setColor(ink == null ? p.text : ink);
                    int style = kind == null ? Font.PLAIN
                            : (SyntaxColors.bold(kind) ? Font.BOLD : 0) | (SyntaxColors.italic(kind) ? Font.ITALIC : 0);
                    g2.setFont(style == Font.PLAIN ? font : font.deriveFont(style));
                }
                g2.drawString(piece, x, y + ascent);
            }
            x += width;
            start = end;
        }
        g2.setFont(font);
        return x;
    }

    // ---------------------------------------------------------------- scrolling

    @Override
    public Dimension getPreferredScrollableViewportSize() {
        return new Dimension(800, 400);
    }

    @Override
    public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
        return orientation == SwingConstants.VERTICAL ? rowHeight : charWidth * 4;
    }

    @Override
    public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
        return orientation == SwingConstants.VERTICAL
                ? Math.max(rowHeight, (visibleRect.height / rowHeight - 1) * rowHeight)
                : Math.max(charWidth, visibleRect.width - charWidth * 8);
    }

    @Override
    public boolean getScrollableTracksViewportWidth() {
        Container parent = getParent();
        return parent instanceof JViewport && getPreferredSize().width <= parent.getWidth();
    }

    @Override
    public boolean getScrollableTracksViewportHeight() {
        Container parent = getParent();
        return parent instanceof JViewport && getPreferredSize().height <= parent.getHeight();
    }
}
