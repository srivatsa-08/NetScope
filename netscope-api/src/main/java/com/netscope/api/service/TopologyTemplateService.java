package com.netscope.api.service;

import com.netscope.api.model.TopologyTemplate;

import java.util.List;
import java.util.Optional;

/**
 * Contract providing curated network topology templates for the Topology Library.
 * <p>
 * Assigned implementation module: {@code netscope-storage} (Old Lenovo teammate).
 */
public interface TopologyTemplateService {

    List<TopologyTemplate> getTemplates();

    Optional<TopologyTemplate> findTemplateById(String templateId);

    default boolean isMockImplementation() {
        return false;
    }
}
