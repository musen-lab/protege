package org.protege.ai.kit.settings;

/** Immutable, non-secret options, including unconfigured preference drafts. Validation occurs on apply/snapshot. */
public record ModelConnectionOptions(String endpoint, String model, int timeoutSeconds, Double temperature) {}
