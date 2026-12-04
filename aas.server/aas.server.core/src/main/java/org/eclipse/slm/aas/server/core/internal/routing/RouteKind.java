package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.slm.aas.core.version.ApiVersion;

import java.util.List;

/**
 * The resources of the AAS Repository, AAS Service, Submodel Repository and Concept Description Repository APIs
 * (plus {@code /description} and {@code /serialization}), with the HTTP methods the specification defines for them
 * and the first API version that has them. Every endpoint serves the GETs of the read profiles ({@link #served()});
 * the other methods are served when a provider of the endpoint has the capability for them ({@link Capabilities}),
 * otherwise they answer 501. The submodel resources exist below {@code /submodels/{id}}, below the superpath
 * {@code /shells/{aasId}/submodels/{id}} and below {@code /aas/submodels/{id}} (see {@link Route.Scope}).
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public enum RouteKind {
    /** {@code /description} */
    DESCRIPTION(ApiVersion.V3_0, List.of("GET"), List.of("GET")),
    /** {@code /serialization} */
    SERIALIZATION(ApiVersion.V3_0, List.of("GET"), List.of("GET")),
    /** {@code /query/shells} (Query profile) */
    QUERY_SHELLS(ApiVersion.V3_1, List.of("POST"), List.of()),
    /** {@code /query/submodels} (Query profile) */
    QUERY_SUBMODELS(ApiVersion.V3_1, List.of("POST"), List.of()),
    /** {@code /query/concept-descriptions} (Query profile) */
    QUERY_CONCEPT_DESCRIPTIONS(ApiVersion.V3_1, List.of("POST"), List.of()),
    /** {@code /shells} and {@code /shells/$reference} */
    SHELLS(ApiVersion.V3_0, List.of("GET", "POST"), List.of("GET")),
    /** {@code /shells/$recent-changes} */
    SHELLS_RECENT_CHANGES(ApiVersion.V3_2, List.of("GET"), List.of()),
    /** {@code /shells/{aasId}}, {@code /aas} and their {@code $reference}; {@code /aas} has no DELETE (V3.0.1+) */
    SHELL(ApiVersion.V3_0, List.of("GET", "PUT", "DELETE"), List.of("GET")),
    /** {@code /shells/{aasId}/$signed} */
    SHELL_SIGNED(ApiVersion.V3_2, List.of("GET"), List.of()),
    /** {@code /shells/{aasId}/$history} */
    SHELL_HISTORY(ApiVersion.V3_2, List.of("GET"), List.of()),
    /** {@code …/asset-information} */
    ASSET_INFORMATION(ApiVersion.V3_0, List.of("GET", "PUT"), List.of("GET")),
    /** {@code …/asset-information/thumbnail}; GET answers 404 without and 501 with a default thumbnail (phase 4) */
    THUMBNAIL(ApiVersion.V3_0, List.of("GET", "PUT", "DELETE"), List.of("GET")),
    /** {@code …/submodel-refs} */
    SUBMODEL_REFS(ApiVersion.V3_0, List.of("GET", "POST"), List.of("GET")),
    /** {@code …/submodel-refs/{submodelId}} */
    SUBMODEL_REF(ApiVersion.V3_0, List.of("DELETE"), List.of()),
    /** {@code /submodels} and its representations */
    SUBMODELS(ApiVersion.V3_0, List.of("GET", "POST"), List.of("GET")),
    /** {@code /submodels/$recent-changes} */
    SUBMODELS_RECENT_CHANGES(ApiVersion.V3_2, List.of("GET"), List.of()),
    /** {@code …/submodels/{id}} and its representations */
    SUBMODEL(ApiVersion.V3_0, List.of("GET", "PUT", "PATCH", "DELETE"), List.of("GET")),
    /** {@code /submodels/{id}/$signed} */
    SUBMODEL_SIGNED(ApiVersion.V3_2, List.of("GET"), List.of()),
    /** {@code /submodels/{id}/$history} */
    SUBMODEL_HISTORY(ApiVersion.V3_2, List.of("GET"), List.of()),
    /** {@code …/submodels/{id}/submodel-elements} and its representations */
    ELEMENTS(ApiVersion.V3_0, List.of("GET", "POST"), List.of("GET")),
    /** {@code …/submodels/{id}/submodel-elements/{idShortPath}} and its representations */
    ELEMENT(ApiVersion.V3_0, List.of("GET", "PUT", "POST", "PATCH", "DELETE"), List.of("GET")),
    /** {@code …/{idShortPath}/attachment}; GET serves the content of Blob elements (File elements follow in phase 4) */
    ATTACHMENT(ApiVersion.V3_0, List.of("GET", "PUT", "DELETE"), List.of("GET")),
    /** {@code …/{idShortPath}/invoke} and {@code invoke/$value} */
    INVOKE(ApiVersion.V3_0, List.of("POST"), List.of()),
    /** {@code …/{idShortPath}/invoke-async} and {@code invoke-async/$value} */
    INVOKE_ASYNC(ApiVersion.V3_0, List.of("POST"), List.of()),
    /** {@code …/{idShortPath}/operation-status/{handleId}} */
    OPERATION_STATUS(ApiVersion.V3_0, List.of("GET"), List.of()),
    /** {@code …/{idShortPath}/operation-results/{handleId}} and {@code …/$value} */
    OPERATION_RESULT(ApiVersion.V3_0, List.of("GET"), List.of()),
    /** {@code /concept-descriptions} */
    CONCEPT_DESCRIPTIONS(ApiVersion.V3_0, List.of("GET", "POST"), List.of("GET")),
    /** {@code /concept-descriptions/$recent-changes} */
    CONCEPT_DESCRIPTIONS_RECENT_CHANGES(ApiVersion.V3_2, List.of("GET"), List.of()),
    /** {@code /concept-descriptions/{cdId}} */
    CONCEPT_DESCRIPTION(ApiVersion.V3_0, List.of("GET", "PUT", "DELETE"), List.of("GET")),
    /** {@code /concept-descriptions/{cdId}/$signed} */
    CONCEPT_DESCRIPTION_SIGNED(ApiVersion.V3_2, List.of("GET"), List.of());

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

    /**
     * The methods every endpoint serves, whatever its providers can do: the GETs of the read profiles (and of Blob
     * attachments). {@link Capabilities#serves(Route, String)} adds the methods of the optional capabilities.
     */
    public List<String> served() {
        return served;
    }

    /** Whether the resource belongs to a submodel ({@code …/submodels/{id}…} or the submodel list). */
    public boolean isSubmodelResource() {
        return switch (this) {
            case SUBMODELS, SUBMODEL, ELEMENTS, ELEMENT, ATTACHMENT, INVOKE, INVOKE_ASYNC, OPERATION_STATUS,
                 OPERATION_RESULT -> true;
            default -> false;
        };
    }
}
