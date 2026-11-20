package cz.nyoncode.stopar.ui.theme;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.basic.BasicScrollBarUI;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;

/** A thin rounded thumb on the pane's own colour, without arrow buttons. */
public final class FlatScrollBarUI extends BasicScrollBarUI {

    public static ComponentUI createUI(JComponent c) {
        return new FlatScrollBarUI();
    }

    @Override
    protected JButton createDecreaseButton(int orientation) {
        return nothing();
    }

    @Override
    protected JButton createIncreaseButton(int orientation) {
        return nothing();
    }

    private static JButton nothing() {
        JButton button = new JButton();
        Dimension zero = new Dimension(0, 0);
        button.setPreferredSize(zero);
        button.setMinimumSize(zero);
        button.setMaximumSize(zero);
        return button;
    }

    /** A long list still has a thumb one can see and catch. */
    @Override
    protected Dimension getMinimumThumbSize() {
        return new Dimension(24, 24);
    }

    @Override
    protected void paintTrack(Graphics g, JComponent c, Rectangle trackBounds) {
        g.setColor(c.getParent() == null ? Theme.palette().surface : c.getParent().getBackground());
        g.fillRect(trackBounds.x, trackBounds.y, trackBounds.width, trackBounds.height);
    }

    @Override
    protected void paintThumb(Graphics g, JComponent c, Rectangle thumb) {
        if (thumb.isEmpty() || !scrollbar.isEnabled()) {
            return;
        }
        Palette p = Theme.palette();
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            boolean active = isThumbRollover() || isDragging;
            g2.setColor(active ? p.muted : Contrast.withAlpha(p.muted, p.dark ? 120 : 110));
            int inset = active ? 2 : 3;
            if (thumb.width > thumb.height) {
                g2.fill(new RoundRectangle2D.Float(thumb.x + 2, thumb.y + inset, thumb.width - 4, thumb.height - inset * 2,
                        thumb.height, thumb.height));
            } else {
                g2.fill(new RoundRectangle2D.Float(thumb.x + inset, thumb.y + 2, thumb.width - inset * 2, thumb.height - 4,
                        thumb.width, thumb.width));
            }
        } finally {
            g2.dispose();
        }
    }
}
