# Agent tools

Plugins contribute tools. Each ontology window has its own registry and tool
instances. The registry provides registration, discovery, and lifecycle management;
it does not execute tools or depend on JSON conversion. `ToolJsonCodec` is a
separate class in core that generates schemas and converts values from declared
Java classes. Agents/adapters choose when to create codecs.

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
and creates configured tool instances. The registry accepts these descriptors
directly. There is no separate source interface or descriptor implementation class.

Obtain the existing registry on the Swing thread after its hook has started, and
keep the reference. The getter never creates a registry; access before
startup or after disposal throws an exception. Hook ordering is unspecified, so
another hook must not assume this one has already run. Agent/UI interaction after
window startup can use the populated registry. Tool startup callbacks may retrieve
the same registry while its catalog is still being populated.

The editor kit stores the registry in the model manager's unsynchronized map,
which Protégé writes on the Swing thread.

```java
ToolRegistry registry = AgentToolServices.getRegistry(editorKit);
var tools = registry.listTools();
var tool = registry.findTool("example_ontology_counts");
```

The registry returns tool instances, not separate definition objects. Its list is
an unmodifiable snapshot; the registry still owns tool initialization and disposal. Metadata
accessors must remain stable and usable without an ontology, even after disposal.

`ToolRegistry` does not expose `execute`. Tool implementations retain their own
Java `execute` method; callers are responsible for execution, argument handling,
errors, threading, and lifecycle coordination.

## Generate schemas and convert JSON

Create a standalone codec from input and output class tokens. No tool instance,
registry, plugin runtime, or editor kit is required:

```java
var codec = new ToolJsonCodec<>(OntologyCountsArguments.class, OntologyCountsResult.class);
String inputSchema = codec.schemas().inputSchema();
String outputSchema = codec.schemas().outputSchema();
var arguments = codec.readArguments("{}");
String resultJson = codec.writeResult(new OntologyCountsResult(98, 930));
```

The constructor generates and validates the schema/default declarations. The codec
then applies input defaults, validates input JSON, binds Java arguments, and
serializes/validates output values. `InvalidToolArgumentsException` exposes input
validation details; invalid output raises an exception rather than producing success.

For OWL class references, an optional third constructor argument supplies an
`OWLDataFactory`; otherwise the codec uses OWL API's default factory. Callers own
codec creation/caching and framework-specific catalog assembly. There is no
registry-based JSON lookup or catalog export, and no new Maven module.

Registry registration checks basic metadata and non-generic root type declarations,
not JSON compatibility. Unsupported JSON types or annotations fail when a caller
creates the codec; they do not prevent an otherwise valid Java tool from loading.
Schema generation therefore no longer adds work to registry startup.

## Lifetime

- `AgentToolRegistry` is itself an `OWLEditorKitHook`. Protégé constructs it,
  injects the editor kit, and calls `initialise()` during window startup. There is
  no separate initializer or lazy-creation path.
- The registry publishes itself under its hook extension ID before tool callbacks;
  framework storage later uses that same key and instance. There is no JSON
  companion or schema-validation callback.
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

The iterable registry constructor remains available for standalone use and tests.
A no-argument registry requires hook setup and initialization before accepting
registration. A codec has no registry or tool lifecycle to initialize/dispose.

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
