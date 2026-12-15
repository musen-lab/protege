package org.protege.ai.kit.tools;

import org.junit.Before;
import org.junit.Test;
import org.protege.ai.api.AgentToolException;
import org.protege.ai.api.ErrorCode;
import org.semanticweb.owlapi.model.*;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static org.junit.Assert.*;

public class FindEntitiesToolTest {
    private ToolTestData data;
    private FindEntitiesTool tool;

    @Before public void setUp() throws Exception {
        data = new ToolTestData();
        tool = new FindEntitiesTool(() -> data.root, data.codec);
    }

    @Test
    public void sharedLabelsKeepAllDistinctIrisAndPunnedEntityTypes() throws Exception {
        var a = data.cls("A");
        var b = data.cls("B");
        var individualA = data.factory.getOWLNamedIndividual(a.getIRI());
        data.declare(data.root, a);
        data.declare(data.root, individualA);
        data.declare(data.imported, b);
        data.label(data.root, a, "Shared label", "en");
        data.label(data.imported, b, "Shared label", "en");
        var result = data.read(tool.execute(new FindEntitiesTool.Arguments("sHaReD")));
        assertEquals(3, result.entities().size());
        assertEquals(List.of(a.getIRI().toString(), a.getIRI().toString(), b.getIRI().toString()),
                result.entities().stream().map(EntityResults.Entity::identifier).toList());
        assertEquals(List.of("Class", "NamedIndividual", "Class"),
                result.entities().stream().map(EntityResults.Entity::entityType).toList());
        assertEquals(tool.execute(new FindEntitiesTool.Arguments("shared")), tool.execute(new FindEntitiesTool.Arguments("shared")));
    }

    @Test
    public void returnsAllLiteralLabelsAcrossImportsWithLanguageDatatypeAndStableOrdering() throws Exception {
        var entity = data.cls("A");
        data.declare(data.root, entity);
        data.label(data.root, entity, "Zulu", "");
        data.label(data.root, entity, "Alpha", "en");
        data.label(data.imported, entity, "Alpha", "fr");
        data.label(data.imported, entity, "Alpha", "en");
        data.manager.addAxiom(data.root, data.factory.getOWLAnnotationAssertionAxiom(data.factory.getRDFSLabel(),
                entity.getIRI(), IRI.create("https://example.org/not-a-literal")));
        var labels = data.read(tool.execute(new FindEntitiesTool.Arguments("Zulu"))).entities().getFirst().labels();
        assertEquals(List.of("Alpha", "Alpha", "Zulu"), labels.stream().map(EntityResults.Label::value).toList());
        assertEquals(List.of("en", "fr", ""), labels.stream().map(EntityResults.Label::language).toList());
        assertEquals(data.factory.getOWLLiteral("Alpha", "en").getDatatype().getIRI().toString(), labels.getFirst().datatype());
        assertEquals(data.factory.getOWLLiteral("Zulu").getDatatype().getIRI().toString(), labels.get(2).datatype());
        assertThrows(UnsupportedOperationException.class, labels::clear);
    }

    @Test
    public void searchesFullShortAndOboIdentifiersAndIncludesUnlabelledEntitiesOfEveryType() throws Exception {
        var iri = IRI.create("http://purl.obolibrary.org/obo/GO_0008150");
        List<OWLEntity> entities = List.of(data.factory.getOWLClass(iri),
                data.factory.getOWLObjectProperty(IRI.create("https://example.org/UnlabelledObjectProperty")),
                data.factory.getOWLDataProperty(IRI.create("https://example.org/UnlabelledDataProperty")),
                data.factory.getOWLNamedIndividual(IRI.create("https://example.org/UnlabelledIndividual")),
                data.factory.getOWLAnnotationProperty(IRI.create("https://example.org/UnlabelledAnnotationProperty")),
                data.factory.getOWLDatatype(IRI.create("https://example.org/UnlabelledDatatype")));
        entities.forEach(entity -> data.declare(data.root, entity));
        for (String query : List.of(iri.toString(), "GO_0008150", "go:0008150")) {
            var found = data.read(tool.execute(new FindEntitiesTool.Arguments(query))).entities();
            assertEquals(1, found.size());
            assertEquals(iri.toString(), found.getFirst().identifier());
            assertEquals("Class", found.getFirst().entityType());
            assertTrue(found.getFirst().labels().isEmpty());
        }
        var found = data.read(tool.execute(new FindEntitiesTool.Arguments(" Unlabelled "))).entities();
        assertEquals(Set.of("ObjectProperty", "DataProperty", "NamedIndividual", "AnnotationProperty", "Datatype"),
                found.stream().map(EntityResults.Entity::entityType).collect(Collectors.toSet()));
        assertTrue(found.stream().allMatch(entity -> entity.labels().isEmpty()));
    }

    @Test
    public void usesLoadedTransitiveImportsNotEveryOpenOntologyAndFailsForMissingImports() throws Exception {
        var indirect = data.manager.createOntology(IRI.create("https://example.org/indirect"));
        data.manager.applyChange(new AddImport(data.imported, data.factory.getOWLImportsDeclaration(IRI.create("https://example.org/indirect"))));
        var inScope = data.cls("Included");
        data.declare(indirect, inScope);
        data.label(indirect, inScope, "scope-match", "en");
        var unrelated = data.manager.createOntology(IRI.create("https://example.org/unrelated"));
        var outside = data.cls("Excluded");
        data.declare(unrelated, outside);
        data.label(unrelated, outside, "scope-match", "en");
        assertEquals(List.of(inScope.getIRI().toString()), data.read(tool.execute(new FindEntitiesTool.Arguments("scope-match")))
                .entities().stream().map(EntityResults.Entity::identifier).toList());
        data.manager.removeOntology(indirect);
        var error = assertThrows(AgentToolException.class, () -> tool.execute(new FindEntitiesTool.Arguments("scope-match")));
        assertEquals(ErrorCode.UNAVAILABLE.name(), error.getErrorCode());
    }

    @Test
    public void activeOntologyIsResolvedOncePerCallAndMetadataNeverResolvesIt() throws Exception {
        var current = new AtomicReference<>(data.root);
        var calls = new AtomicInteger();
        var dynamic = new FindEntitiesTool(() -> { calls.incrementAndGet(); return current.get(); }, data.codec);
        dynamic.getName(); dynamic.getDescription(); dynamic.getInputType();
        assertEquals(0, calls.get());
        data.declare(data.root, data.cls("OnlyFirst"));
        assertEquals(1, data.read(dynamic.execute(new FindEntitiesTool.Arguments("OnlyFirst"))).entities().size());
        assertEquals(1, calls.get());
        current.set(data.manager.createOntology(IRI.create("https://example.org/other")));
        assertTrue(data.read(dynamic.execute(new FindEntitiesTool.Arguments("OnlyFirst"))).entities().isEmpty());
        assertEquals(2, calls.get());
    }

    @Test
    public void returnsEveryMatchWithoutTruncationAndDoesNotMutateOntologies() throws Exception {
        for (int i = 0; i < 137; i++) {
            var entity = data.cls("Entity" + i);
            data.declare(data.root, entity);
            data.label(data.root, entity, "common label", "en");
        }
        var before = data.root.getAxioms();
        var result = data.read(tool.execute(new FindEntitiesTool.Arguments("common label")));
        assertEquals(137, result.entities().size());
        assertEquals(before, data.root.getAxioms());
        assertThrows(UnsupportedOperationException.class, result.entities()::clear);
        assertTrue(data.read(tool.execute(new FindEntitiesTool.Arguments("no-match"))).entities().isEmpty());
        assertTrue(data.read(tool.execute(new FindEntitiesTool.Arguments("*"))).entities().isEmpty());
    }

    @Test
    public void invalidQueriesAndMissingContextReportCodedFailures() {
        for (String query : new String[]{null, "", "   "}) {
            var error = assertThrows(AgentToolException.class, () -> tool.execute(new FindEntitiesTool.Arguments(query)));
            assertEquals(ErrorCode.INVALID_ARGUMENTS.name(), error.getErrorCode());
        }
        var unavailable = new FindEntitiesTool(() -> null, data.codec);
        assertEquals(ErrorCode.UNAVAILABLE.name(), assertThrows(AgentToolException.class,
                () -> unavailable.execute(new FindEntitiesTool.Arguments("label"))).getErrorCode());
    }
}
