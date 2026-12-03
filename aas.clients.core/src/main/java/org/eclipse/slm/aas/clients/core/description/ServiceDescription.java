package org.eclipse.slm.aas.clients.core.description;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Objects;

import java.util.List;

/** Response of GET /description. Additional proprietary attributes are ignored. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ServiceDescription(@JsonProperty("profiles") List<String> profiles) {

    public ServiceDescription {
        profiles = profiles == null ? List.of() : profiles.stream().filter(Objects::nonNull).toList();
    }
}
