package org.protege.ai.core;

import jakarta.json.JsonObject;
import jakarta.json.JsonValue;
import org.glassfish.json.JsonProviderImpl;
import org.semanticweb.owlapi.change.*;
import org.semanticweb.owlapi.model.*;
import org.semanticweb.owlapi.model.parameters.Imports;

import java.io.StringWriter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Output-only structural OWL JSON, version 1. Uses OWL API visitors and JSON-P, not Jackson.
 * Covers the standard OWL API 5.5.1 object/change/change-data visitor families.
 * Ontologies include local axioms, annotations and import IRIs, never imported graphs or managers.
 * Callers must provide a consistent read view of mutable ontologies. Serialization never applies changes.
 * Anonymous ontology IDs are document-local references, not cross-session identifiers.
 */
public final class OwlJsonSerializer {
    private final int maxDepth;
    private final long maxValues;

    public OwlJsonSerializer() {
        this(256, 1_000_000);
    }

    /** Limits cause an exception, never silent truncation or a partial JSON result. */
    public OwlJsonSerializer(int maxDepth, long maxValues) {
        if (maxDepth < 1 || maxValues < 1) {
            throw new IllegalArgumentException("Serialization limits must be positive");
        }
        this.maxDepth = maxDepth;
        this.maxValues = maxValues;
    }

    public String serialize(OWLObject value) { return document(value); }
    public String serialize(OWLOntologyChange value) { return document(value); }
    public String serialize(OWLOntologyChangeData value) { return document(value); }
    public String serialize(OWLOntologyID value) { return document(value); }
    public String serialize(OWLImportsDeclaration value) { return document(value); }
    public String serialize(OWLOntologyChangeRecord value) { return document(value); }

    /** Recognizes declared OWL families, not arbitrary Java beans. Unknown visitor dispatch fails explicitly. */
    public static boolean supports(Class<?> type) {
        Objects.requireNonNull(type);
        return OWLObject.class.isAssignableFrom(type) || OWLOntologyChange.class.isAssignableFrom(type)
                || OWLOntologyChangeData.class.isAssignableFrom(type) || type == OWLOntologyID.class
                || OWLImportsDeclaration.class.isAssignableFrom(type) || type == OWLOntologyChangeRecord.class;
    }

    private String document(Object root) {
        var encoder = new Encoder(maxDepth, maxValues);
        var document = encoder.json.createObjectBuilder().add("formatVersion", 1)
                .add("value", encoder.value(Objects.requireNonNull(root, "OWL value must not be null"))).build();
        var text = new StringWriter();
        try (var writer = encoder.json.createWriter(text)) {
            writer.writeObject(document);
        }
        return text.toString();
    }

    private static final class Encoder implements OWLObjectVisitorEx<JsonObject>,
            OWLOntologyChangeVisitorEx<JsonObject>, OWLOntologyChangeDataVisitor<JsonObject> {
        private final JsonProviderImpl json = new JsonProviderImpl();
        private final Map<OWLOntologyID, String> anonymousOntologies = new HashMap<>();
        private final int maxDepth;
        private final long maxValues;
        private int depth;
        private long values;

        Encoder(int maxDepth, long maxValues) { this.maxDepth = maxDepth; this.maxValues = maxValues; }

        @Override
        public <T> JsonObject doDefault(T value) {
            throw new IllegalArgumentException("Unsupported OWL visitor dispatch: " + value.getClass().getName());
        }

        private JsonValue value(Object value) {
            if (++values > maxValues) { throw new IllegalArgumentException("OWL JSON value limit exceeded"); }
            if (++depth > maxDepth) { throw new IllegalArgumentException("OWL JSON depth limit exceeded"); }
            try {
                if (value instanceof JsonValue node) return node;
                if (value instanceof String text) return json.createValue(text);
                if (value instanceof Integer number) return json.createValue(number);
                if (value instanceof OWLObject object) return visited(object.accept(this), value);
                if (value instanceof OWLOntologyChange change) return visited(change.accept(this), value);
                if (value instanceof OWLOntologyChangeData data) return visited(data.accept(this), value);
                if (value instanceof OWLOntologyID id) return ontologyId(id);
                if (value instanceof OWLImportsDeclaration imported) return object("OWLImportsDeclaration", "iri", imported.getIRI().toString());
                if (value instanceof OWLOntologyChangeRecord record) return object("OWLOntologyChangeRecord", "ontologyId", record.getOntologyID(), "data", record.getData());
                if (value instanceof List<?> list) {
                    var array = json.createArrayBuilder();
                    list.forEach(item -> array.add(value(Objects.requireNonNull(item, "Null OWL component"))));
                    return array.build();
                }
                throw new IllegalArgumentException("Unsupported OWL component: " + (value == null ? "null" : value.getClass().getName()));
            } finally { depth--; }
        }

        private JsonObject visited(JsonObject result, Object value) {
            if (result == null) throw new IllegalArgumentException("Unsupported OWL visitor dispatch: " + value.getClass().getName());
            return result;
        }

        private JsonObject object(String type, Object... fields) {
            var node = json.createObjectBuilder().add("type", type);
            for (int i = 0; i < fields.length; i += 2) node.add((String) fields[i], value(fields[i + 1]));
            return node.build();
        }

        private JsonObject axiom(String type, OWLAxiom axiom, Object... fields) {
            var node = json.createObjectBuilder(object(type, fields));
            node.add("annotations", value(set(axiom.annotations())));
            return node.build();
        }

        private List<? extends OWLObject> set(Stream<? extends OWLObject> items) {
            return items.sorted().toList();
        }

        private JsonObject ontologyId(OWLOntologyID id) {
            var node = json.createObjectBuilder().add("type", "OWLOntologyID");
            id.getOntologyIRI().ifPresent(iri -> node.add("ontologyIri", iri.toString()));
            id.getVersionIRI().ifPresent(iri -> node.add("versionIri", iri.toString()));
            if (id.isAnonymous()) node.add("anonymousId", anonymousOntologies.computeIfAbsent(id, ignored -> "_:ontology" + (anonymousOntologies.size() + 1)));
            return node.build();
        }

        private JsonObject change(String type, OWLOntologyChange change) {
            return object(type, "targetOntology", change.getOntology().getOntologyID(), "data", change.getChangeData());
        }

        @Override public JsonObject visit(IRI x) { return object("IRI", "iri", x.toString()); }
        @Override public JsonObject visit(OWLClass x) { return object("OWLClass", "iri", x.getIRI().toString()); }
        @Override public JsonObject visit(OWLObjectProperty x) { return object("OWLObjectProperty", "iri", x.getIRI().toString()); }
        @Override public JsonObject visit(OWLDataProperty x) { return object("OWLDataProperty", "iri", x.getIRI().toString()); }
        @Override public JsonObject visit(OWLAnnotationProperty x) { return object("OWLAnnotationProperty", "iri", x.getIRI().toString()); }
        @Override public JsonObject visit(OWLNamedIndividual x) { return object("OWLNamedIndividual", "iri", x.getIRI().toString()); }
        @Override public JsonObject visit(OWLDatatype x) { return object("OWLDatatype", "iri", x.getIRI().toString()); }
        @Override public JsonObject visit(OWLAnonymousIndividual x) { return object("OWLAnonymousIndividual", "id", x.getID().getID()); }
        @Override public JsonObject visit(OWLLiteral x) { return object("OWLLiteral", "lexicalForm", x.getLiteral(), "datatypeIri", x.getDatatype().getIRI().toString(), "language", x.getLang()); }
        @Override public JsonObject visit(OWLAnnotation x) { return object("OWLAnnotation", "property", x.getProperty(), "value", x.getValue(), "annotations", set(x.annotations())); }
        @Override public JsonObject visit(OWLObjectInverseOf x) { return object("OWLObjectInverseOf", "property", x.getInverse()); }
        @Override public JsonObject visit(OWLObjectIntersectionOf x) { return object("OWLObjectIntersectionOf", "operands", set(x.operands())); }
        @Override public JsonObject visit(OWLObjectUnionOf x) { return object("OWLObjectUnionOf", "operands", set(x.operands())); }
        @Override public JsonObject visit(OWLObjectComplementOf x) { return object("OWLObjectComplementOf", "operand", x.getOperand()); }
        @Override public JsonObject visit(OWLObjectSomeValuesFrom x) { return object("OWLObjectSomeValuesFrom", "property", x.getProperty(), "filler", x.getFiller()); }
        @Override public JsonObject visit(OWLObjectAllValuesFrom x) { return object("OWLObjectAllValuesFrom", "property", x.getProperty(), "filler", x.getFiller()); }
        @Override public JsonObject visit(OWLObjectHasValue x) { return object("OWLObjectHasValue", "property", x.getProperty(), "value", x.getFiller()); }
        @Override public JsonObject visit(OWLObjectMinCardinality x) { return object("OWLObjectMinCardinality", "cardinality", x.getCardinality(), "property", x.getProperty(), "filler", x.getFiller()); }
        @Override public JsonObject visit(OWLObjectExactCardinality x) { return object("OWLObjectExactCardinality", "cardinality", x.getCardinality(), "property", x.getProperty(), "filler", x.getFiller()); }
        @Override public JsonObject visit(OWLObjectMaxCardinality x) { return object("OWLObjectMaxCardinality", "cardinality", x.getCardinality(), "property", x.getProperty(), "filler", x.getFiller()); }
        @Override public JsonObject visit(OWLObjectHasSelf x) { return object("OWLObjectHasSelf", "property", x.getProperty()); }
        @Override public JsonObject visit(OWLObjectOneOf x) { return object("OWLObjectOneOf", "individuals", set(x.individuals())); }
        @Override public JsonObject visit(OWLDataSomeValuesFrom x) { return object("OWLDataSomeValuesFrom", "property", x.getProperty(), "filler", x.getFiller()); }
        @Override public JsonObject visit(OWLDataAllValuesFrom x) { return object("OWLDataAllValuesFrom", "property", x.getProperty(), "filler", x.getFiller()); }
        @Override public JsonObject visit(OWLDataHasValue x) { return object("OWLDataHasValue", "property", x.getProperty(), "value", x.getFiller()); }
        @Override public JsonObject visit(OWLDataMinCardinality x) { return object("OWLDataMinCardinality", "cardinality", x.getCardinality(), "property", x.getProperty(), "filler", x.getFiller()); }
        @Override public JsonObject visit(OWLDataExactCardinality x) { return object("OWLDataExactCardinality", "cardinality", x.getCardinality(), "property", x.getProperty(), "filler", x.getFiller()); }
        @Override public JsonObject visit(OWLDataMaxCardinality x) { return object("OWLDataMaxCardinality", "cardinality", x.getCardinality(), "property", x.getProperty(), "filler", x.getFiller()); }
        @Override public JsonObject visit(OWLDataIntersectionOf x) { return object("OWLDataIntersectionOf", "operands", set(x.operands())); }
        @Override public JsonObject visit(OWLDataUnionOf x) { return object("OWLDataUnionOf", "operands", set(x.operands())); }
        @Override public JsonObject visit(OWLDataComplementOf x) { return object("OWLDataComplementOf", "operand", x.getDataRange()); }
        @Override public JsonObject visit(OWLDataOneOf x) { return object("OWLDataOneOf", "values", set(x.values())); }
        @Override public JsonObject visit(OWLDatatypeRestriction x) { return object("OWLDatatypeRestriction", "datatype", x.getDatatype(), "facets", set(x.facetRestrictions())); }
        @Override public JsonObject visit(OWLFacetRestriction x) { return object("OWLFacetRestriction", "facetIri", x.getFacet().getIRI().toString(), "value", x.getFacetValue()); }
        @Override public JsonObject visit(OWLDeclarationAxiom x) { return axiom("OWLDeclarationAxiom", x, "entity", x.getEntity()); }
        @Override public JsonObject visit(OWLSubClassOfAxiom x) { return axiom("OWLSubClassOfAxiom", x, "subClass", x.getSubClass(), "superClass", x.getSuperClass()); }
        @Override public JsonObject visit(OWLEquivalentClassesAxiom x) { return axiom("OWLEquivalentClassesAxiom", x, "classes", set(x.classExpressions())); }
        @Override public JsonObject visit(OWLDisjointClassesAxiom x) { return axiom("OWLDisjointClassesAxiom", x, "classes", set(x.classExpressions())); }
        @Override public JsonObject visit(OWLDisjointUnionAxiom x) { return axiom("OWLDisjointUnionAxiom", x, "class", x.getOWLClass(), "classes", set(x.classExpressions())); }
        @Override public JsonObject visit(OWLClassAssertionAxiom x) { return axiom("OWLClassAssertionAxiom", x, "individual", x.getIndividual(), "classExpression", x.getClassExpression()); }
        @Override public JsonObject visit(OWLSameIndividualAxiom x) { return axiom("OWLSameIndividualAxiom", x, "individuals", set(x.individuals())); }
        @Override public JsonObject visit(OWLDifferentIndividualsAxiom x) { return axiom("OWLDifferentIndividualsAxiom", x, "individuals", set(x.individuals())); }
        @Override public JsonObject visit(OWLObjectPropertyAssertionAxiom x) { return axiom("OWLObjectPropertyAssertionAxiom", x, "subject", x.getSubject(), "property", x.getProperty(), "object", x.getObject()); }
        @Override public JsonObject visit(OWLNegativeObjectPropertyAssertionAxiom x) { return axiom("OWLNegativeObjectPropertyAssertionAxiom", x, "subject", x.getSubject(), "property", x.getProperty(), "object", x.getObject()); }
        @Override public JsonObject visit(OWLDataPropertyAssertionAxiom x) { return axiom("OWLDataPropertyAssertionAxiom", x, "subject", x.getSubject(), "property", x.getProperty(), "value", x.getObject()); }
        @Override public JsonObject visit(OWLNegativeDataPropertyAssertionAxiom x) { return axiom("OWLNegativeDataPropertyAssertionAxiom", x, "subject", x.getSubject(), "property", x.getProperty(), "value", x.getObject()); }
        @Override public JsonObject visit(OWLSubObjectPropertyOfAxiom x) { return axiom("OWLSubObjectPropertyOfAxiom", x, "subProperty", x.getSubProperty(), "superProperty", x.getSuperProperty()); }
        @Override public JsonObject visit(OWLSubDataPropertyOfAxiom x) { return axiom("OWLSubDataPropertyOfAxiom", x, "subProperty", x.getSubProperty(), "superProperty", x.getSuperProperty()); }
        @Override public JsonObject visit(OWLSubPropertyChainOfAxiom x) { return axiom("OWLSubPropertyChainOfAxiom", x, "chain", x.getPropertyChain(), "superProperty", x.getSuperProperty()); }
        @Override public JsonObject visit(OWLEquivalentObjectPropertiesAxiom x) { return axiom("OWLEquivalentObjectPropertiesAxiom", x, "properties", set(x.properties())); }
        @Override public JsonObject visit(OWLDisjointObjectPropertiesAxiom x) { return axiom("OWLDisjointObjectPropertiesAxiom", x, "properties", set(x.properties())); }
        @Override public JsonObject visit(OWLEquivalentDataPropertiesAxiom x) { return axiom("OWLEquivalentDataPropertiesAxiom", x, "properties", set(x.properties())); }
        @Override public JsonObject visit(OWLDisjointDataPropertiesAxiom x) { return axiom("OWLDisjointDataPropertiesAxiom", x, "properties", set(x.properties())); }
        @Override public JsonObject visit(OWLInverseObjectPropertiesAxiom x) { return axiom("OWLInverseObjectPropertiesAxiom", x, "properties", set(x.properties())); }
        @Override public JsonObject visit(OWLObjectPropertyDomainAxiom x) { return axiom("OWLObjectPropertyDomainAxiom", x, "property", x.getProperty(), "domain", x.getDomain()); }
        @Override public JsonObject visit(OWLObjectPropertyRangeAxiom x) { return axiom("OWLObjectPropertyRangeAxiom", x, "property", x.getProperty(), "range", x.getRange()); }
        @Override public JsonObject visit(OWLDataPropertyDomainAxiom x) { return axiom("OWLDataPropertyDomainAxiom", x, "property", x.getProperty(), "domain", x.getDomain()); }
        @Override public JsonObject visit(OWLDataPropertyRangeAxiom x) { return axiom("OWLDataPropertyRangeAxiom", x, "property", x.getProperty(), "range", x.getRange()); }
        @Override public JsonObject visit(OWLFunctionalObjectPropertyAxiom x) { return axiom("OWLFunctionalObjectPropertyAxiom", x, "property", x.getProperty()); }
        @Override public JsonObject visit(OWLInverseFunctionalObjectPropertyAxiom x) { return axiom("OWLInverseFunctionalObjectPropertyAxiom", x, "property", x.getProperty()); }
        @Override public JsonObject visit(OWLReflexiveObjectPropertyAxiom x) { return axiom("OWLReflexiveObjectPropertyAxiom", x, "property", x.getProperty()); }
        @Override public JsonObject visit(OWLIrreflexiveObjectPropertyAxiom x) { return axiom("OWLIrreflexiveObjectPropertyAxiom", x, "property", x.getProperty()); }
        @Override public JsonObject visit(OWLSymmetricObjectPropertyAxiom x) { return axiom("OWLSymmetricObjectPropertyAxiom", x, "property", x.getProperty()); }
        @Override public JsonObject visit(OWLAsymmetricObjectPropertyAxiom x) { return axiom("OWLAsymmetricObjectPropertyAxiom", x, "property", x.getProperty()); }
        @Override public JsonObject visit(OWLTransitiveObjectPropertyAxiom x) { return axiom("OWLTransitiveObjectPropertyAxiom", x, "property", x.getProperty()); }
        @Override public JsonObject visit(OWLFunctionalDataPropertyAxiom x) { return axiom("OWLFunctionalDataPropertyAxiom", x, "property", x.getProperty()); }
        @Override public JsonObject visit(OWLHasKeyAxiom x) { return axiom("OWLHasKeyAxiom", x, "classExpression", x.getClassExpression(), "objectProperties", set(x.objectPropertyExpressions()), "dataProperties", set(x.dataPropertyExpressions())); }
        @Override public JsonObject visit(OWLDatatypeDefinitionAxiom x) { return axiom("OWLDatatypeDefinitionAxiom", x, "datatype", x.getDatatype(), "dataRange", x.getDataRange()); }
        @Override public JsonObject visit(OWLAnnotationAssertionAxiom x) { return axiom("OWLAnnotationAssertionAxiom", x, "subject", x.getSubject(), "property", x.getProperty(), "value", x.getValue()); }
        @Override public JsonObject visit(OWLSubAnnotationPropertyOfAxiom x) { return axiom("OWLSubAnnotationPropertyOfAxiom", x, "subProperty", x.getSubProperty(), "superProperty", x.getSuperProperty()); }
        @Override public JsonObject visit(OWLAnnotationPropertyDomainAxiom x) { return axiom("OWLAnnotationPropertyDomainAxiom", x, "property", x.getProperty(), "domain", x.getDomain()); }
        @Override public JsonObject visit(OWLAnnotationPropertyRangeAxiom x) { return axiom("OWLAnnotationPropertyRangeAxiom", x, "property", x.getProperty(), "range", x.getRange()); }
        @Override public JsonObject visit(SWRLRule x) { return axiom("SWRLRule", x, "body", set(x.body()), "head", set(x.head())); }
        @Override public JsonObject visit(SWRLClassAtom x) { return object("SWRLClassAtom", "predicate", x.getPredicate(), "argument", x.getArgument()); }
        @Override public JsonObject visit(SWRLDataRangeAtom x) { return object("SWRLDataRangeAtom", "predicate", x.getPredicate(), "argument", x.getArgument()); }
        @Override public JsonObject visit(SWRLObjectPropertyAtom x) { return object("SWRLObjectPropertyAtom", "predicate", x.getPredicate(), "firstArgument", x.getFirstArgument(), "secondArgument", x.getSecondArgument()); }
        @Override public JsonObject visit(SWRLDataPropertyAtom x) { return object("SWRLDataPropertyAtom", "predicate", x.getPredicate(), "firstArgument", x.getFirstArgument(), "secondArgument", x.getSecondArgument()); }
        @Override public JsonObject visit(SWRLBuiltInAtom x) { return object("SWRLBuiltInAtom", "predicate", x.getPredicate(), "arguments", x.getArguments()); }
        @Override public JsonObject visit(SWRLSameIndividualAtom x) { return object("SWRLSameIndividualAtom", "firstArgument", x.getFirstArgument(), "secondArgument", x.getSecondArgument()); }
        @Override public JsonObject visit(SWRLDifferentIndividualsAtom x) { return object("SWRLDifferentIndividualsAtom", "firstArgument", x.getFirstArgument(), "secondArgument", x.getSecondArgument()); }
        @Override public JsonObject visit(SWRLVariable x) { return object("SWRLVariable", "iri", x.getIRI().toString()); }
        @Override public JsonObject visit(SWRLIndividualArgument x) { return object("SWRLIndividualArgument", "individual", x.getIndividual()); }
        @Override public JsonObject visit(SWRLLiteralArgument x) { return object("SWRLLiteralArgument", "literal", x.getLiteral()); }
        @Override public JsonObject visit(OWLOntology x) { return object("OWLOntology", "id", x.getOntologyID(), "imports", x.importsDeclarations().sorted((a, b) -> a.getIRI().compareTo(b.getIRI())).toList(), "annotations", set(x.annotations()), "axioms", set(x.axioms(Imports.EXCLUDED))); }

        @Override public JsonObject visit(AddAxiom x) { return change("AddAxiom", x); }
        @Override public JsonObject visit(RemoveAxiom x) { return change("RemoveAxiom", x); }
        @Override public JsonObject visit(AddImport x) { return change("AddImport", x); }
        @Override public JsonObject visit(RemoveImport x) { return change("RemoveImport", x); }
        @Override public JsonObject visit(AddOntologyAnnotation x) { return change("AddOntologyAnnotation", x); }
        @Override public JsonObject visit(RemoveOntologyAnnotation x) { return change("RemoveOntologyAnnotation", x); }
        @Override public JsonObject visit(SetOntologyID x) { return object("SetOntologyID", "targetOntology", x.getOntology().getOntologyID(), "originalOntologyId", x.getOriginalOntologyID(), "data", x.getChangeData()); }
        @Override public JsonObject visit(AddAxiomData x) { return object("AddAxiomData", "axiom", x.getAxiom()); }
        @Override public JsonObject visit(RemoveAxiomData x) { return object("RemoveAxiomData", "axiom", x.getAxiom()); }
        @Override public JsonObject visit(AddImportData x) { return object("AddImportData", "declaration", x.getDeclaration()); }
        @Override public JsonObject visit(RemoveImportData x) { return object("RemoveImportData", "declaration", x.getDeclaration()); }
        @Override public JsonObject visit(AddOntologyAnnotationData x) { return object("AddOntologyAnnotationData", "annotation", x.getAnnotation()); }
        @Override public JsonObject visit(RemoveOntologyAnnotationData x) { return object("RemoveOntologyAnnotationData", "annotation", x.getAnnotation()); }
        @Override public JsonObject visit(SetOntologyIDData x) { return object("SetOntologyIDData", "newOntologyId", x.getNewId()); }
    }
}
