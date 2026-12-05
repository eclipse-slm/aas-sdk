package org.eclipse.slm.aas.server.remote;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.Key;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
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
import org.eclipse.slm.aas.server.core.provider.SubmodelFilter;
import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;
import org.eclipse.slm.aas.server.remote.internal.Descriptors;
import org.eclipse.slm.aas.server.remote.internal.Descriptors.InterfaceNames;
import org.eclipse.slm.aas.server.remote.internal.RemoteErrors;
import org.eclipse.slm.aas.server.remote.internal.Urls;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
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
import java.util.concurrent.locks.ReentrantLock;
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
 * sync.registerSubmodel(foreignShellId, smId);   // a submodel of this endpoint below another server's shell
 *
 * var handler = AasEndpointHandler.of(resourcesEndpoint, List.of(sync.changeListener()));  // writes through the
 *                                                // endpoint update the registry by themselves (Spring: automatic)
 * }</pre>
 *
 * <p><b>Descriptors.</b> A shell descriptor has the shell's id, idShort, description, display name, administration
 * and asset information, and an endpoint per form in which the endpoint serves it: {@code …/shells/{id}} (AAS
 * Repository) and {@code …/aas} (AAS Service form), each with the interface {@code AAS-<version>} of the endpoint's
 * API version (or the name set with {@link Builder#interfaceNames}). Its submodel descriptors are those of the
 * submodels the shell references (its own references and those the submodel providers contribute through
 * {@code submodelIdsOf}) that a local provider of the endpoint serves; submodels of a {@link RemoteSubmodelProvider}
 * and references no provider handles are left out, as are submodels the provider does not find. A submodel
 * descriptor has id, idShort, semanticId, supplemental semanticIds, description, display name and administration, and
 * the endpoints {@code …/submodels/{id}} and the superpath ({@code …/shells/{aasId}/submodels/{id}}, or
 * {@code …/aas/submodels/{id}}), interface {@code SUBMODEL-<version>}. The URLs are built with the external base URL
 * ({@link Builder#externalBaseUrl}, else the endpoint's own). URLs longer than 2048 characters are left out (logged);
 * a descriptor left without endpoint is not registered.
 *
 * <p><b>Submodel descriptors of others are kept.</b> Other servers may add submodel descriptors to the shell's
 * descriptor (that is what {@link RemoteSubmodelProvider} reads). The synchronizer therefore manages its own submodel
 * descriptors one by one through the registry's sub-resources ({@code …/shell-descriptors/{id}/submodel-descriptors}):
 * it adds or replaces those that changed and deletes those in one of this endpoint's own URL forms
 * ({@code <service URL>/submodels/…}, {@code /shells/…}, {@code /aas…}) that the shell no longer has. The shell
 * descriptor itself is created ({@code POST}) when absent and replaced ({@code PUT}, with the submodel descriptors it
 * has then) only when its own attributes changed; only in that rare case can a submodel descriptor another server
 * adds at the same moment be lost (until it registers again). Calls for the same shell are serialized within this
 * instance (change thread, synchronization, direct calls). {@link #unregister} deletes the whole shell descriptor,
 * theirs included.
 *
 * <p><b>Submodels of foreign shells.</b> An endpoint that serves submodels of shells registered by another server
 * adds them with {@link #registerSubmodel(String, String, Map)} below that shell's descriptor (and to the Submodel
 * Registry); {@link #registerSubmodels(Map)} registers every listable submodel of the endpoint in the Submodel
 * Registry alone. Both are repeated by {@link #synchronize()}.
 *
 * <p><b>Providers</b> are called like on a request without caller: the {@link RequestContext} has the endpoint's API
 * version, the external base URL, service path and the given path variables, no principal, and the bearer token of
 * {@link Builder#bearerToken} if set (for providers that call other services).
 *
 * <p><b>Writes through the endpoint</b> update the registry by themselves if the {@link #changeListener()} is
 * registered on the endpoint's handler (the Spring auto-configuration does that, see
 * {@code aas.server.registry.sync-on-change}): a shell created, replaced, changed (asset information) or whose
 * submodel references changed is registered again; a shell deleted is unregistered; a submodel created, replaced,
 * patched or deleted registers again the shell it was written below and every shell this synchronizer registered with
 * it (a submodel created through {@code /submodels} also every registered shell that references it by then), and of
 * a deleted submodel the Submodel Registry descriptor is removed if it is in one of this endpoint's own URL forms
 * (also when this instance did not register it, e.g. after a restart). Only submodels of local providers count; the
 * submodel descriptors of other servers are kept as always. Changes that bypass the endpoint (an application writing
 * to its own store) still need {@link #register}, {@link #unregister} or the periodic {@link #synchronize()}.
 *
 * <p>The listener only queues the change; the registry calls run on a single daemon thread of the synchronizer
 * ({@code aas-registry-change}, started with the first change, stopped after a minute without one), so a write is
 * neither slowed down nor failed by the registry. Changes of the same shell or submodel that are still queued are
 * coalesced, and the work reads the providers when it runs, so it registers the latest state. At most
 * {@link Builder#maxPendingChanges} changes wait (default {@value #DEFAULT_MAX_PENDING_CHANGES}); further ones, and
 * failing registry calls, are logged and left to the next {@link #synchronize()} (startup, retries,
 * {@code sync-interval}). {@link #close()} stops the thread and drops what is queued. The providers are called without
 * caller, so after a change other than a deletion a shell they do not find (e.g. one only some callers see) is left
 * as it is in the registry; only {@code SHELL_DELETED} unregisters.
 *
 * <p><b>Failures.</b> {@link #register} and {@link #unregister} throw: a registry failure as
 * {@link RemoteAccessException}, a provider failure as it is. {@link #registerAll}, {@link #synchronize} and
 * {@link #unregisterAll} log each failing shell and count it in the {@link SyncResult} (permanent 4xx rejections of
 * the registry separately); nothing is retried here (the Spring auto-configuration retries). Thread-safe.
 */
public final class RegistrySynchronizer implements AutoCloseable {

    /** The default of {@link Builder#maxPendingChanges}. */
    public static final int DEFAULT_MAX_PENDING_CHANGES = 10_000;

    private static final Logger LOG = LoggerFactory.getLogger(RegistrySynchronizer.class);
    private static final int LOCK_STRIPES = 64;

    private record Registration(String shellId, Map<String, String> pathVariables) {
    }

    /** Register again (or, if {@code deleted}, unregister) a shell after a change. */
    private record ShellChange(String shellId, Map<String, String> pathVariables, boolean deleted) {
    }

    /** Register again the shells of a changed submodel; {@code findShells}: also look for new references. */
    private record SubmodelChange(String submodelId, Map<String, String> pathVariables, boolean findShells,
                                  boolean deleted) {
    }

    /** Counts the outcomes of a run. */
    private static final class Tally {
        int succeeded;
        int failed;
        int rejected;

        void fail(RuntimeException e, String message, Object... args) {
            var params = java.util.Arrays.copyOf(args, args.length + 1);
            params[args.length] = e;
            if (RemoteErrors.isPermanent(e)) {
                rejected++;
                LOG.warn(message + " (rejected by the registry; not retried)", params);
            } else {
                failed++;
                LOG.warn(message, params);
            }
        }

        SyncResult result() {
            return new SyncResult(succeeded, failed, rejected);
        }
    }

    private final AasEndpoint endpoint;
    private final AasRegistryClient aasRegistry;
    private final SubmodelRegistryClient submodelRegistry;
    private final URI externalBaseUrl;
    private final Supplier<String> bearerToken;
    private final InterfaceNames interfaceNames;
    private final boolean removeStaleDescriptors;
    private final ConcurrentHashMap<Registration, Set<String>> registered = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Registration, Set<String>> foreignSubmodels = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Map<String, String>, Set<String>> standaloneSubmodels = new ConcurrentHashMap<>();
    private final ReentrantLock[] locks = new ReentrantLock[LOCK_STRIPES];
    private final AasChangeListener changeListener = new ChangeListener();
    private final Executor givenChangeExecutor;
    private final int maxPendingChanges;
    private ExecutorService ownChangeExecutor;
    private final Set<Object> pendingChanges = ConcurrentHashMap.newKeySet();
    private volatile boolean closed;

    private RegistrySynchronizer(Builder builder) {
        this.endpoint = builder.endpoint;
        this.aasRegistry = builder.aasRegistry;
        this.submodelRegistry = builder.submodelRegistry;
        this.externalBaseUrl = builder.externalBaseUrl;
        this.bearerToken = builder.bearerToken;
        this.interfaceNames = builder.interfaceNames != null ? builder.interfaceNames
                : InterfaceNames.of(endpoint.apiVersion());
        this.removeStaleDescriptors = builder.removeStaleDescriptors;
        this.givenChangeExecutor = builder.changeExecutor;
        this.maxPendingChanges = builder.maxPendingChanges;
        for (int i = 0; i < locks.length; i++) {
            locks[i] = new ReentrantLock();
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

    /**
     * The application root used in the descriptors' URLs; also a candidate for
     * {@code RemoteSubmodelProvider.Builder.selfUrls}.
     */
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
     * running registry call), queued changes are dropped and later ones ignored until {@link #reopen()}; an executor
     * given to {@link Builder#changeExecutor} is not shut down. {@link #register}, {@link #synchronize()} and the
     * others still work. Idempotent; Spring calls it when the context closes.
     */
    @Override
    public void close() {
        ExecutorService running;
        synchronized (this) {
            closed = true;
            pendingChanges.clear();
            running = ownChangeExecutor;
            ownChangeExecutor = null;
        }
        if (running != null) {
            running.shutdownNow();
            try {
                if (!running.awaitTermination(5, TimeUnit.SECONDS)) {
                    LOG.warn("The registry updates of {} did not stop within 5 s", this);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * Applies changes again after {@link #close()} (a new thread is started with the next change); the Spring
     * lifecycle calls it when a stopped context is started again. Idempotent.
     */
    public synchronized void reopen() {
        closed = false;
    }

    /** {@link #register(String, Map)} for an endpoint without base path variables. */
    public boolean register(String shellId) {
        return register(shellId, Map.of());
    }

    /**
     * Creates or updates the descriptor of the shell (and of its submodels in the Submodel Registry, if set).
     *
     * @param pathVariables the values of the base path's variables under which the shell is served
     * @return {@code false} if no provider has the shell (a descriptor this synchronizer registered for it before is
     *         then removed) or the endpoint serves it under no URL that fits a descriptor
     * @throws IllegalArgumentException if a path variable is missing
     * @throws RemoteAccessException    if a registry fails
     */
    public boolean register(String shellId, Map<String, String> pathVariables) {
        Objects.requireNonNull(shellId, "shellId");
        var key = new Registration(shellId, Map.copyOf(pathVariables));
        return locked(shellId, () -> registerLocked(key, true));
    }

    private boolean registerLocked(Registration key, boolean unregisterIfMissing) {
        var ctx = context(key.pathVariables());
        var shell = shellProvider(key.shellId()).flatMap(p -> p.getShell(key.shellId(), ctx));
        if (shell.isEmpty()) {
            if (unregisterIfMissing && registered.containsKey(key)) {
                unregisterLocked(key);
            }
            return false;
        }
        var submodels = submodelDescriptors(shell.get(), ctx);
        var descriptor = Descriptors.shell(endpoint, shell.get(), List.of(), ctx, interfaceNames);
        if (descriptor.isEmpty()) {
            return false;
        }
        var service = serviceUrl(key.pathVariables());
        registry("register shell '" + key.shellId() + "' in the AAS Registry",
                () -> upsert(descriptor.get(), submodels, service));
        var ids = new LinkedHashSet<String>();
        submodels.forEach(s -> ids.add(s.getId()));
        if (submodelRegistry != null) {
            for (var submodel : submodels) {
                registry("register submodel '" + submodel.getId() + "' in the Submodel Registry",
                        () -> submodelRegistry.upsertSubmodelDescriptor(submodel));
            }
        }
        var previous = registered.put(key, Set.copyOf(ids));
        if (submodelRegistry != null && previous != null) {
            previous.stream().filter(id -> !ids.contains(id) && !stillRegistered(id)).forEach(this::deleteFromSubmodelRegistry);
        }
        LOG.debug("Registered shell '{}' with {} submodel descriptors", key.shellId(), ids.size());
        return true;
    }

    /** {@link #unregister(String, Map)} for an endpoint without base path variables. */
    public void unregister(String shellId) {
        unregister(shellId, Map.of());
    }

    /**
     * Deletes the shell's descriptor (with all its submodel descriptors, also those of other servers) and the
     * submodel descriptors this synchronizer registered for it in the Submodel Registry (unless another shell it
     * registered still has them). Descriptors that do not exist are ignored.
     *
     * @throws RemoteAccessException if a registry fails
     */
    public void unregister(String shellId, Map<String, String> pathVariables) {
        Objects.requireNonNull(shellId, "shellId");
        var key = new Registration(shellId, Map.copyOf(pathVariables));
        locked(shellId, () -> {
            unregisterLocked(key);
            return null;
        });
    }

    private void unregisterLocked(Registration key) {
        registry("unregister shell '" + key.shellId() + "' from the AAS Registry", () -> {
            ignoreNotFound(() -> aasRegistry.deleteShellDescriptor(key.shellId()));
            return null;
        });
        var ids = registered.remove(key);
        if (ids != null && submodelRegistry != null) {
            ids.stream().filter(id -> !stillRegistered(id)).forEach(this::deleteFromSubmodelRegistry);
        }
    }

    /** {@link #registerSubmodel(String, String, Map)} for an endpoint without base path variables. */
    public boolean registerSubmodel(String aasId, String submodelId) {
        return registerSubmodel(aasId, submodelId, Map.of());
    }

    /**
     * Adds the descriptor of a submodel this endpoint serves to the descriptor of a shell another server registers
     * (through the registry's sub-resource {@code …/shell-descriptors/{aasId}/submodel-descriptors}; the shell's other
     * submodel descriptors are untouched), and to the Submodel Registry if set. The descriptor's endpoint is
     * {@code …/submodels/{id}}. Remembered, so that {@link #synchronize()} repeats it.
     *
     * @return {@code false} if no local provider has the submodel (a descriptor registered for it before is then
     *         removed)
     * @throws IllegalArgumentException if a path variable is missing
     * @throws RemoteAccessException    if a registry fails, also if the shell has no descriptor (yet)
     */
    public boolean registerSubmodel(String aasId, String submodelId, Map<String, String> pathVariables) {
        Objects.requireNonNull(aasId, "aasId");
        Objects.requireNonNull(submodelId, "submodelId");
        var key = new Registration(aasId, Map.copyOf(pathVariables));
        return locked(aasId, () -> {
            var ctx = context(key.pathVariables());
            var submodel = local(submodelId).flatMap(p -> p.getSubmodel(submodelId, ctx));
            var tracked = foreignSubmodels.getOrDefault(key, Set.of()).contains(submodelId);
            if (submodel.isEmpty()) {
                if (tracked) {
                    unregisterSubmodelLocked(key, submodelId);
                }
                return false;
            }
            var descriptor = Descriptors.submodel(endpoint, submodel.get(), null, ctx, interfaceNames);
            if (descriptor.isEmpty()) {
                return false;
            }
            registry("register submodel '" + submodelId + "' below shell '" + aasId + "' in the AAS Registry",
                    () -> aasRegistry.upsertSubmodelDescriptor(aasId, descriptor.get()));
            if (submodelRegistry != null) {
                registry("register submodel '" + submodelId + "' in the Submodel Registry",
                        () -> submodelRegistry.upsertSubmodelDescriptor(descriptor.get()));
            }
            foreignSubmodels.computeIfAbsent(key, k -> ConcurrentHashMap.newKeySet()).add(submodelId);
            return true;
        });
    }

    /** {@link #unregisterSubmodel(String, String, Map)} for an endpoint without base path variables. */
    public void unregisterSubmodel(String aasId, String submodelId) {
        unregisterSubmodel(aasId, submodelId, Map.of());
    }

    /**
     * Removes the submodel's descriptor from the shell's descriptor (sub-resource) and from the Submodel Registry
     * (unless a shell of this synchronizer still has it). Descriptors that do not exist are ignored.
     *
     * @throws RemoteAccessException if a registry fails
     */
    public void unregisterSubmodel(String aasId, String submodelId, Map<String, String> pathVariables) {
        Objects.requireNonNull(aasId, "aasId");
        Objects.requireNonNull(submodelId, "submodelId");
        var key = new Registration(aasId, Map.copyOf(pathVariables));
        locked(aasId, () -> {
            unregisterSubmodelLocked(key, submodelId);
            return null;
        });
    }

    private void unregisterSubmodelLocked(Registration key, String submodelId) {
        registry("unregister submodel '" + submodelId + "' below shell '" + key.shellId() + "' from the AAS Registry",
                () -> {
                    ignoreNotFound(() -> aasRegistry.deleteSubmodelDescriptor(key.shellId(), submodelId));
                    return null;
                });
        foreignSubmodels.computeIfPresent(key, (k, ids) -> {
            ids.remove(submodelId);
            return ids.isEmpty() ? null : ids;
        });
        if (submodelRegistry != null && !stillRegistered(submodelId)) {
            deleteFromSubmodelRegistry(submodelId);
        }
    }

    /** {@link #registerSubmodels(Map)} for an endpoint without base path variables. */
    public SyncResult registerSubmodels() {
        return registerSubmodels(Map.of());
    }

    /**
     * Registers every submodel the local providers list ({@code SubmodelProvider.listSubmodels}, all pages) in the
     * Submodel Registry, with the endpoint {@code …/submodels/{id}}, for endpoints whose submodels belong to no shell
     * of theirs. Remembered, so that {@link #synchronize()} repeats it; descriptors registered by an earlier run whose
     * submodels are no longer listed are removed. Failures are logged and counted.
     *
     * @throws IllegalStateException if no Submodel Registry is set
     */
    public SyncResult registerSubmodels(Map<String, String> pathVariables) {
        if (submodelRegistry == null) {
            throw new IllegalStateException("registerSubmodels needs a Submodel Registry");
        }
        var vars = Map.copyOf(pathVariables);
        var ctx = context(vars);
        var tally = new Tally();
        var ids = new LinkedHashSet<String>();
        var listed = true;
        for (var provider : endpoint.submodelProviders()) {
            if (provider instanceof RemoteSubmodelProvider) {
                continue;
            }
            List<Submodel> submodels;
            try {
                submodels = listAll(provider, ctx);
            } catch (RuntimeException e) {
                listed = false;
                tally.fail(e, "Listing the submodels of {} for the registry failed", provider);
                continue;
            }
            for (var submodel : submodels) {
                if (submodel.getId() == null || !local(submodel.getId()).filter(provider::equals).isPresent()) {
                    continue;
                }
                ids.add(submodel.getId());
                try {
                    var descriptor = Descriptors.submodel(endpoint, submodel, null, ctx, interfaceNames);
                    if (descriptor.isPresent()) {
                        registry("register submodel '" + submodel.getId() + "' in the Submodel Registry",
                                () -> submodelRegistry.upsertSubmodelDescriptor(descriptor.get()));
                        tally.succeeded++;
                    }
                } catch (RuntimeException e) {
                    tally.fail(e, "Registering submodel '{}' failed", submodel.getId());
                }
            }
        }
        var previous = standaloneSubmodels.put(vars, Set.copyOf(ids));
        if (listed && previous != null) {
            for (var gone : previous) {
                if (!ids.contains(gone) && !stillRegistered(gone)) {
                    try {
                        deleteFromSubmodelRegistry(gone);
                    } catch (RuntimeException e) {
                        tally.fail(e, "Unregistering submodel '{}' failed", gone);
                    }
                }
            }
        }
        return tally.result();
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
        var tally = new Tally();
        if (endpoint.servesShellRepository()) {
            for (var provider : endpoint.shellProviders()) {
                try {
                    ids.addAll(listAll(provider, ctx));
                } catch (RuntimeException e) {
                    tally.fail(e, "Listing the shells of {} for the registry failed", provider);
                }
            }
        }
        try {
            endpoint.aasServiceShellId(ctx).ifPresent(ids::add);
        } catch (RuntimeException e) {
            tally.fail(e, "The AAS Service shell id of {} failed for {}", endpoint, pathVariables);
        }
        for (var id : ids) {
            done.add(new Registration(id, pathVariables));
            try {
                if (register(id, pathVariables)) {
                    tally.succeeded++;
                }
            } catch (RuntimeException e) {
                tally.fail(e, "Registering shell '{}' failed", id);
            }
        }
        return tally.result();
    }

    /**
     * Registers everything again: {@link #registerAll()} if the base path has no variables, then every other shell
     * registered before through {@link #register(String, Map)} (to repair a registry that lost its data, and to
     * remove the descriptors of shells the providers no longer find; the providers are called without caller), the
     * submodels registered through {@link #registerSubmodel} and {@link #registerSubmodels}, and, with
     * {@link Builder#removeStaleDescriptors}, removes stale descriptors of this endpoint. Failures are logged and
     * counted.
     */
    public SyncResult synchronize() {
        var done = new HashSet<Registration>();
        var result = endpoint.basePath().variableNames().isEmpty() ? registerAll(Map.of(), done)
                : new SyncResult(0, 0);
        var tally = new Tally();
        for (var registration : new ArrayList<>(registered.keySet())) {
            if (!done.add(registration)) {
                continue;
            }
            try {
                if (register(registration.shellId(), registration.pathVariables())) {
                    tally.succeeded++;
                }
            } catch (RuntimeException e) {
                tally.fail(e, "Registering shell '{}' again failed", registration.shellId());
            }
        }
        for (var entry : new ArrayList<>(foreignSubmodels.entrySet())) {
            for (var submodelId : List.copyOf(entry.getValue())) {
                try {
                    if (registerSubmodel(entry.getKey().shellId(), submodelId, entry.getKey().pathVariables())) {
                        tally.succeeded++;
                    }
                } catch (RuntimeException e) {
                    tally.fail(e, "Registering submodel '{}' below shell '{}' again failed", submodelId,
                            entry.getKey().shellId());
                }
            }
        }
        result = result.plus(tally.result());
        for (var vars : new ArrayList<>(standaloneSubmodels.keySet())) {
            result = result.plus(registerSubmodels(vars));
        }
        if (removeStaleDescriptors && endpoint.basePath().variableNames().isEmpty()) {
            result = result.plus(removeStale());
        }
        return result;
    }

    /**
     * Deletes descriptors whose every endpoint is exactly one of this endpoint's URLs for the descriptor's own id
     * (shells: {@code …/shells/{id}} or {@code …/aas}; submodels: {@code …/submodels/{id}}, the superpaths) but whose
     * shell or submodel the providers no longer find, e.g. after a restart; never descriptors with any other
     * endpoint.
     */
    private SyncResult removeStale() {
        var service = serviceUrl(Map.of());
        var ctx = context(Map.of());
        var tally = new Tally();
        List<AssetAdministrationShellDescriptor> shells;
        try {
            shells = aasRegistry.streamAllShellDescriptors().toList();
        } catch (RuntimeException e) {
            tally.fail(e, "Listing the AAS Registry for stale descriptors failed");
            shells = List.of();
        }
        for (var shell : shells) {
            var id = shell.getId();
            var hrefs = Descriptors.hrefs(shell.getEndpoints());
            if (id == null || registered.containsKey(new Registration(id, Map.of())) || hrefs.isEmpty()
                    || !hrefs.stream().allMatch(h -> Urls.isOwnShellUrl(h, service, id))) {
                continue;
            }
            try {
                if (shellProvider(id).flatMap(p -> p.getShell(id, ctx)).isEmpty()) {
                    unregister(id, Map.of());
                    tally.succeeded++;
                    LOG.info("Removed the stale descriptor of shell '{}'", id);
                }
            } catch (RuntimeException e) {
                tally.fail(e, "Removing the stale descriptor of shell '{}' failed", id);
            }
        }
        if (submodelRegistry != null) {
            List<SubmodelDescriptor> submodels;
            try {
                submodels = submodelRegistry.streamAllSubmodelDescriptors().toList();
            } catch (RuntimeException e) {
                tally.fail(e, "Listing the Submodel Registry for stale descriptors failed");
                submodels = List.of();
            }
            for (var submodel : submodels) {
                var id = submodel.getId();
                var hrefs = Descriptors.hrefs(submodel.getEndpoints());
                if (id == null || stillRegistered(id) || hrefs.isEmpty()
                        || !hrefs.stream().allMatch(h -> Urls.isOwnSubmodelUrl(h, service, id))) {
                    continue;
                }
                try {
                    if (local(id).flatMap(p -> p.getSubmodel(id, ctx)).isEmpty()) {
                        deleteFromSubmodelRegistry(id);
                        tally.succeeded++;
                        LOG.info("Removed the stale descriptor of submodel '{}'", id);
                    }
                } catch (RuntimeException e) {
                    tally.fail(e, "Removing the stale descriptor of submodel '{}' failed", id);
                }
            }
        }
        return tally.result();
    }

    /**
     * Unregisters every shell and submodel this synchronizer registered, e.g. on shutdown. Failures are logged and
     * counted.
     */
    public SyncResult unregisterAll() {
        var tally = new Tally();
        for (var registration : new ArrayList<>(registered.keySet())) {
            try {
                unregister(registration.shellId(), registration.pathVariables());
                tally.succeeded++;
            } catch (RuntimeException e) {
                tally.fail(e, "Unregistering shell '{}' failed", registration.shellId());
            }
        }
        for (var entry : new ArrayList<>(foreignSubmodels.entrySet())) {
            for (var submodelId : List.copyOf(entry.getValue())) {
                try {
                    unregisterSubmodel(entry.getKey().shellId(), submodelId, entry.getKey().pathVariables());
                    tally.succeeded++;
                } catch (RuntimeException e) {
                    tally.fail(e, "Unregistering submodel '{}' failed", submodelId);
                }
            }
        }
        if (submodelRegistry != null) {
            for (var vars : new ArrayList<>(standaloneSubmodels.keySet())) {
                for (var submodelId : standaloneSubmodels.remove(vars)) {
                    try {
                        if (!stillRegistered(submodelId)) {
                            deleteFromSubmodelRegistry(submodelId);
                        }
                        tally.succeeded++;
                    } catch (RuntimeException e) {
                        tally.fail(e, "Unregistering submodel '{}' failed", submodelId);
                    }
                }
            }
        }
        return tally.result();
    }

    /** The ids of the shells currently registered by this synchronizer. */
    public Set<String> registeredShellIds() {
        var ids = new LinkedHashSet<String>();
        registered.keySet().forEach(r -> ids.add(r.shellId()));
        return Set.copyOf(ids);
    }

    private <T> T locked(String shellId, Supplier<T> work) {
        var lock = locks[Math.floorMod(shellId.hashCode(), locks.length)];
        lock.lock();
        try {
            return work.get();
        } finally {
            lock.unlock();
        }
    }

    /** Whether a shell or submodel registration of this synchronizer still has the submodel. */
    private boolean stillRegistered(String submodelId) {
        return registered.values().stream().anyMatch(ids -> ids.contains(submodelId))
                || foreignSubmodels.values().stream().anyMatch(ids -> ids.contains(submodelId))
                || standaloneSubmodels.values().stream().anyMatch(ids -> ids.contains(submodelId));
    }

    private String serviceUrl(Map<String, String> pathVariables) {
        return endpoint.serviceUrl(externalBaseUrl, pathVariables);
    }

    private RequestContext context(Map<String, String> pathVariables) {
        return RequestContext.builder().apiVersion(endpoint.apiVersion()).externalBaseUrl(externalBaseUrl)
                .servicePath(endpoint.basePath().expand(pathVariables)).pathVariables(pathVariables)
                .bearerToken(bearerToken == null ? null : bearerToken.get()).build();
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

    private static List<Submodel> listAll(SubmodelProvider provider, RequestContext ctx) {
        var submodels = new ArrayList<Submodel>();
        var request = PageRequest.unpaged();
        var cursors = new HashSet<String>();
        while (true) {
            var page = provider.listSubmodels(SubmodelFilter.none(), request, ctx);
            submodels.addAll(page.items());
            var next = page.nextCursor();
            if (next.isEmpty()) {
                return submodels;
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
                    .flatMap(s -> Descriptors.submodel(endpoint, s, shell.getId(), ctx, interfaceNames))
                    .ifPresent(descriptors::add);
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

    /**
     * Creates the shell descriptor with the submodel descriptors, or updates it: the shell descriptor only if its own
     * attributes changed (keeping the submodel descriptors it has), the submodel descriptors one by one.
     */
    private Void upsert(AssetAdministrationShellDescriptor descriptor, List<SubmodelDescriptor> submodels,
                        String service) {
        var existing = aasRegistry.findShellDescriptor(descriptor.getId());
        if (existing.isEmpty()) {
            try {
                aasRegistry.postShellDescriptor(Descriptors.withSubmodels(descriptor, submodels));
                return null;
            } catch (ConflictException e) {
                existing = aasRegistry.findShellDescriptor(descriptor.getId());
                if (existing.isEmpty()) {
                    throw e;
                }
            }
        }
        var current = existing.get();
        var currentSubmodels = current.getSubmodelDescriptors() == null ? List.<SubmodelDescriptor>of()
                : current.getSubmodelDescriptors().stream().filter(s -> s != null && s.getId() != null).toList();
        if (!Descriptors.sameShellAttributes(descriptor, current)) {
            aasRegistry.putShellDescriptor(Descriptors.withSubmodels(descriptor, currentSubmodels));
        }
        var byId = new HashMap<String, SubmodelDescriptor>();
        currentSubmodels.forEach(s -> byId.put(s.getId(), s));
        var ours = new HashSet<String>();
        for (var submodel : submodels) {
            ours.add(submodel.getId());
            if (!Descriptors.sameSubmodel(byId.get(submodel.getId()), submodel)) {
                aasRegistry.upsertSubmodelDescriptor(descriptor.getId(), submodel);
            }
        }
        for (var submodel : currentSubmodels) {
            if (!ours.contains(submodel.getId()) && Descriptors.pointsAt(submodel, service)) {
                ignoreNotFound(() -> aasRegistry.deleteSubmodelDescriptor(descriptor.getId(), submodel.getId()));
            }
        }
        return null;
    }

    private void deleteFromSubmodelRegistry(String submodelId) {
        registry("unregister submodel '" + submodelId + "' from the Submodel Registry", () -> {
            ignoreNotFound(() -> submodelRegistry.deleteSubmodelDescriptor(submodelId));
            return null;
        });
    }

    private static void ignoreNotFound(Runnable call) {
        try {
            call.run();
        } catch (RuntimeException e) {
            if (!RemoteErrors.isNotFound(e)) {
                throw e;
            }
        }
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
                        type == AasChangeEvent.Type.SUBMODEL_CREATED && event.shellId().isEmpty(),
                        type == AasChangeEvent.Type.SUBMODEL_DELETED));
            }
            if (type.isShellChange() || type.isReferenceChange() || type.isSubmodelChange()) {
                event.shellId().ifPresent(id -> enqueue(new ShellChange(id, pathVariables,
                        type == AasChangeEvent.Type.SHELL_DELETED)));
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
            changeExecutor().execute(() -> {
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

    private synchronized Executor changeExecutor() {
        if (givenChangeExecutor != null) {
            return givenChangeExecutor;
        }
        if (closed) {
            throw new RejectedExecutionException("closed");
        }
        if (ownChangeExecutor == null) {
            var pool = new ThreadPoolExecutor(1, 1, 60, TimeUnit.SECONDS,
                    new LinkedBlockingQueue<>(maxPendingChanges), runnable -> {
                        var thread = new Thread(runnable, "aas-registry-change");
                        thread.setDaemon(true);
                        return thread;
                    });
            pool.allowCoreThreadTimeOut(true);
            ownChangeExecutor = pool;
        }
        return ownChangeExecutor;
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
        var key = new Registration(change.shellId(), change.pathVariables());
        locked(change.shellId(), () -> {
            if (change.deleted()) {
                var ctx = context(key.pathVariables());
                if (shellProvider(key.shellId()).flatMap(p -> p.getShell(key.shellId(), ctx)).isEmpty()) {
                    // also for a shell this instance never registered (e.g. deleted before it did)
                    unregisterLocked(key);
                    LOG.debug("Unregistered shell '{}' after its deletion", key.shellId());
                    return null;
                }
            }
            if (!registerLocked(key, false)) {
                LOG.debug("Shell '{}' changed but the providers do not find it without caller; its descriptor is"
                        + " left as it is", key.shellId());
            }
            return null;
        });
    }

    private void applySubmodelChange(SubmodelChange change) {
        var provider = local(change.submodelId());
        if (provider.isEmpty()) {
            return;
        }
        var ctx = context(change.pathVariables());
        if (change.deleted() && submodelRegistry != null
                && provider.get().getSubmodel(change.submodelId(), ctx).isEmpty()) {
            var service = serviceUrl(change.pathVariables());
            var descriptor = registry("read submodel '" + change.submodelId() + "' in the Submodel Registry",
                    () -> submodelRegistry.findSubmodelDescriptor(change.submodelId()));
            if (descriptor.filter(d -> Descriptors.pointsAt(d, service)).isPresent()) {
                deleteFromSubmodelRegistry(change.submodelId());
            }
        }
        foreignSubmodels.forEach((key, ids) -> {
            if (key.pathVariables().equals(change.pathVariables()) && ids.contains(change.submodelId())) {
                try {
                    registerSubmodel(key.shellId(), change.submodelId(), key.pathVariables());
                } catch (RuntimeException e) {
                    LOG.warn("The registry update of submodel '{}' below shell '{}' failed", change.submodelId(),
                            key.shellId(), e);
                }
            }
        });
        var shells = new LinkedHashSet<String>();
        registered.forEach((registration, ids) -> {
            if (registration.pathVariables().equals(change.pathVariables()) && ids.contains(change.submodelId())) {
                shells.add(registration.shellId());
            }
        });
        if (change.findShells()) {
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
        shells.forEach(id -> enqueue(new ShellChange(id, change.pathVariables(), false)));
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
        private InterfaceNames interfaceNames;
        private boolean removeStaleDescriptors;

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
         * The interface names of the descriptors' endpoints; default {@code AAS-<major>.<minor>} and
         * {@code SUBMODEL-<major>.<minor>} of the endpoint's API version. Set them if the registry's clients expect
         * other names (e.g. {@code AAS-3.0} for a V3.1 endpoint, whose interfaces did not change their version).
         */
        public Builder interfaceNames(String aasInterface, String submodelInterface) {
            this.interfaceNames = new InterfaceNames(aasInterface, submodelInterface);
            return this;
        }

        /**
         * Whether {@link #synchronize()} removes stale descriptors of this endpoint (base paths without variables
         * only): shell descriptors in the AAS Registry and submodel descriptors in the Submodel Registry whose
         * endpoints are all exactly this endpoint's URLs for their id, but whose shell or submodel the providers no
         * longer find (called without caller), e.g. after deletions while this application was down. Off by default:
         * it reads the whole registries on every synchronization, and a shell the providers show only to some callers
         * would be removed.
         */
        public Builder removeStaleDescriptors(boolean removeStaleDescriptors) {
            this.removeStaleDescriptors = removeStaleDescriptors;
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
