package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.provider.AttachmentProvider;
import org.eclipse.slm.aas.server.core.provider.OperationProvider;
import org.eclipse.slm.aas.server.core.provider.ThumbnailProvider;
import org.eclipse.slm.aas.server.core.provider.WritableConceptDescriptionProvider;
import org.eclipse.slm.aas.server.core.provider.WritableShellProvider;
import org.eclipse.slm.aas.server.core.provider.WritableSubmodelProvider;

import java.util.List;

/**
 * Which optional capabilities at least one provider of an endpoint has, and therefore which methods the endpoint
 * serves beyond the GETs of the read profiles. A method is served for the endpoint if any provider of the kind has
 * the capability; whether the provider of the addressed resource has it is checked per request (501 otherwise).
 *
 * <table>
 *   <caption>Methods per capability</caption>
 *   <tr><th>Capability</th><th>Methods</th></tr>
 *   <tr><td>{@code WritableShellProvider}</td><td>{@code POST /shells}; {@code PUT}, {@code DELETE /shells/{id}};
 *   {@code PUT /aas}; {@code PUT …/asset-information}; {@code POST …/submodel-refs};
 *   {@code DELETE …/submodel-refs/{id}}</td></tr>
 *   <tr><td>{@code ThumbnailProvider}</td><td>{@code PUT}, {@code DELETE …/asset-information/thumbnail}</td></tr>
 *   <tr><td>{@code WritableSubmodelProvider}</td><td>{@code POST /submodels}; {@code PUT}, {@code PATCH},
 *   {@code DELETE} of submodels and elements (also {@code $metadata}, {@code $value} PATCH); {@code POST} of
 *   elements; {@code PUT}, {@code DELETE …/attachment} (Blob)</td></tr>
 *   <tr><td>{@code AttachmentProvider}</td><td>{@code PUT}, {@code DELETE …/attachment} (File)</td></tr>
 *   <tr><td>{@code OperationProvider}</td><td>{@code POST …/invoke[/$value]}, {@code …/invoke-async[/$value]};
 *   {@code GET …/operation-status/{handleId}}, {@code …/operation-results/{handleId}[/$value]}</td></tr>
 *   <tr><td>{@code WritableConceptDescriptionProvider}</td><td>{@code POST /concept-descriptions};
 *   {@code PUT}, {@code DELETE /concept-descriptions/{id}}</td></tr>
 * </table>
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 *
 * @param writableShells              a shell provider is a {@code WritableShellProvider}
 * @param thumbnails                  a shell provider is a {@code ThumbnailProvider}
 * @param writableSubmodels           a submodel provider is a {@code WritableSubmodelProvider}
 * @param attachments                 a submodel provider is an {@code AttachmentProvider}
 * @param operations                  a submodel provider is an {@code OperationProvider}
 * @param writableConceptDescriptions a concept description provider is a {@code WritableConceptDescriptionProvider}
 */
public record Capabilities(boolean writableShells, boolean thumbnails, boolean writableSubmodels, boolean attachments,
                           boolean operations, boolean writableConceptDescriptions) {

    /** No optional capability: the read profiles only. */
    public static final Capabilities NONE = new Capabilities(false, false, false, false, false, false);

    /** The capabilities that at least one provider of the endpoint has. */
    public static Capabilities of(AasEndpoint endpoint) {
        return new Capabilities(
                any(endpoint.shellProviders(), WritableShellProvider.class),
                any(endpoint.shellProviders(), ThumbnailProvider.class),
                any(endpoint.submodelProviders(), WritableSubmodelProvider.class),
                any(endpoint.submodelProviders(), AttachmentProvider.class),
                any(endpoint.submodelProviders(), OperationProvider.class),
                any(endpoint.conceptDescriptionProviders(), WritableConceptDescriptionProvider.class));
    }

    private static boolean any(List<?> providers, Class<?> capability) {
        return providers.stream().anyMatch(capability::isInstance);
    }

    /** Whether the endpoint serves {@code method} ({@code GET} for {@code HEAD}) on the route through a capability. */
    public boolean serves(Route route, String method) {
        return switch (route.kind()) {
            case SHELLS, SUBMODEL_REFS -> method.equals("POST") && writableShells;
            case SHELL -> (method.equals("PUT") || method.equals("DELETE")) && writableShells;
            case ASSET_INFORMATION -> method.equals("PUT") && writableShells;
            case SUBMODEL_REF -> method.equals("DELETE") && writableShells;
            case THUMBNAIL -> (method.equals("PUT") || method.equals("DELETE")) && thumbnails;
            case SUBMODELS, ELEMENTS -> method.equals("POST") && writableSubmodels;
            case SUBMODEL, ELEMENT -> !method.equals("GET") && writableSubmodels;
            case ATTACHMENT -> (method.equals("PUT") || method.equals("DELETE")) && (attachments || writableSubmodels);
            case INVOKE, INVOKE_ASYNC, OPERATION_STATUS, OPERATION_RESULT -> operations;
            case CONCEPT_DESCRIPTIONS -> method.equals("POST") && writableConceptDescriptions;
            case CONCEPT_DESCRIPTION -> (method.equals("PUT") || method.equals("DELETE")) && writableConceptDescriptions;
            default -> false;
        };
    }
}
