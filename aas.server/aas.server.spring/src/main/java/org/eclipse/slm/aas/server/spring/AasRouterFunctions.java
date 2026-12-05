package org.eclipse.slm.aas.server.spring;

import org.eclipse.slm.aas.server.core.endpoint.AasChangeListener;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.handler.AasEndpointHandler;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.springframework.http.HttpMethod;
import org.springframework.web.servlet.function.HandlerFunction;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.RouterFunctions;
import org.springframework.web.servlet.function.ServerRequest;
import org.springframework.web.servlet.function.ServerResponse;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Builds the Spring {@link RouterFunction} of {@link AasEndpoint}s. A route matches only the API roots below an
 * endpoint's base path ({@link AasEndpointHandler#matches(String)}), because router functions take precedence over
 * {@code @RequestMapping} controllers: all other paths stay with the application. {@code OPTIONS} requests are never
 * matched, so that CORS pre-flight handling stays with Spring MVC.
 *
 * <p>The function of {@link #of(List)} is also {@link AutoCloseable}: closing it closes the
 * {@link AasEndpointHandler}s it created (their timers of asynchronous operation timeouts). As a {@code @Bean} it is
 * closed with the application context (Spring infers the destroy method), which the auto-configured
 * {@code aasRouterFunction} relies on.
 */
public final class AasRouterFunctions {

    private AasRouterFunctions() {
    }

    /**
     * One route per endpoint, in the given order.
     *
     * @throws IllegalArgumentException if {@code endpoints} is empty
     * @throws IllegalStateException    if two endpoints have identical or overlapping base paths (see
     *                                  {@link AasEndpoint#conflictsWith(AasEndpoint)}): the request would belong to
     *                                  both, so the application does not start instead of answering from the wrong
     *                                  one
     */
    public static RouterFunction<ServerResponse> of(List<AasEndpoint> endpoints) {
        return of(endpoints, List.of());
    }

    /**
     * One route per endpoint, in the given order; every endpoint's handler also tells {@code changeListeners} about
     * the changes of successful writes (after the endpoint's own listeners, see
     * {@link AasEndpointHandler#of(AasEndpoint, List)}). A listener that serves one endpoint only tells them apart by
     * {@code AasChangeEvent.endpoint()}.
     *
     * @throws IllegalArgumentException if {@code endpoints} is empty
     * @throws IllegalStateException    if two endpoints have overlapping base paths, see {@link #of(List)}
     */
    public static RouterFunction<ServerResponse> of(List<AasEndpoint> endpoints,
                                                    List<? extends AasChangeListener> changeListeners) {
        Objects.requireNonNull(endpoints, "endpoints");
        Objects.requireNonNull(changeListeners, "changeListeners");
        if (endpoints.isEmpty()) {
            throw new IllegalArgumentException("At least one AasEndpoint is required");
        }
        for (var i = 0; i < endpoints.size(); i++) {
            for (var j = i + 1; j < endpoints.size(); j++) {
                if (endpoints.get(i).conflictsWith(endpoints.get(j))) {
                    throw new IllegalStateException("The base paths of two AasEndpoints overlap: '"
                            + endpoints.get(i).basePath() + "' (" + endpoints.get(i).apiVersion() + ") and '"
                            + endpoints.get(j).basePath() + "' (" + endpoints.get(j).apiVersion()
                            + "); a request could belong to both. Give each endpoint its own base path.");
                }
            }
        }
        var handlers = endpoints.stream().map(endpoint -> AasEndpointHandler.of(endpoint, changeListeners)).toList();
        RouterFunction<ServerResponse> routes = null;
        for (var handler : handlers) {
            var route = of(handler);
            routes = routes == null ? route : routes.and(route);
        }
        return new HandlerRoutes(routes, handlers);
    }

    /** The routes of {@link #of(List)} with the handlers they own; closing closes the handlers. */
    static final class HandlerRoutes implements RouterFunction<ServerResponse>, AutoCloseable {

        private final RouterFunction<ServerResponse> routes;
        private final List<AasEndpointHandler> handlers;
        private volatile boolean closed;

        HandlerRoutes(RouterFunction<ServerResponse> routes, List<AasEndpointHandler> handlers) {
            this.routes = routes;
            this.handlers = List.copyOf(handlers);
        }

        @Override
        public Optional<HandlerFunction<ServerResponse>> route(ServerRequest request) {
            return routes.route(request);
        }

        @Override
        public void accept(RouterFunctions.Visitor visitor) {
            routes.accept(visitor);
        }

        boolean isClosed() {
            return closed;
        }

        /** Closes every handler; idempotent. */
        @Override
        public void close() {
            closed = true;
            handlers.forEach(AasEndpointHandler::close);
        }

        @Override
        public String toString() {
            return routes.toString();
        }
    }

    /** The route of one handler. */
    public static RouterFunction<ServerResponse> of(AasEndpointHandler handler) {
        Objects.requireNonNull(handler, "handler");
        // OPTIONS is never claimed: Spring MVC's CORS and pre-flight handling (and the application's CORS
        // configuration) must keep working on API paths.
        return RouterFunctions.route(request -> !HttpMethod.OPTIONS.equals(request.method())
                && handler.matches(SpringAasRequests.rawPath(request)), request -> {
            var response = respond(handler, request);
            var builder = ServerResponse.status(response.status());
            response.headers().forEach((name, values) -> builder.header(name, values.toArray(String[]::new)));
            return builder.build((servletRequest, servletResponse) -> {
                response.body().writeTo(servletResponse.getOutputStream());
                return null;
            });
        });
    }

    /**
     * Answers the request through the handler. A request that cannot be turned into an {@code AasRequest} (for
     * example a malformed host header) is answered with a 400 {@code Result}, any other failure with a 500
     * {@code Result}, never with Spring's default error page.
     */
    private static AasResponse respond(AasEndpointHandler handler, ServerRequest request) {
        AasRequest aasRequest;
        try {
            aasRequest = SpringAasRequests.from(request);
        } catch (IllegalArgumentException e) {
            return handler.errorResponse(new BadRequestException("The request could not be understood", e));
        } catch (Exception e) {
            return handler.errorResponse(e);
        }
        return handler.handle(aasRequest);
    }
}
