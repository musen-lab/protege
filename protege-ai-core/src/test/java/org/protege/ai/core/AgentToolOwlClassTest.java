package org.protege.ai.core;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.OptBoolean;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;
import org.protege.ai.api.AgentToolResult;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.*;

import java.util.List;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class AgentToolOwlClassTest {
    private final ObjectMapper jsonMapper = ToolJsonConfiguration.createJsonMapper();
    private final ToolJsonCodec jsonCodec = new ToolJsonCodec(jsonMapper.reader(), jsonMapper.writer());
    private final AgentToolInputContractFactory inputs = new AgentToolInputContractFactory(jsonMapper);
    public record Input(String classIri) {}
    public record Result(@JsonProperty("entity") OWLClass owlClass, List<OWLClass> classes) {}
    public record OwlInput(OWLClass owlClass) {}
    public record OwlListInput(List<List<OWLClassExpression>> classes) {}
    public record OwlArrayInput(OWLClass[] classes) {}
    public record OptionalOwlInput(@JsonProperty(isRequired = OptBoolean.FALSE) OWLClass owlClass) {}
    public record ChangeInput(List<OWLOntologyChange> changes) {}
    public record ChangeResult(String entityIri, List<OWLOntologyChange> proposedChanges) {}

    @Test
    public void rejectsOwlInputsAtEveryDeclaredLevel() {
        var generator = new AgentToolInputSchemaGenerator(ToolJsonConfiguration.createJsonMapper());
        for (Class<?> type : List.of(OWLClass.class, OWLOntologyChange.class, OwlInput.class,
                OwlListInput.class, OwlArrayInput.class, OptionalOwlInput.class, ChangeInput.class)) {
            assertThrows(type.getName(), IllegalArgumentException.class, () -> generator.generateInputSchema(type));
        }
        for (Class<? extends Record> type : List.<Class<? extends Record>>of(OwlInput.class, OwlListInput.class,
                OwlArrayInput.class, OptionalOwlInput.class, ChangeInput.class)) {
            assertThrows(IllegalArgumentException.class, () -> inputs.forType(type));
        }
    }

    @Test
    public void plainInputsKeepOntologyInterpretationInsideTheTool() throws Exception {
        var processor = new AgentToolInputProcessor(jsonCodec);
        assertEquals(new Input("Pizza"), processor.process("{\"classIri\":\"Pizza\"}", inputs.forType(Input.class)));
        var schema = new AgentToolInputSchemaGenerator(ToolJsonConfiguration.createJsonMapper()).generateInputSchema(Input.class);
        assertEquals("string", schema.at("/properties/classIri/type").asText());
        assertFalse(schema.at("/properties/classIri").has("format"));
    }
}
