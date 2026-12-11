package org.protege.editor.owl.model.io.jsonld;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.jsonldjava.core.JsonLdOptions;
import com.github.jsonldjava.core.JsonLdProcessor;
import com.github.jsonldjava.core.MemoizedJsonLdCompactor;
import com.github.jsonldjava.utils.JsonUtils;
import org.junit.Test;

import java.util.Collections;
import java.util.Map;

import static org.junit.Assert.assertEquals;

public class JsonLdCompactionTest {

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
                    mapper.valueToTree(MemoizedJsonLdCompactor.compact(input, context, options)));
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
                Object actual = MemoizedJsonLdCompactor.compact(input, context, options);
                assertEquals(mapper.valueToTree(expected), mapper.valueToTree(actual));
            }
        }
        for (Object empty : new Object[]{Collections.emptyList(), Collections.singletonList(Collections.singletonMap("@id", "urn:only"))}) {
            assertEquals(JsonLdProcessor.compact(empty, Collections.emptyMap(), new JsonLdOptions()),
                    MemoizedJsonLdCompactor.compact(empty, Collections.emptyMap(), new JsonLdOptions()));
        }
    }
}
