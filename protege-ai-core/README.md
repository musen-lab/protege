# Agent tools

Plugins contribute tools. Each ontology window has its own registry and tool
instances. The registry provides registration, discovery, and lifecycle management;
it no longer executes tools. The JSON service provides schemas and definition export,
not invocation.

| Module | Purpose |
| --- | --- |
| `protege-ai-api` | Interfaces used by tools and agents |
| `protege-ai-core` | Plugin discovery, registry, and JSON schemas |
| `protege-ai-example` | Example tools and their contributed factories |

These modules have no dependency on an AI framework. The API uses Protégé's editor
modules for plugin lifecycle and window access; editor modules do not depend on AI.

## Add a tool

Use the [example plugin](../protege-ai-example/README.md) as a reference.

1. Define non-generic root Java input and output types using the
   [supported types](docs/tool-contract.md#supported-types). Wrapper records may
   contain typed collections such as `List<SearchResult>`.
2. Expose metadata directly through `getName()`, `getDescription()`,
   `getInputType()`, and `getOutputType()`. Return explicit `Class<I>` and `Class<O>`
   tokens; the host does not infer generic arguments from implementation classes.
3. Implement `AgentTool<I, O>`, using constructor injection for required dependencies.
   Its own `execute` method accepts Java input and returns Java output.
4. Implement `AgentToolFactory<I, O>` with a public, cheap, no-argument constructor.
   Its `createTool(editorKit)` method returns a fresh, fully configured but
   uninitialized tool. Tool classes do not require no-argument constructors or setup methods.
5. Register the factory class in `plugin.xml`:

```xml
<extension id="ClassReference" point="org.protege.ai.core.AgentTool">
    <class value="org.protege.ai.example.ClassReferenceToolFactory"/>
</extension>
```

The factory assembles dependencies; tools can keep them in final fields. The host
reads metadata from the returned tool, validates it, and calls `initialise()`.
Rejected tools are disposed without initialization. If creation throws before
returning a tool, the factory must clean up partially acquired resources itself.
Factories have no managed lifecycle: do not retain owned resources on them.
Shared services are borrowed and must not be disposed by tools.

Keep creation, metadata access, and `initialise()` quick: tools load synchronously
on the UI thread while each ontology window starts. An ontology may not be loaded
yet. Supply a live ontology lookup rather than capturing the current ontology in
the factory. Defer network calls, large indexes, and model loading until execution
on a worker thread. See [Writing an ontology tool](docs/ontology-tools.md).

## Discover tools

`AgentToolPlugin` is the concrete descriptor for one `plugin.xml` contribution.
The loader creates it with the owning editor kit; it loads the contributed factory
and creates configured tool instances. The registry and JSON service accept these
descriptors directly. There is no separate source interface or descriptor implementation class.

Obtain the existing services on the Swing thread after the registry hook has
started, and keep the references. Getters never create a registry; access before
startup or after disposal throws an exception. Hook ordering is unspecified, so
another hook must not assume this one has already run. Agent/UI interaction after
window startup can use the populated registry. Tool startup callbacks may retrieve
the same registry while its catalog is still being populated.

The editor kit stores the registry in the model manager's unsynchronized map,
which Protégé writes on the Swing thread.

```java
ToolRegistry registry = AgentToolServices.getRegistry(editorKit);
JsonToolService jsonTools = AgentToolServices.getJsonTools(editorKit);

var tools = registry.listTools();
var tool = registry.findTool("example_ontology_counts");
var schemas = jsonTools.findSchemas("example_ontology_counts");
String catalog = jsonTools.exportDefinitions();
```

The catalog is a JSON array with `name`, `description`, and `inputSchema` for each
registered tool. Each schema is a nested JSON object, not an escaped string.
Export takes a snapshot in registration order without executing tools. Empty or
closed registries return `[]`.

The registry returns tool instances, not separate definition objects. Its list is
an unmodifiable snapshot; the registry still owns tool initialization and disposal. Metadata
accessors must remain stable and usable without an ontology, even after disposal.

Neither `ToolRegistry` nor `JsonToolService` exposes `execute`. There is no managed
execution path through these services. Tool implementations retain their own
Java `execute` method; callers that own such instances are responsible for their
execution, argument handling, errors, threading, and lifecycle coordination.

## Lifetime

- `AgentToolRegistry` is itself an `OWLEditorKitHook`. Protégé constructs it,
  injects the editor kit, and calls `initialise()` during window startup. There is
  no separate initializer or lazy-creation path.
- The registry creates its JSON companion before loading tools. It publishes
  itself under its hook extension ID before tool callbacks; framework storage
  later uses that same key and instance. The JSON companion borrows this registry
  and cannot independently close it.
- JSON schema/default validation still happens before tool initialization; the
  converter refactor is separate from this lifecycle change.
- The host loads each factory through its contributing bundle and passes the
  owning editor kit to `createTool`. It validates the returned tool's metadata,
  then calls `initialise()`. The factory is cached per descriptor/window; every
  creation must return a fresh tool.
- Changing the active ontology does not recreate the registry or tools.
- Closing the window disposes the registry hook and its tools once, in reverse
  registration order, and clears discovery results. Registration after disposal
  is rejected. Getters do not recreate a closed registry.
- There is no in-flight-call tracking or deferred disposal. Do not assume window
  closure waits for externally invoked tools.
- Each window has its own tool instances. Keep window-specific state
  in instance fields rather than static fields.

The iterable registry/JSON-service constructors remain available for standalone
use and tests. A standalone JSON service owns and disposes its registry; it is not
installed as a desktop hook. A no-argument registry instead requires hook setup
and initialization before accepting registration.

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
