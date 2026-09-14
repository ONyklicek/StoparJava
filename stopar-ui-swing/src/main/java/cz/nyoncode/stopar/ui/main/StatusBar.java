package cz.nyoncode.stopar.ui.main;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;
import cz.nyoncode.stopar.ui.component.Card;
import cz.nyoncode.stopar.ui.component.Elide;
import cz.nyoncode.stopar.ui.theme.FlatButtonUI;
import cz.nyoncode.stopar.ui.theme.Fonts;
import cz.nyoncode.stopar.ui.theme.Icons;
import cz.nyoncode.stopar.ui.theme.Palette;
import cz.nyoncode.stopar.ui.theme.Theme;
import cz.nyoncode.stopar.ui.util.Ui;

import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JToggleButton;
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.util.EnumMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The line along the bottom: a thin progress bar with its percentage, what is happening, the file being
 * read, "Nepřečteno (N)" when something was left unread, help, and the three theme buttons.
 */
@NotThreadSafe
final class StatusBar {

    private final JPanel root = Card.clear(new BorderLayout(12, 0));
    private final Progress progress = new Progress();
    private final JLabel percent = Ui.faint("");
    private final JLabel status = new JLabel("Připraven");
    private final JLabel currentFile = Ui.faint("");
    private final JButton errors;
    private final Map<cz.nyoncode.stopar.ui.theme.Theme.Mode, JToggleButton> themes =
            new EnumMap<>(cz.nyoncode.stopar.ui.theme.Theme.Mode.class);
    private String currentPath = "";

    StatusBar(Runnable toggleErrors, Runnable help, Consumer<Theme.Mode> theme) {
        root.setBorder(BorderFactory.createEmptyBorder(8, 4, 2, 4));
        percent.setPreferredSize(new Dimension(44, 18));

        JPanel left = Card.clear(new FlowLayout(FlowLayout.LEFT, 10, 0));
        left.add(progress);
        left.add(percent);
        left.add(status);

        errors = Ui.button("Nepřečteno (0)", FlatButtonUI.SUBTLE, e -> toggleErrors.run());
        errors.setIcon(Icons.glyph(Icons.Glyph.WARNING, 14, Theme.palette().caution));
        errors.setVisible(false);
        errors.setToolTipText("Soubory, do kterých se nepodařilo nebo nesmělo nahlédnout");

        JButton helpButton = Ui.iconButton(Icons.Glyph.HELP, "Nápověda (F1)", null, e -> help.run());

        JPanel switcher = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 0)) {
            private static final long serialVersionUID = 1L;

            @Override
            protected void paintComponent(Graphics g) {
                Palette p = Theme.palette();
                Graphics2D g2 = (Graphics2D) g.create();
                try {
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setColor(p.dark ? p.raised : p.surface);
                    g2.fill(new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1f, getHeight() - 1f, 8, 8));
                    g2.setColor(p.border);
                    g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1f, getHeight() - 1f, 8, 8));
                } finally {
                    g2.dispose();
                }
            }
        };
        switcher.setOpaque(false);
        switcher.setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));
        ButtonGroup group = new ButtonGroup();
        addTheme(switcher, group, Theme.Mode.LIGHT, Icons.Glyph.SUN, "Světlý vzhled", theme);
        addTheme(switcher, group, Theme.Mode.SYSTEM, Icons.Glyph.SCREEN, "Podle systému", theme);
        addTheme(switcher, group, Theme.Mode.DARK, Icons.Glyph.MOON, "Tmavý vzhled", theme);

        JPanel right = Card.clear(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        right.add(currentFile);
        right.add(errors);
        right.add(helpButton);
        right.add(switcher);

        root.add(left, BorderLayout.WEST);
        root.add(right, BorderLayout.EAST);
        markTheme(Theme.mode());

        // The file name is elided to what fits between the status and the buttons.
        root.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                elide();
            }
        });
    }

    private void addTheme(JPanel panel, ButtonGroup group, Theme.Mode mode, Icons.Glyph glyph, String tooltip,
                          Consumer<Theme.Mode> theme) {
        JToggleButton button = new JToggleButton(Icons.glyph(glyph, 15));
        button.putClientProperty(FlatButtonUI.VARIANT, FlatButtonUI.SEGMENT);
        button.updateUI();
        button.setBorder(BorderFactory.createEmptyBorder(5, 8, 5, 8));
        button.setToolTipText(tooltip);
        button.getAccessibleContext().setAccessibleName(tooltip);
        button.addActionListener(e -> theme.accept(mode));
        group.add(button);
        themes.put(mode, button);
        panel.add(button);
    }

    void markTheme(Theme.Mode mode) {
        JToggleButton button = themes.get(mode);
        if (button != null) {
            button.setSelected(true);
        }
    }

    JComponent component() {
        return root;
    }

    void setStatus(String text) {
        status.setText(text);
    }

    /** -1 for "working, amount unknown". */
    void setProgress(double value) {
        progress.set(value);
        percent.setText(value < 0 ? "" : Math.round(value) + " %");
    }

    void setCurrentFile(String path) {
        currentPath = path;
        elide();
    }

    private void elide() {
        int width = Math.max(80, root.getWidth() / 3);
        currentFile.setText(Elide.path(currentPath, currentFile.getFontMetrics(currentFile.getFont()), width));
        currentFile.setToolTipText(currentPath.isEmpty() ? null : currentPath);
    }

    void setErrors(int count) {
        errors.setText("Nepřečteno (" + count + ")");
        errors.setVisible(count > 0);
    }

    /** A four-pixel bar; indeterminate shows a moving segment. */
    private static final class Progress extends JComponent {
        private static final long serialVersionUID = 1L;

        private double value;
        private int phase;
        private final Timer spin = new Timer(40, e -> {
            phase = (phase + 4) % 200;
            repaint();
        });

        Progress() {
            setPreferredSize(new Dimension(170, 10));
            setFont(Fonts.ui());
        }

        void set(double next) {
            value = next;
            if (next < 0) {
                spin.start();
            } else {
                spin.stop();
            }
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Palette p = Theme.palette();
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int y = getHeight() / 2 - 2;
                int width = getWidth();
                g2.setColor(p.border);
                g2.fill(new RoundRectangle2D.Float(0, y, width, 4, 4, 4));
                g2.setColor(p.accent);
                if (value < 0) {
                    double start = (phase / 200.0) * (width + 60) - 60;
                    g2.setClip(0, y, width, 4);
                    g2.fill(new RoundRectangle2D.Double(start, y, 60, 4, 4, 4));
                } else if (value > 0) {
                    g2.fill(new RoundRectangle2D.Double(0, y, width * Math.min(100, value) / 100.0, 4, 4, 4));
                }
            } finally {
                g2.dispose();
            }
        }
    }
}
