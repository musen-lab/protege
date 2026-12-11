package org.protege.ai.core;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.JsonNodePath;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.PathType;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaValidatorsConfig;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.resource.ClasspathSchemaLoader;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * A prepared input type and its matching schema/default policy, reusable across processor calls.
 * The scoped {@link Factory} derives the schema from the same type later used for DTO binding;
 * callers cannot supply an unrelated schema or expose mutable schema state.
 */
public final class AgentToolInputContract<I extends Record> {

    private final Class<I> inputType;
    private final JsonNode document;
    private final JsonSchema validator;

    private AgentToolInputContract(Class<I> inputType, JsonNode document, JsonSchema validator) {
        this.inputType = inputType;
        this.document = document;
        this.validator = validator;
        checkDefaults(document, new JsonNodePath(PathType.JSON_POINTER));
    }

    /** The only Java type this contract can prepare arguments for. */
    public Class<I> inputType() {
        return inputType;
    }

    /** Returns a JSON description, never the owned mutable schema tree. */
    public String schemaJson() {
        return document.toString();
    }

    /**
     * Applies defaults to the supplied input tree in place, then validates it against this contract.
     * Default changes remain in the tree even when validation fails. Explicit JSON nulls are
     * not replaced by defaults. This operation does not bind a DTO or invoke a tool.
     *
     * @param value the JSON input tree to modify and validate
     * @return up to three sorted validation error messages; an empty list when the input is valid
     */
    public List<String> applyDefaultsAndValidate(JsonNode value) {
        applyInputDefaults(value);
        return validator.validate(value).stream()
                .map(message -> message.getInstanceLocation() + ": " + message.getMessage())
                .sorted().limit(3).toList();
    }

    /**
     * Input-contract preparation for a caller-supplied configured mapper.
     * Retain per caller/window scope. The caller independently assembles DTO conversion;
     * this factory owns only schema preparation collaborators and uses no global cache.
     */
    public static final class Factory {
        private final AgentToolInputSchemaGenerator generator;
        private final JsonSchemaFactory schemas;
        private final ObjectReader schemaReader;

        /** The caller owns/configures the shared mapper; do not mutate it after assembling collaborators. */
        public Factory(ObjectMapper mapper) {
            this(mapper, createSchemaFactory(Objects.requireNonNull(mapper, "JSON mapper must not be null")));
        }

        Factory(ObjectMapper mapper, JsonSchemaFactory schemas) {
            Objects.requireNonNull(mapper, "JSON mapper must not be null");
            this.schemas = Objects.requireNonNull(schemas, "Schema factory must not be null");
            this.schemaReader = mapper.readerFor(JsonNode.class);
            this.generator = new AgentToolInputSchemaGenerator(mapper);
        }

        /**
         * Generates, compiles and checks one matching record contract without reconstructing collaborators.
         * Preparation is serialized because concurrent generator/schema-factory preparation is not assumed safe.
         * Returned contracts and per-call argument trees are independent; contracts are not cached by class.
         */
        public synchronized <I extends Record> AgentToolInputContract<I> forType(Class<I> inputType) {
            Objects.requireNonNull(inputType, "Input type must not be null");
            String schema = generator.generateInputSchema(inputType);
            JsonNode document;
            try {
                document = schemaReader.readValue(schema);
            } catch (JsonProcessingException e) {
                throw new IllegalArgumentException("Invalid generated tool schema", e);
            }
            return new AgentToolInputContract<>(inputType, document, compile(document));
        }

        private static JsonSchemaFactory createSchemaFactory(ObjectMapper mapper) {
            // Swing's context class loader cannot see resources private to this OSGi bundle.
            return JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012,
                    builder -> builder.jsonMapper(mapper).schemaLoaders(loaders -> loaders.add(
                            new ClasspathSchemaLoader(AgentToolInputContract.class::getClassLoader))));
        }

        private JsonSchema compile(JsonNode document) {
            var meta = schemas.getSchema(SchemaLocation.of("https://json-schema.org/draft/2020-12/schema"));
            var errors = meta.validate(document);
            if (!errors.isEmpty()) {
                throw new IllegalArgumentException("Invalid generated tool schema: " + errors);
            }
            // Draft 2020-12 treats formats as annotations unless assertions are enabled.
            var validator = schemas.getSchema(document, SchemaValidatorsConfig.builder()
                    .formatAssertionsEnabled(true).pathType(PathType.JSON_POINTER).build());
            validator.initializeValidators();
            return validator;
        }
    }

    private void applyInputDefaults(JsonNode value) {
        applyDefaults(value, document, Collections.newSetFromMap(new IdentityHashMap<>()));
    }

    private void applyDefaults(JsonNode value, JsonNode schema, Set<JsonNode> expanding) {
        if (value == null || value.isNull()) {
            return;
        }
        if (schema.has("$ref")) {
            applyDefaults(value, resolve(schema.get("$ref").asText()), expanding);
        }
        // The generator uses these combinations for references and nullable types.
        for (String combination : List.of("allOf", "anyOf")) {
            for (var branch : schema.path(combination)) {
                applyDefaults(value, branch, expanding);
            }
        }
        if (value instanceof ObjectNode object) {
            schema.path("properties").properties().forEach(property -> {
                String name = property.getKey();
                JsonNode propertySchema = property.getValue();
                JsonNode child = object.get(name);
                if (child == null && propertySchema.has("default")) {
                    if (!expanding.add(propertySchema)) {
                        throw new IllegalArgumentException("Recursive tool default for property '" + name + "'");
                    }
                    // Never share mutable default nodes between calls or with the cached schema.
                    child = propertySchema.get("default").deepCopy();
                    object.set(name, child);
                    applyDefaults(child, propertySchema, expanding);
                    expanding.remove(propertySchema);
                } else if (child != null) {
                    applyDefaults(child, propertySchema, expanding);
                } else if (!isRequired(schema, name)) {
                    // Optional properties without defaults have already been checked as nullable.
                    object.putNull(name);
                }
            });
        } else if (value.isArray() && schema.has("items")) {
            for (var item : value) {
                applyDefaults(item, schema.get("items"), expanding);
            }
        }
    }

    private boolean isRequired(JsonNode schema, String name) {
        for (var required : schema.path("required")) {
            if (name.equals(required.asText())) {
                return true;
            }
        }
        return false;
    }

    private JsonNode resolve(String reference) {
        if (reference.equals("#")) {
            return document;
        }
        if (!reference.startsWith("#/")) {
            throw new IllegalArgumentException("Unsupported tool schema reference: " + reference);
        }
        return document.at(reference.substring(1));
    }

    private void checkDefaults(JsonNode schema, JsonNodePath path) {
        if (schema.has("default")) {
            JsonNode value = schema.get("default").deepCopy();
            applyDefaults(value, schema, Collections.newSetFromMap(new IdentityHashMap<>()));
            var errors = validator.getSubSchema(path).validate(value);
            if (!errors.isEmpty()) {
                throw new IllegalArgumentException("Invalid tool default at " + path + ": " + errors);
            }
        }
        for (String keyword : List.of("properties", "$defs")) {
            schema.path(keyword).properties().forEach(entry ->
                    checkDefaults(entry.getValue(), path.append(keyword).append(entry.getKey())));
        }
        if (schema.has("items")) {
            checkDefaults(schema.get("items"), path.append("items"));
        }
        for (String keyword : List.of("allOf", "anyOf")) {
            for (int i = 0; i < schema.path(keyword).size(); i++) {
                checkDefaults(schema.path(keyword).get(i), path.append(keyword).append(i));
            }
        }
    }
}
