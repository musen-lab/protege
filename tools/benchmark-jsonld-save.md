# JSON-LD save benchmark

Run from the repository root with JDK 17 and Python 3. Compile the worker and
generate its Surefire test classpath first:

```sh
mvn -pl protege-editor-owl -am test "-DargLine=-Xmx512m -Djava.awt.headless=true"
python3 tools/benchmark-jsonld-save.py INPUT.owl OUTPUT_DIR --java-home JDK_HOME
```

Replace the uppercase placeholders with paths on your machine. Use a writable
output directory outside the source tree. If your environment restricts temporary
directories, configure Java's `java.io.tmpdir` when running Maven and its tests.
The benchmark runner creates and cleans up its own temporary directory per run.

Each repetition starts a fresh JVM with a 4 GiB maximum heap and two active
processors. Defaults are three repetitions and a 180-second whole-JVM timeout.
Save-stage times exclude loading; the timeout includes loading and startup.
Failed or timed-out runs have no completed-save time. Keep the input revision,
checksum, Java version, heap cap and processor count fixed when comparing runs.

The output directory contains JSON-LD exports, stage timings, sampled save heap,
the exact commands, JFR recordings, GC logs and a JSON result for each run.
These are diagnostic measurements; export completion alone does not prove a
semantic round trip. Heap is sampled every 20 ms, includes the loaded ontology,
and is distinct from process RSS.

## Preferences and modes

Pass `--settings SETTINGS.properties` to apply a preset followed by individual
overrides. For example:

```properties
preset=WEB_FRIENDLY
documentForm=FLATTENED
generateTermsFor=ALL_ENTITIES
termNameSource=RDFS_LABEL
```

Keys are preference names such as `prettyPrint`, `useNativeTypes` and
`indentSpaces`. Boolean values are `true`/`false`; enum values use their Java
constant names. Settings belong to an isolated preference instance.

- `--mode default`: measure the whole configurable save.
- `--mode stages`: measure the current dataset, RDF-to-expanded, context,
  shaping/finishing and writing stages separately.
- `--mode stages-all-entities`: stage profiling with terms for every class/property.
- `--mode expanded`, `turtle` or `stock`: representation/library controls.

Turtle mode registers standard OWL API writers on the benchmark's loading manager
before timing begins, and writes `.ttl` files. JSON-LD modes write `.jsonld` files.

Other options: `--runs N`, `--timeout SECONDS`, `--heap SIZE`.
Do not build or recompile classes while measuring them. `--classes CLASSES_DIR`
prepends a saved snapshot of the current compiled classes to isolate timing from
IDE builds. `--baseline-classes CLASSES_DIR` supports older whole-save baselines;
it cannot be combined with stage profiling because those stages describe the
current implementation. No reflection into deleted serializer methods is used.

Record result tables and machine-specific evidence in the issue discussion.
Keep ontology files, profiles and generated measurements out of the repository.

## JSON-LD loading compatibility

The benchmark uses Protégé's loader. With the bundled OWL API 4.5.29, a plain
`OWLManager` using format auto-detection can instead try RDF/JSON first and fail
on a valid JSON-LD `@context`. This parser-selection problem predates this branch;
Protégé's loader wraps that parser's failure so JSON-LD parsing can proceed.

External OWL API clients can supply the JSON-LD format explicitly:

```java
OWLManager.createOWLOntologyManager().loadOntologyFromOntologyDocument(
    new FileDocumentSource(file, new RDFJsonLDDocumentFormat()));
```

This uses `OWLManager` from `org.semanticweb.owlapi.apibinding`, `FileDocumentSource`
from `org.semanticweb.owlapi.io`, and `RDFJsonLDDocumentFormat` from
`org.semanticweb.owlapi.formats`. Tests exercise the explicit hint for every preset.
