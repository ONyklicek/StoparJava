package cz.nyoncode.stopar.ui.log;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.model.MatchSpan;
import cz.nyoncode.stopar.core.search.TextMatcher;
import cz.nyoncode.stopar.core.text.Highlighter;
import cz.nyoncode.stopar.core.text.LogLevel;
import cz.nyoncode.stopar.core.text.Syntax;
import cz.nyoncode.stopar.core.text.Token;
import cz.nyoncode.stopar.core.text.TokenKind;
import cz.nyoncode.stopar.ui.theme.Contrast;
import cz.nyoncode.stopar.ui.theme.Fonts;
import cz.nyoncode.stopar.ui.theme.Palette;
import cz.nyoncode.stopar.ui.theme.SyntaxColors;
import cz.nyoncode.stopar.ui.theme.Theme;

import javax.swing.JComponent;
import javax.swing.JViewport;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import java.awt.Color;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Collections;
import java.util.List;

/**
 * The lines of a log, painted directly: only the rows on screen are ever coloured or drawn, so a
 * million lines scroll as smoothly as a hundred. A gutter with line numbers and a stripe in the
 * colour of the entry's level; errors and warnings tinted across the whole row; matches of the search
 * marked; whole lines selected by clicking and dragging.
 */
final class LogView extends JComponent implements Scrollable {

    private static final long serialVersionUID = 1L;

    /** The most of one line that is drawn; the rest is still there for copying. */
    static final int MAX_PAINTED = 4000;

    private static final int STRIPE = 3;
    private static final int GUTTER_PAD = 10;
    private static final int TEXT_PAD = 10;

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
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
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

    /** The selected lines, in order, as they are in the file (tabs laid out). */
    String selectedText() {
        if (anchor < 0 || lead < 0) {
            return "";
        }
        int from = Math.min(anchor, lead);
        int to = Math.max(anchor, lead);
        StringBuilder sb = new StringBuilder();
        for (int row = from; row <= to && row < model.visibleCount(); row++) {
            sb.append(model.line(model.lineAt(row))).append(System.lineSeparator());
        }
        return sb.toString();
    }

    Rectangle rowBounds(int row) {
        return new Rectangle(0, row * rowHeight, getWidth(), rowHeight);
    }

    private int gutterWidth() {
        int digits = Math.max(3, String.valueOf(Math.max(1, model.lastNumber())).length());
        return STRIPE + GUTTER_PAD + digits * charWidth + GUTTER_PAD;
    }

    @Override
    public Dimension getPreferredSize() {
        int width = gutterWidth() + TEXT_PAD + model.longest() * charWidth + 40;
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
                    g2.drawString(text, gutter - GUTTER_PAD - metrics.stringWidth(text), y + ascent);
                }

                String line = model.line(index);
                if (line.length() > MAX_PAINTED) {
                    line = line.substring(0, MAX_PAINTED) + " …";
                }
                paintLine(g2, metrics, line, gutter + TEXT_PAD, y, search, p, clip);
            }
        } finally {
            g2.dispose();
        }
    }

    private void paintLine(Graphics2D g2, FontMetrics metrics, String line, int x0, int y, @Nullable TextMatcher search,
                           Palette p, Rectangle clip) {
        if (line.isEmpty()) {
            return;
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
