package org.protege.ai.core.query;

import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolDefinition;
import org.protege.ai.api.AgentToolFactory;
import org.protege.editor.owl.OWLEditorKit;

/** Contributes entity search for one ontology window. */
public final class SearchEntitiesToolFactory implements AgentToolFactory<SearchEntitiesTool.Arguments, SearchEntitiesTool.Result> {

    /** Allows the plugin loader to construct this factory without an open ontology. */
    public SearchEntitiesToolFactory() {
    }

    @Override
    public AgentToolDefinition<SearchEntitiesTool.Arguments, SearchEntitiesTool.Result> getDefinition() {
        return SearchEntitiesTool.DEFINITION;
    }

    @Override
    public AgentTool<SearchEntitiesTool.Arguments, SearchEntitiesTool.Result> createTool(OWLEditorKit editorKit) {
        return new SearchEntitiesTool(ActiveOntology.forWindow(editorKit));
    }
}
