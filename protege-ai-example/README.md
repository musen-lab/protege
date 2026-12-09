# Example tool plugin

This plugin adds two tools to each ontology window. It has no agent, chat, or
execution menu of its own. The plugin is not bundled with the desktop application.

| Tool | What it does |
| --- | --- |
| `example_ontology_counts` | Counts asserted classes and axioms in the active ontology, excluding imports. |
| `example_class_reference` | Returns an `OWLClass` unchanged to demonstrate conversion between Java and JSON. |

## Build and install

Run the commands below from the repository root.

### 1. Check Java

Maven must use JDK 25:

```sh
mvn -version
```

The output must report Java 25. If it reports another version, set `JAVA_HOME` to
your JDK 25 installation directory and run the check again.

### 2. Build the example plugin

```sh
mvn -pl protege-ai-example -am -Dmaven.test.skip=true clean install
```

### 3. Build the desktop application

This includes the `protege-ai-api` and `protege-ai-core` modules you just built
and installed:

```sh
mvn -pl protege-desktop -DskipTests package
```

### 4. Copy the example plugin

Copy the example JAR into the new desktop application's `plugins` folder:

```sh
cp protege-ai-example/target/protege-ai-example-6.0.0-alpha-1.jar \
  protege-desktop/target/protege-6.0.0-alpha-1-platform-independent/Protege-6.0.0-alpha-1/plugins/
```

Verify that the folder contains `protege-ai-example-6.0.0-alpha-1.jar`:

```sh
ls -l protege-desktop/target/protege-6.0.0-alpha-1-platform-independent/Protege-6.0.0-alpha-1/plugins/
```

If using the macOS app bundle instead, copy the JAR into
`Protégé.app/Contents/plugins`.

### 5. Start the new desktop application

If this desktop application is already running, close it first so it can load
the new plugin.

The platform-independent build does not include Java. On macOS or Linux, set
`JAVA_HOME` before launching, even if `mvn -version` already reports Java 25.
Replace `/path/to/jdk-25` below with your JDK 25 home directory (on macOS, this
usually ends in `Contents/Home`):

```sh
export JAVA_HOME="/path/to/jdk-25"
"$JAVA_HOME/bin/java" -version
```

The version check must report Java 25. This setting lasts for the current terminal
session; set it again if you open a new terminal. If the launcher reports
`jre/bin/java: No such file or directory`, check this setting first.

Then launch from the repository root:

```sh
./protege-desktop/target/protege-6.0.0-alpha-1-platform-independent/Protege-6.0.0-alpha-1/run.sh
```

Keep the terminal open while Protégé runs. Startup messages appear there.

## Discover the tools

After the ontology window's registry hook has initialized, obtain the existing
registry on the Swing thread. This getter does not create a registry:

```java
ToolRegistry registry = AgentToolServices.getRegistry(editorKit);
var tools = registry.listTools();

// Separately, when an agent adapter needs JSON schemas:
var codec = new ToolJsonCodec<>(OntologyCountsArguments.class, OntologyCountsResult.class);
String inputSchema = codec.schemas().inputSchema();
String outputSchema = codec.schemas().outputSchema();
```

The registry has no JSON-service dependency or execution method. The codec needs
only Java classes, not loaded tools; catalog assembly belongs to the agent adapter.
The example execution menu has been removed. Tool implementations retain their Java `execute`
methods; the automated tests call owned tool instances directly. Neither tool
changes the ontology. See the [registry guide](../protege-ai-core/README.md) for
current discovery and lifecycle behavior.

## Use this plugin as a starting point

| File | What to copy or adapt |
| --- | --- |
| [ClassReferenceTool](src/main/java/org/protege/ai/example/ClassReferenceTool.java) | A minimal tool with explicit metadata/type accessors and an `execute` method. |
| [OntologyCountsTool](src/main/java/org/protege/ai/example/OntologyCountsTool.java) | A tool that looks up the active ontology once per call. |
| [ClassReferenceToolFactory](src/main/java/org/protege/ai/example/ClassReferenceToolFactory.java) | A context-free factory returning a fresh tool. |
| [OntologyCountsToolFactory](src/main/java/org/protege/ai/example/OntologyCountsToolFactory.java) | Constructor injection of a live ontology supplier from the editor kit. |
| [plugin.xml](src/main/resources/plugin.xml) | One extension entry per tool, pointing to its factory class. |

Each tool supplies its own name, description, input class, and output class through
explicit accessors. The factory has a public no-argument constructor; the tool may
require dependencies in its constructor. `OntologyCountsToolFactory` supplies a live
active-ontology lookup, stored in a final field. Neither tool needs a setup method.
Callers can create core's standalone `ToolJsonCodec` from ordinary Java input/output
classes. JSON support is checked when creating the codec, not during registration.
See [input and result rules](../protege-ai-core/docs/tool-contract.md) for supported
types, defaults, and nulls.

## Run automated tests

After building, run this from the repository root:

```sh
mvn -pl protege-ai-example test
```

The tests run without a window. They check metadata, ontology switching, and direct
Java tool results, including that class reference calls leave Pizza's axioms unchanged.
