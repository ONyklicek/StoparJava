package cz.nyoncode.stopar.ui.dialog;

import cz.nyoncode.stopar.ui.theme.Palette;
import cz.nyoncode.stopar.ui.theme.Theme;

import javax.swing.JPanel;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.LayoutManager;
import java.util.function.Function;

/** A panel filled with a colour of the palette in force, picked at paint time. */
public final class Surface extends JPanel {

    private static final long serialVersionUID = 1L;

    private final transient Function<Palette, Color> colour;

    public Surface(LayoutManager layout, Function<Palette, Color> colour) {
        super(layout);
        this.colour = colour;
        setOpaque(true);
    }

    @Override
    public Color getBackground() {
        return colour == null ? super.getBackground() : colour.apply(Theme.palette());
    }

    @Override
    protected void paintComponent(Graphics g) {
        g.setColor(getBackground());
        g.fillRect(0, 0, getWidth(), getHeight());
    }
}
