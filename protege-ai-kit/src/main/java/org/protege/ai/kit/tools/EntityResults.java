package org.protege.ai.kit.tools;

import java.util.List;

public record EntityResults(List<Entity> entities) {

    public EntityResults {
        entities = List.copyOf(entities);
    }

    public record Entity(String identifier, List<Label> labels, String entityType) {
        public Entity {
            labels = List.copyOf(labels);
        }
    }

    public record Label(String value, String language, String datatype) {}
}
