package org.protege.ai.core;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.OptBoolean;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;
import org.protege.ai.api.AgentTool;
import org.protege.ai.core.plugin.AgentToolPlugin;
import org.semanticweb.owlapi.model.OWLClass;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class AgentToolOwlClassTest {
    public record Arguments(OWLClass owlClass) {}
    public record Result(OWLClass owlClass, List<OWLClass> classes) {}
    public record BadDefault(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "\"Pizza\"") OWLClass owlClass) {}
    public record BadListDefault(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "[\"https://example.org/%ZZ\"]") List<OWLClass> classes) {}
    public record BadSchemeDefault(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "\"1:\"") OWLClass owlClass) {}

    @Test
    public void classSchemasDescribeAbsoluteIriStrings() throws Exception {
        var jsonTools = new AgentToolJsonService(List.of(
                new AgentToolPlugin<Arguments, Result>(TestPluginRuntime.extension("test.owlClass", "unused"), null) {
            public AgentTool<Arguments, Result> newInstance() {
                return new ToolStub<>("test", "Class schemas", Arguments.class, Result.class,
                        args -> { throw new AssertionError("Discovery must not execute tools"); });
            }
        }));
        try {
            var schemas = jsonTools.findSchemas("test").orElseThrow();
            for (String schema : List.of(schemas.inputSchema(), schemas.outputSchema())) {
                var property = new ObjectMapper().readTree(schema).at("/properties/owlClass");
                assertEquals("string", property.path("type").asText());
                assertEquals("iri", property.path("format").asText());
                assertEquals("^[A-Za-z][A-Za-z0-9+.-]*:", property.path("pattern").asText());
                assertFalse(property.has("properties"));
            }
        } finally {
            jsonTools.dispose();
        }
    }

    @Test
    public void rejectsInvalidClassDefaultsBeforeInitialization() {
        assertRejectedDefault(BadDefault.class);
        assertRejectedDefault(BadListDefault.class);
        assertRejectedDefault(BadSchemeDefault.class);
    }

    private <I> void assertRejectedDefault(Class<I> input) {
        var constructed = new AtomicInteger();
        var jsonTools = new AgentToolJsonService(List.of());
        try {
            assertFalse(jsonTools.registry().register(
                    new AgentToolPlugin<I, String>(TestPluginRuntime.extension("test.badClassDefault", "unused"), null) {
                public AgentTool<I, String> newInstance() {
                    constructed.incrementAndGet();
                    return new ToolStub<>("test", "Bad default", input, String.class, value -> "unused");
                }
            }));
            assertEquals(1, constructed.get());
            assertTrue(jsonTools.findSchemas("test").isEmpty());
        } finally {
            jsonTools.dispose();
        }
    }
}
