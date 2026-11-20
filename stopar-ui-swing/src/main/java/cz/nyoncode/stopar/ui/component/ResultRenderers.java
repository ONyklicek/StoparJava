package cz.nyoncode.stopar.ui.component;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.export.ExportTable;
import cz.nyoncode.stopar.core.model.FileResult;
import cz.nyoncode.stopar.core.model.Hit;
import cz.nyoncode.stopar.ui.theme.Contrast;
import cz.nyoncode.stopar.ui.theme.Fonts;
import cz.nyoncode.stopar.ui.theme.Palette;
import cz.nyoncode.stopar.ui.theme.Theme;
import cz.nyoncode.stopar.ui.util.Ui;

import javax.swing.JComponent;
import javax.swing.JTable;
import javax.swing.table.TableCellRenderer;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;

/**
 * The cells of the results table, painted by hand: the file-type chip, the name, the path cut in the
 * middle, the count, the first occurrence with its match marked, dates and size. A renderer that paints
 * itself keeps a table of thousands of rows fast, and lets the mark and the ellipsis work together.
 */
public final class ResultRenderers {

    /** What a column shows. */
    public enum Kind {
        TYPE, NAME, PATH, COUNT, FIRST, MODIFIED, CREATED, SIZE
    }

    private ResultRenderers() {
    }

    public static TableCellRenderer of(Kind kind) {
        return new Cell(kind);
    }

    private static final class Cell extends JComponent implements TableCellRenderer {
        private static final long serialVersionUID = 1L;

        private final Kind kind;
        private transient @Nullable FileResult result;
        private boolean selected;
        private boolean hover;
        private boolean first;

        Cell(Kind kind) {
            this.kind = kind;
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus,
                                                       int row, int column) {
            result = value instanceof FileResult ? (FileResult) value : null;
            selected = isSelected;
            Object hovered = table.getClientProperty("stopar.hoverRow");
            hover = hovered instanceof Integer && (Integer) hovered == row;
            first = table.convertColumnIndexToModel(column) == 0 && column == 0;
            String tooltip = null;
            if (result != null && (kind == Kind.NAME || kind == Kind.PATH)) {
                tooltip = result.fullPath();
            } else if (result != null && kind == Kind.FIRST) {
                Hit hit = result.firstHit();
                tooltip = Ui.plain(hit == null ? result.nameOnlyNote() : hit.location() + ": " + hit.preview());
            }
            setToolTipText(tooltip);
            return this;
        }

        @Override
        protected void paintComponent(Graphics g) {
            Palette p = Theme.palette();
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                int w = getWidth();
                int h = getHeight();
                g2.setColor(selected ? p.selection : hover ? p.hover : p.surface);
                g2.fillRect(0, 0, w, h);
                g2.setColor(p.border);
                g2.drawLine(0, h - 1, w, h - 1);
                if (selected && first) {
                    g2.setColor(p.selectionEdge);
                    g2.fillRect(0, 0, 3, h);
                }
                FileResult r = result;
                if (r == null) {
                    return;
                }
                int pad = 12;
                int textWidth = w - pad * 2;
                switch (kind) {
                    case TYPE:
                        chip(g2, r.type(), pad, h);
                        break;
                    case NAME:
                        text(g2, Fonts.semibold(13f), p.text, Elide.end(r.fileName(), g2.getFontMetrics(Fonts.semibold(13f)), textWidth), pad, h, false);
                        break;
                    case PATH: {
                        Font mono = Fonts.mono(11.5f);
                        text(g2, mono, p.muted, Elide.path(r.folder(), g2.getFontMetrics(mono), textWidth), pad, h, false);
                        break;
                    }
                    case COUNT: {
                        Font mono = Fonts.mono(12.5f);
                        text(g2, mono, p.text, String.valueOf(r.hitCount()), pad, h, true);
                        break;
                    }
                    case FIRST:
                        first(g2, r, pad, h, textWidth, p);
                        break;
                    case MODIFIED:
                        text(g2, Fonts.ui(), p.text, ExportTable.time(r.modified()), pad, h, false);
                        break;
                    case CREATED:
                        text(g2, Fonts.ui(), p.text, ExportTable.time(r.created()), pad, h, false);
                        break;
                    case SIZE:
                        text(g2, Fonts.ui(), p.text, r.sizeText(), pad, h, true);
                        break;
                    default:
                        break;
                }
            } finally {
                g2.dispose();
            }
        }

        private void text(Graphics2D g2, Font font, Color colour, String value, int pad, int h, boolean right) {
            g2.setFont(font);
            FontMetrics fm = g2.getFontMetrics();
            int x = right ? getWidth() - pad - fm.stringWidth(value) : pad;
            g2.setColor(colour);
            g2.drawString(value, x, (h - fm.getHeight()) / 2 + fm.getAscent());
        }

        private void chip(Graphics2D g2, String type, int pad, int h) {
            Palette p = Theme.palette();
            Font font = Fonts.mono(10.5f);
            g2.setFont(font);
            FontMetrics fm = g2.getFontMetrics();
            String label = FileTypes.label(type);
            int width = fm.stringWidth(label) + 10;
            int height = fm.getHeight() + 2;
            int y = (h - height) / 2;
            Color base = selected ? p.selection : p.surface;
            Color ink = FileTypes.ink(type, base);
            g2.setColor(FileTypes.tint(type));
            g2.fill(new RoundRectangle2D.Float(pad - 4, y, width, height, 5, 5));
            g2.setColor(Contrast.withAlpha(ink, 170));
            g2.draw(new RoundRectangle2D.Float(pad - 4 + 0.5f, y + 0.5f, width - 1f, height - 1f, 5, 5));
            g2.setColor(ink);
            g2.drawString(label, pad + 1, y + 1 + fm.getAscent());
        }

        private void first(Graphics2D g2, FileResult r, int pad, int h, int width, Palette p) {
            Hit hit = r.nameOnly() ? null : r.firstHit();
            if (hit == null) {
                Font italic = Fonts.ui().deriveFont(Font.ITALIC);
                text(g2, italic, p.faint, Elide.end(r.nameOnlyNote(), g2.getFontMetrics(italic), width), pad, h, false);
                return;
            }
            paintHighlighted(g2, hit.preview(), hit.previewMatchStart(), hit.previewMatchLength(), pad, h, width, Fonts.ui());
        }
    }

    /**
     * One line of text with one span marked, cut with an ellipsis at the end. If the mark would fall
     * past the cut, the text is shifted so the mark stays visible — the reason for the row is the mark.
     */
    public static void paintHighlighted(Graphics2D g2, String text, int start, int length, int x, int height, int width,
                                        Font font) {
        Palette p = Theme.palette();
        g2.setFont(font);
        FontMetrics fm = g2.getFontMetrics();
        int baseline = (height - fm.getHeight()) / 2 + fm.getAscent();

        String shown = text;
        int markStart = start;
        if (start >= 0 && start + length <= text.length() && fm.stringWidth(text.substring(0, start + length)) > width) {
            // Bring the mark into view: drop characters from the front and show "…" instead.
            int drop = 0;
            while (drop < start && fm.stringWidth("…" + text.substring(drop, start + length)) > width * 0.7) {
                drop++;
            }
            shown = "…" + text.substring(drop);
            markStart = start - drop + 1;
        }
        shown = Elide.end(shown, fm, width);

        if (markStart < 0 || length <= 0 || markStart >= shown.length()) {
            g2.setColor(p.text);
            g2.drawString(shown, x, baseline);
            return;
        }
        int markEnd = Math.min(shown.length(), markStart + length);
        String before = shown.substring(0, markStart);
        String marked = shown.substring(markStart, markEnd);
        String after = shown.substring(markEnd);

        g2.setColor(p.text);
        g2.drawString(before, x, baseline);
        int markX = x + fm.stringWidth(before);
        Font bold = font.deriveFont(Font.BOLD);
        FontMetrics bm = g2.getFontMetrics(bold);
        int markWidth = bm.stringWidth(marked);
        g2.setColor(p.highlight);
        g2.fill(new RoundRectangle2D.Float(markX - 1, baseline - fm.getAscent() - 1, markWidth + 2, fm.getAscent() + fm.getDescent() + 2, 4, 4));
        g2.setColor(p.dark ? p.highlightInk : p.text);
        g2.setFont(bold);
        g2.drawString(marked, markX, baseline);
        g2.setFont(font);
        g2.setColor(p.text);
        g2.drawString(after, markX + markWidth, baseline);
    }
}
