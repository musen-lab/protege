# Ontology AI chat

Enable **Window → Tabs → Ontology AI chat** in an OWL ontology window. Configure
**Preferences → AI model settings** (also available from the tab's Connection
preferences button), then send a message. For example: “Find heart”, followed by
“List the direct parents of https://example.org/Heart”. The assistant can search
entities and list directly asserted named parent/child classes through the existing
window's registered tools. Shared labels are not unique identifiers; use a full IRI
to disambiguate. This is not a reasoner or a general ontology-editing interface.

Press **Enter** to send or **Shift+Enter** to insert a newline. The prompt grows
with explicit and wrapped lines, up to eight lines, then scrolls internally. The
bottom row has **Connection preferences...** on the left and **Reset chat**, then
**Send**, on the right. Idle Ready and ontology-change clearing notices are not
shown; working/error feedback remains. Ontology changes still clear the chat and
cancel old work. Input-method composition is guarded where Swing reports it;
native IME confirmation behavior still needs platform-specific manual review.

Send (including Enter) and the input are disabled unless the active ontology is
still managed by the window and `OWLOntology.isEmpty()` is false. Otherwise the tab
shows **Open an ontology to start chatting.** This includes automatic
startup, explicit New and loaded empty ontologies. Content changes, load and active
switches refresh eligibility and clear the old conversation as before.

OWL API 5.5.1 considers an ontology empty when it has no local axioms and no
ontology annotations. A declaration, annotation assertion or ontology annotation
is enough to make it nonempty; it need not have logical axioms. Its identifier,
import declarations and imported ontologies' axioms do not make the root nonempty.
This uses the native root method, not an imports-inclusive count. Saving an empty
ontology alone does not enable chat. Connection preferences remain available.
Reset chat is disabled until a message/conversation exists, and is available during
a request to cancel it.

## Connection preferences

- **API URL:** an explicit absolute HTTP(S) OpenAI-compatible API base, such as
  `http://localhost:1234/v1`, or a full endpoint ending in `/chat/completions`, such
  as `https://aiapi-prod.stanford.edu/v1/chat/completions`. Include `/v1` if the
  server requires it. Full endpoint entries (with or without trailing slashes) are
  normalized to an equivalent base before the SDK appends `chat/completions` once.
  For example, both `/proxy/team/v1` and `/proxy/team/v1/chat/completions/` send to
  `/proxy/team/v1/chat/completions`; custom prefixes and encoded path segments are
  retained. Other paths are treated as API bases, not guessed endpoint types.
  Embedded credentials, query parameters and fragments are rejected. No default
  remote server is selected. Prefer HTTPS for non-loopback servers. The Stanford
  URL is a configuration example, not a verified service/authentication claim.
- **Model identifier:** the server's exact model ID. It must support chat
  completions and function/tool calling with JSON object parameter schemas.
- **API key:** optional and masked. A blank key sends no Authorization header,
  suitable for unauthenticated local servers. Setting/changing/clearing the key
  takes effect only on Apply/OK. It is **session-only**, shared across chat tabs,
  and must be re-entered after restarting Protégé. It is never written to Java
  Preferences or files. Do not put credentials in the URL or model identifier.
- **Request timeout:** 1–120 seconds per HTTP request, with no automatic retries.
  The UI additionally bounds each Send, including tool calls, to 90 seconds.
- **Temperature:** optional 0–2 override. Leave disabled for provider defaults or
  models that reject this option. No speculative provider controls are sent.

Non-secret options use Protégé's application PreferencesManager set
`org.protege.ai.chat` / `connection` (retained for compatibility). The existing `endpoint` preference continues
storing the normalized base URL; existing saved base settings remain valid. Full
endpoint input is displayed as that equivalent base after Apply. Cancel discards the panel's draft, including
key edits. Invalid settings leave the previous configuration intact and show a
safe error; the host Preferences dialog may close, so reopen it to correct them.
Opening, validating or applying preferences makes no network request.

**Check API connection: Test connection** is one horizontal unit in the right
input column, with the left parameter slot empty. It uses the current **unsaved**
fields. The single button is disabled while testing; there is no initial result or helper
message. After completion, an inline green success or red failure message conveys
the outcome in text. The test sends one short model prompt without tools, ontology
content or chat memory. Success means a model response was received, not just that
a URL parsed; remote response/error bodies are not displayed. Testing does not save
settings or change the shared session key. The selected timeout bounds the test;
field edits, Apply and disposal cancel owned work and clear stale results. Cancellation cannot undo a request already
received by a provider. Neither closing Preferences nor opening the chat tab runs
a preflight. Normal chat **Send** makes the actual conversation request directly;
connection failures/timeouts/empty responses produce safe feedback and leave busy
state, rather than starting a separate connection check.

Apply/OK cancels requests and clears conversations in all open chat tabs; their
next Send creates a new client/session from one validated immutable configuration.
Provider/model settings are never switched within a conversation. Conversations
are separate for each tab/window; only connection settings and the session key are
application-wide. Reset clears the current conversation. Active ontology changes,
reload/load and ontology changes reported by the window model manager also cancel
work and clear context. Disposing the tab detaches listeners and closes only its
own session/client/workers, not the registry or ontology model.

## Data and supported protocol

**Send transmits your conversation and tool results to the configured endpoint.**
Results may contain ontology IRIs, labels and entity types, including imports.
Choose a trusted endpoint and respect your ontology's data policy. There is no
background inference request, automatic ontology upload, new telemetry, or Langfuse
service dependency. Request/response logging is disabled, credentials are omitted
from configuration diagnostics, and transport failures display a generic error.

This uses non-streaming OpenAI-compatible **Chat Completions** with LangChain4j
1.25.0 AI Services and ToolExecutor, not the Responses API, Azure-specific routing,
or provider-specific authentication. Compatibility depends on the configured
server/model's tool-calling and JSON Schema support. A deterministic fake model
and loopback HTTP server verify wiring, not any particular real model's accuracy.
The agent has a 40-message memory and an eight-tool-round-trip limit.

The session explicitly fails the invocation on SDK argument exceptions and on
unexpected tool execution exceptions. Their raw messages are not sent to the model
or retained as tool-error text in chat memory; the SDK may retain a generic failed-tool
result so the next turn remains valid. An exception implementing
`ToolErrorVisibleToLlm` may expose only its deliberately authored nonblank
`messageForLlm()`; a blank message fails closed. UI errors remain generic.

Normal core argument validation and declared `AgentToolException` failures are
still returned as `AgentToolResult` status/message envelopes, not thrown through
these SDK handlers. **Tool authors remain responsible for making ordinary returned
results and declared failure messages safe to send to the configured model.** The
explicit policy is not a sanitizer for arbitrary plugin output or a plugin sandbox.

The session guards each actual model request and each injected tool executor before
and after execution against closure, interruption and its explicit current-context
predicate. These are executor wrappers, not advisory AI Services observer callbacks.
The session takes an ordered, unmodifiable snapshot of supplied bindings; callers
must supply nonnull executor values. It does not clone executors or make shared
tools thread-safe.

The registry adapter captures already registered concrete tools and their input
contracts at adaptation time. Execution validates arguments through the core input
processor and invokes that captured tool without looking it up again, even if its
registry entry was later removed or replaced. Callers still coordinate tool lifetime
and disposal; captured bindings do not extend a tool's safe lifetime. AI Services
handles unknown names using the session's `NOT_FOUND` strategy. The adapter itself
has no conversation-context or JSON-codec dependency (the input processor still
requires its codec). Both successful and failed results now use
`AgentToolResult.asText()` (`status: CODE`, then `message:` and the message).
Successful JSON/text payloads remain intact inside that message envelope; failures
no longer use the adapter's former JSON status/message object. Core status
generation and the direct tool API are unchanged. The shared adapter takes an
input-contract factory and ready `AgentToolExecutor`; `adapt(registry)` captures
bindings in the registry's iteration order without retaining the registry.

Tool work and model calls run off Swing's event thread. Invalidation guards prevent
late replies and further tool calls from an old context; cancellation cannot undo
data already sent. Ontology edits are not an atomic snapshot with a background
read: an edit can race a query, and invalidated/error responses should be retried
in the new conversation. Results remain asserted ontology facts, not inferred
hierarchy. Desktop integration tests resolve the packaged graph, activate headless
infrastructure and AI bundles, and instantiate native contributions through the real
registry. This is not proof of live macOS appearance or a launched GUI application.
