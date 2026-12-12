package org.protege.ai.chat.agent;

import java.net.URI;
import java.time.Duration;
import java.util.Objects;

/** Validated immutable connection snapshot. Secrets are memory-only and never included in diagnostics. */
public final class ModelConnection {
    private final String baseUrl;
    private final String model;
    private final Duration timeout;
    private final Double temperature;
    private final String apiKey;

    public ModelConnection(String endpoint, String model, int timeoutSeconds, Double temperature, char[] apiKey) {
        try {
            URI uri = URI.create(Objects.requireNonNullElse(endpoint, "").strip());
            if (!("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null || uri.getPort() > 65535 || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null) {
                throw new IllegalArgumentException();
            }
            if (uri.getPath().endsWith("/chat/completions") || uri.getPath().endsWith("/chat/completions/")) {
                throw new IllegalArgumentException();
            }
            String value = uri.toASCIIString();
            this.baseUrl = value.endsWith("/") ? value : value + "/";
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Enter an HTTP(S) API base URL without credentials, query or fragment; not the chat/completions URL.");
        }
        if (model == null || model.isBlank()) throw new IllegalArgumentException("Enter a model identifier.");
        if (timeoutSeconds < 1 || timeoutSeconds > 120) throw new IllegalArgumentException("Request timeout must be between 1 and 120 seconds.");
        if (temperature != null && (!Double.isFinite(temperature) || temperature < 0 || temperature > 2)) {
            throw new IllegalArgumentException("Temperature must be between 0 and 2, or use the provider default.");
        }
        String key = apiKey == null ? "" : new String(apiKey);
        if (key.chars().anyMatch(Character::isISOControl)) throw new IllegalArgumentException("The API key must be a single line without control characters.");
        key = key.strip();
        this.model = model.strip();
        this.timeout = Duration.ofSeconds(timeoutSeconds);
        this.temperature = temperature;
        this.apiKey = key.isEmpty() ? null : key;
    }

    public String baseUrl() { return baseUrl; }
    public String model() { return model; }
    public Duration timeout() { return timeout; }
    public Double temperature() { return temperature; }
    public String apiKey() { return apiKey; }
    @Override public String toString() { return "ModelConnection[redacted]"; }
}
