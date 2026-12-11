package org.protege.ai.core;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.networknt.schema.*;
import com.networknt.schema.resource.ClasspathSchemaLoader;

import java.util.Objects;

public class AgentToolInputContractFactory {

    private final AgentToolInputSchemaGenerator generator;
    private final JsonSchemaFactory schemas;
    private final ObjectReader schemaReader;

    public AgentToolInputContractFactory(ObjectMapper mapper) {
        this(mapper, createSchemaFactory(Objects.requireNonNull(mapper, "JSON mapper must not be null")));
    }

    AgentToolInputContractFactory(ObjectMapper mapper, JsonSchemaFactory schemas) {
        Objects.requireNonNull(mapper, "JSON mapper must not be null");
        this.schemas = Objects.requireNonNull(schemas, "Schema factory must not be null");
        this.schemaReader = mapper.readerFor(JsonNode.class);
        this.generator = new AgentToolInputSchemaGenerator(mapper);
    }

    public <I extends Record> AgentToolInputContract<I> forType(Class<I> inputType) {
        Objects.requireNonNull(inputType, "Input type must not be null");
        String schema = generator.generateInputSchema(inputType);
        JsonNode document;
        try {
            document = schemaReader.readValue(schema);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Invalid generated tool schema", e);
        }
        return new AgentToolInputContract<>(inputType, document.toString(), compile(document));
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
