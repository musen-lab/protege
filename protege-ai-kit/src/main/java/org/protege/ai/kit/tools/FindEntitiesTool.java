package org.protege.ai.kit.tools;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolException;
import org.protege.ai.core.ToolJsonCodec;
import org.semanticweb.owlapi.model.OWLOntology;

import java.util.Objects;
import java.util.function.Supplier;

public final class FindEntitiesTool implements AgentTool<FindEntitiesTool.Arguments> {

    public record Arguments(
            @JsonPropertyDescription(
                "Nonblank case-insensitive literal substring of an rdfs:label, full IRI, IRI short " +
                "form or OBO identifier. No regex or wildcards.")
            String query) {}

    private final OntologyEntities entities;
    private final ToolJsonCodec codec;

    public FindEntitiesTool(Supplier<OWLOntology> activeOntology, ToolJsonCodec codec) {
        this.entities = new OntologyEntities(activeOntology);
        this.codec = Objects.requireNonNull(codec, "JSON codec must not be null");
    }

    @Override
    public String getName() {
        return "findEntities";
    }

    @Override
    public String getDescription() {
        return "Find all entities by literal label/identifier substring in the active ontology and loaded imports. " +
                "Returns full identifiers, entity labels and entity types.";
    }

    @Override
    public Class<Arguments> getInputType() {
        return Arguments.class;
    }

    @Override
    public String execute(Arguments arguments) throws AgentToolException {
        return codec.serialize(entities.find(arguments.query()));
    }
}
