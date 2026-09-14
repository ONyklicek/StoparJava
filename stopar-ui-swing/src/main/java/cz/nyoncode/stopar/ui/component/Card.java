package cz.nyoncode.stopar.ui.component;

import cz.nyoncode.stopar.ui.theme.Palette;
import cz.nyoncode.stopar.ui.theme.Theme;

import javax.swing.BorderFactory;
import javax.swing.JPanel;
import java.awt.BasicStroke;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.LayoutManager;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;

/** A pane laid on the window: rounded, a hairline around it, the surface colour inside. */
public final class Card extends JPanel {

    private static final long serialVersionUID = 1L;

    private final int arc;

    public Card(LayoutManager layout) {
        this(layout, 12, 14);
    }

    public Card(LayoutManager layout, int padding, int arc) {
        super(layout);
        this.arc = arc;
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(padding, padding + 2, padding, padding + 2));
    }

    @Override
    protected void paintComponent(Graphics g) {
        Palette p = Theme.palette();
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            RoundRectangle2D.Float shape = new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1f, getHeight() - 1f, arc, arc);
            g2.setColor(p.surface);
            g2.fill(shape);
            g2.setColor(p.border);
            g2.setStroke(new BasicStroke(1f));
            g2.draw(shape);
        } finally {
            g2.dispose();
        }
        super.paintComponent(g);
    }

    /** A panel that paints nothing, for grouping inside a card. */
    public static JPanel clear(LayoutManager layout) {
        JPanel panel = new JPanel(layout);
        panel.setOpaque(false);
        return panel;
    }
}
