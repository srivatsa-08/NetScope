package com.netscope.storage;

import com.netscope.api.model.TopologyCategory;
import com.netscope.api.model.TopologyTemplate;
import com.netscope.api.sample.SampleTopologies;
import com.netscope.storage.json.JsonCodec;
import com.netscope.storage.template.DefaultTopologyTemplateService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DefaultTopologyTemplateServiceTest {

    @TempDir
    Path customDir;

    @Test
    void returnsBuiltInTemplatesAndResolvesById() {
        DefaultTopologyTemplateService service = new DefaultTopologyTemplateService();
        assertFalse(service.isMockImplementation());

        List<TopologyTemplate> templates = service.getTemplates();
        assertEquals(5, templates.size());
        assertTrue(service.findTemplateById("tpl-office").isPresent());
        assertTrue(service.findTemplateById("tpl-star").isPresent());
        assertTrue(service.findTemplateById("tpl-ring").isPresent());
        assertTrue(service.findTemplateById("tpl-mesh").isPresent());
        assertTrue(service.findTemplateById("tpl-bus").isPresent());
        assertTrue(service.findTemplateById("unknown").isEmpty());
        assertTrue(service.findTemplateById(null).isEmpty());
        assertTrue(service.findTemplateById("  ").isEmpty());
    }

    @Test
    void loadsValidCustomTemplatesAndIgnoresCorruptFiles() throws IOException {
        Files.writeString(
                customDir.resolve("branch-lab.json"),
                JsonCodec.serializeTopology(SampleTopologies.starTopology()),
                StandardCharsets.UTF_8
        );
        Files.writeString(
                customDir.resolve("broken.json"),
                "{not-valid-json",
                StandardCharsets.UTF_8
        );

        DefaultTopologyTemplateService service = new DefaultTopologyTemplateService(customDir);
        List<TopologyTemplate> templates = service.getTemplates();
        assertEquals(6, templates.size());
        assertTrue(templates.stream().anyMatch(t -> t.id().equals("tpl-custom-branch-lab") && t.category() == TopologyCategory.CUSTOM));
    }
}
