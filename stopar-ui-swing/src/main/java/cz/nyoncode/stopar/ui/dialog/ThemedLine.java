package cz.nyoncode.stopar.ui.dialog;

import cz.nyoncode.stopar.ui.theme.Theme;

import javax.swing.border.AbstractBorder;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Insets;

/** A one-pixel frame in the input border colour of the palette in force. */
final class ThemedLine extends AbstractBorder {

    private static final long serialVersionUID = 1L;

    @Override
    public void paintBorder(Component c, Graphics g, int x, int y, int width, int height) {
        g.setColor(Theme.palette().inputBorder);
        g.drawRect(x, y, width - 1, height - 1);
    }

    @Override
    public Insets getBorderInsets(Component c, Insets insets) {
        insets.set(1, 1, 1, 1);
        return insets;
    }
}
