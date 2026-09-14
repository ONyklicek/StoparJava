package cz.nyoncode.stopar.ui.component;

import cz.nyoncode.stopar.ui.theme.Palette;
import cz.nyoncode.stopar.ui.theme.Theme;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Cursor;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** A header that opens and closes the content under it, framed like an input. */
public final class Expander extends JPanel {

    private static final long serialVersionUID = 1L;

    private final JButton header;
    private final JComponent content;
    private boolean expanded;
    private final List<Consumer<Boolean>> listeners = new ArrayList<>();

    public Expander(String title, JComponent content, boolean expanded) {
        super(new BorderLayout());
        this.content = content;
        this.expanded = expanded;
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(1, 1, 1, 1));

        header = new JButton(title) {
            private static final long serialVersionUID = 1L;

            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                try {
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                    Palette p = Theme.palette();
                    if (getModel().isRollover()) {
                        g2.setColor(p.hover);
                        g2.fillRect(0, 0, getWidth(), getHeight());
                    }
                    g2.setColor(p.text);
                    g2.setFont(getFont());
                    int baseline = (getHeight() - g2.getFontMetrics().getHeight()) / 2 + g2.getFontMetrics().getAscent();
                    g2.drawString(getText(), 12, baseline);
                    g2.setColor(p.muted);
                    g2.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    int cx = getWidth() - 20;
                    int cy = getHeight() / 2;
                    Path2D chevron = new Path2D.Float();
                    if (Expander.this.expanded) {
                        chevron.moveTo(cx - 5, cy + 2.5);
                        chevron.lineTo(cx, cy - 2.5);
                        chevron.lineTo(cx + 5, cy + 2.5);
                    } else {
                        chevron.moveTo(cx - 5, cy - 2.5);
                        chevron.lineTo(cx, cy + 2.5);
                        chevron.lineTo(cx + 5, cy - 2.5);
                    }
                    g2.draw(chevron);
                } finally {
                    g2.dispose();
                }
            }
        };
        header.setContentAreaFilled(false);
        header.setBorderPainted(false);
        header.setFocusPainted(false);
        header.setRolloverEnabled(true);
        header.setOpaque(false);
        header.setHorizontalAlignment(JButton.LEFT);
        header.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        header.setPreferredSize(new java.awt.Dimension(10, 40));
        header.addActionListener(e -> setExpanded(!this.expanded));

        content.setOpaque(false);
        add(header, BorderLayout.NORTH);
        add(content, BorderLayout.CENTER);
        content.setVisible(expanded);
    }

    public boolean isExpanded() {
        return expanded;
    }

    public void setExpanded(boolean value) {
        if (expanded == value) {
            return;
        }
        expanded = value;
        content.setVisible(value);
        revalidate();
        repaint();
        for (Consumer<Boolean> listener : listeners) {
            listener.accept(value);
        }
    }

    public void onToggle(Consumer<Boolean> listener) {
        listeners.add(listener);
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        header.setEnabled(enabled);
    }

    @Override
    protected void paintComponent(Graphics g) {
        Palette p = Theme.palette();
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            RoundRectangle2D.Float shape = new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1f, getHeight() - 1f, 8, 8);
            g2.setColor(p.dark ? p.raised : p.window);
            g2.fill(shape);
            g2.setColor(p.border);
            g2.draw(shape);
        } finally {
            g2.dispose();
        }
    }
}
