package org.protege.ai.kit.tools;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolException;
import org.protege.ai.core.ToolJsonCodec;
import org.semanticweb.owlapi.model.OWLOntology;

import java.util.Objects;
import java.util.function.Supplier;

/** Lists named, directly asserted superclass endpoints only. */
public final class ListParentClassesTool implements AgentTool<ListParentClassesTool.Arguments> {

    public record Arguments(
            @JsonPropertyDescription("Full absolute IRI of a named class; not a label or short form.")
            String classIri) {}

    private final OntologyEntities entities;
    private final ToolJsonCodec codec;

    public ListParentClassesTool(Supplier<OWLOntology> activeOntology, ToolJsonCodec codec) {
        this.entities = new OntologyEntities(activeOntology);
        this.codec = Objects.requireNonNull(codec, "JSON codec must not be null");
    }

    @Override
    public String getName() {
        return "listParentClasses";
    }

    @Override
    public String getDescription() {
        return "List named parents from direct asserted SubClassOf axioms in the active ontology and " +
                "loaded imports. Returns identifiers and class labels.";
    }

    @Override
    public Class<Arguments> getInputType() {
        return Arguments.class;
    }

    @Override
    public String execute(Arguments arguments) throws AgentToolException {
        return codec.serialize(entities.parents(arguments.classIri()));
    }
}
