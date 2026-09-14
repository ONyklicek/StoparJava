package cz.nyoncode.stopar.ui.theme;

import javax.swing.JComponent;
import javax.swing.text.JTextComponent;
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.basic.BasicTextFieldUI;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;
import java.awt.geom.RoundRectangle2D;

/**
 * A text field with a rounded plate and a placeholder, read from the client property
 * {@link #PLACEHOLDER}. The border repaints on focus so the focus line comes and goes.
 */
public final class FlatTextFieldUI extends BasicTextFieldUI {

    public static final String PLACEHOLDER = "stopar.placeholder";

    private final FocusListener repaintOnFocus = new FocusAdapter() {
        @Override
        public void focusGained(FocusEvent e) {
            e.getComponent().repaint();
        }

        @Override
        public void focusLost(FocusEvent e) {
            e.getComponent().repaint();
        }
    };

    public static ComponentUI createUI(JComponent c) {
        return new FlatTextFieldUI();
    }

    @Override
    protected void installListeners() {
        super.installListeners();
        getComponent().addFocusListener(repaintOnFocus);
    }

    @Override
    protected void uninstallListeners() {
        getComponent().removeFocusListener(repaintOnFocus);
        super.uninstallListeners();
    }

    @Override
    protected void paintSafely(Graphics g) {
        JTextComponent field = getComponent();
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            if (field.getBorder() instanceof FieldBorder) {
                Palette p = Theme.palette();
                g2.setColor(field.isEnabled() && field.isEditable() ? field.getBackground() : p.raised);
                g2.fill(new RoundRectangle2D.Float(0, 0, field.getWidth(), field.getHeight(), FieldBorder.ARC, FieldBorder.ARC));
            }
            Object placeholder = field.getClientProperty(PLACEHOLDER);
            if (placeholder instanceof String && field.getDocument().getLength() == 0) {
                Insets insets = field.getInsets();
                FontMetrics metrics = g2.getFontMetrics(field.getFont());
                int y = insets.top + (field.getHeight() - insets.top - insets.bottom - metrics.getHeight()) / 2 + metrics.getAscent();
                g2.setColor(Theme.palette().faint);
                g2.setFont(field.getFont());
                g2.drawString((String) placeholder, insets.left, y);
            }
        } finally {
            g2.dispose();
        }
        super.paintSafely(g);
    }

    @Override
    protected void paintBackground(Graphics g) {
        JTextComponent field = getComponent();
        if (!(field.getBorder() instanceof FieldBorder) && field.isOpaque()) {
            super.paintBackground(g);
        }
    }

    @Override
    public void installUI(JComponent c) {
        super.installUI(c);
        // The rounded plate is painted here; an opaque field would square its corners off.
        if (c.getBorder() instanceof FieldBorder) {
            c.setOpaque(false);
        }
    }
}
