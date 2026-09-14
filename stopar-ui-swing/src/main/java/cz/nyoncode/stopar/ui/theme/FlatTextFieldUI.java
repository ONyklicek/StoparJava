package cz.nyoncode.stopar.ui.theme;

import javax.swing.JComponent;
import javax.swing.text.JTextComponent;
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.basic.BasicTextFieldUI;
import java.awt.BasicStroke;
import java.awt.Cursor;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;

/**
 * A text field with a rounded plate and a placeholder, read from the client property
 * {@link #PLACEHOLDER}. The border repaints on focus so the focus line comes and goes.
 */
public final class FlatTextFieldUI extends BasicTextFieldUI {

    public static final String PLACEHOLDER = "stopar.placeholder";

    /** {@code Boolean.TRUE} puts a small ✕ at the right end that empties the field. */
    public static final String CLEAR_BUTTON = "stopar.clearButton";

    private static final int CLEAR_SIZE = 18;

    private boolean overClear;

    private final MouseAdapter clearMouse = new MouseAdapter() {
        @Override
        public void mouseMoved(MouseEvent e) {
            update(e);
        }

        @Override
        public void mouseExited(MouseEvent e) {
            if (overClear) {
                overClear = false;
                e.getComponent().setCursor(Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR));
                e.getComponent().repaint();
            }
        }

        @Override
        public void mousePressed(MouseEvent e) {
            JTextComponent field = getComponent();
            if (clearVisible(field) && clearBounds(field).contains(e.getPoint())) {
                field.setText("");
                field.requestFocusInWindow();
                e.consume();
            }
        }

        private void update(MouseEvent e) {
            JTextComponent field = getComponent();
            boolean over = clearVisible(field) && clearBounds(field).contains(e.getPoint());
            if (over != overClear) {
                overClear = over;
                field.setCursor(Cursor.getPredefinedCursor(over ? Cursor.DEFAULT_CURSOR : Cursor.TEXT_CURSOR));
                field.repaint();
            }
        }
    };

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
        getComponent().addMouseListener(clearMouse);
        getComponent().addMouseMotionListener(clearMouse);
    }

    @Override
    protected void uninstallListeners() {
        getComponent().removeFocusListener(repaintOnFocus);
        getComponent().removeMouseListener(clearMouse);
        getComponent().removeMouseMotionListener(clearMouse);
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
            if (clearVisible(field)) {
                java.awt.Rectangle r = clearBounds(field);
                Palette p = Theme.palette();
                if (overClear) {
                    g2.setColor(p.hover);
                    g2.fill(new RoundRectangle2D.Float(r.x, r.y, r.width, r.height, 6, 6));
                }
                g2.setColor(overClear ? p.text : p.faint);
                g2.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                int cx = r.x + r.width / 2;
                int cy = r.y + r.height / 2;
                g2.drawLine(cx - 4, cy - 4, cx + 4, cy + 4);
                g2.drawLine(cx + 4, cy - 4, cx - 4, cy + 4);
            }
        } finally {
            g2.dispose();
        }
        super.paintSafely(g);
    }

    private static boolean clearVisible(JTextComponent field) {
        return Boolean.TRUE.equals(field.getClientProperty(CLEAR_BUTTON)) && field.isEnabled() && field.isEditable()
                && field.getDocument().getLength() > 0;
    }

    private static java.awt.Rectangle clearBounds(JTextComponent field) {
        return new java.awt.Rectangle(field.getWidth() - CLEAR_SIZE - 7, (field.getHeight() - CLEAR_SIZE) / 2, CLEAR_SIZE, CLEAR_SIZE);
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
