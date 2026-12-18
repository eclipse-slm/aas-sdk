package org.eclipse.slm.aas.server.remote;

import feign.RequestTemplate;
import org.eclipse.digitaltwin.aas4j.v3.model.Endpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.File;
import org.eclipse.digitaltwin.aas4j.v3.model.Key;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Operation;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationRequest;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationResult;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelDescriptor;
import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.shellregistry.AasRegistryClient;
import org.eclipse.slm.aas.clients.shellrepository.AasRepositoryClient;
import org.eclipse.slm.aas.clients.submodelregistry.SubmodelRegistryClient;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelEndpoints;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceClient;
import org.eclipse.slm.aas.core.attachment.Attachment;
import org.eclipse.slm.aas.core.modifier.Modifiers;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.error.NotFoundException;
import org.eclipse.slm.aas.server.core.error.NotImplementedException;
import org.eclipse.slm.aas.server.core.provider.AttachmentProvider;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.OperationProvider;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.remote.internal.HostTrust;
import org.eclipse.slm.aas.server.remote.internal.RemoteErrors;
import org.eclipse.slm.aas.server.remote.internal.RemoteErrors.Credentials;
import org.eclipse.slm.aas.server.remote.internal.TtlCache;
import org.eclipse.slm.aas.server.remote.internal.Urls;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * Serves submodels that live on other servers as if they were local: through the superpaths of the shells that
 * reference them ({@code /shells/{aasId}/submodels/{smId}/…}, {@code /aas/submodels/{smId}/…}), on direct access
 * ({@code /submodels/{smId}/…}) with all representations, and for operations. Register it <b>after</b> the local
 * providers: by default it {@link #handles handles} every id, so it serves what no local provider claims.
 *
 * <pre>{@code
 * var remote = RemoteSubmodelProvider.builder()
 *         .aasRegistry(AasRegistryClient.builder("https://registry.example.com").build())
 *         .submodelRegistry(SubmodelRegistryClient.builder("https://sm-registry.example.com").build())  // optional
 *         .trustedHosts("*.factory.example.com", "legacy-host:8443")       // required: see "Trust" below
 *         .selfUrls(URI.create("http://resource-management:8080"))       // other names of this application
 *         .build();
 * AasEndpoint.builder("/resources").shells(resourceShells).submodels(deviceInfo, remote).build();
 * }</pre>
 *
 * <p><b>Which submodels.</b> {@link #submodelIdsOf} contributes the submodel descriptors that the AAS Registry holds
 * for the shell (so the shell lists them as submodel references), and, with {@link Builder#shellRepository}, the
 * submodels that the shell in an AAS Repository references and the Submodel Registry describes. The second source is
 * for setups that register submodels only in the Submodel Registry and reference them from a shell kept in a
 * repository, not as submodel descriptors of the shell descriptor. A submodel is found on access through the Submodel
 * Registry, if one is set, or else through the descriptors last read from the AAS Registry for its shell (kept
 * {@value #LEARNT_TTL_MINUTES} minutes): without a Submodel Registry, {@code /submodels/{smId}} of a remote submodel
 * works only after one of its shells was read by this instance (superpaths always work, since they read the shell
 * first). Left out are descriptors without usable {@code href}, descriptors that point at this application (any
 * {@code href} in one of the endpoint's own URL forms {@code …/submodels/…}, {@code …/shells/…}, {@code …/aas…} below
 * {@link RequestContext#serviceUrl()} or below a {@link Builder#selfUrls self URL} with the same service path;
 * compared normalised: scheme and host case, default ports), those whose hosts are not allowed (see Trust) and those
 * {@link Builder#exclude} names. Remote submodels are not listed in {@code GET /submodels} (they belong to their own
 * repository) and not in {@code /serialization} without ids.
 *
 * <p><b>Loops.</b> Every call to a remote server carries the header {@value #HOP_HEADER}. A request that carries it
 * is not resolved remotely: the provider contributes no ids and finds no submodel (404). So two servers that list
 * each other's submodels never call each other in a loop, and remote resolution is one hop deep. This relies on every
 * intermediary between the servers (reverse proxies, API gateways, ingress controllers, service meshes) passing the
 * header on; one that strips unknown {@code X-} headers disables the protection, so check their configuration.
 *
 * <p><b>Trust.</b> Descriptors come from registries that others write to, so their hosts are not trusted by default.
 * {@link Builder#build()} requires {@link Builder#trustedHosts}, {@link Builder#trustedHref}, {@link Builder#allowHref}
 * or {@link Builder#allowAnyHost}. A descriptor is fetched only from a trusted URL (one of a trusted host, or one
 * {@code trustedHref} accepts), a URL {@code allowHref} accepts, or any host with {@code allowAnyHost}; others are
 * skipped (not listed, not fetched; logged once per host at WARN, then at DEBUG). Credentials (the caller's token or
 * fixed credentials, see Authentication) are sent only to <i>trusted</i> URLs and only over {@code https}
 * ({@code http} with {@link Builder#allowInsecureHttp}); a URL allowed by {@code allowHref} or {@code allowAnyHost}
 * alone is called without credentials, unless {@link Builder#forwardCredentialsToAnyHost} is set.
 *
 * <p><b>Access</b> uses {@link SubmodelEndpoints#forDescriptor(SubmodelDescriptor, AasClientConfig, long, boolean)}
 * with the first allowed {@code SUBMODEL-*} endpoint of the descriptor (else the first allowed one). Redirects are not
 * followed (a redirect could lead to a host that is not allowed, with or without credentials): a remote 3xx is a 502
 * that does not name the target (logged at DEBUG). Submodels are read whole
 * ({@code extent=withBlobValue}) and the SDK applies {@code level}, {@code extent} and the representations itself;
 * elements are read directly ({@code …/submodel-elements/{path}}). Response bodies are bounded:
 * {@link Builder#maxSubmodelSize} for submodels, elements and operation results, {@link Builder#maxAttachmentSize} for
 * attachments (both default {@value #DEFAULT_MAX_SIZE_MIB} MiB, like {@code AasEndpoint}'s request body limit); a
 * larger body is refused unread (502, logged). Nothing is cached but the descriptors.
 *
 * <p><b>Authentication.</b> By default the caller's {@link RequestContext#bearerToken() bearer token} is forwarded
 * (see Trust), and callers without token are passed on without credentials. {@link Builder#serviceAuth} sets fixed
 * credentials for <i>all</i> calls instead (the caller's token is never forwarded). {@link Builder#anonymousAuth} sets
 * fixed credentials for callers <i>without</i> token only: every anonymous caller then reads with the rights of these
 * credentials, so use it only if that is intended. {@link Builder#clientConfig} carries no credentials. The registries
 * are called with the credentials of the given registry clients. Descriptors are cached for all callers; they reveal
 * ids and URLs only, the remote server decides about access.
 *
 * <p><b>Errors.</b> A remote 404 is a 404 (the submodel or element does not exist); 400, 403, 409 and 501 are
 * answered with the same status and the remote message texts. A remote 401 becomes 403 if the caller's token was
 * sent (the caller is authenticated here; the remote server refuses the token), 502 if fixed credentials were sent (a
 * configuration problem of this server, logged) or if credentials applied but were withheld from the host (not a
 * trusted host over https: the caller cannot cure that by authenticating; logged), and stays 401 if there were none.
 * A remote redirect, a remote 5xx and a transport error (unreachable, timeout) are a 502 (logged at WARN with the
 * remote URL). Remote reads are bounded by {@link Builder#maxConcurrentReads} (default 16); a read that finds no free permit
 * within {@link Builder#readQueueTimeout} is a 503. Other statuses become a 500 ({@link RemoteAccessException}, logged with the remote URL). A failing AAS
 * Registry does not fail the shell: {@link #submodelIdsOf} then contributes the last known ids (or none) and logs a
 * warning; the failure is remembered for {@link Builder#failureBackoff} (default 5 s), so a shell list does not wait
 * for one registry timeout per shell. A failing Submodel Registry falls back to the descriptor learnt from the AAS
 * Registry, else 500; it too is retried only after the back-off.
 *
 * <p><b>Capabilities.</b> Operations are passed on ({@link OperationProvider}): {@code invoke} synchronously;
 * {@code invoke-async} is the SDK's own asynchronous execution <i>around a synchronous remote {@code invoke}</i>, so a
 * remote operation that runs longer than the read timeout of {@link Builder#clientConfig} (default 60 s) fails even
 * when called asynchronously. File attachments can be read ({@link AttachmentProvider}), their upload and deletion
 * answer 501. An idShort path the client refuses (only idShorts of the specification's form are sent) is looked up in
 * the whole submodel for element reads; for attachments and operations, which have no such fallback, it is a 400.
 * Writes of submodels and elements are not offered (501). {@code /description} announces the Full profile only if
 * another provider of the endpoint is writable.
 */
public final class RemoteSubmodelProvider implements OperationProvider, AttachmentProvider {

    /** The default of {@link Builder#cacheTtl}: 10 seconds. */
    public static final Duration DEFAULT_CACHE_TTL = Duration.ofSeconds(10);

    /** The default of {@link Builder#maxConcurrentReads}: 16. */
    public static final int DEFAULT_MAX_CONCURRENT_READS = 16;

    /** The default of {@link Builder#readQueueTimeout}: 5 seconds. */
    public static final Duration DEFAULT_READ_QUEUE_TIMEOUT = Duration.ofSeconds(5);

    /** The default of {@link Builder#failureBackoff}: 5 seconds. */
    public static final Duration DEFAULT_FAILURE_BACKOFF = Duration.ofSeconds(5);

    /** The default of {@link Builder#maxSubmodelSize} and {@link Builder#maxAttachmentSize}: 16 MiB. */
    public static final long DEFAULT_MAX_SIZE = 16L * 1024 * 1024;

    /** The header every call to a remote server carries; requests with it are not resolved remotely. */
    public static final String HOP_HEADER = "X-AAS-Remote-Hop";

    static final int DEFAULT_MAX_SIZE_MIB = 16;
    static final int LEARNT_TTL_MINUTES = 10;

    private static final Logger LOG = LoggerFactory.getLogger(RemoteSubmodelProvider.class);
    private static final int MAX_CACHE_ENTRIES = 10_000;
    private static final int MAX_NEGATIVE_ENTRIES = 1_000;
    private static final int MAX_WARNED_HOSTS = 1_000;
    private static final Duration LEARNT_TTL = Duration.ofMinutes(LEARNT_TTL_MINUTES);
    private static final Modifiers WHOLE = Modifiers.of(Modifiers.Extent.WITH_BLOB_VALUE);

    /** A lookup in the Submodel Registry: the descriptor (or none), or the failure. */
    private record Lookup(Optional<SubmodelDescriptor> descriptor, RuntimeException failure) {
    }

    /** The descriptor reduced to the endpoint that is called, and its URL. */
    private record Target(SubmodelDescriptor descriptor, URI href) {
    }

    /** The interceptor of a remote call and which credentials were meant for it. */
    private record Auth(AuthRequestInterceptor interceptor, Credentials meant) {
    }

    private final AasRegistryClient aasRegistry;
    private final AasRepositoryClient shellRepository;
    private final SubmodelRegistryClient submodelRegistry;
    private final Predicate<String> handles;
    private final Predicate<String> shells;
    private final Predicate<SubmodelDescriptor> exclude;
    private final boolean excludeSelf;
    private final List<String> selfUrls;
    private final HostTrust trustedHosts;
    private final Predicate<URI> trustedHref;
    private final Predicate<URI> allowHref;
    private final boolean allowAnyHost;
    private final boolean allowInsecureHttp;
    private final boolean forwardCredentialsToAnyHost;
    private final AuthRequestInterceptor serviceAuth;
    private final AuthRequestInterceptor anonymousAuth;
    private final AasClientConfig clientConfig;
    private final long maxSubmodelSize;
    private final long maxAttachmentSize;
    private final Duration failureBackoff;
    /** Bounds the remote reads running at once; {@code null}: unbounded. */
    private final java.util.concurrent.Semaphore readPermits;
    private final Duration readQueueTimeout;
    private final TtlCache<String, List<SubmodelDescriptor>> shellDescriptors;
    private final TtlCache<String, List<String>> shellReferences;
    private final TtlCache<String, Lookup> registryFound;
    private final TtlCache<String, Lookup> registryMissing;
    private final TtlCache<String, SubmodelDescriptor> learnt;
    private final Set<String> warnedHosts = ConcurrentHashMap.newKeySet();

    private RemoteSubmodelProvider(Builder builder) {
        this.aasRegistry = builder.aasRegistry;
        this.shellRepository = builder.shellRepository;
        this.submodelRegistry = builder.submodelRegistry;
        this.handles = builder.handles;
        this.shells = builder.shells;
        this.exclude = builder.exclude;
        this.excludeSelf = builder.excludeSelf;
        this.selfUrls = builder.selfUrls.stream().map(u -> Urls.normalize(u.toString()).orElseThrow()).toList();
        this.trustedHosts = HostTrust.of(builder.trustedHosts);
        this.trustedHref = builder.trustedHref;
        this.allowHref = builder.allowHref;
        this.allowAnyHost = builder.allowAnyHost;
        this.allowInsecureHttp = builder.allowInsecureHttp;
        this.forwardCredentialsToAnyHost = builder.forwardCredentialsToAnyHost;
        this.serviceAuth = builder.serviceAuth;
        this.anonymousAuth = builder.anonymousAuth;
        this.clientConfig = builder.clientConfig;
        this.maxSubmodelSize = builder.maxSubmodelSize;
        this.maxAttachmentSize = builder.maxAttachmentSize;
        this.failureBackoff = builder.failureBackoff;
        this.readPermits = builder.maxConcurrentReads > 0
                ? new java.util.concurrent.Semaphore(builder.maxConcurrentReads, true) : null;
        this.readQueueTimeout = builder.readQueueTimeout;
        this.shellDescriptors = new TtlCache<>(builder.cacheTtl, builder.clock, MAX_CACHE_ENTRIES);
        this.shellReferences = new TtlCache<>(builder.cacheTtl, builder.clock, MAX_CACHE_ENTRIES);
        this.registryFound = new TtlCache<>(builder.cacheTtl, builder.clock, MAX_CACHE_ENTRIES);
        this.registryMissing = new TtlCache<>(builder.cacheTtl, builder.clock, MAX_NEGATIVE_ENTRIES);
        this.learnt = new TtlCache<>(LEARNT_TTL, builder.clock, MAX_CACHE_ENTRIES);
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
     * The ids of the submodel descriptors that the AAS Registry holds for the shell and, with
     * {@link Builder#shellRepository}, of the submodels the shell in the repository references and the Submodel
     * Registry describes; without those that point at this application, have no allowed host or are
     * {@link Builder#exclude excluded}; cached for {@link Builder#cacheTtl}. A shell without descriptor (or not in the
     * repository), one the {@link Builder#shells} predicate refuses, and a request that carries {@value #HOP_HEADER}
     * have none. If the AAS Registry or the repository fails, the last known ids of that source (or none) are used for
     * {@link Builder#failureBackoff} and a warning is logged; a referenced submodel whose lookup in the Submodel
     * Registry fails is left out.
     */
    @Override
    public List<String> submodelIdsOf(String shellId, RequestContext ctx) {
        if (!shells.test(shellId) || isHop(ctx)) {
            return List.of();
        }
        var ids = new ArrayList<String>();
        if (aasRegistry != null) {
            ids.addAll(registryIdsOf(shellId, ctx));
        }
        if (shellRepository != null) {
            ids.addAll(referencedIdsOf(shellId, ctx));
        }
        return ids.stream().distinct().toList();
    }

    private List<String> registryIdsOf(String shellId, RequestContext ctx) {
        var descriptors = shellDescriptors.fresh(shellId).orElseGet(() -> {
            try {
                var loaded = loadShellDescriptors(shellId);
                shellDescriptors.put(shellId, loaded);
                return loaded;
            } catch (RuntimeException e) {
                var known = shellDescriptors.stale(shellId).orElse(List.of());
                shellDescriptors.put(shellId, known, failureBackoff);
                LOG.warn("The AAS Registry failed for the submodel descriptors of shell '{}'; using the {} last known"
                        + " for {}: {}", shellId, known.size(), failureBackoff, e.toString());
                return known;
            }
        });
        return descriptors.stream().filter(d -> target(d, ctx).isPresent()).map(SubmodelDescriptor::getId)
                .filter(handles).distinct().toList();
    }

    /** The referenced submodels of the shell in the repository that the Submodel Registry describes usably. */
    private List<String> referencedIdsOf(String shellId, RequestContext ctx) {
        var referenced = shellReferences.fresh(shellId).orElseGet(() -> {
            try {
                var loaded = loadShellReferences(shellId);
                shellReferences.put(shellId, loaded);
                return loaded;
            } catch (RuntimeException e) {
                var known = shellReferences.stale(shellId).orElse(List.of());
                shellReferences.put(shellId, known, failureBackoff);
                LOG.warn("The AAS Repository failed for the submodel references of shell '{}'; using the {} last"
                        + " known for {}: {}", shellId, known.size(), failureBackoff, e.toString());
                return known;
            }
        });
        return referenced.stream().filter(handles).filter(id -> {
            var lookup = lookUp(id);
            if (lookup.failure() != null) {
                LOG.debug("Leaving out submodel '{}' of shell '{}': the Submodel Registry failed: {}", id, shellId,
                        lookup.failure().toString());
                return false;
            }
            return lookup.descriptor().flatMap(d -> target(d, ctx)).isPresent();
        }).toList();
    }

    /**
     * All submodel ids the shell references. Pages are followed until a page has no cursor or repeats one already
     * requested: some servers (BaSyx up to at least 2.0.0-milestone-17) ignore the cursor of {@code submodel-refs}
     * and answer every page with the first one and the same cursor, which the strict paging of the clients rejects.
     */
    private List<String> loadShellReferences(String shellId) {
        try {
            var shell = shellRepository.shell(shellId);
            var ids = new LinkedHashSet<String>();
            var requested = new HashSet<String>();
            var request = PageRequest.unpaged();
            while (true) {
                var page = shell.getAllSubmodelReferences(request);
                page.items().stream().map(RemoteSubmodelProvider::submodelIdOf).flatMap(Optional::stream)
                        .forEach(ids::add);
                var cursor = page.nextCursor();
                if (cursor.isEmpty() || !requested.add(cursor.get())) {
                    return List.copyOf(ids);
                }
                request = request.withCursor(cursor.get());
            }
        } catch (RuntimeException e) {
            if (RemoteErrors.isNotFound(e)) {
                return List.of();
            }
            throw e;
        }
    }

    /** The id in the last key of a submodel reference, if that key is a submodel key. */
    private static Optional<String> submodelIdOf(Reference reference) {
        if (reference == null || reference.getKeys() == null || reference.getKeys().isEmpty()) {
            return Optional.empty();
        }
        Key key = reference.getKeys().get(reference.getKeys().size() - 1);
        return key != null && key.getType() == KeyTypes.SUBMODEL && key.getValue() != null
                ? Optional.of(key.getValue()) : Optional.empty();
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
        descriptors.forEach(d -> learnt.put(d.getId(), d));
        return descriptors;
    }

    /** Runs a remote read within {@link Builder#maxConcurrentReads}; 503 if no permit is free in time. */
    private <T> T limited(String submodelId, java.util.function.Supplier<T> read) {
        if (readPermits == null) {
            return read.get();
        }
        boolean acquired;
        try {
            acquired = readPermits.tryAcquire(readQueueTimeout.toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new org.eclipse.slm.aas.server.core.error.ServiceUnavailableException(
                    "Interrupted while waiting to read " + what(submodelId));
        }
        if (!acquired) {
            LOG.warn("Too many remote reads at once; refusing to read {}", what(submodelId));
            throw new org.eclipse.slm.aas.server.core.error.ServiceUnavailableException(
                    "Too many remote reads at once; try again later");
        }
        try {
            return read.get();
        } finally {
            readPermits.release();
        }
    }

    @Override
    public Optional<Submodel> getSubmodel(String submodelId, RequestContext ctx) {
        var target = target(submodelId, ctx);
        if (target.isEmpty()) {
            return Optional.empty();
        }
        var auth = auth(target.get(), ctx);
        try {
            return Optional.of(limited(submodelId, () -> client(target.get(), auth, maxSubmodelSize).getSubmodel(WHOLE)));
        } catch (RuntimeException e) {
            if (RemoteErrors.isNotFound(e)) {
                return Optional.empty();
            }
            throw RemoteErrors.map(what(submodelId), e, auth.meant());
        }
    }

    /**
     * Reads the element directly from the remote server. An idShort path that the client refuses (it allows only
     * idShorts of the specification's form) is looked up in the whole submodel instead.
     */
    @Override
    public Optional<SubmodelElement> getSubmodelElement(String submodelId, IdShortPath path, RequestContext ctx) {
        var target = target(submodelId, ctx);
        if (target.isEmpty()) {
            return Optional.empty();
        }
        var auth = auth(target.get(), ctx);
        var client = client(target.get(), auth, maxSubmodelSize);
        try {
            return Optional.of(limited(submodelId, () -> client.getSubmodelElement(path.toString(), WHOLE)));
        } catch (IllegalArgumentException e) {
            return getSubmodel(submodelId, ctx).flatMap(path::find);
        } catch (RuntimeException e) {
            if (RemoteErrors.isNotFound(e)) {
                return Optional.empty();
            }
            throw RemoteErrors.map(what(submodelId), e, auth.meant());
        }
    }

    /**
     * Invokes the operation on the remote server, synchronously. The SDK's {@code invoke-async} runs this call on its
     * own executor, so it is bound by the read timeout of {@link Builder#clientConfig} like {@code invoke}.
     */
    @Override
    public OperationResult invokeOperation(String submodelId, IdShortPath path, Operation operation,
                                           OperationRequest request, RequestContext ctx) {
        var target = requireTarget(submodelId, ctx);
        var auth = auth(target, ctx);
        var client = client(target, auth, maxSubmodelSize);
        try {
            return client.invokeOperation(path.toString(), request);
        } catch (IllegalArgumentException e) {
            throw unsendable(path, submodelId, e);
        } catch (RuntimeException e) {
            throw RemoteErrors.map(what(submodelId), e, auth.meant());
        }
    }

    /** Reads the attachment from the remote server, at most {@link Builder#maxAttachmentSize} bytes. */
    @Override
    public Optional<Attachment> getAttachment(String submodelId, IdShortPath path, File file, RequestContext ctx) {
        var target = requireTarget(submodelId, ctx);
        var auth = auth(target, ctx);
        var client = client(target, auth, maxAttachmentSize);
        try {
            return Optional.of(limited(submodelId, () -> client.getAttachment(path.toString())));
        } catch (IllegalArgumentException e) {
            throw unsendable(path, submodelId, e);
        } catch (RuntimeException e) {
            if (RemoteErrors.isNotFound(e)) {
                return Optional.empty();
            }
            throw RemoteErrors.map(what(submodelId), e, auth.meant());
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

    private static BadRequestException unsendable(IdShortPath path, String submodelId, IllegalArgumentException e) {
        return new BadRequestException("The idShort path '" + path + "' cannot be sent to the server of "
                + what(submodelId), e);
    }

    private static NotImplementedException readOnly(String submodelId) {
        return new NotImplementedException("The remote " + what(submodelId) + " is read-only here");
    }

    private Target requireTarget(String submodelId, RequestContext ctx) {
        return target(submodelId, ctx).orElseThrow(() ->
                new NotFoundException("Submodel '" + submodelId + "' not found"));
    }

    /**
     * Where the submodel is read: the usable descriptor from the Submodel Registry, else the one last read from the
     * AAS Registry (also when the Submodel Registry's is not usable or the registry fails).
     */
    private Optional<Target> target(String submodelId, RequestContext ctx) {
        if (isHop(ctx)) {
            return Optional.empty();
        }
        Optional<Target> target = Optional.empty();
        RuntimeException failure = null;
        if (submodelRegistry != null) {
            var lookup = lookUp(submodelId);
            if (lookup.failure() != null) {
                failure = lookup.failure();
            } else {
                target = lookup.descriptor().flatMap(d -> target(d, ctx));
            }
        }
        if (target.isEmpty()) {
            target = learnt.fresh(submodelId).flatMap(d -> target(d, ctx));
            if (target.isPresent() && failure != null) {
                LOG.warn("The Submodel Registry failed for submodel '{}'; using its descriptor from the AAS"
                        + " Registry: {}", submodelId, failure.toString());
            }
        }
        if (target.isEmpty() && failure != null) {
            throw new RemoteAccessException("The Submodel Registry failed for submodel '" + submodelId + "': "
                    + failure, failure);
        }
        return target;
    }

    private Lookup lookUp(String submodelId) {
        var cached = registryFound.fresh(submodelId).or(() -> registryMissing.fresh(submodelId));
        if (cached.isPresent()) {
            return cached.get();
        }
        try {
            var lookup = new Lookup(submodelRegistry.findSubmodelDescriptor(submodelId), null);
            (lookup.descriptor().isPresent() ? registryFound : registryMissing).put(submodelId, lookup);
            return lookup;
        } catch (RuntimeException e) {
            if (RemoteErrors.isNotFound(e)) {
                var lookup = new Lookup(Optional.empty(), null);
                registryMissing.put(submodelId, lookup);
                return lookup;
            }
            var lookup = new Lookup(Optional.empty(), e);
            registryMissing.put(submodelId, lookup, failureBackoff);
            return lookup;
        }
    }

    /** The endpoint of the descriptor that is called, unless the descriptor is left out (see the class comment). */
    private Optional<Target> target(SubmodelDescriptor descriptor, RequestContext ctx) {
        var endpoints = (descriptor.getEndpoints() == null ? List.<Endpoint>of() : descriptor.getEndpoints())
                .stream().filter(e -> e != null && e.getProtocolInformation() != null
                        && e.getProtocolInformation().getHref() != null
                        && !e.getProtocolInformation().getHref().isBlank()).toList();
        if (endpoints.isEmpty() || exclude.test(descriptor)) {
            return Optional.empty();
        }
        if (excludeSelf && endpoints.stream().anyMatch(e -> isSelf(e.getProtocolInformation().getHref(), ctx))) {
            return Optional.empty();
        }
        Endpoint chosen = null;
        URI href = null;
        for (var endpoint : endpoints) {
            var uri = uri(endpoint.getProtocolInformation().getHref());
            if (uri.isEmpty() || !allowed(uri.get())) {
                continue;
            }
            var submodelInterface = endpoint.get_interface() != null
                    && endpoint.get_interface().trim().toUpperCase(Locale.ROOT).matches("^SUBMODEL(-REPOSITORY)?-\\d.*");
            if (chosen == null || submodelInterface) {
                chosen = endpoint;
                href = uri.get();
                if (submodelInterface) {
                    break;
                }
            }
        }
        if (chosen == null) {
            untrusted(descriptor, endpoints);
            return Optional.empty();
        }
        var single = new DefaultSubmodelDescriptor.Builder().id(descriptor.getId()).idShort(descriptor.getIdShort())
                .endpoints(List.of(chosen)).build();
        return Optional.of(new Target(single, href));
    }

    private static Optional<URI> uri(String href) {
        try {
            var uri = URI.create(href.trim());
            var scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            return (scheme.equals("http") || scheme.equals("https")) && uri.getHost() != null
                    ? Optional.of(uri) : Optional.empty();
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private boolean allowed(URI href) {
        return allowAnyHost || trusted(href) || (allowHref != null && allowHref.test(href));
    }

    /** Whether the URL may receive credentials: its host is a trusted host, or {@code trustedHref} accepts it. */
    private boolean trusted(URI href) {
        return trustedHosts.matches(href) || (trustedHref != null && trustedHref.test(href));
    }

    private void untrusted(SubmodelDescriptor descriptor, List<Endpoint> endpoints) {
        var hosts = endpoints.stream().map(e -> uri(e.getProtocolInformation().getHref()).map(URI::getAuthority)
                .orElse("<invalid>")).distinct().toList();
        var fresh = warnedHosts.size() < MAX_WARNED_HOSTS && hosts.stream().anyMatch(warnedHosts::add);
        if (fresh) {
            LOG.warn("Skipping the descriptor of submodel '{}': its hosts {} are not allowed (trustedHosts,"
                    + " trustedHref, allowHref, allowAnyHost); further descriptors of these hosts are logged at DEBUG",
                    descriptor.getId(), hosts);
        } else {
            LOG.debug("Skipping the descriptor of submodel '{}': its hosts {} are not allowed", descriptor.getId(),
                    hosts);
        }
    }

    /** Whether the href is one of the own URL forms of the request's endpoint, below its URL or a self URL. */
    private boolean isSelf(String href, RequestContext ctx) {
        if (Urls.isOwn(href, ctx.serviceUrl())) {
            return true;
        }
        for (var self : selfUrls) {
            if (Urls.isOwn(href, self + ctx.servicePath())) {
                return true;
            }
        }
        return false;
    }

    private static boolean isHop(RequestContext ctx) {
        return !ctx.header(HOP_HEADER).isEmpty();
    }

    /** The credentials for the call (see the class comment): only to trusted hosts, only over https. */
    private Auth auth(Target target, RequestContext ctx) {
        var href = target.href();
        var mayCarry = (forwardCredentialsToAnyHost || trusted(href))
                && ("https".equalsIgnoreCase(href.getScheme()) || allowInsecureHttp);
        if (serviceAuth != null) {
            return mayCarry ? new Auth(serviceAuth, Credentials.SERVICE) : withheld(href);
        }
        var token = ctx.bearerToken();
        if (token.isPresent()) {
            return mayCarry ? new Auth(new BearerTokenAuthRequestInterceptor(token.get()), Credentials.CALLER)
                    : withheld(href);
        }
        if (anonymousAuth != null) {
            return mayCarry ? new Auth(anonymousAuth, Credentials.SERVICE) : withheld(href);
        }
        return new Auth(null, Credentials.NONE);
    }

    private static Auth withheld(URI href) {
        LOG.debug("Not sending credentials to {}: not a trusted URL over https", href.getAuthority());
        return new Auth(null, Credentials.WITHHELD);
    }

    private SubmodelServiceClient client(Target target, Auth auth, long maxResponseSize) {
        var outgoing = new Outgoing(auth.interceptor());
        var config = clientConfig == null
                ? new AasClientConfig("http://remote", outgoing, false, null, null, null, null)
                : new AasClientConfig(clientConfig.baseUrl(), outgoing,
                clientConfig.disableSslCertificateValidation(), clientConfig.connectTimeout(),
                clientConfig.readTimeout(), clientConfig.apiVersion(), null);
        try {
            return SubmodelEndpoints.forDescriptor(target.descriptor(), config, maxResponseSize, false);
        } catch (IllegalArgumentException e) {
            throw new RemoteAccessException("The descriptor of " + what(target.descriptor().getId())
                    + " has no usable submodel endpoint: " + e.getMessage(), e);
        }
    }

    private static String what(String submodelId) {
        return "submodel '" + submodelId + "'";
    }

    @Override
    public String toString() {
        return "RemoteSubmodelProvider[aasRegistry=" + (aasRegistry == null ? "none" : aasRegistry.baseUrl())
                + ", shellRepository=" + (shellRepository == null ? "none" : shellRepository.baseUrl())
                + ", submodelRegistry=" + (submodelRegistry == null ? "none" : submodelRegistry.baseUrl()) + "]";
    }

    /** Sets {@value #HOP_HEADER} and, if any, the credentials of the call. */
    private static final class Outgoing extends AuthRequestInterceptor {

        private final AuthRequestInterceptor auth;

        Outgoing(AuthRequestInterceptor auth) {
            this.auth = auth;
        }

        @Override
        public void apply(RequestTemplate template) {
            template.header(HOP_HEADER, "1");
            if (auth != null) {
                auth.apply(template);
            }
        }

        @Override
        public String getAuthorizationHeaderValue() {
            return auth == null ? null : auth.getAuthorizationHeaderValue();
        }
    }

    /**
     * Builder of {@link RemoteSubmodelProvider}; at least one registry, and {@link #trustedHosts},
     * {@link #allowHref} or {@link #allowAnyHost}, are required.
     */
    public static final class Builder {

        private AasRegistryClient aasRegistry;
        private AasRepositoryClient shellRepository;
        private SubmodelRegistryClient submodelRegistry;
        private Predicate<String> handles = id -> true;
        private Predicate<String> shells = id -> true;
        private Predicate<SubmodelDescriptor> exclude = d -> false;
        private boolean excludeSelf = true;
        private final List<URI> selfUrls = new ArrayList<>();
        private final List<String> trustedHosts = new ArrayList<>();
        private Predicate<URI> trustedHref;
        private Predicate<URI> allowHref;
        private boolean allowAnyHost;
        private boolean allowInsecureHttp;
        private boolean forwardCredentialsToAnyHost;
        private AuthRequestInterceptor serviceAuth;
        private AuthRequestInterceptor anonymousAuth;
        private AasClientConfig clientConfig;
        private Duration cacheTtl = DEFAULT_CACHE_TTL;
        private Duration failureBackoff = DEFAULT_FAILURE_BACKOFF;
        private int maxConcurrentReads = DEFAULT_MAX_CONCURRENT_READS;
        private Duration readQueueTimeout = DEFAULT_READ_QUEUE_TIMEOUT;
        private long maxSubmodelSize = DEFAULT_MAX_SIZE;
        private long maxAttachmentSize = DEFAULT_MAX_SIZE;
        private Clock clock = Clock.systemUTC();

        private Builder() {
        }

        /** The AAS Registry whose submodel descriptors of a shell the provider contributes and serves. */
        public Builder aasRegistry(AasRegistryClient aasRegistry) {
            this.aasRegistry = Objects.requireNonNull(aasRegistry, "aasRegistry");
            return this;
        }

        /**
         * Optional: an AAS Repository whose shells reference submodels that are described in the Submodel Registry
         * but not as submodel descriptors of the shell descriptor; their ids are contributed to the shell as well.
         * Needs {@link #submodelRegistry}, since a reference carries no endpoint.
         */
        public Builder shellRepository(AasRepositoryClient shellRepository) {
            this.shellRepository = Objects.requireNonNull(shellRepository, "shellRepository");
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
         * The shells whose submodel descriptors are looked up in the AAS Registry (and whose references are read
         * from the {@link #shellRepository}); default all. Restricting them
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
         * Whether descriptors with an {@code href} in one of the endpoint's own URL forms (below the request's
         * service URL or a {@link #selfUrls self URL}) are left out; default {@code true}. Switch it off only if this
         * application really serves remote submodels below its own URLs (e.g. a gateway that routes another service
         * below the same host and path).
         */
        public Builder excludeSelf(boolean excludeSelf) {
            this.excludeSelf = excludeSelf;
            return this;
        }

        /**
         * Further application roots (as in {@code RegistrySynchronizer.Builder.externalBaseUrl}) under which this
         * application is reachable, e.g. its internal service name; descriptors in the endpoint's own URL forms below
         * them are left out like those below the request's {@link RequestContext#externalBaseUrl()}. Pass the
         * synchronizer's {@code externalBaseUrl()} if the requests may arrive under another name than registered.
         *
         * @throws IllegalArgumentException if a URL is not an absolute http(s) URL
         */
        public Builder selfUrls(URI... selfUrls) {
            for (var url : selfUrls) {
                if (Urls.normalize(Objects.requireNonNull(url, "selfUrl").toString()).isEmpty()) {
                    throw new IllegalArgumentException("Not an absolute http(s) URL: " + url);
                }
                this.selfUrls.add(url);
            }
            return this;
        }

        /**
         * Hosts whose descriptors are fetched and that may receive credentials (over https): {@code host},
         * {@code host:port}, or {@code *.domain[:port]} for any subdomain; compared in lower case, a pattern without
         * port matches every port.
         *
         * @throws IllegalArgumentException if a pattern is not a host or host:port
         */
        public Builder trustedHosts(String... hosts) {
            var patterns = List.of(hosts);
            HostTrust.of(patterns);
            this.trustedHosts.addAll(patterns);
            return this;
        }

        /**
         * Further descriptor URLs that are trusted like the URLs of {@link #trustedHosts trusted hosts}: fetched, and
         * with credentials over https (or with {@link #allowInsecureHttp}). For trust that a list of hosts cannot
         * express, e.g. the hosts of devices known to the application. The predicate is called for every remote
         * call, so it should be fast (cache lookups that are not).
         */
        public Builder trustedHref(Predicate<URI> trustedHref) {
            this.trustedHref = Objects.requireNonNull(trustedHref, "trustedHref");
            return this;
        }

        /**
         * Further descriptor URLs that may be fetched, <i>without</i> credentials (unless their host is also a
         * {@link #trustedHosts trusted host} or {@link #forwardCredentialsToAnyHost} is set).
         */
        public Builder allowHref(Predicate<URI> allowHref) {
            this.allowHref = Objects.requireNonNull(allowHref, "allowHref");
            return this;
        }

        /**
         * Fetches descriptors from any host, <i>without</i> credentials except to {@link #trustedHosts trusted
         * hosts} (or to all with {@link #forwardCredentialsToAnyHost}). Use it only with registries whose writers you
         * trust: a descriptor can name any URL, including internal ones (SSRF).
         */
        public Builder allowAnyHost() {
            this.allowAnyHost = true;
            return this;
        }

        /** Sends credentials to trusted hosts also over plain {@code http}; default only over {@code https}. */
        public Builder allowInsecureHttp() {
            this.allowInsecureHttp = true;
            return this;
        }

        /**
         * Sends credentials (the caller's token or fixed credentials) to every host that may be fetched, not only to
         * {@link #trustedHosts trusted hosts}; still only over https unless {@link #allowInsecureHttp}. Anyone who can
         * write to the registries can then receive them.
         */
        public Builder forwardCredentialsToAnyHost() {
            this.forwardCredentialsToAnyHost = true;
            return this;
        }

        /**
         * Fixed credentials for <i>all</i> calls to the remote servers, e.g. a service account; the caller's token is
         * never forwarded. A remote 401 then becomes 502. Excludes {@link #anonymousAuth}.
         */
        public Builder serviceAuth(AuthRequestInterceptor serviceAuth) {
            this.serviceAuth = Objects.requireNonNull(serviceAuth, "serviceAuth");
            return this;
        }

        /**
         * Fixed credentials for calls on behalf of callers <i>without</i> bearer token (callers with one have it
         * forwarded). Every anonymous caller then reads with the rights of these credentials: use it only if that is
         * intended. A remote 401 on such a call becomes 502. Excludes {@link #serviceAuth}.
         */
        public Builder anonymousAuth(AuthRequestInterceptor anonymousAuth) {
            this.anonymousAuth = Objects.requireNonNull(anonymousAuth, "anonymousAuth");
            return this;
        }

        /**
         * Timeouts, SSL validation and the API version to assume when an endpoint names none, for the clients of
         * the remote servers; its base URL and profile selection are not used. It must not carry credentials: use
         * {@link #serviceAuth} or {@link #anonymousAuth}.
         *
         * @throws IllegalArgumentException if it has an {@code auth}
         */
        public Builder clientConfig(AasClientConfig clientConfig) {
            Objects.requireNonNull(clientConfig, "clientConfig");
            if (clientConfig.auth() != null) {
                throw new IllegalArgumentException("The clientConfig of a RemoteSubmodelProvider must not carry auth;"
                        + " use serviceAuth(...) or anonymousAuth(...)");
            }
            this.clientConfig = clientConfig;
            return this;
        }

        /** How long descriptors are cached; default {@link #DEFAULT_CACHE_TTL}; {@link Duration#ZERO}: not cached. */
        public Builder cacheTtl(Duration cacheTtl) {
            this.cacheTtl = nonNegative(cacheTtl, "cacheTtl");
            return this;
        }

        /**
         * How long a registry failure is remembered (the last known descriptors, or the failure, are used without
         * asking the registry again); default {@link #DEFAULT_FAILURE_BACKOFF}; {@link Duration#ZERO}: ask every time.
         */
        public Builder failureBackoff(Duration failureBackoff) {
            this.failureBackoff = nonNegative(failureBackoff, "failureBackoff");
            return this;
        }

        /**
         * How many remote reads (submodel, element, attachment) run at once; default
         * {@link #DEFAULT_MAX_CONCURRENT_READS}; 0: unbounded. Each read may hold a body of up to
         * {@link #maxSubmodelSize} in memory, so the limit bounds the memory a burst of slow or large remote
         * submodels can take. A read that finds all permits taken waits up to {@link #readQueueTimeout}, then
         * fails with 503.
         */
        public Builder maxConcurrentReads(int maxConcurrentReads) {
            if (maxConcurrentReads < 0) {
                throw new IllegalArgumentException("maxConcurrentReads must not be negative: " + maxConcurrentReads);
            }
            this.maxConcurrentReads = maxConcurrentReads;
            return this;
        }

        /** How long a read waits for a free permit of {@link #maxConcurrentReads}; default
         * {@link #DEFAULT_READ_QUEUE_TIMEOUT}; {@link Duration#ZERO}: fail at once. */
        public Builder readQueueTimeout(Duration readQueueTimeout) {
            this.readQueueTimeout = nonNegative(readQueueTimeout, "readQueueTimeout");
            return this;
        }

        /** The largest body of a remote submodel, element or operation result; default {@link #DEFAULT_MAX_SIZE}. */
        public Builder maxSubmodelSize(long bytes) {
            this.maxSubmodelSize = positive(bytes, "maxSubmodelSize");
            return this;
        }

        /** The largest remote attachment; default {@link #DEFAULT_MAX_SIZE}. */
        public Builder maxAttachmentSize(long bytes) {
            this.maxAttachmentSize = positive(bytes, "maxAttachmentSize");
            return this;
        }

        /** The clock of the caches; for tests of this package. */
        Builder clock(Clock clock) {
            this.clock = Objects.requireNonNull(clock, "clock");
            return this;
        }

        private static Duration nonNegative(Duration duration, String name) {
            Objects.requireNonNull(duration, name);
            if (duration.isNegative()) {
                throw new IllegalArgumentException(name + " must not be negative: " + duration);
            }
            return duration;
        }

        private static long positive(long bytes, String name) {
            if (bytes < 1) {
                throw new IllegalArgumentException(name + " must be positive, was " + bytes);
            }
            return bytes;
        }

        /**
         * @throws IllegalStateException if neither an AAS Registry nor a Submodel Registry is set, if none of
         *                               {@link #trustedHosts}, {@link #allowHref} and {@link #allowAnyHost} is set,
         *                               or if both {@link #serviceAuth} and {@link #anonymousAuth} are set
         */
        public RemoteSubmodelProvider build() {
            if (aasRegistry == null && submodelRegistry == null) {
                throw new IllegalStateException(
                        "A RemoteSubmodelProvider needs an AAS Registry or a Submodel Registry");
            }
            if (shellRepository != null && submodelRegistry == null) {
                throw new IllegalStateException("A RemoteSubmodelProvider with a shellRepository needs a Submodel"
                        + " Registry to find the endpoints of the referenced submodels");
            }
            if (trustedHosts.isEmpty() && trustedHref == null && allowHref == null && !allowAnyHost) {
                throw new IllegalStateException("A RemoteSubmodelProvider needs to know which hosts it may call:"
                        + " set trustedHosts(...), trustedHref(...), allowHref(...) or allowAnyHost()");
            }
            if (serviceAuth != null && anonymousAuth != null) {
                throw new IllegalStateException("serviceAuth and anonymousAuth exclude each other");
            }
            return new RemoteSubmodelProvider(this);
        }
    }
}
