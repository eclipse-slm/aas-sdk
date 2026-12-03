package org.eclipse.slm.aas.clients.core.description;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/** Response of GET /description. Additional proprietary attributes are ignored. */
public record ServiceDescription(@JsonProperty("profiles") List<String> profiles) {

    public ServiceDescription {
        profiles = profiles == null ? List.of() : List.copyOf(profiles);
    }
}
