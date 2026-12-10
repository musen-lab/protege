package org.protege.editor.owl.model.declaration.detection;

import org.protege.editor.owl.model.declaration.DeclarationSeverity;
import org.protege.editor.owl.model.declaration.MissingDeclarationFinding;
import org.protege.editor.owl.model.declaration.MissingDeclarationReport;
import org.protege.editor.owl.model.declaration.placement.OwnershipRules;
import org.protege.editor.owl.model.declaration.resolution.DeclarationResolutionPlanner;

import com.google.common.collect.ImmutableList;
import org.junit.Before;
import org.junit.Test;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.*;
import org.semanticweb.owlapi.model.parameters.Imports;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.junit.Assert.*;
import static org.protege.editor.owl.model.declaration.MissingDeclarationFinding.PlacementMethod.*;

/**
 * Verifies the findings produced by {@link MissingDeclarationChecker} and the entities it ignores.
 *
 * <p>The checker reports each non-standard entity that is referenced but undeclared throughout the
 * import closure exactly once. Findings are deterministic, identify every referring ontology, and
 * distinguish errors in the ontology's vocabulary from warnings for third-party vocabulary and
 * named individuals. The checker also handles punning and ontology annotations without modifying
 * any ontology in the closure.
 */
public class MissingDeclarationChecker_TestCase {

    private MissingDeclarationChecker checker;

    @Before
    public void setUp() {
        checker = new MissingDeclarationChecker();
    }

    @Test
    public void shouldReportAnEntityUndeclaredThroughoutTheClosure() throws Exception {
        OWLOntology leaf = ClosureFixtures.threeLevelClosure();

        MissingDeclarationReport report = checker.check(leaf);

        assertEquals(names(report), ImmutableList.of(ClosureFixtures.MID + "#Ghost"));
        assertEquals(DeclarationSeverity.ERROR, report.getFindings().get(0).getSeverity());
    }

    @Test
    public void shouldRecordTheImportedFirstMentionEvenWhenTheIriPrefixPointsElsewhere() throws Exception {
        OWLOntologyManager manager = OWLManager.createOWLOntologyManager();
        OWLDataFactory df = manager.getOWLDataFactory();
        OWLOntology root = manager.createOntology(IRI.create("http://example.org/root"));
        OWLOntology module = manager.createOntology(IRI.create("http://example.org/module"));
        manager.applyChange(new AddImport(root, df.getOWLImportsDeclaration(module.getOntologyID().getOntologyIRI().get())));
        OWLClass entity = df.getOWLClass(IRI.create("http://example.org/root#Entity"));
        manager.addAxiom(root, df.getOWLSubClassOfAxiom(entity, df.getOWLThing()));
        manager.addAxiom(module, df.getOWLSubClassOfAxiom(entity, df.getOWLThing()));
        MissingDeclarationFinding finding = checker.check(root).getFindings().get(0);
        assertEquals(Optional.of(module.getOntologyID()), finding.getPlacementOntology());
        assertEquals(Optional.of(IMPORT_CLOSURE), finding.getPlacementMethod());
        assertEquals(2, finding.getMentioningOntologies().size());
    }

    @Test
    public void shouldDefaultAmbiguousTargetsToTheCheckedOntologyAndCapturePlacementChanges() throws Exception {
        OWLOntologyManager manager = OWLManager.createOWLOntologyManager();
        OWLDataFactory df = manager.getOWLDataFactory();
        OWLOntology root = manager.createOntology(IRI.create("http://example.org/root"));
        OWLOntology left = manager.createOntology(IRI.create("http://example.org/left"));
        OWLOntology right = manager.createOntology(IRI.create("http://example.org/right"));
        OWLClass entity = df.getOWLClass(IRI.create("urn:ambiguous"));
        for (OWLOntology member : new OWLOntology[]{left, right}) {
            manager.applyChange(new AddImport(root, df.getOWLImportsDeclaration(member.getOntologyID().getOntologyIRI().get())));
            manager.addAxiom(member, df.getOWLSubClassOfAxiom(entity, df.getOWLThing()));
        }
        MissingDeclarationFinding before = checker.check(root).getFindings().get(0);
        assertEquals(Optional.of(root.getOntologyID()), before.getPlacementOntology());
        assertEquals(Optional.of(CURRENT_ONTOLOGY_DEFAULT), before.getPlacementMethod());
        manager.applyChange(new AddImport(left, df.getOWLImportsDeclaration(right.getOntologyID().getOntologyIRI().get())));
        MissingDeclarationFinding after = checker.check(root).getFindings().get(0);
        assertEquals(Optional.of(right.getOntologyID()), after.getPlacementOntology());
        assertEquals(Optional.of(IMPORT_CLOSURE), after.getPlacementMethod());
        assertEquals(before.getMentioningOntologies(), after.getMentioningOntologies());
        assertNotEquals(before, after);
        assertEquals(Optional.of(root.getOntologyID()), before.getPlacementOntology());
        manager.applyChange(new AddImport(right, df.getOWLImportsDeclaration(left.getOntologyID().getOntologyIRI().get())));
        MissingDeclarationFinding cyclic = checker.check(root).getFindings().get(0);
        assertEquals(Optional.of(root.getOntologyID()), cyclic.getPlacementOntology());
        assertEquals(Optional.of(CURRENT_ONTOLOGY_DEFAULT), cyclic.getPlacementMethod());
    }

    @Test
    public void shouldSuggestTheNamespaceOwnerBeforeRootAndStayCleanAfterApplyingTheSuggestion() throws Exception {
        OWLOntology root = ambiguousMentions("http://example.org/owner#X", "http://example.org/owner");
        OWLOntologyManager manager = root.getOWLOntologyManager();
        OWLOntology owner = manager.getOntology(IRI.create("http://example.org/owner"));
        OWLClass entity = manager.getOWLDataFactory().getOWLClass(IRI.create("http://example.org/owner#X"));
        assertFalse(FirstMentionStrategy.over(root).resolve(entity).isPresent());
        Map<OWLOntology, Set<OWLAxiom>> before = axiomsByOntology(root);
        MissingDeclarationFinding finding = DeclarationChecker.forcingAllChecks().check(root).getMissing().getFindings().get(0);
        assertEquals(Optional.of(owner.getOntologyID()), finding.getPlacementOntology());
        assertEquals(Optional.of(OWNERSHIP_RULE), finding.getPlacementMethod());
        assertEquals(before, axiomsByOntology(root));
        DeclarationResolutionPlanner.Plan plan = new DeclarationResolutionPlanner(root, ontology -> true).plan(
                Collections.singletonList(finding), Collections.emptyList(), Collections.singletonMap(entity, owner));
        assertEquals(1, plan.getChanges().size());
        manager.applyChanges(plan.getChanges());
        assertTrue(owner.containsAxiom(manager.getOWLDataFactory().getOWLDeclarationAxiom(entity)));
        assertTrue(root.getDeclarationAxioms(entity).isEmpty());
        assertTrue(DeclarationChecker.forcingAllChecks().check(root).getMissing().isEmpty());
        assertTrue(DeclarationChecker.forcingAllChecks().check(root).getMisplaced().isEmpty());
    }

    @Test
    public void shouldKeepTheExistingOboRulePriorityWhenSelectingAnOwnerBeforeRoot() throws Exception {
        OWLOntology root = ambiguousMentions("http://purl.obolibrary.org/obo/GO_0006915",
                "http://purl.obolibrary.org/obo/go.owl");
        OWLOntologyManager manager = root.getOWLOntologyManager();
        OWLOntology namespaceOwner = manager.createOntology(IRI.create("http://purl.obolibrary.org/obo"));
        manager.applyChange(new AddImport(root, manager.getOWLDataFactory().getOWLImportsDeclaration(
                namespaceOwner.getOntologyID().getOntologyIRI().get())));
        MissingDeclarationFinding finding = new MissingDeclarationChecker(OwnershipRules::registered)
                .check(root).getFindings().get(0);
        assertEquals(Optional.of(manager.getOntology(IRI.create("http://purl.obolibrary.org/obo/go.owl"))
                .getOntologyID()), finding.getPlacementOntology());
        assertEquals(Optional.of(OWNERSHIP_RULE), finding.getPlacementMethod());
    }

    @Test
    public void shouldUseOnlyTheSuppliedRulesOncePerCheckAndReuseTheIndexForPunnedEntities() throws Exception {
        OWLOntology root = ambiguousMentions("http://example.org/owner#X", "http://example.org/owner");
        OWLOntologyManager manager = root.getOWLOntologyManager();
        OWLDataFactory factory = manager.getOWLDataFactory();
        IRI iri = IRI.create("http://example.org/owner#X");
        for (String name : new String[]{"A", "B"}) {
            manager.addAxiom(manager.getOntology(IRI.create("http://example.org/" + name)),
                    factory.getOWLClassAssertionAxiom(factory.getOWLClass(iri), factory.getOWLNamedIndividual(iri)));
        }
        for (MissingDeclarationFinding finding : new MissingDeclarationChecker(ImmutableList::of).check(root).getFindings()) {
            assertEquals(Optional.of(root.getOntologyID()), finding.getPlacementOntology());
            assertEquals(Optional.of(CURRENT_ONTOLOGY_DEFAULT), finding.getPlacementMethod());
        }
        AtomicInteger reads = new AtomicInteger();
        MissingDeclarationChecker configured = new MissingDeclarationChecker(() -> {
            assertEquals(1, reads.incrementAndGet());
            return OwnershipRules.registered();
        });
        OWLOntology observed = org.mockito.Mockito.spy(root);
        DeclarationIndex index = DeclarationIndex.over(observed);
        org.mockito.Mockito.clearInvocations(observed);
        List<MissingDeclarationFinding> findings = configured.check(index, root.getOntologyID()).getFindings();
        assertEquals(2, findings.size());
        for (MissingDeclarationFinding finding : findings) {
            assertEquals(Optional.of(manager.getOntology(IRI.create("http://example.org/owner")).getOntologyID()),
                    finding.getPlacementOntology());
            assertEquals(Optional.of(OWNERSHIP_RULE), finding.getPlacementMethod());
        }
        assertEquals(1, reads.get());
        org.mockito.Mockito.verifyNoInteractions(observed);
    }

    @Test
    public void shouldPreserveTheVersionedOwnerIdentityInTheSuggestion() throws Exception {
        OWLOntology root = ambiguousMentions("http://example.org/owner#X", "http://example.org/owner");
        OWLOntologyManager manager = root.getOWLOntologyManager();
        OWLOntology owner = manager.getOntology(IRI.create("http://example.org/owner"));
        OWLOntologyID versioned = new OWLOntologyID(IRI.create("http://example.org/owner"),
                IRI.create("http://example.org/owner/v1"));
        manager.applyChange(new SetOntologyID(owner, versioned));
        assertTrue(root.getImportsClosure().contains(owner));
        MissingDeclarationFinding finding = new MissingDeclarationChecker(OwnershipRules::registered)
                .check(root).getFindings().get(0);
        assertEquals(Optional.of(versioned), finding.getPlacementOntology());
        assertEquals(Optional.of(OWNERSHIP_RULE), finding.getPlacementMethod());
    }

    @Test
    public void shouldPreserveAnonymousAndVersionedCurrentOntologyDefaultsForPunnedEntities() throws Exception {
        OWLOntologyManager manager = OWLManager.createOWLOntologyManager();
        OWLDataFactory df = manager.getOWLDataFactory();
        OWLOntology anonymous = manager.createOntology();
        OWLOntology versioned = manager.createOntology(new OWLOntologyID(
                IRI.create("urn:current"), IRI.create("urn:current-version")));
        int ordinal = 0;
        for (OWLOntology root : new OWLOntology[]{anonymous, versioned}) {
            OWLOntology left = manager.createOntology(IRI.create("urn:left" + ordinal));
            OWLOntology right = manager.createOntology(IRI.create("urn:right" + ordinal++));
            IRI punned = IRI.create("urn:punned");
            OWLClass clazz = df.getOWLClass(punned);
            OWLNamedIndividual individual = df.getOWLNamedIndividual(punned);
            for (OWLOntology member : new OWLOntology[]{left, right}) {
                manager.applyChange(new AddImport(root,
                        df.getOWLImportsDeclaration(member.getOntologyID().getOntologyIRI().get())));
                manager.addAxiom(member, df.getOWLClassAssertionAxiom(clazz, individual));
            }
            List<MissingDeclarationFinding> findings = checker.check(root).getFindings();
            assertEquals(2, findings.size());
            for (MissingDeclarationFinding finding : findings) {
                assertEquals(Optional.of(root.getOntologyID()), finding.getPlacementOntology());
                assertEquals(Optional.of(CURRENT_ONTOLOGY_DEFAULT), finding.getPlacementMethod());
                assertEquals(2, finding.getMentioningOntologies().size());
                assertFalse(finding.getMentioningOntologies().contains(root.getOntologyID()));
            }
            assertTrue(root.getAxioms().isEmpty());
            assertEquals(1, left.getAxiomCount());
            assertEquals(1, right.getAxiomCount());
        }
    }

    @Test
    public void shouldReuseTheExistingIndexWithoutAnotherOntologyTraversal() throws Exception {
        OWLOntologyManager manager = OWLManager.createOWLOntologyManager();
        OWLDataFactory df = manager.getOWLDataFactory();
        OWLOntology root = manager.createOntology(IRI.create("urn:root"));
        manager.addAxiom(root, df.getOWLSubClassOfAxiom(df.getOWLClass(IRI.create("urn:entity")), df.getOWLThing()));
        OWLOntology observed = org.mockito.Mockito.spy(root);
        DeclarationIndex index = DeclarationIndex.over(observed);
        org.mockito.Mockito.clearInvocations(observed);
        MissingDeclarationFinding finding = checker.check(index, root.getOntologyID()).getFindings().get(0);
        assertEquals(Optional.of(root.getOntologyID()), finding.getPlacementOntology());
        // A unique first mention in root is not the current-ontology fallback, despite the same target.
        assertEquals(Optional.of(IMPORT_CLOSURE), finding.getPlacementMethod());
        org.mockito.Mockito.verifyNoInteractions(observed);
    }

    @Test
    public void shouldNotReportAnEntityDeclaredByAnImport() throws Exception {
        OWLOntology leaf = ClosureFixtures.threeLevelClosure();

        List<String> reported = names(checker.check(leaf));

        assertFalse(reported.contains(ClosureFixtures.BASE + "#A"));
        assertFalse(reported.contains(ClosureFixtures.BASE + "#p"));
    }

    @Test
    public void shouldNotReportALocallyDeclaredEntityAlsoDeclaredByAnImport() throws Exception {
        OWLOntologyManager m = OWLManager.createOWLOntologyManager();
        OWLDataFactory df = m.getOWLDataFactory();
        IRI baseIri = IRI.create("http://example.org/localbase");
        IRI moduleIri = IRI.create("http://example.org/localmodule");
        OWLOntology base = m.createOntology(baseIri);
        OWLOntology module = m.createOntology(moduleIri);
        m.applyChange(new AddImport(module, df.getOWLImportsDeclaration(baseIri)));
        OWLClass shared = df.getOWLClass(IRI.create(baseIri + "#Shared"));
        m.addAxiom(base, df.getOWLDeclarationAxiom(shared));
        m.addAxiom(module, df.getOWLDeclarationAxiom(shared));

        assertTrue(checker.check(module).isEmpty());
    }

    @Test
    public void shouldReturnAnEmptyReportForACleanOntology() throws Exception {
        OWLOntologyManager m = OWLManager.createOWLOntologyManager();
        OWLDataFactory df = m.getOWLDataFactory();
        OWLOntology o = m.createOntology(IRI.create("http://example.org/clean"));
        OWLClass a = df.getOWLClass(IRI.create("http://example.org/clean#A"));
        OWLClass b = df.getOWLClass(IRI.create("http://example.org/clean#B"));
        m.addAxiom(o, df.getOWLDeclarationAxiom(a));
        m.addAxiom(o, df.getOWLDeclarationAxiom(b));
        m.addAxiom(o, df.getOWLSubClassOfAxiom(a, b));

        MissingDeclarationReport report = checker.check(o);

        assertNotNull(report);
        assertTrue(report.isEmpty());
        assertTrue(report.getFindings().isEmpty());
    }

    @Test
    public void shouldReportAnEntityOnceWhenItIsUsedMultipleTimes() throws Exception {
        OWLOntologyManager m = OWLManager.createOWLOntologyManager();
        OWLDataFactory df = m.getOWLDataFactory();
        IRI upperIri = IRI.create("http://example.org/upper");
        IRI lowerIri = IRI.create("http://example.org/lower");
        OWLOntology upper = m.createOntology(upperIri);
        OWLOntology lower = m.createOntology(lowerIri);
        m.applyChange(new AddImport(lower, df.getOWLImportsDeclaration(upperIri)));
        OWLClass missing = df.getOWLClass(IRI.create("http://example.org/shared#Missing"));
        for (int i = 0; i < 3; i++) {
            OWLClass user = df.getOWLClass(IRI.create(upperIri + "#User" + i));
            m.addAxiom(upper, df.getOWLDeclarationAxiom(user));
            m.addAxiom(upper, df.getOWLSubClassOfAxiom(user, missing));
        }
        OWLClass alsoUses = df.getOWLClass(IRI.create(lowerIri + "#AlsoUses"));
        m.addAxiom(lower, df.getOWLDeclarationAxiom(alsoUses));
        m.addAxiom(lower, df.getOWLSubClassOfAxiom(alsoUses, missing));

        MissingDeclarationReport report = checker.check(lower);

        assertEquals(ImmutableList.of("http://example.org/shared#Missing"), names(report));
        assertEquals("both ontologies use it, so both are named",
                2, report.getFindings().get(0).getMentioningOntologies().size());
    }

    @Test
    public void shouldIncludeEntityTypeSeverityAndMentioningOntologiesInAFinding() throws Exception {
        OWLOntology leaf = ClosureFixtures.threeLevelClosure();
        OWLDataFactory df = leaf.getOWLOntologyManager().getOWLDataFactory();
        OWLClass ghost = df.getOWLClass(IRI.create(ClosureFixtures.MID + "#Ghost"));

        MissingDeclarationFinding finding = checker.check(leaf).getFindings().get(0);

        assertEquals(ghost, finding.getEntity());
        assertEquals(EntityType.CLASS, finding.getEntityType());
        assertEquals(DeclarationSeverity.ERROR, finding.getSeverity());
        assertEquals(1, finding.getMentioningOntologies().size());
        assertEquals(ClosureFixtures.MID, finding.getMentioningOntologies().iterator().next()
                .getOntologyIRI().get().toString());
        assertEquals(Optional.of(finding.getMentioningOntologies().iterator().next()), finding.getPlacementOntology());
    }

    @Test
    public void shouldReturnTheSameOrderedFindingsAcrossRuns() throws Exception {
        OWLOntology o = manyUndeclaredTerms();

        MissingDeclarationReport first = checker.check(o);
        MissingDeclarationReport second = checker.check(o);

        assertEquals(first.getFindings(), second.getFindings());
        assertEquals(names(first), names(second));
    }

    @Test
    public void shouldOrderFindingsByIri() throws Exception {
        OWLOntology o = manyUndeclaredTerms();

        List<String> reported = names(checker.check(o));

        List<String> sorted = new ArrayList<>(reported);
        sorted.sort(String::compareTo);
        assertEquals("the order is imposed by sorting, not taken from a hash set",
                sorted, reported);
        assertTrue(reported.size() > 10);
    }

    @Test
    public void shouldReportOnlyTheUndeclaredEntityForAPunnedIri() throws Exception {
        OWLOntologyManager m = OWLManager.createOWLOntologyManager();
        OWLDataFactory df = m.getOWLDataFactory();
        OWLOntology o = m.createOntology(IRI.create("http://example.org/pun"));
        IRI shared = IRI.create("http://example.org/pun#Thing");
        OWLClass asClass = df.getOWLClass(shared);
        OWLNamedIndividual asIndividual = df.getOWLNamedIndividual(shared);
        m.addAxiom(o, df.getOWLDeclarationAxiom(asClass));
        m.addAxiom(o, df.getOWLClassAssertionAxiom(asClass, asIndividual));

        MissingDeclarationReport report = checker.check(o);

        assertEquals(1, report.size());
        MissingDeclarationFinding finding = report.getFindings().get(0);
        assertEquals(asIndividual, finding.getEntity());
        assertEquals(EntityType.NAMED_INDIVIDUAL, finding.getEntityType());
        assertEquals(DeclarationSeverity.WARNING, finding.getSeverity());
    }

    @Test
    public void shouldReportAnAnnotationPropertyUsedOnlyInAnOntologyAnnotation() throws Exception {
        OWLOntologyManager m = OWLManager.createOWLOntologyManager();
        OWLDataFactory df = m.getOWLDataFactory();
        OWLOntology o = m.createOntology(IRI.create("http://example.org/ann"));
        OWLAnnotationProperty note =
                df.getOWLAnnotationProperty(IRI.create("http://example.org/ann#note"));
        m.applyChange(new AddOntologyAnnotation(o, df.getOWLAnnotation(note, df.getOWLLiteral("x"))));

        assertEquals(ImmutableList.of("http://example.org/ann#note"), names(checker.check(o)));
    }

    @Test
    public void shouldNotReportAnIriUsedOnlyAsAnAnnotationValue() throws Exception {
        OWLOntologyManager m = OWLManager.createOWLOntologyManager();
        OWLDataFactory df = m.getOWLDataFactory();
        OWLOntology o = m.createOntology(IRI.create("http://example.org/annval"));
        OWLClass subject = df.getOWLClass(IRI.create("http://example.org/annval#A"));
        m.addAxiom(o, df.getOWLDeclarationAxiom(subject));
        m.addAxiom(o, df.getOWLAnnotationAssertionAxiom(df.getRDFSSeeAlso(), subject.getIRI(),
                IRI.create("http://example.org/annval#B")));

        // A name in this position carries no kind, so OWL does not treat it as a term at all.
        // The check cannot see it, which is an accepted limit rather than a fault.
        assertFalse(names(checker.check(o)).contains("http://example.org/annval#B"));
        assertTrue(checker.check(o).isEmpty());
    }

    @Test
    public void shouldClassifyAnUndeclaredEntityByItsTypeWhateverItsNamespace() throws Exception {
        OWLOntologyManager m = OWLManager.createOWLOntologyManager();
        OWLDataFactory df = m.getOWLDataFactory();
        OWLOntology o = m.createOntology(IRI.create("http://example.org/mixed"));
        OWLClass subject = df.getOWLClass(IRI.create("http://example.org/mixed#A"));
        m.addAxiom(o, df.getOWLDeclarationAxiom(subject));

        // Three undeclared annotation properties: two borrowed from external vocabularies, one the
        // author's own. OWL requires all three declarations, so all three are errors. Downgrading
        // the borrowed ones implied the author was not expected to act, but importing the
        // vocabulary that declares them is exactly what the author would do.
        String[] properties = {
                "http://purl.org/dc/terms/title",
                "http://www.w3.org/2004/02/skos/core#prefLabel",
                "http://example.org/mixed#note" };
        for (String property : properties) {
            m.addAxiom(o, df.getOWLAnnotationAssertionAxiom(
                    df.getOWLAnnotationProperty(IRI.create(property)),
                    subject.getIRI(), df.getOWLLiteral("v")));
        }

        MissingDeclarationReport report = checker.check(o);

        assertEquals(ImmutableList.of(
                        "http://example.org/mixed#note",
                        "http://purl.org/dc/terms/title",
                        "http://www.w3.org/2004/02/skos/core#prefLabel"),
                names(report.getFindings(DeclarationSeverity.ERROR)));
        assertTrue(report.getFindings(DeclarationSeverity.WARNING).isEmpty());
    }

    @Test
    public void shouldClassifyAnUndeclaredIndividualAsAWarningWhateverItsNamespace() throws Exception {
        OWLOntologyManager m = OWLManager.createOWLOntologyManager();
        OWLDataFactory df = m.getOWLDataFactory();
        OWLOntology o = m.createOntology(IRI.create("http://example.org/people"));
        OWLClass person = df.getOWLClass(IRI.create("http://example.org/people#Person"));
        m.addAxiom(o, df.getOWLDeclarationAxiom(person));
        String[] individuals = {
                "http://example.org/people#ada",
                "http://www.w3.org/2004/02/skos/core#grace",
                "http://purl.org/dc/terms/alan" };
        for (String individual : individuals) {
            m.addAxiom(o, df.getOWLClassAssertionAxiom(
                    person, df.getOWLNamedIndividual(IRI.create(individual))));
        }

        MissingDeclarationReport report = checker.check(o);

        assertEquals(3, report.getFindings(DeclarationSeverity.WARNING).size());
        assertTrue(report.getFindings(DeclarationSeverity.ERROR).isEmpty());
    }

    @Test
    public void shouldClassifyAnOboTermAsAnError() throws Exception {
        OWLOntologyManager m = OWLManager.createOWLOntologyManager();
        OWLDataFactory df = m.getOWLDataFactory();
        OWLOntology o = m.createOntology(IRI.create("http://purl.obolibrary.org/obo/mine.owl"));
        OWLClass declared = df.getOWLClass(IRI.create("http://purl.obolibrary.org/obo/MINE_0000001"));
        OWLClass missing = df.getOWLClass(IRI.create("http://purl.obolibrary.org/obo/GO_0008150"));
        m.addAxiom(o, df.getOWLDeclarationAxiom(declared));
        m.addAxiom(o, df.getOWLSubClassOfAxiom(declared, missing));

        MissingDeclarationReport report = checker.check(o);

        assertEquals(1, report.size());
        assertEquals(DeclarationSeverity.ERROR, report.getFindings().get(0).getSeverity());
    }

    @Test
    public void shouldNotLetAFindingChangeWhenAReferringOntologyIsRenamed() throws Exception {
        OWLOntologyManager m = OWLManager.createOWLOntologyManager();
        OWLDataFactory df = m.getOWLDataFactory();
        IRI originalIri = IRI.create("http://example.org/renamed");
        OWLOntology o = m.createOntology(originalIri);
        OWLClass declared = df.getOWLClass(IRI.create("http://example.org/renamed#A"));
        OWLClass undeclared = df.getOWLClass(IRI.create("http://example.org/renamed#B"));
        m.addAxiom(o, df.getOWLDeclarationAxiom(declared));
        m.addAxiom(o, df.getOWLSubClassOfAxiom(declared, undeclared));

        MissingDeclarationFinding finding = checker.check(o).getFindings().get(0);
        OWLOntologyID originalId = o.getOntologyID();
        int hashBeforeRename = finding.hashCode();

        // An ontology is mutable, and renaming it changes the identity it answers with. A finding
        // that held the ontology itself would silently start reporting the new name; one that holds
        // the identifier reports what was true when the check ran.
        m.applyChange(new SetOntologyID(o, IRI.create("http://example.org/renamed-later")));

        assertNotEquals(originalId, o.getOntologyID());
        assertEquals(ImmutableList.of(originalId),
                ImmutableList.copyOf(finding.getMentioningOntologies()));
        assertEquals(hashBeforeRename, finding.hashCode());
    }

    @Test
    public void shouldDeriveEveryFindingsEntityTypeFromItsEntity() throws Exception {
        OWLOntologyManager m = OWLManager.createOWLOntologyManager();
        OWLDataFactory df = m.getOWLDataFactory();
        OWLOntology o = m.createOntology(IRI.create("http://example.org/kinds"));
        OWLClass subject = df.getOWLClass(IRI.create("http://example.org/kinds#Subject"));
        OWLObjectProperty objectProperty =
                df.getOWLObjectProperty(IRI.create("http://example.org/kinds#p"));
        OWLDataProperty dataProperty = df.getOWLDataProperty(IRI.create("http://example.org/kinds#d"));
        OWLDatatype datatype = df.getOWLDatatype(IRI.create("http://example.org/kinds#Measure"));
        OWLNamedIndividual individual =
                df.getOWLNamedIndividual(IRI.create("http://example.org/kinds#i"));
        OWLAnnotationProperty annotationProperty =
                df.getOWLAnnotationProperty(IRI.create("http://example.org/kinds#note"));
        m.addAxiom(o, df.getOWLDeclarationAxiom(subject));
        m.addAxiom(o, df.getOWLSubClassOfAxiom(subject,
                df.getOWLObjectSomeValuesFrom(objectProperty, df.getOWLThing())));
        m.addAxiom(o, df.getOWLDataPropertyAssertionAxiom(dataProperty, individual,
                df.getOWLLiteral("1", datatype)));
        m.addAxiom(o, df.getOWLAnnotationAssertionAxiom(annotationProperty, subject.getIRI(),
                df.getOWLLiteral("n")));

        List<MissingDeclarationFinding> findings = checker.check(o).getFindings();

        assertEquals(5, findings.size());
        for (MissingDeclarationFinding finding : findings) {
            assertEquals(finding.getEntity().toString(),
                    finding.getEntity().getEntityType(), finding.getEntityType());
        }
    }

    @Test
    public void shouldLeaveEveryOntologyInTheClosureUnchanged() throws Exception {
        OWLOntology leaf = ClosureFixtures.threeLevelClosure();
        Map<OWLOntology, Set<OWLAxiom>> before = axiomsByOntology(leaf);

        checker.check(leaf);

        // The check reads only. Nothing is added, and in particular the declarations it
        // reports as missing are not quietly supplied.
        assertEquals(before, axiomsByOntology(leaf));
    }

    private static OWLOntology ambiguousMentions(String entityIri, String ownerIri) throws Exception {
        OWLOntologyManager manager = OWLManager.createOWLOntologyManager();
        OWLDataFactory factory = manager.getOWLDataFactory();
        OWLOntology root = manager.createOntology(IRI.create("http://example.org/root"));
        OWLOntology owner = manager.createOntology(IRI.create(ownerIri));
        manager.applyChange(new AddImport(root, factory.getOWLImportsDeclaration(owner.getOntologyID().getOntologyIRI().get())));
        OWLClass entity = factory.getOWLClass(IRI.create(entityIri));
        for (String name : new String[]{"A", "B"}) {
            OWLOntology member = manager.createOntology(IRI.create("http://example.org/" + name));
            manager.applyChange(new AddImport(root, factory.getOWLImportsDeclaration(member.getOntologyID().getOntologyIRI().get())));
            manager.addAxiom(member, factory.getOWLSubClassOfAxiom(entity, factory.getOWLThing()));
        }
        return root;
    }

    private static Map<OWLOntology, Set<OWLAxiom>> axiomsByOntology(OWLOntology root) {
        Map<OWLOntology, Set<OWLAxiom>> axioms = new HashMap<>();
        for (OWLOntology o : root.getImportsClosure()) {
            axioms.put(o, new HashSet<>(o.getAxioms()));
        }
        return axioms;
    }

    private static OWLOntology manyUndeclaredTerms() throws Exception {
        OWLOntologyManager m = OWLManager.createOWLOntologyManager();
        OWLDataFactory df = m.getOWLDataFactory();
        OWLOntology o = m.createOntology(IRI.create("http://example.org/many"));
        OWLClass anchor = df.getOWLClass(IRI.create("http://example.org/many#Anchor"));
        m.addAxiom(o, df.getOWLDeclarationAxiom(anchor));
        for (int i = 0; i < 40; i++) {
            OWLClass missing = df.getOWLClass(IRI.create(String.format("http://example.org/many#M%02d", i)));
            m.addAxiom(o, df.getOWLSubClassOfAxiom(anchor, missing));
        }
        return o;
    }

    private static List<String> names(MissingDeclarationReport report) {
        return names(report.getFindings());
    }

    private static List<String> names(List<MissingDeclarationFinding> findings) {
        return findings.stream()
                .map(f -> f.getEntity().getIRI().toString())
                .collect(Collectors.toList());
    }
}
