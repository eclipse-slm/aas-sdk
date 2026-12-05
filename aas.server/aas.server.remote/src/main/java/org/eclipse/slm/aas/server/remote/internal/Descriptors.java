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

        /** The longest interface name accepted. */
        public static final int MAX_LENGTH = 128;

        /** @throws IllegalArgumentException if a name is blank or longer than {@value #MAX_LENGTH} characters */
        public InterfaceNames {
            check(aas, "aas");
            check(submodel, "submodel");
        }

        private static void check(String name, String what) {
            Objects.requireNonNull(name, what);
            if (name.isBlank() || name.length() > MAX_LENGTH) {
                throw new IllegalArgumentException("The " + what + " interface name must not be blank or longer"
                        + " than " + MAX_LENGTH + " characters: '" + (name.length() > MAX_LENGTH
                        ? name.substring(0, 40) + "…" : name) + "'");
            }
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

    /** How many endpoints of a descriptor are in one of the own URL forms below a service URL. */
    public enum Ownership {
        /** None (or the descriptor has no endpoint). */
        NONE,
        /** Some, next to endpoints of others. */
        PARTIAL,
        /** All, and there is at least one (endpoints without {@code href} are not counted). */
        ALL
    }

    /**
     * How many endpoints of the descriptor are in one of the own URL forms below {@code serviceUrl}; endpoints without
     * {@code href} are not counted.
     */
    public static Ownership ownership(SubmodelDescriptor descriptor, String serviceUrl) {
        var hrefs = hrefs(descriptor.getEndpoints());
        var own = hrefs.stream().filter(h -> Urls.isOwn(h, serviceUrl)).count();
        return own == 0 ? Ownership.NONE : own == hrefs.size() ? Ownership.ALL : Ownership.PARTIAL;
    }

    /** {@code descriptor} without its endpoints in one of the own URL forms below {@code serviceUrl}. */
    public static SubmodelDescriptor withoutOwnEndpoints(SubmodelDescriptor descriptor, String serviceUrl) {
        return new DefaultSubmodelDescriptor.Builder().id(descriptor.getId()).idShort(descriptor.getIdShort())
                .description(descriptor.getDescription()).displayName(descriptor.getDisplayName())
                .administration(descriptor.getAdministration()).semanticId(descriptor.getSemanticId())
                .supplementalSemanticIds(descriptor.getSupplementalSemanticIds())
                .extensions(descriptor.getExtensions())
                .endpoints(descriptor.getEndpoints().stream().filter(e -> !isOwn(e, serviceUrl)).toList()).build();
    }

    private static boolean isOwn(Endpoint endpoint, String serviceUrl) {
        return endpoint != null && endpoint.getProtocolInformation() != null
                && endpoint.getProtocolInformation().getHref() != null
                && Urls.isOwn(endpoint.getProtocolInformation().getHref(), serviceUrl);
    }

    /** The shell attributes a synchronizer sets; {@link #sameShellAttributes} compares only these. */
    private static final List<String> SHELL_ATTRIBUTES = List.of("id", "idShort", "description", "displayName",
            "administration", "assetKind", "assetType", "globalAssetId", "specificAssetIds");

    /** The endpoint attributes a synchronizer sets. */
    private static final List<String> ENDPOINT_ATTRIBUTES = List.of("interface", "protocolInformation");
    private static final List<String> PROTOCOL_ATTRIBUTES = List.of("href", "endpointProtocol",
            "endpointProtocolVersion");

    /**
     * Whether the registry's descriptor {@code current} has the attributes the synchronizer sets as in
     * {@code desired}: id, idShort, description, displayName, administration, asset kind and type, globalAssetId,
     * specificAssetIds, and the endpoints in the own URL forms below {@code serviceUrl} (interface, href, protocol and
     * its versions). Compared as JSON, ignoring nulls and empty lists; what a registry or another server adds
     * (extensions, further endpoints, further endpoint attributes such as security attributes) is not compared, so it
     * causes no {@code PUT}.
     */
    public static boolean sameShellAttributes(AssetAdministrationShellDescriptor desired,
                                              AssetAdministrationShellDescriptor current, String serviceUrl) {
        return shellAttributes(desired, serviceUrl).equals(shellAttributes(current, serviceUrl));
    }

    private static ObjectNode shellAttributes(AssetAdministrationShellDescriptor descriptor, String serviceUrl) {
        var all = json(descriptor);
        var projected = AasJson.mapper().createObjectNode();
        for (var name : SHELL_ATTRIBUTES) {
            if (all.has(name)) {
                projected.set(name, all.get(name));
            }
        }
        var endpoints = projected.putArray("endpoints");
        var own = (descriptor.getEndpoints() == null ? List.<Endpoint>of() : descriptor.getEndpoints()).stream()
                .filter(e -> isOwn(e, serviceUrl)).toList();
        for (var endpoint : own) {
            var json = json(endpoint);
            var projectedEndpoint = endpoints.addObject();
            for (var name : ENDPOINT_ATTRIBUTES) {
                if (json.has(name)) {
                    projectedEndpoint.set(name, json.get(name));
                }
            }
            if (projectedEndpoint.get("protocolInformation") instanceof ObjectNode protocol) {
                protocol.retain(PROTOCOL_ATTRIBUTES);
            }
        }
        return (ObjectNode) prune(projected);
    }

    /**
     * {@code desired} for a {@code PUT} over {@code current}: the attributes and own endpoints of {@code desired},
     * and what {@code current} has besides (endpoints of others, extensions, the submodel descriptors), so that a
     * replacement keeps what others added.
     */
    public static AssetAdministrationShellDescriptor replacing(AssetAdministrationShellDescriptor desired,
                                                               AssetAdministrationShellDescriptor current,
                                                               List<SubmodelDescriptor> currentSubmodels,
                                                               String serviceUrl) {
        var endpoints = new ArrayList<Endpoint>(desired.getEndpoints() == null ? List.of() : desired.getEndpoints());
        if (current.getEndpoints() != null) {
            current.getEndpoints().stream().filter(e -> e != null && !isOwn(e, serviceUrl)).forEach(endpoints::add);
        }
        var merged = withSubmodels(desired, currentSubmodels);
        merged.setEndpoints(endpoints);
        if (merged.getExtensions() == null || merged.getExtensions().isEmpty()) {
            merged.setExtensions(current.getExtensions());
        }
        return merged;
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
