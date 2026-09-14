package cz.nyoncode.stopar.ui.theme;

import javax.swing.AbstractButton;
import javax.swing.ButtonModel;
import javax.swing.Icon;
import javax.swing.plaf.UIResource;
import java.awt.BasicStroke;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;

/** A check box or radio button drawn flat: an outline when off, filled with the accent when on. */
final class CheckIcon implements Icon, UIResource {

    private static final int SIZE = 16;

    private final boolean radio;

    CheckIcon(boolean radio) {
        this.radio = radio;
    }

    @Override
    public void paintIcon(Component c, Graphics g, int x, int y) {
        Palette p = Theme.palette();
        ButtonModel model = ((AbstractButton) c).getModel();
        boolean on = model.isSelected();
        boolean enabled = model.isEnabled();
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.translate(x, y + 1);
            java.awt.Shape outline = radio
                    ? new Ellipse2D.Float(0.5f, 0.5f, SIZE - 2f, SIZE - 2f)
                    : new RoundRectangle2D.Float(0.5f, 0.5f, SIZE - 2f, SIZE - 2f, 5, 5);
            if (on) {
                g2.setColor(enabled ? (model.isRollover() ? p.accentHover : p.accent) : p.disabled);
                g2.fill(outline);
                g2.setColor(p.onAccent);
                if (radio) {
                    g2.fill(new Ellipse2D.Float(4.5f, 4.5f, SIZE - 10f, SIZE - 10f));
                } else {
                    g2.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    Path2D tick = new Path2D.Float();
                    tick.moveTo(3.8, 7.8);
                    tick.lineTo(6.4, 10.3);
                    tick.lineTo(11.4, 4.8);
                    g2.draw(tick);
                }
            } else {
                g2.setColor(p.input);
                g2.fill(outline);
                g2.setColor(enabled ? (model.isRollover() ? p.text : p.muted) : p.disabled);
                g2.setStroke(new BasicStroke(1f));
                g2.draw(outline);
            }
            if (c.hasFocus() && ((AbstractButton) c).isFocusPainted()) {
                g2.setColor(Contrast.withAlpha(p.focus, 140));
                g2.setStroke(new BasicStroke(1.5f));
                g2.draw(radio ? new Ellipse2D.Float(-1.5f, -1.5f, SIZE + 2f, SIZE + 2f)
                        : new RoundRectangle2D.Float(-1.5f, -1.5f, SIZE + 2f, SIZE + 2f, 8, 8));
            }
        } finally {
            g2.dispose();
        }
    }

    @Override
    public int getIconWidth() {
        return SIZE;
    }

    @Override
    public int getIconHeight() {
        return SIZE;
    }
}
