package org.protege.ai.core;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.OptBoolean;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class AgentToolInputNullabilityTest {
    private final ObjectMapper mapper = ToolJsonConfiguration.createJsonMapper();
    private final AgentToolInputContractFactory inputs = new AgentToolInputContractFactory(mapper);
    private final ToolJsonCodec codec = new ToolJsonCodec(mapper.reader(), mapper.writer());
    private final AgentToolInputProcessor processor = new AgentToolInputProcessor(codec);

    public record Required(String value) {}
    public record Optional(@JsonProperty(isRequired = OptBoolean.FALSE) String value) {}
    public record Child(String name, @JsonProperty(isRequired = OptBoolean.FALSE) String tag) {}
    public record Nested(Child child, List<Child> children) {}
    public record Numbers(Integer[][] values) {}
    public record Recursive(String name, @JsonProperty(isRequired = OptBoolean.FALSE) Recursive child) {}
    public record UnsupportedVoid(Void value) {}

    @Test
    public void requiredValuesMustBePresentAndNonNull() throws Exception {
        var contract = inputs.forType(Required.class);
        assertEquals(new Required("supplied"), processor.process("{\"value\":\"supplied\"}", contract));
        for (String json : List.of("{}", "{\"value\":null}", "{\"value\":42}", "null")) {
            var tree = mapper.readTree(json);
            var before = tree.deepCopy();
            assertFalse(json, contract.validate(tree).isEmpty());
            assertEquals(before, tree);
            assertThrows(json, InvalidToolArgumentsException.class, () -> processor.process(json, contract));
        }
    }

    @Test
    public void optionalOmissionBindsToJavaNullButExplicitJsonNullIsRejectedUnchanged() throws Exception {
        var contract = inputs.forType(Optional.class);
        var missing = mapper.readTree("{}");
        assertTrue(contract.validate(missing).isEmpty());
        assertFalse(missing.has("value"));
        assertEquals(new Optional(null), processor.process("{}", contract));
        assertEquals(new Optional("supplied"), processor.process("{\"value\":\"supplied\"}", contract));
        var explicitNull = mapper.readTree("{\"value\":null}");
        var before = explicitNull.deepCopy();
        var errors = contract.validate(explicitNull);
        assertTrue(errors.toString(), errors.stream().anyMatch(error -> error.contains("/value")));
        assertEquals(before, explicitNull);
        assertThrows(InvalidToolArgumentsException.class, () -> processor.process(explicitNull.toString(), contract));
    }

    @Test
    public void nestedRecordsAndRecordItemsKeepTheirRequiredAndOptionalRules() throws Exception {
        var contract = inputs.forType(Nested.class);
        String json = "{\"child\":{\"name\":\"one\"},\"children\":[{\"name\":\"two\",\"tag\":\"supplied\"}]}";
        var tree = mapper.readTree(json);
        var before = tree.deepCopy();
        assertTrue(contract.validate(tree).isEmpty());
        assertEquals(before, tree);
        assertFalse(tree.get("child").has("tag"));
        assertEquals(new Nested(new Child("one", null), List.of(new Child("two", "supplied"))),
                processor.process(json, contract));
        for (String invalid : List.of("{\"child\":null,\"children\":[]}",
                "{\"child\":{},\"children\":[]}", "{\"child\":{\"name\":null},\"children\":[]}",
                "{\"child\":{\"name\":\"one\",\"tag\":null},\"children\":[]}",
                "{\"child\":{\"name\":\"one\"},\"children\":[null]}",
                "{\"child\":{\"name\":\"one\"},\"children\":[{\"name\":null}]}")) {
            var value = mapper.readTree(invalid);
            var original = value.deepCopy();
            assertFalse(invalid, contract.validate(value).isEmpty());
            assertEquals(original, value);
            assertThrows(invalid, InvalidToolArgumentsException.class, () -> processor.process(invalid, contract));
        }
    }

    @Test
    public void nestedBoxedArraysDoNotAdmitNullItems() throws Exception {
        var contract = inputs.forType(Numbers.class);
        assertArrayEquals(new Integer[]{7}, processor.process("{\"values\":[[7]]}", contract).values()[0]);
        for (String invalid : List.of("{\"values\":null}", "{\"values\":[null]}", "{\"values\":[[null]]}")) {
            assertThrows(invalid, InvalidToolArgumentsException.class, () -> processor.process(invalid, contract));
        }
    }

    @Test
    public void recursiveRecordsUseOmissionRatherThanNullToEndTheStructure() throws Exception {
        var contract = inputs.forType(Recursive.class);
        assertEquals(new Recursive("one", new Recursive("two", null)),
                processor.process("{\"name\":\"one\",\"child\":{\"name\":\"two\"}}", contract));
        assertThrows(InvalidToolArgumentsException.class,
                () -> processor.process("{\"name\":\"one\",\"child\":null}", contract));
    }

    @Test
    public void genericDtoCodecRetainsItsIndependentNullBehavior() {
        assertNull(codec.deserialize("null", Required.class));
        assertEquals(new Required(null), codec.deserialize("{\"value\":null}", Required.class));
        assertEquals("null", codec.serialize(null));
    }

    @Test
    public void concreteRecordRestrictionsAndLackOfVoidSupportAreUnchanged() {
        assertThrows(IllegalArgumentException.class, () -> inputs.forType(Record.class));
        assertThrows(IllegalArgumentException.class, () -> inputs.forType(UnsupportedVoid.class));
        assertThrows(IllegalArgumentException.class,
                () -> new AgentToolInputSchemaGenerator(mapper).generateInputSchema(Void.class));
    }
}
