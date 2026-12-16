package org.protege.ai.kit.tools;

import org.protege.ai.api.AgentTool;
import org.protege.ai.api.AgentToolFactory;
import org.protege.ai.core.ToolJsonCodec;
import org.protege.ai.core.ToolJsonConfiguration;
import org.protege.editor.owl.OWLEditorKit;

public final class ListParentClassesToolFactory implements AgentToolFactory<ListParentClassesTool.Arguments> {

    @Override
    public AgentTool<ListParentClassesTool.Arguments> createTool(OWLEditorKit editorKit) {
        var manager = editorKit.getOWLModelManager();
        var mapper = ToolJsonConfiguration.createJsonMapper();
        return new ListParentClassesTool(manager::getActiveOntology, new ToolJsonCodec(mapper.reader(), mapper.writer()));
    }
}
