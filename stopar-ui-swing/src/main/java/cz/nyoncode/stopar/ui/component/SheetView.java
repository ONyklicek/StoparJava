package cz.nyoncode.stopar.ui.component;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.preview.SheetSlice;
import cz.nyoncode.stopar.core.util.Chars;
import cz.nyoncode.stopar.ui.theme.Contrast;
import cz.nyoncode.stopar.ui.theme.Fonts;
import cz.nyoncode.stopar.ui.theme.Palette;
import cz.nyoncode.stopar.ui.theme.Theme;

import javax.swing.JComponent;
import javax.swing.Scrollable;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.List;

/**
 * A few rows of a spreadsheet drawn as a small grid: column letters on top, the header row in bold,
 * a "⋮" where rows are skipped, then the rows with their numbers. The matched cell is framed in amber.
 */
public final class SheetView extends JComponent implements Scrollable {

    private static final long serialVersionUID = 1L;

    private static final int CELL_CHARS = 160;
    private static final int MIN_COLUMN = 44;
    private static final int MAX_COLUMN = 260;
    private static final int PAD = 8;

    private transient @Nullable SheetSlice slice;
    private int visibleColumns = 7;
    private boolean showEmptyColumns = true;

    private transient List<String> columns = new ArrayList<>();
    private int[] widths = new int[0];
    private int rowHeight = 26;
    private int numberWidth = 28;
    private transient @Nullable Rectangle matchCell;

    public SheetView() {
        setFont(Fonts.ui(12.5f));
        setOpaque(false);
    }

    public void show(@Nullable SheetSlice value, int visibleColumns, boolean showEmptyColumns) {
        this.slice = value;
        this.visibleColumns = visibleColumns;
        this.showEmptyColumns = showEmptyColumns;
        layoutGrid();
        revalidate();
        repaint();
    }

    /** Where the matched cell is, for scrolling to it. */
    public @Nullable Rectangle matchCorner() {
        return matchCell == null ? null : new Rectangle(matchCell);
    }

    private void layoutGrid() {
        SheetSlice s = slice;
        matchCell = null;
        if (s == null) {
            columns = new ArrayList<>();
            widths = new int[0];
            return;
        }
        columns = s.columns(visibleColumns, showEmptyColumns);
        FontMetrics metrics = getFontMetrics(getFont());
        FontMetrics bold = getFontMetrics(getFont().deriveFont(Font.BOLD));
        rowHeight = metrics.getHeight() + 10;
        int lastRow = s.matchRow();
        for (SheetSlice.Line line : s.lines()) {
            lastRow = Math.max(lastRow, line.row());
        }
        numberWidth = Math.max(26, metrics.stringWidth(String.valueOf(lastRow)) + 14);
        widths = new int[columns.size()];
        for (int i = 0; i < columns.size(); i++) {
            String column = columns.get(i);
            int width = metrics.stringWidth(column) + PAD * 2;
            SheetSlice.Line header = s.header();
            if (header != null) {
                SheetSlice.Cell cell = header.cell(column);
                if (cell != null) {
                    width = Math.max(width, bold.stringWidth(text(cell)) + PAD * 2);
                }
            }
            for (SheetSlice.Line line : s.lines()) {
                SheetSlice.Cell cell = line.cell(column);
                if (cell != null) {
                    width = Math.max(width, (cell.isMatch() ? bold : metrics).stringWidth(text(cell)) + PAD * 2);
                }
            }
            widths[i] = Math.max(MIN_COLUMN, Math.min(MAX_COLUMN, width));
        }
    }

    private static String text(SheetSlice.Cell cell) {
        StringBuilder sb = new StringBuilder();
        boolean space = false;
        String raw = cell.text();
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (Chars.isWhiteSpace(c) || Chars.isControl(c)) {
                if (!space && sb.length() > 0) {
                    sb.append(' ');
                    space = true;
                }
                continue;
            }
            space = false;
            sb.append(c);
            if (sb.length() >= CELL_CHARS) {
                sb.append('…');
                break;
            }
        }
        return sb.toString();
    }

    private List<Object> rows() {
        List<Object> rows = new ArrayList<>();
        SheetSlice s = slice;
        if (s == null) {
            return rows;
        }
        SheetSlice.Line header = s.header();
        if (header != null) {
            rows.add(header);
        }
        int expected = header == null ? -1 : header.row() + 1;
        for (SheetSlice.Line line : s.lines()) {
            if (expected >= 0 && line.row() != expected) {
                rows.add("⋮");
            }
            rows.add(line);
            expected = line.row() + 1;
        }
        return rows;
    }

    @Override
    public Dimension getPreferredSize() {
        int width = numberWidth;
        for (int w : widths) {
            width += w;
        }
        int height = rowHeight * (rows().size() + 1) + 4;
        return new Dimension(width + 8, height);
    }

    @Override
    protected void paintComponent(Graphics g) {
        SheetSlice s = slice;
        if (s == null) {
            return;
        }
        Palette p = Theme.palette();
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            Font plain = getFont();
            Font bold = plain.deriveFont(Font.BOLD);
            Font small = plain.deriveFont(plain.getSize2D() - 2f);
            FontMetrics metrics = g2.getFontMetrics(plain);

            int y = 0;
            // column letters
            g2.setFont(small);
            g2.setColor(p.faint);
            int x = numberWidth;
            for (int i = 0; i < columns.size(); i++) {
                String letter = columns.get(i);
                int textWidth = g2.getFontMetrics().stringWidth(letter);
                g2.drawString(letter, x + (widths[i] - textWidth) / 2, y + baseline(g2.getFontMetrics()));
                x += widths[i];
            }
            y += rowHeight;

            boolean first = true;
            for (Object row : rows()) {
                g2.setColor(p.border);
                g2.drawLine(0, y, getWidth(), y);
                if (row instanceof String) {
                    g2.setFont(plain);
                    g2.setColor(p.faint);
                    g2.drawString((String) row, 8, y + baseline(metrics));
                    y += rowHeight;
                    continue;
                }
                SheetSlice.Line line = (SheetSlice.Line) row;
                boolean isHeader = first && s.header() != null;
                first = false;

                g2.setFont(small);
                g2.setColor(p.faint);
                String number = String.valueOf(line.row());
                g2.drawString(number, numberWidth - 8 - g2.getFontMetrics().stringWidth(number), y + baseline(g2.getFontMetrics()));

                x = numberWidth;
                for (int i = 0; i < columns.size(); i++) {
                    SheetSlice.Cell cell = line.cell(columns.get(i));
                    if (cell != null) {
                        boolean match = cell.isMatch();
                        Font font = isHeader || match ? bold : plain;
                        g2.setFont(font);
                        FontMetrics fm = g2.getFontMetrics();
                        String shown = Elide.end(text(cell), fm, widths[i] - PAD * 2);
                        if (match) {
                            Rectangle frame = new Rectangle(x + 2, y + 2, widths[i] - 4, rowHeight - 4);
                            matchCell = frame;
                            g2.setColor(Contrast.flatten(p.highlight, p.surface));
                            g2.fill(new RoundRectangle2D.Float(frame.x, frame.y, frame.width, frame.height, 6, 6));
                            g2.setColor(p.signal);
                            g2.draw(new RoundRectangle2D.Float(frame.x + 0.5f, frame.y + 0.5f, frame.width - 1f, frame.height - 1f, 6, 6));
                            g2.setColor(p.highlightInk);
                        } else {
                            g2.setColor(isHeader ? p.muted : p.text);
                        }
                        g2.drawString(shown, x + PAD, y + baseline(fm));
                    }
                    x += widths[i];
                }
                y += rowHeight;
            }
        } finally {
            g2.dispose();
        }
    }

    private int baseline(FontMetrics metrics) {
        return (rowHeight - metrics.getHeight()) / 2 + metrics.getAscent();
    }

    @Override
    public Dimension getPreferredScrollableViewportSize() {
        return getPreferredSize();
    }

    @Override
    public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
        return rowHeight;
    }

    @Override
    public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
        return rowHeight * 4;
    }

    @Override
    public boolean getScrollableTracksViewportWidth() {
        return getParent() != null && getParent().getWidth() > getPreferredSize().width;
    }

    @Override
    public boolean getScrollableTracksViewportHeight() {
        return getParent() != null && getParent().getHeight() > getPreferredSize().height;
    }
}
