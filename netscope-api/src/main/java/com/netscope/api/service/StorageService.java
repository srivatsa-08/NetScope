package com.netscope.api.service;

import com.netscope.api.model.NetworkSnapshot;
import com.netscope.api.model.NetworkTopology;
import com.netscope.api.model.SaveSlotInfo;

import java.util.List;

/**
 * Contract for persisting, loading, importing, and exporting network topologies and snapshots.
 * Owner: Old Lenovo teammate (netscope-storage).
 */
public interface StorageService {

    SaveSlotInfo saveTopology(NetworkTopology topology, String slotName);

    NetworkSnapshot loadTopology(String slotId);

    List<SaveSlotInfo> listSavedTopologies();

    void deleteSavedTopology(String slotId);

    String exportTopologyJson(NetworkTopology topology);

    NetworkTopology importTopologyJson(String jsonPayload);

    default boolean isMockImplementation() {
        return false;
    }
}
