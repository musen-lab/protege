package org.protege.ai.core.query;

import org.junit.*;
import org.protege.ai.api.*;
import org.protege.ai.core.AgentToolJsonService;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.formats.TurtleDocumentFormat;
import org.semanticweb.owlapi.model.*;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.junit.Assert.*;
import static org.protege.ai.api.ToolStatus.*;
import static org.protege.ai.core.query.QueryResults.*;

/** Checks the six additional tools through their JSON and Java entry points. */
public class ExpandedQueryToolsTest {
    private static final String NS = "urn:expanded:";
    private static final String PIZZA = "http://example.invalid/ontologies/pizza/2005/10/18/pizza.owl#";
    private OWLOntologyManager manager;
    private OWLDataFactory df;
    private OWLOntology root;
    private OWLOntology imported;
    private AtomicReference<OWLOntology> active;
    private AtomicInteger reads;
    private AgentToolJsonService service;

    @Before
    public void setUp() throws Exception {
        manager = OWLManager.createOWLOntologyManager();
        df = manager.getOWLDataFactory();
        root = manager.createOntology(IRI.create(NS + "root"));
        imported = manager.createOntology(IRI.create(NS + "imported"));
        manager.applyChange(new AddImport(root, df.getOWLImportsDeclaration(IRI.create(NS + "imported"))));
        active = new AtomicReference<>(root);
        reads = new AtomicInteger();
        Supplier<OWLOntology> selected = () -> { reads.incrementAndGet(); return active.get(); };
        service = new AgentToolJsonService(List.of(source(new OntologyInfoTool(selected)), source(new EntitySummaryTool(selected)),
                source(new PropertyDetailsTool(selected)), source(new ClassRestrictionsTool(selected)),
                source(new IndividualDetailsTool(selected)), source(new EquivalentClassesTool(selected))));
        assertEquals(6, service.registry().listTools().size());
    }

    @After
    public void tearDown() { service.dispose(); }

    private <I, O> AgentToolSource<I, O> source(AgentTool<I, O> tool) {
        return new AgentToolSource<>() {
            public String getId() { return "test." + tool.getName(); }
            public AgentToolDefinition<I, O> getDefinition() { return tool.getDefinition(); }
            public AgentTool<I, O> newInstance() { return tool; }
        };
    }

    private OWLClass cls(String local) { return df.getOWLClass(IRI.create(NS + local)); }
    private OWLObjectProperty prop(String local) { return df.getOWLObjectProperty(IRI.create(NS + local)); }
    private OWLNamedIndividual individual(String local) { return df.getOWLNamedIndividual(IRI.create(NS + local)); }
    private void add(OWLOntology ontology, OWLAxiom axiom) { manager.addAxiom(ontology, axiom); }
    private String input(String field, String local) { return "{\"" + field + "\":\"" + NS + local + "\"}"; }

    private <T> T call(String name, String json, Class<T> type) {
        var result = service.execute(name, json);
        assertEquals(result.content(), SUCCESS, result.status());
        return type.cast(((AgentToolResult.Success<?>) result).value());
    }

    private long count(OntologyInfoTool.Result result, EntityKind kind) {
        return result.entityCounts().stream().filter(c -> c.type() == kind).findFirst().orElseThrow().count();
    }

    @Test
    public void ontologyCountsDeduplicateEntitiesAndCountAxiomCopiesPerSource() {
        var axiom = df.getOWLSubClassOfAxiom(cls("A"), cls("B"));
        add(root, axiom);
        add(imported, axiom);
        add(imported, df.getOWLSubClassOfAxiom(cls("B"), cls("C")));
        var format = new TurtleDocumentFormat();
        format.clear();
        format.setPrefix("ex:", NS);
        manager.setOntologyFormat(root, format);
        var local = call("get_ontology_info", "{}", OntologyInfoTool.Result.class);
        assertEquals(2, count(local, EntityKind.CLASS));
        assertEquals(1, local.axiomCount());
        assertEquals(1, local.ontologyCount());
        assertTrue(local.imports().getFirst().loaded());
        assertEquals(NS + "imported", local.imports().getFirst().iri());
        assertTrue(local.prefixes().stream().anyMatch(p -> p.prefix().equals("ex:") && p.namespace().equals(NS)));
        var all = call("get_ontology_info", "{\"includeImports\":true}", OntologyInfoTool.Result.class);
        assertEquals(3, count(all, EntityKind.CLASS));
        assertEquals(3, all.axiomCount());
        assertEquals(2, all.ontologyCount());
    }

    @Test
    public void ontologyInfoReportsMissingImportsAndKeepsAnonymousSourceIdentity() throws Exception {
        manager.applyChange(new AddImport(root, df.getOWLImportsDeclaration(IRI.create(NS + "missing"))));
        var result = call("get_ontology_info", "{}", OntologyInfoTool.Result.class);
        assertTrue(result.imports().stream().anyMatch(i -> i.iri().equals(NS + "missing") && !i.loaded()));
        active.set(manager.createOntology());
        var anonymous = call("get_ontology_info", "{}", OntologyInfoTool.Result.class);
        assertNull(anonymous.scope().activeOntology().ontologyIri());
        assertNotNull(anonymous.scope().activeOntology().documentIri());
    }

    @Test
    public void summaryPreservesPunningDefinitionsAndOnlyDirectParents() {
        add(root, df.getOWLSubClassOfAxiom(cls("A"), cls("B")));
        add(root, df.getOWLSubClassOfAxiom(cls("B"), cls("C")));
        add(root, df.getOWLDeclarationAxiom(individual("A")));
        add(root, df.getOWLAnnotationAssertionAxiom(df.getRDFSLabel(), cls("A").getIRI(), df.getOWLLiteral("Label", "en")));
        var definition = df.getOWLAnnotationProperty(IRI.create("http://purl.obolibrary.org/obo/IAO_0000115"));
        add(root, df.getOWLAnnotationAssertionAxiom(definition, cls("A").getIRI(), df.getOWLLiteral("A definition", "fr")));
        var result = call("get_entity_summary", input("entityIri", "A"), EntitySummaryTool.Result.class);
        assertTrue(result.found());
        assertEquals(List.of(EntityKind.CLASS, EntityKind.NAMED_INDIVIDUAL), result.entities().stream().map(Entity::type).toList());
        assertEquals(List.of(NS + "B"), result.parents().stream().map(Entity::iri).toList());
        assertEquals("fr", result.definitions().getFirst().value().language());
        assertEquals(2, result.annotationCount());
        assertEquals(4, result.axiomCount());
    }

    @Test
    public void propertiesReturnObjectDataAndAnnotationDetailsWithoutInheritedFacts() {
        var parent = prop("parent");
        add(root, df.getOWLObjectPropertyDomainAxiom(prop("p"), df.getOWLObjectUnionOf(cls("A"), cls("B"))));
        add(root, df.getOWLObjectPropertyRangeAxiom(prop("p"), cls("B")));
        add(root, df.getOWLInverseObjectPropertiesAxiom(prop("p"), prop("inverse")));
        add(root, df.getOWLTransitiveObjectPropertyAxiom(prop("p")));
        add(root, df.getOWLSubObjectPropertyOfAxiom(prop("p"), parent));
        add(root, df.getOWLObjectPropertyDomainAxiom(parent, cls("Inherited")));
        var result = call("get_property_details", input("propertyIri", "p"), PropertyDetailsTool.Result.class);
        assertEquals(Set.of("DOMAIN", "RANGE", "INVERSE", "SUPERPROPERTY", "TransitiveObjectProperty"),
                result.facts().stream().map(Fact::relation).collect(java.util.stream.Collectors.toSet()));
        assertTrue(result.facts().stream().anyMatch(f -> f.relation().equals("DOMAIN") && f.expression().iri() == null
                && f.expression().functionalSyntax().contains("ObjectUnionOf")));
        assertFalse(result.facts().stream().anyMatch(f -> f.axiom().functionalSyntax().contains("Inherited")));
        assertTrue(call("get_property_details", input("propertyIri", "parent"), PropertyDetailsTool.Result.class)
                .facts().stream().anyMatch(f -> f.relation().equals("SUBPROPERTY") && f.expression().iri().equals(NS + "p")));
        var data = df.getOWLDataProperty(IRI.create(NS + "score"));
        add(root, df.getOWLDataPropertyRangeAxiom(data, df.getIntegerOWLDatatype()));
        add(root, df.getOWLFunctionalDataPropertyAxiom(data));
        var score = call("get_property_details", input("propertyIri", "score"), PropertyDetailsTool.Result.class);
        assertTrue(score.facts().stream().anyMatch(f -> f.relation().equals("RANGE") && f.expression().iri().endsWith("#integer")));
        var annotation = df.getOWLAnnotationProperty(IRI.create(NS + "note"));
        add(root, df.getOWLAnnotationPropertyDomainAxiom(annotation, cls("A").getIRI()));
        assertEquals(NS + "A", call("get_property_details", input("propertyIri", "note"), PropertyDetailsTool.Result.class)
                .facts().getFirst().expression().iri());
    }

    @Test
    public void individualDetailsKeepComplexTypesLiteralTextAnonymousObjectsAndDirection() {
        var named = individual("i");
        add(root, df.getOWLClassAssertionAxiom(df.getOWLObjectSomeValuesFrom(prop("p"), cls("A")), named));
        add(root, df.getOWLObjectPropertyAssertionAxiom(prop("p"), named, df.getOWLAnonymousIndividual("target")));
        add(root, df.getOWLObjectPropertyAssertionAxiom(prop("p").getInverseProperty(), named, individual("j")));
        add(root, df.getOWLObjectPropertyAssertionAxiom(prop("incoming"), individual("j"), named));
        var data = df.getOWLDataProperty(IRI.create(NS + "score"));
        add(root, df.getOWLDataPropertyAssertionAxiom(data, named, df.getOWLLiteral("007", df.getIntegerOWLDatatype())));
        add(root, df.getOWLDataPropertyAssertionAxiom(data, named, df.getOWLLiteral("bonjour", "fr")));
        add(root, df.getOWLNegativeObjectPropertyAssertionAxiom(prop("negative"), named, individual("j")));
        var result = call("get_individual_details", input("individualIri", "i"), IndividualDetailsTool.Result.class);
        assertEquals(5, result.facts().size());
        assertTrue(result.facts().stream().anyMatch(f -> f.relation().equals("TYPE") && f.expression().iri() == null));
        assertTrue(result.facts().stream().anyMatch(f -> f.inverseProperty() && f.value().value().equals(NS + "j")));
        assertTrue(result.facts().stream().anyMatch(f -> f.value() != null && f.value().kind() == ValueKind.ANONYMOUS));
        assertTrue(result.facts().stream().anyMatch(f -> f.value() != null && f.value().value().equals("007")
                && f.value().datatypeIri().endsWith("#integer")));
        assertTrue(result.facts().stream().anyMatch(f -> f.value() != null && "fr".equals(f.value().language())));
        assertFalse(result.facts().stream().anyMatch(f -> f.axiom().functionalSyntax().contains("incoming")
                || f.axiom().functionalSyntax().contains("negative")));
    }

    @Test
    public void propertyHierarchySupportsDataAndAnnotationPropertiesAndPunnedTypes() {
        var data = df.getOWLDataProperty(IRI.create(NS + "shared"));
        var dataParent = df.getOWLDataProperty(IRI.create(NS + "dataParent"));
        var annotation = df.getOWLAnnotationProperty(IRI.create(NS + "shared"));
        var annotationParent = df.getOWLAnnotationProperty(IRI.create(NS + "annotationParent"));
        add(root, df.getOWLSubDataPropertyOfAxiom(data, dataParent));
        add(root, df.getOWLSubAnnotationPropertyOfAxiom(annotation, annotationParent));
        var details = call("get_property_details", input("propertyIri", "shared"), PropertyDetailsTool.Result.class);
        assertEquals(List.of(EntityKind.DATA_PROPERTY, EntityKind.ANNOTATION_PROPERTY),
                details.properties().stream().map(Entity::type).toList());
        assertEquals(Set.of(NS + "dataParent", NS + "annotationParent"), details.facts().stream()
                .filter(f -> f.relation().equals("SUPERPROPERTY")).map(f -> f.expression().iri()).collect(java.util.stream.Collectors.toSet()));
        assertTrue(call("get_property_details", input("propertyIri", "annotationParent"), PropertyDetailsTool.Result.class)
                .facts().stream().anyMatch(f -> f.relation().equals("SUBPROPERTY") && f.expression().iri().equals(NS + "shared")));
    }

    @Test
    public void equivalentClassesPreserveNaryAndAnonymousExpressionsWithoutTransitiveExpansion() {
        var restriction = df.getOWLObjectSomeValuesFrom(prop("p"), cls("C"));
        add(root, df.getOWLEquivalentClassesAxiom(cls("A"), cls("B"), restriction));
        add(root, df.getOWLEquivalentClassesAxiom(cls("B"), cls("Transitive")));
        add(root, df.getOWLEquivalentClassesAxiom(cls("Elsewhere"), df.getOWLObjectSomeValuesFrom(prop("p"), cls("A"))));
        var result = call("get_equivalent_classes", input("classIri", "A"), EquivalentClassesTool.Result.class);
        assertEquals(2, result.equivalents().size());
        assertTrue(result.equivalents().stream().anyMatch(f -> (NS + "B").equals(f.expression().iri())));
        assertTrue(result.equivalents().stream().anyMatch(f -> f.expression().type().equals("ObjectSomeValuesFrom")));
        assertTrue(result.equivalents().stream().allMatch(f -> f.axiom().functionalSyntax().contains("<" + NS + "B>")));
    }

    @Test
    public void restrictionsPreserveNestingCardinalityInverseAndHasValueWithoutInheritance() {
        var nested = df.getOWLObjectSomeValuesFrom(prop("p"), df.getOWLObjectAllValuesFrom(prop("q"), cls("B")));
        var choice = df.getOWLObjectUnionOf(df.getOWLObjectMinCardinality(2, prop("p").getInverseProperty(), cls("C")),
                df.getOWLObjectComplementOf(df.getOWLObjectHasValue(prop("q"), individual("j"))));
        add(root, df.getOWLSubClassOfAxiom(cls("A"), df.getOWLObjectIntersectionOf(nested, choice)));
        var data = df.getOWLDataProperty(IRI.create(NS + "score"));
        add(root, df.getOWLEquivalentClassesAxiom(cls("A"), df.getOWLDataHasValue(data, df.getOWLLiteral("7", df.getIntegerOWLDatatype()))));
        add(root, df.getOWLSubClassOfAxiom(cls("A"), cls("Parent")));
        add(root, df.getOWLSubClassOfAxiom(cls("Parent"), df.getOWLObjectHasSelf(prop("inherited"))));
        var result = call("get_class_restrictions", input("classIri", "A"), ClassRestrictionsTool.Result.class);
        assertEquals(5, result.restrictions().size());
        assertTrue(result.restrictions().stream().anyMatch(r -> Integer.valueOf(2).equals(r.cardinality())
                && r.inverseProperty() && r.filler().iri().equals(NS + "C")));
        assertTrue(result.restrictions().stream().anyMatch(r -> r.path().contains("FILLER") && r.propertyIri().equals(NS + "q")));
        assertTrue(result.restrictions().stream().anyMatch(r -> r.path().contains("COMPLEMENT") && r.value().value().equals(NS + "j")));
        assertTrue(result.restrictions().stream().anyMatch(r -> r.kind().equals("DataHasValue") && r.value().value().equals("7")));
        assertFalse(result.restrictions().stream().anyMatch(r -> r.propertyIri().equals(NS + "inherited")));
    }

    @Test
    public void allObjectAndDataCardinalityKindsAndSelfKeepTheirValues() {
        var data = df.getOWLDataProperty(IRI.create(NS + "score"));
        var restrictions = List.of(df.getOWLObjectMinCardinality(1, prop("p"), cls("B")),
                df.getOWLObjectMaxCardinality(2, prop("p"), cls("B")), df.getOWLObjectExactCardinality(3, prop("p"), cls("B")),
                df.getOWLDataMinCardinality(4, data), df.getOWLDataMaxCardinality(5, data), df.getOWLDataExactCardinality(6, data),
                df.getOWLDataSomeValuesFrom(data, df.getIntegerOWLDatatype()), df.getOWLDataAllValuesFrom(data, df.getIntegerOWLDatatype()),
                df.getOWLObjectHasSelf(prop("p")));
        for (var restriction : restrictions) { add(root, df.getOWLSubClassOfAxiom(cls("A"), restriction)); }
        var result = call("get_class_restrictions", input("classIri", "A"), ClassRestrictionsTool.Result.class);
        assertEquals(9, result.restrictions().size());
        assertEquals(Set.of(1, 2, 3, 4, 5, 6), result.restrictions().stream().map(ClassRestrictionsTool.Restriction::cardinality)
                .filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toSet()));
        assertTrue(result.restrictions().stream().anyMatch(r -> r.kind().equals("ObjectHasSelf") && r.filler() == null && r.value() == null));
    }

    @Test
    public void importsAreOptionalAndIdenticalStatementsRetainBothSources() {
        var axiom = df.getOWLEquivalentClassesAxiom(cls("A"), df.getOWLObjectSomeValuesFrom(prop("p"), cls("B")));
        add(root, axiom);
        add(imported, axiom);
        add(imported, df.getOWLObjectPropertyDomainAxiom(prop("p"), cls("Imported")));
        add(imported, df.getOWLClassAssertionAxiom(cls("Imported"), individual("i")));
        add(imported, df.getOWLAnnotationAssertionAxiom(df.getOWLAnnotationProperty(IRI.create("http://www.w3.org/2004/02/skos/core#definition")),
                cls("A").getIRI(), df.getOWLLiteral("Imported definition", "en")));
        assertTrue(call("get_property_details", input("propertyIri", "p"), PropertyDetailsTool.Result.class).facts().isEmpty());
        assertTrue(call("get_individual_details", input("individualIri", "i"), IndividualDetailsTool.Result.class).individuals().isEmpty());
        assertTrue(call("get_entity_summary", input("entityIri", "A"), EntitySummaryTool.Result.class).definitions().isEmpty());
        for (String tool : List.of("get_equivalent_classes", "get_class_restrictions")) {
            var result = service.execute(tool, "{\"classIri\":\"" + NS + "A\",\"includeImports\":true}");
            assertTrue(result.content(), result.isSuccess());
            if (((AgentToolResult.Success<?>) result).value() instanceof EquivalentClassesTool.Result equivalents) {
                assertEquals(2, equivalents.equivalents().size());
            } else {
                assertEquals(2, ((ClassRestrictionsTool.Result) ((AgentToolResult.Success<?>) result).value()).restrictions().size());
            }
        }
        assertEquals(1, call("get_property_details", "{\"propertyIri\":\"" + NS + "p\",\"includeImports\":true}", PropertyDetailsTool.Result.class).facts().size());
        assertEquals(1, call("get_individual_details", "{\"individualIri\":\"" + NS + "i\",\"includeImports\":true}", IndividualDetailsTool.Result.class).facts().size());
        assertEquals(1, call("get_entity_summary", "{\"entityIri\":\"" + NS + "A\",\"includeImports\":true}", EntitySummaryTool.Result.class).definitions().size());
    }

    @Test
    public void unknownEntitiesReturnEmptyResults() {
        assertFalse(call("get_entity_summary", input("entityIri", "absent"), EntitySummaryTool.Result.class).found());
        assertTrue(call("get_property_details", input("propertyIri", "absent"), PropertyDetailsTool.Result.class).facts().isEmpty());
        assertTrue(call("get_individual_details", input("individualIri", "absent"), IndividualDetailsTool.Result.class).facts().isEmpty());
        assertTrue(call("get_class_restrictions", input("classIri", "absent"), ClassRestrictionsTool.Result.class).restrictions().isEmpty());
        assertTrue(call("get_equivalent_classes", input("classIri", "absent"), EquivalentClassesTool.Result.class).equivalents().isEmpty());
    }

    @Test
    public void pizzaAnswersMatchRecordedContentForEveryNewTool() throws Exception {
        try (var stream = getClass().getResourceAsStream("/ontologies/pizza.owl")) { active.set(manager.loadOntologyFromOntologyDocument(stream)); }
        var info = call("get_ontology_info", "{}", OntologyInfoTool.Result.class);
        assertEquals(PIZZA.substring(0, PIZZA.length() - 1), info.scope().activeOntology().ontologyIri());
        assertEquals(6, count(info, EntityKind.NAMED_INDIVIDUAL));
        var summary = call("get_entity_summary", "{\"entityIri\":\"" + PIZZA + "NamedPizza\"}", EntitySummaryTool.Result.class);
        assertEquals(List.of(PIZZA + "Pizza"), summary.parents().stream().map(Entity::iri).toList());
        assertEquals("PizzaComUmNome", summary.entities().getFirst().labels().getFirst().value());
        var properties = call("get_property_details", "{\"propertyIri\":\"" + PIZZA + "hasBase\"}", PropertyDetailsTool.Result.class);
        assertTrue(properties.facts().stream().anyMatch(f -> f.relation().equals("DOMAIN") && f.expression().iri().equals(PIZZA + "Pizza")));
        assertTrue(properties.facts().stream().anyMatch(f -> f.relation().equals("RANGE") && f.expression().iri().equals(PIZZA + "PizzaBase")));
        var equivalents = call("get_equivalent_classes", "{\"classIri\":\"" + PIZZA + "CheeseyPizza\"}", EquivalentClassesTool.Result.class);
        assertEquals(1, equivalents.equivalents().size());
        assertEquals("ObjectIntersectionOf", equivalents.equivalents().getFirst().expression().type());
        var restrictions = call("get_class_restrictions", "{\"classIri\":\"" + PIZZA + "CheeseyPizza\"}", ClassRestrictionsTool.Result.class);
        assertEquals(1, restrictions.restrictions().size());
        assertEquals(PIZZA + "CheeseTopping", restrictions.restrictions().getFirst().filler().iri());
        var individual = call("get_individual_details", "{\"individualIri\":\"" + PIZZA + "Italy\"}", IndividualDetailsTool.Result.class);
        assertTrue(individual.facts().stream().anyMatch(f -> f.relation().equals("TYPE") && f.expression().iri().equals(PIZZA + "Country")));
    }

    private record Invocation(String name, Object arguments, String json) {
    }

    private List<Invocation> invocations() {
        return List.of(new Invocation("get_ontology_info", new QueryArguments.OntologyQuery(false, 100), "{}"),
                new Invocation("get_entity_summary", new QueryArguments.EntityQuery(NS + "A", false, 100), input("entityIri", "A")),
                new Invocation("get_property_details", new QueryArguments.PropertyQuery(NS + "p", false, 100), input("propertyIri", "p")),
                new Invocation("get_class_restrictions", new QueryArguments.ClassQuery(cls("A"), false, 100), input("classIri", "A")),
                new Invocation("get_individual_details", new QueryArguments.IndividualQuery(NS + "i", false, 100), input("individualIri", "i")),
                new Invocation("get_equivalent_classes", new QueryArguments.ClassQuery(cls("A"), false, 100), input("classIri", "A")));
    }

    @Test
    public void javaAndJsonAgreeAndEveryCallResolvesTheSelectionOnce() {
        add(root, df.getOWLEquivalentClassesAxiom(cls("A"), df.getOWLObjectSomeValuesFrom(prop("p"), cls("B"))));
        add(root, df.getOWLObjectPropertyDomainAxiom(prop("p"), cls("A")));
        add(root, df.getOWLClassAssertionAxiom(cls("A"), individual("i")));
        var before = root.getAxioms();
        for (var invocation : invocations()) {
            reads.set(0);
            var json = service.execute(invocation.name(), invocation.json());
            assertEquals(json.content(), SUCCESS, json.status());
            assertEquals(1, reads.get());
            reads.set(0);
            var java = service.registry().execute(invocation.name(), invocation.arguments());
            assertEquals(SUCCESS, java.status());
            assertEquals(1, reads.get());
            assertEquals(((AgentToolResult.Success<?>) json).value(), ((ToolExecutionResult.Success<?>) java).value());
        }
        assertEquals(before, root.getAxioms());
    }

    @Test
    public void invalidInputsGiveFieldDetailsThroughBothServices() {
        for (var invocation : invocations()) {
            if (!invocation.name().equals("get_ontology_info")) {
                assertEquals(invocation.name(), INVALID_INPUT, service.execute(invocation.name(), "{}").status());
            }
            String invalidLimit = invocation.json().equals("{}") ? "{\"limit\":0}"
                    : invocation.json().substring(0, invocation.json().length() - 1) + ",\"limit\":0}";
            var failure = (ToolFailure) service.execute(invocation.name(), invalidLimit);
            assertEquals(invocation.name(), "INVALID_ARGUMENT", failure.code());
            assertEquals("/limit", failure.details().getFirst().field());
            assertTrue(service.execute(invocation.name(), invocation.json()).isSuccess());
        }
        assertEquals(INVALID_INPUT, service.execute("get_ontology_info", "{\"includeImports\":\"yes\"}").status());
        assertEquals(INVALID_INPUT, service.execute("get_equivalent_classes", "{\"classIri\":42}").status());
        assertEquals(INVALID_INPUT, service.execute("get_class_restrictions", "{\"classIri\":null}").status());
        var invalids = List.of(new Invocation("get_entity_summary", new QueryArguments.EntityQuery("relative", false, 100), "/entityIri"),
                new Invocation("get_property_details", new QueryArguments.PropertyQuery(null, false, 100), "/propertyIri"),
                new Invocation("get_individual_details", new QueryArguments.IndividualQuery("bad iri", false, 100), "/individualIri"),
                new Invocation("get_class_restrictions", new QueryArguments.ClassQuery(null, false, 100), "/classIri"),
                new Invocation("get_equivalent_classes", new QueryArguments.ClassQuery(df.getOWLClass(IRI.create("relative")), false, 100), "/classIri"),
                new Invocation("get_ontology_info", new QueryArguments.OntologyQuery(false, 1001), "/limit"));
        for (var invocation : invalids) {
            var failure = (ToolFailure) service.registry().execute(invocation.name(), invocation.arguments());
            assertEquals(TOOL_ERROR, failure.status());
            assertEquals(invocation.json(), failure.details().getFirst().field());
        }
    }

    @Test
    public void eachLargeResultIsBoundedAndDeterministic() {
        for (String local : List.of("B", "C", "D")) {
            add(root, df.getOWLSubClassOfAxiom(cls("A"), cls(local)));
            add(root, df.getOWLEquivalentClassesAxiom(cls("A"), df.getOWLObjectSomeValuesFrom(prop("p"), cls(local))));
            add(root, df.getOWLObjectPropertyDomainAxiom(prop("p"), cls(local)));
            add(root, df.getOWLClassAssertionAxiom(cls(local), individual("i")));
        }
        var format = new TurtleDocumentFormat();
        format.clear();
        format.setPrefix("a:", NS + "a");
        format.setPrefix("b:", NS + "b");
        manager.setOntologyFormat(root, format);
        for (var invocation : invocations()) {
            String json = invocation.json().equals("{}") ? "{\"limit\":1}"
                    : invocation.json().substring(0, invocation.json().length() - 1) + ",\"limit\":1}";
            var first = service.execute(invocation.name(), json);
            var second = service.execute(invocation.name(), json);
            assertEquals(first.content(), SUCCESS, first.status());
            assertEquals(first.content(), second.content());
            Object result = ((AgentToolResult.Success<?>) first).value();
            switch (result) {
                case OntologyInfoTool.Result r -> { assertEquals(1, r.prefixes().size()); assertTrue(r.truncated()); assertEquals(4, count(r, EntityKind.CLASS)); }
                case EntitySummaryTool.Result r -> { assertEquals(1, r.parents().size()); assertTrue(r.truncated()); }
                case PropertyDetailsTool.Result r -> { assertEquals(1, r.facts().size()); assertTrue(r.truncated()); }
                case IndividualDetailsTool.Result r -> { assertEquals(1, r.facts().size()); assertTrue(r.truncated()); }
                case EquivalentClassesTool.Result r -> { assertEquals(1, r.equivalents().size()); assertTrue(r.truncated()); }
                case ClassRestrictionsTool.Result r -> { assertEquals(1, r.restrictions().size()); assertTrue(r.truncated()); }
                default -> fail("Unexpected result " + result);
            }
        }
        var exact = call("get_class_restrictions", "{\"classIri\":\"" + NS + "A\",\"limit\":3}", ClassRestrictionsTool.Result.class);
        assertEquals(3, exact.restrictions().size());
        assertFalse(exact.truncated());
    }

    @Test
    public void defaultLimitIsAppliedToRestrictionResults() {
        for (int i = 0; i < 101; i++) {
            add(root, df.getOWLSubClassOfAxiom(cls("A"), df.getOWLObjectSomeValuesFrom(prop("p"), cls("Filler" + i))));
        }
        var result = call("get_class_restrictions", input("classIri", "A"), ClassRestrictionsTool.Result.class);
        assertEquals(100, result.restrictions().size());
        assertTrue(result.truncated());
    }

    @Test
    public void activeOntologyChangesAndMissingSelectionAffectEveryTool() throws Exception {
        add(root, df.getOWLEquivalentClassesAxiom(cls("A"), df.getOWLObjectSomeValuesFrom(prop("p"), cls("B"))));
        var saved = call("get_class_restrictions", input("classIri", "A"), ClassRestrictionsTool.Result.class);
        active.set(manager.createOntology(IRI.create(NS + "other")));
        for (var invocation : invocations()) {
            var result = service.execute(invocation.name(), invocation.json());
            assertTrue(result.content(), result.isSuccess());
            assertTrue(result.content().contains("\"ontologyIri\":\"" + NS + "other\""));
        }
        assertEquals(1, saved.restrictions().size());
        assertThrows(UnsupportedOperationException.class, () -> saved.restrictions().clear());
        assertThrows(UnsupportedOperationException.class, () -> saved.restrictions().getFirst().path().clear());
        active.set(null);
        for (var invocation : invocations()) {
            assertEquals("NO_ACTIVE_ONTOLOGY", ((ToolFailure) service.execute(invocation.name(), invocation.json())).code());
        }
    }

    @Test
    public void interruptedQueriesPreserveInterruptionForEveryTool() {
        for (var invocation : invocations()) {
            Thread.currentThread().interrupt();
            try {
                assertEquals(invocation.name(), INTERRUPTED, service.execute(invocation.name(), invocation.json()).status());
                assertTrue(Thread.currentThread().isInterrupted());
            } finally { Thread.interrupted(); }
        }
    }
}
