package org.eclipse.slm.aas.server.remote.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.Endpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEndpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProtocolInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelDescriptor;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Builds the registry descriptors of an endpoint's shells and submodels: the ids and the descriptive attributes of
 * the model objects, and endpoints with the URLs of {@link AasEndpoint} and the given interface names (by default of
 * the endpoint's API version: {@code AAS-3.0}, {@code SUBMODEL-3.2}, ...). URLs longer than {@value #MAX_HREF_LENGTH}
 * characters (the limit of {@code href} in the specification's schema) are left out with a warning; a descriptor
 * without any endpoint is not built.
 *
 * <p>Internal: not API.
 */
public final class Descriptors {

    /** The longest {@code href} the specification's schema allows. */
    public static final int MAX_HREF_LENGTH = 2048;

    private static final Logger LOG = LoggerFactory.getLogger(Descriptors.class);

    /** The interface names of the endpoints of shell and submodel descriptors. */
    public record InterfaceNames(String aas, String submodel) {

        public InterfaceNames {
            Objects.requireNonNull(aas, "aas");
            Objects.requireNonNull(submodel, "submodel");
        }

        /** {@code AAS-<major>.<minor>} and {@code SUBMODEL-<major>.<minor>}. */
        public static InterfaceNames of(ApiVersion version) {
            return new InterfaceNames(interfaceName("AAS", version), interfaceName("SUBMODEL", version));
        }
    }

    private Descriptors() {
    }

    /**
     * The descriptor of a shell, with the given submodel descriptors; empty (logged) if it would have no endpoint.
     * Endpoints: the AAS Repository URL of the shell ({@code …/shells/{id}}) if the endpoint serves the AAS
     * Repository, and the AAS Service URL ({@code …/aas}) if the shell is the endpoint's AAS Service shell for the
     * context's path variables.
     */
    public static Optional<AssetAdministrationShellDescriptor> shell(AasEndpoint endpoint,
                                                                     AssetAdministrationShell shell,
                                                                     List<SubmodelDescriptor> submodels,
                                                                     RequestContext ctx, InterfaceNames names) {
        var endpoints = new ArrayList<Endpoint>();
        if (endpoint.servesShellRepository()) {
            add(endpoints, names.aas(), endpoint.shellUrl(ctx, shell.getId()));
        }
        if (isAasServiceShell(endpoint, shell.getId(), ctx)) {
            add(endpoints, names.aas(), endpoint.aasServiceUrl(ctx));
        }
        if (endpoints.isEmpty()) {
            LOG.warn("Shell '{}' is not registered: the endpoint {} serves it under no URL that fits a descriptor",
                    shell.getId(), endpoint);
            return Optional.empty();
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
        return Optional.of(builder.build());
    }

    /**
     * The descriptor of a submodel; empty (logged) if it would have no endpoint. Endpoints: its Submodel Repository
     * URL ({@code …/submodels/{id}}) and, if {@code shellId} is given, the superpath below the shell
     * ({@code …/shells/{aasId}/submodels/{id}}, or {@code …/aas/submodels/{id}} for the AAS Service shell of an
     * endpoint without AAS Repository).
     */
    public static Optional<SubmodelDescriptor> submodel(AasEndpoint endpoint, Submodel submodel, String shellId,
                                                        RequestContext ctx, InterfaceNames names) {
        var endpoints = new ArrayList<Endpoint>();
        add(endpoints, names.submodel(), endpoint.submodelUrl(ctx, submodel.getId()));
        if (shellId != null) {
            if (endpoint.servesShellRepository()) {
                add(endpoints, names.submodel(), endpoint.superpathSubmodelUrl(ctx, shellId, submodel.getId()));
            } else if (isAasServiceShell(endpoint, shellId, ctx)) {
                add(endpoints, names.submodel(), endpoint.aasServiceSubmodelUrl(ctx, submodel.getId()));
            }
        }
        if (endpoints.isEmpty()) {
            LOG.warn("Submodel '{}' is not registered: all its URLs are longer than {} characters", submodel.getId(),
                    MAX_HREF_LENGTH);
            return Optional.empty();
        }
        return Optional.of(new DefaultSubmodelDescriptor.Builder().id(submodel.getId())
                .idShort(submodel.getIdShort()).description(submodel.getDescription())
                .displayName(submodel.getDisplayName()).administration(submodel.getAdministration())
                .semanticId(submodel.getSemanticId()).supplementalSemanticIds(submodel.getSupplementalSemanticIds())
                .endpoints(endpoints).build());
    }

    /** {@code AAS-3.0}, {@code SUBMODEL-3.2}: the interface names for the API version. */
    public static String interfaceName(String api, ApiVersion version) {
        return api + "-" + version.major() + "." + version.minor();
    }

    /** The non-blank {@code href}s of the endpoints. */
    public static List<String> hrefs(List<Endpoint> endpoints) {
        return (endpoints == null ? List.<Endpoint>of() : endpoints).stream().filter(Objects::nonNull)
                .map(Endpoint::getProtocolInformation).filter(Objects::nonNull).map(p -> p.getHref())
                .filter(h -> h != null && !h.isBlank()).toList();
    }

    /** Whether any endpoint of the descriptor is in one of the own URL forms below {@code serviceUrl}. */
    public static boolean pointsAt(SubmodelDescriptor descriptor, String serviceUrl) {
        return hrefs(descriptor.getEndpoints()).stream().anyMatch(h -> Urls.isOwn(h, serviceUrl));
    }

    /**
     * Whether the two shell descriptors have the same attributes apart from their submodel descriptors (compared as
     * JSON, ignoring nulls and empty lists, so that a registry's normalisation does not count as a change).
     */
    public static boolean sameShellAttributes(AssetAdministrationShellDescriptor a,
                                              AssetAdministrationShellDescriptor b) {
        var left = json(a);
        var right = json(b);
        left.remove("submodelDescriptors");
        right.remove("submodelDescriptors");
        return left.equals(right);
    }

    /** Whether the two submodel descriptors are equal (as JSON, ignoring nulls and empty lists). */
    public static boolean sameSubmodel(SubmodelDescriptor a, SubmodelDescriptor b) {
        return a != null && b != null && json(a).equals(json(b));
    }

    /** {@code descriptor} with the given submodel descriptors instead of its own. */
    public static AssetAdministrationShellDescriptor withSubmodels(AssetAdministrationShellDescriptor descriptor,
                                                                   List<SubmodelDescriptor> submodels) {
        var copy = new DefaultAssetAdministrationShellDescriptor.Builder().id(descriptor.getId())
                .idShort(descriptor.getIdShort()).description(descriptor.getDescription())
                .displayName(descriptor.getDisplayName()).administration(descriptor.getAdministration())
                .endpoints(descriptor.getEndpoints()).assetKind(descriptor.getAssetKind())
                .globalAssetId(descriptor.getGlobalAssetId()).assetType(descriptor.getAssetType())
                .specificAssetIds(descriptor.getSpecificAssetIds()).extensions(descriptor.getExtensions())
                .submodelDescriptors(new ArrayList<>(submodels == null ? List.of() : submodels)).build();
        return copy;
    }

    private static ObjectNode json(Object descriptor) {
        JsonNode node = AasJson.mapper().valueToTree(descriptor);
        return (ObjectNode) prune(node);
    }

    private static JsonNode prune(JsonNode node) {
        if (node instanceof ObjectNode object) {
            var names = new ArrayList<String>();
            object.fieldNames().forEachRemaining(names::add);
            for (var name : names) {
                var child = prune(object.get(name));
                if (child == null || child.isNull() || (child.isContainerNode() && child.isEmpty())) {
                    object.remove(name);
                } else {
                    object.set(name, child);
                }
            }
        } else if (node instanceof ArrayNode array) {
            for (int i = 0; i < array.size(); i++) {
                array.set(i, prune(array.get(i)));
            }
        }
        return node;
    }

    private static boolean isAasServiceShell(AasEndpoint endpoint, String shellId, RequestContext ctx) {
        return endpoint.aasServiceShellId(ctx).filter(shellId::equals).isPresent();
    }

    private static void add(List<Endpoint> endpoints, String interfaceName, String href) {
        if (href.length() > MAX_HREF_LENGTH) {
            LOG.warn("Leaving out the endpoint {}…: its URL has {} characters, more than the {} a descriptor allows",
                    href.substring(0, 80), href.length(), MAX_HREF_LENGTH);
            return;
        }
        var scheme = URI.create(href).getScheme().toUpperCase(Locale.ROOT);
        endpoints.add(new DefaultEndpoint.Builder()._interface(interfaceName)
                .protocolInformation(new DefaultProtocolInformation.Builder().href(href).endpointProtocol(scheme)
                        .endpointProtocolVersion(List.of("1.1")).build())
                .build());
    }
}
