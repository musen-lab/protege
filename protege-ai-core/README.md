# Agent tools

Plugins contribute tools. Each ontology window has its own registry and tool
instances. The registry provides registration, discovery, and lifecycle management;
it no longer executes tools. The JSON service provides schemas and definition export,
not invocation.

| Module | Purpose |
| --- | --- |
| `protege-ai-api` | Interfaces used by tools and agents |
| `protege-ai-core` | Plugin discovery, registry, and JSON schemas |
| `protege-ai-example` | Example tool implementations and factories |

These modules have no dependency on an AI framework. The API uses Protégé's editor
modules for plugin lifecycle and window access; editor modules do not depend on AI.

## Add a tool

Use the [example plugin](../protege-ai-example/README.md) as a reference.

1. Define Java input and result types using the [supported types](docs/tool-contract.md#supported-types).
2. Declare one `AgentToolDefinition` with the name, description, input class, and result class.
3. Implement `AgentTool<I, O>`. Return the shared definition from `getDefinition()`.
   The tool's own `execute` method still accepts Java input and returns Java output.
4. Implement `AgentToolFactory<I, O>` with a public no-argument constructor.
   Return a fresh tool from `createTool(editorKit)`, passing its dependencies.
5. Register the factory in `plugin.xml`:

```xml
<extension id="ClassReference" point="org.protege.ai.core.AgentTool">
    <class value="org.protege.ai.example.ClassReferenceToolFactory"/>
</extension>
```

Keep factory construction, metadata access, and `initialise()` quick. An ontology
may not be loaded yet. Resolve the active ontology once per tool call rather than
saving it in the factory. See [Writing an ontology tool](docs/ontology-tools.md).

## Discover tools

Obtain the services on the Swing thread, normally in a hook's `initialise()`, and
keep the references. The editor kit stores them in the model manager's
unsynchronized map, which Protégé writes on the Swing thread.

```java
ToolRegistry registry = AgentToolServices.getRegistry(editorKit);
JsonToolService jsonTools = AgentToolServices.getJsonTools(editorKit);

var definitions = registry.listTools();
var definition = registry.findTool("example_ontology_counts");
var schemas = jsonTools.findSchemas("example_ontology_counts");
String catalog = jsonTools.exportDefinitions();
```

The catalog is a JSON array with `name`, `description`, and `inputSchema` for each
registered tool. Each schema is a nested JSON object, not an escaped string.
Export takes a snapshot in registration order without executing tools. Empty or
closed registries return `[]`.

Neither `ToolRegistry` nor `JsonToolService` exposes `execute`. There is no managed
execution path through these services. Tool implementations retain their own
Java `execute` method; callers that own such instances are responsible for their
execution, argument handling, errors, threading, and lifecycle coordination.

## Lifetime

- A window hook creates its registry and JSON service. Either getter also creates
  the pair if called before the hook.
- A factory creates each tool, and core calls `initialise()`.
- Changing the active ontology does not recreate the registry or tools.
- Closing the window disposes registered tools once, in reverse registration order,
  and clears discovery results. Registration after disposal is rejected.
- There is no in-flight-call tracking or deferred disposal. Do not assume window
  closure waits for externally invoked tools.
- Each window has its own factory and tool instances. Keep window-specific state
  in instance fields rather than static fields.

Plugin changes take effect in new windows. There is no live registry refresh.
Scheduling, timeouts, cancellation, rollback, and ontology editing are outside this registry.

## Input and result rules

See the [tool contract reference](docs/tool-contract.md) for supported schema types,
optional fields, defaults, nulls, and OWL class references.

## Build and test

Use JDK 25. From the repository root, install dependencies once, then run the tests:

```sh
mvn -pl protege-ai-core,protege-ai-example -am -Dmaven.test.skip=true clean install
mvn -pl protege-ai-core,protege-ai-example test
```

The tests need no desktop window, model, or credentials. They make no network calls.
