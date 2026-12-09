# Tool input and result rules

[Back to the registry guide](../README.md)

`ToolJsonCodec<I, O>` generates JSON schemas and converts values from explicit
Java input/output classes. It is a standalone core class with no tool, registry,
plugin, editor-kit, or agent-framework dependency. Callers construct it when JSON
is needed; the registry does not generate schemas or export a JSON catalog.
Neither the codec nor `ToolRegistry` executes tools.

## Supported types

| Java type | JSON form |
| --- | --- |
| Records and Java beans | Objects with named fields |
| `String`, booleans, numbers | Strings, booleans, numbers |
| Enums | Strings containing the enum names, or names supplied by `@JsonProperty` |
| Typed `List` values and arrays | Arrays |
| `OWLClass` | An absolute IRI string |

Records and beans can contain other supported types, including nested and
recursive records. Numeric support includes primitives, wrappers, `BigInteger`,
and `BigDecimal`. Use wrapper classes for a whole input or result; primitives
are supported within records, beans, and arrays. Root types must have no type
parameters: use a concrete wrapper such as `record SearchOutput(List<Result> results)`
instead of returning a root `List<Result>`. Explicit `Class<I>`/`Class<O>` accessors
identify the root types; nested fields are inspected for schema generation.

Maps, untyped `Object` values, raw lists, `byte[]`, `char[]`, other OWL types, and
custom Jackson conversions are not supported by the codec. Codec construction
rejects unsupported types; the caller/agent adapter must report that incompatibility.
An otherwise valid Java tool can still register and initialize without JSON support.

## Required fields, defaults, and nulls

**Fields are required and non-null unless declared otherwise.** The same schema
rule applies to result fields and collection elements. Empty lists are allowed.

```java
public enum Scope { DIRECT, ALL }

public record SearchArguments(
        String label,
        @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "\"ALL\"") Scope scope,
        @JsonProperty(isRequired = OptBoolean.FALSE) @ToolNullable String note) {}
```

- Use `isRequired = OptBoolean.FALSE` to make a field optional. Jackson's older
  `required = false` does not express an explicit choice, so core ignores it.
- Optional fields need either a default or `@ToolNullable`. Required fields
  cannot have defaults.
- Defaults are JSON values. In Java, `defaultValue = "42"` declares a number;
  `defaultValue = "\"ALL\""` declares a string.
- The codec checks default declarations during construction. `readArguments()`
  applies fresh input defaults before validation and binding; explicit null does
  not select a default. `writeResult()` validates output and never repairs it with
  defaults. The registry neither checks these rules nor converts arguments.

`@ToolNullable` allows null without making a field optional. Its position matters:

| Declaration | What may be null |
| --- | --- |
| `@ToolNullable List<String>` | The list |
| `List<@ToolNullable String>` | Elements in the list |

Use a wrapper such as `Integer` when a number may be null; primitives cannot be nullable.

## Names and descriptions

Use `@JsonProperty` to name fields or enum values. Use `@JsonPropertyDescription`
for field descriptions and `@JsonClassDescription` for a class description.
Other Jackson annotations and read/write access overrides are rejected.

Jackson's mapper and JSON tree classes stay inside core. Plugins can import
Jackson annotations exported by core; they do not supply their own mapper.

## OWL class references

An `OWLClass` is represented in schemas as an absolute IRI string, including when
nested in records, beans, lists, and arrays. The schema uses `type: string`,
`format: iri`, and a valid-scheme pattern. Class defaults are checked during codec construction.
Schema discovery does not resolve classes, check ontology membership, or add axioms.

Callers can supply a plain OWL API factory through
`new ToolJsonCodec<>(Input.class, Output.class, dataFactory)`, without an editor kit.
The two-argument constructor uses OWL API's default factory. `readArguments()` uses
that factory to create class references; `writeResult()` writes their IRIs.

## Validation and failures

Registration validates basic metadata and root type declarations only.
`ToolJsonCodec.schemas()` returns cached draft-2020-12 input/output schema strings.
`readArguments()` throws public `InvalidToolArgumentsException` for invalid JSON
input, with immutable field details when available. `writeResult()` serializes
and validates the declared output; invalid output raises an exception. Binding
errors do not expose arbitrary constructor/serializer messages in their top-level
messages. No codec method invokes a tool or converts failures into execution results.

Tools may still throw `AgentToolException` for expected execution failures; callers
handle those themselves. The registry does not track running calls.

The existing `ToolExecutionResult`, `AgentToolResult`, `ToolFailure`, and
`ToolStatus` value types remain available, but the discovery services do not
produce execution results.

## Registration checks

- Extensions load in extension-ID order. A duplicate name is rejected after
  construction but before initialization. The rejected tool is disposed and the log names both sources.
- A failed source keeps its claimed name. A later duplicate cannot replace it;
  tools with other names can still load.
- Each tool supplies stable `getName()`, `getDescription()`, `getInputType()`, and
  `getOutputType()` accessors. Blank names/descriptions, null types, primitive roots,
  and generic root classes are rejected. No separate definition object is required.
- JSON schemas, defaults, annotations, and value conversion are not registration
  concerns. A codec incompatibility does not remove or dispose a registered tool.
- Schema generation and caching belong to caller-created codec instances.

Core uses VicTools to generate schemas and NetworkNT to validate them. Those
libraries are embedded in core, not exported to plugins.

## Supporting additional types

Plugins cannot register their own converters. For a type such as
`OWLObjectProperty`, a tool can declare an IRI string and handle validation and
conversion inside its implementation.

## Updating older plugins

Use `AgentToolServices.getRegistry(editorKit)` after the registry hook has started,
then `listTools()` or `findTool()`. The getter never constructs a registry. The
registry itself is the hook at `org.protege.ai.core.AgentToolRegistry`; the separate
initializer and lazy creation are removed. Tool callbacks can retrieve the same
in-progress registry, but other hooks cannot assume startup order.

`AgentToolJsonService`, `JsonToolService`, and `getJsonTools()` are removed.
Create a standalone `ToolJsonCodec` from declared classes and use `schemas()` for
schema strings. Framework-specific tool catalog assembly is now the adapter's
responsibility, not a codec or registry operation. There is no replacement
registry-based `findSchemas()` or `exportDefinitions()` API.

Registry construction/registration accepts concrete `AgentToolPlugin` descriptors.
`AgentToolSource` and `AgentToolPluginImpl` are removed; `AgentToolPlugin` is a class.
Recompile affected callers. Registry execution methods remain removed.
Replace the removed `AgentToolDefinition`/`getDefinition()` API with explicit
metadata and root-type accessors on `AgentTool`. The standard `<class>` entry in
`plugin.xml` names an `AgentToolFactory`, with a public, cheap, no-argument constructor.
Its `createTool(editorKit)` method constructs and configures a fresh tool using
constructor injection. The host validates and initializes that tool; it does not
call `setup`. Tools retain their own Java `execute` method. A factory that throws
before returning its tool owns cleanup of partially acquired resources.
