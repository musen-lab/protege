# Tool input and result rules

[Back to the registry guide](../README.md)

`JsonToolService` describes declared Java input and result types as JSON Schemas.
It checks contracts during registration and exports definitions. Neither it nor
`ToolRegistry` executes tools. Tool authors do not maintain separate schemas.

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
custom Jackson conversions are not supported. The JSON service rejects unsupported
types before the tool is initialized. Registration logs the source and reason.
Desktop registration includes this check; a standalone registry does not require JSON support.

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
- Core checks defaults at registration. Discovery does not apply defaults to
  arguments or validate calls; there is no execution API on these services.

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
`format: iri`, and a valid-scheme pattern. Class defaults are checked at registration.
Schema discovery does not resolve classes, check ontology membership, or add axioms.

Tests can supply a plain OWL API factory through
`new AgentToolJsonService(sources, dataFactory)`, without an editor kit.
The one-argument constructor uses OWL API's default factory.

## Validation and failures

Registration validates definitions, schemas, and defaults. It does not execute
or validate tool calls. Tools may still throw `AgentToolException` for expected
failures; direct callers must handle exceptions themselves. The registry no longer
converts exceptions into `ToolFailure` results or tracks running calls.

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
- The JSON service checks schemas and defaults before `initialise()`. Rejected
  instances are disposed.
- Generated schemas use draft 2020-12 and are cached for the registered tool.

Core uses VicTools to generate schemas and NetworkNT to validate them. Those
libraries are embedded in core, not exported to plugins.

## Supporting additional types

Plugins cannot register their own converters. For a type such as
`OWLObjectProperty`, a tool can declare an IRI string and handle validation and
conversion inside its implementation.

## Updating older plugins

Obtain discovery services with `AgentToolServices.getRegistry(editorKit)` and
`AgentToolServices.getJsonTools(editorKit)` after the registry hook has started.
The getters only retrieve installed services; they no longer create them. The
registry itself is the hook at `org.protege.ai.core.AgentToolRegistry`; the separate
`AgentToolRegistryInitializer` class and old hook ID are removed. Tool callbacks
can retrieve the same in-progress registry, but other hooks cannot assume startup
order. The desktop JSON companion borrows the hook-owned registry; standalone
JSON-service constructors retain their owning disposal behavior. Core registry/JSON-service constructors
and registration now accept concrete `AgentToolPlugin` descriptors. The
`AgentToolSource` interface and `AgentToolPluginImpl` class are removed;
`AgentToolPlugin` is a class rather than an interface. Recompile affected callers. Use `listTools`, `findTool`,
`findSchemas`, and `exportDefinitions`; both registry execution overloads and JSON
service execution have been removed without a replacement invocation API.
Replace the removed `AgentToolDefinition`/`getDefinition()` API with explicit
metadata and root-type accessors on `AgentTool`. The standard `<class>` entry in
`plugin.xml` names an `AgentToolFactory`, with a public, cheap, no-argument constructor.
Its `createTool(editorKit)` method constructs and configures a fresh tool using
constructor injection. The host validates and initializes that tool; it does not
call `setup`. Tools retain their own Java `execute` method. A factory that throws
before returning its tool owns cleanup of partially acquired resources.
