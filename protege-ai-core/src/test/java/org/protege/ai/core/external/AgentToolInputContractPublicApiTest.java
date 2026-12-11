package org.protege.ai.core.external;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.OptBoolean;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.Test;
import org.protege.ai.api.ToolNullable;
import org.protege.ai.core.AgentToolInputContract;
import org.protege.ai.core.ToolJsonConfiguration;

import java.util.List;

import static org.junit.Assert.*;

/** Calls the public contract operation from outside org.protege.ai.core. */
public class AgentToolInputContractPublicApiTest {
    private final AgentToolInputContract.Factory inputs = new AgentToolInputContract.Factory(ToolJsonConfiguration.createJsonMapper());
    public record Child(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "3") int count) {}
    public record Input(String name,
            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "[{}]") List<Child> children,
            @JsonProperty(isRequired = OptBoolean.FALSE) @ToolNullable String note) {}
    public record RequiredFields(String a, String b, String c, String d) {}

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    public void externalClientsObtainSchemaStringsThroughThePublicContract() throws Exception {
        var contract = inputs.forType(Input.class);
        String schemaJson = contract.schemaJson();
        var schema = mapper.readTree(schemaJson);
        assertSame(Input.class, contract.inputType());
        assertEquals("https://json-schema.org/draft/2020-12/schema", schema.path("$schema").asText());
        assertEquals("object", schema.path("type").asText());
        assertEquals("string", schema.at("/properties/name/type").asText());
        assertEquals("[\"name\"]", schema.path("required").toString());
    }

    @Test
    public void publicOperationMutatesTheSuppliedTreeAndReturnsNoErrorsForValidInput() throws Exception {
        var contract = inputs.forType(Input.class);
        JsonNode input = mapper.readTree("{\"name\":\"Pizza\"}");
        assertFalse(input.has("children"));
        var errors = contract.applyDefaultsAndValidate(input);
        assertTrue(errors.toString(), errors.isEmpty());
        assertEquals(3, input.at("/children/0/count").asInt());
        assertTrue(input.path("note").isNull());
        assertEquals("Pizza", input.path("name").asText());
    }

    @Test
    public void defaultsRemainAppliedWhenValidationReturnsErrors() throws Exception {
        var contract = inputs.forType(Input.class);
        JsonNode input = mapper.readTree("{\"name\":42}");
        var errors = contract.applyDefaultsAndValidate(input);
        assertFalse(errors.isEmpty());
        assertTrue(errors.toString(), errors.stream().anyMatch(error -> error.contains("/name")));
        assertEquals(42, input.path("name").asInt());
        assertEquals(3, input.at("/children/0/count").asInt());
        assertTrue(input.path("note").isNull());
    }

    @Test
    public void defaultNodesStayIsolatedAndExplicitNullDoesNotSelectADefault() throws Exception {
        var contract = inputs.forType(Input.class);
        String schema = contract.schemaJson();
        JsonNode first = mapper.readTree("{\"name\":\"first\"}");
        assertTrue(contract.applyDefaultsAndValidate(first).isEmpty());
        ((ObjectNode) first.at("/children/0")).put("count", 99);
        JsonNode second = mapper.readTree("{\"name\":\"second\",\"note\":null}");
        assertTrue(contract.applyDefaultsAndValidate(second).isEmpty());
        assertEquals(3, second.at("/children/0/count").asInt());
        assertNotSame(first.path("children"), second.path("children"));
        assertTrue(second.path("note").isNull());
        JsonNode explicitNull = mapper.readTree("{\"name\":\"Pizza\",\"children\":null}");
        assertFalse(contract.applyDefaultsAndValidate(explicitNull).isEmpty());
        assertTrue(explicitNull.path("children").isNull());
        assertEquals(schema, contract.schemaJson());
    }

    @Test
    public void returnedErrorsRetainTheExistingSortedThreeMessageLimit() {
        var contract = inputs.forType(RequiredFields.class);
        var errors = contract.applyDefaultsAndValidate(mapper.createObjectNode());
        assertEquals(3, errors.size());
        assertEquals(errors.stream().sorted().toList(), errors);
    }
}
