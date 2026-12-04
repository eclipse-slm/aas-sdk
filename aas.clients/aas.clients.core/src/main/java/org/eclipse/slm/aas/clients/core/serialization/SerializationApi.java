package org.eclipse.slm.aas.clients.core.serialization;

import org.eclipse.slm.aas.core.serialization.SerializationFormat;
import feign.Headers;
import feign.Param;
import feign.RequestLine;
import org.eclipse.slm.aas.core.attachment.Attachment;

import java.util.List;

/**
 * {@code GET /serialization} (operation {@code GenerateSerializationByIds}) at the root of a service. Identifiers
 * are already Base64URL-encoded. The {@code Accept} header selects the format (see
 * {@link SerializationFormat#mediaType}).
 *
 * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
 */
public interface SerializationApi {

    /**
     * Sends the request. {@code null} and empty id lists are not sent at all (Feign would send an empty
     * {@code aasIds} parameter for an empty list).
     *
     * @param aasIds                     Base64URL-encoded shell identifiers, or {@code null}/empty for none
     * @param submodelIds                Base64URL-encoded submodel identifiers, or {@code null}/empty for none
     * @param includeConceptDescriptions the parameter value, or {@code null} to leave it out
     * @param accept                     the media type of the requested format
     * @return the serialization with the server's content type; buffered in memory
     */
    default Attachment generateSerialization(List<String> aasIds, List<String> submodelIds,
                                             Boolean includeConceptDescriptions, String accept) {
        return generateSerializationByIds(aasIds == null || aasIds.isEmpty() ? null : aasIds,
                submodelIds == null || submodelIds.isEmpty() ? null : submodelIds, includeConceptDescriptions, accept);
    }

    /** The raw request; use {@link #generateSerialization}, which leaves out empty lists. */
    @RequestLine("GET /serialization?aasIds={aasIds}&submodelIds={submodelIds}"
            + "&includeConceptDescriptions={includeConceptDescriptions}")
    @Headers("Accept: {accept}")
    Attachment generateSerializationByIds(@Param("aasIds") List<String> aasIds,
                                          @Param("submodelIds") List<String> submodelIds,
                                          @Param("includeConceptDescriptions") Boolean includeConceptDescriptions,
                                          @Param("accept") String accept);
}
