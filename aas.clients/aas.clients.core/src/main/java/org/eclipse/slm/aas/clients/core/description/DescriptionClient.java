package org.eclipse.slm.aas.clients.core.description;

import org.eclipse.slm.aas.core.description.ServiceDescription;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.http.AasFeignClientFactory;

/** Reads the self-description (supported profiles) of an AAS service. */
public class DescriptionClient {

    private final DescriptionApi api;

    public DescriptionClient(AasClientConfig config) {
        this.api = AasFeignClientFactory.create(DescriptionApi.class, config);
    }

    public ServiceDescription getDescription() {
        return api.getDescription();
    }
}
