package org.eclipse.slm.aas.clients.core.description;

import org.eclipse.slm.aas.core.description.ServiceDescription;
import feign.RequestLine;

/**
 * GET /description, offered by every AAS service. Use {@link DescriptionClient} instead.
 *
 * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
 */
public interface DescriptionApi {

    @RequestLine("GET /description")
    ServiceDescription getDescription();
}
