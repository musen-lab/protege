# Writing an ontology tool

[Back to the developer guide](../README.md)

The registry exposes tool definitions for discovery, not execution. The tool author
decides what the query means and describes those choices in the tool and argument descriptions.

## Choose the ontology and import scope

- Resolve the active ontology once when the call runs. Do not save the active
  ontology during construction: the user can switch ontologies while the tool stays alive.
- Say whether the tool reads only that ontology or also its imports. For OWL API
  methods that accept it, use `Imports.EXCLUDED` or `Imports.INCLUDED` explicitly.
  The imports closure includes the active ontology and its loaded imports,
  including indirect imports. It does not mean every ontology open in Protégé.
- If callers can choose the scope, expose an argument and document its default.
  Keep that choice consistent across filtering, counts, and returned results.
- If required imports are missing, report the limitation or fail with a clear
  message. Do not describe results from an incomplete import set as complete.

The [counts example](../../protege-ai-example/src/main/java/org/protege/ai/example/OntologyCountsTool.java)
reads the active ontology and explicitly excludes imports.

## Explain asserted and inferred results

**Asserted** means recorded in the ontology's axioms. **Inferred** means derived
by a reasoner. Reading axioms through the OWL API does not perform reasoning.
The counts example reports asserted content only.

State which kind of result the tool returns. If it supports both, expose the
choice in its arguments and identify the chosen mode in its result.

For inferred queries, check that the reasoner is ready for the query. In desktop
code, the reasoner manager reports its state through `getReasonerStatus()`.
Having a reasoner object alone does not establish that it is initialized or up
to date. If it is unavailable, report an expected failure, for example:

```java
throw new AgentToolException("REASONER_UNAVAILABLE", "Initialize or synchronize the reasoner first.");
```

Do not silently substitute asserted results for inferred ones. A readiness check
does not lock the reasoner against later changes; handle query failures too.
The editor kit owns its shared reasoner, so tools must not dispose it.

## Limit large results

The registry does not impose a result count limit or shorten results for a model.
For tools that can return large lists:

- Provide a `limit` argument with a documented default and maximum. Check the
  allowed range in the tool; accepting an integer does not make every value valid.
- Use a stable order before selecting the first results, so repeated calls are
  useful to compare.
- Make incomplete results explicit. For example, return `items` and `truncated`.
  Set `truncated` only when more matches exist, not merely when the limit is reached.
- If the tool supports paging, explain how to request the next page. Do not label
  the number returned as the total number of matches unless the tool counted all of them.

A result limit bounds what is returned. It does not guarantee a fast query or
replace an execution timeout. The counts example returns two numbers, so it does
not need a list limit.

## Execution responsibilities

The registry and JSON service no longer execute tools. A caller that owns a tool
instance must handle argument validation, exceptions, execution threads, concurrent
access, cancellation, and lifecycle coordination itself. The discovery services
provide no timeout, exception-to-result conversion, or in-flight-call tracking.
Window closure disposes registered tools immediately rather than deferring disposal
until externally invoked calls finish.

Keep expensive calls off Swing's thread and update UI components on Swing's thread.
Release per-call resources in `finally` or try-with-resources. Do not wait for tool
disposal to close per-call files or connections, or swallow `InterruptedException`.
