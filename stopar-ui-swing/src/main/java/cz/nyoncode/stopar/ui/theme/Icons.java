package cz.nyoncode.stopar.ui.theme;

import cz.nyoncode.stopar.core.annotation.Nullable;

import javax.swing.AbstractButton;
import javax.swing.Icon;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Arc2D;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/**
 * The interface glyphs, drawn on a 24×24 grid as strokes, and the application mark: a footprint with a
 * magnifier over the lower right corner on a green tile.
 */
public final class Icons {

    /** The glyphs the window uses. */
    public enum Glyph {
        SEARCH, ADD, REMOVE, SUN, MOON, SCREEN, FOLDER, OPEN, COPY, EXPORT, ARCHIVE, DETACH, HELP, WARNING
    }

    private static final Color TILE_TOP = new Color(0x35836B);
    private static final Color TILE_BOTTOM = new Color(0x1F5245);
    private static final Color GLYPH = new Color(0xEDF4F1);

    private Icons() {
    }

    /** A glyph drawn in the colour of the button it sits on, or in the given colour. */
    public static Icon glyph(Glyph glyph, int size) {
        return new GlyphIcon(glyph, size, null);
    }

    public static Icon glyph(Glyph glyph, int size, Color colour) {
        return new GlyphIcon(glyph, size, colour);
    }

    private static final class GlyphIcon implements Icon {
        private final Glyph glyph;
        private final int size;
        private final @Nullable Color colour;

        GlyphIcon(Glyph glyph, int size, @Nullable Color colour) {
            this.glyph = glyph;
            this.size = size;
            this.colour = colour;
        }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                Color ink = colour;
                if (ink == null) {
                    ink = c instanceof AbstractButton && ((AbstractButton) c).getUI() instanceof FlatButtonUI
                            ? FlatButtonUI.textColor((AbstractButton) c)
                            : c.isEnabled() ? Theme.palette().text : Theme.palette().disabled;
                }
                g2.setColor(ink);
                g2.translate(x, y);
                double scale = size / 24.0;
                g2.scale(scale, scale);
                g2.setStroke(new BasicStroke((float) (1.7 / Math.max(0.6, scale) * Math.min(1.0, scale * 1.2)),
                        BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                draw(g2, glyph);
            } finally {
                g2.dispose();
            }
        }

        @Override
        public int getIconWidth() {
            return size;
        }

        @Override
        public int getIconHeight() {
            return size;
        }
    }

    private static void draw(Graphics2D g, Glyph glyph) {
        switch (glyph) {
            case SEARCH:
                g.draw(new Ellipse2D.Double(3, 3, 13, 13));
                g.draw(new Line2D.Double(14.5, 14.5, 21, 21));
                break;
            case ADD:
                g.draw(new Line2D.Double(12, 5, 12, 19));
                g.draw(new Line2D.Double(5, 12, 19, 12));
                break;
            case REMOVE:
                g.draw(new Line2D.Double(7, 7, 17, 17));
                g.draw(new Line2D.Double(17, 7, 7, 17));
                break;
            case SUN:
                g.draw(new Ellipse2D.Double(7.5, 7.5, 9, 9));
                double[][] rays = {{12, 1.5, 12, 3.5}, {12, 20.5, 12, 22.5}, {3.9, 3.9, 5.3, 5.3}, {18.7, 18.7, 20.1, 20.1},
                        {1.5, 12, 3.5, 12}, {20.5, 12, 22.5, 12}, {3.9, 20.1, 5.3, 18.7}, {18.7, 5.3, 20.1, 3.9}};
                for (double[] r : rays) {
                    g.draw(new Line2D.Double(r[0], r[1], r[2], r[3]));
                }
                break;
            case MOON: {
                Area moon = new Area(new Ellipse2D.Double(3, 3, 18, 18));
                moon.subtract(new Area(new Ellipse2D.Double(9, -1, 16, 16)));
                g.fill(moon);
                break;
            }
            case SCREEN:
                g.draw(new RoundRectangle2D.Double(3.5, 4.5, 17, 11.5, 2, 2));
                g.draw(new Line2D.Double(12, 16, 12, 19));
                g.draw(new Line2D.Double(8, 19.5, 16, 19.5));
                break;
            case FOLDER: {
                Path2D p = new Path2D.Double();
                p.moveTo(2.5, 5.5);
                p.lineTo(9, 5.5);
                p.lineTo(11, 8);
                p.lineTo(21.5, 8);
                p.lineTo(21.5, 19.5);
                p.lineTo(2.5, 19.5);
                p.closePath();
                g.draw(p);
                break;
            }
            case OPEN: {
                Path2D p = new Path2D.Double();
                p.moveTo(14, 3);
                p.lineTo(21, 3);
                p.lineTo(21, 10);
                p.moveTo(21, 3);
                p.lineTo(11, 13);
                p.moveTo(19, 14);
                p.lineTo(19, 21);
                p.lineTo(3, 21);
                p.lineTo(3, 5);
                p.lineTo(10, 5);
                g.draw(p);
                break;
            }
            case COPY: {
                g.draw(new RoundRectangle2D.Double(8, 8, 12, 13, 2, 2));
                Path2D p = new Path2D.Double();
                p.moveTo(5, 16);
                p.lineTo(4, 16);
                p.lineTo(4, 3);
                p.lineTo(16, 3);
                p.lineTo(16, 4);
                g.draw(p);
                break;
            }
            case EXPORT: {
                Path2D p = new Path2D.Double();
                p.moveTo(12, 16);
                p.lineTo(12, 3);
                p.moveTo(7, 8);
                p.lineTo(12, 3);
                p.lineTo(17, 8);
                p.moveTo(3, 16);
                p.lineTo(3, 21);
                p.lineTo(21, 21);
                p.lineTo(21, 16);
                g.draw(p);
                break;
            }
            case ARCHIVE: {
                g.draw(new RoundRectangle2D.Double(3.5, 3.5, 17, 17, 2.5, 2.5));
                g.draw(new Line2D.Double(12, 3.5, 12, 6));
                g.draw(new Line2D.Double(12, 8, 12, 9.5));
                g.draw(new RoundRectangle2D.Double(10, 11.5, 4, 5, 1.2, 1.2));
                break;
            }
            case DETACH: {
                Path2D p = new Path2D.Double();
                p.moveTo(14, 4);
                p.lineTo(20, 4);
                p.lineTo(20, 10);
                p.moveTo(20, 4);
                p.lineTo(13, 11);
                p.moveTo(10, 20);
                p.lineTo(4, 20);
                p.lineTo(4, 14);
                p.moveTo(4, 20);
                p.lineTo(11, 13);
                g.draw(p);
                break;
            }
            case HELP: {
                g.draw(new Arc2D.Double(8, 4, 8, 8, 160, -250, Arc2D.OPEN));
                Path2D p = new Path2D.Double();
                p.moveTo(14.6, 10.6);
                p.quadTo(12, 12, 12, 15);
                g.draw(p);
                g.fill(new Ellipse2D.Double(10.9, 18.2, 2.2, 2.2));
                break;
            }
            case WARNING: {
                Path2D p = new Path2D.Double();
                p.moveTo(12, 3);
                p.lineTo(22, 20);
                p.lineTo(2, 20);
                p.closePath();
                g.draw(p);
                g.draw(new Line2D.Double(12, 9, 12, 14));
                g.fill(new Ellipse2D.Double(11, 16, 2, 2));
                break;
            }
            default:
                break;
        }
    }

    // ---------------------------------------------------------------- the mark

    /** The mark at the usual window icon sizes. */
    public static List<Image> applicationImages() {
        List<Image> images = new ArrayList<>();
        for (int size : new int[] {16, 20, 24, 32, 40, 48, 64, 128, 256}) {
            images.add(mark(size));
        }
        return images;
    }

    /** The mark as an icon for labels, such as the splash and the About section. */
    public static Icon markIcon(int size) {
        return new javax.swing.ImageIcon(mark(size));
    }

    /**
     * The mark rendered at a size. Below 32 px the lens is dropped and the footprint thickened: two
     * competing shapes inside a few pixels resolve into neither.
     */
    public static BufferedImage mark(int size) {
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            double scale = size / 64.0;
            g.scale(scale, scale);
            GradientPaint tile = new GradientPaint(0, 0, TILE_TOP, 0, 64, TILE_BOTTOM);
            g.setPaint(tile);
            g.fill(new RoundRectangle2D.Double(0, 0, 64, 64, 28, 28));
            g.setColor(GLYPH);
            if (size < 32) {
                g.fill(ellipse(20, 15, 6.2, 7.0, 0));
                g.fill(ellipse(32.5, 10.5, 4.8, 5.4, 0));
                g.fill(ellipse(42.5, 14.5, 4.2, 4.7, 0));
                g.fill(ellipse(31, 31, 15.5, 12.2, -14));
                g.fill(ellipse(25.5, 52, 10.2, 11.5, -8));
            } else {
                g.fill(ellipse(17, 14, 4.3, 4.9, 0));
                g.fill(ellipse(25.5, 10.6, 3.3, 3.7, 0));
                g.fill(ellipse(32.6, 11.4, 3.0, 3.4, 0));
                g.fill(ellipse(38.6, 14.2, 2.7, 3.0, 0));
                g.fill(ellipse(43.4, 18.4, 2.4, 2.7, 0));
                g.fill(ellipse(27.5, 27.5, 12.2, 9.6, -14));
                g.fill(ellipse(22.5, 48, 8.2, 9.8, -8));
                // The halo repaints the tile behind the lens so the two shapes stay separate.
                g.setPaint(tile);
                g.fill(ellipse(45, 44, 14.2, 14.2, 0));
                g.setColor(new Color(255, 255, 255, 0x22));
                g.fill(ellipse(45, 44, 9.6, 9.6, 0));
                g.setColor(GLYPH);
                g.setStroke(new BasicStroke(3.4f));
                g.draw(ellipse(45, 44, 9.6, 9.6, 0));
                g.setStroke(new BasicStroke(4.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(new Line2D.Double(51.9, 50.9, 57.0, 56.0));
            }
        } finally {
            g.dispose();
        }
        return image;
    }

    private static Shape ellipse(double cx, double cy, double rx, double ry, double degrees) {
        Shape shape = new Ellipse2D.Double(cx - rx, cy - ry, rx * 2, ry * 2);
        return degrees == 0 ? shape : AffineTransform.getRotateInstance(Math.toRadians(degrees), cx, cy).createTransformedShape(shape);
    }
}
