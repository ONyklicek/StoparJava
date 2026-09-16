package cz.nyoncode.stopar.ui.dialog;

import cz.nyoncode.stopar.core.util.Version;
import cz.nyoncode.stopar.ui.theme.Fonts;
import cz.nyoncode.stopar.ui.theme.Icons;
import cz.nyoncode.stopar.ui.theme.Palette;
import cz.nyoncode.stopar.ui.theme.Theme;
import cz.nyoncode.stopar.ui.util.Ui;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JWindow;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.font.TextAttribute;
import java.awt.geom.RoundRectangle2D;
import java.util.HashMap;
import java.util.Map;

/**
 * The startup screen. Each step it reports is real work done by whoever opened it, not a timer, so it
 * only shows what it is told.
 */
public final class SplashWindow {

    /** Set with wide tracking, which reads as "S T O P A Ř" without depending on a thin space in the font. */
    static final String TITLE = "STOPAŘ";
    static final String SUBTITLE = "vyhledávání v souborech";
    //static final String FOOTER = "Ondřej Nyklíček · NyonCode.cz";
    static final String FOOTER = "";

    final JWindow window;
    private final JLabel stepLabel;
    private final Bar bar;
    private final JPanel root;

    /** Opens the splash in the middle of the screen. Call on the event thread. */
    public static SplashWindow open() {
        SplashWindow splash = new SplashWindow();
        splash.window.setVisible(true);
        splash.root.paintImmediately(0, 0, splash.root.getWidth(), splash.root.getHeight());
        return splash;
    }

    SplashWindow() {
        window = new JWindow();
        window.setIconImages(Icons.applicationImages());
        window.getAccessibleContext().setAccessibleName("Stopař");

        JPanel centre = new JPanel();
        centre.setOpaque(false);
        centre.setLayout(new BoxLayout(centre, BoxLayout.Y_AXIS));

        JLabel mark = new JLabel(Icons.markIcon(60));
        JLabel title = Ui.heading(TITLE, 23f);
        Map<TextAttribute, Object> tracking = new HashMap<>();
        tracking.put(TextAttribute.TRACKING, 0.42f);
        title.setFont(Fonts.semibold(23f).deriveFont(tracking));
        title.getAccessibleContext().setAccessibleName("Stopař");
        // Tracking follows the last letter too; the same space before the first keeps the word centred.
        title.setBorder(BorderFactory.createEmptyBorder(0, Math.round(0.42f * 23f), 0, 0));
        JLabel subtitle = Ui.muted(SUBTITLE);
        subtitle.setFont(Fonts.ui(12f));
        bar = new Bar();
        stepLabel = Ui.muted("Spouštím…");
        stepLabel.setFont(Fonts.ui(12f));

        centre.add(Box.createVerticalGlue());
        add(centre, mark, 0);
        add(centre, title, 18);
        add(centre, subtitle, 4);
        add(centre, bar, 26);
        add(centre, stepLabel, 10);
        centre.add(Box.createVerticalGlue());

        JLabel author = Ui.faint(FOOTER);
        author.setFont(Fonts.ui(10.5f));
        JLabel version = Ui.faint("v " + Version.current().toShortString());
        version.setFont(Fonts.ui(10.5f));
        JPanel footer = new JPanel(new BorderLayout());
        footer.setOpaque(false);
        footer.add(author, BorderLayout.WEST);
        footer.add(version, BorderLayout.EAST);

        root = new Surface(new BorderLayout(), p -> p.window);
        root.setBorder(BorderFactory.createEmptyBorder(28, 18, 16, 18));
        root.add(centre, BorderLayout.CENTER);
        root.add(footer, BorderLayout.SOUTH);

        JComponent frame = new Outline();
        frame.setLayout(new BorderLayout());
        frame.add(root, BorderLayout.CENTER);
        window.setContentPane(frame);
        window.setSize(480, 280);
        window.setLocationRelativeTo(null);
    }

    private static void add(JPanel column, JComponent component, int spaceAbove) {
        if (spaceAbove > 0) {
            column.add(Box.createVerticalStrut(spaceAbove));
        }
        component.setAlignmentX(Component.CENTER_ALIGNMENT);
        column.add(component);
    }

    /**
     * Shows a step. Safe from any thread: off the event thread it is handed over; on it, it paints at once,
     * because the event thread is then busy with the work the step announces.
     */
    public void step(String text, int percent) {
        if (SwingUtilities.isEventDispatchThread()) {
            apply(text, percent);
        } else {
            SwingUtilities.invokeLater(() -> apply(text, percent));
        }
    }

    private void apply(String text, int percent) {
        stepLabel.setText(text);
        bar.value = Math.max(0, Math.min(100, percent));
        root.validate();
        if (window.isShowing()) {
            root.paintImmediately(0, 0, root.getWidth(), root.getHeight());
        }
    }

    String stepText() {
        return stepLabel.getText();
    }

    int percent() {
        return bar.value;
    }

    /** Closes the splash. Safe from any thread. */
    public void close() {
        if (SwingUtilities.isEventDispatchThread()) {
            window.dispose();
        } else {
            SwingUtilities.invokeLater(window::dispose);
        }
    }

    /** The thin progress line: the border colour as the track, the accent as what is done. */
    private static final class Bar extends JComponent {
        private static final long serialVersionUID = 1L;

        volatile int value;

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(260, 3);
        }

        @Override
        public Dimension getMaximumSize() {
            return getPreferredSize();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Palette p = Theme.palette();
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(p.border);
                g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 3, 3));
                g2.setColor(p.selectionEdge);
                g2.fill(new RoundRectangle2D.Float(0, 0, getWidth() * value / 100f, getHeight(), 3, 3));
            } finally {
                g2.dispose();
            }
        }
    }

    /** A hairline around the undecorated window, so it does not melt into a window of the same colour behind it. */
    private static final class Outline extends JPanel {
        private static final long serialVersionUID = 1L;

        Outline() {
            setBorder(BorderFactory.createEmptyBorder(1, 1, 1, 1));
        }

        @Override
        protected void paintComponent(Graphics g) {
            g.setColor(Theme.palette().inputBorder);
            g.fillRect(0, 0, getWidth(), getHeight());
        }
    }
}
