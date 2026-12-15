package org.protege.ai.kit.ui.preferences;

import org.junit.Test;
import org.protege.ai.kit.chat.LocalModelServer;
import org.protege.ai.kit.model.ModelConnection;
import org.protege.ai.kit.settings.ModelConnectionOptions;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.Consumer;

import static org.junit.Assert.*;

public class ConnectionTestPanelTest {
    private static final String SUCCESS = "Connected.";
    private static final String FAILURE = "Failed.";
    private static final String TIMEOUT = "Timed out.";
    private static final String INVALID = "Invalid input.";
    private static void edt(Runnable action) throws Exception { SwingUtilities.invokeAndWait(action); }
    private static void await(CountDownLatch latch) throws Exception { assertTrue(latch.await(6, TimeUnit.SECONDS)); }
    private static <T extends Component> List<T> find(Container root, Class<T> type) {
        var found = new ArrayList<T>();
        for (Component child : root.getComponents()) {
            if (type.isInstance(child)) found.add(type.cast(child));
            if (child instanceof Container container) found.addAll(find(container, type));
        }
        return found;
    }
    private static JButton button(ModelConnectionPreferencesPanel panel, String text) {
        return find(panel, JButton.class).stream().filter(b -> text.equals(b.getText())).findFirst().orElseThrow();
    }
    private static JTextField field(ModelConnectionPreferencesPanel panel, String text) {
        return find(panel, JLabel.class).stream().filter(l -> text.equals(l.getText())).map(l -> (JTextField) l.getLabelFor()).findFirst().orElseThrow();
    }
    private static JLabel status(ModelConnectionPreferencesPanel panel) {
        return find(panel, JLabel.class).stream().filter(l -> "Connection test result".equals(l.getAccessibleContext().getAccessibleName())).findFirst().orElseThrow();
    }
    private static CountDownLatch onText(JLabel label, java.util.function.Predicate<String> predicate) {
        var latch = new CountDownLatch(1);
        label.addPropertyChangeListener("text", event -> {
            assertTrue(SwingUtilities.isEventDispatchThread());
            if (predicate.test(String.valueOf(event.getNewValue()))) latch.countDown();
        });
        return latch;
    }
    private static void draft(ModelConnectionPreferencesPanel panel, String endpoint) {
        field(panel, "Model API endpoint").setText(endpoint);
        field(panel, "Model").setText("draft-model");
    }

    private static void layoutTree(Container container) {
        container.doLayout();
        for (Component child : container.getComponents()) if (child instanceof Container nested) layoutTree(nested);
    }
    private static double luminance(Color color) {
        double result = 0; double[] weights = {0.2126, 0.7152, 0.0722};
        int[] channels = {color.getRed(), color.getGreen(), color.getBlue()};
        for (int i = 0; i < channels.length; i++) {
            double value = channels[i] / 255.0;
            result += weights[i] * (value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4));
        }
        return result;
    }
    private static void assertResultColor(JLabel result, boolean succeeded) {
        assertTrue(result.isVisible()); assertFalse(result.getText().isBlank());
        assertEquals(result.getText(), result.getAccessibleContext().getAccessibleDescription());
        Color color = result.getForeground();
        if (succeeded) { assertEquals(SUCCESS, result.getText()); assertTrue(color.getGreen() > color.getRed()); }
        else { assertTrue(List.of(FAILURE, TIMEOUT, INVALID).contains(result.getText())); assertTrue(color.getRed() > color.getGreen()); }
        double foreground = luminance(color), background = luminance(result.getParent().getBackground());
        assertTrue("Result must remain readable on the native background", (Math.max(foreground, background) + 0.05) / (Math.min(foreground, background) + 0.05) >= 4.5);
    }
    private static void assertInlineResult(ModelConnectionPreferencesPanel panel, JLabel result) {
        for (int width : List.of(550, 850)) {
            panel.setSize(width, 800); layoutTree(panel);
            JButton action = button(panel, "Test connection");
            Rectangle buttonBounds = SwingUtilities.convertRectangle(action.getParent(), action.getBounds(), panel);
            Rectangle resultBounds = SwingUtilities.convertRectangle(result.getParent(), result.getBounds(), panel);
            assertTrue("Result sits beside the button", resultBounds.x >= buttonBounds.x + buttonBounds.width);
            assertEquals("Button and result share a baseline", buttonBounds.y + action.getBaseline(action.getWidth(), action.getHeight()),
                    resultBounds.y + result.getBaseline(result.getWidth(), result.getHeight()));
            var caption = find(panel, JLabel.class).stream().filter(l -> "Check API connection:".equals(l.getText())).findFirst().orElseThrow();
            assertSame(caption.getParent(), action.getParent()); assertSame(action.getParent(), result.getParent());
            Rectangle captionBounds = SwingUtilities.convertRectangle(caption.getParent(), caption.getBounds(), panel);
            Rectangle inputBounds = SwingUtilities.convertRectangle(field(panel, "Model API endpoint").getParent(), field(panel, "Model API endpoint").getBounds(), panel);
            assertEquals("Entire check unit starts in the input column", inputBounds.x, captionBounds.x);
            assertTrue(captionBounds.x + captionBounds.width < buttonBounds.x);
            assertTrue("Inline result fits a narrow form", resultBounds.x + resultBounds.width <= width);
        }
    }

    @Test public void singleLabeledButtonHasNoInitialOrBusyResultAndShowsInlineOutcomeOnlyAfterCompletion() throws Exception {
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
        var panel = new AtomicReference<ModelConnectionPreferencesPanel>(); var feedback = new AtomicReference<JLabel>();
        var finished = new AtomicReference<CountDownLatch>();
        edt(() -> {
            panel.set(new ModelConnectionPreferencesPanel(ModelConnectionSettingsFixture.empty(), message -> fail(message), connection -> {
                entered.countDown(); try { release.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            })); panel.get().initialise(); feedback.set(status(panel.get()));
            finished.set(onText(feedback.get(), SUCCESS::equals));
            JButton action = button(panel.get(), "Test connection");
            var label = find(panel.get(), JLabel.class).stream().filter(l -> "Check API connection:".equals(l.getText())).findFirst().orElseThrow();
            assertSame(action, label.getLabelFor()); assertEquals(new JLabel().getFont(), label.getFont());
            assertSame("Caption/button/result form one unit", action.getParent(), label.getParent());
            assertSame(action.getParent(), feedback.get().getParent());
            var row = action.getParent();
            var grid = (GridBagLayout) row.getParent().getLayout();
            var placement = grid.getConstraints(row);
            assertEquals("Whole unit is in the right column", 1, placement.gridx);
            for (Component component : row.getParent().getComponents()) {
                var constraints = grid.getConstraints(component);
                assertFalse("Left parameter slot must be empty", constraints.gridy == placement.gridy && constraints.gridx == 0);
            }
            assertEquals(SwingConstants.TRAILING, label.getHorizontalAlignment());
            assertEquals(1, find(panel.get(), JButton.class).stream().filter(b -> b.getText() != null && !b.getText().isBlank()).count());
            assertNull(action.getToolTipText()); assertNull(action.getAccessibleContext().getAccessibleDescription());
            assertFalse(feedback.get().isVisible()); assertEquals("", feedback.get().getText());
            assertFalse(find(panel.get(), JLabel.class).stream().anyMatch(l -> l.getText().contains("provider charges") || l.getText().equals("Not tested.")));
            for (int width : List.of(550, 850)) {
                panel.get().setSize(width, 800); layoutTree(panel.get());
                Rectangle left = SwingUtilities.convertRectangle(label.getParent(), label.getBounds(), panel.get());
                Rectangle right = SwingUtilities.convertRectangle(action.getParent(), action.getBounds(), panel.get());
                Rectangle input = SwingUtilities.convertRectangle(field(panel.get(), "Model API endpoint").getParent(), field(panel.get(), "Model API endpoint").getBounds(), panel.get());
                assertTrue(left.x + left.width < right.x); assertEquals(input.x, left.x);
                assertEquals(left.y + label.getBaseline(label.getWidth(), label.getHeight()), right.y + action.getBaseline(action.getWidth(), action.getHeight()));
            }
            draft(panel.get(), "http://localhost/v1"); action.doClick();
        });
        try {
            await(entered);
            edt(() -> { assertFalse(button(panel.get(), "Test connection").isEnabled()); assertFalse(feedback.get().isVisible()); assertEquals("", feedback.get().getText()); });
            release.countDown(); await(finished.get());
            edt(() -> { assertResultColor(feedback.get(), true); assertInlineResult(panel.get(), feedback.get()); });
        } finally { release.countDown(); edt(() -> panel.get().dispose()); }
    }

    @Test public void explicitClickUsesUnsavedParametersAndRealSdkWithoutSavingOrConversationData() throws Exception {
        try (var server = new LocalModelServer()) {
            var settings = ModelConnectionSettingsFixture.empty();
            settings.apply(new ModelConnectionOptions(server.origin() + "/stored/v1", "stored-model", 30, null), "synthetic-stored-key".toCharArray());
            var before = settings.values(); long revision = settings.revision();
            var panel = new AtomicReference<ModelConnectionPreferencesPanel>();
            var succeeded = new AtomicReference<CountDownLatch>();
            var feedback = new AtomicReference<JLabel>();
            edt(() -> {
                panel.set(new ModelConnectionPreferencesPanel(settings, message -> fail(message)));
                panel.get().initialise(); feedback.set(status(panel.get()));
                succeeded.set(onText(feedback.get(), SUCCESS::equals));
                assertTrue(server.requests.isEmpty());
                draft(panel.get(), server.origin() + "/draft/v1/chat/completions/");
                find(panel.get(), JPasswordField.class).getFirst().setText(LocalModelServer.SYNTHETIC_KEY);
                find(panel.get(), JSpinner.class).getFirst().setValue(5);
                find(panel.get(), JCheckBox.class).getFirst().doClick();
                find(panel.get(), JSpinner.class).get(1).setValue(0.7);
                assertTrue(server.requests.isEmpty());
                button(panel.get(), "Test connection").doClick();
                assertFalse(button(panel.get(), "Test connection").isEnabled());
                assertFalse(feedback.get().isVisible());
            });
            try {
                await(succeeded.get());
                assertEquals(1, server.requests.size());
                var request = server.requests.getFirst();
                assertEquals("/draft/v1/chat/completions", request.path());
                assertTrue(request.draftKeyMatches());
                assertEquals("draft-model", request.json().path("model").asText());
                assertEquals(0.7, request.json().path("temperature").asDouble(), 0.0);
                assertEquals(1, request.json().path("messages").size());
                assertEquals("user", request.json().at("/messages/0/role").asText());
                assertEquals("Reply only OK.", request.json().at("/messages/0/content").asText());
                assertFalse(request.json().has("tools")); assertFalse(request.json().has("functions"));
                assertEquals(before, settings.values()); assertEquals(revision, settings.revision());
                assertArrayEquals("synthetic-stored-key".toCharArray(), settings.sessionKeyCopy());
                edt(() -> {
                    succeeded.set(onText(feedback.get(), SUCCESS::equals));
                    button(panel.get(), "Test connection").doClick();
                });
                await(succeeded.get());
                assertEquals(2, server.requests.size());
                assertEquals("Repeated probes must not acquire conversation memory", 1, server.requests.getLast().json().path("messages").size());
                assertEquals(before, settings.values()); assertEquals(revision, settings.revision());
                edt(() -> {
                    assertTrue(button(panel.get(), "Test connection").isEnabled());
                    assertResultColor(feedback.get(), true); assertInlineResult(panel.get(), feedback.get());
                    assertFalse(feedback.get().getText().contains(server.text));
                    field(panel.get(), "Model").setText("edited-after-test");
                    assertFalse(feedback.get().isVisible()); assertEquals("", feedback.get().getText());
                    panel.get().dispose(); // Cancel/close must not save the tested draft or send another request.
                });
                assertEquals(2, server.requests.size()); assertEquals(before, settings.values());
            } finally { edt(() -> panel.get().dispose()); }

            edt(() -> {
                var apply = new ModelConnectionPreferencesPanel(settings, message -> fail(message));
                apply.initialise(); draft(apply, server.origin() + "/applied/v1"); apply.applyChanges(); apply.dispose();
                var cancelled = new ModelConnectionPreferencesPanel(settings, message -> fail(message));
                cancelled.initialise(); draft(cancelled, server.origin() + "/cancelled/v1"); cancelled.dispose();
            });
            assertEquals(2, server.requests.size()); // Open, Apply, Cancel and close never run a preflight.
        }
    }

    @Test public void changingFieldsCancelsStaleCallbacksAndSerializesTestsOffEdt() throws Exception {
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1); var second = new CountDownLatch(1);
        var finishSecond = new CountDownLatch(1); var feedback = new AtomicReference<JLabel>();
        var active = new AtomicInteger(); var maximum = new AtomicInteger(); var calls = new AtomicInteger();
        var panel = new AtomicReference<ModelConnectionPreferencesPanel>(); var done = new AtomicReference<CountDownLatch>();
        Consumer<ModelConnection> check = connection -> {
            assertFalse(SwingUtilities.isEventDispatchThread());
            maximum.accumulateAndGet(active.incrementAndGet(), Math::max);
            try {
                int call = calls.incrementAndGet();
                if (call == 1) {
                    entered.countDown();
                    boolean finished = false;
                    while (!finished) { try { release.await(); finished = true; } catch (InterruptedException ignored) { } }
                } else {
                    assertEquals("changed-model", connection.model()); assertEquals(7, connection.timeout().toSeconds()); second.countDown();
                    try { finishSecond.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                }
            } finally { active.decrementAndGet(); }
        };
        edt(() -> {
            panel.set(new ModelConnectionPreferencesPanel(ModelConnectionSettingsFixture.empty(), message -> fail(message), check)); panel.get().initialise();
            feedback.set(status(panel.get()));
            done.set(onText(feedback.get(), SUCCESS::equals));
            draft(panel.get(), "http://localhost/v1"); button(panel.get(), "Test connection").doClick();
        });
        try {
            await(entered);
            edt(() -> {
                assertFalse(button(panel.get(), "Test connection").isEnabled());
                button(panel.get(), "Test connection").doClick(); assertEquals(1, calls.get());
                ((JSpinner.DefaultEditor) find(panel.get(), JSpinner.class).getFirst().getEditor()).getTextField().setText("7");
                assertTrue("Uncommitted numeric edits invalidate old results", button(panel.get(), "Test connection").isEnabled());
                field(panel.get(), "Model").setText("changed-model");
                assertTrue(button(panel.get(), "Test connection").isEnabled());
                button(panel.get(), "Test connection").doClick();
            });
            assertEquals(1, second.getCount()); release.countDown(); await(second);
            edt(() -> {
                assertFalse("Old results cannot complete the new test", feedback.get().isVisible());
                assertEquals("", feedback.get().getText());
                assertFalse(button(panel.get(), "Test connection").isEnabled());
            });
            finishSecond.countDown(); await(done.get());
            assertEquals(2, calls.get()); assertEquals(1, maximum.get());
        } finally { release.countDown(); finishSecond.countDown(); edt(() -> panel.get().dispose()); }
    }

    @Test public void failureIsSafeAndDoesNotPreventApplyAndInvalidDraftDoesNotRunProbe() throws Exception {
        var settings = ModelConnectionSettingsFixture.empty(); var calls = new AtomicInteger();
        var panel = new AtomicReference<ModelConnectionPreferencesPanel>(); var failed = new AtomicReference<CountDownLatch>(); var feedback = new AtomicReference<JLabel>();
        edt(() -> {
            panel.set(new ModelConnectionPreferencesPanel(settings, message -> fail(message), connection -> {
                calls.incrementAndGet(); throw new IllegalArgumentException("REMOTE synthetic-key-or-error-body");
            })); panel.get().initialise(); feedback.set(status(panel.get()));
            failed.set(onText(feedback.get(), FAILURE::equals));
            button(panel.get(), "Test connection").doClick(); assertEquals(0, calls.get());
            assertEquals(INVALID, feedback.get().getText());
            draft(panel.get(), "http://localhost/v1"); button(panel.get(), "Test connection").doClick();
        });
        try {
            await(failed.get());
            edt(() -> {
                assertFalse(feedback.get().getText().contains("REMOTE")); assertTrue(button(panel.get(), "Test connection").isEnabled());
                assertResultColor(feedback.get(), false); assertInlineResult(panel.get(), feedback.get());
                panel.get().applyChanges(); assertEquals("draft-model", settings.values().model());
            });
            assertEquals(1, calls.get());
        } finally { edt(() -> panel.get().dispose()); }
    }

    @Test public void internalCancellationAndDisposalSuppressLateResultsWithoutSaving() throws Exception {
        for (boolean dispose : List.of(false, true)) {
            var entered = new CountDownLatch(1); var release = new CountDownLatch(1); var exited = new CountDownLatch(1);
            var settings = ModelConnectionSettingsFixture.empty(); var before = settings.values();
            var worker = new AtomicReference<Thread>();
            var panel = new AtomicReference<ModelConnectionPreferencesPanel>(); var feedback = new AtomicReference<JLabel>(); var stopped = new AtomicReference<String>();
            edt(() -> {
                panel.set(new ModelConnectionPreferencesPanel(settings, message -> fail(message), connection -> {
                    worker.set(Thread.currentThread()); entered.countDown();
                    boolean released = false;
                    try { while (!released) { try { release.await(); released = true; } catch (InterruptedException ignored) { } } }
                    finally { exited.countDown(); }
                })); panel.get().initialise(); feedback.set(status(panel.get()));
                draft(panel.get(), "http://localhost/v1"); button(panel.get(), "Test connection").doClick();
            });
            try {
                await(entered);
                edt(() -> {
                    if (dispose) panel.get().dispose(); else field(panel.get(), "Model").setText("edited-draft");
                    assertFalse(feedback.get().isVisible());
                    stopped.set(feedback.get().getText()); assertEquals(!dispose, button(panel.get(), "Test connection").isEnabled());
                });
                release.countDown(); await(exited);
                if (dispose) { worker.get().join(3000); assertFalse("Owned worker stops after disposal", worker.get().isAlive()); }
                edt(() -> {});
                edt(() -> assertEquals(stopped.get(), feedback.get().getText()));
                assertEquals(before, settings.values()); assertEquals(0, settings.revision());
            } finally { release.countDown(); edt(() -> panel.get().dispose()); }
        }
    }

    @Test public void actualProviderFailureAndChosenTimeoutProduceSafeBoundedFeedback() throws Exception {
        for (String mode : List.of("authorization", "empty", "timeout")) {
            try (var server = new LocalModelServer()) {
                if (mode.equals("timeout")) server.gate = new CountDownLatch(1);
                else if (mode.equals("empty")) server.text = "";
                else server.status = 401;
                var settings = ModelConnectionSettingsFixture.empty(); var panel = new AtomicReference<ModelConnectionPreferencesPanel>();
                var finished = new AtomicReference<CountDownLatch>(); var feedback = new AtomicReference<JLabel>();
                edt(() -> {
                    panel.set(new ModelConnectionPreferencesPanel(settings, message -> fail(message))); panel.get().initialise();
                    feedback.set(status(panel.get())); finished.set(onText(feedback.get(), s -> FAILURE.equals(s) || TIMEOUT.equals(s)));
                    draft(panel.get(), server.origin() + "/v1"); find(panel.get(), JSpinner.class).getFirst().setValue(1);
                    button(panel.get(), "Test connection").doClick();
                });
                try {
                    await(finished.get()); assertEquals(1, server.requests.size());
                    edt(() -> {
                        assertTrue(button(panel.get(), "Test connection").isEnabled());
                        assertResultColor(feedback.get(), false); assertInlineResult(panel.get(), feedback.get());
                        if (!server.text.isEmpty()) assertFalse(feedback.get().getText().contains(server.text));
                    });
                    assertEquals(0, settings.revision());
                } finally { edt(() -> panel.get().dispose()); }
            }
        }
    }
}
