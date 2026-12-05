package org.eclipse.slm.aas.server.remote;

import org.eclipse.digitaltwin.aas4j.v3.model.Endpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.File;
import org.eclipse.digitaltwin.aas4j.v3.model.Operation;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationRequest;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationResult;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.shellregistry.AasRegistryClient;
import org.eclipse.slm.aas.clients.submodelregistry.SubmodelRegistryClient;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelEndpoints;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceClient;
import org.eclipse.slm.aas.core.attachment.Attachment;
import org.eclipse.slm.aas.core.modifier.Modifiers;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.error.NotFoundException;
import org.eclipse.slm.aas.server.core.error.NotImplementedException;
import org.eclipse.slm.aas.server.core.provider.AttachmentProvider;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.OperationProvider;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.remote.internal.RemoteErrors;
import org.eclipse.slm.aas.server.remote.internal.TtlCache;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * Serves submodels that live on other servers as if they were local: through the superpaths of the shells that
 * reference them ({@code /shells/{aasId}/submodels/{smId}/…}, {@code /aas/submodels/{smId}/…}), on direct access
 * ({@code /submodels/{smId}/…}) with all representations, and for operations ({@code invoke}, and
 * {@code invoke-async} through the SDK's own asynchronous execution). Register it <b>after</b> the local providers:
 * by default it {@link #handles handles} every id, so it serves what no local provider claims.
 *
 * <pre>{@code
 * var remote = RemoteSubmodelProvider.builder()
 *         .aasRegistry(AasRegistryClient.builder("http://registry:8080").build())
 *         .submodelRegistry(SubmodelRegistryClient.builder("http://sm-registry:8080").build())   // optional
 *         .build();
 * AasEndpoint.builder("/resources").shells(resourceShells).submodels(deviceInfo, remote).build();
 * }</pre>
 *
 * <p><b>Which submodels.</b> {@link #submodelIdsOf} contributes the submodel descriptors that the AAS Registry holds
 * for the shell (so the shell lists them as submodel references). A submodel is found on access through the Submodel
 * Registry, if one is set, or else through the descriptors last read from the AAS Registry for its shell: without a
 * Submodel Registry, {@code /submodels/{smId}} of a remote submodel works only after one of its shells was read by
 * this instance (superpaths always work, since they read the shell first). Descriptors whose endpoint points at this
 * application (an {@code href} below {@link RequestContext#externalBaseUrl()}, i.e. what the
 * {@code RegistrySynchronizer} registers for it) are left out, so that the server never calls itself; further
 * descriptors can be left out with {@link Builder#exclude}. Remote submodels are not listed in
 * {@code GET /submodels} (they belong to their own repository) and not in {@code /serialization} without ids.
 *
 * <p><b>Access</b> uses {@link SubmodelEndpoints#forDescriptor(SubmodelDescriptor, AasClientConfig)}: the first
 * {@code SUBMODEL-*} endpoint of the descriptor, in any of the forms the client supports. Submodels are read whole
 * ({@code extent=withBlobValue}) and the SDK applies {@code level}, {@code extent} and the representations itself;
 * elements are read directly ({@code …/submodel-elements/{path}}). Nothing is cached but the descriptors.
 *
 * <p><b>Authentication.</b> By default the caller's {@link RequestContext#bearerToken() bearer token} is forwarded
 * to the remote server (no token: no authentication). {@link Builder#auth} sets fixed credentials instead, for
 * example a service account. The registries are called with the credentials of the given registry clients.
 * Descriptors are cached for all callers; they reveal ids and URLs only, the remote server decides about access.
 *
 * <p><b>Errors.</b> A remote 404 is a 404 (the submodel or element does not exist); 400, 401, 403, 409 and 501 are
 * answered with the same status and the remote message texts; other statuses and transport errors become a 500
 * ({@link RemoteAccessException}, logged with the remote URL). A failing AAS Registry does not fail the shell:
 * {@link #submodelIdsOf} then contributes the last known ids (or none) and logs a warning.
 *
 * <p><b>Capabilities.</b> Operations are passed on ({@link OperationProvider}); File attachments can be read
 * ({@link AttachmentProvider}), their upload and deletion answer 501. Writes of submodels and elements are not
 * offered (501). The provider implements {@code OperationProvider} and {@code AttachmentProvider}, so an endpoint
 * with it serves the operation and attachment routes; {@code /description} announces the Full profile only if
 * another provider of the endpoint is writable.
 */
public final class RemoteSubmodelProvider implements OperationProvider, AttachmentProvider {

    /** The default of {@link Builder#cacheTtl}: 10 seconds. */
    public static final Duration DEFAULT_CACHE_TTL = Duration.ofSeconds(10);

    private static final Logger LOG = LoggerFactory.getLogger(RemoteSubmodelProvider.class);
    private static final int MAX_CACHE_ENTRIES = 10_000;
    private static final Modifiers WHOLE = Modifiers.of(Modifiers.Extent.WITH_BLOB_VALUE);

    private final AasRegistryClient aasRegistry;
    private final SubmodelRegistryClient submodelRegistry;
    private final Predicate<String> handles;
    private final Predicate<String> shells;
    private final Predicate<SubmodelDescriptor> exclude;
    private final boolean excludeSelf;
    private final AuthRequestInterceptor auth;
    private final AasClientConfig clientConfig;
    private final TtlCache<String, List<SubmodelDescriptor>> shellDescriptors;
    private final TtlCache<String, Optional<SubmodelDescriptor>> registryDescriptors;
    private final ConcurrentHashMap<String, SubmodelDescriptor> learnt = new ConcurrentHashMap<>();

    private RemoteSubmodelProvider(Builder builder) {
        this.aasRegistry = builder.aasRegistry;
        this.submodelRegistry = builder.submodelRegistry;
        this.handles = builder.handles;
        this.shells = builder.shells;
        this.exclude = builder.exclude;
        this.excludeSelf = builder.excludeSelf;
        this.auth = builder.auth;
        this.clientConfig = builder.clientConfig;
        this.shellDescriptors = new TtlCache<>(builder.cacheTtl, builder.clock, MAX_CACHE_ENTRIES);
        this.registryDescriptors = new TtlCache<>(builder.cacheTtl, builder.clock, MAX_CACHE_ENTRIES);
    }

    public static Builder builder() {
        return new Builder();
    }

    /** Whether the provider serves the id: the {@link Builder#handles} predicate, by default every id. */
    @Override
    public boolean handles(String submodelId) {
        return handles.test(submodelId);
    }

    /**
     * The ids of the submodel descriptors that the AAS Registry holds for the shell, without those that point at
     * this application or are {@link Builder#exclude excluded}; cached for {@link Builder#cacheTtl}. A shell without
     * descriptor, or one the {@link Builder#shells} predicate refuses, has none. If the registry fails, the last
     * known ids (or none) are returned and a warning is logged.
     */
    @Override
    public List<String> submodelIdsOf(String shellId, RequestContext ctx) {
        if (aasRegistry == null || !shells.test(shellId)) {
            return List.of();
        }
        List<SubmodelDescriptor> descriptors;
        try {
            descriptors = shellDescriptors.get(shellId, () -> loadShellDescriptors(shellId));
        } catch (RuntimeException e) {
            descriptors = shellDescriptors.stale(shellId).orElse(List.of());
            LOG.warn("The AAS Registry failed for the submodel descriptors of shell '{}'; using the {} last known: {}",
                    shellId, descriptors.size(), e.toString());
        }
        return descriptors.stream().filter(d -> usable(d, ctx)).map(SubmodelDescriptor::getId)
                .filter(handles).distinct().toList();
    }

    private List<SubmodelDescriptor> loadShellDescriptors(String shellId) {
        List<SubmodelDescriptor> descriptors;
        try {
            descriptors = aasRegistry.streamAllSubmodelDescriptors(shellId)
                    .filter(d -> d != null && d.getId() != null).toList();
        } catch (RuntimeException e) {
            if (RemoteErrors.isNotFound(e)) {
                return List.of();
            }
            throw e;
        }
        if (learnt.size() + descriptors.size() > MAX_CACHE_ENTRIES) {
            learnt.clear();
        }
        descriptors.forEach(d -> learnt.put(d.getId(), d));
        return descriptors;
    }

    @Override
    public Optional<Submodel> getSubmodel(String submodelId, RequestContext ctx) {
        var descriptor = descriptor(submodelId, ctx);
        if (descriptor.isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.of(client(descriptor.get(), ctx).getSubmodel(WHOLE));
        } catch (RuntimeException e) {
            if (RemoteErrors.isNotFound(e)) {
                return Optional.empty();
            }
            throw RemoteErrors.map(what(submodelId), e);
        }
    }

    /**
     * Reads the element directly from the remote server. An idShort path that the client refuses (it allows only
     * idShorts of the specification's form) is looked up in the whole submodel instead.
     */
    @Override
    public Optional<SubmodelElement> getSubmodelElement(String submodelId, IdShortPath path, RequestContext ctx) {
        var descriptor = descriptor(submodelId, ctx);
        if (descriptor.isEmpty()) {
            return Optional.empty();
        }
        var client = client(descriptor.get(), ctx);
        try {
            return Optional.of(client.getSubmodelElement(path.toString(), WHOLE));
        } catch (IllegalArgumentException e) {
            return getSubmodel(submodelId, ctx).flatMap(path::find);
        } catch (RuntimeException e) {
            if (RemoteErrors.isNotFound(e)) {
                return Optional.empty();
            }
            throw RemoteErrors.map(what(submodelId), e);
        }
    }

    /** Invokes the operation on the remote server, synchronously (also for the SDK's {@code invoke-async}). */
    @Override
    public OperationResult invokeOperation(String submodelId, IdShortPath path, Operation operation,
                                           OperationRequest request, RequestContext ctx) {
        var client = client(requireDescriptor(submodelId, ctx), ctx);
        try {
            return client.invokeOperation(path.toString(), request);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("The idShort path '" + path + "' cannot be sent to the server of "
                    + what(submodelId), e);
        } catch (RuntimeException e) {
            throw RemoteErrors.map(what(submodelId), e);
        }
    }

    @Override
    public Optional<Attachment> getAttachment(String submodelId, IdShortPath path, File file, RequestContext ctx) {
        var client = client(requireDescriptor(submodelId, ctx), ctx);
        try {
            return Optional.of(client.getAttachment(path.toString()));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        } catch (RuntimeException e) {
            if (RemoteErrors.isNotFound(e)) {
                return Optional.empty();
            }
            throw RemoteErrors.map(what(submodelId), e);
        }
    }

    /** Not offered: answered with 501. */
    @Override
    public void putAttachment(String submodelId, IdShortPath path, File file, Attachment attachment,
                              RequestContext ctx) {
        throw readOnly(submodelId);
    }

    /** Not offered: answered with 501. */
    @Override
    public boolean deleteAttachment(String submodelId, IdShortPath path, File file, RequestContext ctx) {
        throw readOnly(submodelId);
    }

    private static NotImplementedException readOnly(String submodelId) {
        return new NotImplementedException("The remote " + what(submodelId) + " is read-only here");
    }

    private SubmodelDescriptor requireDescriptor(String submodelId, RequestContext ctx) {
        return descriptor(submodelId, ctx).orElseThrow(() ->
                new NotFoundException("Submodel '" + submodelId + "' not found"));
    }

    /** The usable descriptor of the submodel: from the Submodel Registry, else as last read from the AAS Registry. */
    private Optional<SubmodelDescriptor> descriptor(String submodelId, RequestContext ctx) {
        Optional<SubmodelDescriptor> found = Optional.empty();
        if (submodelRegistry != null) {
            try {
                found = registryDescriptors.get(submodelId, () -> findInSubmodelRegistry(submodelId));
            } catch (RuntimeException e) {
                if (!learnt.containsKey(submodelId)) {
                    throw RemoteErrors.map("the Submodel Registry", e);
                }
                LOG.warn("The Submodel Registry failed for submodel '{}'; using its descriptor from the AAS"
                        + " Registry: {}", submodelId, e.toString());
            }
        }
        if (found.isEmpty()) {
            found = Optional.ofNullable(learnt.get(submodelId));
        }
        return found.filter(d -> usable(d, ctx));
    }

    private Optional<SubmodelDescriptor> findInSubmodelRegistry(String submodelId) {
        try {
            return submodelRegistry.findSubmodelDescriptor(submodelId);
        } catch (RuntimeException e) {
            if (RemoteErrors.isNotFound(e)) {
                return Optional.empty();
            }
            throw e;
        }
    }

    /** A descriptor with an {@code href} that neither points at this application nor is excluded. */
    private boolean usable(SubmodelDescriptor descriptor, RequestContext ctx) {
        var hrefs = hrefs(descriptor);
        if (hrefs.isEmpty()) {
            return false;
        }
        if (excludeSelf) {
            var self = ctx.externalBaseUrl().toString().replaceAll("/+$", "") + "/";
            if (hrefs.stream().anyMatch(href -> href.startsWith(self))) {
                return false;
            }
        }
        return !exclude.test(descriptor);
    }

    private static List<String> hrefs(SubmodelDescriptor descriptor) {
        var endpoints = descriptor.getEndpoints() == null ? List.<Endpoint>of() : descriptor.getEndpoints();
        return endpoints.stream().filter(Objects::nonNull).map(Endpoint::getProtocolInformation)
                .filter(Objects::nonNull).map(p -> p.getHref()).filter(h -> h != null && !h.isBlank()).toList();
    }

    private SubmodelServiceClient client(SubmodelDescriptor descriptor, RequestContext ctx) {
        var credentials = auth != null ? auth
                : ctx.bearerToken().<AuthRequestInterceptor>map(BearerTokenAuthRequestInterceptor::new)
                .orElse(clientConfig == null ? null : clientConfig.auth());
        var config = clientConfig == null
                ? new AasClientConfig("http://remote", credentials, false, null, null, null, null)
                : new AasClientConfig(clientConfig.baseUrl(), credentials,
                clientConfig.disableSslCertificateValidation(), clientConfig.connectTimeout(),
                clientConfig.readTimeout(), clientConfig.apiVersion(), null);
        try {
            return SubmodelEndpoints.forDescriptor(descriptor, config);
        } catch (IllegalArgumentException e) {
            throw new RemoteAccessException("The descriptor of " + what(descriptor.getId())
                    + " has no usable submodel endpoint: " + e.getMessage(), e);
        }
    }

    private static String what(String submodelId) {
        return "submodel '" + submodelId + "'";
    }

    @Override
    public String toString() {
        return "RemoteSubmodelProvider[aasRegistry=" + (aasRegistry == null ? "none" : aasRegistry.baseUrl())
                + ", submodelRegistry=" + (submodelRegistry == null ? "none" : submodelRegistry.baseUrl()) + "]";
    }

    /** Builder of {@link RemoteSubmodelProvider}; at least one registry is required. */
    public static final class Builder {

        private AasRegistryClient aasRegistry;
        private SubmodelRegistryClient submodelRegistry;
        private Predicate<String> handles = id -> true;
        private Predicate<String> shells = id -> true;
        private Predicate<SubmodelDescriptor> exclude = d -> false;
        private boolean excludeSelf = true;
        private AuthRequestInterceptor auth;
        private AasClientConfig clientConfig;
        private Duration cacheTtl = DEFAULT_CACHE_TTL;
        private Clock clock = Clock.systemUTC();

        private Builder() {
        }

        /** The AAS Registry whose submodel descriptors of a shell the provider contributes and serves. */
        public Builder aasRegistry(AasRegistryClient aasRegistry) {
            this.aasRegistry = Objects.requireNonNull(aasRegistry, "aasRegistry");
            return this;
        }

        /** Optional: the Submodel Registry, to find a submodel by id on direct access. */
        public Builder submodelRegistry(SubmodelRegistryClient submodelRegistry) {
            this.submodelRegistry = Objects.requireNonNull(submodelRegistry, "submodelRegistry");
            return this;
        }

        /**
         * The submodel ids the provider is responsible for; default all. Must be cheap and must not throw (see
         * {@code SubmodelProvider.handles}); for example {@code id -> !id.startsWith("urn:slm:")}.
         */
        public Builder handles(Predicate<String> handles) {
            this.handles = Objects.requireNonNull(handles, "handles");
            return this;
        }

        /**
         * The shells whose submodel descriptors are looked up in the AAS Registry; default all. Restricting them
         * saves registry calls, since {@code submodelIdsOf} is called for every shell the endpoint serves.
         */
        public Builder shells(Predicate<String> shells) {
            this.shells = Objects.requireNonNull(shells, "shells");
            return this;
        }

        /** Descriptors to leave out in addition to those pointing at this application. */
        public Builder exclude(Predicate<SubmodelDescriptor> exclude) {
            this.exclude = Objects.requireNonNull(exclude, "exclude");
            return this;
        }

        /**
         * Whether descriptors with an {@code href} below the request's external base URL are left out; default
         * {@code true}. Switch it off only if this application really serves remote submodels below its own URL
         * (e.g. a gateway that routes another service below the same host and path).
         */
        public Builder excludeSelf(boolean excludeSelf) {
            this.excludeSelf = excludeSelf;
            return this;
        }

        /** Fixed credentials for the remote servers instead of the caller's bearer token. */
        public Builder auth(AuthRequestInterceptor auth) {
            this.auth = Objects.requireNonNull(auth, "auth");
            return this;
        }

        /**
         * Timeouts, SSL validation and the API version to assume when an endpoint names none, for the clients of
         * the remote servers; its base URL and profile selection are not used. Its {@code auth} is used for
         * requests without bearer token when {@link #auth} is not set.
         */
        public Builder clientConfig(AasClientConfig clientConfig) {
            this.clientConfig = Objects.requireNonNull(clientConfig, "clientConfig");
            return this;
        }

        /** How long descriptors are cached; default {@link #DEFAULT_CACHE_TTL}; {@link Duration#ZERO}: not cached. */
        public Builder cacheTtl(Duration cacheTtl) {
            Objects.requireNonNull(cacheTtl, "cacheTtl");
            if (cacheTtl.isNegative()) {
                throw new IllegalArgumentException("cacheTtl must not be negative: " + cacheTtl);
            }
            this.cacheTtl = cacheTtl;
            return this;
        }

        /** The clock of the cache; for tests. */
        public Builder clock(Clock clock) {
            this.clock = Objects.requireNonNull(clock, "clock");
            return this;
        }

        /**
         * @throws IllegalStateException if neither an AAS Registry nor a Submodel Registry is set
         */
        public RemoteSubmodelProvider build() {
            if (aasRegistry == null && submodelRegistry == null) {
                throw new IllegalStateException(
                        "A RemoteSubmodelProvider needs an AAS Registry or a Submodel Registry");
            }
            return new RemoteSubmodelProvider(this);
        }
    }
}
