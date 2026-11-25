# Ontology query tools

These tools read recorded statements in the active ontology. They do not change
the ontology or use a reasoner. Each call resolves the active ontology once.
Set `includeImports` to `true` to include its loaded imports closure; unrelated
loaded ontologies are excluded. The tools do not fetch missing imports.

| Tool | Required inputs | Returns |
| --- | --- | --- |
| `search_entities` | `query` | Entity IRIs, types, and literal `rdfs:label` values |
| `get_class_hierarchy` | `classIri`, `direction` | Direct named parents or children, with IRIs, types, and labels |
| `get_annotations` | `entityIri` | Annotation property IRIs, values, and source ontologies |
| `get_entity_axioms` | `entityIri` | Axiom types, full-IRI OWL Functional Syntax, and source ontologies |
| `get_ontology_info` | None | Ontology identifiers, imports, stored prefixes, and complete counts |
| `get_entity_summary` | `entityIri` | Entity types, labels, definitions, direct parents, and counts |
| `get_property_details` | `propertyIri` | Domains, ranges, inverses, characteristics, and direct property hierarchy |
| `get_class_restrictions` | `classIri` | Restriction kind, property, filler, cardinality/value, and nesting context |
| `get_individual_details` | `individualIri` | Recorded types and outgoing object/data property assertions |
| `get_equivalent_classes` | `classIri` | Named and anonymous equivalent expressions with source axioms |

For JSON calls, all tools accept `limit` (default 100, range 1–1000) and
`includeImports` (default false). Java callers construct the complete argument
record explicitly; defaults are not applied by the Java registry.
Results have a `scope` stating the active ontology, import choice, and
`ASSERTED` semantics. `truncated` is true when distinct result rows were omitted.
Limits apply to rows, not bytes, and do not shorten an individual axiom or literal.
The tools retain at most `limit` result rows while selecting them; OWL API indexes
and individual values still consume memory. There is no pagination.
For combined results, the limit applies separately to each variable-length list;
`truncated` is true if any list was shortened. Complete counts may inspect and
deduplicate all scoped content; they are not limited by `limit`.

No match returns an empty list. Wrong JSON types and missing required fields are
rejected by the JSON service. Blank searches, malformed IRIs, and out-of-range limits
return `INVALID_ARGUMENT` with the field location. No active ontology returns
`NO_ACTIVE_ONTOLOGY`. Use full IRIs: labels and prefixed names are not expanded.
An IRI such as `pizza:Pizza` is treated literally as an absolute IRI with scheme
`pizza`, not as an ontology prefix.

## Calling the tools

Obtain the two services on Swing's thread and retain them:

```java
ToolRegistry registry = AgentToolServices.getRegistry(editorKit);
JsonToolService jsonTools = AgentToolServices.getJsonTools(editorKit);
```

Use the JSON service for model calls and generated input/output schemas:

```java
var schemas = jsonTools.findSchemas("search_entities");
AgentToolResult result = jsonTools.execute("search_entities", "{\"query\":\"Margherita\"}");
```

Java callers can pass an argument record directly:

```java
var arguments = new SearchEntitiesTool.Arguments(
        "Margherita", List.of(), SearchEntitiesTool.MatchMode.EXACT, false, 100);
ToolExecutionResult result = registry.execute("search_entities", arguments);
```

Both paths use the same registered tools. JSON calls apply defaults, convert
arguments, and validate schemas. Java calls check the argument/result classes
and rely on tools for query-specific checks. Both return `ToolFailure` on failure;
success is `AgentToolResult.Success` for JSON and `ToolExecutionResult.Success`
for Java. Keep expensive calls off Swing's thread.

## Search

```json
{"query":"Margherita","matchMode":"EXACT","entityTypes":["CLASS"]}
```

`matchMode` is `CONTAINS` by default; `EXACT` matches a whole value. Both ignore
case, trim the query's outer whitespace, and treat wildcards and regular
expressions as ordinary text. Search covers full IRIs, local names, `rdfs:label`,
SKOS `prefLabel`, `altLabel`, and `hiddenLabel`, and OBO-in-OWL `hasExactSynonym`,
`hasBroadSynonym`, `hasNarrowSynonym`, and `hasRelatedSynonym`. Synonym matches
return the entity, not a synonym substituted for its labels.

Empty `entityTypes` includes classes, object/data/annotation properties, named
individuals, and datatypes. Results are sorted by IRI and type. Entities sharing
a label remain separate; an IRI used for multiple entity types has one row per
type. Literal labels retain their language and datatype, sorted by value,
language, and datatype. Search does not depend on the UI's rendering preferences.

`OWLEntityFinder` was considered. Its rendering cache, active-ontology set, and
wildcard behavior differ from this contract, so these queries use scoped OWL API
data rather than the UI finder.

## Class hierarchy

```json
{"classIri":"http://example.org/Margherita","direction":"PARENTS"}
```

`direction` is `PARENTS` or `CHILDREN`. A direct relationship means an explicitly
recorded `SubClassOf` axiom with a named class at both ends. Results are sorted
by IRI. The tool does not remove redundant edges, traverse multiple levels,
extract names from restrictions, or expand equivalent-class intersections.
It does not add implicit `owl:Thing` parents.

This follows the proposed names in [#52's tool refinement](https://github.com/musen-lab/protege/issues/52#issuecomment-6449500202).
The two directions cover #54's parent and child operations through one tool.
Ancestors, descendants, and depth control remain for #59. The other names are
`search_entities`, `get_annotations`, and `get_entity_axioms`, as proposed there.

## Annotations and axioms

```json
{"entityIri":"http://example.org/Margherita","propertyIris":["http://www.w3.org/2000/01/rdf-schema#label"]}
```

For `get_annotations`, empty `propertyIris` means all annotation properties.
The tool reads annotation assertions whose subject is the requested IRI.
Values distinguish literals, IRIs, and anonymous nodes. Literal text, datatype,
and language are preserved; nonliteral values have null datatype and language.
Rows are sorted by property, value kind, value, language, datatype, and source.
Annotations attached to axioms and ontology headers are outside this tool's scope.

```json
{"entityIri":"http://example.org/Margherita","includeImports":true}
```

`get_entity_axioms` covers every entity type at the IRI, including punning, and
IRI references in annotation assertions. It does not search literal text or
return ontology header annotations. Axiom annotations remain in the serialized
axiom. Rows are sorted by Functional Syntax text and source. The same axiom in
two source ontologies has two rows; an axiom found twice in one source has one.

Sources carry ontology IRI, version IRI, and document IRI. Missing ontology or
version IRIs are null; document IRIs distinguish anonymous sources within the
loaded workspace. Anonymous-node identifiers are local to their source, not
identifiers to reuse across independently loaded documents.

## Ontology information and summaries

`get_ontology_info` accepts `{}`. It returns the active ontology's identity in
`scope`, complete counts, declared imports with a `loaded` flag, and stored
prefixes. With imports enabled, lists identify their source ontology. Counts
deduplicate entities by IRI and type; identical axioms in two sources count
twice. Missing imports are reported without fetching them. The fixed six-row
entity-count list is never shortened.

`get_entity_summary` accepts `{"entityIri":"http://example.org/Pizza"}`.
It returns every entity type at that IRI, literal labels, literal definitions
from IAO `IAO_0000115` or SKOS `definition`, direct named parents for classes,
and complete annotation/reference counts. It does not treat every comment as
a definition or follow inherited statements. `found` is true when the IRI has
an entity type or references in recorded axioms; an IRI used only in annotations
can therefore have references without an entity type. Unknown IRIs have
`found=false` and empty lists.

## Property and individual details

`get_property_details` accepts `{"propertyIri":"http://example.org/hasPart"}`.
It supports object, data, and annotation properties. Facts use relations
`DOMAIN`, `RANGE`, `INVERSE`, `SUPERPROPERTY`, and `SUBPROPERTY`. Characteristics
use OWL axiom type names, such as `FunctionalObjectProperty`. Each fact includes
the original axiom and source. Complex ranges and inverse property expressions
retain their full OWL syntax. Property chains, equivalence expansion, and
inherited domains/ranges are excluded.

`get_individual_details` accepts `{"individualIri":"http://example.org/example"}`.
It returns recorded `TYPE`, `OBJECT_VALUE`, and `DATA_VALUE` facts. Types may be
anonymous class expressions. Values preserve named or anonymous individuals,
literal text, datatype, and language. Object property assertions retain an
inverse flag when written with an inverse property. Incoming links, negative
assertions, and facts obtained through `sameAs` or reasoning are excluded.

## Equivalent classes and restrictions

Both tools accept `{"classIri":"http://example.org/Pizza"}`.

`get_equivalent_classes` reads `EquivalentClasses` axioms in which the queried
class is a direct named operand. It returns each other operand, retaining the
whole axiom so multi-class equivalences and anonymous expressions remain clear.
It does not compute transitive equivalence or match a class nested in another
expression.

`get_class_restrictions` examines the class's explicit superclasses and other
operands of its equivalence axioms. Each restriction has a kind, property IRI,
inverse flag, filler, cardinality, or has-value as appropriate. Named fillers
have IRIs; complex fillers retain full OWL syntax. It covers object/data some,
all, min/max/exact cardinality, has-value, and object self restrictions.

The nesting `path` distinguishes a top-level restriction from one inside an
intersection, union, complement, or another restriction's filler. A restriction
inside a union or negation is not an unconditional constraint on the class.
The complete source axiom is always included. Restrictions inherited through
named parents are excluded.

## Execution and tests

Factories register through core's `plugin.xml`. Tools keep no per-call mutable
state and return immutable lists. Factories read the window's selection on the
Swing thread; query work then continues on the calling thread. Long loops check interruption. Scheduling,
timeouts, and cancellation are owned by #56; the current registry runs on the
caller's thread, so expensive calls belong on a worker thread. Selecting an
ontology once does not freeze it against concurrent edits.

Tests run without a window, network, or model. They check both Java and JSON calls, known Pizza answers,
imports, shared labels, punning, annotation value kinds, invalid input, limits,
active-ontology changes, and discovery from the shipped extension declarations.
The loader test substitutes the OSGi runtime; a live packaged desktop check is
still needed before delivery.
