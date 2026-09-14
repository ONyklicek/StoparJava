package cz.nyoncode.stopar.ui.dialog;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Insets;
import java.awt.LayoutManager;

/**
 * Children one under another, each as wide as the container, each as tall as it needs at that width.
 * Gaps come from the children's own borders.
 */
final class StackLayout implements LayoutManager {

    /** The width a container that has not been laid out yet is measured at. */
    private static final int NOMINAL_WIDTH = 480;

    @Override
    public void addLayoutComponent(String name, Component comp) {
        // nothing to remember
    }

    @Override
    public void removeLayoutComponent(Component comp) {
        // nothing to forget
    }

    /** The height of the whole stack at a width. */
    static int heightFor(Container parent, int width) {
        Insets insets = parent.getInsets();
        int inner = Math.max(0, width - insets.left - insets.right);
        int height = insets.top + insets.bottom;
        for (Component child : parent.getComponents()) {
            height += HeightForWidth.of(child, inner);
        }
        return height;
    }

    @Override
    public Dimension preferredLayoutSize(Container parent) {
        Insets insets = parent.getInsets();
        int width = 0;
        for (Component child : parent.getComponents()) {
            if (child.isVisible() && !(child instanceof HeightForWidth)) {
                width = Math.max(width, child.getPreferredSize().width);
            }
        }
        width += insets.left + insets.right;
        int measured = parent.getWidth() > 0 ? parent.getWidth() : Math.max(width, NOMINAL_WIDTH);
        return new Dimension(width, heightFor(parent, measured));
    }

    @Override
    public Dimension minimumLayoutSize(Container parent) {
        Dimension preferred = preferredLayoutSize(parent);
        return new Dimension(0, preferred.height);
    }

    @Override
    public void layoutContainer(Container parent) {
        Insets insets = parent.getInsets();
        int width = Math.max(0, parent.getWidth() - insets.left - insets.right);
        int y = insets.top;
        for (Component child : parent.getComponents()) {
            int height = HeightForWidth.of(child, width);
            child.setBounds(insets.left, y, width, height);
            y += height;
        }
    }
}
