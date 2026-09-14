package cz.nyoncode.stopar.ui.component;

import cz.nyoncode.stopar.ui.theme.Fonts;
import cz.nyoncode.stopar.ui.theme.Palette;
import cz.nyoncode.stopar.ui.theme.Theme;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.Timer;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;

/**
 * A short message laid over the bottom of the results that goes away by itself after five seconds —
 * "Uloženo", "Poslední výskyt.", "Schránku právě používá jiná aplikace." A new notice restarts the clock.
 */
public final class Notice extends JPanel {

    private static final long serialVersionUID = 1L;

    private final JLabel message = new JLabel();
    private final Timer hide = new Timer(5000, e -> setVisible(false));

    public Notice() {
        super(new BorderLayout(12, 0));
        setOpaque(false);
        setVisible(false);
        setBorder(BorderFactory.createEmptyBorder(10, 16, 10, 8));
        message.setFont(Fonts.ui(13f));
        add(message, BorderLayout.CENTER);

        JButton close = new JButton("✕");
        close.setBorderPainted(false);
        close.setContentAreaFilled(false);
        close.setFocusable(false);
        close.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        close.setToolTipText("Zavřít");
        close.addActionListener(e -> setVisible(false));
        add(close, BorderLayout.EAST);
        hide.setRepeats(false);
    }

    public void show(String text) {
        message.setText(text);
        message.setForeground(Theme.palette().text);
        setVisible(true);
        revalidate();
        repaint();
        hide.restart();
    }

    @Override
    public Dimension getMaximumSize() {
        return getPreferredSize();
    }

    @Override
    protected void paintComponent(Graphics g) {
        Palette p = Theme.palette();
        message.setForeground(p.text);
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            RoundRectangle2D.Float shape = new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1f, getHeight() - 1f, 10, 10);
            g2.setColor(p.dark ? p.raised : p.surface);
            g2.fill(shape);
            g2.setColor(p.inputBorder);
            g2.setStroke(new BasicStroke(1f));
            g2.draw(shape);
            g2.setColor(p.selectionEdge);
            g2.fill(new RoundRectangle2D.Float(0, 0, 4, getHeight(), 4, 4));
        } finally {
            g2.dispose();
        }
    }
}
