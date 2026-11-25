package org.protege.ai.core.query;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.protege.ai.api.*;
import org.protege.ai.core.AgentToolJsonService;
import org.protege.ai.core.AgentToolRegistry;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.io.StringDocumentSource;
import org.semanticweb.owlapi.model.*;

import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;
import static org.protege.ai.api.ToolStatus.*;
import static org.protege.ai.core.query.QueryResults.*;

/** Checks asserted answers and import scope through the Java registry and JSON service. */
public class OntologyQueryToolsTest {

    private static final String PIZZA = "http://example.invalid/ontologies/pizza/2005/10/18/pizza.owl#";
    private static final String NS = "urn:query-test:";
    private OWLOntologyManager manager;
    private OWLDataFactory df;
    private OWLOntology root;
    private OWLOntology imported;
    private AtomicReference<OWLOntology> active;
    private AgentToolRegistry registry;
    private AgentToolJsonService jsonTools;

    @Before
    public void setUp() throws Exception {
        manager = OWLManager.createOWLOntologyManager();
        df = manager.getOWLDataFactory();
        root = manager.createOntology(new OWLOntologyID(java.util.Optional.of(IRI.create(NS + "root")),
                java.util.Optional.of(IRI.create(NS + "version1"))));
        imported = manager.createOntology(IRI.create(NS + "imported"));
        manager.applyChange(new AddImport(root, df.getOWLImportsDeclaration(IRI.create(NS + "imported"))));
        active = new AtomicReference<>(root);
        jsonTools = new AgentToolJsonService(List.of(
                source(new SearchEntitiesTool(active::get)), source(new ClassHierarchyTool(active::get)),
                source(new GetAnnotationsTool(active::get)), source(new GetEntityAxiomsTool(active::get))));
        registry = jsonTools.registry();
        assertEquals(4, registry.listTools().size());
    }

    @After
    public void tearDown() {
        jsonTools.dispose();
    }

    private <I, O> AgentToolSource<I, O> source(AgentTool<I, O> tool) {
        return new AgentToolSource<>() {
            public String getId() { return "test." + tool.getName(); }
            public AgentToolDefinition<I, O> getDefinition() { return tool.getDefinition(); }
            public AgentTool<I, O> newInstance() { return tool; }
        };
    }

    private <T> T call(String name, String json, Class<T> type) {
        var result = jsonTools.execute(name, json);
        assertEquals(result.content(), SUCCESS, result.status());
        return type.cast(((AgentToolResult.Success<?>) result).value());
    }

    private OWLClass cls(String name) {
        return df.getOWLClass(IRI.create(NS + name));
    }

    private void add(OWLOntology ontology, OWLAxiom axiom) {
        manager.addAxiom(ontology, axiom);
    }

    private void label(OWLOntology ontology, String name, String label, String language) {
        add(ontology, df.getOWLAnnotationAssertionAxiom(df.getRDFSLabel(), cls(name).getIRI(),
                df.getOWLLiteral(label, language)));
    }

    private ClassHierarchyTool.Result hierarchy(String iri, String direction, boolean imports) {
        return call("get_class_hierarchy", "{\"classIri\":\"" + iri + "\",\"direction\":\"" + direction
                + "\",\"includeImports\":" + imports + "}", ClassHierarchyTool.Result.class);
    }

    private List<String> iris(List<Entity> entities) {
        return entities.stream().map(Entity::iri).toList();
    }

    private record Invocation(String name, Object arguments, String json) {
    }

    @Test
    public void javaAndJsonCallsReturnTheSameAnswersForEveryTool() {
        add(root, df.getOWLSubClassOfAxiom(cls("A"), cls("B")));
        label(root, "A", "Example", "en");
        var calls = List.of(
                new Invocation("search_entities", new SearchEntitiesTool.Arguments("Example", List.of(),
                        SearchEntitiesTool.MatchMode.EXACT, false, 100),
                        "{\"query\":\"Example\",\"matchMode\":\"EXACT\"}"),
                new Invocation("get_class_hierarchy", new ClassHierarchyTool.Arguments(cls("A"),
                        ClassHierarchyTool.Direction.PARENTS, false, 100),
                        "{\"classIri\":\"" + NS + "A\",\"direction\":\"PARENTS\"}"),
                new Invocation("get_class_hierarchy", new ClassHierarchyTool.Arguments(cls("B"),
                        ClassHierarchyTool.Direction.CHILDREN, false, 100),
                        "{\"classIri\":\"" + NS + "B\",\"direction\":\"CHILDREN\"}"),
                new Invocation("get_annotations", new GetAnnotationsTool.Arguments(NS + "A", List.of(), false, 100),
                        "{\"entityIri\":\"" + NS + "A\"}"),
                new Invocation("get_entity_axioms", new GetEntityAxiomsTool.Arguments(NS + "A", false, 100),
                        "{\"entityIri\":\"" + NS + "A\"}"));
        for (var invocation : calls) {
            var javaResult = registry.execute(invocation.name(), invocation.arguments());
            var jsonResult = jsonTools.execute(invocation.name(), invocation.json());
            assertEquals(invocation.name(), SUCCESS, javaResult.status());
            assertEquals(invocation.name(), SUCCESS, jsonResult.status());
            assertEquals(((AgentToolResult.Success<?>) jsonResult).value(),
                    ((ToolExecutionResult.Success<?>) javaResult).value());
        }
    }

    @Test
    public void javaCallsReportInvalidArgumentsWithoutRelyingOnJsonValidation() {
        assertJavaArgumentError("search_entities", new SearchEntitiesTool.Arguments(null, List.of(),
                SearchEntitiesTool.MatchMode.EXACT, false, 100), "/query");
        assertJavaArgumentError("search_entities", new SearchEntitiesTool.Arguments("A", List.of(), null, false, 100),
                "/matchMode");
        assertJavaArgumentError("get_class_hierarchy", new ClassHierarchyTool.Arguments(null,
                ClassHierarchyTool.Direction.PARENTS, false, 100), "/classIri");
        assertJavaArgumentError("get_class_hierarchy", new ClassHierarchyTool.Arguments(cls("A"), null, false, 100),
                "/direction");
        assertJavaArgumentError("get_class_hierarchy", new ClassHierarchyTool.Arguments(df.getOWLClass(IRI.create("relative")),
                ClassHierarchyTool.Direction.PARENTS, false, 100), "/classIri");
        assertJavaArgumentError("get_annotations", new GetAnnotationsTool.Arguments("relative", List.of(), false, 100),
                "/entityIri");
        assertJavaArgumentError("get_entity_axioms", new GetEntityAxiomsTool.Arguments(NS + "A", false, 0), "/limit");
        var javaFailure = (ToolFailure) registry.execute("get_entity_axioms",
                new GetEntityAxiomsTool.Arguments("relative", false, 100));
        var jsonFailure = (ToolFailure) jsonTools.execute("get_entity_axioms", "{\"entityIri\":\"relative\"}");
        assertEquals(javaFailure, jsonFailure);
        assertEquals(INVALID_INPUT, registry.execute("get_entity_axioms", "{\"entityIri\":\"urn:A\"}").status());
    }

    private void assertJavaArgumentError(String name, Object arguments, String field) {
        var failure = (ToolFailure) registry.execute(name, arguments);
        assertEquals(TOOL_ERROR, failure.status());
        assertEquals("INVALID_ARGUMENT", failure.code());
        assertEquals(field, failure.details().getFirst().field());
    }

    @Test
    public void pizzaSearchReturnsKnownIdentifierTypeAndPortugueseLabel() throws Exception {
        try (var stream = getClass().getResourceAsStream("/ontologies/pizza.owl")) {
            assertNotNull(stream);
            active.set(manager.loadOntologyFromOntologyDocument(stream));
        }
        var result = call("search_entities", "{\"query\":\"PizzaComUmNome\",\"matchMode\":\"EXACT\"}",
                SearchEntitiesTool.Result.class);
        assertEquals(List.of(PIZZA + "NamedPizza"), iris(result.entities()));
        assertEquals(EntityKind.CLASS, result.entities().getFirst().type());
        assertEquals("pt", result.entities().getFirst().labels().getFirst().language());
        assertEquals("ASSERTED", result.scope().semantics());
        assertFalse(result.scope().includeImports());
        assertFalse(result.truncated());
        var byIri = call("search_entities", "{\"query\":\"" + PIZZA + "NamedPizza\",\"matchMode\":\"EXACT\"}",
                SearchEntitiesTool.Result.class);
        assertEquals(result.entities(), byIri.entities());
    }

    @Test
    public void pizzaParentsAndChildrenUseRecordedNamedEdgesOnly() throws Exception {
        try (var stream = getClass().getResourceAsStream("/ontologies/pizza.owl")) {
            active.set(manager.loadOntologyFromOntologyDocument(stream));
        }
        assertEquals(List.of(PIZZA + "NamedPizza"), iris(hierarchy(PIZZA + "Margherita", "PARENTS", false).classes()));
        assertTrue(iris(hierarchy(PIZZA + "NamedPizza", "CHILDREN", false).classes()).contains(PIZZA + "Margherita"));
        // CheeseyPizza has an equivalent intersection, but no explicit named SubClassOf parent.
        assertTrue(hierarchy(PIZZA + "CheeseyPizza", "PARENTS", false).classes().isEmpty());
        assertTrue(hierarchy(PIZZA + "Margherita", "CHILDREN", false).classes().isEmpty());
    }

    @Test
    public void pizzaAnnotationsKeepKnownDefinitionAndLanguage() throws Exception {
        try (var stream = getClass().getResourceAsStream("/ontologies/pizza.owl")) {
            active.set(manager.loadOntologyFromOntologyDocument(stream));
        }
        var result = call("get_annotations", "{\"entityIri\":\"" + PIZZA + "CheeseyPizza\"}",
                GetAnnotationsTool.Result.class);
        assertTrue(result.annotations().stream().anyMatch(a -> a.propertyIri().equals(df.getRDFSComment().getIRI().toString())
                && a.value().value().equals("Any pizza that has at least 1 cheese topping.")
                && a.value().language().equals("en")));
        assertTrue(result.annotations().stream().anyMatch(a -> a.value().value().equals("PizzaComQueijo")
                && a.value().language().equals("pt")));
    }

    @Test
    public void pizzaAxiomsKeepDefinitionsRestrictionsAndSourceAndCanBeReadBack() throws Exception {
        OWLOntology pizza;
        try (var stream = getClass().getResourceAsStream("/ontologies/pizza.owl")) {
            pizza = manager.loadOntologyFromOntologyDocument(stream);
        }
        active.set(pizza);
        var result = call("get_entity_axioms", "{\"entityIri\":\"" + PIZZA + "CheeseyPizza\"}",
                GetEntityAxiomsTool.Result.class);
        var expected = "EquivalentClasses(<" + PIZZA + "CheeseyPizza> ObjectIntersectionOf(<" + PIZZA
                + "Pizza> ObjectSomeValuesFrom(<" + PIZZA + "hasTopping> <" + PIZZA + "CheeseTopping>)))";
        assertTrue(result.axioms().stream().anyMatch(a -> a.functionalSyntax().equals(expected)));
        assertTrue(result.axioms().stream().allMatch(a -> a.source().ontologyIri().equals(
                "http://example.invalid/ontologies/pizza/2005/10/18/pizza.owl")));
        assertTrue(result.axioms().stream().anyMatch(a -> a.type().equals("AnnotationAssertion")
                && a.functionalSyntax().contains("<http://www.w3.org/2000/01/rdf-schema#label>")));
        String text = result.axioms().stream().map(Axiom::functionalSyntax).collect(java.util.stream.Collectors.joining("\n"));
        var roundTrip = OWLManager.createOWLOntologyManager().loadOntologyFromOntologyDocument(
                new StringDocumentSource("Ontology(\n" + text + "\n)"));
        assertTrue(roundTrip.containsAxiom(df.getOWLEquivalentClassesAxiom(
                df.getOWLClass(IRI.create(PIZZA + "CheeseyPizza")), df.getOWLObjectIntersectionOf(
                        df.getOWLClass(IRI.create(PIZZA + "Pizza")), df.getOWLObjectSomeValuesFrom(
                                df.getOWLObjectProperty(IRI.create(PIZZA + "hasTopping")),
                                df.getOWLClass(IRI.create(PIZZA + "CheeseTopping")))))));
    }

    @Test
    public void searchPreservesSharedLabelsAndPunnedTypesAndFindsSynonyms() {
        for (String name : List.of("A", "B")) {
            add(root, df.getOWLDeclarationAxiom(cls(name)));
            label(root, name, "Shared label", "en");
        }
        add(root, df.getOWLDeclarationAxiom(df.getOWLNamedIndividual(cls("A").getIRI())));
        var synonym = df.getOWLAnnotationProperty(IRI.create("http://www.geneontology.org/formats/oboInOwl#hasExactSynonym"));
        add(root, df.getOWLAnnotationAssertionAxiom(synonym, cls("B").getIRI(), df.getOWLLiteral("Alternate name")));
        var result = call("search_entities", "{\"query\":\"SHARED LABEL\",\"matchMode\":\"EXACT\"}", SearchEntitiesTool.Result.class);
        assertEquals(List.of(NS + "A", NS + "A", NS + "B"), iris(result.entities()));
        assertEquals(List.of(EntityKind.CLASS, EntityKind.NAMED_INDIVIDUAL, EntityKind.CLASS),
                result.entities().stream().map(Entity::type).toList());
        assertEquals(List.of(NS + "B"), iris(call("search_entities", "{\"query\":\"alternate\"}",
                SearchEntitiesTool.Result.class).entities()));
        var filtered = call("search_entities", "{\"query\":\"Shared label\",\"entityTypes\":[\"NAMED_INDIVIDUAL\"]}",
                SearchEntitiesTool.Result.class);
        assertEquals(List.of(NS + "A"), iris(filtered.entities()));
    }

    @Test
    public void importsAreOptInForEveryToolAndRetainSources() {
        add(root, df.getOWLSubClassOfAxiom(cls("A"), cls("LocalParent")));
        add(imported, df.getOWLSubClassOfAxiom(cls("A"), cls("ImportedParent")));
        label(imported, "A", "Imported label", "en");
        assertTrue(call("search_entities", "{\"query\":\"Imported label\"}", SearchEntitiesTool.Result.class).entities().isEmpty());
        assertEquals(List.of(NS + "A"), iris(call("search_entities", "{\"query\":\"Imported label\",\"includeImports\":true}",
                SearchEntitiesTool.Result.class).entities()));
        assertEquals(List.of(NS + "LocalParent"), iris(hierarchy(NS + "A", "PARENTS", false).classes()));
        assertEquals(List.of(NS + "ImportedParent", NS + "LocalParent"), iris(hierarchy(NS + "A", "PARENTS", true).classes()));
        assertTrue(hierarchy(NS + "ImportedParent", "CHILDREN", false).classes().isEmpty());
        assertEquals(List.of(NS + "A"), iris(hierarchy(NS + "ImportedParent", "CHILDREN", true).classes()));
        assertTrue(call("get_annotations", "{\"entityIri\":\"" + NS + "A\"}", GetAnnotationsTool.Result.class).annotations().isEmpty());
        var annotations = call("get_annotations", "{\"entityIri\":\"" + NS + "A\",\"includeImports\":true}", GetAnnotationsTool.Result.class);
        assertEquals(NS + "imported", annotations.annotations().getFirst().source().ontologyIri());
        assertEquals(NS + "root", annotations.scope().activeOntology().ontologyIri());
        assertEquals(NS + "version1", annotations.scope().activeOntology().versionIri());
        var local = call("get_entity_axioms", "{\"entityIri\":\"" + NS + "A\"}", GetEntityAxiomsTool.Result.class);
        assertEquals(1, local.axioms().size());
        var all = call("get_entity_axioms", "{\"entityIri\":\"" + NS + "A\",\"includeImports\":true}", GetEntityAxiomsTool.Result.class);
        assertEquals(3, all.axioms().size());
        assertTrue(all.axioms().stream().anyMatch(a -> a.source().ontologyIri().equals(NS + "imported")));
    }

    @Test
    public void importClosureIncludesTransitiveImportsButNotUnrelatedLoadedOntologies() throws Exception {
        var transitive = manager.createOntology(IRI.create(NS + "transitive"));
        var unrelated = manager.createOntology(IRI.create(NS + "unrelated"));
        manager.applyChange(new AddImport(imported, df.getOWLImportsDeclaration(IRI.create(NS + "transitive"))));
        manager.applyChange(new AddImport(transitive, df.getOWLImportsDeclaration(IRI.create(NS + "root"))));
        add(transitive, df.getOWLSubClassOfAxiom(cls("A"), cls("TransitiveParent")));
        label(transitive, "A", "Transitive label", "en");
        add(unrelated, df.getOWLSubClassOfAxiom(cls("A"), cls("UnrelatedParent")));
        label(unrelated, "A", "Unrelated label", "en");
        assertEquals(List.of(NS + "TransitiveParent"), iris(hierarchy(NS + "A", "PARENTS", true).classes()));
        assertTrue(call("search_entities", "{\"query\":\"Unrelated label\",\"includeImports\":true}",
                SearchEntitiesTool.Result.class).entities().isEmpty());
        var annotations = call("get_annotations", "{\"entityIri\":\"" + NS + "A\",\"includeImports\":true}",
                GetAnnotationsTool.Result.class);
        assertEquals(List.of("Transitive label"), annotations.annotations().stream().map(a -> a.value().value()).toList());
        var axioms = call("get_entity_axioms", "{\"entityIri\":\"" + NS + "A\",\"includeImports\":true}",
                GetEntityAxiomsTool.Result.class);
        assertEquals(2, axioms.axioms().size());
        assertTrue(axioms.axioms().stream().allMatch(a -> a.source().ontologyIri().equals(NS + "transitive")));
    }

    @Test
    public void callsResolveTheOntologyOnceAndLeaveItsStatementsUnchanged() throws Exception {
        add(root, df.getOWLSubClassOfAxiom(cls("A"), cls("B")));
        label(root, "A", "Label", "en");
        var before = root.getAxioms();
        var reads = new java.util.concurrent.atomic.AtomicInteger();
        java.util.function.Supplier<OWLOntology> supplier = () -> reads.getAndIncrement() == 0 ? root : imported;
        var search = new SearchEntitiesTool(supplier);
        assertEquals(List.of(NS + "A"), iris(search.execute(new SearchEntitiesTool.Arguments("Label", List.of(EntityKind.CLASS),
                SearchEntitiesTool.MatchMode.EXACT, false, 100)).entities()));
        assertEquals(1, reads.get());
        reads.set(0);
        assertEquals(List.of(NS + "B"), iris(new ClassHierarchyTool(supplier).execute(
                new ClassHierarchyTool.Arguments(cls("A"), ClassHierarchyTool.Direction.PARENTS, false, 100)).classes()));
        assertEquals(1, reads.get());
        reads.set(0);
        assertEquals(1, new GetAnnotationsTool(supplier).execute(
                new GetAnnotationsTool.Arguments(NS + "A", List.of(), false, 100)).annotations().size());
        assertEquals(1, reads.get());
        reads.set(0);
        assertEquals(2, new GetEntityAxiomsTool(supplier).execute(
                new GetEntityAxiomsTool.Arguments(NS + "A", false, 100)).axioms().size());
        assertEquals(1, reads.get());
        assertEquals(before, root.getAxioms());
    }

    @Test
    public void hierarchyDoesNotInferParentsFromRestrictionsEquivalenceOrTransitiveEdges() {
        add(root, df.getOWLSubClassOfAxiom(cls("A"), cls("B")));
        add(root, df.getOWLSubClassOfAxiom(cls("B"), cls("C")));
        add(root, df.getOWLEquivalentClassesAxiom(cls("A"), cls("Equivalent")));
        add(root, df.getOWLSubClassOfAxiom(cls("A"), df.getOWLObjectSomeValuesFrom(
                df.getOWLObjectProperty(IRI.create(NS + "p")), cls("RestrictionFiller"))));
        assertEquals(List.of(NS + "B"), iris(hierarchy(NS + "A", "PARENTS", false).classes()));
        assertEquals(List.of(NS + "B"), iris(hierarchy(NS + "C", "CHILDREN", false).classes()));
        add(root, df.getOWLSubClassOfAxiom(cls("A"), cls("C")));
        assertEquals(List.of(NS + "B", NS + "C"), iris(hierarchy(NS + "A", "PARENTS", false).classes()));
    }

    @Test
    public void annotationsPreserveTypedLiteralsIrisAnonymousValuesAndPropertyFilters() {
        var property = df.getOWLAnnotationProperty(IRI.create(NS + "note"));
        add(root, df.getOWLAnnotationAssertionAxiom(property, cls("A").getIRI(), df.getOWLLiteral("007", df.getIntegerOWLDatatype())));
        add(root, df.getOWLAnnotationAssertionAxiom(property, cls("A").getIRI(), IRI.create(NS + "link")));
        add(root, df.getOWLAnnotationAssertionAxiom(property, cls("A").getIRI(), df.getOWLAnonymousIndividual("note-node")));
        label(root, "A", "Étiquette", "fr");
        var result = call("get_annotations", "{\"entityIri\":\"" + NS + "A\"}", GetAnnotationsTool.Result.class);
        assertEquals(4, result.annotations().size());
        assertTrue(result.annotations().stream().anyMatch(a -> a.value().kind() == ValueKind.LITERAL
                && a.value().value().equals("007") && a.value().datatypeIri().endsWith("#integer")));
        assertTrue(result.annotations().stream().anyMatch(a -> a.value().kind() == ValueKind.IRI
                && a.value().value().equals(NS + "link") && a.value().language() == null));
        assertTrue(result.annotations().stream().anyMatch(a -> a.value().kind() == ValueKind.ANONYMOUS));
        assertEquals(3, call("get_annotations", "{\"entityIri\":\"" + NS + "A\",\"propertyIris\":[\"" + NS + "note\"]}",
                GetAnnotationsTool.Result.class).annotations().size());
    }

    @Test
    public void axiomsIncludeAnnotationIriReferencesPunningAndDuplicateSources() {
        var property = df.getOWLAnnotationProperty(IRI.create(NS + "note"));
        add(root, df.getOWLDeclarationAxiom(cls("A")));
        add(root, df.getOWLClassAssertionAxiom(cls("B"), df.getOWLNamedIndividual(cls("A").getIRI())));
        add(root, df.getOWLAnnotationAssertionAxiom(property, cls("A").getIRI(), df.getOWLLiteral("subject")));
        add(root, df.getOWLAnnotationAssertionAxiom(property, cls("Elsewhere").getIRI(), cls("A").getIRI()));
        add(imported, df.getOWLDeclarationAxiom(cls("A")));
        var result = call("get_entity_axioms", "{\"entityIri\":\"" + NS + "A\",\"includeImports\":true}", GetEntityAxiomsTool.Result.class);
        assertEquals(5, result.axioms().size());
        assertEquals(2, result.axioms().stream().filter(a -> a.type().equals("Declaration")).count());
        // An IRI used only as an annotation value has references even without a declaration.
        add(root, df.getOWLAnnotationAssertionAxiom(property, cls("Elsewhere").getIRI(), IRI.create(NS + "Undeclared")));
        assertEquals(1, call("get_entity_axioms", "{\"entityIri\":\"" + NS + "Undeclared\"}", GetEntityAxiomsTool.Result.class).axioms().size());
    }

    @Test
    public void resultLimitsHaveStableOrderAndReportOnlyActualOmissions() {
        for (String name : List.of("C", "A", "B")) {
            add(root, df.getOWLDeclarationAxiom(cls(name)));
            label(root, name, "Shared", "en");
            add(root, df.getOWLSubClassOfAxiom(cls("Child"), cls(name)));
        }
        var search = call("search_entities", "{\"query\":\"Shared\",\"limit\":2}", SearchEntitiesTool.Result.class);
        assertEquals(List.of(NS + "A", NS + "B"), iris(search.entities()));
        assertTrue(search.truncated());
        assertFalse(call("search_entities", "{\"query\":\"Shared\",\"limit\":3}", SearchEntitiesTool.Result.class).truncated());
        assertEquals(search, call("search_entities", "{\"query\":\"Shared\",\"limit\":2}", SearchEntitiesTool.Result.class));
        var hierarchy = call("get_class_hierarchy", "{\"classIri\":\"" + NS + "Child\",\"direction\":\"PARENTS\",\"limit\":2}",
                ClassHierarchyTool.Result.class);
        assertEquals(List.of(NS + "A", NS + "B"), iris(hierarchy.classes()));
        assertTrue(hierarchy.truncated());
        assertTrue(call("get_entity_axioms", "{\"entityIri\":\"" + NS + "Child\",\"limit\":1}", GetEntityAxiomsTool.Result.class).truncated());
        label(root, "A", "Deux", "fr");
        assertTrue(call("get_annotations", "{\"entityIri\":\"" + NS + "A\",\"limit\":1}", GetAnnotationsTool.Result.class).truncated());
    }

    @Test
    public void unknownEntitiesGiveEmptyResultsInEveryOperation() {
        assertTrue(call("search_entities", "{\"query\":\"absent\"}", SearchEntitiesTool.Result.class).entities().isEmpty());
        assertTrue(hierarchy(NS + "absent", "PARENTS", false).classes().isEmpty());
        assertTrue(hierarchy(NS + "absent", "CHILDREN", false).classes().isEmpty());
        assertTrue(call("get_annotations", "{\"entityIri\":\"" + NS + "absent\"}", GetAnnotationsTool.Result.class).annotations().isEmpty());
        assertTrue(call("get_entity_axioms", "{\"entityIri\":\"" + NS + "absent\"}", GetEntityAxiomsTool.Result.class).axioms().isEmpty());
    }

    @Test
    public void invalidInputsIdentifyTheProblemAndTheNextCallStillWorks() {
        assertEquals(INVALID_INPUT, jsonTools.execute("search_entities", "{}").status());
        assertEquals(INVALID_INPUT, jsonTools.execute("get_class_hierarchy", "{\"classIri\":42,\"direction\":\"PARENTS\"}").status());
        assertEquals(INVALID_INPUT, jsonTools.execute("get_class_hierarchy", "{\"classIri\":\"relative\",\"direction\":\"PARENTS\"}").status());
        assertEquals(INVALID_INPUT, jsonTools.execute("get_class_hierarchy", "{\"classIri\":\"urn:A\",\"direction\":\"ANCESTORS\"}").status());
        assertEquals(INVALID_INPUT, jsonTools.execute("get_annotations", "{\"entityIri\":false}").status());
        assertEquals(INVALID_INPUT, jsonTools.execute("get_entity_axioms", "{\"entityIri\":null}").status());
        assertEquals(INVALID_INPUT, jsonTools.execute("search_entities", "{\"query\":\"A\",\"extra\":true}").status());
        assertArgumentError("search_entities", "{\"query\":\"   \"}", "/query");
        assertArgumentError("search_entities", "{\"query\":\"A\",\"limit\":0}", "/limit");
        assertArgumentError("get_class_hierarchy", "{\"classIri\":\"urn:A\",\"direction\":\"PARENTS\",\"limit\":1001}", "/limit");
        assertArgumentError("get_annotations", "{\"entityIri\":\"urn:A\",\"propertyIris\":[\"bad iri\"]}", "/propertyIris/0");
        assertArgumentError("get_entity_axioms", "{\"entityIri\":\"relative\"}", "/entityIri");
        assertTrue(jsonTools.execute("search_entities", "{\"query\":\"A\"}").isSuccess());
    }

    private void assertArgumentError(String tool, String json, String field) {
        var result = (ToolFailure) jsonTools.execute(tool, json);
        assertEquals(TOOL_ERROR, result.status());
        assertEquals("INVALID_ARGUMENT", result.code());
        assertEquals(field, result.details().getFirst().field());
    }

    @Test
    public void toolsFollowTheActiveOntologyAndReturnImmutableSnapshots() throws Exception {
        add(root, df.getOWLDeclarationAxiom(cls("A")));
        label(root, "A", "First", "en");
        var first = call("search_entities", "{\"query\":\"First\"}", SearchEntitiesTool.Result.class);
        active.set(manager.createOntology());
        assertTrue(call("search_entities", "{\"query\":\"First\"}", SearchEntitiesTool.Result.class).entities().isEmpty());
        assertEquals(List.of(NS + "A"), iris(first.entities()));
        assertThrows(UnsupportedOperationException.class, () -> first.entities().clear());
        assertThrows(UnsupportedOperationException.class, () -> first.entities().getFirst().labels().clear());
        var anonymous = call("get_entity_axioms", "{\"entityIri\":\"urn:absent\"}", GetEntityAxiomsTool.Result.class);
        assertNull(anonymous.scope().activeOntology().ontologyIri());
        assertNotNull(anonymous.scope().activeOntology().documentIri());
        active.set(null);
        var failure = (ToolFailure) jsonTools.execute("search_entities", "{\"query\":\"First\"}");
        assertEquals("NO_ACTIVE_ONTOLOGY", failure.code());
    }

    @Test
    public void concurrentQueriesKeepWindowScopesSeparateAndInterruptionIsPreserved() throws Exception {
        add(root, df.getOWLDeclarationAxiom(cls("A")));
        var other = new SearchEntitiesTool(() -> imported);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> call("search_entities", "{\"query\":\"urn:query-test:A\"}", SearchEntitiesTool.Result.class));
            var second = executor.submit(() -> other.execute(new SearchEntitiesTool.Arguments(NS + "A", List.of(),
                    SearchEntitiesTool.MatchMode.EXACT, false, 100)));
            assertEquals(List.of(NS + "A"), iris(first.get().entities()));
            assertTrue(second.get().entities().isEmpty());
            var interrupted = executor.submit(() -> {
                Thread.currentThread().interrupt();
                try {
                    var result = jsonTools.execute("search_entities", "{\"query\":\"A\"}");
                    assertTrue(Thread.currentThread().isInterrupted());
                    return result.status();
                } finally {
                    Thread.interrupted();
                }
            });
            assertEquals(INTERRUPTED, interrupted.get());
        }
    }
}
