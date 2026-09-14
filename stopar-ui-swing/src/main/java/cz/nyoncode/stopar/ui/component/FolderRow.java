package cz.nyoncode.stopar.ui.component;

import cz.nyoncode.stopar.core.util.Texts;
import cz.nyoncode.stopar.ui.theme.FlatButtonUI;
import cz.nyoncode.stopar.ui.theme.Icons;
import cz.nyoncode.stopar.ui.util.Ui;

import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JPanel;
import javax.swing.JTextField;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.io.File;
import java.util.List;

/**
 * One folder to search: a box to type or pick from history, "Procházet", and a ✕ to take the row off
 * the list. The ✕ is hidden rather than removed on the last row, so rows keep their alignment.
 */
public final class FolderRow extends JPanel {

    private static final long serialVersionUID = 1L;

    private final JComboBox<String> box = new JComboBox<>();
    private final JButton remove;
    private final JButton browse;
    private boolean removable = true;
    private transient Runnable onRemove = () -> {
    };
    private transient Runnable onPicked = () -> {
    };
    private transient Runnable onEnter = () -> {
    };

    public FolderRow(String path, List<String> history) {
        super(new BorderLayout(8, 0));
        setOpaque(false);
        box.setEditable(true);
        box.setPreferredSize(new Dimension(200, 34));
        showHistory(history);
        setPath(path);
        editor().putClientProperty("stopar.placeholder", "cesta ke složce, například S:\\Dokumenty");
        editor().addActionListener(e -> onEnter.run());

        browse = Ui.button("Procházet", null, e -> browse());
        remove = Ui.iconButton(Icons.Glyph.REMOVE, "Odebrat složku", FlatButtonUI.SUBTLE, e -> onRemove.run());
        remove.setPreferredSize(new Dimension(34, 32));

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        buttons.setOpaque(false);
        buttons.add(browse);
        buttons.add(remove);

        add(box, BorderLayout.CENTER);
        add(buttons, BorderLayout.EAST);
        setBorder(BorderFactory.createEmptyBorder(2, 0, 2, 0));
    }

    private JTextField editor() {
        Component component = box.getEditor().getEditorComponent();
        return component instanceof JTextField ? (JTextField) component : new JTextField();
    }

    public String path() {
        Object item = box.getEditor().getItem();
        return Texts.trim(item == null ? "" : item.toString());
    }

    public void setPath(String path) {
        box.getEditor().setItem(path);
        box.setSelectedItem(path);
    }

    /** Fills the drop-down with the folder history while keeping what is typed. */
    public void showHistory(List<String> history) {
        String typed = path();
        DefaultComboBoxModel<String> model = new DefaultComboBoxModel<>();
        for (String folder : history) {
            model.addElement(folder);
        }
        box.setModel(model);
        box.getEditor().setItem(typed);
        box.setSelectedItem(typed.isEmpty() ? null : typed);
    }

    /** The ✕ goes blank rather than away on the last row, so the rows keep their alignment. */
    public void setRemovable(boolean value) {
        removable = value;
        remove.setEnabled(value && isEnabled());
        remove.setIcon(value ? Icons.glyph(Icons.Glyph.REMOVE, 16) : null);
    }

    public void onRemove(Runnable action) {
        this.onRemove = action;
    }

    public void onPicked(Runnable action) {
        this.onPicked = action;
    }

    public void onEnter(Runnable action) {
        this.onEnter = action;
    }

    public void focusField() {
        editor().requestFocusInWindow();
    }

    private void browse() {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setDialogTitle("Vyberte složku");
        chooser.setApproveButtonText("Vybrat");
        File current = new File(path());
        if (!path().isEmpty() && current.isDirectory()) {
            chooser.setCurrentDirectory(current);
        }
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION && chooser.getSelectedFile() != null) {
            setPath(chooser.getSelectedFile().getAbsolutePath());
            onPicked.run();
        }
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        box.setEnabled(enabled);
        browse.setEnabled(enabled);
        remove.setEnabled(enabled && removable);
    }
}
