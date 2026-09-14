package cz.nyoncode.stopar.ui.dialog;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JViewport;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Rectangle;

/**
 * A transparent {@link StackLayout} panel. Inside a scroll pane it follows the viewport's width, so the
 * text in it wraps instead of scrolling sideways.
 */
final class Column extends JPanel implements HeightForWidth, Scrollable {

    private static final long serialVersionUID = 1L;

    Column() {
        super(new StackLayout());
        setOpaque(false);
    }

    /** A column with padding around it. */
    static Column padded(int top, int left, int bottom, int right) {
        Column column = new Column();
        column.setBorder(BorderFactory.createEmptyBorder(top, left, bottom, right));
        return column;
    }

    /** Adds a component with space above it. */
    Column add(JComponent component, int spaceAbove) {
        if (spaceAbove > 0) {
            component.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createEmptyBorder(spaceAbove, 0, 0, 0), component.getBorder()));
        }
        add(component);
        return this;
    }

    @Override
    public int heightFor(int width) {
        return StackLayout.heightFor(this, width);
    }

    @Override
    public Dimension getPreferredSize() {
        Container parent = getParent();
        if (parent instanceof JViewport && parent.getWidth() > 0) {
            return new Dimension(parent.getWidth(), heightFor(parent.getWidth()));
        }
        return super.getPreferredSize();
    }

    @Override
    public void setBounds(int x, int y, int width, int height) {
        boolean widthChanged = width != getWidth();
        super.setBounds(x, y, width, height);
        if (widthChanged && !(getParent() instanceof JViewport)) {
            // A different width wraps the text differently; the parent has to hear the new height.
            Wrapping.revalidateLater(this);
        }
    }

    @Override
    public Dimension getPreferredScrollableViewportSize() {
        return getPreferredSize();
    }

    @Override
    public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
        return 24;
    }

    @Override
    public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
        return orientation == SwingConstants.VERTICAL ? Math.max(24, visibleRect.height - 48) : visibleRect.width;
    }

    @Override
    public boolean getScrollableTracksViewportWidth() {
        return true;
    }

    @Override
    public boolean getScrollableTracksViewportHeight() {
        return false;
    }
}
