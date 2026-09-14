package cz.nyoncode.stopar.ui.theme;

import javax.swing.BorderFactory;
import javax.swing.UIDefaults;
import javax.swing.border.Border;
import javax.swing.plaf.ColorUIResource;
import javax.swing.plaf.FontUIResource;
import javax.swing.plaf.InsetsUIResource;
import javax.swing.plaf.metal.DefaultMetalTheme;
import javax.swing.plaf.metal.MetalLookAndFeel;
import java.awt.Color;
import java.awt.Font;

/**
 * Metal with the theme's colours and flat, rounded controls drawn by the delegates in this package.
 * Metal is the base because it is on every JRE and honours colour defaults everywhere, which a
 * native look does not — and a dark theme is exactly what native looks refuse.
 */
public final class StoparLookAndFeel extends MetalLookAndFeel {

    private static final long serialVersionUID = 1L;

    private final transient Palette palette;

    public StoparLookAndFeel(Palette palette) {
        this.palette = palette;
        setCurrentTheme(new PaletteMetalTheme(palette));
    }

    @Override
    public String getName() {
        return "Stopař";
    }

    @Override
    public String getID() {
        return "Stopar";
    }

    @Override
    public String getDescription() {
        return "Flat light and dark look for Stopař";
    }

    @Override
    protected void initClassDefaults(UIDefaults table) {
        super.initClassDefaults(table);
        String base = StoparLookAndFeel.class.getPackage().getName() + ".";
        table.put("ButtonUI", base + "FlatButtonUI");
        table.put("ToggleButtonUI", base + "FlatButtonUI");
        table.put("TextFieldUI", base + "FlatTextFieldUI");
        table.put("ScrollBarUI", base + "FlatScrollBarUI");
        table.put("ComboBoxUI", base + "FlatComboBoxUI");
        table.put("SplitPaneUI", base + "FlatSplitPaneUI");
    }

    @Override
    protected void initComponentDefaults(UIDefaults table) {
        super.initComponentDefaults(table);
        Palette p = palette;
        FontUIResource font = new FontUIResource(Fonts.ui());
        ColorUIResource text = new ColorUIResource(p.text);
        ColorUIResource surface = new ColorUIResource(p.surface);
        ColorUIResource window = new ColorUIResource(p.window);
        ColorUIResource selection = new ColorUIResource(p.dark ? new Color(0x3D5A4F) : new Color(0xCDE3DA));
        Border empty = BorderFactory.createEmptyBorder();

        for (String key : new String[] {"Button", "ToggleButton", "Label", "CheckBox", "RadioButton", "TextField",
                "PasswordField", "TextArea", "TextPane", "EditorPane", "ComboBox", "List", "Table", "TableHeader",
                "ToolTip", "Menu", "MenuItem", "PopupMenu", "CheckBoxMenuItem", "RadioButtonMenuItem", "OptionPane",
                "Panel", "ScrollPane", "Viewport", "TitledBorder", "Spinner", "FormattedTextField", "ProgressBar",
                "Tree", "FileChooser", "InternalFrame", "Slider", "TabbedPane"}) {
            table.put(key + ".font", font);
        }

        table.put("Panel.background", window);
        table.put("Panel.foreground", text);
        table.put("Label.foreground", text);
        table.put("Label.disabledForeground", new ColorUIResource(p.disabled));
        table.put("Viewport.background", surface);
        table.put("ScrollPane.background", surface);
        table.put("ScrollPane.border", empty);
        table.put("OptionPane.background", window);
        table.put("OptionPane.messageForeground", text);
        table.put("ToolTip.background", new ColorUIResource(p.dark ? new Color(0x3A3A3A) : new Color(0xFFFFFF)));
        table.put("ToolTip.foreground", text);
        table.put("ToolTip.border", BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(p.border), BorderFactory.createEmptyBorder(4, 8, 4, 8)));

        table.put("Button.background", surface);
        table.put("Button.foreground", text);
        table.put("Button.disabledText", new ColorUIResource(p.disabled));
        table.put("ToggleButton.background", surface);
        table.put("ToggleButton.foreground", text);

        for (String key : new String[] {"TextField", "FormattedTextField", "PasswordField", "TextArea", "TextPane", "EditorPane"}) {
            table.put(key + ".background", new ColorUIResource(p.input));
            table.put(key + ".foreground", text);
            table.put(key + ".caretForeground", text);
            table.put(key + ".selectionBackground", selection);
            table.put(key + ".selectionForeground", text);
            table.put(key + ".inactiveForeground", new ColorUIResource(p.faint));
            table.put(key + ".inactiveBackground", new ColorUIResource(p.raised));
            table.put(key + ".disabledBackground", new ColorUIResource(p.raised));
        }
        table.put("TextField.border", new FieldBorder());
        table.put("FormattedTextField.border", new FieldBorder());
        table.put("TextArea.border", empty);
        table.put("TextPane.border", empty);
        table.put("EditorPane.border", empty);
        table.put("TextField.margin", new InsetsUIResource(0, 0, 0, 0));

        table.put("CheckBox.background", window);
        table.put("CheckBox.foreground", text);
        table.put("CheckBox.icon", new CheckIcon(false));
        table.put("CheckBox.disabledText", new ColorUIResource(p.disabled));
        table.put("RadioButton.background", window);
        table.put("RadioButton.foreground", text);
        table.put("RadioButton.icon", new CheckIcon(true));
        table.put("RadioButton.disabledText", new ColorUIResource(p.disabled));
        // The icon draws its own focus ring; Metal's dotted rectangle around the text is not wanted.
        table.put("CheckBox.focus", new ColorUIResource(new Color(0, 0, 0, 0)));
        table.put("RadioButton.focus", new ColorUIResource(new Color(0, 0, 0, 0)));

        table.put("ComboBox.background", new ColorUIResource(p.input));
        table.put("ComboBox.foreground", text);
        table.put("ComboBox.selectionBackground", selection);
        table.put("ComboBox.selectionForeground", text);
        table.put("ComboBox.disabledBackground", new ColorUIResource(p.raised));
        table.put("ComboBox.disabledForeground", new ColorUIResource(p.disabled));
        table.put("ComboBox.border", new FieldBorder());

        table.put("List.background", surface);
        table.put("List.foreground", text);
        table.put("List.selectionBackground", selection);
        table.put("List.selectionForeground", text);
        table.put("List.focusCellHighlightBorder", BorderFactory.createEmptyBorder(1, 1, 1, 1));

        table.put("Table.background", surface);
        table.put("Table.foreground", text);
        table.put("Table.selectionBackground", new ColorUIResource(p.selection));
        table.put("Table.selectionForeground", text);
        table.put("Table.gridColor", new ColorUIResource(p.border));
        table.put("Table.focusCellHighlightBorder", BorderFactory.createEmptyBorder(1, 1, 1, 1));
        table.put("Table.scrollPaneBorder", empty);
        table.put("TableHeader.background", surface);
        table.put("TableHeader.foreground", new ColorUIResource(p.muted));
        table.put("TableHeader.cellBorder", BorderFactory.createEmptyBorder());

        table.put("PopupMenu.background", surface);
        table.put("PopupMenu.border", BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(p.border), BorderFactory.createEmptyBorder(4, 0, 4, 0)));
        for (String key : new String[] {"MenuItem", "CheckBoxMenuItem", "RadioButtonMenuItem", "Menu"}) {
            table.put(key + ".background", surface);
            table.put(key + ".foreground", text);
            table.put(key + ".selectionBackground", new ColorUIResource(p.hover));
            table.put(key + ".selectionForeground", text);
            table.put(key + ".disabledForeground", new ColorUIResource(p.disabled));
            table.put(key + ".acceleratorForeground", new ColorUIResource(p.faint));
            table.put(key + ".border", BorderFactory.createEmptyBorder(5, 10, 5, 14));
        }
        table.put("Separator.foreground", new ColorUIResource(p.border));
        table.put("Separator.background", surface);
        table.put("PopupMenuSeparator.foreground", new ColorUIResource(p.border));

        table.put("ProgressBar.background", new ColorUIResource(p.border));
        table.put("ProgressBar.foreground", new ColorUIResource(p.accent));
        table.put("ProgressBar.selectionBackground", text);
        table.put("ProgressBar.selectionForeground", surface);
        table.put("ProgressBar.border", empty);

        table.put("SplitPane.background", window);
        table.put("SplitPane.border", empty);
        table.put("SplitPaneDivider.border", empty);
        table.put("SplitPane.dividerSize", 8);

        table.put("ScrollBar.width", 12);
        table.put("ScrollBar.background", surface);
        table.put("ScrollBar.track", surface);
        table.put("ScrollBar.thumb", new ColorUIResource(p.dark ? new Color(0x6A6A6A) : new Color(0xB8B8B8)));

        table.put("FileChooser.listViewBackground", surface);
        table.put("Tree.background", surface);
        table.put("Tree.textBackground", surface);
        table.put("Tree.textForeground", text);
        table.put("Tree.selectionBackground", selection);
        table.put("Tree.selectionForeground", text);

        table.put("Focus.color", new ColorUIResource(p.focus));
        table.put("control", window);
        table.put("controlText", text);
        table.put("text", surface);
        table.put("textText", text);
        table.put("window", surface);
        table.put("windowText", text);
        table.put("info", surface);
        table.put("infoText", text);
    }

    /** Maps the few colours Metal still draws with to the palette, so no blue-grey leaks through. */
    private static final class PaletteMetalTheme extends DefaultMetalTheme {
        private final ColorUIResource primary1;
        private final ColorUIResource primary2;
        private final ColorUIResource primary3;
        private final ColorUIResource secondary1;
        private final ColorUIResource secondary2;
        private final ColorUIResource secondary3;
        private final ColorUIResource black;
        private final ColorUIResource white;
        private final FontUIResource font = new FontUIResource(Fonts.ui());
        private final FontUIResource small = new FontUIResource(Fonts.ui(11f));

        PaletteMetalTheme(Palette p) {
            primary1 = new ColorUIResource(p.accent);
            primary2 = new ColorUIResource(p.focus);
            primary3 = new ColorUIResource(p.selection);
            secondary1 = new ColorUIResource(p.inputBorder);
            secondary2 = new ColorUIResource(p.border);
            secondary3 = new ColorUIResource(p.window);
            black = new ColorUIResource(p.text);
            white = new ColorUIResource(p.surface);
        }

        @Override
        public String getName() {
            return "Stopař";
        }

        @Override
        protected ColorUIResource getPrimary1() {
            return primary1;
        }

        @Override
        protected ColorUIResource getPrimary2() {
            return primary2;
        }

        @Override
        protected ColorUIResource getPrimary3() {
            return primary3;
        }

        @Override
        protected ColorUIResource getSecondary1() {
            return secondary1;
        }

        @Override
        protected ColorUIResource getSecondary2() {
            return secondary2;
        }

        @Override
        protected ColorUIResource getSecondary3() {
            return secondary3;
        }

        @Override
        protected ColorUIResource getBlack() {
            return black;
        }

        @Override
        protected ColorUIResource getWhite() {
            return white;
        }

        @Override
        public FontUIResource getControlTextFont() {
            return font;
        }

        @Override
        public FontUIResource getSystemTextFont() {
            return font;
        }

        @Override
        public FontUIResource getUserTextFont() {
            return font;
        }

        @Override
        public FontUIResource getMenuTextFont() {
            return font;
        }

        @Override
        public FontUIResource getWindowTitleFont() {
            return new FontUIResource(font.deriveFont(Font.BOLD));
        }

        @Override
        public FontUIResource getSubTextFont() {
            return small;
        }
    }
}
