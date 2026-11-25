package org.protege.ai.core;

import org.eclipse.core.runtime.IExtension;
import org.junit.Test;
import org.protege.ai.core.query.ClassHierarchyTool;
import org.protege.ai.core.query.SearchEntitiesTool;
import org.protege.editor.core.Disposable;
import org.protege.editor.owl.OWLEditorKit;
import org.protege.editor.owl.model.OWLModelManager;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.IRI;

import javax.xml.parsers.DocumentBuilderFactory;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Loads the factories declared in the shipped plugin.xml without opening a desktop window. */
public class OntologyQueryPluginTest {

    @Test
    public void shippedExtensionsLoadTheirSchemasAndFollowTheirOwnWindows() throws Exception {
        var parser = DocumentBuilderFactory.newInstance();
        parser.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        var extensions = new ArrayList<IExtension>();
        try (var xml = getClass().getResourceAsStream("/plugin.xml")) {
            assertNotNull(xml);
            var declarations = parser.newDocumentBuilder().parse(xml).getElementsByTagName("extension");
            for (int i = 0; i < declarations.getLength(); i++) {
                var extension = (org.w3c.dom.Element) declarations.item(i);
                if (extension.getAttribute("point").equals("org.protege.ai.core.AgentTool")) {
                    var factory = (org.w3c.dom.Element) extension.getElementsByTagName("class").item(0);
                    extensions.add(TestPluginRuntime.extension(extension.getAttribute("id"), factory.getAttribute("value")));
                }
            }
        }
        assertEquals(4, extensions.size());
        var owlManager = OWLManager.createOWLOntologyManager();
        var firstOntology = owlManager.createOntology(IRI.create("urn:first"));
        var secondOntology = owlManager.createOntology(IRI.create("urn:second"));
        var df = owlManager.getOWLDataFactory();
        owlManager.addAxiom(firstOntology, df.getOWLSubClassOfAxiom(df.getOWLClass(IRI.create("urn:Child")),
                df.getOWLClass(IRI.create("urn:Parent"))));
        var firstModel = mock(OWLModelManager.class);
        var secondModel = mock(OWLModelManager.class);
        when(firstModel.getOWLDataFactory()).thenReturn(df);
        when(secondModel.getOWLDataFactory()).thenReturn(df);
        when(firstModel.getActiveOntology()).thenAnswer(call -> {
            assertTrue(javax.swing.SwingUtilities.isEventDispatchThread());
            return firstOntology;
        });
        when(secondModel.getActiveOntology()).thenAnswer(call -> {
            assertTrue(javax.swing.SwingUtilities.isEventDispatchThread());
            return secondOntology;
        });

        try (var runtime = new TestPluginRuntime(extensions.toArray(IExtension[]::new))) {
            var first = AgentToolRegistry.getRegistry(window(firstModel));
            var second = AgentToolRegistry.getRegistry(window(secondModel));
            try {
                verify(firstModel, never()).getActiveOntology();
                verify(secondModel, never()).getActiveOntology();
                assertEquals(Set.of("search_entities", "get_class_hierarchy", "get_annotations", "get_entity_axioms"),
                        first.listTools().stream().map(d -> d.name()).collect(Collectors.toSet()));
                for (var definition : first.listTools()) {
                    assertTrue(first.findSchemas(definition.name()).isPresent());
                }
                var query = "{\"classIri\":\"urn:Child\",\"direction\":\"PARENTS\"}";
                var result = first.execute("get_class_hierarchy", query);
                assertTrue(result.content(), result.isSuccess());
                var value = (ClassHierarchyTool.Result) ((org.protege.ai.api.AgentToolResult.Success<?>) result).value();
                assertEquals("urn:Parent", value.classes().getFirst().iri());
                assertTrue(second.execute("get_class_hierarchy", query).content().contains("\"classes\":[]"));
                doAnswer(call -> {
                    assertTrue(javax.swing.SwingUtilities.isEventDispatchThread());
                    return secondOntology;
                }).when(firstModel).getActiveOntology();
                var search = first.execute("search_entities", "{\"query\":\"Child\"}");
                assertTrue(search.isSuccess());
                assertTrue(((SearchEntitiesTool.Result) ((org.protege.ai.api.AgentToolResult.Success<?>) search).value()).entities().isEmpty());
            } finally {
                first.dispose();
                second.dispose();
            }
        }
    }

    private OWLEditorKit window(OWLModelManager model) {
        var kit = mock(OWLEditorKit.class);
        when(kit.getOWLModelManager()).thenReturn(model);
        Map<Object, Disposable> objects = new HashMap<>();
        when(kit.get(any())).thenAnswer(call -> objects.get(call.getArgument(0)));
        doAnswer(call -> {
            objects.put(call.getArgument(0), call.getArgument(1));
            return null;
        }).when(kit).put(any(), any());
        return kit;
    }
}
