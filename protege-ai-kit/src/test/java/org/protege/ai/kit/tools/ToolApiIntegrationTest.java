package org.protege.ai.kit.tools;

import org.junit.Before;
import org.junit.Test;
import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolFactory;
import org.protege.ai.core.AgentToolInputContractFactory;
import org.protege.ai.core.AgentToolInputProcessor;
import org.protege.ai.core.InvalidToolArgumentsException;
import org.protege.ai.core.ToolJsonConfiguration;
import org.protege.editor.owl.OWLEditorKit;
import org.protege.editor.owl.model.OWLModelManager;
import org.w3c.dom.Element;

import javax.xml.parsers.DocumentBuilderFactory;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class ToolApiIntegrationTest {
    private ToolTestData data;

    @Before public void setUp() throws Exception {
        data = new ToolTestData();
        data.declare(data.root, data.cls("A"));
        data.declare(data.root, data.cls("B"));
        data.label(data.root, data.cls("A"), "common", "en");
        data.manager.addAxiom(data.root, data.factory.getOWLSubClassOfAxiom(data.cls("A"), data.cls("B")));
    }

    @Test
    public void allThreeToolsUsePublicInputContractsAndPlainStructuredOutput() throws Exception {
        exercise(new FindEntitiesTool(() -> data.root, data.codec));
        exercise(new ListParentClassesTool(() -> data.root, data.codec));
        exercise(new ListChildClassesTool(() -> data.root, data.codec));
    }

    private <I extends Record> void exercise(AgentTool<I> tool) throws Exception {
        var mapper = ToolJsonConfiguration.createJsonMapper();
        var contract = new AgentToolInputContractFactory(mapper).forType(tool.getInputType());
        var processor = new AgentToolInputProcessor(data.codec);
        var schema = contract.getInputSchema();
        assertEquals("object", schema.path("type").asText());
        assertFalse(schema.has("$schema"));
        assertEquals(1, schema.path("required").size());
        String property = schema.path("required").get(0).asText();
        assertEquals("string", schema.path("properties").path(property).path("type").asText());
        assertFalse(schema.path("properties").path(property).has("default"));
        String value = tool instanceof FindEntitiesTool ? "common"
                : data.cls(tool instanceof ListParentClassesTool ? "A" : "B").getIRI().toString();
        String input = mapper.createObjectNode().put(property, value).toString();
        var output = data.read(tool.execute(processor.process(input, contract)));
        assertEquals(1, output.entities().size());
        var entity = output.entities().getFirst();
        assertEquals("Class", entity.entityType());
        assertTrue(entity.identifier().startsWith("https://example.org/"));
        assertEquals(output, data.codec.deserialize(data.codec.serialize(output), EntityResults.class));
        for (String invalid : List.of("{}", mapper.createObjectNode().putNull(property).toString(),
                mapper.createObjectNode().put(property, 42).toString(),
                mapper.createObjectNode().put(property, value).put("unknown", true).toString())) {
            assertThrows(invalid, InvalidToolArgumentsException.class, () -> processor.process(invalid, contract));
        }
        assertEquals(schema, contract.getInputSchema());
    }

    @Test
    public void descriptorFactoriesReceiveWindowContextWithoutCapturingTheActiveOntology() throws Exception {
        var current = new AtomicReference<>(data.root);
        var model = mock(OWLModelManager.class);
        when(model.getActiveOntology()).thenAnswer(call -> current.get());
        var kit = mock(OWLEditorKit.class);
        when(kit.getOWLModelManager()).thenReturn(model);
        var parser = DocumentBuilderFactory.newInstance();
        parser.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        var names = new HashSet<String>();
        try (var stream = getClass().getResourceAsStream("/plugin.xml")) {
            assertNotNull(stream);
            var document = parser.newDocumentBuilder().parse(stream);
            var extensions = document.getElementsByTagName("extension");
            assertEquals(5, extensions.getLength());
            for (int i = 0; i < extensions.getLength(); i++) {
                var extension = (Element) extensions.item(i);
                if (!"org.protege.ai.core.AgentTool".equals(extension.getAttribute("point"))) continue;
                var contribution = (Element) extension.getElementsByTagName("class").item(0);
                var factory = (AgentToolFactory<?>) Class.forName(contribution.getAttribute("value")).getDeclaredConstructor().newInstance();
                var tool = factory.createTool(kit);
                assertFalse(tool.getDescription().isBlank());
                assertTrue(names.add(tool.getName()));
                assertNotSame(tool, factory.createTool(kit));
                verify(model, never()).getActiveOntology();
                exercise(tool);
                clearInvocations(model);
                tool.dispose();
            }
        }
        assertEquals(Set.of("findEntities", "listParentClasses", "listChildClasses"), names);
        var find = new FindEntitiesToolFactory().createTool(kit);
        current.set(data.manager.createOntology(org.semanticweb.owlapi.model.IRI.create("https://example.org/new-window-active")));
        var output = find.execute(new FindEntitiesTool.Arguments("common"));
        assertTrue(data.read(output).entities().isEmpty());
        assertTrue(data.manager.contains(data.root.getOntologyID()));
    }

    @Test
    public void missingConstructorDependenciesFailImmediately() {
        assertThrows(NullPointerException.class, () -> new FindEntitiesTool(null, data.codec));
        assertThrows(NullPointerException.class, () -> new ListParentClassesTool(null, data.codec));
        assertThrows(NullPointerException.class, () -> new ListChildClassesTool(null, data.codec));
        assertThrows(NullPointerException.class, () -> new FindEntitiesTool(() -> data.root, null));
        assertThrows(NullPointerException.class, () -> new ListParentClassesTool(() -> data.root, null));
        assertThrows(NullPointerException.class, () -> new ListChildClassesTool(() -> data.root, null));
    }
}
