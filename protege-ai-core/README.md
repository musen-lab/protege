# Agent tools

Tools accept concrete input records and return domain-neutral `AgentToolResult`
outcomes. Protégé loads tools once per ontology window. JSON argument reading,
result serialization, and agent-framework orchestration are separate concerns.

| Component | Responsibility |
| --- | --- |
| `AgentTool<I extends Record>` | Name, description, input record class, execution, and lifecycle. |
| `AgentToolFactory<I extends Record>` | Construct a fresh configured tool with its required dependencies. |
| `AgentToolResult<T>` | `Success<T>` or `Failed<T>`, each carrying an application-defined payload. |
| `AgentToolRegistry` | Eager per-window loading, basic metadata checks, lookup, and disposal. |
| `AgentToolInputSchemaGenerator` (internal) | Generate JSON Schema for concrete, non-generic input records during contract preparation. |
| `AgentToolInputContract<I extends Record>` | Own one record type and its matching compiled schema and nonmutating validation. |
| `AgentToolInputContractFactory` | Prepare matching input contracts using an injected mapper and reusable generator/schema engine; no codec ownership. |
| `AgentToolInputProcessor` | Stateless parsing, nonmutating validation and binding; codec injected once, typed contract supplied per call. |
| `ToolJsonCodec` | Serialize DTO instances and deserialize JSON to a requested Java type; no schema/default policy. |
| `OwlJsonSerializer` | Jackson-independent structural OWL output via OWL API visitors and JSON-P. |

There is no dependency on an AI framework. The agent adapter chooses tools, prepares
input contracts/schemas, executes calls, and returns serialized results to the model.
There is no agent loop, history store, final-change selection, or implicit change application.

## Tool contract

```java
record CreateClassArguments(String iri, String label) {}
record CreatedClass(String iri, String label) {}

// Within execute(), after the operation actually succeeds:
return AgentToolResult.success(new CreatedClass(iri, label));

// No additional data:
return AgentToolResults.success("Saved successfully.");

// Expected operational problem:
return AgentToolResults.invalidInput("Provide an absolute IRI.");
```

Both outcomes expose `payload()`. Inspect `Success<?>` or `Failed<?>` for the outcome;
there are no common status/message fields. `AgentToolResults` provides message-only
success and error-code/message failure payloads as conveniences.

Payloads may be records, scalars, collections or null. Keep model-facing values safe
and truthful; do not mutate returned contents. Referenced ontologies remain live context.

Expected problems return `Failed`. Unexpected exceptions may propagate from
`execute()` for the agent boundary to log and translate safely. The deprecated
`AgentToolException` exists only for legacy callers; it is not the new failure path.
`ToolFailure`, `ToolExecutionResult`, and the unused `AgentToolSchemas` pair are removed.

## Add a plugin

1. Define a concrete, non-generic input record. Use supported plain Java fields,
   not OWL input objects. JSON annotations can describe names and fields.
2. Implement `AgentTool<InputRecord>` with `getName()`, `getDescription()`,
   `getInputType()`, and `AgentToolResult execute(InputRecord)`.
   There is no output type parameter or `getOutputType()`.
3. Implement `AgentToolFactory<InputRecord>` with a public, cheap, no-argument
   constructor. `createTool(editorKit)` returns a fresh configured but uninitialized
   tool; use constructor injection for final dependencies.
4. Register the factory in `plugin.xml`:

```xml
<extension id="ClassReference" point="org.protege.ai.core.AgentTool">
    <class value="org.protege.ai.example.ClassReferenceToolFactory"/>
</extension>
```

`AgentToolPlugin` is the concrete host descriptor, not another interface developers
must implement. It loads the contributed factory through its bundle. Registry
registration constructs the tool, validates name/description/input record metadata,
rejects duplicates, initializes accepted tools, and disposes rejected instances.
A failed source keeps its claimed tool name; later duplicates cannot replace it.

Factories clean resources acquired before a creation failure, because the host
cannot dispose a tool it never received. Shared services are borrowed, not owned
by tools. Keep creation/initialization quick; defer network, index, and model work
until execution off the UI thread. An ontology may not yet be loaded at startup:
retain a live lookup rather than capturing the current ontology in the factory.

See the [example plugin](../protege-ai-example/README.md) and
[ontology-tool guidance](docs/ontology-tools.md).

## Get the registry

On Swing's thread, after the registry hook has started:

```java
ToolRegistry registry = AgentToolServices.getRegistry(editorKit);
var tools = registry.listTools();
var selected = registry.findTool("example_class_reference");
```

The getter only retrieves the existing window registry. It never constructs one,
and reports access before initialization or after disposal. Hook order is
unspecified. Tool startup callbacks can see the same partially populated registry.
The list is an unmodifiable snapshot; the registry owns the returned tools' lifecycle.

## Describe and read arguments

```java
record LookupArguments(String classIri) {}
var mapper = ToolJsonConfiguration.createJsonMapper(); // Configure once per consuming caller/window scope.
var codec = new ToolJsonCodec(mapper.reader(), mapper.writer());
var inputs = new AgentToolInputContractFactory(mapper);
var contract = inputs.forType(LookupArguments.class);
var schema = contract.getInputSchema(); // Independent JsonNode; no string parsing needed.
var processor = new AgentToolInputProcessor(codec);
var arguments = processor.process("{\"classIri\":\"https://example.org/Pizza\"}", contract);
```

Clients obtain independent schema nodes through `inputs.forType(InputRecord.class).getInputSchema()`.
Use `getInputSchema().toString()` only when a consumer explicitly needs JSON text.
The package-private `AgentToolInputSchemaGenerator` is a contract-preparation detail,
not a client API. Only concrete, non-generic record root classes are accepted. Components may use supported scalars, lists, arrays, nested
records and beans; OWL input types are rejected. It has no output-schema API or OWL
envelope generator. DTO serialization/binding is independent.

The generic bound rules out non-record tool inputs. Registry checks also reject
abstract `Record.class` and generic record classes. Schema generation/input reading
check nested JSON compatibility separately: records can still contain unsupported
fields such as `Object` or OWL objects. Those errors must be reported before exposing
the tool to the model; schema checks are not part of registry startup.

The consuming caller is the explicit assembly boundary. Public
`ToolJsonConfiguration.createJsonMapper()` returns a fresh configured mapper, not a
cached/global mutable instance. Pass that same mapper to independent codec views and
the contract factory, then keep configuration fixed. The factory retains only input
schema preparation collaborators; it neither creates nor exposes a codec. Codec
construction does not require a contract/factory and processing receives the codec
directly through constructor injection.
`inputs.forType(...)` generates and compiles the schema for that exact record type.
It does not parse or check annotation defaults. Preparation is synchronized because
concurrent generator/schema-factory preparation
is not assumed safe. Contracts are
not globally cached; retain prepared contracts where the consuming adapter needs them.
The factory copies the generated node once, checks and compiles that exact owned
snapshot, then transfers it and its validator to the contract without another copy.
The contract holds prepared state and performs runtime validation; it does not compile
schemas. `getInputType()` exposes the record type; `getInputSchema()` returns a fresh deep
copy. Mutating the generator output, an accessor result or a specification's parameters
cannot change the contract's schema or validation semantics.
The public `validate(JsonNode)` operation returns up to three sorted validation
errors (empty when valid) without modifying the supplied tree, including on failure.
Missing properties remain absent, optional properties are not filled with null, and
explicit nulls are preserved and validated. The configured schema library ignores
`@JsonProperty.defaultValue`; no default metadata is generated or applied.
The processor uses that same operation and obtains the binding type only from the
supplied contract.

`AgentToolInputProcessor` is non-generic and stores only its injected codec. Its generic
`process(String, AgentToolInputContract<I>)` method runs parse → validate supplied JSON →
bind, without retaining the contract, input type or per-call data. Reuse one processor
across different contracts; no argument defaults are inserted. Required properties
must be present; optional properties may be absent. Supplied values and collection
items must be non-null, including at nested depths. Missing optional reference fields can bind to
Java null, but omitted primitives still fail the codec's existing strict binding
policy. An annotation default does not supply a value. The old typed reader
and its convenience constructors are removed. `InvalidToolArgumentsException` carries
safe messages, not structured failure details. A private generator predicate keeps
properties required unless `isRequired` is explicitly false; native Victools handles
collection item schemas. Result serialization has no contract dependency.

## Convert DTOs and JSON

```java
// Reuse the independently assembled codec above.
AgentToolResult<?> result = classTool.execute(arguments);
String forModel = codec.serialize(result);
ClassReferenceArguments dto = codec.deserialize("{\"classIri\":\"https://example.org/Pizza\"}",
        ClassReferenceArguments.class);
```

Both result variants serialize as ordinary records containing `payload`, including
null. No status/message envelope or outcome discriminator is synthesized; inspect
the Java variant before serialization if the adapter needs that distinction.
Jackson DTO annotations and null values are honored.

`deserialize(String, Class<T>)` uses the existing strict Jackson input-binding
configuration, rejecting malformed/trailing/duplicate JSON and incompatible types.
It does not apply tool defaults or validate schemas: use `AgentToolInputProcessor` with a
prepared contract for model arguments. Integral-looking floating numbers retain
Jackson's binding behavior; the input contract rejects fractional/out-of-range
integers before binding.

`ToolJsonCodec(ObjectReader, ObjectWriter)` receives immutable views rather than
constructing mappers. The internal generator receives the same configured mapper
through contract preparation; clients do not construct it directly. Keep all
collaborator configuration fixed after publication.
The old no-argument codec/generator/factory constructors and static contract `forType`
entry point are replaced by explicit scoped assembly. There is no registry service locator
or global mapper/cache; release caller-owned factory/codec/processor references when
their scope ends. This does not establish dependency-internal plugin unloading safety.

`ToolJsonCodec` replaces the redundant DTO serializer. It has no OWL-specific handling
or dependency on `OwlJsonSerializer`. Call `OwlJsonSerializer` explicitly for structural
OWL JSON; convert OWL-valued fields to ordinary DTO data before using `ToolJsonCodec`.
The standalone OWL serializer covers all 84 standard OWL API 5.5.1 object
dispatches, seven changes and seven change-data dispatches, plus IDs/import
declarations/change records. It never applies changes. Unknown visitor dispatch
and exceeded size/depth limits fail explicitly.
See [the version-1 format](docs/owl-json.md).

## Lifecycle and compatibility

`AgentToolRegistry` is the editor-kit hook. It publishes itself under its hook ID
before loading tools; framework storage later uses the same key and object.
Each window has its own tools. Closing the window disposes them exactly once in
reverse registration order. There is no lazy creation, live refresh, cancellation,
in-flight tracking, or waiting for execution during disposal.

This is a source/binary API change: recompile tool implementations, factories and
callers for the record bound, one type parameter and structured return type.
The deprecated compatibility exception remains for legacy clients; new tools
should return `Failed` for expected problems.

## Build and test

Use JDK 25, from the repository root:

```sh
mvn -pl protege-ai-core,protege-ai-example -am -Dmaven.test.skip=true clean install
mvn -pl protege-ai-core,protege-ai-example test
```

Tests need no desktop window, model credentials, or network calls.
