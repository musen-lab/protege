package org.protege.ai.core;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;
import org.protege.ai.api.AgentToolResult;
import org.protege.ai.api.ToolNullable;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.*;

import java.util.List;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class AgentToolOwlClassTest {
    private final ObjectMapper jsonMapper = ToolJsonConfiguration.createJsonMapper();
    private final ToolJsonCodec jsonCodec = new ToolJsonCodec(jsonMapper.reader(), jsonMapper.writer());
    private final AgentToolInputContract.Factory inputs = new AgentToolInputContract.Factory(jsonMapper);
    public record Input(String classIri) {}
    public record Result(@JsonProperty("entity") OWLClass owlClass, List<OWLClass> classes) {}
    public record OwlInput(OWLClass owlClass) {}
    public record OwlListInput(List<List<OWLClassExpression>> classes) {}
    public record OwlArrayInput(OWLClass[] classes) {}
    public record NullableOwlInput(@ToolNullable OWLClass owlClass) {}
    public record ChangeInput(List<OWLOntologyChange> changes) {}
    public record ChangeResult(String entityIri, List<OWLOntologyChange> proposedChanges) {}

    @Test
    public void rejectsOwlInputsAtEveryDeclaredLevel() {
        var generator = new AgentToolInputSchemaGenerator(ToolJsonConfiguration.createJsonMapper());
        for (Class<?> type : List.of(OWLClass.class, OWLOntologyChange.class, OwlInput.class,
                OwlListInput.class, OwlArrayInput.class, NullableOwlInput.class, ChangeInput.class)) {
            assertThrows(type.getName(), IllegalArgumentException.class, () -> generator.generateInputSchema(type));
        }
        for (Class<? extends Record> type : List.<Class<? extends Record>>of(OwlInput.class, OwlListInput.class,
                OwlArrayInput.class, NullableOwlInput.class, ChangeInput.class)) {
            assertThrows(IllegalArgumentException.class, () -> inputs.forType(type));
        }
    }

    @Test
    public void plainInputsKeepOntologyInterpretationInsideTheTool() throws Exception {
        var processor = new AgentToolInputProcessor(jsonCodec);
        assertEquals(new Input("Pizza"), processor.process("{\"classIri\":\"Pizza\"}", inputs.forType(Input.class)));
        var schema = new ObjectMapper().readTree(new AgentToolInputSchemaGenerator(ToolJsonConfiguration.createJsonMapper()).generateInputSchema(Input.class));
        assertEquals("string", schema.at("/properties/classIri/type").asText());
        assertFalse(schema.at("/properties/classIri").has("format"));
    }

    @Test
    public void successRecordDataRetainsOriginalOwlValues() {
        var owlClass = OWLManager.getOWLDataFactory().getOWLClass(IRI.create("https://example.org/Pizza"));
        var data = new Result(owlClass, List.of(owlClass));
        var result = AgentToolResult.success(data);
        assertSame(data, result.payload());
        assertSame(owlClass, result.payload().owlClass());
        assertSame(owlClass, result.payload().classes().getFirst());
    }

    @Test
    public void proposedChangesRemainTypedAndAreNotAppliedBySerialization() throws Exception {
        var manager = OWLManager.createOWLOntologyManager();
        var ontology = manager.createOntology(IRI.create("https://example.org/ontology"));
        var factory = manager.getOWLDataFactory();
        var iri = IRI.create("https://example.org/Pizza");
        var declaration = new AddAxiom(ontology, factory.getOWLDeclarationAxiom(factory.getOWLClass(iri)));
        var label = new AddAxiom(ontology,
                factory.getOWLAnnotationAssertionAxiom(factory.getRDFSLabel(), iri, factory.getOWLLiteral("Pizza")));
        var data = new ChangeResult(iri.toString(), List.of(declaration, label));
        var result = AgentToolResult.success(data);
        var json = new ObjectMapper().readTree(new OwlJsonSerializer().serialize(declaration));
        assertSame(data, result.payload());
        assertSame(declaration, result.payload().proposedChanges().getFirst());
        assertEquals("AddAxiom", json.at("/value/type").asText());
        assertEquals("OWLDeclarationAxiom", json.at("/value/data/axiom/type").asText());
        assertEquals(0, ontology.getAxiomCount());
    }

    @Test
    public void standaloneSerializerHandlesOwlExpressionsExplicitly() throws Exception {
        var factory = OWLManager.getOWLDataFactory();
        var expression = factory.getOWLObjectSomeValuesFrom(factory.getOWLObjectProperty(IRI.create("urn:test:p")),
                factory.getOWLClass(IRI.create("urn:test:Pizza")));
        var serializer = new OwlJsonSerializer();
        assertEquals("OWLObjectSomeValuesFrom", new ObjectMapper().readTree(serializer.serialize(expression)).at("/value/type").asText());
        assertThrows(IllegalArgumentException.class, () -> serializer.serialize(mock(OWLOntologyChange.class)));
    }
}
