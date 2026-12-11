package com.netscope.storage.template;

import com.netscope.api.model.NetworkTopology;
import com.netscope.api.model.RoutingAlgorithm;
import com.netscope.api.model.TopologyCategory;
import com.netscope.api.model.TopologyTemplate;
import com.netscope.api.sample.SampleTopologies;
import com.netscope.api.service.TopologyTemplateService;
import com.netscope.storage.json.JsonCodec;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Production {@link TopologyTemplateService} serving curated built-in topologies from
 * {@link SampleTopologies} and optional custom JSON templates stored locally on disk.
 */
public class DefaultTopologyTemplateService implements TopologyTemplateService {

    private final List<TopologyTemplate> builtInTemplates;
    private final Path customTemplatesDirectory;

    public DefaultTopologyTemplateService() {
        this(null);
    }

    public DefaultTopologyTemplateService(Path customTemplatesDirectory) {
        this.builtInTemplates = List.copyOf(SampleTopologies.allTemplates());
        this.customTemplatesDirectory = customTemplatesDirectory == null
                ? null
                : customTemplatesDirectory.toAbsolutePath().normalize();
    }

    @Override
    public List<TopologyTemplate> getTemplates() {
        List<TopologyTemplate> result = new ArrayList<>(builtInTemplates);
        if (customTemplatesDirectory != null && Files.isDirectory(customTemplatesDirectory)) {
            try (Stream<Path> stream = Files.list(customTemplatesDirectory)) {
                stream.filter(Files::isRegularFile)
                        .filter(p -> p.getFileName().toString().endsWith(".json"))
                        .sorted()
                        .forEach(path -> loadCustomTemplate(path).ifPresent(result::add));
            } catch (IOException ignored) {
                // Built-in templates remain available even if custom directory is unreadable
            }
        }
        return List.copyOf(result);
    }

    @Override
    public Optional<TopologyTemplate> findTemplateById(String templateId) {
        if (templateId == null || templateId.isBlank()) {
            return Optional.empty();
        }
        return getTemplates().stream()
                .filter(t -> Objects.equals(t.id(), templateId))
                .findFirst();
    }

    @Override
    public boolean isMockImplementation() {
        return false;
    }

    private Optional<TopologyTemplate> loadCustomTemplate(Path path) {
        try {
            String json = Files.readString(path, StandardCharsets.UTF_8);
            NetworkTopology topology = JsonCodec.parseTopology(json);
            String fileName = path.getFileName().toString();
            String baseId = fileName.replaceAll("\\.netscope\\.json$|\\.json$", "");
            String templateId = "tpl-custom-" + baseId;
            return Optional.of(new TopologyTemplate(
                    templateId,
                    topology.name(),
                    TopologyCategory.CUSTOM,
                    topology.description().isBlank() ? "Custom saved topology template" : topology.description(),
                    topology.devices().size(),
                    topology.connections().size(),
                    RoutingAlgorithm.DIJKSTRA,
                    topology
            ));
        } catch (RuntimeException | IOException ex) {
            return Optional.empty();
        }
    }
}
