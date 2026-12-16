package org.protege.ai.kit.ui.preferences;

import org.eclipse.core.runtime.IConfigurationElement;
import org.eclipse.core.runtime.IContributor;
import org.eclipse.core.runtime.IExtension;
import org.junit.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.FrameworkUtil;
import org.osgi.framework.ServiceReference;
import org.osgi.service.packageadmin.PackageAdmin;
import org.protege.ai.core.AgentToolRegistry;
import org.protege.editor.core.plugin.PluginUtilities;
import org.protege.editor.core.ui.preferences.PreferencesPanel;
import org.protege.editor.core.ui.preferences.PreferencesPanelPluginJPFImpl;
import org.w3c.dom.Element;

import javax.swing.*;
import javax.xml.parsers.DocumentBuilderFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class AgentToolsPreferencesRegistrationTest {
    @Test public void descriptorInstantiatesAndInitializesThroughNativePreferencesPluginLifecycle() throws Exception {
        var configs = new ArrayList<IConfigurationElement>();
        int count = 0;
        try (var input = getClass().getResourceAsStream("/plugin.xml")) {
            assertNotNull(input);
            var extensions = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(input).getElementsByTagName("extension");
            for (int i = 0; i < extensions.getLength(); i++) {
                var extension = (Element) extensions.item(i);
                if (!extension.getAttribute("id").equals("AgentToolsPreferences")) continue;
                count++;
                assertEquals("org.protege.editor.core.application.preferencespanel", extension.getAttribute("point"));
                for (var child = extension.getFirstChild(); child != null; child = child.getNextSibling()) {
                    if (!(child instanceof Element element)) continue;
                    var config = mock(IConfigurationElement.class);
                    when(config.getName()).thenReturn(element.getTagName());
                    when(config.getAttribute("value")).thenReturn(element.getAttribute("value"));
                    configs.add(config);
                }
            }
        }
        assertEquals("Exactly one native registration", 1, count);
        var extension = mock(IExtension.class);
        when(extension.getConfigurationElements()).thenReturn(configs.toArray(IConfigurationElement[]::new));
        var contributor = mock(IContributor.class);
        when(contributor.getName()).thenReturn("org.protege.ai.kit");
        when(extension.getContributor()).thenReturn(contributor);

        // Exercise the host's real extension instantiator, using an in-memory bundle class loader.
        var context = mock(BundleContext.class);
        when(context.createFilter(anyString())).thenAnswer(call -> FrameworkUtil.createFilter(call.getArgument(0)));
        var packages = mock(PackageAdmin.class);
        var bundle = mock(Bundle.class);
        when(packages.getBundles(eq("org.protege.ai.kit"), isNull())).thenReturn(new Bundle[]{bundle});
        when(bundle.loadClass(anyString())).thenAnswer(call -> Class.forName(call.getArgument(0)));
        @SuppressWarnings("unchecked") var reference = (ServiceReference<PackageAdmin>) mock(ServiceReference.class);
        when(context.getServiceReferences(eq(PackageAdmin.class.getName()), isNull()))
                .thenReturn(new ServiceReference<?>[]{reference});
        when(context.getService(reference)).thenReturn(packages);
        PluginUtilities.getInstance().initialise(context);
        var registry = new AgentToolRegistry(List.of());
        var editor = AgentToolsPreferencesPanelTest.editor(registry);
        var panel = new AtomicReference<PreferencesPanel>();
        try {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    var plugin = new PreferencesPanelPluginJPFImpl(extension, editor);
                    assertEquals(AgentToolsPreferencesPanel.LABEL, plugin.getLabel());
                    panel.set(plugin.newInstance());
                    assertTrue(panel.get() instanceof AgentToolsPreferencesPanel);
                    assertSame(editor, panel.get().getEditorKit());
                    assertEquals("Agent tools", panel.get().getLabel());
                    panel.get().initialise();
                    assertTrue(AgentToolsPreferencesPanelTest.components(panel.get(), JLabel.class).stream()
                            .anyMatch(label -> label.getText().equals("No tools are registered for this window.")));
                    assertEquals(0, AgentToolsPreferencesPanelTest.components(panel.get(), JTable.class).getFirst().getRowCount());
                    panel.get().applyChanges();
                    panel.get().dispose();
                    assertSame(registry, editor.get(AgentToolRegistry.ID));
                } catch (Exception e) { throw new AssertionError(e); }
            });
            verify(bundle).loadClass("org.protege.ai.kit.ui.preferences.AgentToolsPreferencesPanel");
        } finally {
            registry.dispose();
            PluginUtilities.getInstance().dispose();
        }
    }
}
