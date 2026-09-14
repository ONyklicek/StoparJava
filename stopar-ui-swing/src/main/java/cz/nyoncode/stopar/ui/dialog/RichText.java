package cz.nyoncode.stopar.ui.dialog;

import cz.nyoncode.stopar.ui.theme.Contrast;
import cz.nyoncode.stopar.ui.theme.Fonts;
import cz.nyoncode.stopar.ui.theme.Palette;
import cz.nyoncode.stopar.ui.theme.Theme;

import javax.accessibility.AccessibleContext;
import javax.accessibility.AccessibleRole;
import javax.swing.JComponent;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

/**
 * Text that wraps at the width it is given, in the theme's colours at paint time. Runs of it can be set
 * in bold or in the monospaced face, which is all the help needs; see {@link Wrapping#parse}.
 */
final class RichText extends JComponent implements HeightForWidth {

    private static final long serialVersionUID = 1L;

    private transient List<Wrapping.Span> spans;
    private String plainText;
    private final transient Supplier<Color> colour;
    private int maxWidth = Integer.MAX_VALUE;
    private int leading = 3;
    private boolean chip;

    private RichText(List<Wrapping.Span> spans, String plainText, Font font, Supplier<Color> colour) {
        this.spans = spans;
        this.plainText = plainText;
        this.colour = colour;
        setFont(font);
        setOpaque(false);
    }

    /** Text with {@code `mono`} and {@code **bold**} runs. */
    static RichText markup(String markup, Font font, Supplier<Color> colour) {
        List<Wrapping.Span> spans = Wrapping.parse(markup);
        StringBuilder plain = new StringBuilder();
        for (Wrapping.Span span : spans) {
            plain.append(span.text);
        }
        return new RichText(spans, plain.toString(), font, colour);
    }

    /** Text taken as it is, markup characters included. */
    static RichText plain(String text, Font font, Supplier<Color> colour) {
        return new RichText(spansOf(text, Wrapping.Style.PLAIN), text, font, colour);
    }

    /** A term in the monospaced face on a small plate. */
    static RichText chip(String text, float size) {
        RichText label = new RichText(spansOf(text, Wrapping.Style.PLAIN), text, Fonts.mono(size), () -> Theme.palette().text);
        label.chip = true;
        label.leading = 1;
        label.setBorder(javax.swing.BorderFactory.createEmptyBorder(2, 6, 2, 6));
        return label;
    }

    private static List<Wrapping.Span> spansOf(String text, Wrapping.Style style) {
        return text.isEmpty() ? Collections.<Wrapping.Span>emptyList() : Collections.singletonList(new Wrapping.Span(text, style));
    }

    void setText(String text) {
        if (text.equals(plainText)) {
            return;
        }
        spans = spansOf(text, Wrapping.Style.PLAIN);
        plainText = text;
        revalidate();
        repaint();
    }

    String getText() {
        return plainText;
    }

    /** Lines stop at this width even when there is more room: long lines are hard to read. */
    RichText maxWidth(int width) {
        maxWidth = width;
        return this;
    }

    RichText leading(int pixels) {
        leading = pixels;
        return this;
    }

    /** The colour of the plate behind a chip. */
    static Color chipColour(Palette p) {
        return Contrast.mix(p.surface, p.text, p.dark ? 0.12 : 0.06);
    }

    private Font fontFor(Wrapping.Style style) {
        Font base = getFont();
        switch (style) {
            case BOLD:
                return base.deriveFont(Font.BOLD);
            case MONO:
                return Fonts.mono(Math.max(9f, base.getSize2D() - 0.5f));
            default:
                return base;
        }
    }

    private int lineHeight() {
        FontMetrics plain = getFontMetrics(getFont());
        FontMetrics mono = getFontMetrics(fontFor(Wrapping.Style.MONO));
        return Math.max(plain.getHeight(), mono.getHeight()) + leading;
    }

    private List<List<Wrapping.Piece>> layout(int innerWidth) {
        return Wrapping.lines(spans, Math.min(innerWidth, maxWidth), (text, style) -> getFontMetrics(fontFor(style)).stringWidth(text));
    }

    /** The width the text takes on one line, with the insets. */
    int naturalWidth() {
        Insets insets = getInsets();
        int widest = 0;
        for (List<Wrapping.Piece> line : layout(Integer.MAX_VALUE / 2)) {
            widest = Math.max(widest, lineWidth(line));
        }
        return Math.min(widest, maxWidth) + insets.left + insets.right;
    }

    private int lineWidth(List<Wrapping.Piece> line) {
        if (line.isEmpty()) {
            return 0;
        }
        Wrapping.Piece last = line.get(line.size() - 1);
        return last.x + getFontMetrics(fontFor(last.style)).stringWidth(last.text);
    }

    @Override
    public int heightFor(int width) {
        if (plainText.isEmpty()) {
            return 0;
        }
        Insets insets = getInsets();
        int lines = layout(Math.max(1, width - insets.left - insets.right)).size();
        return insets.top + insets.bottom + lines * lineHeight() - (chip ? leading : 0);
    }

    @Override
    public Dimension getPreferredSize() {
        if (isPreferredSizeSet()) {
            return super.getPreferredSize();
        }
        int natural = naturalWidth();
        int width = getWidth() > 0 ? getWidth() : natural;
        return new Dimension(natural, heightFor(width));
    }

    @Override
    public Dimension getMinimumSize() {
        if (isMinimumSizeSet()) {
            return super.getMinimumSize();
        }
        return new Dimension(Math.min(naturalWidth(), 40), getPreferredSize().height);
    }

    @Override
    public void setBounds(int x, int y, int width, int height) {
        super.setBounds(x, y, width, height);
        if (width > 0 && height != heightFor(width)) {
            Wrapping.revalidateLater(this);
        }
    }

    @Override
    protected void paintComponent(Graphics g) {
        if (plainText.isEmpty()) {
            return;
        }
        Palette p = Theme.palette();
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_OFF);
            Insets insets = getInsets();
            List<List<Wrapping.Piece>> lines = layout(Math.max(1, getWidth() - insets.left - insets.right));
            if (chip) {
                int widest = 0;
                for (List<Wrapping.Piece> line : lines) {
                    widest = Math.max(widest, lineWidth(line));
                }
                g2.setColor(chipColour(p));
                g2.fill(new RoundRectangle2D.Float(0, 0, Math.min(getWidth(), widest + insets.left + insets.right),
                        getHeight(), 7, 7));
            }
            int lineHeight = lineHeight();
            FontMetrics plain = g2.getFontMetrics(getFont());
            int y = insets.top + plain.getAscent() + Math.max(0, (lineHeight - leading - plain.getHeight()) / 2);
            Color ink = isEnabled() ? colour.get() : p.disabled;
            for (List<Wrapping.Piece> line : lines) {
                for (Wrapping.Piece piece : line) {
                    g2.setFont(fontFor(piece.style));
                    g2.setColor(piece.style == Wrapping.Style.BOLD && isEnabled() ? p.text : ink);
                    g2.drawString(piece.text, insets.left + piece.x, y);
                }
                y += lineHeight;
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
                    return AccessibleRole.LABEL;
                }

                @Override
                public String getAccessibleName() {
                    return plainText;
                }
            };
        }
        return accessibleContext;
    }
}
