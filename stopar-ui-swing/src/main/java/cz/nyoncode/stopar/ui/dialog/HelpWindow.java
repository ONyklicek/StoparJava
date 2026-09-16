package cz.nyoncode.stopar.ui.dialog;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.help.HelpContent;
import cz.nyoncode.stopar.core.settings.AppSettings;
import cz.nyoncode.stopar.core.util.Version;
import cz.nyoncode.stopar.ui.component.Card;
import cz.nyoncode.stopar.ui.theme.Contrast;
import cz.nyoncode.stopar.ui.theme.Fonts;
import cz.nyoncode.stopar.ui.theme.Icons;
import cz.nyoncode.stopar.ui.theme.Palette;
import cz.nyoncode.stopar.ui.theme.Theme;
import cz.nyoncode.stopar.ui.util.Desktops;
import cz.nyoncode.stopar.ui.util.Ui;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ListCellRenderer;
import javax.swing.ListSelectionModel;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.RoundRectangle2D;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The built-in manual: a table of contents on the left and every chapter one under another on the
 * right. The contents scroll the page rather than switch it, so reading on past the end of a chapter
 * works the way a document does.
 */
public final class HelpWindow {

    private static @Nullable HelpWindow instance;
    private static boolean listening;

    final JDialog dialog;
    private final JList<HelpChapters.Chapter> nav;
    private final JScrollPane scroller;
    private final Column page;
    private final List<JComponent> sections = new ArrayList<>();

    /** Opens the help, or brings it forward when it is open already, at the chapter asked for. */
    public static void show(Window owner, @Nullable String chapter) {
        HelpWindow help = instance;
        if (help == null || !help.dialog.isDisplayable()) {
            help = new HelpWindow(owner);
            instance = help;
            help.dialog.setVisible(true);
        } else {
            help.dialog.setVisible(true);
            help.dialog.toFront();
        }
        HelpWindow shown = help;
        shown.goTo(chapter);
        SwingUtilities.invokeLater(() -> shown.goTo(chapter));
        shown.nav.requestFocusInWindow();
    }

    HelpWindow(@Nullable Window owner) {
        dialog = new JDialog(owner, "Nápověda – Stopař", Dialog.ModalityType.MODELESS);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.setIconImages(Icons.applicationImages());
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                if (instance == HelpWindow.this) {
                    instance = null;
                }
            }
        });
        if (!listening) {
            listening = true;
            Theme.onChange(() -> {
                HelpWindow open = instance;
                if (open != null) {
                    // Everything on the page reads the palette when it paints; a repaint is all it takes.
                    open.dialog.repaint();
                }
            });
        }

        page = Column.padded(8, 12, 12, 30);
        for (HelpDocument.Section section : HelpDocument.sections()) {
            JComponent built = section(section);
            sections.add(built);
            page.add(built);
        }

        scroller = new JScrollPane(page, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroller.setBorder(BorderFactory.createEmptyBorder());
        scroller.getVerticalScrollBar().setUnitIncrement(24);
        scroller.setOpaque(false);
        scroller.getViewport().setOpaque(false);

        nav = new JList<>(HelpChapters.ALL.toArray(new HelpChapters.Chapter[0]));
        nav.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        nav.setOpaque(false);
        nav.setFixedCellHeight(45);
        NavRenderer renderer = new NavRenderer();
        nav.setCellRenderer(renderer);
        nav.getAccessibleContext().setAccessibleName("Obsah nápovědy");
        nav.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                scrollTo(nav.getSelectedIndex());
            }
        });
        MouseAdapter hover = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                int index = nav.locationToIndex(e.getPoint());
                if (index >= 0 && !nav.getCellBounds(index, index).contains(e.getPoint())) {
                    index = -1;
                }
                if (index != renderer.hover) {
                    renderer.hover = index;
                    nav.repaint();
                }
            }

            @Override
            public void mouseExited(MouseEvent e) {
                renderer.hover = -1;
                nav.repaint();
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                // Clicking the chapter already selected goes back to its beginning too.
                int index = nav.locationToIndex(e.getPoint());
                if (index >= 0 && index == nav.getSelectedIndex()) {
                    scrollTo(index);
                }
            }
        };
        nav.addMouseListener(hover);
        nav.addMouseMotionListener(hover);

        JPanel side = Card.clear(new BorderLayout());
        side.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 6));
        side.setPreferredSize(new Dimension(212, 10));
        side.add(nav, BorderLayout.NORTH);

        Surface root = new Surface(new BorderLayout(), p -> p.surface);
        root.add(side, BorderLayout.WEST);
        root.add(scroller, BorderLayout.CENTER);
        dialog.setContentPane(root);

        Ui.key(dialog.getRootPane(), "ESCAPE", "close", dialog::dispose);

        dialog.setSize(940, 720);
        dialog.setMinimumSize(new Dimension(560, 440));
        dialog.setLocationRelativeTo(owner);
    }

    // ---------------------------------------------------------------- navigation

    void goTo(@Nullable String chapter) {
        int index = HelpChapters.indexOf(chapter);
        if (nav.getSelectedIndex() != index) {
            nav.setSelectedIndex(index);
        } else {
            scrollTo(index);
        }
        nav.ensureIndexIsVisible(index);
    }

    /** Puts the chapter at the top of the page, or as near as the end of the page allows. */
    private void scrollTo(int index) {
        if (index < 0 || index >= sections.size()) {
            return;
        }
        dialog.validate();
        int y = index == 0 ? 0 : sections.get(index).getY();
        int bottom = Math.max(0, page.getHeight() - scroller.getViewport().getHeight());
        scroller.getViewport().setViewPosition(new Point(0, Math.min(y, bottom)));
    }

    // ---------------------------------------------------------------- the page

    private JComponent section(HelpDocument.Section section) {
        Column column = new Column();
        column.setBorder(BorderFactory.createEmptyBorder(0, 0, 30, 0));
        RichText title = RichText.plain(section.chapter.title, Fonts.semibold(19f), () -> Theme.palette().text);
        title.setBorder(BorderFactory.createEmptyBorder(4, 0, 8, 0));
        column.add(title);
        for (HelpDocument.Block block : section.blocks) {
            switch (block.kind) {
                case PARAGRAPH: {
                    RichText text = RichText.markup(block.text, Fonts.ui(13f), () -> Theme.palette().text)
                            .maxWidth(640).leading(5);
                    text.setBorder(BorderFactory.createEmptyBorder(0, 0, 10, 0));
                    column.add(text);
                    break;
                }
                case SUBHEADING: {
                    RichText text = RichText.plain(block.text, Fonts.semibold(13f), () -> Theme.palette().text);
                    text.setBorder(BorderFactory.createEmptyBorder(6, 0, 6, 0));
                    column.add(text);
                    break;
                }
                case TABLE:
                    column.add(table(block.rows));
                    break;
                case ABOUT:
                    column.add(about());
                    break;
                default:
                    break;
            }
        }
        column.getAccessibleContext().setAccessibleName(section.chapter.title);
        return column;
    }

    private static JComponent table(List<HelpContent.Row> rows) {
        Column table = new Column();
        table.setBorder(BorderFactory.createEmptyBorder(4, 0, 12, 0));
        for (HelpContent.Row row : rows) {
            table.add(new ReferenceRow(row, 180, 12.5f, 11.5f, 7, null));
        }
        return table;
    }

    private static JComponent about() {
        JPanel about = Card.clear(new BorderLayout(16, 0));
        about.setBorder(BorderFactory.createEmptyBorder(4, 0, 16, 0));

        JLabel mark = new JLabel(Icons.markIcon(56));
        mark.setVerticalAlignment(JLabel.TOP);
        mark.getAccessibleContext().setAccessibleName("Stopař");
        about.add(mark, BorderLayout.WEST);

        JPanel text = new JPanel();
        text.setOpaque(false);
        text.setLayout(new javax.swing.BoxLayout(text, javax.swing.BoxLayout.Y_AXIS));
        JLabel name = Ui.heading("Stopař", 20f);
        JLabel subtitle = Ui.muted("vyhledávání v souborech a jejich obsahu");
        subtitle.setFont(Fonts.ui(12.5f));
        JLabel version = new Ui.ThemedLabel(HelpDocument.aboutVersion(Version.current().toShortString(),
                AppSettings.isPortable()), () -> Theme.palette().faint);
        version.setFont(Fonts.mono(12f));
        //JLabel author = new Ui.ThemedLabel("Vytvořil", () -> Theme.palette().text);
        //JLabel authorName = Ui.heading("Ondřej Nyklíček", 13f);
        JPanel byline = Card.clear(new FlowLayout(FlowLayout.LEFT, 0, 0));
        //byline.add(author);
        //byline.add(javax.swing.Box.createHorizontalStrut(4));
        //byline.add(authorName);
        //LinkButton link = new LinkButton("nyoncode.cz", e -> browse());
        //link.setToolTipText(HelpDocument.SITE);
        //link.getAccessibleContext().setAccessibleName("Otevřít nyoncode.cz");
        JPanel linkRow = Card.clear(new FlowLayout(FlowLayout.LEFT, 0, 0));
        //linkRow.add(link);

        for (JComponent line : new JComponent[] {name, subtitle, version, byline, linkRow}) {
            line.setAlignmentX(Component.LEFT_ALIGNMENT);
        }
        text.add(name);
        text.add(javax.swing.Box.createVerticalStrut(2));
        text.add(subtitle);
        text.add(javax.swing.Box.createVerticalStrut(6));
        text.add(version);
        text.add(javax.swing.Box.createVerticalStrut(14));
        text.add(byline);
        text.add(javax.swing.Box.createVerticalStrut(4));
        linkRow.setBorder(BorderFactory.createEmptyBorder(0, -2, 0, 0));
        text.add(linkRow);
        about.add(text, BorderLayout.CENTER);
        return about;
    }

    private static void browse() {
        try {
            Desktops.browse(HelpDocument.SITE);
        } catch (IOException | RuntimeException e) {
            // No default browser, or it refused to start: not worth interrupting the reader.
        }
    }

    /** A chapter in the contents: a plain line, a filled plate when it is the one selected. */
    private static final class NavRenderer extends JComponent implements ListCellRenderer<HelpChapters.Chapter> {
        private static final long serialVersionUID = 1L;

        int hover = -1;
        private String text = "";
        private boolean selected;
        private boolean hovered;
        private boolean focused;

        NavRenderer() {
            setFont(Fonts.ui(13.5f));
            setOpaque(false);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends HelpChapters.Chapter> list, HelpChapters.Chapter value,
                                                      int index, boolean isSelected, boolean cellHasFocus) {
            text = value.title;
            selected = isSelected;
            hovered = index == hover;
            focused = isSelected && list.hasFocus();
            return this;
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(180, 45);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Palette p = Theme.palette();
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                RoundRectangle2D.Float plate = new RoundRectangle2D.Float(0, 1, getWidth(), getHeight() - 2, 6, 6);
                if (selected) {
                    g2.setColor(p.accent);
                    g2.fill(plate);
                } else if (hovered) {
                    g2.setColor(p.hover);
                    g2.fill(plate);
                }
                if (focused) {
                    g2.setColor(Contrast.withAlpha(p.focus, 200));
                    g2.setStroke(new BasicStroke(2f));
                    g2.draw(new RoundRectangle2D.Float(1.5f, 2.5f, getWidth() - 3f, getHeight() - 5f, 6, 6));
                }
                g2.setFont(getFont());
                g2.setColor(selected ? p.onAccent : p.text);
                java.awt.FontMetrics metrics = g2.getFontMetrics();
                g2.drawString(text, 12, (getHeight() - metrics.getHeight()) / 2 + metrics.getAscent());
            } finally {
                g2.dispose();
            }
        }
    }
}
