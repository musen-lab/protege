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
import java.io.ByteArrayOutputStream;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/** Resolves the shipped graph and activates only headless infrastructure/AI bundles, never the GUI application. */
public class AiBundlesResolutionIT {
    @Test
    public void allFourDistributionsContainExactlyTheFinalKitWithoutObsoleteBundles() throws Exception {
        Path assembly = Path.of(System.getProperty("protege.test.assembly"));
        Path target = assembly.getParent().getParent();
        String version = assembly.getFileName().toString().substring("Protege-".length());
        Path builtKit = target.getParent().getParent().resolve("protege-ai-kit/target/protege-ai-kit-" + version + ".jar");
        var digest = java.security.MessageDigest.getInstance("SHA-256");
        byte[] expected = digest.digest(Files.readAllBytes(builtKit));
        try (var files = Files.walk(target)) {
            var packaged = files.filter(p -> p.getFileName().toString().equals("protege-ai-kit.jar")).toList();
            assertEquals("platform-independent, mac, win and linux", 4, packaged.size());
            for (Path kit : packaged) {
                assertArrayEquals("Every assembly must match the actual built kit: " + kit, expected, digest.digest(Files.readAllBytes(kit)));
                assertFalse(Files.exists(kit.resolveSibling("protege-ai-tools.jar")));
                assertFalse(Files.exists(kit.resolveSibling("protege-ai-chat.jar")));
            }
        }
        try (var files = Files.list(target)) {
            var archives = files.filter(p -> p.getFileName().toString().endsWith(".zip")).toList();
            assertEquals("platform-independent, mac and win zip archives (Linux uses tar.gz)", 3, archives.size());
            for (Path archive : archives) {
                try (var zip = new java.util.zip.ZipFile(archive.toFile())) {
                    var kits = zip.stream().filter(e -> e.getName().endsWith("/bundles/protege-ai-kit.jar")).toList();
                    assertEquals(archive.toString(), 1, kits.size());
                    try (var stream = zip.getInputStream(kits.getFirst())) {
                        assertArrayEquals(archive.toString(), expected, digest.digest(stream.readAllBytes()));
                    }
                    assertFalse(zip.stream().anyMatch(e -> e.getName().endsWith("/protege-ai-tools.jar") || e.getName().endsWith("/protege-ai-chat.jar")));
                }
            }
        }
        try (var jar = new java.util.jar.JarFile(builtKit.toFile())) {
            var attributes = jar.getManifest().getMainAttributes();
            assertEquals("org.protege.ai.kit;singleton:=true", attributes.getValue("Bundle-SymbolicName"));
            var exports = java.util.Arrays.stream(attributes.getValue("Export-Package")
                            .split(",(?=(?:[^\"]*\"[^\"]*\")*[^\"]*$)"))
                    .map(entry -> entry.split(";", 2)[0].strip()).collect(java.util.stream.Collectors.toSet());
            assertEquals(java.util.Set.of("org.protege.ai.kit.tools", "org.protege.ai.kit.model", "org.protege.ai.kit.settings"), exports);
            assertNotNull(jar.getEntry("org/protege/ai/kit/chat/agent/ontology-assistant.txt"));
            assertFalse(jar.stream().anyMatch(e -> e.getName().startsWith("org/protege/ai/chat/") || e.getName().startsWith("org/protege/ai/tools/")));
        }
    }

    @Test(timeout = 60_000)
    public void packagedAiConsumersResolveActivateAndRegisterNativePlugins() throws Exception {
        Path assembly = Path.of(System.getProperty("protege.test.assembly"));
        Path bundlesDirectory = assembly.resolve("bundles");
        assertTrue("Package the desktop before running this integration test", Files.isDirectory(bundlesDirectory));
        var properties = frameworkProperties(assembly.resolve("conf/config.xml"));
        Path storageParent = Path.of(System.getProperty("protege.test.storage", "target/osgi-resolution"));
        Files.createDirectories(storageParent);
        // Never reuse or delete the running application's cache, preferences or ontology state.
        properties.put(Constants.FRAMEWORK_STORAGE, Files.createTempDirectory(storageParent, "framework-").toString());
        // Do not let a missing fixture import silently fall back to Maven's duplicate application classes.
        properties.put("felix.bootdelegation.implicit", "false");
        var requests = new java.util.concurrent.atomic.AtomicInteger();
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            exchange.sendResponseHeaders(500, -1); exchange.close();
        });
        server.start();
        properties.put("test.model.endpoint", "http://127.0.0.1:" + server.getAddress().getPort() + "/v1");
        var framework = new FrameworkFactory().newFramework(properties);
        // The headless host supplies JDK look-and-feel delegates, not private application/test classes.
        Object previousSwingLoader = javax.swing.UIManager.getDefaults().get("ClassLoader");
        javax.swing.UIManager.getDefaults().put("ClassLoader", ClassLoader.getPlatformClassLoader());
        try {
            framework.init();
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
            for (Bundle bundle : bundles.values()) assertNotEquals("Resolution alone must not activate " + bundle.getSymbolicName(), Bundle.ACTIVE, bundle.getState());
            framework.start();
            // Match native startup prerequisites, but never start the GUI editor/OWL/launcher activators.
            for (String name : List.of("org.protege.common", "org.eclipse.equinox.common", "org.eclipse.equinox.supplement",
                    "org.eclipse.equinox.registry", "org.protege.ai.api", "org.protege.ai.core", "org.protege.ai.kit")) {
                Bundle bundle = bundles.get(name);
                assertNotNull(name, bundle); bundle.start();
                assertEquals(name + " must activate", Bundle.ACTIVE, bundle.getState());
            }
            Bundle consumer = installTestBundle(context, "test.settings.consumer",
                    "org.protege.ai.kit.settings,org.protege.ai.kit.model",
                    "org/protege/desktop/consumer/SettingsConsumer.class");
            Bundle probe = installTestBundle(context, "test.kit.probe",
                    "javax.swing,javax.swing.plaf,org.osgi.framework,org.eclipse.core.runtime;registry=\"split\",org.protege.ai.api,org.protege.ai.core,"
                            + "org.protege.ai.core.plugin,org.protege.ai.kit.settings,org.protege.ai.kit.model,"
                            + "org.protege.editor.core.editorkit,org.protege.editor.core.plugin,org.protege.editor.core.prefs,org.protege.editor.core.ui.preferences,"
                            + "org.protege.editor.core,org.protege.editor.core.ui.tabbedpane,"
                            + "org.protege.editor.core.ui.action,org.protege.editor.core.ui.workspace.tabs,"
                            + "org.protege.editor.core.ui.workspace,org.protege.editor.owl,org.protege.editor.owl.model,"
                            + "org.protege.editor.owl.model.event,org.protege.editor.owl.model.selection,org.protege.editor.owl.ui,"
                            + "org.semanticweb.owlapi.apibinding,org.semanticweb.owlapi.model,org.semanticweb.owlapi.model.parameters,"
                            + "com.fasterxml.jackson.databind,com.fasterxml.jackson.databind.json,com.fasterxml.jackson.core",
                    "org/protege/desktop/probe/KitRuntimeProbe.class",
                    "org/protege/desktop/probe/KitRuntimeProbe$MemoryPreferencesManager.class",
                    "org/protege/desktop/probe/NativeTabLifecycleProbe.class",
                    "org/protege/desktop/probe/NativeTabLifecycleProbe$NativeWorkspace.class",
                    "org/protege/desktop/probe/NativeTabLifecycleProbe$NativeTabsMenu.class");
            assertTrue("External consumers must resolve against real exports", resolver.resolveBundles(List.of(consumer, probe)));
            consumer.start(); probe.start();
            assertCoreSupplier(probe, core, "com.fasterxml.jackson.databind");
            assertCoreSupplier(probe, core, "com.fasterxml.jackson.databind.json");
            assertCoreSupplier(consumer, kit, "org.protege.ai.kit.settings");
            assertCoreSupplier(consumer, kit, "org.protege.ai.kit.model");
            var imports = consumer.adapt(BundleWiring.class).getRequiredWires(PackageNamespace.PACKAGE_NAMESPACE);
            assertEquals("Settings consumer imports only settings and model; no UI/chat/SDK", 2, imports.size());
            Class<?> runtimeProbe = probe.loadClass("org.protege.desktop.probe.KitRuntimeProbe");
            assertSame(probe, FrameworkUtil.getBundle(runtimeProbe));
            Object result;
            ClassLoader previousLoader = Thread.currentThread().getContextClassLoader();
            try {
                Thread.currentThread().setContextClassLoader(runtimeProbe.getClassLoader());
                result = runtimeProbe.getMethod("run", org.osgi.framework.BundleContext.class, Bundle.class)
                        .invoke(null, probe.getBundleContext(), consumer);
            } finally { Thread.currentThread().setContextClassLoader(previousLoader); }
            assertTrue(String.valueOf(result), String.valueOf(result).startsWith("5 contributions"));
            assertEquals("No model requests during native restore, menu add, close, reopen or settings apply", 0, requests.get());
            System.out.println("Packaged lifecycle proof: " + result + "; provider requests=" + requests.get());
            for (String name : List.of("org.protege.editor.core.application", "org.protege.editor.owl", "org.protege.launcher")) {
                if (bundles.containsKey(name)) assertNotEquals("Never launch GUI activator " + name, Bundle.ACTIVE, bundles.get(name).getState());
            }
        } finally {
            if (previousSwingLoader == null) javax.swing.UIManager.getDefaults().remove("ClassLoader");
            else javax.swing.UIManager.getDefaults().put("ClassLoader", previousSwingLoader);
            server.stop(0);
            framework.stop();
            assertNotEquals("Isolated framework must stop", FrameworkEvent.WAIT_TIMEDOUT, framework.waitForStop(10_000).getType());
        }
    }

    private static Bundle installTestBundle(org.osgi.framework.BundleContext context, String name, String imports,
                                            String... classes) throws Exception {
        var manifest = new Manifest();
        var attributes = manifest.getMainAttributes();
        attributes.put(Attributes.Name.MANIFEST_VERSION, "1.0");
        attributes.putValue("Bundle-ManifestVersion", "2");
        attributes.putValue("Bundle-SymbolicName", name);
        attributes.putValue("Import-Package", imports);
        var bytes = new ByteArrayOutputStream();
        try (var jar = new JarOutputStream(bytes, manifest)) {
            for (String resource : classes) {
                jar.putNextEntry(new JarEntry(resource));
                try (var stream = AiBundlesResolutionIT.class.getResourceAsStream("/" + resource)) {
                    assertNotNull(resource, stream); stream.transferTo(jar);
                }
                jar.closeEntry();
            }
        }
        return context.installBundle("memory:" + name, new ByteArrayInputStream(bytes.toByteArray()));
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
