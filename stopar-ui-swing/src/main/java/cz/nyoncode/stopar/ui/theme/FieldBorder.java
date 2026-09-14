package cz.nyoncode.stopar.ui.theme;

import javax.swing.border.AbstractBorder;
import javax.swing.plaf.UIResource;
import java.awt.BasicStroke;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;

/**
 * The outline of an input: a rounded hairline, and a thicker line under the text while it has focus —
 * the way a field says "you are typing here" without a glow.
 */
public final class FieldBorder extends AbstractBorder implements UIResource {

    private static final long serialVersionUID = 1L;

    static final int ARC = 8;

    @Override
    public void paintBorder(Component c, Graphics g, int x, int y, int width, int height) {
        Palette p = Theme.palette();
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            boolean focused = focusOwner(c);
            g2.setColor(c.isEnabled() ? p.inputBorder : p.border);
            g2.setStroke(new BasicStroke(1f));
            g2.draw(new RoundRectangle2D.Float(x + 0.5f, y + 0.5f, width - 1f, height - 1f, ARC, ARC));
            if (focused) {
                g2.setClip(x, y + height - 3, width, 3);
                g2.setColor(p.focus);
                g2.setStroke(new BasicStroke(2f));
                g2.draw(new RoundRectangle2D.Float(x + 1f, y + 1f, width - 2f, height - 2f, ARC, ARC));
            }
        } finally {
            g2.dispose();
        }
    }

    private static boolean focusOwner(Component c) {
        if (c.hasFocus()) {
            return true;
        }
        // An editable combo box has the focus in its editor, not in itself.
        if (c instanceof javax.swing.JComboBox) {
            Component editor = ((javax.swing.JComboBox<?>) c).getEditor().getEditorComponent();
            return editor != null && editor.hasFocus();
        }
        return false;
    }

    @Override
    public Insets getBorderInsets(Component c, Insets insets) {
        boolean clearable = c instanceof javax.swing.JComponent
                && Boolean.TRUE.equals(((javax.swing.JComponent) c).getClientProperty(FlatTextFieldUI.CLEAR_BUTTON));
        insets.set(6, 10, 6, clearable ? 30 : 10);
        return insets;
    }
}
