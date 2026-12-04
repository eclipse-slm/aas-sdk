package org.eclipse.slm.aas.server.spring;

import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.handler.AasEndpointHandler;
import org.springframework.http.HttpMethod;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.RouterFunctions;
import org.springframework.web.servlet.function.ServerResponse;

import java.util.List;
import java.util.Objects;

/**
 * Builds the Spring {@link RouterFunction} of {@link AasEndpoint}s. A route matches only the API roots below an
 * endpoint's base path ({@link AasEndpointHandler#matches(String)}), because router functions take precedence over
 * {@code @RequestMapping} controllers: all other paths stay with the application. {@code OPTIONS} requests are never
 * matched, so that CORS pre-flight handling stays with Spring MVC.
 */
public final class AasRouterFunctions {

    private AasRouterFunctions() {
    }

    /**
     * One route per endpoint, in the given order.
     *
     * @throws IllegalArgumentException if {@code endpoints} is empty
     */
    public static RouterFunction<ServerResponse> of(List<AasEndpoint> endpoints) {
        Objects.requireNonNull(endpoints, "endpoints");
        if (endpoints.isEmpty()) {
            throw new IllegalArgumentException("At least one AasEndpoint is required");
        }
        RouterFunction<ServerResponse> routes = null;
        for (var endpoint : endpoints) {
            var route = of(new AasEndpointHandler(endpoint));
            routes = routes == null ? route : routes.and(route);
        }
        return routes;
    }

    /** The route of one handler. */
    public static RouterFunction<ServerResponse> of(AasEndpointHandler handler) {
        Objects.requireNonNull(handler, "handler");
        // OPTIONS is never claimed: Spring MVC's CORS and pre-flight handling (and the application's CORS
        // configuration) must keep working on API paths.
        return RouterFunctions.route(request -> !HttpMethod.OPTIONS.equals(request.method())
                && handler.matches(SpringAasRequests.rawPath(request)), request -> {
            var response = handler.handle(SpringAasRequests.from(request));
            var builder = ServerResponse.status(response.status());
            response.headers().forEach((name, values) -> builder.header(name, values.toArray(String[]::new)));
            return builder.build((servletRequest, servletResponse) -> {
                response.body().writeTo(servletResponse.getOutputStream());
                return null;
            });
        });
    }
}
