# Protégé AI kit

One Maven/OSGi bundle, `edu.stanford.protege:protege-ai-kit` /
`org.protege.ai.kit`, supplies reusable ontology tools, an ontology chat tab and
native **AI model settings** preferences. It replaces `protege-ai-tools` and
`protege-ai-chat`; do not deploy those old bundles alongside it.

## Packages

- `org.protege.ai.kit.tools` — exported tools, factories and immutable result DTOs.
- `org.protege.ai.kit.model` — exported validated immutable `ModelConnection`.
- `org.protege.ai.kit.settings` — exported `ModelConnectionSettings` and non-secret
  immutable `ModelConnectionOptions`.
- `settings.internal` — private Protégé preferences persistence implementation.
- `langchain.client` — exported `ModelClient` resource-ownership contract and
  `OpenAiModelClient`, an OpenAI-compatible implementation.
- `langchain.adapter` — exported `LangChainToolAdapter` for registered tool bindings.
- `chat.agent` — private `ChatConversation` / `OntologyChatConversation` and internal
  `OntologyChatSession` (`AutoCloseable`, not a UI conversation).
- `ui.preferences.ModelConnectionTester` — private explicit connection tester.
- `ui.chat`, `ui.preferences` — private native plugins and presentation.

All names above are rooted at `org.protege.ai.kit`. Provider/HTTP SDK implementations
remain private; the LangChain4j chat API packages listed below are exported from the
same embedded SDK, with one class identity. The API/core modules keep their existing registration, execution and JSON
responsibilities. See [tools](docs/ontology-tools.md) and [chat](docs/ontology-chat.md)
for behavior, UI fields and data/privacy boundaries.

## Reusing application settings in another plugin

Depend on the kit artifact and import only `org.protege.ai.kit.settings` and
`org.protege.ai.kit.model` in your bundle. No chat UI or LangChain4j dependency is
needed. Acquire the application configuration at your plugin's composition boundary:

```java
import org.protege.ai.kit.settings.ModelConnectionSettings;
import org.protege.ai.kit.model.ModelConnection;

// On initialise:
settings = ModelConnectionSettings.application();
onChange = this::invalidateOwnSession;
settings.addListener(onChange);

// Only on your own user's Send:
ModelConnection connection = settings.snapshot(); // local validation, no network
sendWithOwnSession(prompt, connection);

// On disposal:
settings.removeListener(onChange);
closeOwnSession();
```

Callbacks run synchronously on the applying thread, after publishing options,
credential and revision, outside the settings lock. Invalidate guards promptly,
marshal UI changes to the EDT and unsubscribe on disposal. An already executing
callback may finish after unsubscription. Each plugin owns its conversation,
memory, transport, tool bindings, cancellation and stale-response protection;
**shared configuration never means shared histories or clients**.

`values()` can contain unconfigured drafts; `snapshot()` and `apply()` validate
locally using the existing URL normalization/model/timeout/temperature rules.
`apply(options, key)` copies the optional credential; null/empty clears it.
`sessionKeyCopy()` returns a caller-owned array to wipe after use. Snapshots are
immutable and diagnostics redact credentials. Trusted plugins can read a supplied
credential: this is not a plugin security sandbox or encrypted-memory guarantee.

Non-secret persistence intentionally retains the original preferences set/node
`org.protege.ai.chat` / `connection` and keys `endpoint`, `model`, `timeoutSeconds`,
`useTemperature`, `temperature`. The optional masked API key stays memory-only.
Opening, applying or closing preferences/tab never probes an endpoint. Only the
explicit **Test connection** action or normal **Send** performs inference.

The single chat extension uses Eclipse's native explicitly qualified ID
`org.protege.ai.chat.OntologyChatTab`, while its contributor/class come from the
kit. Existing saved visible-tab IDs and per-tab configuration identities therefore
remain valid without duplicate registrations or platform migrations. Tool extension
IDs move to `org.protege.ai.kit.*`; tool capability names remain unchanged. Java
consumers must update old tool imports to `org.protege.ai.kit.tools` and old artifact
or Require-Bundle coordinates to the kit.

## Owning a reusable LangChain4j model client

A plugin can reuse the configuration supported by Preferences without sharing a
client or conversation. `ModelClient extends AutoCloseable` exposes
`ChatModel model()` and `void close()` (no checked exception). Instantiate the
provider implementation, keep it for your plugin's own requests, and close it on
invalidation/disposal. For example (fields belong to your plugin):

```java
import org.protege.ai.kit.langchain.client.ModelClient;
import org.protege.ai.kit.langchain.client.OpenAiModelClient;
import org.protege.ai.kit.model.ModelConnection;
import org.protege.ai.kit.settings.ModelConnectionSettings;

private ModelConnectionSettings settings;
private Runnable changed;
private ModelClient client;

// On initialise (local only; no inference):
void initialiseModel() {
    settings = ModelConnectionSettings.application();
    changed = this::invalidateModel;
    settings.addListener(changed);
}

// On your user's Send, on your own request executor:
String send(String prompt) {
    if (client == null) client = new OpenAiModelClient(settings.snapshot());
    return client.model().chat(prompt);
}

// Coordinate this with Send/cancellation in your plugin; callbacks are synchronous.
void invalidateModel() {
    if (client != null) { client.close(); client = null; }
    // Also invalidate your plugin's own conversation memory and pending responses.
}

void disposeModel() {
    settings.removeListener(changed);
    invalidateModel();
}
```

For independent configuration, replace `settings.snapshot()` with a caller-owned
`new ModelConnection("http://127.0.0.1:8080/v1", "my-model", 30, null, null)`.
Reading settings and constructing a client do not perform network inference.
Only an explicit model request does. Optional credentials remain session-only;
never log or persist keys, request bodies, or provider errors containing secrets.

The returned `ChatModel` is borrowed, not independently owned. Close is idempotent
and requests asynchronous HTTP transport shutdown; it does not wait for in-flight
work. `model()` still returns the same reference after close, but callers must not
use it after disposal. No memory/history, shared client, service, lease, or global
model instance is introduced. The owner coordinates concurrency and cancellation.

### Adapting registered ontology tools

The exported adapter borrows a `ToolRegistry`; it does not own/dispose the registry
or tools. Construct it using the existing exported core infrastructure:

```java
var json = ToolJsonConfiguration.createJsonMapper();
var codec = new ToolJsonCodec(json.reader(), json.writer());
var adapter = new LangChainToolAdapter(new AgentToolInputContractFactory(json),
        new AgentToolExecutor(new AgentToolInputProcessor(codec)));
var bindings = adapter.adapt(registry); // Map<ToolSpecification, ToolExecutor>
// Supply bindings to your own orchestration, or explicitly execute one:
String result = bindings.values().iterator().next().execute(request, memoryId);
```

Import `org.protege.ai.kit.langchain.adapter.LangChainToolAdapter`, core types from
`org.protege.ai.core`, registry types from `org.protege.ai.api`, and any concrete
ontology tools from `org.protege.ai.kit.tools`. The owning plugin keeps registry,
ontology and execution guards valid and disposes its own registry. Tool schemas
and results use the existing core Jackson supplier; never embed incompatible API,
core, Jackson or SDK copies in the consuming bundle.

### OSGi / SDK compatibility

Import `org.protege.ai.kit.langchain.client` and, for tools,
`org.protege.ai.kit.langchain.adapter`, plus `model` and
(optionally) `settings`, using `[6,7)`. Compile against the kit's LangChain4j
**1.25.0** dependencies. Import SDK packages your bytecode uses with
`version="[1.25,1.26)"`; **do not embed another SDK copy** in your bundle. The kit
supplies these exact SDK API packages at version `1.25.0`, with bnd-generated
`uses` wiring:

- `dev.langchain4j` (API annotations), `dev.langchain4j.agent.tool`
- `dev.langchain4j.data.audio`, `dev.langchain4j.data.image`,
  `dev.langchain4j.data.message`, `dev.langchain4j.data.pdf`, `dev.langchain4j.data.video`
- `dev.langchain4j.exception`, `dev.langchain4j.model`, `dev.langchain4j.model.batch`
- `dev.langchain4j.model.chat`, `dev.langchain4j.model.chat.listener`,
  `dev.langchain4j.model.chat.request`, `dev.langchain4j.model.chat.request.json`,
  `dev.langchain4j.model.chat.response`, `dev.langchain4j.model.output`
- `dev.langchain4j.invocation` (the ToolExecutor context API)
- `dev.langchain4j.service.tool`, with OSGi class visibility filtered to
  `ToolExecutor`, `ToolExecutionResult` and its builder only

These are the public signature closure for the chat API: request/response builders,
messages (including multimodal content), tools/JSON schemas, listeners, model
metadata/token usage, capabilities and adjacent batch types sharing its packages.
Runtime implementations and coverage annotations in `internal` remain private.
The tool executor's context/result signatures are available without exposing the
rest of the AiServices tool machinery in its shared SDK package. API/core/Jackson
imports resolve from the existing API/core bundles with bnd-generated `uses`
constraints; SDK exports resolve from the kit with substitution disabled.
This is a versioned **LangChain4j-specific client/tool API**, not a promise to export
`AiServices`, RAG, every provider, or arbitrary SDK modules, nor a security sandbox.
An external bundle can call `ChatModel.chat(ChatRequest)` and read
`ChatResponse.aiMessage().text()` / token metadata using these imports.

## Deterministic verification

With JDK 25 and Maven 3.8.1 or newer:

```sh
mvn -pl protege-desktop,protege-ai-example -am clean verify \
  '-Dtest=org.protege.ai.**' -Dsurefire.failIfNoSpecifiedTests=false \
  -Dit.test=AiBundlesResolutionIT -Dfailsafe.failIfNoSpecifiedTests=false \
  -Djava.awt.headless=true
```

This runs every current API/core/kit/example test and the desktop packaged-consumer
checks, while not selecting unrelated editor suites that contact external services.
Kit tests use in-memory ontologies/models or loopback HTTP, never a live provider.
The desktop test verifies all four distribution directories and three zip archives,
real transitive Felix resolution, headless infrastructure/AI bundle activation,
all five native registrations, saved-tab compatibility and a separate third-party
bundle importing only settings/model. A second compiled, installed and started
consumer bundle imports the public client and SDK API from the kit, links public
SDK signatures, constructs independent clients from isolated default settings and
explicit local configuration, and makes two deterministic loopback requests. It
checks class identity, independent history/lifecycle and idempotent disposal;
instantiates the exported adapter through core, adapts and executes all three real
registered tools through SDK ToolExecutor/context/result APIs, with API/core/Jackson
supplier identity checks. Provider/HTTP/unrelated AiServices implementation classes stay private. GUI editor/OWL/launcher activators are not
started. Test preferences are in memory; developer preferences are never changed.
The headless editor fixture bypasses the UI-heavy editor constructor only; actual
factory/registry/processor/codec execution uses packaged classes and classloaders.
