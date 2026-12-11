package org.protege.ai.core;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.OptBoolean;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.ObjectWriter;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

public class AgentToolInputFactoryTest {
    public record Text(String value) {}
    public record Count(int value) {}
    public record Defaulted(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "7") int value) {}
    public record Child(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "3") int count) {}
    public record Defaults(@JsonProperty(isRequired = OptBoolean.FALSE, defaultValue = "[{}]") List<Child> children) {}

    private static final class TrackingMapper extends ObjectMapper {
        int readers;
        int writers;
        int stringTreeReads;
        TrackingMapper(ObjectMapper configured) { super(configured); }
        @Override public ObjectReader reader() { readers++; return super.reader(); }
        @Override public ObjectWriter writer() { writers++; return super.writer(); }
        @Override public JsonNode readTree(String json) throws JsonProcessingException {
            stringTreeReads++;
            return super.readTree(json);
        }
    }

    @Test
    public void factoryAndIndependentCodecShareTheInjectedMapperWithoutRebuildingViews() throws Exception {
        var mapper = new TrackingMapper(ToolJsonConfiguration.createJsonMapper());
        var inputs = new AgentToolInputContractFactory(mapper);
        assertEquals(0, mapper.writers); // Contract preparation does not assemble output conversion.
        var codec = new ToolJsonCodec(mapper.reader(), mapper.writer());
        assertEquals(1, mapper.readers);
        assertEquals(1, mapper.writers);
        var processor = new AgentToolInputProcessor(codec);
        var first = inputs.forType(Defaulted.class);
        assertEquals(0, mapper.stringTreeReads); // Schema preparation no longer parses annotation defaults.
        assertThrows(InvalidToolArgumentsException.class, () -> processor.process("{}", first));
        assertEquals(new Defaulted(7), processor.process("{\"value\":7}", first));
        var text = inputs.forType(Text.class);
        assertEquals(new Text("Pizza"), processor.process("{\"value\":\"Pizza\"}", text));
        assertEquals(new Defaulted(7), processor.process("{\"value\":7}", inputs.forType(Defaulted.class)));
        assertEquals(1, mapper.readers);
        assertEquals(1, mapper.writers);
        assertEquals("{\"value\":\"Pizza\"}", codec.serialize(new Text("Pizza")));
        assertThrows(IllegalArgumentException.class, () -> codec.deserialize("{\"value\":\"7\"}", Count.class));
    }

    @Test
    public void contractAndFactoryDoNotOwnOrExposeACodec() {
        for (Class<?> type : List.of(AgentToolInputContract.class, AgentToolInputContractFactory.class)) {
            assertFalse(Arrays.stream(type.getDeclaredFields()).anyMatch(field -> field.getType() == ToolJsonCodec.class));
            assertFalse(Arrays.stream(type.getDeclaredMethods()).anyMatch(method -> method.getReturnType() == ToolJsonCodec.class));
        }
        assertNotSame(ToolJsonConfiguration.createJsonMapper(), ToolJsonConfiguration.createJsonMapper());
    }

    @Test
    public void codecUsesSuppliedImmutableReaderAndWriterViews() {
        var mapper = ToolJsonConfiguration.createJsonMapper();
        var codec = new ToolJsonCodec(mapper.reader().without(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES),
                mapper.writerWithDefaultPrettyPrinter());
        String json = codec.serialize(new Text("Pizza"));
        assertTrue(json.contains("\n"));
        assertEquals(new Text("Pizza"), codec.deserialize(json, Text.class));
        assertEquals(new Text("Pizza"), codec.deserialize("{\"value\":\"Pizza\",\"extra\":true}", Text.class));
        var canonical = new ToolJsonCodec(mapper.reader(), mapper.writer());
        assertThrows(IllegalArgumentException.class,
                () -> canonical.deserialize("{\"value\":\"Pizza\",\"extra\":true}", Text.class));
    }

    @Test
    public void sharedSchemaFactoryKeepsDifferentTypesAndRepeatedContractsIndependent() throws Exception {
        var mapper = ToolJsonConfiguration.createJsonMapper();
        var inputs = new AgentToolInputContractFactory(mapper);
        var processor = new AgentToolInputProcessor(new ToolJsonCodec(mapper.reader(), mapper.writer()));
        var count = inputs.forType(Count.class);
        var text = inputs.forType(Text.class);
        var defaults = inputs.forType(Defaults.class);
        assertSame(Count.class, count.getInputType());
        assertSame(Text.class, text.getInputType());
        assertEquals(new Count(7), processor.process("{\"value\":7}", count));
        assertEquals(new Text("Pizza"), processor.process("{\"value\":\"Pizza\"}", text));
        assertThrows(InvalidToolArgumentsException.class, () -> processor.process("{\"value\":7}", text));
        assertThrows(InvalidToolArgumentsException.class, () -> processor.process("{\"value\":\"Pizza\"}", count));
        String schema = defaults.getInputSchema();
        processor.process("{\"children\":[{\"count\":3}]}", defaults).children().clear();
        assertEquals(new Defaults(null), processor.process("{}", inputs.forType(Defaults.class)));
        assertEquals(new Defaults(null), processor.process("{}", defaults));
        assertEquals(schema, defaults.getInputSchema());
    }

    @Test
    public void missingInjectedCollaboratorsFailBeforeUse() {
        var mapper = ToolJsonConfiguration.createJsonMapper();
        assertThrows(NullPointerException.class, () -> new ToolJsonCodec(null, mapper.writer()));
        assertThrows(NullPointerException.class, () -> new ToolJsonCodec(mapper.reader(), null));
        assertThrows(NullPointerException.class, () -> new AgentToolInputSchemaGenerator(null));
        assertThrows(NullPointerException.class, () -> new AgentToolInputContractFactory((ObjectMapper) null));
        assertThrows(NullPointerException.class, () -> new AgentToolInputContractFactory(mapper, null));
    }

    @Test
    public void concurrentPreparationAndPerCallDataRemainIsolatedInBoundedCheck() throws Exception {
        var mapper = ToolJsonConfiguration.createJsonMapper();
        var inputs = new AgentToolInputContractFactory(mapper);
        var defaults = inputs.forType(Defaults.class);
        var text = inputs.forType(Text.class);
        var processor = new AgentToolInputProcessor(new ToolJsonCodec(mapper.reader(), mapper.writer()));
        var executor = Executors.newFixedThreadPool(4);
        try {
            List<Callable<Boolean>> work = new ArrayList<>();
            for (int i = 0; i < 80; i++) {
                final int number = i;
                work.add(() -> {
                    var prepared = inputs.forType(Defaulted.class);
                    assertEquals(new Defaulted(7), processor.process("{\"value\":7}", prepared));
                    if (number % 2 == 0) {
                        var value = processor.process("{\"children\":[{\"count\":3}]}", defaults);
                        assertEquals(List.of(new Child(3)), value.children());
                        value.children().clear();
                    } else {
                        assertEquals(new Text("value-" + number),
                                processor.process("{\"value\":\"value-" + number + "\"}", text));
                    }
                    return true;
                });
            }
            for (var result : executor.invokeAll(work, 20, TimeUnit.SECONDS)) assertTrue(result.get());
            assertEquals(new Defaults(null), processor.process("{}", defaults));
        } finally {
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test
    public void independentAssemblyKeepsCoreSchemaResourcesVisibleWithHiddenCallerLoader() throws Exception {
        var thread = Thread.currentThread();
        var previous = thread.getContextClassLoader();
        try {
            thread.setContextClassLoader(new ClassLoader(null) {});
            var mapper = ToolJsonConfiguration.createJsonMapper();
            var inputs = new AgentToolInputContractFactory(mapper);
            var processor = new AgentToolInputProcessor(new ToolJsonCodec(mapper.reader(), mapper.writer()));
            assertEquals(new Defaults(null), processor.process("{}", inputs.forType(Defaults.class)));
            assertEquals(new Text("Pizza"), processor.process("{\"value\":\"Pizza\"}", inputs.forType(Text.class)));
        } finally {
            thread.setContextClassLoader(previous);
        }
    }
}
