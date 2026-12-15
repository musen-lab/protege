# Ontology agent tools

Production tools in bundle `org.protege.ai.kit`, package `org.protege.ai.kit.tools`, registered through the existing
`org.protege.ai.core.AgentTool` extension point. It contributes exactly three tools:

- `findEntities` — `FindEntitiesTool.Arguments(String query)`
- `listParentClasses` — `ListParentClassesTool.Arguments(String classIri)`
- `listChildClasses` — `ListChildClassesTool.Arguments(String classIri)`

## Shared scope and results

Each invocation resolves the editor window's active ontology once and reads its
loaded, transitive imports closure, including the active ontology. Other open
ontologies are excluded. There is no network import loading, reasoner query,
mutation, global index or cached result. Missing active context or any unloaded
import declaration fails with `UNAVAILABLE` rather than silently returning incomplete
results. Host callers coordinate ontology access/disposal with the editor lifecycle
and keep expensive queries off the UI thread; these tools do not provide an atomic
snapshot across concurrent ontology edits.

Every successful call returns JSON text with the same ordinary DTO shape:

```json
{"entities":[{"identifier":"https://example.org/A","labels":[{"value":"Shared label","language":"en","datatype":"http://www.w3.org/1999/02/22-rdf-syntax-ns#langString"}],"entityType":"Class"}]}
```

Identifiers are always full IRIs. Types are OWL API entity type names: `Class`,
`ObjectProperty`, `DataProperty`, `NamedIndividual`, `AnnotationProperty`, `Datatype`.
Identity is **IRI plus type**, so punning and different entities sharing a label
remain separate. Results are ordered by identifier, then type. Labels are all
distinct **literal `rdfs:label` assertions** for the IRI anywhere in the same closure,
ordered by value/language/datatype; language is `""` when absent. IRI-valued labels,
SKOS/custom label predicates and configured UI display renderings are not substituted.
Unlabelled entities have `labels:[]`. No results are merged by label or silently
truncated; an empty result is `{"entities":[]}`.

## Search

`query` is stripped and matched as a **case-insensitive literal substring**
(`Locale.ROOT`) against label text, the full IRI, its OWL API short form, and an OBO
identifier recognized by the existing `OboUtilities.getOboIdFromIri` convention.
For example, `GO:0008150`, `GO_0008150` and its full OBO IRI can locate that entity.
Unlike the UI finder, this has no preference-dependent regex/wildcard mode or
rendering-to-single-entity lookup. `*` is literal, not "all". Arbitrary prefix aliases
are not expanded. Null/blank queries fail with `INVALID_ARGUMENTS`; no matches is a
successful empty list.

## Asserted hierarchy

`classIri` must be a nonblank full absolute IRI. It is used verbatim: labels, short
forms and prefix/OBO CURIE aliases are not resolved or expanded. The class must
occur as a class in the same closure; otherwise `NOT_FOUND` is returned.
Invalid/null arguments use `INVALID_ARGUMENTS`. An existing class without matching
edges returns an empty list.

Only explicitly recorded **`SubClassOf(named, named)`** axioms contribute endpoints.
Parents select the superclass; children select the subclass. Duplicate/annotated
copies of an edge across imports return one entity. There is no transitive closure,
reasoning, implicit `owl:Thing` edge, equivalent-class expansion, or extraction of
named terms from restrictions/intersections/anonymous subclasses. Hierarchy results
use the same metadata and ordering as search, always with `entityType:"Class"`.

## Assembly

Each public no-argument factory gets the existing `OWLModelManager` from its
`OWLEditorKit` and supplies a live `getActiveOntology` method reference. A configured
mapper and immutable `ToolJsonCodec` views are assembled once per created tool, not
per invocation. No shared editor services are closed by a tool.

Inputs are concrete records. Consumers prepare them with
`AgentToolInputContractFactory`, and may execute through the existing processor and
`AgentToolExecutor`; this module introduces no new registration/execution layer:

```java
var mapper = ToolJsonConfiguration.createJsonMapper();
var codec = new ToolJsonCodec(mapper.reader(), mapper.writer());
var tool = new FindEntitiesTool(modelManager::getActiveOntology, codec);
var contract = new AgentToolInputContractFactory(mapper).forType(tool.getInputType());
var arguments = new AgentToolInputProcessor(codec).process("{\"query\":\"shared\"}", contract);
String result = tool.execute(arguments);
```

All supplied input values must be non-null; there are no applied defaults. Results
are immutable plain DTO records serialized by the injected codec, not OWL values or
new JSON/schema machinery.

## Build and checks

The parent reactor includes this module; desktop depends on it and the shared
assembly dependency set includes `protege-ai-kit.jar` in `bundles/`. Core exports
the Jackson core/databind packages already embedded there, so public mapper/codec
signatures use the same classes across bundle boundaries. No private Jackson copy
is added to this bundle. Factory integration tests include the existing XML-catalog
artifact only in test scope because `OWLModelManager` exposes those types.

Tests use in-memory ontologies, not external services. They cover label collisions,
punning, all entity types/labels, identifier conventions, import scope/missing imports,
active-ontology changes, no truncation, named asserted-only hierarchy, duplicate edges,
invalid/missing inputs, read-only behavior, public input-schema/codec integration and
the three descriptor factories. Desktop integration additionally exercises the real
packaged registry and tool lookup/execution in an isolated Felix framework; it does
not launch the GUI application.
