# Example tool plugin

This plugin adds two tools to each ontology window. It has no agent or chat of
its own. A **Tools → Run example tools...** menu item lets you try both tools
without a model or API key. The plugin is not bundled with the desktop application.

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

## Try the tools

1. In the desktop application you just launched, open an ontology with **File → Open**.
   You can use `protege-editor-owl/src/test/resources/ontologies/pizza.owl` from this repository.
2. Choose **Tools → Run example tools...**.
3. In the results window, check that both tools report `SUCCESS`. Each shows its
   input JSON, Java result, and result JSON. The counts describe the active
   ontology, excluding imports. The class reference returns the fixed IRI
   `https://example.org/Pizza`; that class need not exist in your ontology.

Neither tool changes the ontology. You can also run them on a new, empty ontology;
the counts will be zero. If a tool fails, its status and message appear in the
results window.

The [menu action](src/main/java/org/protege/ai/example/RunExampleToolsAction.java)
obtains the window's JSON service and calls both tools by name on a worker thread.
It uses the tools discovered by the registry, rather than constructing them itself.

## Call tools from your own plugin

The Java snippets below belong in an agent or other plugin with access to an
`OWLEditorKit`. They are not commands to paste into a terminal. The caller needs
`protege-ai-api` for the interfaces and `protege-ai-core` for `AgentToolServices`.

Obtain the JSON service on the Swing thread and keep it for later calls:

```java
JsonToolService jsonTools = AgentToolServices.getJsonTools(editorKit);
```

Calls run on the caller's thread. Use a worker thread for expensive work.

**Count ontology content:**

```java
AgentToolResult counts = jsonTools.execute("example_ontology_counts", "{}");
```

On success, `counts.content()` is JSON such as
`{"classCount":98,"axiomCount":930}`. The values depend on the active ontology.
Changing the active ontology changes the next call's target.

**Convert a class reference:**

```java
AgentToolResult result = jsonTools.execute("example_class_reference",
        "\"https://example.org/Pizza\"");

if (result instanceof AgentToolResult.Success<?> success) {
    OWLClass owlClass = OWLClass.class.cast(success.value());
    String json = success.json();
}
```

The result contains an `OWLClass` and the JSON string `"https://example.org/Pizza"`.
The tool does not check whether that class exists or change the ontology.
Relative IRIs such as `"Pizza"` fail validation.

Failed calls return `ToolFailure` with a status, code, message, and field
details where available. Tools report expected failures by throwing
`AgentToolException`, for example when a required reasoner is unavailable.
Unexpected exception messages stay in the application log. Treat
successful result objects as read-only. See the [registry guide](../protege-ai-core/README.md)
for threading and lifecycle rules.

## Use this plugin as a starting point

| File | What to copy or adapt |
| --- | --- |
| [ClassReferenceTool](src/main/java/org/protege/ai/example/ClassReferenceTool.java) | A minimal tool with one shared definition and an `execute` method. |
| [ClassReferenceToolFactory](src/main/java/org/protege/ai/example/ClassReferenceToolFactory.java) | A factory that exposes the definition and creates a tool. |
| [OntologyCountsTool](src/main/java/org/protege/ai/example/OntologyCountsTool.java) | A tool that looks up the active ontology once per call. |
| [OntologyCountsToolFactory](src/main/java/org/protege/ai/example/OntologyCountsToolFactory.java) | Passing a dependency from the editor kit into a tool. |
| [plugin.xml](src/main/resources/plugin.xml) | One extension entry per tool, each pointing to its factory. |
| [RunExampleToolsAction](src/main/java/org/protege/ai/example/RunExampleToolsAction.java) | Calling registered tools from a menu and showing their results. Optional for tools used only by an agent. |

The factory and tool return the same definition. Core handles JSON and generates
the schemas. Tool authors supply ordinary Java argument and result types.
See [input and result rules](../protege-ai-core/docs/tool-contract.md) for supported
types, defaults, and nulls.

## Run automated tests

After building, run this from the repository root:

```sh
mvn -pl protege-ai-example test
```

The tests run without a window. They check ontology switching, class conversion,
and the menu's calls and result text, including a missing tool. They also verify
that the calls leave Pizza's axioms unchanged. Opening the menu and results window
is covered by the manual steps above.
