# Flattened JSON-LD optimization

Implemented and measured December 9, 2026 on `feat/T3-json-ld-serialization`.
This follow-up addresses the two timeouts in the [settings matrix](JSONLD-SETTINGS-TIMINGS.md).

## Results on Vaccine Ontology

| Configuration | Previous result | Updated median save seconds |
|---|---:|---:|
| Flattened; terms for all classes/properties; IRI local names | 180-second JVM timeout | **7.159** |
| Flattened; terms for all classes/properties; label names | 180-second JVM timeout | **8.618** |
| Flattened; other settings at Web-friendly defaults | 11.439 s | **3.921** |
| Web-friendly compacted control | 3.416 s | 3.467 |

Same June 12, 2026 VO revision and SHA-256 as the original matrix: 40,505,456 bytes,
240,186 axioms, including 112,529 logical axioms. Java 17.0.8, two active processors,
4 GiB maximum heap, JFR profile recording and GC logging enabled. Times exclude loading.
Each updated median uses three fresh JVMs; the previous timeouts include JVM startup/loading,
so they establish no exact completed-save time or exact speedup ratio.

Updated repetitions:

- All classes, IRI names: 7.386, 7.159, 7.051 seconds.
- All classes, label names: 8.669, 8.618, 8.618 seconds.
- Flattened with otherwise-default settings: 3.950, 3.921, 3.836 seconds.
- Compacted control: 3.553, 3.467, 3.467 seconds.

The largest sampled save heap in these runs was 1.53 GiB, including the loaded ontology.
Heap samples are taken every 20 ms and are not exact instantaneous peaks or process RSS.
The final timing runs use a snapshot of compiled classes, so IDE/build recompilation cannot
change the classes between runs. Only the `final-*` directories listed in `summary.json`
are used for the results above.

## Implementation

The library's flattening algorithm still constructs the flat node graph. Its final context
compaction now uses the same indexed/cached context adapter as compacted output. The adapter
preserves flattened output's graph-array wrapping, singleton handling, graph-key selection,
context handling and empty-document behavior.

Flattened graphs retain many distinct blank-node references. Previously, each previously
unseen reference could still scan every context term. When the inverse context has no matching
term, the adapter now applies the existing vocabulary/prefix rules through the index directly.
It preserves vocabulary suffix collisions and the library's shortest/least candidate rules;
value-dependent term selection remains delegated to the library.

No preference changes or upstream class replacements are involved. The adapter continues
to depend on the bundled jsonld-java 0.13.6 package-private compaction hook.
Flattened output still requires whole-document memory; this is not a streaming implementation.

## Validation

- **577 OWL-editor tests pass** on Java 17 with a 512 MiB heap cap and headless AWT. The reactor's
  launcher/core tests also pass, with three core tests skipped.
- New exact JSON-tree comparisons with the bundled `JsonLdProcessor.flatten` cover empty and
  singleton documents, named graphs, lists, shared/cyclic blank nodes, indexed language values,
  graph/identifier aliases, overlapping prefixes, coercion, vocabulary suffix collisions and
  both compact-array settings. Existing preference-combination tests also exercise the new path.
- Full VO outputs from both formerly timed-out cases, the default flattened case and the compacted
  control reopen through the normal intercepting JSON-LD loader and format updater. All **240,186
  axioms** match after normalizing only untagged legacy `rdf:PlainLiteral` to RDF 1.1 `xsd:string`.
  Ontology identity, import declarations and normalized ontology annotations also match.
- The full desktop distribution builds successfully.
- A fresh isolated source build also passes all 577 OWL-editor tests. Its packaged OSGi runtime
  starts cleanly, initializes the preferences UI, saves/reopens all four presets and explicitly
  checks flattened output with terms for all classes. Runtime evidence is in `packaged-smoke-clean/`;
  isolated builds avoid concurrent IDE writes to normal build output.

Raw timings, class hashes, profiles, test logs, full-VO validation and packaged-runtime artifacts
are retained in the parent workspace at
`benchmark-results/jsonld-issue-78/flattened-optimization/`.

## Reproduction

Run the tests and compile the worker as described in [the benchmark guide](JSONLD-SAVE-PERFORMANCE.md).
Then use the runner with three repetitions and this properties file:

```properties
preset=WEB_FRIENDLY
documentForm=FLATTENED
generateTermsFor=ALL_ENTITIES
termNameSource=LOCAL_NAME
```

```sh
python3 tools/benchmark-jsonld-save.py /path/to/vo.owl /private/tmp/vo-flattened \
  --java-home /path/to/jdk17 --settings /path/to/settings.properties --runs 3
```

Use `RDFS_LABEL` for the label-based case. `--classes /path/to/saved/target/classes` selects
a compiled-class snapshot for comparisons or to isolate measurements from IDE builds.
