package org.protege.ai.kit.tools;

import org.junit.Before;
import org.junit.Test;
import org.protege.ai.api.AgentToolException;
import org.protege.ai.api.ErrorCode;
import org.semanticweb.owlapi.model.*;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

public class AssertedClassHierarchyToolsTest {
    private ToolTestData data;
    private ListParentClassesTool parents;
    private ListChildClassesTool children;

    @Before public void setUp() throws Exception {
        data = new ToolTestData();
        parents = new ListParentClassesTool(() -> data.root, data.codec);
        children = new ListChildClassesTool(() -> data.root, data.codec);
        for (String name : List.of("A", "B", "C", "D", "E", "Isolated")) data.declare(data.root, data.cls(name));
        data.manager.addAxiom(data.root, data.factory.getOWLSubClassOfAxiom(data.cls("A"), data.cls("B")));
        data.manager.addAxiom(data.root, data.factory.getOWLSubClassOfAxiom(data.cls("B"), data.cls("C")));
    }

    private List<String> parentIds(String name) throws Exception {
        return data.read(parents.execute(new ListParentClassesTool.Arguments(data.cls(name).getIRI().toString())))
                .entities().stream().map(EntityResults.Entity::identifier).toList();
    }

    private List<String> childIds(String name) throws Exception {
        return data.read(children.execute(new ListChildClassesTool.Arguments(data.cls(name).getIRI().toString())))
                .entities().stream().map(EntityResults.Entity::identifier).toList();
    }

    @Test
    public void returnsOnlyDirectAssertedNamedEdgesNotTransitiveOrImplicitEdges() throws Exception {
        assertEquals(List.of(data.cls("B").getIRI().toString()), parentIds("A"));
        assertEquals(List.of(data.cls("A").getIRI().toString()), childIds("B"));
        assertEquals(List.of(data.cls("B").getIRI().toString()), childIds("C"));
        assertTrue(parentIds("C").isEmpty());
        assertTrue(parentIds("Isolated").isEmpty());
        assertTrue(childIds("Isolated").isEmpty());
    }

    @Test
    public void ignoresEquivalentClassesRestrictionsIntersectionsAndAnonymousSubclasses() throws Exception {
        var relation = data.factory.getOWLObjectProperty(IRI.create("https://example.org/relation"));
        data.manager.addAxiom(data.root, data.factory.getOWLEquivalentClassesAxiom(data.cls("A"), data.cls("E")));
        data.manager.addAxiom(data.root, data.factory.getOWLEquivalentClassesAxiom(data.cls("A"),
                data.factory.getOWLObjectIntersectionOf(data.cls("B"), data.cls("D"))));
        data.manager.addAxiom(data.root, data.factory.getOWLSubClassOfAxiom(data.cls("A"),
                data.factory.getOWLObjectSomeValuesFrom(relation, data.cls("D"))));
        data.manager.addAxiom(data.root, data.factory.getOWLSubClassOfAxiom(
                data.factory.getOWLObjectSomeValuesFrom(relation, data.cls("D")), data.cls("B")));
        assertEquals(List.of(data.cls("B").getIRI().toString()), parentIds("A"));
        assertEquals(List.of(data.cls("A").getIRI().toString()), childIds("B"));
        assertTrue(childIds("E").isEmpty());
        assertTrue(childIds("D").isEmpty());
    }

    @Test
    public void includesImportsDeduplicatesEdgesAndKeepsSharedLabelsAsSeparateEntities() throws Exception {
        var duplicate = data.factory.getOWLSubClassOfAxiom(data.cls("A"), data.cls("B"));
        data.manager.addAxiom(data.imported, duplicate);
        data.manager.addAxiom(data.imported, duplicate.getAnnotatedAxiom(java.util.Set.of(
                data.factory.getOWLAnnotation(data.factory.getRDFSComment(), data.factory.getOWLLiteral("same edge")))));
        data.manager.addAxiom(data.imported, data.factory.getOWLSubClassOfAxiom(data.cls("A"), data.cls("D")));
        data.label(data.root, data.cls("B"), "shared parent", "en");
        data.label(data.imported, data.cls("D"), "shared parent", "en");
        data.declare(data.root, data.factory.getOWLNamedIndividual(data.cls("B").getIRI()));
        var values = data.read(parents.execute(new ListParentClassesTool.Arguments(data.cls("A").getIRI().toString()))).entities();
        assertEquals(List.of(data.cls("B").getIRI().toString(), data.cls("D").getIRI().toString()),
                values.stream().map(EntityResults.Entity::identifier).toList());
        assertTrue(values.stream().allMatch(value -> value.entityType().equals("Class")));
        assertTrue(values.stream().allMatch(value -> value.labels().getFirst().value().equals("shared parent")));
        assertEquals(List.of(data.cls("A").getIRI().toString()), childIds("D"));
        var outside = data.manager.createOntology(IRI.create("https://example.org/outside"));
        data.manager.addAxiom(outside, data.factory.getOWLSubClassOfAxiom(data.cls("E"), data.cls("D")));
        assertEquals(List.of(data.cls("A").getIRI().toString()), childIds("D"));
    }

    @Test
    public void freshQueriesObserveEditsAndDoNotChangeAnyAxioms() throws Exception {
        assertEquals(1, parentIds("A").size());
        data.manager.addAxiom(data.root, data.factory.getOWLSubClassOfAxiom(data.cls("A"), data.cls("E")));
        var rootBefore = data.root.getAxioms();
        var importedBefore = data.imported.getAxioms();
        assertEquals(List.of(data.cls("B").getIRI().toString(), data.cls("E").getIRI().toString()), parentIds("A"));
        assertEquals(List.of(data.cls("A").getIRI().toString()), childIds("E"));
        assertEquals(rootBefore, data.root.getAxioms());
        assertEquals(importedBefore, data.imported.getAxioms());
    }

    @Test
    public void invalidAndMissingClassIdentifiersHaveDistinctFailures() {
        for (String input : new String[]{null, "", " ", "A", "https://example.org/a b", "https://example.org/%ZZ"}) {
            assertEquals(ErrorCode.INVALID_ARGUMENTS.name(), assertThrows(AgentToolException.class,
                    () -> parents.execute(new ListParentClassesTool.Arguments(input))).getErrorCode());
            assertEquals(ErrorCode.INVALID_ARGUMENTS.name(), assertThrows(AgentToolException.class,
                    () -> children.execute(new ListChildClassesTool.Arguments(input))).getErrorCode());
        }
        var individual = data.factory.getOWLNamedIndividual(IRI.create("https://example.org/OnlyIndividual"));
        data.declare(data.root, individual);
        for (String iri : List.of("https://example.org/Missing", individual.getIRI().toString())) {
            assertEquals(ErrorCode.NOT_FOUND.name(), assertThrows(AgentToolException.class,
                    () -> parents.execute(new ListParentClassesTool.Arguments(iri))).getErrorCode());
            assertEquals(ErrorCode.NOT_FOUND.name(), assertThrows(AgentToolException.class,
                    () -> children.execute(new ListChildClassesTool.Arguments(iri))).getErrorCode());
        }
    }

    @Test
    public void hierarchyToolsResolveCurrentContextOnceAndFailRatherThanHideMissingImports() throws Exception {
        var calls = new AtomicInteger();
        var active = new AtomicReference<>(data.root);
        var dynamic = new ListParentClassesTool(() -> { calls.incrementAndGet(); return active.get(); }, data.codec);
        dynamic.getName(); dynamic.getDescription(); dynamic.getInputType();
        assertEquals(0, calls.get());
        dynamic.execute(new ListParentClassesTool.Arguments(data.cls("A").getIRI().toString()));
        assertEquals(1, calls.get());
        active.set(null);
        assertEquals(ErrorCode.UNAVAILABLE.name(), assertThrows(AgentToolException.class,
                () -> dynamic.execute(new ListParentClassesTool.Arguments(data.cls("A").getIRI().toString()))).getErrorCode());
        data.manager.removeOntology(data.imported);
        assertEquals(ErrorCode.UNAVAILABLE.name(), assertThrows(AgentToolException.class,
                () -> parents.execute(new ListParentClassesTool.Arguments(data.cls("A").getIRI().toString()))).getErrorCode());
        assertEquals(ErrorCode.UNAVAILABLE.name(), assertThrows(AgentToolException.class,
                () -> children.execute(new ListChildClassesTool.Arguments(data.cls("A").getIRI().toString()))).getErrorCode());
    }
}
