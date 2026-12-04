package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.slm.aas.server.core.provider.IdShortPath;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A parsed request path below an endpoint's base path.
 *
 * @param kind           the resource
 * @param representation the representation modifier ({@code $value}, …); {@link Representation#NORMAL} if none
 * @param submodelId     the decoded submodel id, or {@code null}
 * @param idShortPath    the element path, or {@code null}
 */
public record Route(RouteKind kind, Representation representation, String submodelId, IdShortPath idShortPath) {

    /** How the server answers a method on a route. */
    public enum Disposition {
        /** Served. */
        SERVE,
        /** Defined by the specification, not implemented by this server: 501. */
        NOT_IMPLEMENTED,
        /** Not defined for this path: 405. */
        NOT_ALLOWED
    }

    public Route {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(representation, "representation");
    }

    /**
     * The HTTP methods the specification defines for this path, with {@code HEAD} after every {@code GET} (the
     * server answers HEAD wherever it answers GET). Representations other than NORMAL have GET, and PATCH for
     * {@code $metadata} and {@code $value} of submodels and elements.
     */
    public List<String> methods() {
        List<String> defined;
        if (representation == Representation.NORMAL) {
            defined = kind.methods();
        } else {
            var patchable = (kind == RouteKind.SUBMODEL || kind == RouteKind.ELEMENT)
                    && (representation == Representation.METADATA || representation == Representation.VALUE);
            defined = patchable ? List.of("GET", "PATCH") : List.of("GET");
        }
        var result = new ArrayList<String>();
        for (var method : defined) {
            result.add(method);
            if (method.equals("GET")) {
                result.add("HEAD");
            }
        }
        return List.copyOf(result);
    }

    /** How the server answers {@code method} on this route; {@code HEAD} like {@code GET}. */
    public Disposition disposition(String method) {
        if (!methods().contains(method)) {
            return Disposition.NOT_ALLOWED;
        }
        var effective = method.equals("HEAD") ? "GET" : method;
        return kind.served().contains(effective) ? Disposition.SERVE : Disposition.NOT_IMPLEMENTED;
    }

    /** Whether the route is a paged list ({@code limit} and {@code cursor} apply). */
    public boolean isList() {
        return kind == RouteKind.SUBMODELS || kind == RouteKind.ELEMENTS;
    }

    /** E.g. {@code GET /submodels/{id}/$value}, for error messages. */
    public String describe(String method) {
        var path = switch (kind) {
            case DESCRIPTION -> "/description";
            case SERIALIZATION -> "/serialization";
            case QUERY_SUBMODELS -> "/query/submodels";
            case SUBMODELS -> "/submodels";
            case SUBMODELS_RECENT_CHANGES -> "/submodels/$recent-changes";
            case SUBMODEL -> "/submodels/{id}";
            case SUBMODEL_SIGNED -> "/submodels/{id}/$signed";
            case SUBMODEL_HISTORY -> "/submodels/{id}/$history";
            case ELEMENTS -> "/submodels/{id}/submodel-elements";
            case ELEMENT -> "/submodels/{id}/submodel-elements/{idShortPath}";
            case ATTACHMENT -> "/submodels/{id}/submodel-elements/{idShortPath}/attachment";
            case INVOKE -> "/submodels/{id}/submodel-elements/{idShortPath}/invoke";
            case OPERATION_STATUS -> "/submodels/{id}/submodel-elements/{idShortPath}/operation-status/{handleId}";
            case OPERATION_RESULT -> "/submodels/{id}/submodel-elements/{idShortPath}/operation-results/{handleId}";
        };
        return method + " " + path + (representation == Representation.NORMAL ? "" : "/" + representation.segment());
    }
}
