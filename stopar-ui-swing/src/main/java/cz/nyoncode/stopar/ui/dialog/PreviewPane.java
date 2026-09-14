package cz.nyoncode.stopar.ui.dialog;

import cz.nyoncode.stopar.core.model.MatchSpan;
import cz.nyoncode.stopar.ui.theme.Fonts;
import cz.nyoncode.stopar.ui.theme.Palette;
import cz.nyoncode.stopar.ui.theme.Theme;

import javax.accessibility.AccessibleContext;
import javax.accessibility.AccessibleRole;
import javax.swing.JComponent;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.util.Collections;
import java.util.List;

/** The trial text as the query sees it: every line, with what it found marked the way the results mark it. */
final class PreviewPane extends JComponent {

    private static final long serialVersionUID = 1L;
    private static final int PAD = 4;

    private transient List<QueryBuilding.PreviewLine> lines = Collections.emptyList();

    PreviewPane() {
        setFont(Fonts.mono(12f));
        setOpaque(false);
    }

    void show(List<QueryBuilding.PreviewLine> value) {
        lines = value;
        revalidate();
        repaint();
    }

    private int lineHeight() {
        return getFontMetrics(getFont()).getHeight() + 2;
    }

    @Override
    public Dimension getPreferredSize() {
        FontMetrics metrics = getFontMetrics(getFont().deriveFont(Font.BOLD));
        int width = 0;
        for (QueryBuilding.PreviewLine line : lines) {
            width = Math.max(width, metrics.stringWidth(line.text));
        }
        return new Dimension(width + PAD * 2 + 4, lines.size() * lineHeight() + PAD * 2);
    }

    @Override
    protected void paintComponent(Graphics g) {
        Palette p = Theme.palette();
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            Font plain = getFont();
            Font bold = plain.deriveFont(Font.BOLD);
            FontMetrics pm = g2.getFontMetrics(plain);
            FontMetrics bm = g2.getFontMetrics(bold);
            int lineHeight = lineHeight();
            int y = PAD + 1 + pm.getAscent();
            for (QueryBuilding.PreviewLine line : lines) {
                int x = PAD + 2;
                int position = 0;
                for (MatchSpan mark : line.marks) {
                    String before = line.text.substring(position, mark.start());
                    g2.setFont(plain);
                    g2.setColor(p.text);
                    g2.drawString(before, x, y);
                    x += pm.stringWidth(before);
                    String marked = line.text.substring(mark.start(), mark.end());
                    int width = bm.stringWidth(marked);
                    g2.setColor(p.highlight);
                    g2.fill(new RoundRectangle2D.Float(x - 1, y - pm.getAscent(), width + 2, pm.getAscent() + pm.getDescent(), 4, 4));
                    g2.setFont(bold);
                    g2.setColor(p.dark ? p.highlightInk : p.text);
                    g2.drawString(marked, x, y);
                    x += width;
                    position = mark.end();
                }
                g2.setFont(plain);
                g2.setColor(p.text);
                g2.drawString(line.text.substring(position), x, y);
                y += lineHeight;
            }
        } finally {
            g2.dispose();
        }
    }

    @Override
    public AccessibleContext getAccessibleContext() {
        if (accessibleContext == null) {
            accessibleContext = new AccessibleJComponent() {
                private static final long serialVersionUID = 1L;

                @Override
                public AccessibleRole getAccessibleRole() {
                    return AccessibleRole.TEXT;
                }

                @Override
                public String getAccessibleName() {
                    return "Náhled";
                }
            };
        }
        return accessibleContext;
    }
}
