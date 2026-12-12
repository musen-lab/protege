package org.protege.ai.core.external;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.OptBoolean;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;
import org.protege.ai.core.AgentToolInputContract;
import org.protege.ai.core.AgentToolInputContractFactory;
import org.protege.ai.core.ToolJsonConfiguration;

import java.util.List;

import static org.junit.Assert.*;

/** Calls the public contract operation from outside org.protege.ai.core. */
public class AgentToolInputContractPublicApiTest {
    private final AgentToolInputContractFactory inputs = new AgentToolInputContractFactory(ToolJsonConfiguration.createJsonMapper());
    public record Child(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "3") int count) {}
    public record Input(String name,
            @JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "[{}]") List<Child> children,
            @JsonProperty(isRequired = OptBoolean.FALSE) String note) {}
    public record RequiredFields(String a, String b, String c, String d) {}

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    public void externalClientsObtainSchemaStringsThroughThePublicContract() throws Exception {
        var contract = inputs.forType(Input.class);
        JsonNode schema = contract.getInputSchema();
        assertSame(Input.class, contract.getInputType());
        assertFalse(schema.has("$schema"));
        assertEquals("object", schema.path("type").asText());
        assertEquals("string", schema.at("/properties/name/type").asText());
        assertEquals("[\"name\"]", schema.path("required").toString());
    }

    @Test
    public void publicConstructionUsesTheFactoryAndExposesNodeMetadata() throws Exception {
        assertEquals(0, AgentToolInputContract.class.getConstructors().length);
        assertEquals(JsonNode.class, AgentToolInputContract.class.getMethod("getInputSchema").getReturnType());
        var contract = inputs.forType(Input.class);
        var specification = mapper.createObjectNode();
        specification.set("parameters", contract.getInputSchema());
        assertTrue(specification.path("parameters").isObject());
        assertEquals(contract.getInputSchema(), specification.get("parameters"));
    }

    @Test
    public void publicValidationLeavesOptionalFieldsAbsent() throws Exception {
        var contract = inputs.forType(Input.class);
        JsonNode input = mapper.readTree("{\"name\":\"Pizza\"}");
        JsonNode before = input.deepCopy();
        var errors = contract.validate(input);
        assertTrue(errors.toString(), errors.isEmpty());
        assertEquals(before, input);
        assertFalse(input.has("children"));
        assertFalse(input.has("note"));
        assertFalse(contract.getInputSchema().at("/properties/children").has("default"));
    }

    @Test
    public void validationErrorsLeaveTheSuppliedTreeUnchanged() throws Exception {
        var contract = inputs.forType(Input.class);
        JsonNode input = mapper.readTree("{\"name\":42,\"children\":[{\"count\":\"wrong\"},{}]}");
        JsonNode before = input.deepCopy();
        var errors = contract.validate(input);
        assertFalse(errors.isEmpty());
        assertTrue(errors.toString(), errors.stream().anyMatch(error -> error.contains("/name")));
        assertTrue(errors.toString(), errors.stream().anyMatch(error -> error.contains("/children/0/count")));
        assertEquals(before, input);
        assertFalse(input.at("/children/1").has("count"));
        assertFalse(input.has("note"));
    }

    @Test
    public void suppliedNestedValuesAndExplicitNullsArePreservedAcrossRepeatedValidation() throws Exception {
        var contract = inputs.forType(Input.class);
        JsonNode schema = contract.getInputSchema();
        JsonNode input = mapper.readTree("{\"name\":\"first\",\"children\":[{\"count\":99},{}],\"note\":\"supplied\"}");
        JsonNode before = input.deepCopy();
        JsonNode children = input.get("children");
        for (int i = 0; i < 2; i++) {
            assertTrue(contract.validate(input).isEmpty());
            assertEquals(before, input);
            assertSame(children, input.get("children"));
            assertFalse(input.at("/children/1").has("count"));
            assertEquals("supplied", input.path("note").asText());
        }
        for (String json : List.of("{\"name\":\"Pizza\",\"children\":null}",
                "{\"name\":\"Pizza\",\"note\":null}", "{\"name\":\"Pizza\",\"children\":[null]}")) {
            JsonNode explicitNull = mapper.readTree(json);
            JsonNode beforeInvalid = explicitNull.deepCopy();
            assertFalse(contract.validate(explicitNull).isEmpty());
            assertEquals(beforeInvalid, explicitNull);
        }
        assertEquals(schema, contract.getInputSchema());
    }

    @Test
    public void returnedErrorsRetainTheExistingSortedThreeMessageLimit() {
        var contract = inputs.forType(RequiredFields.class);
        var input = mapper.createObjectNode();
        var errors = contract.validate(input);
        assertEquals("{}", input.toString());
        assertEquals(3, errors.size());
        assertEquals(errors.stream().sorted().toList(), errors);
    }
}
