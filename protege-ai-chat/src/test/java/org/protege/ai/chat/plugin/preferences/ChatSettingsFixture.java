package org.protege.ai.chat.plugin.preferences;

import org.protege.editor.core.prefs.Preferences;
import java.util.HashMap;
import static org.mockito.Mockito.mock;

/** In-memory preferences boundary; never writes the developer's Java preferences. */
public final class ChatSettingsFixture {
    private ChatSettingsFixture() {}
    public static ChatSettings empty() {
        var values = new HashMap<String, Object>();
        Preferences preferences = mock(Preferences.class, call -> {
            String name = call.getMethod().getName();
            if (name.startsWith("put")) { values.put(call.getArgument(0), call.getArgument(1)); return null; }
            if (name.startsWith("get")) return values.getOrDefault(call.getArgument(0), call.getArgument(1));
            return null;
        });
        return new ChatSettings(preferences);
    }
}
