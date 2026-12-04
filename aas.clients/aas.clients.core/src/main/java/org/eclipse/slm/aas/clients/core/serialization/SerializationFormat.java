package org.eclipse.slm.aas.clients.core.serialization;

import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.Objects;

/**
 * Formats of {@code GET /serialization} (operation {@code GenerateSerializationByIds}), selected with the
 * {@code Accept} header.
 */
public enum SerializationFormat {

    /** An {@code Environment} in JSON. */
    JSON,
    /** An {@code Environment} in XML. */
    XML,
    /** An AASX package. Its media type changed in V3.2. */
    AASX;

    /** AASX media type up to V3.1. */
    public static final String AASX_MEDIA_TYPE_V3_0 = "application/asset-administration-shell-package+xml";
    /** AASX media type from V3.2 on. */
    public static final String AASX_MEDIA_TYPE_V3_2 = "application/aas+zip";

    /** The media type to send as {@code Accept} for the given API version. */
    public String mediaType(ApiVersion apiVersion) {
        Objects.requireNonNull(apiVersion, "apiVersion");
        return switch (this) {
            case JSON -> "application/json";
            case XML -> "application/xml";
            case AASX -> apiVersion.isAtLeast(ApiVersion.V3_2) ? AASX_MEDIA_TYPE_V3_2 : AASX_MEDIA_TYPE_V3_0;
        };
    }
}
