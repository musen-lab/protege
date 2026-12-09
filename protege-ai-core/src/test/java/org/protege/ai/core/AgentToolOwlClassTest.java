package org.protege.ai.core;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.OptBoolean;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLClass;
import org.semanticweb.owlapi.model.OWLDataFactory;

import java.util.List;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class AgentToolOwlClassTest {
    public record Arguments(OWLClass owlClass) {}
    public record Result(OWLClass owlClass, List<OWLClass> classes) {}
    public record BadDefault(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "\"Pizza\"") OWLClass owlClass) {}
    public record BadListDefault(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "[\"https://example.org/%ZZ\"]") List<OWLClass> classes) {}
    public record BadSchemeDefault(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "\"1:\"") OWLClass owlClass) {}

    @Test
    public void classSchemasDescribeAbsoluteIriStrings() throws Exception {
        var schemas = new ToolJsonCodec<>(Arguments.class, Result.class).schemas();
        for (String schema : List.of(schemas.inputSchema(), schemas.outputSchema())) {
            var property = new ObjectMapper().readTree(schema).at("/properties/owlClass");
            assertEquals("string", property.path("type").asText());
            assertEquals("iri", property.path("format").asText());
            assertEquals("^[A-Za-z][A-Za-z0-9+.-]*:", property.path("pattern").asText());
            assertFalse(property.has("properties"));
        }
    }

    @Test
    public void rejectsInvalidClassDefaultsWhenCreatingCodec() {
        for (Class<?> input : List.of(BadDefault.class, BadListDefault.class, BadSchemeDefault.class)) {
            assertThrows(IllegalArgumentException.class, () -> new ToolJsonCodec<>(input, String.class));
        }
    }

    @Test
    public void usesCallerSuppliedDataFactoryWithoutAnEditorKit() throws Exception {
        var factory = mock(OWLDataFactory.class);
        var iri = IRI.create("https://example.org/Pizza");
        var owlClass = OWLManager.getOWLDataFactory().getOWLClass(iri);
        when(factory.getOWLClass(iri)).thenReturn(owlClass);
        var codec = new ToolJsonCodec<>(Arguments.class, Result.class, factory);
        var arguments = codec.readArguments("{\"owlClass\":\"https://example.org/Pizza\"}");
        assertSame(owlClass, arguments.owlClass());
        verify(factory).getOWLClass(iri);
        var mapper = new ObjectMapper();
        assertEquals(mapper.readTree("{\"owlClass\":\"https://example.org/Pizza\",\"classes\":[\"https://example.org/Pizza\"]}"),
                mapper.readTree(codec.writeResult(new Result(owlClass, List.of(owlClass)))));
    }

    @Test
    public void validatesRootClassReferencesInBothDirections() throws Exception {
        var codec = new ToolJsonCodec<>(OWLClass.class, OWLClass.class);
        var mapper = new ObjectMapper();
        for (String iri : List.of("https://example.org/Pizza", "https://例え.jp/ピザ", "urn:example:Pizza", "pizza:Pizza")) {
            var value = codec.readArguments(mapper.writeValueAsString(iri));
            assertEquals(iri, value.getIRI().toString());
            assertEquals(iri, mapper.readTree(codec.writeResult(value)).asText());
        }
        for (String iri : List.of("Pizza", "https://example.org/a b", "https://example.org/%ZZ", "1:")) {
            assertThrows(InvalidToolArgumentsException.class, () -> codec.readArguments(mapper.writeValueAsString(iri)));
            var invalid = OWLManager.getOWLDataFactory().getOWLClass(IRI.create(iri));
            assertThrows(IllegalArgumentException.class, () -> codec.writeResult(invalid));
        }
    }
}
