package cz.nyoncode.stopar.ui.dialog;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.help.HelpContent;
import cz.nyoncode.stopar.ui.theme.FlatButtonUI;
import cz.nyoncode.stopar.ui.theme.Fonts;
import cz.nyoncode.stopar.ui.theme.Theme;
import cz.nyoncode.stopar.ui.util.Ui;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;
import java.awt.AWTEvent;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GraphicsConfiguration;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.function.Consumer;

/**
 * The regular expression cheat sheet under the "?" beside the regex switch. Clicking a pattern types it
 * into the query, which is faster than reading and retyping it.
 *
 * <p>It is a small undecorated window rather than a popup menu so that the keyboard can walk through
 * its rows. It closes when it loses focus — a click anywhere else — and on Esc.
 */
public final class RegexHelpPopup {

    static final String CAPTION = "REGULÁRNÍ VÝRAZY";
    static final String INTRO = "Klikněte na vzor a vloží se do hledaného výrazu. Zaškrtnutí „Regulární výraz“ je potřeba, "
            + "jinak se výraz hledá doslova.";

    private static final int WIDTH = 460;
    private static final int LIST_HEIGHT = 320;

    private static @Nullable RegexHelpPopup open;
    /** When the last popup closed and under which anchor, so a second click on "?" closes it instead of reopening. */
    private static long closedAt;
    private static @Nullable Component closedUnder;

    final JDialog dialog;
    private final Component anchor;
    /** Closes the popup on a press anywhere else in the application, even when it never got the focus. */
    private final AWTEventListener outside;

    /** Shows the cheat sheet under the anchor, or closes it when it is already open under it. */
    public static void show(Component anchor, Consumer<String> insert, Runnable openBuilder, Runnable openHelp) {
        RegexHelpPopup current = open;
        if (current != null) {
            current.close();
            if (current.anchor == anchor) {
                return;
            }
        }
        if (closedUnder == anchor && System.currentTimeMillis() - closedAt < 250) {
            // The click on the anchor is what took the focus away and closed it; that click meant "close".
            return;
        }
        RegexHelpPopup popup = new RegexHelpPopup(anchor, insert, openBuilder, openHelp);
        open = popup;
        popup.place();
        Toolkit.getDefaultToolkit().addAWTEventListener(popup.outside, AWTEvent.MOUSE_EVENT_MASK);
        popup.dialog.setVisible(true);
    }

    RegexHelpPopup(Component anchor, Consumer<String> insert, Runnable openBuilder, Runnable openHelp) {
        this.anchor = anchor;
        Window owner = SwingUtilities.getWindowAncestor(anchor);
        dialog = new JDialog(owner, "Regulární výrazy", Dialog.ModalityType.MODELESS);
        this.outside = event -> {
            if (event.getID() == MouseEvent.MOUSE_PRESSED && event.getSource() instanceof Component
                    && SwingUtilities.getWindowAncestor((Component) event.getSource()) != this.dialog
                    && event.getSource() != this.dialog) {
                close();
            }
        };
        dialog.setUndecorated(true);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.setFocusableWindowState(true);

        Column body = Column.padded(12, 14, 12, 14);
        body.add(Ui.caption(CAPTION));
        RichText intro = RichText.plain(INTRO, Fonts.ui(12f), () -> Theme.palette().muted);
        intro.setBorder(BorderFactory.createEmptyBorder(6, 0, 10, 0));
        body.add(intro);

        Column rows = new Column();
        int inner = WIDTH - 28 - 14;
        for (HelpContent.Row row : HelpContent.REGEX_SYNTAX) {
            rows.add(new ReferenceRow(row, 78, 12f, 11f, 0, () -> {
                close();
                insert.accept(row.term());
            }));
        }
        JScrollPane scroller = new JScrollPane(rows, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroller.setBorder(BorderFactory.createEmptyBorder());
        scroller.setOpaque(false);
        scroller.getViewport().setOpaque(false);
        scroller.getVerticalScrollBar().setUnitIncrement(20);
        scroller.setPreferredSize(new Dimension(inner, Math.min(LIST_HEIGHT, rows.heightFor(inner))));
        body.add(scroller);

        JButton build = Ui.button("Sestavit výraz", FlatButtonUI.PRIMARY, e -> {
            close();
            openBuilder.run();
        });
        build.setToolTipText("Poskládá výraz z hotových dílků, bez psaní značek");
        JButton help = Ui.button("Celá nápověda", null, e -> {
            close();
            openHelp.run();
        });
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        buttons.setOpaque(false);
        buttons.add(build);
        buttons.add(javax.swing.Box.createHorizontalStrut(6));
        buttons.add(help);
        buttons.setBorder(BorderFactory.createEmptyBorder(10, 0, 0, 0));
        body.add(buttons);

        Surface root = new Surface(new BorderLayout(), p -> p.surface);
        root.setBorder(new ThemedLine());
        root.add(body, BorderLayout.CENTER);
        dialog.setContentPane(root);
        dialog.getRootPane().getAccessibleContext().setAccessibleName("Nápověda k regulárním výrazům");

        Ui.key(dialog.getRootPane(), "ESCAPE", "close", this::closeAndReturn);
        dialog.addWindowFocusListener(new WindowAdapter() {
            @Override
            public void windowLostFocus(WindowEvent e) {
                close();
            }
        });
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent e) {
                build.requestFocusInWindow();
            }
        });
        int height = body.heightFor(WIDTH - 2) + 2;
        dialog.setSize(WIDTH, height);
    }

    /** Under the anchor, nudged to the left as the original was, and kept on the screen. */
    private void place() {
        if (!anchor.isShowing()) {
            dialog.setLocationRelativeTo(null);
            return;
        }
        Point at = anchor.getLocationOnScreen();
        int x = at.x - 40;
        int y = at.y + anchor.getHeight() + 6;
        GraphicsConfiguration config = anchor.getGraphicsConfiguration();
        if (config != null) {
            Rectangle screen = config.getBounds();
            Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(config);
            int right = screen.x + screen.width - insets.right;
            int bottom = screen.y + screen.height - insets.bottom;
            x = Math.max(screen.x + insets.left, Math.min(x, right - dialog.getWidth()));
            if (y + dialog.getHeight() > bottom) {
                y = Math.max(screen.y + insets.top, at.y - dialog.getHeight() - 6);
            }
        }
        dialog.setLocation(x, y);
    }

    private void closeAndReturn() {
        close();
        if (anchor instanceof JComponent) {
            ((JComponent) anchor).requestFocusInWindow();
        }
    }

    void close() {
        Toolkit.getDefaultToolkit().removeAWTEventListener(outside);
        if (open == this) {
            open = null;
            closedAt = System.currentTimeMillis();
            closedUnder = anchor;
        }
        if (dialog.isDisplayable()) {
            dialog.dispose();
        }
    }
}
