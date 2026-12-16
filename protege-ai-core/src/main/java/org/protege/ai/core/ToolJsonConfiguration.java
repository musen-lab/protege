package org.protege.ai.core;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.type.LogicalType;

/**
 * Shared Jackson configuration for representing and binding agent tool arguments.
 *
 * <p>Callers can use the mapper for schema generation and codec reader/writer views
 * so both follow the same JSON mapping rules.
 */
public final class ToolJsonConfiguration {

    private ToolJsonConfiguration() {}

    private static JsonMapper.Builder builder() {
        return JsonMapper.builder().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    }

    /**
     * Creates a mapper that rejects ambiguous JSON input and unintended scalar conversions.
     *
     * <p>The mapper rejects trailing tokens, duplicate object keys when reading trees,
     * null values for primitives, numeric enum values, and scalar-to-string coercion.
     * Floating-point values read into untyped values use decimal precision. Conversion
     * of floating-point values to integer targets remains enabled.
     *
     * @return a new mapper configured for tool JSON processing
     */
    public static JsonMapper createJsonMapper() {
        var mapper = builder().disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
                .enable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                .enable(DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
                .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY).build();
        mapper.coercionConfigFor(LogicalType.Textual)
                .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail);
        return mapper;
    }
}
