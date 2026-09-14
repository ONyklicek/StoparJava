package cz.nyoncode.stopar.ui.dialog;

import cz.nyoncode.stopar.ui.theme.Contrast;
import cz.nyoncode.stopar.ui.theme.Palette;
import cz.nyoncode.stopar.ui.theme.Theme;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import java.awt.BasicStroke;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.ActionListener;
import java.awt.geom.RoundRectangle2D;

/** A web link: text in the brand green, underlined while pointed at or focused. */
final class LinkButton extends JButton {

    private static final long serialVersionUID = 1L;

    LinkButton(String text, ActionListener action) {
        super(text);
        setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));
        setContentAreaFilled(false);
        setBorderPainted(false);
        setFocusPainted(false);
        setOpaque(false);
        setRolloverEnabled(true);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        addActionListener(action);
    }

    @Override
    public Dimension getPreferredSize() {
        FontMetrics metrics = getFontMetrics(getFont());
        return new Dimension(metrics.stringWidth(getText()) + 4, metrics.getHeight() + 4);
    }

    @Override
    public Dimension getMaximumSize() {
        return getPreferredSize();
    }

    @Override
    protected void paintComponent(Graphics g) {
        Palette p = Theme.palette();
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            FontMetrics metrics = g2.getFontMetrics(getFont());
            int baseline = 2 + metrics.getAscent();
            int width = metrics.stringWidth(getText());
            if (hasFocus()) {
                g2.setColor(Contrast.withAlpha(p.focus, 170));
                g2.setStroke(new BasicStroke(1.2f));
                g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1f, getHeight() - 1f, 5, 5));
            }
            g2.setColor(getModel().isPressed() ? p.text : p.selectionEdge);
            g2.setFont(getFont());
            g2.drawString(getText(), 2, baseline);
            if (getModel().isRollover() || hasFocus()) {
                g2.fillRect(2, baseline + 2, width, 1);
            }
        } finally {
            g2.dispose();
        }
    }
}
