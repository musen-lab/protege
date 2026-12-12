# Tool input and result rules

[Back to the registry guide](../README.md)

`AgentTool<I extends Record>` receives a concrete input record and returns
`AgentToolResult`. Input description/validation and output serialization are
separate. There is no output type parameter, `getOutputType()`, or stored JSON
representation in the result contract.

## Input records

`getInputType()` must return an actual, non-generic record class. The Java bound
excludes strings, beans, interfaces and OWL objects as direct tool input types;
registry checks also exclude the abstract `Record.class` and generic records.

Fields may use these supported plain Java types:

| Java field type | JSON form |
| --- | --- |
| Nested records and beans | Objects with named fields |
| Strings, booleans, numbers | Strings, booleans, numbers |
| Enums | Names, or names declared with `@JsonProperty` |
| Typed lists and arrays | Arrays |

Recursive records are supported. Numeric fields include primitives, wrappers,
`BigInteger` and `BigDecimal`. Inputs cannot contain OWL objects, including nested
lists, arrays or optional fields. Use plain IRI/reference strings and interpret
those inside `execute()`. Maps, untyped `Object`, raw lists, byte/char arrays and
unsupported annotation-based conversions are rejected during schema preparation.

The registry checks basic input-record metadata only. The agent adapter must
prepare input contracts before exposing tools to a model; a valid Java record can
still have fields that cannot be represented by this input JSON contract.

## Annotations, required fields and defaults

Properties are required unless explicitly declared optional. Supplied property values
and collection/array items must be non-null at every depth. Empty lists are allowed.

```java
public enum Scope { DIRECT, ALL }

public record SearchArguments(
        @JsonPropertyDescription("Label to find") String label,
        @JsonProperty(isRequired = OptBoolean.FALSE) Scope scope,
        @JsonProperty(isRequired = OptBoolean.FALSE) String note) {}
```

- `@JsonProperty` names fields or enum constants. `@JsonPropertyDescription` and
  `@JsonClassDescription` describe them to the model.
- Use `isRequired = OptBoolean.FALSE` for optional fields. The older
  `required = false` does not express an explicit choice in this contract.
- Optional fields need no default. Omit an optional property when there is no value;
  explicit JSON null is rejected for both required and optional properties.
- `@JsonProperty.defaultValue` is ignored by the configured schema library. It is not
  parsed, validated, emitted as schema default metadata or applied to input. A required
  property with that annotation still must be supplied; malformed or type-incompatible
  default text does not prevent preparation.
- Nested properties and collection/array items also reject null. There is no custom
  annotation to opt into nullable tool inputs.
- Other Jackson annotations/read-write access overrides are rejected for input
  schemas where their behavior is not part of the supported contract. This does
  not restrict ordinary DTO output serialization.

A retained `AgentToolInputContractFactory` generates and compiles the matching schema
without separate default checks. `AgentToolInputProcessor.process` validates the supplied JSON
against that call's contract, then binds its record without inserting properties.
Required controls presence; explicit JSON nulls are always invalid tool input. Missing
optional references can bind to Java null, while omitted primitives still fail the
codec's existing strict binding policy. Annotation defaults do not make an omitted
primitive bindable. Malformed/trailing/duplicate JSON, missing required fields,
wrong types, unknown fields and invalid numeric ranges are rejected before execution.
`InvalidToolArgumentsException` carries a safe message with field locations where
available; it has no structured details API.

`AgentToolInputContract<I>` is a prepared record type and its matching compiled schema.
`inputs.forType(Input.class)` generates the schema from that same class, compiles it
and validates the schema itself before publication; factory-only construction prevents unrelated
type/schema pairings. At the consuming caller/window boundary, create a mapper with
public `ToolJsonConfiguration.createJsonMapper()`, then independently construct
`new ToolJsonCodec(mapper.reader(), mapper.writer())` and
`new AgentToolInputContractFactory(mapper)`. Retain/reuse those collaborators for
the caller scope, not once per request/type. The factory owns only contract/schema
preparation and never creates, owns or exposes a codec. There is no global mutable
mapper access or class-keyed cache; the caller keeps mapper configuration fixed.
The generator returns a `JsonNode` directly; preparation does not serialize and parse
that schema. The factory deep-copies it once before meta-validation and compilation,
then transfers that exact owned snapshot and its compiled validator through the
package-private contract constructor. It retains no schema-node cache or mutable
caller alias. The contract performs no compilation and no additional construction
copy; its validator and stored schema describe the same prepared snapshot.
`getInputType()` exposes the type and public `JsonNode getInputSchema()` returns a new
deep copy on every call. Callers cannot change later accessor results or validation
by mutating the original node, an accessor result, or a tool-specification tree.
Use `getInputSchema().toString()` explicitly when text is needed; no separate string
accessor is provided.

```java
var specification = mapper.createObjectNode()
        .put("name", tool.getName())
        .put("description", tool.getDescription());
specification.set("parameters", contract.getInputSchema());
```

Public `validate(JsonNode value)` returns up to three sorted validation error messages;
an empty list means valid input. It does not modify the supplied tree, even on failure:
missing properties remain absent, including optional fields, and supplied
values/explicit nulls stay unchanged. No defaults are applied. This method
neither binds a DTO nor invokes a tool; the processor calls it before binding.

`AgentToolInputProcessor(codec)` has no class-level type parameter and retains only the
injected codec. Its `<I extends Record> I process(String, AgentToolInputContract<I>)` method
always parses, validates the supplied JSON, then binds to `contract.getInputType()`.
The contract is a per-call argument, not processor state. One processor handles
multiple contracts without sharing argument data or inserting defaults. The old reader
abstraction is removed. The generator keeps a private requiredness predicate using
the existing field/getter annotation lookup. Native Victools handles collection item
schemas; neither policy governs ordinary DTO output serialization.

## Tool results

`AgentToolResult<T>` has `Success<T>` and `Failed<T>` variants exposing `T payload()`.
There are no shared status/message fields or `isSuccess()` method.

```java
AgentToolResults.success("Saved successfully.");
AgentToolResult.success(new SearchResults(matches));
AgentToolResult.failed(new ApplicationError("READ_ONLY", "The file is read-only."));
AgentToolResults.invalidInput("Provide an absolute IRI.");
```

Payloads may be records, scalars, collections or null. The core helpers provide
`SuccessPayload(message)` and `ErrorPayload(errorCode, errorMessage)` conventions
without imposing them on the API. Keep values safe and truthful; do not mutate
returned contents. Records do not guarantee deep immutability or JSON support.
Expected problems return `Failed`; unexpected exceptions may propagate for the
agent boundary to log and translate safely. No agent loop or exception-translation
workflow is implemented by these classes.

## DTO JSON codec

`ToolJsonCodec` exposes `String serialize(Object)` and `<T> T deserialize(String, Class<T>)`.
Its constructor takes immutable `ObjectReader`/`ObjectWriter` views; it creates no
mappers. The caller supplies canonical views from `ToolJsonConfiguration.createJsonMapper()`,
sharing that same configured mapper with contract preparation. Its output representation
was verified against the former output configuration. Keep mapper/factory configuration
fixed after assembly. The schema generator and its constructor are package-private;
external clients use `inputs.forType(InputRecord.class).getInputSchema()`.
Factory contract preparation is synchronized; per-call JSON trees remain
independent, without serializing processing itself. Concurrency checks are bounded,
not a claim that underlying generators/factories can be prepared concurrently.

It uses Jackson for ordinary DTOs, honoring annotations and nulls, without schema
validation, tool-default application, result construction or execution. JSON null
binds to null for reference types; malformed/trailing/duplicate JSON and incompatible
binding types are rejected. The existing Jackson numeric-binding configuration is
preserved; strict tool numeric bounds are enforced by the input contract before binding.
The processor delegates JSON parsing/binding to the codec and nonmutating validation
to each supplied contract, retaining only orchestration and safe argument-error
translation.

Both result variants serialize as ordinary records containing `payload`, including
null. No status/message envelope or outcome discriminator is added. Inspect the Java
variant before serialization when the adapter needs the outcome distinction.

`ToolJsonCodec` contains no OWL-specific handling and does not depend on
`OwlJsonSerializer`. Structural OWL JSON requires an explicit call to the separate,
visitor-based, Jackson-independent `OwlJsonSerializer`. Convert OWL-valued DTO fields
to ordinary data explicitly; they are not automatically given the versioned OWL
format by the DTO serializer. The OWL serializer supports all standard OWL API
5.5.1 object/change/change-data visitor families and ancillary IDs/import
declarations/change records.
It never applies changes, follows imported ontology graphs, or infers application
status. A tool's payload must distinguish proposed from applied operations.

The internal `AgentToolInputSchemaGenerator` accepts only concrete, non-generic input record roots.
Supported plain-Java component types retain their existing rules. Output-schema and
OWL-envelope generation are not responsibilities of this input-only generator.
Serializing a result never asks for or checks an output schema. Genuine DTO conversion
failures raise exceptions; unknown OWL dispatch and resource/depth limits are handled
by the standalone OWL serializer.

## Registry and lifecycle

Concrete `AgentToolPlugin` descriptors load contributed factories through their
bundles. `AgentToolRegistry` is the per-window hook; it publishes itself before
callbacks and loads descriptors in extension-ID order. Getters never lazily create it.
Hook order is unspecified, so consumers must defer lookup until startup has installed it.

Duplicates and invalid metadata are rejected before initialization; returned
rejected tools are disposed. A failed source retains its claimed name. Accepted
tools are disposed once in reverse order at window closure. The registry does not
serialize values, create schemas, execute tools, track calls or wait for running work.

## Migration

Recompile tool implementations, factories and callers for `AgentTool<I extends Record>`,
`AgentToolFactory<I extends Record>`, `AgentToolPlugin<I extends Record>`, and
`AgentToolResult<?> execute(I)`. Replace output metadata with per-call `Success<T>`
payloads or the core message-only success helper. Replace expected exception/detail-based
failures with `Failed<T>` payloads and use `payload()` rather than status/message/data access.

`ToolFailure`, `ToolExecutionResult`, `AgentToolSchemas`, the old registry JSON
services and the former schema-coupled codec APIs are removed. A deprecated message/code
`AgentToolException` remains for legacy clients, not as the new failure convention.
Use `AgentToolInputProcessor.process(inputJson, contract)` for validated model arguments and `ToolJsonCodec`
for ordinary DTO serialization/binding. Public contract `getInputSchema()` replaces client
access to the mixed schema generator; the package-private generator has no output-schema API. The OWL serializer and input schema
generator do not require a data factory;
OWLObject construction belongs inside tool execution.
