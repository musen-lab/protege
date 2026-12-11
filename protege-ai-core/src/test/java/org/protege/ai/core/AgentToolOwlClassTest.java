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
        var schema = new ObjectMapper().readTree(new AgentToolInputSchemaGenerator(ToolJsonConfiguration.createJsonMapper()).generateInputSchema(Input.class));
        assertEquals("string", schema.at("/properties/classIri/type").asText());
        assertFalse(schema.at("/properties/classIri").has("format"));
    }

    @Test
    public void successCarriesResponseTextWithoutChangingOriginalOwlValues() throws Exception {
        var owlClass = OWLManager.getOWLDataFactory().getOWLClass(IRI.create("https://example.org/Pizza"));
        var data = new Result(owlClass, List.of(owlClass));
        String response = new OwlJsonSerializer().serialize(data.owlClass());
        var result = AgentToolResult.success(response);
        assertEquals("SUCCESS", result.status());
        assertEquals(response, result.message());
        assertSame(owlClass, data.owlClass());
        assertSame(owlClass, data.classes().getFirst());
        assertEquals(owlClass.getIRI().toString(), jsonMapper.readTree(result.message()).at("/value/iri").asText());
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
        String response = new OwlJsonSerializer().serialize(declaration);
        var result = AgentToolResult.success(response);
        var json = new ObjectMapper().readTree(result.message());
        assertEquals("SUCCESS", result.status());
        assertSame(declaration, data.proposedChanges().getFirst());
        assertSame(label, data.proposedChanges().get(1));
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
