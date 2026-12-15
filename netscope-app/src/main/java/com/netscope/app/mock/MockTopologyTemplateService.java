package com.netscope.app.mock;

import com.netscope.api.model.TopologyTemplate;
import com.netscope.api.sample.SampleTopologies;
import com.netscope.api.service.TopologyTemplateService;

import java.util.List;
import java.util.Optional;

/**
 * Provides curated built-in topology templates from SampleTopologies.
 */
public class MockTopologyTemplateService implements TopologyTemplateService {

    private final List<TopologyTemplate> templates = SampleTopologies.allTemplates();

    @Override
    public List<TopologyTemplate> getTemplates() {
        return templates;
    }

    @Override
    public Optional<TopologyTemplate> findTemplateById(String templateId) {
        return templates.stream().filter(t -> t.id().equals(templateId)).findFirst();
    }

    @Override
    public boolean isMockImplementation() {
        return true;
    }
}
