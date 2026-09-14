package cz.nyoncode.stopar.ui.theme;

import javax.swing.JComponent;
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.basic.BasicSplitPaneDivider;
import javax.swing.plaf.basic.BasicSplitPaneUI;
import java.awt.Graphics;

/** A split pane whose divider is a gap in the window's colour, not a raised bar. */
public final class FlatSplitPaneUI extends BasicSplitPaneUI {

    public static ComponentUI createUI(JComponent c) {
        return new FlatSplitPaneUI();
    }

    @Override
    public BasicSplitPaneDivider createDefaultDivider() {
        return new BasicSplitPaneDivider(this) {
            private static final long serialVersionUID = 1L;

            @Override
            public void paint(Graphics g) {
                g.setColor(Theme.palette().window);
                g.fillRect(0, 0, getWidth(), getHeight());
            }
        };
    }
}
