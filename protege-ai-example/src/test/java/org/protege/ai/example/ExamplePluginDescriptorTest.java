package org.protege.ai.example;

import org.junit.Test;
import org.protege.ai.api.AgentToolFactory;
import org.w3c.dom.Element;

import javax.xml.parsers.DocumentBuilderFactory;

import static org.junit.Assert.*;

public class ExamplePluginDescriptorTest {
    @Test
    public void descriptorRegistersOnlyTheRetainedToolFactory() throws Exception {
        var parser = DocumentBuilderFactory.newInstance();
        parser.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        try (var stream = getClass().getResourceAsStream("/plugin.xml")) {
            assertNotNull(stream);
            var document = parser.newDocumentBuilder().parse(stream);
            var extensions = document.getElementsByTagName("extension");
            assertEquals(1, extensions.getLength());
            var extension = (Element) extensions.item(0);
            assertEquals("OntologyCounts", extension.getAttribute("id"));
            assertEquals("org.protege.ai.core.AgentTool", extension.getAttribute("point"));
            var factories = extension.getElementsByTagName("class");
            assertEquals(1, factories.getLength());
            String name = ((Element) factories.item(0)).getAttribute("value");
            assertEquals(OntologyCountsToolFactory.class.getName(), name);
            assertTrue(AgentToolFactory.class.isAssignableFrom(Class.forName(name)));
            assertTrue(Class.forName(name).getDeclaredConstructor().newInstance() instanceof OntologyCountsToolFactory);
        }
    }
}
