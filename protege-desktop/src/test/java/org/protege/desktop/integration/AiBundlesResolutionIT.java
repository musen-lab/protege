package org.protege.desktop.integration;

import org.apache.felix.framework.FrameworkFactory;
import org.junit.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.Constants;
import org.osgi.framework.FrameworkEvent;
import org.osgi.framework.FrameworkUtil;
import org.osgi.framework.namespace.PackageNamespace;
import org.osgi.framework.wiring.BundleRevision;
import org.osgi.framework.wiring.BundleWiring;
import org.osgi.framework.wiring.FrameworkWiring;

import javax.xml.parsers.DocumentBuilderFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/** Resolves shipped consumers and their suppliers, without activating any application bundle or opening UI. */
public class AiBundlesResolutionIT {
    @Test(timeout = 60_000)
    public void packagedAiConsumersResolveTransitivelyAndLoadTheirPluginClasses() throws Exception {
        Path assembly = Path.of(System.getProperty("protege.test.assembly"));
        Path bundlesDirectory = assembly.resolve("bundles");
        assertTrue("Package the desktop before running this integration test", Files.isDirectory(bundlesDirectory));
        var properties = frameworkProperties(assembly.resolve("conf/config.xml"));
        Path storageParent = Path.of(System.getProperty("protege.test.storage", "target/osgi-resolution"));
        Files.createDirectories(storageParent);
        // Never reuse or delete the running application's cache, preferences or ontology state.
        properties.put(Constants.FRAMEWORK_STORAGE, Files.createTempDirectory(storageParent, "framework-").toString());
        var framework = new FrameworkFactory().newFramework(properties);
        try {
            framework.init(); // No framework.start(), bundle.start(), Protégé activators or provider calls.
            var context = framework.getBundleContext();
            Map<String, Bundle> bundles = new HashMap<>();
            try (var jars = Files.list(bundlesDirectory)) {
                for (Path jar : jars.filter(p -> p.getFileName().toString().endsWith(".jar")).sorted().toList()) {
                    Bundle bundle = context.installBundle(jar.toUri().toString());
                    if (bundle.getSymbolicName() != null) bundles.put(bundle.getSymbolicName(), bundle);
                }
            }
            List<Bundle> consumers = new ArrayList<>();
            for (String name : List.of("org.protege.ai.api", "org.protege.ai.core", "org.protege.ai.kit")) {
                assertNotNull("Missing packaged bundle: " + name, bundles.get(name));
                consumers.add(bundles.get(name));
            }
            FrameworkWiring resolver = framework.adapt(FrameworkWiring.class);
            boolean resolved = resolver.resolveBundles(consumers);
            assertTrue("Packaged AI graph did not resolve. " + missingSuppliers(resolver, bundles.values()), resolved);
            for (Bundle bundle : consumers) assertEquals(bundle.getSymbolicName(), Bundle.RESOLVED, bundle.getState());

            Bundle core = bundles.get("org.protege.ai.core");
            Bundle kit = bundles.get("org.protege.ai.kit");
            assertNull(bundles.get("org.protege.ai.tools"));
            assertNull(bundles.get("org.protege.ai.chat"));
            assertLoadedFrom(core, "org.protege.ai.core.AgentToolRegistry");
            assertLoadedFrom(kit, "org.protege.ai.kit.tools.FindEntitiesTool");
            assertLoadedFrom(kit, "org.protege.ai.kit.ui.chat.OntologyChatTab");
            assertLoadedFrom(kit, "org.protege.ai.kit.ui.preferences.ModelConnectionPreferencesPanel");
            assertCoreSupplier(kit, core, "org.protege.ai.core");
            assertCoreSupplier(kit, core, "com.fasterxml.jackson.core");
            assertCoreSupplier(kit, core, "com.fasterxml.jackson.databind");
            for (Bundle bundle : bundles.values()) assertNotEquals("Must not activate " + bundle.getSymbolicName(), Bundle.ACTIVE, bundle.getState());
        } finally {
            framework.stop();
            assertNotEquals("Isolated framework must stop", FrameworkEvent.WAIT_TIMEDOUT, framework.waitForStop(10_000).getType());
        }
    }

    private static Map<String, String> frameworkProperties(Path configuration) throws Exception {
        var factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        var document = factory.newDocumentBuilder().parse(configuration.toFile());
        var properties = new HashMap<String, String>();
        var section = (org.w3c.dom.Element) document.getElementsByTagName("frameworkProperties").item(0);
        assertNotNull("Use the real packaged launcher configuration", section);
        var nodes = section.getElementsByTagName("property");
        for (int i = 0; i < nodes.getLength(); i++) {
            var property = (org.w3c.dom.Element) nodes.item(i);
            properties.put(property.getAttribute("name"), property.getAttribute("value"));
        }
        return properties;
    }

    private static String missingSuppliers(FrameworkWiring resolver, Iterable<Bundle> bundles) {
        var missing = new ArrayList<String>();
        for (Bundle bundle : bundles) {
            if (bundle.getState() != Bundle.INSTALLED) continue;
            for (var requirement : bundle.adapt(BundleRevision.class).getDeclaredRequirements(PackageNamespace.PACKAGE_NAMESPACE)) {
                if ("optional".equals(requirement.getDirectives().get("resolution"))) continue;
                if (resolver.findProviders(requirement).isEmpty()) {
                    missing.add(bundle.getSymbolicName() + " requires " + requirement.getDirectives().get("filter"));
                }
            }
        }
        return missing.toString();
    }

    private static void assertLoadedFrom(Bundle bundle, String className) throws Exception {
        Class<?> type = bundle.loadClass(className); // Loads/links without constructing UI or initializing preferences.
        assertSame(className + " must come from its OSGi bundle, not the Maven test classpath", bundle, FrameworkUtil.getBundle(type));
        assertTrue("Public constructor signatures must link for " + className, type.getConstructors().length > 0);
    }

    private static void assertCoreSupplier(Bundle consumer, Bundle core, String packageName) {
        var wire = consumer.adapt(BundleWiring.class).getRequiredWires(PackageNamespace.PACKAGE_NAMESPACE).stream()
                .filter(w -> packageName.equals(w.getCapability().getAttributes().get(PackageNamespace.PACKAGE_NAMESPACE)))
                .findFirst().orElseThrow(() -> new AssertionError("No resolved wire for " + packageName));
        assertSame("Transitive core supplier for " + packageName, core, wire.getProviderWiring().getBundle());
    }
}
