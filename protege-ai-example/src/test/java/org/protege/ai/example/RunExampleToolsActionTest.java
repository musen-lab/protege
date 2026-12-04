package org.protege.ai.example;

import org.junit.Test;
import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolDefinition;
import org.protege.ai.api.AgentToolSource;
import org.protege.ai.core.AgentToolJsonService;
import org.semanticweb.owlapi.apibinding.OWLManager;

import java.util.List;

import static org.junit.Assert.*;

public class RunExampleToolsActionTest {

    @Test
    public void runsBothExamplesThroughJsonServiceWithoutChangingPizza() throws Exception {
        var manager = OWLManager.createOWLOntologyManager();
        try (var stream = getClass().getResourceAsStream("/ontologies/pizza.owl")) {
            assertNotNull(stream);
            var pizza = manager.loadOntologyFromOntologyDocument(stream);
            var axioms = pizza.getAxioms();
            var service = new AgentToolJsonService(List.of(
                    source(new OntologyCountsTool(() -> pizza)), source(new ClassReferenceTool())),
                    manager.getOWLDataFactory());
            try {
                var report = RunExampleToolsAction.runExamples(service);
                var expected = new OntologyCountsResult(pizza.getClassesInSignature().size(), pizza.getAxiomCount());
                assertTrue(report, report.contains("example_ontology_counts\nInput JSON: {}\nStatus: SUCCESS"));
                assertTrue(report, report.contains("Java result: " + expected));
                assertTrue(report, report.contains("Result JSON: {\"classCount\":" + expected.classCount()
                        + ",\"axiomCount\":" + expected.axiomCount() + "}"));
                assertTrue(report, report.contains("example_class_reference\nInput JSON: \"https://example.org/Pizza\"\nStatus: SUCCESS"));
                assertTrue(report, report.contains("Java result: <https://example.org/Pizza>"));
                assertTrue(report, report.contains("Result JSON: \"https://example.org/Pizza\""));
                assertEquals(axioms, pizza.getAxioms());
            } finally {
                service.dispose();
            }
        }
    }

    @Test
    public void showsMissingToolFailureAndStillRunsTheOtherExample() {
        var service = new AgentToolJsonService(List.of(source(new ClassReferenceTool())));
        try {
            var report = RunExampleToolsAction.runExamples(service);
            assertTrue(report, report.contains("example_ontology_counts\nInput JSON: {}\nStatus: NO_SUCH_TOOL\nError:"));
            assertTrue(report, report.contains("example_class_reference\nInput JSON: \"https://example.org/Pizza\"\nStatus: SUCCESS"));
        } finally {
            service.dispose();
        }
    }

    private static <I, O> AgentToolSource<I, O> source(AgentTool<I, O> tool) {
        return new AgentToolSource<>() {
            public String getId() { return tool.getName(); }
            public AgentToolDefinition<I, O> getDefinition() { return tool.getDefinition(); }
            public AgentTool<I, O> newInstance() { return tool; }
        };
    }
}
