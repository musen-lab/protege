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
lists, arrays or nullable fields. Use plain IRI/reference strings and interpret
those inside `execute()`. Maps, untyped `Object`, raw lists, byte/char arrays and
unsupported annotation-based conversions are rejected during schema preparation.

The registry checks basic input-record metadata only. The agent adapter must
prepare input contracts before exposing tools to a model; a valid Java record can
still have fields that cannot be represented by this input JSON contract.

## Annotations, required fields and defaults

Fields and collection elements are required/non-null unless declared otherwise.
Empty lists are allowed.

```java
public enum Scope { DIRECT, ALL }

public record SearchArguments(
        @JsonPropertyDescription("Label to find") String label,
        @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "\"ALL\"") Scope scope,
        @JsonProperty(isRequired = OptBoolean.FALSE) @ToolNullable String note) {}
```

- `@JsonProperty` names fields or enum constants. `@JsonPropertyDescription` and
  `@JsonClassDescription` describe them to the model.
- Use `isRequired = OptBoolean.FALSE` for optional fields. The older
  `required = false` does not express an explicit choice in this contract.
- Optional fields need a default or `@ToolNullable`; required fields cannot have defaults.
- Defaults are JSON values: `"42"` declares a number; `"\"ALL\""` declares a string.
- `@ToolNullable` allows null without making the field optional. Type-use location
  distinguishes `@ToolNullable List<String>` from `List<@ToolNullable String>`.
- Use a wrapper such as `Integer` for nullable numbers; primitives cannot be nullable.
- Other Jackson annotations/read-write access overrides are rejected for input
  schemas where their behavior is not part of the supported contract. This does
  not restrict ordinary DTO output serialization.

A retained `AgentToolInputContract.Factory` checks default declarations in `forType` during preparation.
`AgentToolInputProcessor.process` applies fresh default copies for each call, validates
JSON against that call's contract, and constructs its record. Explicit null never
selects a default. Malformed/trailing/duplicate JSON, missing fields, wrong types,
unknown fields and invalid numeric ranges are rejected before execution.
`InvalidToolArgumentsException` carries a safe message with field locations where
available; it has no structured details API.

`AgentToolInputContract<I>` is a prepared record type and its matching compiled schema.
`inputs.forType(Input.class)` generates the schema from that same class, compiles it
and checks defaults before publication; private construction prevents unrelated
type/schema pairings. At the consuming caller/window boundary, create a mapper with
public `ToolJsonConfiguration.createJsonMapper()`, then independently construct
`new ToolJsonCodec(mapper.reader(), mapper.writer())` and
`new AgentToolInputContract.Factory(mapper)`. Retain/reuse those collaborators for
the caller scope, not once per request/type. The factory owns only contract/schema
preparation and never creates, owns or exposes a codec. There is no global mutable
mapper access or class-keyed cache; the caller keeps mapper configuration fixed.
The contract retains default expansion and validation together because they use the
same owned schema and reference graph. `inputType()` and immutable `schemaJson()`
text expose metadata, not the owned mutable schema tree.

Public `applyDefaultsAndValidate(JsonNode value)` applies defaults to the supplied
input tree in place, then returns up to three sorted validation error messages; an
empty list means valid input. The tree remains default-expanded even if errors are
returned. Explicit JSON nulls are not replaced by defaults. This method neither binds
a DTO nor invokes a tool; the processor calls it before binding.

`AgentToolInputProcessor(codec)` has no class-level type parameter and retains only the
injected codec. Its `<I extends Record> I process(String, AgentToolInputContract<I>)` method
always parses, prepares/defaults/validates, then binds to `contract.inputType()`.
The contract is a per-call argument, not processor state. One processor handles
multiple contracts without sharing argument data or mutable defaults. The old reader
abstraction is removed. `AgentToolInputAnnotationPolicy` remains a private annotation/nullability
helper, not an output serializer policy.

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
external clients use `inputs.forType(InputRecord.class).schemaJson()`.
Factory contract preparation is synchronized; per-call JSON trees/defaults remain
independent, without serializing processing itself. Concurrency checks are bounded,
not a claim that underlying generators/factories can be prepared concurrently.

It uses Jackson for ordinary DTOs, honoring annotations and nulls, without schema
validation, tool-default application, result construction or execution. JSON null
binds to null for reference types; malformed/trailing/duplicate JSON and incompatible
binding types are rejected. The existing Jackson numeric-binding configuration is
preserved; strict tool numeric bounds are enforced by the input contract before binding.
The processor delegates JSON parsing/binding to the codec and default/validation
policy to each supplied contract, retaining only orchestration and safe argument-error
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
declarations/change records. See [the structural format](owl-json.md).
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
for ordinary DTO serialization/binding. Public contract `schemaJson()` replaces client
access to the mixed schema generator; the package-private generator has no output-schema API. The OWL serializer and input schema
generator do not require a data factory;
OWLObject construction belongs inside tool execution.
