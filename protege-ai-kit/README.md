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
- `connection.openai` — private provider client and explicit connection tester.
- `chat.agent` — private session and conversation.
- `shared` — private-bundle registry adapter shared by chat and other kit code.
- `ui.chat`, `ui.preferences` — private native plugins and presentation.

All names above are rooted at `org.protege.ai.kit`. Provider SDK embedding is
private. The API/core modules keep their existing registration, execution and JSON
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
bundle importing only settings/model. GUI editor/OWL/launcher activators are not
started. Test preferences are in memory; developer preferences are never changed.
The headless editor fixture bypasses the UI-heavy editor constructor only; actual
factory/registry/processor/codec execution uses packaged classes and classloaders.
