package org.protege.ai.core;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;
import org.semanticweb.owlapi.change.OWLOntologyChangeData;
import org.semanticweb.owlapi.change.OWLOntologyChangeRecord;
import org.semanticweb.owlapi.model.*;

import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

public class AgentToolInputSchemaGeneratorTest {
    private final ObjectMapper jsonMapper = ToolJsonConfiguration.createJsonMapper();
    private final ToolJsonCodec jsonCodec = new ToolJsonCodec(jsonMapper.reader(), jsonMapper.writer());
    private final AgentToolInputContract.Factory inputs = new AgentToolInputContract.Factory(jsonMapper);
    public enum Scope { DIRECT, ALL }
    public record Arguments(String query, List<String> labels) {}
    public record Empty() {}
    public record GenericRecord<T>(T value) {}
    public record NestedValues(CountBean bean, Scope scope, int[] counts, List<Arguments> arguments) {}
    public record OwlValue(OWLClassExpression value) {}
    public record OwlChange(OWLOntologyChange value) {}
    public record OwlChangeData(OWLOntologyChangeData value) {}
    public record OwlChangeRecord(OWLOntologyChangeRecord value) {}
    public record OwlId(OWLOntologyID value) {}
    public record OwlImport(OWLImportsDeclaration value) {}

    public static class CountBean {
        private int count;
        public int getCount() { return count; }
        public void setCount(int count) { this.count = count; }
    }

    @Test
    public void rejectsNonRecordRootsWithClearErrors() {
        var generator = new AgentToolInputSchemaGenerator(ToolJsonConfiguration.createJsonMapper());
        for (Class<?> type : List.of(String.class, Boolean.class, Integer.class, BigInteger.class,
                BigDecimal.class, Scope.class, CountBean.class, Arguments[].class, int[].class,
                List.class, Object.class, Record.class, OWLClassExpression.class, int.class)) {
            var error = assertThrows(type.getName(), IllegalArgumentException.class,
                    () -> generator.generateInputSchema(type));
            assertTrue(error.getMessage(), error.getMessage().contains("concrete record"));
        }
    }

    @Test
    public void acceptsConcreteAndEmptyRecords() throws Exception {
        var generator = new AgentToolInputSchemaGenerator(ToolJsonConfiguration.createJsonMapper());
        var mapper = new ObjectMapper();
        var json = mapper.readTree(generator.generateInputSchema(Arguments.class));
        assertEquals("https://json-schema.org/draft/2020-12/schema", json.path("$schema").asText());
        assertEquals("object", json.path("type").asText());
        assertEquals("string", json.at("/properties/query/type").asText());
        assertEquals("array", json.at("/properties/labels/type").asText());
        assertFalse(json.path("additionalProperties").asBoolean(true));
        assertEquals("object", mapper.readTree(generator.generateInputSchema(Empty.class)).path("type").asText());
    }

    @Test
    public void inputProcessorValidatesAndBindsRecordArguments() throws Exception {
        var contract = inputs.forType(Arguments.class);
        var processor = new AgentToolInputProcessor(jsonCodec);
        assertEquals(new Arguments("Pizza", List.of("Food")),
                processor.process("{\"query\":\"Pizza\",\"labels\":[\"Food\"]}", contract));
        for (String invalid : List.of("{}", "{\"query\":42,\"labels\":[]}",
                "{\"query\":\"Pizza\",\"labels\":[],\"extra\":true}")) {
            assertThrows(InvalidToolArgumentsException.class, () -> processor.process(invalid, contract));
        }
    }

    @Test
    public void genericAndNullRootsRemainRejected() {
        var generator = new AgentToolInputSchemaGenerator(ToolJsonConfiguration.createJsonMapper());
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> generator.generateInputSchema(GenericRecord.class)).getMessage().contains("generic root"));
        assertThrows(NullPointerException.class, () -> generator.generateInputSchema(null));
    }

    @Test
    public void componentsKeepPlainJavaTypesButRejectEveryOwlFamily() throws Exception {
        var generator = new AgentToolInputSchemaGenerator(ToolJsonConfiguration.createJsonMapper());
        var json = new ObjectMapper().readTree(generator.generateInputSchema(NestedValues.class));
        assertEquals("integer", json.at("/properties/bean/properties/count/type").asText());
        assertEquals("string", json.at("/properties/scope/type").asText());
        assertEquals("array", json.at("/properties/counts/type").asText());
        assertEquals("array", json.at("/properties/arguments/type").asText());
        for (Class<?> type : List.of(OwlValue.class, OwlChange.class, OwlChangeData.class,
                OwlChangeRecord.class, OwlId.class, OwlImport.class)) {
            assertTrue(assertThrows(type.getName(), IllegalArgumentException.class,
                    () -> generator.generateInputSchema(type)).getMessage().contains("OWL input type"));
        }
    }

    @Test
    public void generatorAndItsConstructorsArePackagePrivate() {
        int access = Modifier.PUBLIC | Modifier.PROTECTED | Modifier.PRIVATE;
        assertEquals(0, AgentToolInputSchemaGenerator.class.getModifiers() & access);
        for (var constructor : AgentToolInputSchemaGenerator.class.getDeclaredConstructors()) {
            assertEquals(0, constructor.getModifiers() & access);
        }
    }

    @Test
    public void internalGeneratorOnlyGeneratesInputSchemas() {
        var methods = Arrays.stream(AgentToolInputSchemaGenerator.class.getDeclaredMethods())
                .filter(method -> Modifier.isPublic(method.getModifiers())).toList();
        assertEquals(1, methods.size());
        assertEquals("generateInputSchema", methods.getFirst().getName());
    }
}
