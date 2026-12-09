package org.protege.ai.core;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.type.LogicalType;
import org.protege.ai.api.AgentToolSchemas;
import org.protege.ai.api.ToolFailure.Detail;
import org.semanticweb.owlapi.apibinding.OWLManager;
import org.semanticweb.owlapi.model.OWLDataFactory;

import java.util.Objects;
import java.util.stream.Collectors;
import java.io.IOException;

/**
 * Generates JSON schemas and converts values for a pair of declared Java classes.
 * Independent of tool instances, plugin loading, registries, and agent frameworks.
 * Construct and retain a codec when a caller needs JSON; schema generation happens
 * during construction, not during registry startup.
 */
public final class ToolJsonCodec<I, O> {

    private final ObjectReader reader;
    private final ObjectWriter writer;
    private final Class<O> resultType;
    private final AgentToolSchemas schemas;
    private final ObjectReader jsonReader;
    private final ToolJsonSchema inputSchema;
    private final ToolJsonSchema outputSchema;

    /** Uses OWL API's default data factory for OWL class references. */
    public ToolJsonCodec(Class<I> inputType, Class<O> outputType) {
        this(inputType, outputType, OWLManager.getOWLDataFactory());
    }

    /** Uses the supplied data factory; the codec does not own or dispose it. */
    public ToolJsonCodec(Class<I> inputType, Class<O> outputType, OWLDataFactory dataFactory) {
        Objects.requireNonNull(inputType, "Input type must not be null");
        Objects.requireNonNull(outputType, "Output type must not be null");
        Objects.requireNonNull(dataFactory, "Data factory must not be null");
        var mapper = JsonMapper.builder()
                .addModule(new OwlClassJsonModule(dataFactory))
                .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
                // JSON Schema treats 7 and 7.0 as integers; it rejects fractional values before binding.
                .enable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                .enable(DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
                .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
                .build();
        mapper.coercionConfigFor(LogicalType.Textual)
                .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail);
        var generator = new ToolSchemaGenerator(mapper);
        schemas = new AgentToolSchemas(generator.generate(inputType), generator.generate(outputType));
        inputSchema = new ToolJsonSchema(mapper, schemas.inputSchema());
        outputSchema = new ToolJsonSchema(mapper, schemas.outputSchema());
        jsonReader = mapper.readerFor(JsonNode.class);
        reader = mapper.readerFor(inputType);
        writer = mapper.writerFor(outputType);
        resultType = outputType;
    }

    /** Returns cached draft-2020-12 input/output schema strings. */
    public AgentToolSchemas schemas() {
        return schemas;
    }

    /** Applies declared defaults, validates JSON, and converts it to the input class. */
    public I readArguments(String input) throws InvalidToolArgumentsException {
        if (input == null) {
            throw new InvalidToolArgumentsException("Tool input must not be null");
        }
        try {
            JsonNode value = jsonReader.readValue(input);
            if (value == null || value.isMissingNode()) {
                throw new InvalidToolArgumentsException("Tool arguments must contain a JSON value");
            }
            inputSchema.applyInputDefaults(value);
            var violations = inputSchema.details(value);
            if (!violations.isEmpty()) {
                throw new InvalidToolArgumentsException("Invalid tool arguments: " + violations.stream()
                        .map(Detail::message).collect(Collectors.joining("; ")), violations);
            }
            return reader.readValue(value);
        } catch (IOException e) {
            // Binding exceptions can contain arbitrary messages from argument constructors.
            throw new InvalidToolArgumentsException("Arguments must be valid JSON matching the tool's declared input type");
        }
    }

    /** Serializes and validates an output value without invoking any tool. */
    public String writeResult(O result) {
        try {
            String json = writer.writeValueAsString(resultType.cast(Objects.requireNonNull(result, "Tool returned null")));
            String violations = outputSchema.violations(jsonReader.readTree(json));
            if (!violations.isEmpty()) {
                throw new IllegalArgumentException("Tool result does not match its schema: " + violations);
            }
            return json;
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Tool result could not be serialized as its declared output type", e);
        }
    }
}
