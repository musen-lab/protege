package org.protege.editor.owl.model.io.jsonld;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.jsonldjava.core.JsonLdOptions;
import com.github.jsonldjava.core.JsonLdProcessor;
import com.github.jsonldjava.core.MemoizedJsonLdCompactor;
import com.github.jsonldjava.core.Context;
import com.github.jsonldjava.core.JsonLdApi;
import com.github.jsonldjava.utils.JsonUtils;
import org.junit.Test;

import java.util.Collections;
import java.util.Map;
import java.util.LinkedHashMap;
import java.lang.reflect.Method;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;

import static org.junit.Assert.*;

public class JsonLdCompactionTest {

    @Test
    public void unaliasedNodeAndListPropertiesMatchTheLibraryWithALargeContext() throws Exception {
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("ex", "http://example.org/");
        context.put("ex:shared", "http://other.example/blocked");
        for (int i = 0; i < 2048; i++) {
            context.put("Class" + i, "http://example.org/Class" + i);
        }
        // Both colliding property names have been omitted from the generated context.
        Object input = JsonUtils.fromString("[{\"@id\":\"urn:subject\","
                + "\"http://example.org/shared\":[{\"@id\":\"urn:target\"},"
                + "{\"@list\":[{\"@id\":\"_:a\"},{\"@value\":\"text\"}]}],"
                + "\"http://elsewhere/shared\":[{\"@id\":\"_:a\"},"
                + "{\"@list\":[{\"@id\":\"urn:target\"}]}]}]");
        for (boolean arrays : new boolean[]{true, false}) {
            JsonLdOptions options = new JsonLdOptions();
            options.setCompactArrays(arrays);
            Object expanded = JsonLdProcessor.expand(input, options);
            ObjectMapper mapper = new ObjectMapper();
            assertEquals(mapper.valueToTree(JsonLdProcessor.compact(expanded,
                            Collections.singletonMap("@context", context), options)),
                    mapper.valueToTree(MemoizedJsonLdCompactor.compact(expanded, context, options)));
        }
    }

    @Test
    public void libraryCompactionActuallyDispatchesToTheOverride() throws Exception {
        JsonLdOptions options = new JsonLdOptions();
        Method factory = MemoizedJsonLdCompactor.class.getDeclaredMethod("indexedContext", Map.class, JsonLdOptions.class);
        factory.setAccessible(true);
        Context active = (Context) factory.invoke(null, Collections.emptyMap(), options);
        Field cache = active.getClass().getDeclaredField("identifiers");
        cache.setAccessible(true);
        assertTrue(((Map<?, ?>) cache.get(active)).isEmpty());
        Object expanded = JsonLdProcessor.expand(JsonUtils.fromString(
                "[{\"@id\":\"urn:subject\",\"urn:link\":[{\"@id\":\"urn:target\"}]}]"));
        new JsonLdApi(options).compact(active, null, expanded, true);
        assertFalse("The package-private override must receive calls from JsonLdApi",
                ((Map<?, ?>) cache.get(active)).isEmpty());
    }

    @Test
    public void aSeparateRuntimePackageFailsWithAnActionableError() throws Exception {
        String adapter = MemoizedJsonLdCompactor.class.getName();
        URL classes = MemoizedJsonLdCompactor.class.getProtectionDomain().getCodeSource().getLocation();
        try (URLClassLoader isolated = new URLClassLoader(new URL[]{classes}, Context.class.getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                synchronized (getClassLoadingLock(name)) {
                    if (name.startsWith(adapter)) {
                        Class<?> type = findLoadedClass(name);
                        if (type == null) {
                            type = findClass(name);
                        }
                        if (resolve) {
                            resolveClass(type);
                        }
                        return type;
                    }
                    return super.loadClass(name, resolve);
                }
            }
        }) {
            Class<?> copy = isolated.loadClass(adapter);
            try {
                copy.getMethod("compact", Object.class, Map.class, JsonLdOptions.class)
                        .invoke(null, Collections.emptyList(), Collections.emptyMap(), new JsonLdOptions());
                fail("Loading Context from another runtime package must fail fast");
            } catch (InvocationTargetException expected) {
                assertTrue(expected.getCause() instanceof IllegalStateException);
                assertTrue(expected.getCause().getMessage().contains("inlined"));
            }
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void memoizedFlatteningMatchesTheBundledProcessor() throws Exception {
        String[] inputs = {"[]", "[{\"@id\":\"urn:only\"}]",
                "[{\"@id\":\"http://example.org/A\",\"@type\":[\"http://example.org/Class\"]}]",
                "[{\"@id\":\"http://example.org/A\",\"http://example.org/link\":[{\"@id\":\"_:shared\"}],"
                        + "\"http://example.org/list\":[{\"@list\":[{\"@id\":\"_:shared\"},{\"@value\":\"item\"}]}],"
                        + "\"http://example.org/text\":[{\"@value\":\"bonjour\",\"@language\":\"fr\",\"@index\":\"i\"}]},"
                        + "{\"@id\":\"_:shared\",\"http://example.org/link\":[{\"@id\":\"_:shared\"}]},"
                        + "{\"@id\":\"http://example.org/graph\",\"@graph\":[{\"@id\":\"http://example.org/A\","
                        + "\"@type\":[\"http://example.org/Class\"],\"http://example.org/link\":[{\"@id\":\"_:shared\"}]}]}]"};
        String[] contexts = {"{}", "{\"ex\":\"http://example.org/\"}",
                "{\"@base\":\"http://example.org/\",\"@vocab\":\"http://example.org/\","
                        + "\"Class\":\"http://elsewhere/Class\",\"ex\":\"http://example.org/\"}",
                "{\"ex\":\"http://example.org/\",\"z\":\"http://example.org/\",\"a\":\"http://example.org/A\","
                        + "\"id\":\"@id\",\"graph\":\"@graph\",\"Class\":\"http://example.org/Class\","
                        + "\"link\":{\"@id\":\"http://example.org/link\",\"@type\":\"@id\"},"
                        + "\"text\":{\"@id\":\"http://example.org/text\",\"@container\":\"@language\"},"
                        + "\"ex:A\":\"http://elsewhere/A\"}"};
        ObjectMapper mapper = new ObjectMapper();
        for (String document : inputs) {
            Object input = JsonUtils.fromString(document);
            for (String definition : contexts) {
                Map<String, Object> context = (Map<String, Object>) JsonUtils.fromString(definition);
                for (boolean arrays : new boolean[]{false, true}) {
                    JsonLdOptions options = new JsonLdOptions();
                    options.setCompactArrays(arrays);
                    Object expected = JsonLdProcessor.flatten(input, Collections.singletonMap("@context", context), options);
                    Object actual = MemoizedJsonLdCompactor.flatten(input, context, options);
                    assertEquals(mapper.valueToTree(expected), mapper.valueToTree(actual));
                }
            }
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void unmatchedIdentifiersRespectVocabCollisionsAndBlankNodeReferences() throws Exception {
        Object input = JsonUtils.fromString("[{\"@id\":\"http://example.org/A\","
                + "\"http://example.org/link\":[{\"@id\":\"_:a\"},{\"@id\":\"http://example.org/Unknown\"},"
                + "{\"@id\":\"http://example.org/Blocked\"},{\"@id\":\"http://example.org/@base\"}],"
                + "\"@type\":[\"http://example.org/UndeclaredType\"]},"
                + "{\"@id\":\"_:a\",\"http://example.org/link\":[{\"@id\":\"_:b\"}]},"
                + "{\"@id\":\"_:b\",\"http://example.org/link\":[{\"@id\":\"_:a\"}]}]");
        Map<String, Object> context = (Map<String, Object>) JsonUtils.fromString(
                "{\"@base\":\"http://example.org/\",\"@vocab\":\"http://example.org/\","
                        + "\"ex\":\"http://example.org/\",\"Blocked\":\"http://elsewhere/Blocked\","
                        + "\"link\":{\"@id\":\"http://example.org/link\",\"@type\":\"@vocab\"}}");
        ObjectMapper mapper = new ObjectMapper();
        for (boolean arrays : new boolean[]{false, true}) {
            JsonLdOptions options = new JsonLdOptions();
            options.setCompactArrays(arrays);
            Map<String, Object> wrapped = Collections.singletonMap("@context", context);
            assertEquals(mapper.valueToTree(JsonLdProcessor.compact(input, wrapped, options)),
                    mapper.valueToTree(MemoizedJsonLdCompactor.compact(JsonLdProcessor.expand(input, options), context, options)));
            assertEquals(mapper.valueToTree(JsonLdProcessor.flatten(input, wrapped, options)),
                    mapper.valueToTree(MemoizedJsonLdCompactor.flatten(input, context, options)));
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void memoizedCompactionMatchesTheBundledProcessor() throws Exception {
        Object input = JsonUtils.fromString("[{\"@id\":\"http://example.org/A\","
                + "\"@type\":[\"http://example.org/Class\"],"
                + "\"http://example.org/link\":[{\"@id\":\"http://example.org/B\"},"
                + "{\"@value\":\"literal\"},{\"@value\":\"texte\",\"@language\":\"fr\"},"
                + "{\"@value\":\"indexed\",\"@language\":\"fr\",\"@index\":\"i\"},"
                + "{\"@value\":\"1\",\"@type\":\"http://www.w3.org/2001/XMLSchema#integer\"},"
                + "{\"@value\":\"2\",\"@type\":\"http://www.w3.org/2001/XMLSchema#integer\"}],"
                + "\"http://example.org/list\":[{\"@list\":[{\"@id\":\"http://example.org/B\"}]}]},"
                + "{\"@id\":\"http://example.org/B\",\"@type\":[\"http://example.org/Class\"]},"
                + "{\"@id\":\"http://example.org/AB\",\"http://example.org/link\":[{\"@id\":\"_:shared\"}]}]");
        String[] contexts = {"{}", "{\"ex\":\"http://example.org/\"}",
                "{\"@base\":\"http://example.org/\",\"@vocab\":\"http://example.org/\","
                        + "\"Class\":\"http://elsewhere/Class\",\"ex\":\"http://example.org/\"}",
                "{\"ex\":\"http://example.org/\",\"z\":\"http://example.org/\",\"a\":\"http://example.org/A\","
                        + "\"id\":\"@id\",\"graph\":\"@graph\",\"Class\":\"http://example.org/Class\","
                        + "\"link\":{\"@id\":\"http://example.org/link\",\"@type\":\"@id\"},"
                        + "\"text\":{\"@id\":\"http://example.org/link\",\"@container\":\"@language\"},"
                        + "\"number\":{\"@id\":\"http://example.org/link\",\"@type\":\"http://www.w3.org/2001/XMLSchema#integer\"},"
                        + "\"ex:B\":\"http://elsewhere/B\"}"};
        for (String definition : contexts) {
            Map<String, Object> context = (Map<String, Object>) JsonUtils.fromString(definition);
            for (boolean arrays : new boolean[]{false, true}) {
                JsonLdOptions options = new JsonLdOptions();
                options.setCompactArrays(arrays);
                ObjectMapper mapper = new ObjectMapper();
                Object expected = JsonLdProcessor.compact(input, Collections.singletonMap("@context", context), options);
                Object actual = MemoizedJsonLdCompactor.compact(JsonLdProcessor.expand(input, options), context, options);
                assertEquals(mapper.valueToTree(expected), mapper.valueToTree(actual));
            }
        }
        for (Object empty : new Object[]{Collections.emptyList(), Collections.singletonList(Collections.singletonMap("@id", "urn:only"))}) {
            assertEquals(JsonLdProcessor.compact(empty, Collections.emptyMap(), new JsonLdOptions()),
                    MemoizedJsonLdCompactor.compact(JsonLdProcessor.expand(empty), Collections.emptyMap(), new JsonLdOptions()));
        }
    }
}
