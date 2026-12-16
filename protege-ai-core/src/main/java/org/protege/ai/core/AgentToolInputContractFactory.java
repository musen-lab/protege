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

import javax.annotation.Nonnull;

import static com.google.common.base.Preconditions.checkNotNull;

/**
 * A factory that prepares a tool's input record type, JSON schema, and compiled
 * validator as a single {@link AgentToolInputContract}.
 *
 * <p>Generated schemas use Draft 2020-12 and are checked against its meta-schema
 * before compilation. Validators enforce format assertions and report input
 * locations as JSON Pointers.
 */
public class AgentToolInputContractFactory {

    private final AgentToolInputSchemaGenerator generator;
    private final JsonSchemaFactory schemas;

    /**
     * Creates a factory using the supplied mapper to describe input records and
     * configure schema validation.
     *
     * <p>Use the same JSON configuration as the codec that binds tool arguments so
     * schema generation and input processing agree on property and value representations.
     *
     * @param mapper the configured mapper for tool inputs
     * @throws NullPointerException if {@code mapper} is null
     */
    public AgentToolInputContractFactory(@Nonnull ObjectMapper mapper) {
        this(mapper, createSchemaFactory(checkNotNull(mapper, "JSON mapper must not be null")));
    }

    AgentToolInputContractFactory(@Nonnull ObjectMapper mapper, @Nonnull JsonSchemaFactory schemas) {
        checkNotNull(mapper, "JSON mapper must not be null");
        this.schemas = checkNotNull(schemas, "Schema factory must not be null");
        this.generator = new AgentToolInputSchemaGenerator(mapper);
    }

    /**
     * Prepares a contract that callers can use to describe, validate, and bind
     * arguments for the given input record type.
     *
     * <p>Each call generates a schema snapshot and compiles its validator. Argument
     * values are not processed here; use {@link AgentToolInputProcessor} for that step.
     *
     * @param <I> the tool's input record type
     * @param inputType the concrete, non-generic record class describing the arguments
     * @return a new contract pairing the input type with its schema and validator
     * @throws NullPointerException if {@code inputType} is null
     * @throws IllegalArgumentException if the input type uses unsupported types or
     *         annotations, or the generated schema is invalid
     */
    public <I extends Record> AgentToolInputContract<I> forType(Class<I> inputType) {
        checkNotNull(inputType, "Input type must not be null");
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

    /**
     * Creates a Draft 2020-12 schema factory using the supplied JSON mapper and
     * this bundle's class loader to locate schema resources.
     *
     * <p>The bundle class loader is used explicitly because Swing's thread context
     * class loader may not see schema resources private to this OSGi bundle.
     */
    private static JsonSchemaFactory createSchemaFactory(ObjectMapper mapper) {
        return JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012,
                builder -> builder.jsonMapper(mapper).schemaLoaders(loaders -> loaders.add(
                        new ClasspathSchemaLoader(AgentToolInputContract.class::getClassLoader))));
    }
}
