package org.protege.ai.example;

import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolResult;
import org.protege.ai.api.ToolStatus;
import org.semanticweb.owlapi.model.IRI;
import org.semanticweb.owlapi.model.OWLDataFactory;

import java.net.URI;
import java.util.Objects;

/** Converts a plain IRI input inside the tool, without looking up or changing an ontology. */
public final class ClassReferenceTool implements AgentTool<ClassReferenceArguments> {
    private final OWLDataFactory dataFactory;

    public ClassReferenceTool(OWLDataFactory dataFactory) {
        this.dataFactory = Objects.requireNonNull(dataFactory);
    }

    @Override
    public String getName() {
        return "example_class_reference";
    }

    @Override
    public String getDescription() {
        return "Create an OWL class reference from an absolute IRI. Does not check membership or change the ontology.";
    }

    @Override
    public Class<ClassReferenceArguments> getInputType() {
        return ClassReferenceArguments.class;
    }

    @Override
    public AgentToolResult execute(ClassReferenceArguments arguments) {
        try {
            if (arguments == null || arguments.classIri() == null || !URI.create(arguments.classIri()).isAbsolute()) {
                throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException e) {
            return new AgentToolResult.Failed(ToolStatus.INVALID_INPUT, "Provide a well-formed absolute class IRI.");
        }
        return new AgentToolResult.Success("Created a class reference; the ontology is unchanged.",
                new ClassReferenceResult(dataFactory.getOWLClass(IRI.create(arguments.classIri()))));
    }
}
