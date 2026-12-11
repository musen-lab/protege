# JSON-LD timings across settings — Vaccine Ontology

**Historical matrix:** these measurements precede the flattened-output follow-up.
The formerly timed-out cases have since been optimized; see the
[follow-up implementation and measurements](JSONLD-FLATTENED-OPTIMIZATION.md).
The original results below are retained for comparison.

Measured on December 9, 2026, on the updated `feat/T3-json-ld-serialization` working tree.

The matrix covers all **44 allowed values of the 16 individual settings**, all **four presets**, and six large-context/document-form combinations. After deduplicating default configurations, this is **37 distinct configurations**. This is one-setting-at-a-time coverage plus the listed interactions, not the Cartesian product of all settings.

Times below are **save seconds**, excluding input loading. Each completed configuration uses the median of three fresh JVMs (Java 17.0.8, 4 GiB maximum heap, two active processors, JFR and GC logging enabled). A failure/timeout stops further repetitions of that configuration. All other settings stay at Web-friendly defaults in the individual-setting table. Shared default rows reuse the same three default runs.

Input: the issue’s June 12, 2026 `vo.owl` revision, 40,505,456 bytes, 240,186 axioms. SHA-256: `de4efd2fdfc10ffeb0c5d2efc7555e906167e9ef690e4b7b5252aefa3029dbe8`.

## Presets

| Preset | Median save seconds |
|---|---:|
| WEB_FRIENDLY | 3.416 |
| ROUND_TRIP_SAFE | 4.063 |
| DIFF_FRIENDLY | 3.490 |
| EXPANDED | 2.160 |

`CUSTOM` has no fixed values; it is the label for user-modified preferences.

## Every individual setting value

| Setting | Value | Save seconds |
|---|---|---:|
| Include ontology prefixes | `true` (default) | 3.416 |
| Include ontology prefixes | `false` | 3.527 |
| Prune unused prefixes | `true` (default) | 3.416 |
| Prune unused prefixes | `false` | 3.563 |
| Use @vocab | `true` | 3.568 |
| Use @vocab | `false` (default) | 3.416 |
| Generate terms for | `NONE` | 3.481 |
| Generate terms for | `ANNOTATION_PROPERTIES` | 3.509 |
| Generate terms for | `ALL_PROPERTIES` (default) | 3.416 |
| Generate terms for | `ALL_ENTITIES` | 6.603 |
| Term name source | `LOCAL_NAME` (default) | 3.416 |
| Term name source | `RDFS_LABEL` | 3.658 |
| Term collision policy | `PREFIXED_IRI` (default) | 3.416 |
| Term collision policy | `FIRST_WINS` | 3.670 |
| Term collision policy | `DISAMBIGUATE` | 3.603 |
| Term collision policy | `ERROR` | Rejected: duplicate `contributor` term |
| Document form | `COMPACTED` (default) | 3.416 |
| Document form | `EXPANDED` | 3.088 |
| Document form | `FLATTENED` | 11.439 |
| Compact arrays | `true` (default) | 3.416 |
| Compact arrays | `false` | 3.746 |
| Key ordering | `NONE` | 3.521 |
| Key ordering | `LEXICOGRAPHIC` | 3.622 |
| Key ordering | `KEYWORDS_FIRST` (default) | 3.416 |
| Pretty print | `true` (default) | 3.416 |
| Pretty print | `false` | 3.570 |
| Indent spaces | `1` | 3.612 |
| Indent spaces | `2` (default) | 3.416 |
| Indent spaces | `3` | 3.547 |
| Indent spaces | `4` | 3.623 |
| Indent spaces | `5` | 3.526 |
| Indent spaces | `6` | 3.639 |
| Indent spaces | `7` | 3.647 |
| Indent spaces | `8` | 3.647 |
| Native literal values | `true` (default) | 3.416 |
| Native literal values | `false` | 3.540 |
| Type coercion | `NONE` | 5.344 |
| Type coercion | `ID` (default) | 3.416 |
| Use rdf:type property | `true` | 4.534 |
| Use rdf:type property | `false` (default) | 3.416 |
| Language maps | `true` (default) | 3.416 |
| Language maps | `false` | 3.509 |
| Blank-node embedding | `EMBED_ONCE` (default) | 3.416 |
| Blank-node embedding | `REFERENCE` | 4.160 |

## Large-context interactions

All rows below generate terms for all properties and classes. Other options remain at defaults.

| Document form | Name source | Save seconds |
|---|---|---:|
| COMPACTED | LOCAL_NAME | 6.603 |
| COMPACTED | RDFS_LABEL | 8.283 |
| EXPANDED | LOCAL_NAME | 3.245 |
| EXPANDED | RDFS_LABEL | 3.136 |
| FLATTENED | LOCAL_NAME | Timeout (180 s total JVM limit) |
| FLATTENED | RDFS_LABEL | Timeout (180 s total JVM limit) |

## Evidence and limits

- At the time of this matrix, flattened output with terms for every class remained slow. JFR from the timed-out IRI-name run is dominated by `Context.compactIri` term-definition scans. The flattened path then called the library’s standard compaction. The follow-up linked above addresses that path.
- `termCollisionPolicy=ERROR` intentionally rejects VO: `http://purl.org/dc/elements/1.1/contributor` and `http://purl.org/dc/terms/contributor` would both receive the short name `contributor`. There is no successful export time for that policy.
- The Expanded preset enables the streaming-compatible settings together. Changing only `documentForm=EXPANDED` retains other defaults and uses the whole-document path. Context/term settings have no effect when expanded output is selected.
- Raw repetitions, commands, preferences, JFR files, GC logs and JSON-LD outputs: `benchmark-results/jsonld-issue-78/settings-matrix/` in the parent workspace.
- The 180-second timeout is a whole-JVM limit, including loading. A timeout has no completed save time.
- These are export-completion timings, not semantic-equivalence proofs for every full VO output. The separate serializer regression tests and previously documented full VO round trips remain applicable.
- They measure this machine and the current code. They do not predict the reporter’s exact machine or reproduce every possible combination.

Reproduce any row with `tools/benchmark-jsonld-save.py`, passing `--settings` and the row’s `settings.properties` file. The properties file selects a preset, then applies individual overrides.
