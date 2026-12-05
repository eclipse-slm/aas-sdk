package org.eclipse.slm.aas.server.core.handler;

import org.eclipse.slm.aas.core.valueonly.ValueOnlyMapper;
import org.eclipse.slm.aas.server.core.endpoint.AasChangeEvent;
import org.eclipse.slm.aas.server.core.endpoint.AasChangeListener;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.error.AasServerException;
import org.eclipse.slm.aas.server.core.error.MethodNotAllowedException;
import org.eclipse.slm.aas.server.core.error.NotFoundException;
import org.eclipse.slm.aas.server.core.error.NotImplementedException;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.internal.error.ErrorResponses;
import org.eclipse.slm.aas.server.core.internal.handler.ConceptDescriptionReads;
import org.eclipse.slm.aas.server.core.internal.handler.PathSegments;
import org.eclipse.slm.aas.server.core.internal.handler.QueryParameters;
import org.eclipse.slm.aas.server.core.internal.handler.RequestBodies;
import org.eclipse.slm.aas.server.core.internal.handler.ServiceReads;
import org.eclipse.slm.aas.server.core.internal.handler.ShellReads;
import org.eclipse.slm.aas.server.core.internal.handler.AsyncExecutions;
import org.eclipse.slm.aas.server.core.internal.handler.AttachmentWrites;
import org.eclipse.slm.aas.server.core.internal.handler.Changes;
import org.eclipse.slm.aas.server.core.internal.handler.ConceptDescriptionWrites;
import org.eclipse.slm.aas.server.core.internal.handler.OperationCalls;
import org.eclipse.slm.aas.server.core.internal.handler.Operations;
import org.eclipse.slm.aas.server.core.internal.handler.ShellWrites;
import org.eclipse.slm.aas.server.core.internal.handler.SubmodelReads;
import org.eclipse.slm.aas.server.core.internal.handler.SubmodelWrites;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.internal.routing.Capabilities;
import org.eclipse.slm.aas.server.core.internal.routing.ConceptDescriptionLister;
import org.eclipse.slm.aas.server.core.internal.routing.ConceptDescriptionResolver;
import org.eclipse.slm.aas.server.core.internal.routing.ModifierRules;
import org.eclipse.slm.aas.server.core.internal.routing.Route;
import org.eclipse.slm.aas.server.core.internal.routing.RouteParser;
import org.eclipse.slm.aas.server.core.internal.routing.ShellLister;
import org.eclipse.slm.aas.server.core.internal.routing.RouteKind;
import org.eclipse.slm.aas.server.core.internal.routing.ShellResolver;
import org.eclipse.slm.aas.server.core.internal.routing.SubmodelLister;
import org.eclipse.slm.aas.server.core.internal.routing.SubmodelReferences;
import org.eclipse.slm.aas.server.core.internal.routing.SubmodelResolver;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Serves one {@link AasEndpoint} for any adapter: {@link #matches(String)} tells the adapter which requests belong
 * to the endpoint, {@link #handle(AasRequest)} answers them. Never throws: every error becomes a response with a
 * specification {@code Result} body (400, 401, 403, 404, 405, 409, 413, 501, 503, or 500 with a correlation id).
 * Thread-safe.
 *
 * <p>{@link #close()} stops the timer of asynchronous operation timeouts (a daemon thread, created with the first
 * {@code invoke-async}); afterwards {@code invoke-async} answers 503, everything else still works. The Spring adapter
 * closes its handlers with the application context.
 *
 * <p>After a successful write the handler calls the {@link AasChangeListener}s of the endpoint and those given to
 * {@link #of(AasEndpoint, List)}, see {@link AasChangeListener} for the contract.
 */
public final class AasEndpointHandler implements AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(AasEndpointHandler.class);

    private final AasEndpoint endpoint;
    private final RouteParser parser;
    private final Capabilities capabilities;
    private final SubmodelReads submodelReads;
    private final SubmodelWrites submodelWrites;
    private final AttachmentWrites attachmentWrites;
    private final ShellWrites shellWrites;
    private final Operations operations;
    private final AsyncExecutions asyncExecutions;
    private final ShellReads shellReads;
    private final ConceptDescriptionReads conceptDescriptionReads;
    private final ConceptDescriptionWrites conceptDescriptionWrites;
    private final ServiceReads serviceReads;
    private final ErrorResponses errors;
    private final List<AasChangeListener> changeListeners;

    /** A handler with the system clock and random correlation ids for 500 responses. */
    public static AasEndpointHandler of(AasEndpoint endpoint) {
        return of(endpoint, List.of());
    }

    /**
     * A handler that also tells {@code changeListeners} about the changes of successful writes, after the endpoint's
     * own {@link AasEndpoint#changeListeners()}: for listeners that need the built endpoint, such as the one of a
     * {@code RegistrySynchronizer}.
     */
    public static AasEndpointHandler of(AasEndpoint endpoint, List<? extends AasChangeListener> changeListeners) {
        return new AasEndpointHandler(endpoint, new ErrorResponses(), changeListeners);
    }

    /** For tests (same package): with a fixed clock and correlation ids. */
    AasEndpointHandler(AasEndpoint endpoint, ErrorResponses errors) {
        this(endpoint, errors, List.of());
    }

    /** For tests (same package): with a fixed clock and correlation ids, and further change listeners. */
    AasEndpointHandler(AasEndpoint endpoint, ErrorResponses errors, List<? extends AasChangeListener> listeners) {
        this.endpoint = Objects.requireNonNull(endpoint, "endpoint");
        this.errors = Objects.requireNonNull(errors, "errors");
        var all = new ArrayList<AasChangeListener>(endpoint.changeListeners());
        Objects.requireNonNull(listeners, "changeListeners")
                .forEach(l -> all.add(Objects.requireNonNull(l, "changeListener")));
        this.changeListeners = List.copyOf(all);
        this.parser = new RouteParser(endpoint.apiVersion(), apis(endpoint));
        this.capabilities = Capabilities.of(endpoint);
        var policy = endpoint.listErrorPolicy();
        var resolver = new SubmodelResolver(endpoint.submodelProviders());
        var lister = new SubmodelLister(endpoint.submodelProviders(), policy);
        var shellLister = new ShellLister(endpoint.shellProviders(), policy);
        var conceptDescriptionLister = new ConceptDescriptionLister(endpoint.conceptDescriptionProviders(), policy);
        this.submodelReads = new SubmodelReads(endpoint.apiVersion(), resolver, lister);
        this.submodelWrites = new SubmodelWrites(endpoint, resolver);
        this.attachmentWrites = new AttachmentWrites(resolver, submodelWrites);
        var operationCalls = new OperationCalls(resolver, ValueOnlyMapper.forVersion(endpoint.apiVersion()));
        this.asyncExecutions = new AsyncExecutions(endpoint.asyncOperations(),
                ctx -> endpoint.basePath().expand(ctx.pathVariables()), () -> UUID.randomUUID().toString());
        this.operations = new Operations(operationCalls, asyncExecutions);
        var shellResolver = new ShellResolver(endpoint.shellProviders());
        this.shellReads = new ShellReads(endpoint, shellResolver, shellLister,
                new SubmodelReferences(endpoint.submodelProviders(), policy));
        this.shellWrites = new ShellWrites(endpoint, shellResolver, shellReads, submodelWrites);
        var conceptDescriptionResolver = new ConceptDescriptionResolver(endpoint.conceptDescriptionProviders());
        this.conceptDescriptionReads = new ConceptDescriptionReads(endpoint.apiVersion(), conceptDescriptionResolver,
                conceptDescriptionLister);
        this.conceptDescriptionWrites = new ConceptDescriptionWrites(endpoint, conceptDescriptionResolver);
        this.serviceReads = new ServiceReads(endpoint, shellReads, shellLister, resolver, lister,
                conceptDescriptionLister);
    }

    /** The APIs of the endpoint: those it has providers (or the AAS Service form) for. */
    private static Set<String> apis(AasEndpoint endpoint) {
        var apis = new HashSet<String>();
        if (endpoint.servesShellRepository()) {
            apis.add(RouteParser.SHELLS);
        }
        if (endpoint.hasAasService()) {
            apis.add(RouteParser.AAS);
        }
        if (!endpoint.submodelProviders().isEmpty()) {
            apis.add(RouteParser.SUBMODELS);
        }
        if (!endpoint.conceptDescriptionProviders().isEmpty()) {
            apis.add(RouteParser.CONCEPT_DESCRIPTIONS);
        }
        return apis;
    }

    /** The endpoint this handler serves. */
    public AasEndpoint endpoint() {
        return endpoint;
    }

    /**
     * Whether a request path belongs to this endpoint: it starts with the base path, followed by one of the API
     * roots the endpoint serves in its API version: {@code description}, {@code serialization}, from V3.1
     * {@code query}, and {@code shells}, {@code aas}, {@code submodels} and {@code concept-descriptions} if it serves the AAS Repository
     * (shell providers and not {@code shellRepository(false)}), the AAS Service form, submodel providers or
     * concept description providers. Other paths,
     * including other paths below the base path and paths with a trailing slash, are left to the application.
     *
     * @param rawPath the percent-encoded path within the application
     */
    public boolean matches(String rawPath) {
        var segments = PathSegments.decode(rawPath);
        if (segments.isEmpty()) {
            return false;
        }
        var match = endpoint.basePath().match(segments.get());
        return match.isPresent() && segments.get().size() > match.get().consumed()
                && parser.claims(segments.get().get(match.get().consumed()));
    }

    /** Answers a request; never throws. {@code HEAD} is answered like {@code GET}, without the body. */
    public AasResponse handle(AasRequest request) {
        var head = request.method().equals("HEAD");
        var response = answer(request);
        return head ? response.withoutBody() : response;
    }

    private AasResponse answer(AasRequest request) {
        try {
            var notFound = new NotFoundException("No AAS API resource at '" + request.rawPath() + "'");
            var segments = PathSegments.decode(request.rawPath()).orElseThrow(() -> notFound);
            var match = endpoint.basePath().match(segments).orElseThrow(() -> notFound);
            var below = segments.subList(match.consumed(), segments.size());
            // the method is checked on the shape of the path, before ids and idShort paths are decoded, so that a
            // method the server does not serve is answered 405/501 even if the ids in the path are malformed
            var shape = parser.shape(below).orElseThrow(() -> notFound);
            switch (shape.disposition(request.method(), capabilities)) {
                case NOT_ALLOWED -> throw new MethodNotAllowedException(request.method(), shape.methods());
                case NOT_IMPLEMENTED -> throw new NotImplementedException(shape.describe(request.method())
                        + " is not implemented by this server");
                case SERVE -> {
                }
            }
            var route = parser.parse(below).orElseThrow(() -> notFound);
            var query = QueryParameters.parse(request.rawQuery());
            var ctx = RequestContext.builder().apiVersion(endpoint.apiVersion())
                    .externalBaseUrl(endpoint.externalBaseUrl().orElse(request.baseUrl()))
                    .pathVariables(match.variables()).principal(request.principal().orElse(null))
                    .bearerToken(request.bearerToken().orElse(null)).headers(request.headers())
                    .servicePath(servicePath(match.variables())).build();
            var method = request.method();
            if (!method.equals("GET") && !method.equals("HEAD")) {
                var changes = new Changes(endpoint, ctx);
                var response = write(route, method, query,
                        RequestBodies.limited(request, endpoint.maxRequestBodySize()), ctx, changes);
                if (response.status() >= 200 && response.status() < 300) {
                    notifyListeners(changes.events());
                }
                return response;
            }
            return switch (route.kind()) {
                case DESCRIPTION -> serviceReads.description();
                case SERIALIZATION -> serviceReads.serialization(query, request.header("Accept"), ctx);
                case SHELLS, SHELL, ASSET_INFORMATION, THUMBNAIL, SUBMODEL_REFS -> shellReads.read(route, query, ctx);
                case CONCEPT_DESCRIPTIONS, CONCEPT_DESCRIPTION -> conceptDescriptionReads.read(route, query, ctx);
                case OPERATION_STATUS, OPERATION_RESULT -> {
                    ModifierRules.parse(route, query, "GET");
                    if (route.scope() != Route.Scope.REPOSITORY) {
                        shellReads.requireReference(route, ctx);
                    }
                    yield route.kind() == RouteKind.OPERATION_STATUS ? operations.status(route, request, ctx)
                            : operations.result(route, ctx);
                }
                default -> {
                    if (route.scope() != Route.Scope.REPOSITORY) {
                        // superpath: invalid modifiers are 400 before the shell is asked, then 404 unless the shell
                        // exists and references the submodel
                        ModifierRules.parse(route, query, "GET");
                        shellReads.requireReference(route, ctx);
                    }
                    yield submodelReads.read(route, query, ctx);
                }
            };
        } catch (AasServerException e) {
            return errors.of(e);
        } catch (AsyncExecutions.UnavailableException e) {
            return errors.unavailable(e.getMessage());
        } catch (Exception e) {
            // checked exceptions of providers too; Errors (OutOfMemoryError, ...) are left alone
            return errors.internalError(e);
        }
    }

    /**
     * {@code POST}, {@code PUT}, {@code PATCH} and {@code DELETE} of the optional capabilities. Invalid modifiers are
     * 400 first; below the superpaths the shell must exist and reference the submodel (404), as for reads.
     */
    private AasResponse write(Route route, String method, java.util.Map<String, java.util.List<String>> query,
                              AasRequest request, RequestContext ctx, Changes changes) {
        ModifierRules.parse(route, query, method);
        if (route.kind() == RouteKind.SUBMODEL && method.equals("DELETE")
                && route.scope() != Route.Scope.REPOSITORY) {
            return shellWrites.write(route, method, request, ctx, changes);
        }
        return switch (route.kind()) {
            case SHELLS, SHELL, ASSET_INFORMATION, THUMBNAIL, SUBMODEL_REFS, SUBMODEL_REF ->
                    shellWrites.write(route, method, request, ctx, changes);
            case CONCEPT_DESCRIPTIONS, CONCEPT_DESCRIPTION -> conceptDescriptionWrites.write(route, method, request,
                    ctx);
            case SUBMODELS, SUBMODEL, ELEMENTS, ELEMENT -> {
                if (route.scope() != Route.Scope.REPOSITORY) {
                    shellReads.requireReference(route, ctx);
                    if (route.kind() == RouteKind.SUBMODEL) {
                        changes.belowShell(shellReads.shellId(route, ctx));
                    }
                }
                yield submodelWrites.write(route, method, request, ctx, changes);
            }
            case ATTACHMENT -> {
                if (route.scope() != Route.Scope.REPOSITORY) {
                    shellReads.requireReference(route, ctx);
                }
                yield attachmentWrites.write(route, method, request, ctx);
            }
            case INVOKE -> {
                if (route.scope() != Route.Scope.REPOSITORY) {
                    shellReads.requireReference(route, ctx);
                }
                yield operations.invoke(route, request, ctx);
            }
            case INVOKE_ASYNC -> {
                if (route.scope() != Route.Scope.REPOSITORY) {
                    shellReads.requireReference(route, ctx);
                }
                yield operations.invokeAsync(route, request, ctx);
            }
            default -> throw new NotImplementedException(route.describe(method) + " is not implemented by this"
                    + " server");
        };
    }

    /** Calls every listener for every event; a failing listener is logged and does not stop the others. */
    /** The expanded base path of the request, for {@code RequestContext.servicePath()}; empty if it cannot be built. */
    private String servicePath(java.util.Map<String, String> variables) {
        try {
            return endpoint.basePath().expand(variables);
        } catch (IllegalArgumentException e) {
            return "";
        }
    }

    private void notifyListeners(List<AasChangeEvent> events) {
        for (var event : events) {
            for (var listener : changeListeners) {
                try {
                    listener.onChange(event);
                } catch (Exception e) {
                    LOG.warn("The change listener {} failed for {}; the response is not affected", listener, event, e);
                }
            }
        }
    }

    /**
     * Stops the timer of asynchronous operation timeouts; running calls go on but no longer time out, and new
     * {@code invoke-async} requests answer 503. Idempotent.
     */
    @Override
    public void close() {
        asyncExecutions.close();
    }

    /**
     * The answer for a failure outside of {@link #handle(AasRequest)}, e.g. an adapter that cannot build the
     * {@link AasRequest}: the status and message of an {@link AasServerException}, otherwise a 500 with a
     * correlation id. Never throws.
     */
    public AasResponse errorResponse(Exception failure) {
        return failure instanceof AasServerException e ? errors.of(e) : errors.internalError(failure);
    }
}
