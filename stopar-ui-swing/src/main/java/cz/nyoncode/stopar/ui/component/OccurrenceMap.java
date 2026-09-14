package cz.nyoncode.stopar.ui.component;

import cz.nyoncode.stopar.ui.theme.Contrast;
import cz.nyoncode.stopar.ui.theme.Palette;
import cz.nyoncode.stopar.ui.theme.Theme;

import javax.swing.JComponent;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;

/**
 * A thin vertical strip beside the preview with a tick for every match, placed by how far through the
 * stored text it sits; the current one is thicker. It says at a glance whether the matches cluster.
 */
public final class OccurrenceMap extends JComponent {

    private static final long serialVersionUID = 1L;

    private double[] positions = new double[0];
    private int current = -1;

    public OccurrenceMap(int width) {
        setPreferredSize(new Dimension(width, 10));
        setMinimumSize(new Dimension(width, 10));
    }

    /** Positions from 0 to 1, and which one is current. */
    public void show(double[] positions, int current) {
        this.positions = positions.clone();
        this.current = current;
        repaint();
    }

    @Override
    protected void paintComponent(Graphics g) {
        Palette p = Theme.palette();
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int width = getWidth();
            int height = getHeight();
            g2.setColor(p.dark ? p.raised : p.window);
            g2.fill(new RoundRectangle2D.Float(0, 0, width, height, width, width));
            for (int i = 0; i < positions.length; i++) {
                boolean isCurrent = i == current;
                double tick = isCurrent ? 5 : 3;
                double top = Math.max(0, Math.min(height - tick, positions[i] * height - tick / 2));
                g2.setColor(isCurrent ? p.signal : Contrast.withAlpha(p.signal, 0x88));
                double inset = isCurrent ? 0 : 1;
                g2.fill(new RoundRectangle2D.Double(inset, top, Math.max(2, width - inset * 2), tick, 3, 3));
            }
        } finally {
            g2.dispose();
        }
    }
}
