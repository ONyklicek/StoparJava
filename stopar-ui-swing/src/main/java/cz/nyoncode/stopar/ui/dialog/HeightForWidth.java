package cz.nyoncode.stopar.ui.dialog;

import java.awt.Component;

/**
 * A component whose height depends on the width it is given: wrapped text, and anything built of it.
 * Swing's layouts ask for a preferred size before they hand out widths, which is the wrong order for
 * text that wraps, so the stacks in this package ask this instead.
 */
interface HeightForWidth {

    int heightFor(int width);

    /** The height a component needs at a width, whatever kind of component it is. */
    static int of(Component component, int width) {
        if (!component.isVisible()) {
            return 0;
        }
        return component instanceof HeightForWidth
                ? ((HeightForWidth) component).heightFor(width)
                : component.getPreferredSize().height;
    }
}
