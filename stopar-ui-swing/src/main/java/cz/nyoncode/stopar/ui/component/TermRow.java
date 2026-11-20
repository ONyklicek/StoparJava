package cz.nyoncode.stopar.ui.component;

import cz.nyoncode.stopar.ui.theme.FlatButtonUI;
import cz.nyoncode.stopar.ui.theme.Icons;
import cz.nyoncode.stopar.ui.util.Ui;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JTextField;
import java.awt.BorderLayout;
import java.awt.Dimension;

/** A further term to look for, under the main query box, with a ✕ to take it back off. */
public final class TermRow extends JPanel {

    private static final long serialVersionUID = 1L;

    private final JTextField field = Ui.field(20, "další hledaný výraz", true);
    private final JButton remove;

    public TermRow(Runnable onRemove, Runnable onChange, Runnable onEnter) {
        super(new BorderLayout(8, 0));
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(3, 0, 3, 0));
        field.setPreferredSize(new Dimension(200, 34));
        Ui.onChange(field, onChange);
        field.addActionListener(e -> onEnter.run());
        remove = Ui.iconButton(Icons.Glyph.REMOVE, "Odebrat výraz", FlatButtonUI.SUBTLE, e -> onRemove.run());
        add(field, BorderLayout.CENTER);
        add(remove, BorderLayout.EAST);
    }

    public String term() {
        return field.getText();
    }

    public void setTerm(String term) {
        field.setText(term);
    }

    public void focusField() {
        field.requestFocusInWindow();
    }

    /** Lines the field up with the query box above, whose right side holds the Hledat button. */
    public void setTrailingSpace(int width) {
        remove.setPreferredSize(new Dimension(width, 32));
    }
}
