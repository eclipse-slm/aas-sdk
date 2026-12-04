package org.eclipse.slm.aas.clients.core.serialization;

import feign.Headers;
import feign.Param;
import feign.RequestLine;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;

import java.util.List;

/**
 * {@code GET /serialization} (operation {@code GenerateSerializationByIds}) at the root of a service. Identifiers
 * are already Base64URL-encoded; {@code null} lists are not sent. The {@code Accept} header selects the format
 * (see {@link SerializationFormat#mediaType}).
 *
 * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
 */
public interface SerializationApi {

    @RequestLine("GET /serialization?aasIds={aasIds}&submodelIds={submodelIds}"
            + "&includeConceptDescriptions={includeConceptDescriptions}")
    @Headers("Accept: {accept}")
    Attachment generateSerialization(@Param("aasIds") List<String> aasIds,
                                     @Param("submodelIds") List<String> submodelIds,
                                     @Param("includeConceptDescriptions") Boolean includeConceptDescriptions,
                                     @Param("accept") String accept);
}
