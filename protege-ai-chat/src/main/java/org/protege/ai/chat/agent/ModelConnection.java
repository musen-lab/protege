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
            String value = uri.toASCIIString();
            String path = uri.getRawPath();
            int pathEnd = path.length();
            while (pathEnd > 0 && path.charAt(pathEnd - 1) == '/') pathEnd--;
            if (path.substring(0, pathEnd).endsWith("/chat/completions")) {
                // The SDK appends this suffix. Keep the raw prefix and its separator, including encoded/empty segments.
                int trailingSlashes = path.length() - pathEnd;
                value = value.substring(0, value.length() - trailingSlashes - "chat/completions".length());
            }
            this.baseUrl = value.endsWith("/") ? value : value + "/";
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Enter an absolute HTTP(S) API base URL or full /chat/completions URL, without credentials, query or fragment.");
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

    /** SDK base URL, retaining the custom prefix; complete chat-completions inputs normalize to this form. */
    public String baseUrl() { return baseUrl; }
    public String model() { return model; }
    public Duration timeout() { return timeout; }
    public Double temperature() { return temperature; }
    public String apiKey() { return apiKey; }
    @Override public String toString() { return "ModelConnection[redacted]"; }
}
