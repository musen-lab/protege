package org.protege.ai.kit.settings;

public record ModelConnectionOptions(String endpoint, String model, int timeoutSeconds, Double temperature) {}
