package org.eclipse.slm.aas.server.remote.internal;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.Endpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEndpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProtocolInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelDescriptor;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.provider.RequestContext;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Builds the registry descriptors of an endpoint's shells and submodels: the ids and the descriptive attributes of
 * the model objects, and endpoints with the URLs of {@link AasEndpoint} and an interface of the endpoint's API
 * version ({@code AAS-3.0}, {@code SUBMODEL-3.2}, ...).
 *
 * <p>Internal: not API.
 */
public final class Descriptors {

    private Descriptors() {
    }

    /**
     * The descriptor of a shell, with the given submodel descriptors. Endpoints: the AAS Repository URL of the shell
     * ({@code …/shells/{id}}) if the endpoint serves the AAS Repository, and the AAS Service URL ({@code …/aas}) if
     * the shell is the endpoint's AAS Service shell for the context's path variables.
     */
    public static AssetAdministrationShellDescriptor shell(AasEndpoint endpoint, AssetAdministrationShell shell,
                                                           List<SubmodelDescriptor> submodels, RequestContext ctx) {
        var endpoints = new ArrayList<Endpoint>();
        var aas = interfaceName("AAS", endpoint.apiVersion());
        if (endpoint.servesShellRepository()) {
            endpoints.add(endpoint(aas, endpoint.shellUrl(ctx, shell.getId())));
        }
        if (isAasServiceShell(endpoint, shell.getId(), ctx)) {
            endpoints.add(endpoint(aas, endpoint.aasServiceUrl(ctx)));
        }
        var builder = new DefaultAssetAdministrationShellDescriptor.Builder().id(shell.getId())
                .idShort(shell.getIdShort()).description(shell.getDescription()).displayName(shell.getDisplayName())
                .administration(shell.getAdministration()).endpoints(endpoints)
                .submodelDescriptors(new ArrayList<>(submodels));
        var asset = shell.getAssetInformation();
        if (asset != null) {
            builder.assetKind(asset.getAssetKind()).globalAssetId(asset.getGlobalAssetId())
                    .assetType(asset.getAssetType()).specificAssetIds(asset.getSpecificAssetIds());
        }
        return builder.build();
    }

    /**
     * The descriptor of a submodel. Endpoints: its Submodel Repository URL ({@code …/submodels/{id}}) and, if
     * {@code shellId} is given, the superpath below the shell ({@code …/shells/{aasId}/submodels/{id}}, or
     * {@code …/aas/submodels/{id}} for the AAS Service shell of an endpoint without AAS Repository).
     */
    public static SubmodelDescriptor submodel(AasEndpoint endpoint, Submodel submodel, String shellId,
                                              RequestContext ctx) {
        var name = interfaceName("SUBMODEL", endpoint.apiVersion());
        var endpoints = new ArrayList<Endpoint>();
        endpoints.add(endpoint(name, endpoint.submodelUrl(ctx, submodel.getId())));
        if (shellId != null) {
            if (endpoint.servesShellRepository()) {
                endpoints.add(endpoint(name, endpoint.superpathSubmodelUrl(ctx, shellId, submodel.getId())));
            } else if (isAasServiceShell(endpoint, shellId, ctx)) {
                endpoints.add(endpoint(name, endpoint.aasServiceSubmodelUrl(ctx, submodel.getId())));
            }
        }
        return new DefaultSubmodelDescriptor.Builder().id(submodel.getId()).idShort(submodel.getIdShort())
                .description(submodel.getDescription()).displayName(submodel.getDisplayName())
                .administration(submodel.getAdministration()).semanticId(submodel.getSemanticId())
                .supplementalSemanticIds(submodel.getSupplementalSemanticIds()).endpoints(endpoints).build();
    }

    /** {@code AAS-3.0}, {@code SUBMODEL-3.2}: the interface names of the specification for the API version. */
    public static String interfaceName(String api, ApiVersion version) {
        return api + "-" + version.major() + "." + version.minor();
    }

    /** Whether any endpoint of the descriptor has an {@code href} starting with {@code prefix}. */
    public static boolean pointsAt(SubmodelDescriptor descriptor, String prefix) {
        return descriptor.getEndpoints() != null && descriptor.getEndpoints().stream()
                .filter(Objects::nonNull).map(Endpoint::getProtocolInformation).filter(Objects::nonNull)
                .anyMatch(p -> p.getHref() != null && p.getHref().startsWith(prefix));
    }

    private static boolean isAasServiceShell(AasEndpoint endpoint, String shellId, RequestContext ctx) {
        return endpoint.aasServiceShellId(ctx).filter(shellId::equals).isPresent();
    }

    private static Endpoint endpoint(String interfaceName, String href) {
        var scheme = URI.create(href).getScheme().toUpperCase(Locale.ROOT);
        return new DefaultEndpoint.Builder()._interface(interfaceName)
                .protocolInformation(new DefaultProtocolInformation.Builder().href(href).endpointProtocol(scheme)
                        .endpointProtocolVersion(List.of("1.1")).build())
                .build();
    }
}
