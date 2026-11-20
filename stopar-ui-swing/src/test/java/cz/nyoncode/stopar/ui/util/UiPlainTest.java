package cz.nyoncode.stopar.ui.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.swing.JLabel;
import javax.swing.plaf.basic.BasicHTML;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Text from a file never turns into HTML in a Swing component. */
class UiPlainTest {

    @Test
    @DisplayName("A sheet or file name that starts with <html> stays plain text")
    void htmlIsNeutralised() {
        String hostile = "<html><img src=\"file://server/share/x.png\">!A1";
        assertTrue(BasicHTML.isHTMLString(hostile));
        assertFalse(BasicHTML.isHTMLString(Ui.plain(hostile)));
        assertFalse(BasicHTML.isHTMLString(Ui.plain("  <HTML>x")));
        JLabel label = new JLabel(Ui.plain(hostile));
        assertEquals(null, label.getClientProperty(BasicHTML.propertyKey), "no HTML view was made");
        assertEquals("List1!A1", Ui.plain("List1!A1"));
        assertEquals("", Ui.plain(null));
    }
}
