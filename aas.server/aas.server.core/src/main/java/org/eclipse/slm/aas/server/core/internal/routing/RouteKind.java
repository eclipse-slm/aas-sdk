package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.slm.aas.core.version.ApiVersion;

import java.util.List;

/**
 * The resources of the Submodel Repository API (plus {@code /description} and {@code /serialization}), with the
 * HTTP methods the specification defines for them and the first API version that has them. Phase 2 serves the GETs
 * of the read profile; the other methods answer 501 until phase 4 adds the capabilities.
 */
public enum RouteKind {
    /** {@code /description} */
    DESCRIPTION(ApiVersion.V3_0, List.of("GET"), List.of("GET")),
    /** {@code /serialization} */
    SERIALIZATION(ApiVersion.V3_0, List.of("GET"), List.of("GET")),
    /** {@code /query/submodels} (Query profile) */
    QUERY_SUBMODELS(ApiVersion.V3_1, List.of("POST"), List.of()),
    /** {@code /submodels} and its representations */
    SUBMODELS(ApiVersion.V3_0, List.of("GET", "POST"), List.of("GET")),
    /** {@code /submodels/$recent-changes} */
    SUBMODELS_RECENT_CHANGES(ApiVersion.V3_2, List.of("GET"), List.of()),
    /** {@code /submodels/{id}} and its representations */
    SUBMODEL(ApiVersion.V3_0, List.of("GET", "PUT", "PATCH", "DELETE"), List.of("GET")),
    /** {@code /submodels/{id}/$signed} */
    SUBMODEL_SIGNED(ApiVersion.V3_2, List.of("GET"), List.of()),
    /** {@code /submodels/{id}/$history} */
    SUBMODEL_HISTORY(ApiVersion.V3_2, List.of("GET"), List.of()),
    /** {@code /submodels/{id}/submodel-elements} and its representations */
    ELEMENTS(ApiVersion.V3_0, List.of("GET", "POST"), List.of("GET")),
    /** {@code /submodels/{id}/submodel-elements/{idShortPath}} and its representations */
    ELEMENT(ApiVersion.V3_0, List.of("GET", "PUT", "POST", "PATCH", "DELETE"), List.of("GET")),
    /** {@code …/{idShortPath}/attachment}; GET serves the content of Blob elements (File elements follow in phase 4) */
    ATTACHMENT(ApiVersion.V3_0, List.of("GET", "PUT", "DELETE"), List.of("GET")),
    /** {@code …/{idShortPath}/invoke}, {@code invoke/$value}, {@code invoke-async}, {@code invoke-async/$value} */
    INVOKE(ApiVersion.V3_0, List.of("POST"), List.of()),
    /** {@code …/{idShortPath}/operation-status/{handleId}} */
    OPERATION_STATUS(ApiVersion.V3_0, List.of("GET"), List.of()),
    /** {@code …/{idShortPath}/operation-results/{handleId}} and {@code …/$value} */
    OPERATION_RESULT(ApiVersion.V3_0, List.of("GET"), List.of());

    private final ApiVersion since;
    private final List<String> methods;
    private final List<String> served;

    RouteKind(ApiVersion since, List<String> methods, List<String> served) {
        this.since = since;
        this.methods = methods;
        this.served = served;
    }

    /** The first API version that has this resource; on older endpoints its path is unknown (404). */
    public ApiVersion since() {
        return since;
    }

    /** The HTTP methods the specification defines for the resource itself (its NORMAL representation). */
    public List<String> methods() {
        return methods;
    }

    /** The methods this server implements (phase 2: the GETs of the read profile and of Blob attachments). */
    public List<String> served() {
        return served;
    }
}
