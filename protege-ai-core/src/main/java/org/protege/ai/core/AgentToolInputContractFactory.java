package org.protege.ai.core;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.PathType;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaValidatorsConfig;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.resource.ClasspathSchemaLoader;

import java.util.Objects;

public class AgentToolInputContractFactory {

    private final AgentToolInputSchemaGenerator generator;
    private final JsonSchemaFactory schemas;

    public AgentToolInputContractFactory(ObjectMapper mapper) {
        this(mapper, createSchemaFactory(Objects.requireNonNull(mapper, "JSON mapper must not be null")));
    }

    AgentToolInputContractFactory(ObjectMapper mapper, JsonSchemaFactory schemas) {
        Objects.requireNonNull(mapper, "JSON mapper must not be null");
        this.schemas = Objects.requireNonNull(schemas, "Schema factory must not be null");
        this.generator = new AgentToolInputSchemaGenerator(mapper);
    }

    public <I extends Record> AgentToolInputContract<I> forType(Class<I> inputType) {
        Objects.requireNonNull(inputType, "Input type must not be null");
        var schema = generator.generateInputSchema(inputType).deepCopy();
        var validator = compile(schema);
        return new AgentToolInputContract<>(inputType, schema, validator);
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

    private static JsonSchemaFactory createSchemaFactory(ObjectMapper mapper) {
        // Swing's context class loader cannot see resources private to this OSGi bundle.
        return JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012,
                builder -> builder.jsonMapper(mapper).schemaLoaders(loaders -> loaders.add(
                        new ClasspathSchemaLoader(AgentToolInputContract.class::getClassLoader))));
    }

}
