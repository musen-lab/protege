# JSON-LD save performance — issue #78

Measured on December 9, 2026 for [issue #78](https://github.com/musen-lab/protege/issues/78),
against task-branch baseline `ef327794` (`feat/T3-json-ld-serialization`).

## Input and method

- Vaccine Ontology [`vo.owl` at `cd7d4a3e915c69eec015ef6682fb465ea6d5fe93`](https://github.com/vaccineontology/VO/blob/cd7d4a3e915c69eec015ef6682fb465ea6d5fe93/vo.owl), the June 12, 2026 revision cited in the issue.
- 40,505,456 input bytes; SHA-256 `de4efd2fdfc10ffeb0c5d2efc7555e906167e9ef690e4b7b5252aefa3029dbe8`.
- 240,186 OWL axioms, including 112,529 logical axioms.
- Java 17.0.8, fresh JVM per run, `-Xmx4g -XX:ActiveProcessorCount=2`, JFR profile recording and GC logging enabled.
- Timings exclude loading and validation. Default Web-friendly settings retain pretty printing, native literals, language maps and blank-node embedding. No preferences are silently changed.
- Save heap is sampled every 20 ms and includes the already-loaded ontology. It is not an exact instantaneous peak or process RSS.

## Results

| Configuration | Baseline save seconds | Updated save seconds | Baseline sampled peak heap | Updated sampled peak heap |
|---|---:|---:|---:|---:|
| Web-friendly default, 311 context entries | 11.650 median | 3.614 median | 2.42 GiB | 1.46 GiB |
| Web-friendly with terms for all properties/classes, 15,123 context entries | Timed out during compaction at the 180-second JVM limit | 6.672 median | Not reported for incomplete run | 1.46 GiB |

Three completed runs per reported median. Default baseline runs: 11.533, 11.898, 11.650 seconds;
updated: 3.701, 3.614, 3.582 seconds. All-properties/classes updated runs: 6.844, 6.637, 6.672 seconds.
Heap columns give the largest sampled save heap across those completed runs.
The default save is approximately 3.2 times faster (69% less elapsed save time).
The large-context baseline did not finish, so its exact speedup is unknown.

Single-run controls on the same source: Turtle 1.943 seconds, stock OWL API JSON-LD 3.374 seconds,
Expanded 2.275 seconds. These controls emit different representations and are not equivalent-output comparisons.
Updated Web-friendly re-saves also completed from Turtle (3.661 seconds) and JSON-LD (3.762 seconds).
The JSON-LD re-save uses Protégé's intercepting loader and document-format updater.

## Changes and profiling evidence

The baseline default stage sample spent 3.283 seconds generating the draft JSON-LD, 1.276 seconds
rebuilding RDF, 0.126 seconds constructing context, 6.461 seconds shaping/finishing, and 0.083 seconds writing.
JFR execution samples identify jsonld-java's `Context.compactIri` term-definition scan as the dominant
CPU cost, especially with terms generated for every class.

The configurable serializer now renders RDF directly into a deduplicated dataset using the same
OWL API renderer as Expanded. It avoids the temporary JSON-LD draft, its parse, and JSON-LD-to-RDF
conversion. Literal/type preferences, list reconstruction and final shaping remain separate stages.

Compaction uses an adapter next to the **bundled jsonld-java 0.13.6** classes, because its context
compaction hook is package-private. No upstream classes are replaced and no dependency version changes.
The adapter delegates value-dependent term selection to the library, caches identifier/type calls and
literal metadata signatures per save, and indexes identifier prefix candidates. The library still
applies candidate collision and shortest/least rules. Node and list value selection is delegated.
This integration deliberately depends on that pinned version; retain the equivalence tests when upgrading it.

## Validation

- All **575 OWL-editor tests** pass on Java 17 with a 512 MiB cap and headless AWT. The reactor's launcher/core tests also pass; three core tests are skipped.
- Added comparisons with the previous draft pipeline across native-literal, RDF-type and missing-type settings, including lists, cyclic/shared blank nodes, ontology/axiom annotations, imports, Unicode and lexical integers.
- Added compaction comparisons with the bundled processor for contexts with overlapping prefixes, aliases, candidate collisions, `@base`, `@vocab`, language maps, coercions, indexed values, arrays and empty documents. Cache keys preserve value-dependent distinctions.
- Added cancellation and colliding-hash regression coverage. jsonld-java's comparable default-graph quads cannot safely serve as direct hash-set keys when a bucket treeifies; the dataset builder uses a non-Comparable wrapper with an ordered hash.
- Full VO files from the baseline, updated default, updated all-properties/classes and Expanded paths reopen through the normal intercepting JSON-LD loader and format updater. All 240,186 axioms match after normalizing only untagged legacy `rdf:PlainLiteral` to RDF 1.1 `xsd:string`; ontology identity, import declarations and ontology annotations also match.
- Desktop packaging succeeds. An isolated packaged-runtime check activates the real OWL editor OSGi bundle, initializes/applies the Swing preferences panel, and saves/reopens the 17-axiom zoo fixture with all four presets using the registered storer. The test session uses temporary/in-memory settings and exits normally.

These are automated serializer, loader and packaged UI checks, not a manual File → Save As click-through.
The reported 13–15 minute default delay was not reproduced on this machine. The issue's exact build,
heap and preferences remain unknown. Large-context compaction was independently reproduced as slow.
Compacted/flattened saves still hold whole-document structures; the Expanded streaming path and the
JSON-LD reader retain their existing resource characteristics. The follow-up below also optimizes
flattened context compaction. Java 11/21 and additional large ontologies were not benchmarked here.

## Flattened-output follow-up

Flattened output now shares the indexed/cached context compaction adapter while retaining
jsonld-java's graph-flattening algorithm and its wrapping behavior. Missing inverse-context
entries also use indexed prefix lookup, so distinct blank-node references avoid full term scans.
See [follow-up measurements and validation](JSONLD-FLATTENED-OPTIMIZATION.md).

## Reproduction

From the repository root, compile and test using a writable temporary directory:

```sh
env JAVA_HOME=/path/to/jdk17 MAVEN_OPTS='-Xmx512m -Djava.io.tmpdir=/private/tmp' \
  mvn -o -pl protege-editor-owl -am test \
  '-DargLine=-Xmx512m -Djava.io.tmpdir=/private/tmp -Djava.awt.headless=true'

python3 tools/benchmark-jsonld-save.py /path/to/vo.owl /private/tmp/jsonld-default \
  --java-home /path/to/jdk17 --runs 3

python3 tools/benchmark-jsonld-save.py /path/to/vo.owl /private/tmp/jsonld-all-entities \
  --java-home /path/to/jdk17 --mode stages-all-entities --runs 3
```

The manual worker is compiled with the tests but is not a timing-sensitive unit test.
The runner obtains the test classpath from Surefire XML and retains each output, JFR recording,
GC log, stage timings, heap sample and command in the specified output directory.
`--mode stages` splits the configurable path into measured stages; `turtle`, `stock` and `expanded`
provide controls. To compare the old pipeline, build `ef327794` in a separate checkout and supply its
`protege-editor-owl/target/classes` directory with `--baseline-classes`; keep the current worker compiled.
The old pipeline's private draft method is accessed reflectively only by this benchmark.

For individual preferences, pass `--settings /path/to/settings.properties`. The file selects a
`preset` first, then applies setting overrides using their preference names, for example:

```properties
preset=WEB_FRIENDLY
generateTermsFor=ALL_ENTITIES
documentForm=FLATTENED
```

The follow-up [settings matrix](JSONLD-SETTINGS-TIMINGS.md) records all individual values,
all four fixed presets and the selected large-context combinations.

The original run logs, profiles, validation helpers and raw summary remain in the parent workspace's
`benchmark-results/jsonld-issue-78/` directory; ontology and profile binaries are not part of this source change.
