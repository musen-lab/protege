package org.protege.editor.owl.ui.declaration;

import org.junit.Test;

import javax.swing.*;
import java.awt.Component;
import java.awt.Container;

import static org.junit.Assert.*;

/** Exercises the actual destination prompt's buttons without opening a native window. */
public class DeclarationResolutionDialogs_TestCase {

    @Test
    public void shouldOfferSkipInsteadOfCancelAndRetainTheOKAction() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JOptionPane prompt = DeclarationResolutionDialogs.destinationPrompt(new JLabel("Destination"));
            assertArrayEquals(new Object[]{"OK", "Skip"}, prompt.getOptions());
            assertNull(findButton(prompt, "Cancel"));
            JButton skip = findButton(prompt, "Skip");
            JButton ok = findButton(prompt, "OK");
            assertNotNull(skip);
            assertNotNull(ok);
            skip.doClick();
            assertEquals("Skip", prompt.getValue());
            prompt.setValue(JOptionPane.UNINITIALIZED_VALUE);
            ok.doClick();
            assertEquals("OK", prompt.getValue());
        });
    }

    private static JButton findButton(Component component, String text) {
        if (component instanceof JButton && ((JButton) component).getText().equals(text)) {
            return (JButton) component;
        }
        if (component instanceof Container) {
            for (Component child : ((Container) component).getComponents()) {
                JButton found = findButton(child, text);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
