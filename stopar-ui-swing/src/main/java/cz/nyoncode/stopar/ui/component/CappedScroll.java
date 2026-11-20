package cz.nyoncode.stopar.ui.component;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.Scrollable;
import javax.swing.ScrollPaneConstants;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Insets;
import java.awt.Rectangle;
import java.util.function.IntSupplier;

/**
 * A stack of rows that grows with what is in it up to a height, and scrolls past that. A hundred
 * file names or ten folders must not push the results off the bottom of the window.
 */
public final class CappedScroll extends JScrollPane {

    private static final long serialVersionUID = 1L;

    private final JComponent content;
    private final IntSupplier maxHeight;

    /**
     * @param maxHeight the most it takes, in pixels, asked at every layout so it can follow the size of
     *                  the window; beyond that a scroll bar appears
     */
    public CappedScroll(JComponent content, IntSupplier maxHeight) {
        super(new Track(content), ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        this.content = content;
        this.maxHeight = maxHeight;
        setBorder(BorderFactory.createEmptyBorder());
        setViewportBorder(null);
        setOpaque(false);
        getViewport().setOpaque(false);
        getVerticalScrollBar().setUnitIncrement(20);
    }

    @Override
    public Dimension getPreferredSize() {
        Dimension wanted = content.getPreferredSize();
        Insets insets = getInsets();
        int cap = maxHeight.getAsInt();
        int height = Math.min(wanted.height, cap) + insets.top + insets.bottom;
        int width = wanted.width + insets.left + insets.right;
        if (wanted.height > cap) {
            width += getVerticalScrollBar().getPreferredSize().width;
        }
        return new Dimension(width, height);
    }

    @Override
    public Dimension getMaximumSize() {
        return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
    }

    @Override
    public Dimension getMinimumSize() {
        return new Dimension(super.getMinimumSize().width, getPreferredSize().height);
    }

    /** Brings a row into view, as when it has just been added at the bottom. */
    public void reveal(JComponent row) {
        revalidate();
        javax.swing.SwingUtilities.invokeLater(() -> {
            Rectangle bounds = javax.swing.SwingUtilities.convertRectangle(row.getParent(), row.getBounds(), getViewport().getView());
            ((JComponent) getViewport().getView()).scrollRectToVisible(bounds);
        });
    }

    /** Takes the width of the viewport, so rows stretch across it instead of scrolling sideways. */
    private static final class Track extends JPanel implements Scrollable {
        private static final long serialVersionUID = 1L;

        Track(JComponent content) {
            super(new BorderLayout());
            setOpaque(false);
            add(content, BorderLayout.NORTH);
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
            return 20;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
            return Math.max(20, visibleRect.height - 20);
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
}
