package cz.nyoncode.stopar.ui.component;

import cz.nyoncode.stopar.core.model.SearchMode;
import cz.nyoncode.stopar.ui.theme.FlatButtonUI;
import cz.nyoncode.stopar.ui.theme.Palette;
import cz.nyoncode.stopar.ui.theme.Theme;

import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JPanel;
import javax.swing.JToggleButton;
import java.awt.GridLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Soubory / Obsah / Obojí as one control: three segments on a raised strip, the chosen one filled. */
public final class SegmentedSwitch extends JPanel {

    private static final long serialVersionUID = 1L;

    private final Map<SearchMode, JToggleButton> buttons = new EnumMap<>(SearchMode.class);
    private final List<Consumer<SearchMode>> listeners = new ArrayList<>();
    private SearchMode mode;

    public SegmentedSwitch(SearchMode initial) {
        super(new GridLayout(1, 3, 2, 0));
        this.mode = initial;
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(3, 3, 3, 3));
        ButtonGroup group = new ButtonGroup();
        add(group, SearchMode.FILE_NAMES, "Soubory", "Jen v názvech souborů – nejrychlejší, dovnitř se nedívá");
        add(group, SearchMode.CONTENT, "Obsah", "Jen uvnitř souborů");
        add(group, SearchMode.BOTH, "Obojí", "V názvech i uvnitř souborů");
        buttons.get(initial).setSelected(true);
    }

    private void add(ButtonGroup group, SearchMode value, String text, String tooltip) {
        JToggleButton button = new JToggleButton(text);
        button.putClientProperty(FlatButtonUI.VARIANT, FlatButtonUI.SEGMENT);
        button.updateUI();
        button.setToolTipText(tooltip);
        button.setBorder(BorderFactory.createEmptyBorder(5, 16, 5, 16));
        button.addActionListener(e -> select(value, true));
        group.add(button);
        buttons.put(value, button);
        add(button);
    }

    public SearchMode mode() {
        return mode;
    }

    public void setMode(SearchMode value) {
        select(value, false);
    }

    private void select(SearchMode value, boolean notify) {
        buttons.get(value).setSelected(true);
        if (value == mode) {
            return;
        }
        mode = value;
        if (notify) {
            for (Consumer<SearchMode> listener : listeners) {
                listener.accept(value);
            }
        }
    }

    public void onChange(Consumer<SearchMode> listener) {
        listeners.add(listener);
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        for (JToggleButton button : buttons.values()) {
            button.setEnabled(enabled);
        }
    }

    @Override
    protected void paintComponent(Graphics g) {
        Palette p = Theme.palette();
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            RoundRectangle2D.Float shape = new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1f, getHeight() - 1f, 9, 9);
            g2.setColor(p.dark ? p.raised : p.window);
            g2.fill(shape);
            g2.setColor(p.border);
            g2.draw(shape);
        } finally {
            g2.dispose();
        }
    }
}
