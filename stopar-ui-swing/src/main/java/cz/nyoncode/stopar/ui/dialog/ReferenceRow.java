package cz.nyoncode.stopar.ui.dialog;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.help.HelpContent;
import cz.nyoncode.stopar.ui.theme.Contrast;
import cz.nyoncode.stopar.ui.theme.Fonts;
import cz.nyoncode.stopar.ui.theme.Palette;
import cz.nyoncode.stopar.ui.theme.Theme;

import javax.accessibility.AccessibleContext;
import javax.accessibility.AccessibleRole;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import java.awt.BasicStroke;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;

/**
 * One row of a reference table: the term on a monospaced plate, what it means beside it, and an
 * example under the meaning. With an action the whole row is a button.
 */
final class ReferenceRow extends JComponent implements HeightForWidth {

    private static final long serialVersionUID = 1L;

    private final RichText term;
    private final RichText meaning;
    private final RichText example;
    private final int termColumn;
    private final int gap;
    private final transient @Nullable Runnable action;
    private boolean hover;

    ReferenceRow(HelpContent.Row row, int termColumn, float meaningSize, float exampleSize, int gap,
                 @Nullable Runnable action) {
        this.termColumn = termColumn;
        this.gap = gap;
        this.action = action;
        term = RichText.chip(row.term(), 12f);
        meaning = RichText.plain(row.meaning(), Fonts.ui(meaningSize), () -> Theme.palette().text);
        example = RichText.plain(row.example(), Fonts.ui(exampleSize), () -> Theme.palette().muted);
        example.setVisible(!row.example().isEmpty());
        add(term);
        add(meaning);
        add(example);
        setOpaque(false);
        if (action != null) {
            setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
            setFocusable(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke("ENTER"), "run");
            getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke("SPACE"), "run");
            getActionMap().put("run", new AbstractAction() {
                private static final long serialVersionUID = 1L;

                @Override
                public void actionPerformed(ActionEvent e) {
                    action.run();
                }
            });
            MouseAdapter mouse = new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    hover = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hover = false;
                    repaint();
                }

                @Override
                public void mouseClicked(MouseEvent e) {
                    if (e.getButton() == MouseEvent.BUTTON1) {
                        action.run();
                    }
                }
            };
            addMouseListener(mouse);
            addFocusListener(new FocusAdapter() {
                @Override
                public void focusGained(FocusEvent e) {
                    scrollRectToVisible(new java.awt.Rectangle(0, 0, getWidth(), getHeight()));
                    repaint();
                }

                @Override
                public void focusLost(FocusEvent e) {
                    repaint();
                }
            });
        } else {
            setBorder(BorderFactory.createEmptyBorder(0, 0, gap, 0));
        }
    }

    private int termWidth() {
        return Math.min(term.naturalWidth(), termColumn - 12);
    }

    @Override
    public int heightFor(int width) {
        Insets insets = getInsets();
        int right = Math.max(40, width - insets.left - insets.right - termColumn);
        int left = term.heightFor(termWidth());
        int text = meaning.heightFor(right) + (example.isVisible() ? 2 + example.heightFor(right) : 0);
        return insets.top + insets.bottom + Math.max(left, text);
    }

    @Override
    public Dimension getPreferredSize() {
        int width = getWidth() > 0 ? getWidth() : termColumn + 320;
        return new Dimension(termColumn + 200, heightFor(width));
    }

    @Override
    public void doLayout() {
        Insets insets = getInsets();
        int right = Math.max(40, getWidth() - insets.left - insets.right - termColumn);
        int termWidth = termWidth();
        term.setBounds(insets.left, insets.top, termWidth, term.heightFor(termWidth));
        int meaningHeight = meaning.heightFor(right);
        meaning.setBounds(insets.left + termColumn, insets.top, right, meaningHeight);
        example.setBounds(insets.left + termColumn, insets.top + meaningHeight + 2, right, example.heightFor(right));
    }

    @Override
    protected void paintComponent(Graphics g) {
        if (action == null || !(hover || hasFocus())) {
            return;
        }
        Palette p = Theme.palette();
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            RoundRectangle2D.Float plate = new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1f, getHeight() - 1f, 8, 8);
            if (hover) {
                g2.setColor(p.hover);
                g2.fill(plate);
            }
            if (hasFocus()) {
                g2.setColor(Contrast.withAlpha(p.focus, 170));
                g2.setStroke(new BasicStroke(1.5f));
                g2.draw(plate);
            }
        } finally {
            g2.dispose();
        }
    }

    @Override
    public AccessibleContext getAccessibleContext() {
        if (accessibleContext == null) {
            accessibleContext = new AccessibleJComponent() {
                private static final long serialVersionUID = 1L;

                @Override
                public AccessibleRole getAccessibleRole() {
                    return action == null ? AccessibleRole.LABEL : AccessibleRole.PUSH_BUTTON;
                }

                @Override
                public String getAccessibleName() {
                    return term.getText() + " – " + meaning.getText();
                }
            };
        }
        return accessibleContext;
    }
}
