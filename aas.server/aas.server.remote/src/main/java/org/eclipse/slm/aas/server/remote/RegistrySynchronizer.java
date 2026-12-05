package org.eclipse.slm.aas.server.remote;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.Key;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.shellregistry.AasRegistryClient;
import org.eclipse.slm.aas.clients.submodelregistry.SubmodelRegistryClient;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.endpoint.AasChangeEvent;
import org.eclipse.slm.aas.server.core.endpoint.AasChangeListener;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.ShellFilter;
import org.eclipse.slm.aas.server.core.provider.ShellProvider;
import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;
import org.eclipse.slm.aas.server.remote.internal.Descriptors;
import org.eclipse.slm.aas.server.remote.internal.RemoteErrors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Registers the shells of an {@link AasEndpoint} with their submodels as descriptors in an AAS Registry (and, if
 * set, the submodels in a Submodel Registry), so that other servers and clients find them.
 *
 * <pre>{@code
 * var sync = RegistrySynchronizer.builder(resourcesEndpoint)
 *         .aasRegistry(AasRegistryClient.builder("http://registry:8080").build())
 *         .externalBaseUrl(URI.create("https://slm.example.com/resource-management"))
 *         .build();
 * sync.registerAll();                            // listable shells, e.g. at startup
 * sync.register("Resource_" + id);               // after creating a resource
 * sync.unregister("Resource_" + id);             // after deleting it, if not deleted through the endpoint
 *
 * var handler = AasEndpointHandler.of(resourcesEndpoint, List.of(sync.changeListener()));  // writes through the
 *                                                // endpoint update the registry by themselves (Spring: automatic)
 * }</pre>
 *
 * <p><b>Descriptors.</b> A shell descriptor has the shell's id, idShort, description, display name, administration
 * and asset information, and an endpoint per form in which the endpoint serves it: {@code …/shells/{id}} (AAS
 * Repository) and {@code …/aas} (AAS Service form), each with the interface {@code AAS-<version>} of the endpoint's
 * API version. Its submodel descriptors are those of the submodels the shell references (its own references and
 * those the submodel providers contribute through {@code submodelIdsOf}) that a local provider of the endpoint serves;
 * submodels of a {@link RemoteSubmodelProvider} and references no provider handles are left out, as are submodels
 * the provider does not find. A submodel descriptor has id, idShort, semanticId, supplemental semanticIds,
 * description, display name and administration, and the endpoints {@code …/submodels/{id}} and the superpath
 * ({@code …/shells/{aasId}/submodels/{id}}, or {@code …/aas/submodels/{id}}), interface {@code SUBMODEL-<version>}.
 * The URLs are built with the external base URL ({@link Builder#externalBaseUrl}, else the endpoint's own).
 *
 * <p><b>Submodel descriptors of others are kept.</b> Other servers may add submodel descriptors to the shell's
 * descriptor (that is what {@link RemoteSubmodelProvider} reads). An update therefore reads the registered
 * descriptor and keeps every submodel descriptor that does not point below this endpoint's URL; those that do and
 * that the shell no longer has are removed. Read and write are not atomic: a descriptor another server adds in
 * between is lost until it registers again. {@link #unregister} deletes the whole shell descriptor, theirs included.
 *
 * <p><b>Providers</b> are called like on a request without caller: the {@link RequestContext} has the endpoint's API
 * version, the external base URL and the given path variables, no principal, and the bearer token of
 * {@link Builder#bearerToken} if set (for providers that call other services).
 *
 * <p><b>Writes through the endpoint</b> update the registry by themselves if the {@link #changeListener()} is
 * registered on the endpoint's handler (the Spring auto-configuration does that, see
 * {@code aas.server.registry.sync-on-change}): a shell created, replaced, changed (asset information) or deleted, or
 * whose submodel references changed, is registered again or unregistered; a submodel created, replaced, patched or
 * deleted registers again the shell it was written below and every shell this synchronizer registered with it (a
 * submodel created through {@code /submodels} also every registered shell that references it by then), which also
 * updates or deletes its descriptor in the Submodel Registry. Only submodels of local providers count; the
 * submodel descriptors of other servers are kept as always. Changes that bypass the endpoint (an application writing
 * to its own store) still need {@link #register}, {@link #unregister} or the periodic {@link #synchronize()}.
 *
 * <p>The listener only queues the change; the registry calls run on a single daemon thread of the synchronizer
 * ({@code aas-registry-change}, started with the first change, stopped after a minute without one), so a write is
 * neither slowed down nor failed by the registry. Changes of the same shell or submodel that are still queued are
 * coalesced, and the work reads the providers when it runs, so it registers the latest state. At most
 * {@link Builder#maxPendingChanges} changes wait (default {@value #DEFAULT_MAX_PENDING_CHANGES}); further ones, and
 * failing registry calls, are logged and left to the next {@link #synchronize()} (startup, retries,
 * {@code sync-interval}). {@link #close()} stops the thread and drops what is queued. A shell that the providers no
 * longer find after a change is unregistered: the providers are called without caller, so a shell that only some
 * callers see is unregistered by its next change.
 *
 * <p><b>Failures.</b> {@link #register} and {@link #unregister} throw: a registry failure as
 * {@link RemoteAccessException}, a provider failure as it is. {@link #registerAll}, {@link #synchronize} and
 * {@link #unregisterAll} log each failing shell and count it in the {@link SyncResult}; nothing is retried here (the
 * Spring auto-configuration retries). Thread-safe.
 */
public final class RegistrySynchronizer implements AutoCloseable {

    /** The default of {@link Builder#maxPendingChanges}. */
    public static final int DEFAULT_MAX_PENDING_CHANGES = 10_000;

    private static final Logger LOG = LoggerFactory.getLogger(RegistrySynchronizer.class);

    private record Registration(String shellId, Map<String, String> pathVariables) {
    }

    /** Register again or unregister a shell after a change. */
    private record ShellChange(String shellId, Map<String, String> pathVariables) {
    }

    /** Register again the shells of a changed submodel; {@code findShells}: also look for new references. */
    private record SubmodelChange(String submodelId, Map<String, String> pathVariables, boolean findShells) {
    }

    private final AasEndpoint endpoint;
    private final AasRegistryClient aasRegistry;
    private final SubmodelRegistryClient submodelRegistry;
    private final URI externalBaseUrl;
    private final Supplier<String> bearerToken;
    private final ConcurrentHashMap<Registration, Set<String>> registered = new ConcurrentHashMap<>();
    private final AasChangeListener changeListener = new ChangeListener();
    private final Executor changeExecutor;
    private final ExecutorService ownChangeExecutor;
    private final Set<Object> pendingChanges = ConcurrentHashMap.newKeySet();
    private volatile boolean closed;

    private RegistrySynchronizer(Builder builder) {
        this.endpoint = builder.endpoint;
        this.aasRegistry = builder.aasRegistry;
        this.submodelRegistry = builder.submodelRegistry;
        this.externalBaseUrl = builder.externalBaseUrl;
        this.bearerToken = builder.bearerToken;
        if (builder.changeExecutor != null) {
            this.changeExecutor = builder.changeExecutor;
            this.ownChangeExecutor = null;
        } else {
            var pool = new ThreadPoolExecutor(1, 1, 60, TimeUnit.SECONDS,
                    new LinkedBlockingQueue<>(builder.maxPendingChanges), runnable -> {
                        var thread = new Thread(runnable, "aas-registry-change");
                        thread.setDaemon(true);
                        return thread;
                    });
            pool.allowCoreThreadTimeOut(true);
            this.changeExecutor = pool;
            this.ownChangeExecutor = pool;
        }
    }

    /** Starts a synchronizer for the endpoint. */
    public static Builder builder(AasEndpoint endpoint) {
        return new Builder(Objects.requireNonNull(endpoint, "endpoint"));
    }

    /** The endpoint whose shells are registered. */
    public AasEndpoint endpoint() {
        return endpoint;
    }

    /** The application root used in the descriptors' URLs. */
    public URI externalBaseUrl() {
        return externalBaseUrl;
    }

    /**
     * The listener that updates the registry after writes through the endpoint (see the class comment); register it
     * on the endpoint's handler: {@code AasEndpointHandler.of(endpoint, List.of(sync.changeListener()))}. It ignores
     * the events of other endpoints, so it may also be given to every handler. Never throws.
     */
    public AasChangeListener changeListener() {
        return changeListener;
    }

    /**
     * Stops applying changes: the thread of the {@link #changeListener()} is stopped (waiting up to 5 s for a
     * running registry call), queued changes are dropped and later ones ignored; an executor given to
     * {@link Builder#changeExecutor} is not shut down. {@link #register}, {@link #synchronize()} and the others still
     * work. Idempotent; Spring calls it when the context closes.
     */
    @Override
    public void close() {
        closed = true;
        pendingChanges.clear();
        if (ownChangeExecutor != null && !ownChangeExecutor.isShutdown()) {
            ownChangeExecutor.shutdownNow();
            try {
                if (!ownChangeExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                    LOG.warn("The registry updates of {} did not stop within 5 s", this);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** {@link #register(String, Map)} for an endpoint without base path variables. */
    public boolean register(String shellId) {
        return register(shellId, Map.of());
    }

    /**
     * Creates or updates the descriptor of the shell (and of its submodels in the Submodel Registry, if set).
     *
     * @param pathVariables the values of the base path's variables under which the shell is served
     * @return {@code false} if no provider has the shell; a descriptor this synchronizer registered for it before is
     *         then removed
     * @throws IllegalArgumentException if a path variable is missing
     * @throws RemoteAccessException    if a registry fails
     */
    public boolean register(String shellId, Map<String, String> pathVariables) {
        Objects.requireNonNull(shellId, "shellId");
        var key = new Registration(shellId, Map.copyOf(pathVariables));
        var ctx = context(key.pathVariables());
        var shell = shellProvider(shellId).flatMap(p -> p.getShell(shellId, ctx));
        if (shell.isEmpty()) {
            if (registered.containsKey(key)) {
                unregister(shellId, key.pathVariables());
            }
            return false;
        }
        var submodels = submodelDescriptors(shell.get(), ctx);
        var descriptor = Descriptors.shell(endpoint, shell.get(), submodels, ctx);
        var ownPrefix = endpoint.serviceUrl(externalBaseUrl, key.pathVariables()) + "/";
        registry("register shell '" + shellId + "' in the AAS Registry", () -> upsert(descriptor, ownPrefix));
        var ids = new LinkedHashSet<String>();
        submodels.forEach(s -> ids.add(s.getId()));
        if (submodelRegistry != null) {
            for (var submodel : submodels) {
                registry("register submodel '" + submodel.getId() + "' in the Submodel Registry",
                        () -> submodelRegistry.upsertSubmodelDescriptor(submodel));
            }
            var previous = registered.getOrDefault(key, Set.of());
            previous.stream().filter(id -> !ids.contains(id)).forEach(this::deleteSubmodelDescriptor);
        }
        registered.put(key, Set.copyOf(ids));
        LOG.debug("Registered shell '{}' with {} submodel descriptors", shellId, ids.size());
        return true;
    }

    /** {@link #unregister(String, Map)} for an endpoint without base path variables. */
    public void unregister(String shellId) {
        unregister(shellId, Map.of());
    }

    /**
     * Deletes the shell's descriptor (with all its submodel descriptors, also those of other servers) and the
     * submodel descriptors this synchronizer registered for it in the Submodel Registry. Descriptors that do not
     * exist are ignored.
     *
     * @throws RemoteAccessException if a registry fails
     */
    public void unregister(String shellId, Map<String, String> pathVariables) {
        Objects.requireNonNull(shellId, "shellId");
        var key = new Registration(shellId, Map.copyOf(pathVariables));
        registry("unregister shell '" + shellId + "' from the AAS Registry", () -> {
            try {
                aasRegistry.deleteShellDescriptor(shellId);
            } catch (RuntimeException e) {
                if (!RemoteErrors.isNotFound(e)) {
                    throw e;
                }
            }
            return null;
        });
        var ids = registered.remove(key);
        if (ids != null && submodelRegistry != null) {
            ids.forEach(this::deleteSubmodelDescriptor);
        }
    }

    /** {@link #registerAll(Map)} for an endpoint without base path variables. */
    public SyncResult registerAll() {
        return registerAll(Map.of());
    }

    /**
     * Registers every shell the endpoint lists ({@code ShellProvider.listShells} of all its shell providers, all
     * pages) and its AAS Service shell, for these path variables. Failures are logged and counted.
     */
    public SyncResult registerAll(Map<String, String> pathVariables) {
        return registerAll(Map.copyOf(pathVariables), new HashSet<>());
    }

    private SyncResult registerAll(Map<String, String> pathVariables, Set<Registration> done) {
        var ctx = context(pathVariables);
        var ids = new LinkedHashSet<String>();
        var failed = 0;
        if (endpoint.servesShellRepository()) {
            for (var provider : endpoint.shellProviders()) {
                try {
                    ids.addAll(listAll(provider, ctx));
                } catch (RuntimeException e) {
                    failed++;
                    LOG.warn("Listing the shells of {} for the registry failed", provider, e);
                }
            }
        }
        try {
            endpoint.aasServiceShellId(ctx).ifPresent(ids::add);
        } catch (RuntimeException e) {
            failed++;
            LOG.warn("The AAS Service shell id of {} failed for {}", endpoint, pathVariables, e);
        }
        var succeeded = 0;
        for (var id : ids) {
            done.add(new Registration(id, pathVariables));
            try {
                if (register(id, pathVariables)) {
                    succeeded++;
                }
            } catch (RuntimeException e) {
                failed++;
                LOG.warn("Registering shell '{}' failed", id, e);
            }
        }
        return new SyncResult(succeeded, failed);
    }

    /**
     * Registers everything again: {@link #registerAll()} if the base path has no variables, then every other shell
     * registered before through {@link #register(String, Map)} (to repair a registry that lost its data, and to
     * remove the descriptors of shells that no longer exist). Failures are logged and counted.
     */
    public SyncResult synchronize() {
        var done = new HashSet<Registration>();
        var result = endpoint.basePath().variableNames().isEmpty() ? registerAll(Map.of(), done)
                : new SyncResult(0, 0);
        var succeeded = 0;
        var failed = 0;
        for (var registration : new ArrayList<>(registered.keySet())) {
            if (!done.add(registration)) {
                continue;
            }
            try {
                if (register(registration.shellId(), registration.pathVariables())) {
                    succeeded++;
                }
            } catch (RuntimeException e) {
                failed++;
                LOG.warn("Registering shell '{}' again failed", registration.shellId(), e);
            }
        }
        return result.plus(new SyncResult(succeeded, failed));
    }

    /** Unregisters every shell this synchronizer registered, e.g. on shutdown. Failures are logged and counted. */
    public SyncResult unregisterAll() {
        var succeeded = 0;
        var failed = 0;
        for (var registration : new ArrayList<>(registered.keySet())) {
            try {
                unregister(registration.shellId(), registration.pathVariables());
                succeeded++;
            } catch (RuntimeException e) {
                failed++;
                LOG.warn("Unregistering shell '{}' failed", registration.shellId(), e);
            }
        }
        return new SyncResult(succeeded, failed);
    }

    /** The ids of the shells currently registered by this synchronizer. */
    public Set<String> registeredShellIds() {
        var ids = new LinkedHashSet<String>();
        registered.keySet().forEach(r -> ids.add(r.shellId()));
        return Set.copyOf(ids);
    }

    private RequestContext context(Map<String, String> pathVariables) {
        return RequestContext.builder().apiVersion(endpoint.apiVersion()).externalBaseUrl(externalBaseUrl)
                .pathVariables(pathVariables).bearerToken(bearerToken == null ? null : bearerToken.get()).build();
    }

    private Optional<ShellProvider> shellProvider(String shellId) {
        return endpoint.shellProviders().stream().filter(p -> p.handles(shellId)).findFirst();
    }

    private static List<String> listAll(ShellProvider provider, RequestContext ctx) {
        var ids = new ArrayList<String>();
        var request = PageRequest.unpaged();
        var cursors = new HashSet<String>();
        while (true) {
            var page = provider.listShells(ShellFilter.none(), request, ctx);
            page.items().stream().map(AssetAdministrationShell::getId).filter(Objects::nonNull).forEach(ids::add);
            var next = page.nextCursor();
            if (next.isEmpty()) {
                return ids;
            }
            if (!cursors.add(next.get())) {
                throw new IllegalStateException(provider + " returned the cursor '" + next.get() + "' twice");
            }
            request = request.withCursor(next.get());
        }
    }

    /** The ids of the submodels the shell references: its own references and those of the local providers. */
    private Set<String> referencedIds(AssetAdministrationShell shell, RequestContext ctx) {
        var ids = new LinkedHashSet<String>();
        if (shell.getSubmodels() != null) {
            shell.getSubmodels().stream().map(RegistrySynchronizer::submodelId).flatMap(Optional::stream)
                    .forEach(ids::add);
        }
        for (var provider : endpoint.submodelProviders()) {
            if (!(provider instanceof RemoteSubmodelProvider)) {
                ids.addAll(provider.submodelIdsOf(shell.getId(), ctx));
            }
        }
        return ids;
    }

    /** The descriptors of the submodels the shell references and a local provider serves. */
    private List<SubmodelDescriptor> submodelDescriptors(AssetAdministrationShell shell, RequestContext ctx) {
        var ids = referencedIds(shell, ctx);
        var descriptors = new ArrayList<SubmodelDescriptor>();
        for (var id : ids) {
            local(id).flatMap(p -> p.getSubmodel(id, ctx))
                    .ifPresent(s -> descriptors.add(Descriptors.submodel(endpoint, s, shell.getId(), ctx)));
        }
        return descriptors;
    }

    /** The provider that serves the id, unless it is a remote one. */
    private Optional<SubmodelProvider> local(String submodelId) {
        return endpoint.submodelProviders().stream().filter(p -> p.handles(submodelId)).findFirst()
                .filter(p -> !(p instanceof RemoteSubmodelProvider));
    }

    private static Optional<String> submodelId(Reference reference) {
        if (reference == null || reference.getKeys() == null) {
            return Optional.empty();
        }
        return reference.getKeys().stream().filter(k -> k != null && k.getType() == KeyTypes.SUBMODEL)
                .map(Key::getValue).filter(Objects::nonNull).findFirst();
    }

    /** Creates the descriptor, or replaces it keeping the submodel descriptors that do not point below us. */
    private Void upsert(AssetAdministrationShellDescriptor descriptor, String ownPrefix) {
        var existing = aasRegistry.findShellDescriptor(descriptor.getId());
        if (existing.isEmpty()) {
            try {
                aasRegistry.postShellDescriptor(descriptor);
                return null;
            } catch (ConflictException e) {
                existing = aasRegistry.findShellDescriptor(descriptor.getId());
            }
        }
        var ours = new HashSet<String>();
        descriptor.getSubmodelDescriptors().forEach(s -> ours.add(s.getId()));
        var merged = new ArrayList<>(descriptor.getSubmodelDescriptors());
        existing.map(AssetAdministrationShellDescriptor::getSubmodelDescriptors).orElse(List.of()).stream()
                .filter(s -> s != null && !ours.contains(s.getId()) && !Descriptors.pointsAt(s, ownPrefix))
                .forEach(merged::add);
        descriptor.setSubmodelDescriptors(merged);
        aasRegistry.putShellDescriptor(descriptor);
        return null;
    }

    private void deleteSubmodelDescriptor(String submodelId) {
        registry("unregister submodel '" + submodelId + "' from the Submodel Registry", () -> {
            try {
                submodelRegistry.deleteSubmodelDescriptor(submodelId);
            } catch (RuntimeException e) {
                if (!RemoteErrors.isNotFound(e)) {
                    throw e;
                }
            }
            return null;
        });
    }

    private static <T> T registry(String what, Supplier<T> call) {
        try {
            return call.get();
        } catch (RuntimeException e) {
            throw new RemoteAccessException("Could not " + what + ": " + e.getMessage(), e);
        }
    }

    /** Queues the work for a change of the endpoint; never throws and never blocks. */
    private void onChange(AasChangeEvent event) {
        if (closed || event.endpoint() != endpoint) {
            return;
        }
        try {
            var pathVariables = event.context().pathVariables();
            var type = event.type();
            if (type.isSubmodelChange()) {
                enqueue(new SubmodelChange(event.submodelId().orElseThrow(), pathVariables,
                        type == AasChangeEvent.Type.SUBMODEL_CREATED && event.shellId().isEmpty()));
            }
            if (type.isShellChange() || type.isReferenceChange() || type.isSubmodelChange()) {
                event.shellId().ifPresent(id -> enqueue(new ShellChange(id, pathVariables)));
            }
        } catch (RuntimeException e) {
            LOG.warn("The registry update for {} failed; the next synchronization repairs it", event, e);
        }
    }

    /** Queues a change unless the same one is still queued; drops it (logged) if the queue is full. */
    private void enqueue(Object change) {
        if (closed || !pendingChanges.add(change)) {
            return;
        }
        try {
            changeExecutor.execute(() -> {
                pendingChanges.remove(change);
                if (!closed) {
                    apply(change);
                }
            });
        } catch (RejectedExecutionException e) {
            pendingChanges.remove(change);
            if (!closed) {
                LOG.warn("The registry update for {} was dropped (queue full); the next synchronization repairs it",
                        change);
            }
        }
    }

    private void apply(Object change) {
        try {
            switch (change) {
                case ShellChange shell -> applyShellChange(shell);
                case SubmodelChange submodel -> applySubmodelChange(submodel);
                default -> throw new IllegalStateException("Unknown change " + change);
            }
        } catch (RuntimeException e) {
            LOG.warn("The registry update for {} failed; the next synchronization repairs it", change, e);
        }
    }

    private void applyShellChange(ShellChange change) {
        if (shellProvider(change.shellId()).isEmpty()) {
            return;
        }
        var known = registered.containsKey(new Registration(change.shellId(), change.pathVariables()));
        // register() of a shell the providers do not find unregisters it if it is known; otherwise (e.g. deleted
        // before this instance registered it) the descriptor is deleted here: none of ours may point at it
        if (!register(change.shellId(), change.pathVariables()) && !known) {
            unregister(change.shellId(), change.pathVariables());
            LOG.debug("Unregistered shell '{}' after a change", change.shellId());
        }
    }

    private void applySubmodelChange(SubmodelChange change) {
        if (local(change.submodelId()).isEmpty()) {
            return;
        }
        var shells = new LinkedHashSet<String>();
        registered.forEach((registration, ids) -> {
            if (registration.pathVariables().equals(change.pathVariables()) && ids.contains(change.submodelId())) {
                shells.add(registration.shellId());
            }
        });
        if (change.findShells()) {
            var ctx = context(change.pathVariables());
            for (var registration : new ArrayList<>(registered.keySet())) {
                if (!registration.pathVariables().equals(change.pathVariables())
                        || shells.contains(registration.shellId())) {
                    continue;
                }
                try {
                    var shell = shellProvider(registration.shellId())
                            .flatMap(p -> p.getShell(registration.shellId(), ctx));
                    if (shell.isPresent() && referencedIds(shell.get(), ctx).contains(change.submodelId())) {
                        shells.add(registration.shellId());
                    }
                } catch (RuntimeException e) {
                    LOG.warn("Reading shell '{}' for the registry update of submodel '{}' failed",
                            registration.shellId(), change.submodelId(), e);
                }
            }
        }
        shells.forEach(id -> enqueue(new ShellChange(id, change.pathVariables())));
    }

    @Override
    public String toString() {
        return "RegistrySynchronizer[" + endpoint + ", externalBaseUrl=" + externalBaseUrl + "]";
    }

    /** {@link #changeListener()}: queues the work, see {@link #onChange}. */
    private final class ChangeListener implements AasChangeListener {

        @Override
        public void onChange(AasChangeEvent event) {
            RegistrySynchronizer.this.onChange(event);
        }

        @Override
        public String toString() {
            return "RegistrySynchronizer.changeListener[" + endpoint + "]";
        }
    }

    /** Builder of {@link RegistrySynchronizer}; the AAS Registry and an external base URL are required. */
    public static final class Builder {

        private final AasEndpoint endpoint;
        private AasRegistryClient aasRegistry;
        private SubmodelRegistryClient submodelRegistry;
        private URI externalBaseUrl;
        private Supplier<String> bearerToken;
        private Executor changeExecutor;
        private int maxPendingChanges = DEFAULT_MAX_PENDING_CHANGES;

        private Builder(AasEndpoint endpoint) {
            this.endpoint = endpoint;
            this.externalBaseUrl = endpoint.externalBaseUrl().orElse(null);
        }

        /** The AAS Registry for the shell descriptors (with their submodel descriptors). */
        public Builder aasRegistry(AasRegistryClient aasRegistry) {
            this.aasRegistry = Objects.requireNonNull(aasRegistry, "aasRegistry");
            return this;
        }

        /** Optional: a Submodel Registry that gets the submodel descriptors too. */
        public Builder submodelRegistry(SubmodelRegistryClient submodelRegistry) {
            this.submodelRegistry = Objects.requireNonNull(submodelRegistry, "submodelRegistry");
            return this;
        }

        /**
         * The application root as clients see it, e.g. {@code https://slm.example.com/resource-management}; default
         * the endpoint's {@code externalBaseUrl}. There is no request to derive it from, so one of the two is
         * required.
         */
        public Builder externalBaseUrl(URI externalBaseUrl) {
            Objects.requireNonNull(externalBaseUrl, "externalBaseUrl");
            if (!externalBaseUrl.isAbsolute() || externalBaseUrl.getRawQuery() != null
                    || externalBaseUrl.getRawFragment() != null) {
                throw new IllegalArgumentException("externalBaseUrl must be absolute, without query and fragment: "
                        + externalBaseUrl);
            }
            this.externalBaseUrl = externalBaseUrl;
            return this;
        }

        /** A bearer token for the providers' {@link RequestContext}, fetched for every registration. */
        public Builder bearerToken(Supplier<String> bearerToken) {
            this.bearerToken = Objects.requireNonNull(bearerToken, "bearerToken");
            return this;
        }

        /**
         * The executor that runs the registry updates of the {@link #changeListener()} instead of the synchronizer's
         * own thread, e.g. a direct executor in tests. It should run one task at a time; the synchronizer neither
         * bounds nor shuts it down.
         */
        public Builder changeExecutor(Executor changeExecutor) {
            this.changeExecutor = Objects.requireNonNull(changeExecutor, "changeExecutor");
            return this;
        }

        /**
         * How many changes may wait for the synchronizer's own thread; default
         * {@value RegistrySynchronizer#DEFAULT_MAX_PENDING_CHANGES}. Further ones are logged and dropped (the next
         * synchronization repairs them).
         *
         * @throws IllegalArgumentException if not positive
         */
        public Builder maxPendingChanges(int maxPendingChanges) {
            if (maxPendingChanges < 1) {
                throw new IllegalArgumentException("maxPendingChanges must be positive, was " + maxPendingChanges);
            }
            this.maxPendingChanges = maxPendingChanges;
            return this;
        }

        /**
         * @throws IllegalStateException if the AAS Registry or the external base URL is missing
         */
        public RegistrySynchronizer build() {
            if (aasRegistry == null) {
                throw new IllegalStateException("A RegistrySynchronizer needs an AAS Registry");
            }
            if (externalBaseUrl == null) {
                throw new IllegalStateException("A RegistrySynchronizer needs an external base URL: set it on the "
                        + "synchronizer or on the endpoint " + endpoint);
            }
            return new RegistrySynchronizer(this);
        }
    }
}
