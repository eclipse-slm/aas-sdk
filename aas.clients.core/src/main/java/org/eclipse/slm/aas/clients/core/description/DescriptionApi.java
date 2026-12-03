package org.eclipse.slm.aas.clients.core.description;

import feign.RequestLine;

/** GET /description, offered by every AAS service. */
public interface DescriptionApi {

    @RequestLine("GET /description")
    ServiceDescription getDescription();
}
