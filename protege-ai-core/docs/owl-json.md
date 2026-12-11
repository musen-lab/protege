# Structural OWL JSON, version 1

`OwlJsonSerializer` is an output-only serializer for the project's OWL API 5.5.1.
It uses `OWLObjectVisitorEx`, `OWLOntologyChangeVisitorEx` and
`OWLOntologyChangeDataVisitor`, with JSON-P for escaping/generation. Its code and
public API do not use Jackson. JSON-P 2.0.1 and its GlassFish provider are declared
and embedded privately in core; creation uses the provider explicitly rather than
relying on the caller's context classloader or OWL API's private nested libraries.
The application and DTO serializer still use Jackson; this is not a Jackson-free
application or dependency graph.

## Public API

```java
var serializer = new OwlJsonSerializer();
String json = serializer.serialize(owlObject);
String changeJson = serializer.serialize(ontologyChange);
String dataJson = serializer.serialize(ontologyChange.getChangeData());
```

Additional typed overloads support `OWLOntologyID`, `OWLImportsDeclaration` and
`OWLOntologyChangeRecord`. There is no reflective `serialize(Object)` API, input
parser, data factory dependency, tool execution, or change application.

## Envelope and values

Each public call produces one document:

```json
{
  "formatVersion": 1,
  "value": {
    "type": "OWLClass",
    "iri": "https://example.org/Pizza"
  }
}
```

Nested OWL components are tagged objects without repeated envelopes. A type tag
is the standard visitor dispatch type, not an implementation class name.

| Family | Structural fields |
| --- | --- |
| Entities | `type` distinguishes class, object/data/annotation property, individual and datatype; `iri` is the full stored IRI. Punned entities keep distinct tags. |
| IRI and anonymous individual | `iri` or the original node `id`; no label/prefix expansion. |
| Literal | `lexicalForm`, `datatypeIri`, `language`. Lexical forms are strings, not parsed Java numbers/booleans. |
| Annotation | Structured `property`, `value`, and recursive `annotations`. |
| Expressions/data ranges | Role-named fields such as `property`, `filler`, `operands`, `cardinality`, `individuals`, `datatype`, `facets`, and `facetIri`. |
| Axioms | Role-named operands and `annotations`, including annotated annotation axioms. Derived views such as signatures are not serialized. |
| SWRL | Predicate/argument roles and rule `body`/`head`; built-in argument order is preserved. |
| Ontology | `id`, local `axioms`, local `annotations`, and import declarations as IRI references. |
| Ontology ID | Optional `ontologyIri`/`versionIri`, or a document-local `anonymousId`. Missing optional IRIs are omitted, not encoded as null. |
| Change | `type`, `targetOntology` ID, structured `data`; `SetOntologyID` also includes `originalOntologyId`. |
| Change-data | A structured axiom, annotation, import declaration or new ontology ID, without a fabricated target. |
| Change record | `ontologyId` and structured `data`, with no live ontology graph. |

For example, an `AddAxiom` includes `data.type = AddAxiomData`, then a structured
`data.axiom`. It does not contain a generic `detail.toString()` representation.
The visitor implementations in `OwlJsonSerializer` define the exact role names.
This is a project-owned structural format, not RDF/JSON, JSON-LD, or a standardized
OWL-JSON interchange specification. No reverse conversion or byte-canonicalization
claim is made.

## Scope, identity and ordering

- All 84 standard object dispatch types, seven changes and seven change-data
  types are implemented explicitly. Tests compare the installed visitor inventory
  with handlers and construct a working sample for every object dispatch.
- Unknown/default dispatch throws, including visitor implementations returning
  null. It never becomes empty JSON or a Java `toString()` fallback.
- Semantically unordered sets use OWL API natural ordering. Ordered property chains
  and SWRL built-in arguments retain their order. This is deterministic for those
  values, not a cross-session canonical form for anonymous identities.
- Each serialization has its own context. Anonymous ontology references are
  assigned document-local names; they are not persistent agent result IDs. Entity
  references do not imply an owning ontology or inline its definitions.
- Ontology serialization never follows imports into other ontology objects, so
  cyclic imports terminate. Managers, listeners, caches and inferred state are not
  traversed. The caller must provide a consistent read view of mutable ontologies.
- Change targets describe ontology IDs at serialization time; `SetOntologyID`
  separately preserves its recorded original ID. Serialization does not simulate
  a sequence of changes or infer proposal/application status.
- The default limits are depth 256 and 1,000,000 encoded values. A constructor can
  supply other positive limits. Exceeding either throws without returning partial
  JSON; no truncation is presented as a complete ontology.

## Separate DTO serialization

`ToolJsonCodec.serialize(Object)` uses Jackson for ordinary Java DTOs, both
annotated and unannotated. It has no OWL-specific handling and no dependency on
`OwlJsonSerializer`: there is no OWL output bridge or direct-root dispatch.
Call `OwlJsonSerializer` explicitly for the versioned structural OWL format.
Callers must convert OWL-valued fields to ordinary DTO data themselves when needed;
the DTO serializer does not automatically compose the two formats.

The package-private `AgentToolInputSchemaGenerator` generates schemas only for concrete, non-generic record
tool inputs; it neither generates output schemas nor describes OWL envelopes.
`AgentToolInputProcessor` validates supplied model arguments without inserting defaults
through its `AgentToolInputContract`, delegating plain JSON parsing/binding to its injected
`ToolJsonCodec`. OWL inputs are rejected at every declared level. The codec's typed `deserialize(String, Class<T>)` operation does not apply
tool schema/default policy or structural OWL conversion.

Tools return `AgentToolResult.Success<T>` or `Failed<T>`, each containing `payload()`.
Payloads can retain original OWL values, but that does not make those values
structurally serializable by the DTO codec. Neither serializer mutates those values.
`ToolJsonCodec.serialize` returns only a JSON
string; the result itself stores no JSON snapshot. There is no agent loop,
history, final-change selection, or implicit permission to apply changes.
Tools/callers must make proposed versus already-applied operations explicit.
