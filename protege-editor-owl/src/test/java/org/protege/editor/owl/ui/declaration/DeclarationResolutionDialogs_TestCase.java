package org.protege.editor.owl.ui.declaration;

import org.junit.Test;

import javax.swing.*;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Robot;
import java.awt.event.KeyEvent;
import java.awt.event.WindowEvent;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeFalse;

/** Exercises destination buttons, key bindings and native Escape-key behavior. */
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

    @Test
    public void shouldConsumeEscapeWithoutClosingThePromptOrDisablingItsButtons() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            JOptionPane prompt = DeclarationResolutionDialogs.destinationPrompt(new JLabel("Destination"));
            // Look-and-feel refreshes must not restore the option pane's default Escape-to-close binding.
            for (int pass = 0; pass < 2; pass++) {
                prompt.setValue(JOptionPane.UNINITIALIZED_VALUE);
                KeyStroke escape = KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0);
                Object binding = prompt.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(escape);
                Action action = prompt.getActionMap().get(binding);
                assertNotNull(action);
                assertTrue(SwingUtilities.notifyAction(action, escape,
                        new KeyEvent(prompt, KeyEvent.KEY_PRESSED, 0, 0, KeyEvent.VK_ESCAPE, KeyEvent.CHAR_UNDEFINED),
                        prompt, 0));
                assertEquals(JOptionPane.UNINITIALIZED_VALUE, prompt.getValue());
                findButton(prompt, "Skip").doClick();
                assertEquals("Skip", prompt.getValue());
                prompt.setValue(JOptionPane.UNINITIALIZED_VALUE);
                findButton(prompt, "OK").doClick();
                assertEquals("OK", prompt.getValue());
                prompt.updateUI();
            }
        });
    }

    @Test(timeout = 10000)
    public void shouldKeepTheNativeDestinationDialogOpenOnEscapeButAllowWindowClose() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        AtomicReference<JOptionPane> prompt = new AtomicReference<>();
        AtomicReference<JDialog> dialog = new AtomicReference<>();
        Robot robot = new Robot();
        robot.setAutoDelay(50);
        try {
            SwingUtilities.invokeAndWait(() -> {
                prompt.set(DeclarationResolutionDialogs.destinationPrompt(new JLabel("Destination")));
                dialog.set(prompt.get().createDialog(null, "Choose destination test"));
                dialog.get().setModal(false);
                dialog.get().setLocationRelativeTo(null);
                dialog.get().setVisible(true);
                dialog.get().toFront();
                findButton(prompt.get(), "OK").requestFocusInWindow();
            });
            AtomicBoolean focused = new AtomicBoolean();
            for (int attempt = 0; attempt < 40; attempt++) {
                robot.waitForIdle();
                SwingUtilities.invokeAndWait(() -> focused.set(dialog.get().isFocused()));
                if (focused.get()) {
                    break;
                }
                robot.delay(50);
            }
            assertTrue("The destination dialog must receive the native key event", focused.get());
            robot.keyPress(KeyEvent.VK_ESCAPE);
            robot.keyRelease(KeyEvent.VK_ESCAPE);
            robot.waitForIdle();
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(dialog.get().isShowing());
                assertEquals(JOptionPane.UNINITIALIZED_VALUE, prompt.get().getValue());
                dialog.get().dispatchEvent(new WindowEvent(dialog.get(), WindowEvent.WINDOW_CLOSING));
                assertFalse(dialog.get().isShowing());
            });
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                if (dialog.get() != null) {
                    dialog.get().dispose();
                }
            });
        }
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
