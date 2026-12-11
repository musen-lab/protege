package org.protege.editor.owl.model.io.jsonld;

import org.protege.editor.owl.model.DocumentFormatMapper;
import org.protege.editor.owl.model.DocumentFormatUpdater;
import org.protege.editor.owl.model.io.OntologyLoader;
import org.semanticweb.owlapi.formats.*;
import org.semanticweb.owlapi.io.*;
import org.semanticweb.owlapi.model.*;
import org.semanticweb.owlapi.rio.*;
import java.nio.file.*;
import java.io.*;
import java.lang.reflect.*;
import java.util.*;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.util.concurrent.atomic.AtomicLong;

/** Each invocation runs one save in a fresh, externally bounded JVM. */
public class JsonLdSaveBenchmark {
    private static volatile boolean saving;
    private static final AtomicLong PEAK = new AtomicLong();
    private static final MemoryMXBean MEMORY = ManagementFactory.getMemoryMXBean();
    private static long tick = System.nanoTime();
    private static void stage(String name) {
        System.out.printf(Locale.ROOT, "STAGE %s %.3f%n", name, (System.nanoTime() - tick) / 1e9);
        System.out.flush();
        tick = System.nanoTime();
    }
    public static void main(String[] args) throws Exception {
        if (args.length < 3 || args.length > 4) {
            throw new IllegalArgumentException("Expected mode, input file, output file, optional settings.properties");
        }
        Thread sampler = new Thread(() -> {
            try {
                while (true) {
                    if (saving) {
                        PEAK.accumulateAndGet(MEMORY.getHeapMemoryUsage().getUsed(), Math::max);
                    }
                    Thread.sleep(20);
                }
            } catch (InterruptedException done) { }
        });
        sampler.setDaemon(true);
        sampler.start();
        OWLOntologyManager manager = OntologyLoader.createInterceptingManager(() -> { });
        OWLOntology ontology = manager.loadOntologyFromOntologyDocument(new File(args[1]));
        new DocumentFormatUpdater(new DocumentFormatMapper()).updateFormat(ontology);
        stage("load");
        System.out.println("AXIOMS " + ontology.getAxiomCount() + " LOGICAL " + ontology.getLogicalAxiomCount());
        JsonLdPreferences prefs = JsonLdPreferences.ofPreset(args[0].equals("expanded")
                ? JsonLdPreset.EXPANDED : JsonLdPreset.WEB_FRIENDLY);
        ConfigurableJsonLDDocumentFormat format = new ConfigurableJsonLDDocumentFormat();
        OWLDocumentFormat original = manager.getOntologyFormat(ontology);
        if (original.isPrefixOWLOntologyFormat()) {
            format.copyPrefixesFrom(original.asPrefixOWLOntologyFormat());
        }
        format.setAddMissingTypes(original.isAddMissingTypes());
        if (args[0].contains("all-entities")) {
            prefs.setGenerateTermsFor(GenerateTermsFor.ALL_ENTITIES);
        }
        if (args.length == 4) {
            applySettings(prefs, Paths.get(args[3]));
        }
        Path output = Paths.get(args[2]);
        saving = true;
        tick = System.nanoTime();
        if (args[0].startsWith("stages")) {
            Path draft = Files.createTempFile("vo-draft-", ".jsonld");
            try {
                Object expanded;
                try {
                    Method write = ConfigurableJsonLdStorer.class.getDeclaredMethod("writeDraft", OWLOntology.class, OWLDocumentFormat.class, Path.class);
                    write.setAccessible(true);
                    write.invoke(null, ontology, format, draft);
                    stage("draft");
                    try (InputStream in = Files.newInputStream(draft)) {
                        expanded = JsonLdPostProcessor.rebuild(in, prefs);
                    }
                } catch (NoSuchMethodException direct) {
                    com.github.jsonldjava.core.RDFDataset dataset = JsonLdDatasetBuilder.build(ontology, format);
                    stage("dataset");
                    expanded = JsonLdPostProcessor.fromDataset(dataset, prefs);
                }
                stage("rebuild");
                JsonLdContextBuilder builder = new JsonLdContextBuilder(prefs);
                Map<String, Object> context = builder.build(ontology, format, JsonLdPostProcessor.usedIris(expanded));
                stage("context");
                com.fasterxml.jackson.databind.JsonNode doc = JsonLdPostProcessor.shapeAndFinish(expanded, context, builder.getPrefixNames(), prefs);
                stage("shape-and-finish");
                try (Writer out = Files.newBufferedWriter(output)) {
                    JsonLdPostProcessor.write(doc, prefs, out);
                }
                stage("write");
            } finally {
                Files.deleteIfExists(draft);
            }
        } else {
            try (OutputStream out = Files.newOutputStream(output)) {
                if (args[0].equals("turtle")) {
                    manager.saveOntology(ontology, new TurtleDocumentFormat(), out);
                } else if (args[0].equals("stock")) {
                    new RioJsonLDStorerFactory().createStorer().storeOntology(ontology,
                            new StreamDocumentTarget(out), new RDFJsonLDDocumentFormat());
                } else {
                    new ConfigurableJsonLdStorer(prefs).storeOntology(ontology, new StreamDocumentTarget(out), format);
                }
            }
            stage("save");
        }
        saving = false;
        System.out.println("SAMPLED_SAVE_PEAK_HEAP " + PEAK.get());
        System.out.println("BYTES " + Files.size(output));
        System.out.println("DONE");
    }

    /** Manual benchmark configuration, applied to an isolated preference instance. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void applySettings(JsonLdPreferences prefs, Path path) throws Exception {
        Properties settings = new Properties();
        try (Reader input = Files.newBufferedReader(path)) {
            settings.load(input);
        }
        if (settings.containsKey("preset")) {
            prefs.applyPreset(JsonLdPreset.valueOf(settings.getProperty("preset")));
        }
        for (String key : new TreeSet<>(settings.stringPropertyNames())) {
            if (key.equals("preset")) {
                continue;
            }
            String setter = "set" + Character.toUpperCase(key.charAt(0)) + key.substring(1);
            Method method = Arrays.stream(JsonLdPreferences.class.getMethods())
                    .filter(m -> m.getName().equals(setter) && m.getParameterCount() == 1)
                    .findFirst().orElseThrow(() -> new IllegalArgumentException("Unknown setting: " + key));
            Class<?> type = method.getParameterTypes()[0];
            String value = settings.getProperty(key);
            Object parsed;
            if (type.isEnum()) {
                parsed = Enum.valueOf((Class<? extends Enum>) type, value);
            } else if (type == boolean.class && (value.equals("true") || value.equals("false"))) {
                parsed = Boolean.valueOf(value);
            } else if (type == int.class) {
                parsed = Integer.valueOf(value);
            } else {
                throw new IllegalArgumentException("Unsupported value for " + key + ": " + value);
            }
            method.invoke(prefs, parsed);
        }
        System.out.println("SETTINGS " + settings);
    }
}
