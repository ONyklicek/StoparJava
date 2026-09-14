package cz.nyoncode.stopar.ui.theme;

import cz.nyoncode.stopar.core.annotation.Nullable;

import javax.swing.AbstractButton;
import javax.swing.ButtonModel;
import javax.swing.JComponent;
import javax.swing.JToggleButton;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.UIResource;
import javax.swing.plaf.basic.BasicButtonUI;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;

/**
 * A flat rounded button. What kind of button it is comes from the client property {@link #VARIANT}:
 * <ul>
 *   <li>{@code primary} — filled with the accent (Hledat, Použít);</li>
 *   <li>{@code caution} — filled red (Zastavit);</li>
 *   <li>{@code subtle} — no plate until hovered (+ Přidat složku, ✕);</li>
 *   <li>{@code chip} — a small outlined label in the mono face (jumps to an occurrence);</li>
 *   <li>{@code segment} — one part of a segmented switch, filled with the accent when selected;</li>
 *   <li>anything else — an outlined plate (Procházet, CSV).</li>
 * </ul>
 */
public final class FlatButtonUI extends BasicButtonUI {

    public static final String VARIANT = "stopar.variant";
    public static final String PRIMARY = "primary";
    public static final String CAUTION = "caution";
    public static final String SUBTLE = "subtle";
    public static final String CHIP = "chip";
    public static final String SEGMENT = "segment";

    private static final FlatButtonUI INSTANCE = new FlatButtonUI();

    public static ComponentUI createUI(JComponent c) {
        return INSTANCE;
    }

    @Override
    protected void installDefaults(AbstractButton b) {
        super.installDefaults(b);
        b.setRolloverEnabled(true);
        b.setOpaque(false);
        b.setFocusPainted(true);
        if (b.getBorder() == null || b.getBorder() instanceof UIResource) {
            b.setBorder(new PaddingBorder(CHIP.equals(variant(b)) ? 3 : 6, CHIP.equals(variant(b)) ? 8 : 14));
        }
    }

    /** Insets that the look may replace; a border set by hand stays. */
    private static final class PaddingBorder extends EmptyBorder implements UIResource {
        private static final long serialVersionUID = 1L;

        PaddingBorder(int vertical, int horizontal) {
            super(vertical, horizontal, vertical, horizontal);
        }
    }

    static String variant(AbstractButton b) {
        Object value = b.getClientProperty(VARIANT);
        return value instanceof String ? (String) value : "";
    }

    @Override
    public @Nullable Dimension getPreferredSize(JComponent c) {
        Dimension size = super.getPreferredSize(c);
        if (size == null) {
            return null;
        }
        String variant = variant((AbstractButton) c);
        if (!CHIP.equals(variant) && !SUBTLE.equals(variant)) {
            size.height = Math.max(size.height, 32);
        }
        return size;
    }

    /** The plate, its outline and the text colour for the button's current state. */
    static @Nullable Color[] colors(AbstractButton b) {
        Palette p = Theme.palette();
        ButtonModel model = b.getModel();
        String variant = variant(b);
        boolean selected = model.isSelected() && (b instanceof JToggleButton);
        boolean pressed = model.isArmed() && model.isPressed();
        boolean hover = model.isRollover();
        boolean enabled = model.isEnabled();

        @Nullable Color fill;
        @Nullable Color line = null;
        Color text = enabled ? p.text : p.disabled;

        switch (variant) {
            case PRIMARY:
                fill = !enabled ? p.border : pressed ? p.accentPressed : hover ? p.accentHover : p.accent;
                text = enabled ? p.onAccent : p.disabled;
                break;
            case CAUTION:
                fill = !enabled ? p.border : pressed ? p.caution.darker() : hover ? Contrast.mix(p.caution, p.surface, 0.12) : p.caution;
                text = p.dark ? new Color(0x1A1A1A) : Color.WHITE;
                break;
            case SUBTLE:
                fill = pressed ? p.border : hover ? p.hover : null;
                break;
            case SEGMENT:
                if (selected) {
                    fill = p.accent;
                    text = p.onAccent;
                } else {
                    fill = hover ? p.hover : null;
                    text = enabled ? p.muted : p.disabled;
                }
                break;
            case CHIP:
                fill = pressed ? p.border : hover ? p.hover : p.surface;
                line = p.inputBorder;
                break;
            default:
                fill = !enabled ? p.raised : pressed ? p.border : hover ? p.hover : p.surface;
                line = p.inputBorder;
                break;
        }
        return new Color[] {fill, line, text};
    }

    /** The colour text and glyphs on the button are drawn in. */
    public static Color textColor(AbstractButton b) {
        Color text = colors(b)[2];
        return text == null ? Theme.palette().text : text;
    }

    @Override
    public void paint(Graphics g, JComponent c) {
        AbstractButton b = (AbstractButton) c;
        Palette p = Theme.palette();
        @Nullable Color[] colors = colors(b);
        @Nullable Color fill = colors[0];
        @Nullable Color line = colors[1];

        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            float arc = SEGMENT.equals(variant(b)) ? 6 : 8;
            RoundRectangle2D.Float plate = new RoundRectangle2D.Float(0.5f, 0.5f, c.getWidth() - 1f, c.getHeight() - 1f, arc, arc);
            if (fill != null) {
                g2.setColor(fill);
                g2.fill(plate);
            }
            if (line != null) {
                g2.setColor(line);
                g2.setStroke(new BasicStroke(1f));
                g2.draw(plate);
            }
            if (b.isFocusPainted() && b.hasFocus()) {
                g2.setColor(Contrast.withAlpha(p.focus, 170));
                g2.setStroke(new BasicStroke(1.5f));
                g2.draw(new RoundRectangle2D.Float(1.5f, 1.5f, c.getWidth() - 3f, c.getHeight() - 3f, arc, arc));
            }
            super.paint(g2, c);
        } finally {
            g2.dispose();
        }
    }

    @Override
    protected void paintButtonPressed(Graphics g, AbstractButton b) {
        // the plate already shows it
    }

    @Override
    protected void paintFocus(Graphics g, AbstractButton b, java.awt.Rectangle viewRect,
                              java.awt.Rectangle textRect, java.awt.Rectangle iconRect) {
        // drawn with the plate
    }

    @Override
    protected void paintText(Graphics g, AbstractButton b, java.awt.Rectangle textRect, String text) {
        g.setColor(textColor(b));
        javax.swing.plaf.basic.BasicGraphicsUtils.drawStringUnderlineCharAt(g, text, -1,
                textRect.x + getTextShiftOffset(), textRect.y + g.getFontMetrics().getAscent() + getTextShiftOffset());
    }
}
