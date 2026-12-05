package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.slm.aas.server.core.provider.IdShortPath;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A parsed request path below an endpoint's base path.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 *
 * @param kind                 the resource
 * @param representation       the representation modifier ({@code $value}, …); {@link Representation#NORMAL} if none
 * @param scope                where the resource sits: at the top level, below {@code /shells/{aasId}} or below
 *                             {@code /aas}
 * @param shellId              the decoded shell id of {@link Scope#SHELL} routes, otherwise {@code null}
 * @param submodelId           the decoded submodel id, or {@code null}
 * @param idShortPath          the element path, or {@code null}
 * @param conceptDescriptionId the decoded concept description id, or {@code null}
 * @param handleId             the handle of {@code operation-status/{handleId}} and {@code operation-results/{handleId}}
 *                             (the raw path segment), or {@code null}
 */
public record Route(RouteKind kind, Representation representation, Scope scope, String shellId, String submodelId,
                    IdShortPath idShortPath, String conceptDescriptionId, String handleId) {

    /** Where a resource sits in the path. */
    public enum Scope {
        /** At the top level: {@code /shells}, {@code /submodels/{id}/…}, {@code /concept-descriptions/…}. */
        REPOSITORY("", "/shells/{aasId}"),
        /** Below {@code /shells/{aasId}}: the shell's resources and the superpath {@code …/submodels/{id}/…}. */
        SHELL("/shells/{aasId}", "/shells/{aasId}"),
        /** Below {@code /aas}, the AAS Service form of a single-shell endpoint. */
        AAS("/aas", "/aas");

        private final String prefix;
        private final String shell;

        Scope(String prefix, String shell) {
            this.prefix = prefix;
            this.shell = shell;
        }
    }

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
        Objects.requireNonNull(scope, "scope");
    }

    /** A route without handle id. */
    public Route(RouteKind kind, Representation representation, Scope scope, String shellId, String submodelId,
                 IdShortPath idShortPath, String conceptDescriptionId) {
        this(kind, representation, scope, shellId, submodelId, idShortPath, conceptDescriptionId, null);
    }

    /** A top-level ({@link Scope#REPOSITORY}) route of the Submodel Repository, as in phase 2. */
    public Route(RouteKind kind, Representation representation, String submodelId, IdShortPath idShortPath) {
        this(kind, representation, Scope.REPOSITORY, null, submodelId, idShortPath, null);
    }

    /**
     * The HTTP methods the specification defines for this path, with {@code HEAD} after every {@code GET} (the
     * server answers HEAD wherever it answers GET). Representations other than NORMAL have GET, and PATCH for
     * {@code $metadata} and {@code $value} of submodels and elements; {@code invoke[-async]/$value} has POST.
     * {@code /aas} has no DELETE.
     */
    public List<String> methods() {
        List<String> defined;
        if (representation == Representation.NORMAL || kind == RouteKind.INVOKE || kind == RouteKind.INVOKE_ASYNC) {
            defined = kind == RouteKind.SHELL && scope == Scope.AAS ? List.of("GET", "PUT") : kind.methods();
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

    /** How an endpoint without optional capabilities answers {@code method} on this route; {@code HEAD} like GET. */
    public Disposition disposition(String method) {
        return disposition(method, Capabilities.NONE);
    }

    /**
     * How an endpoint with these capabilities answers {@code method} on this route: 405 if the specification does
     * not define the method for the path, served if every endpoint serves it ({@link RouteKind#served()}) or a
     * provider of the endpoint has the capability for it, otherwise 501. Whether the provider of the addressed
     * resource has the capability is checked later, per request.
     */
    public Disposition disposition(String method, Capabilities capabilities) {
        if (!methods().contains(method)) {
            return Disposition.NOT_ALLOWED;
        }
        var effective = method.equals("HEAD") ? "GET" : method;
        return kind.served().contains(effective) || capabilities.serves(this, effective) ? Disposition.SERVE
                : Disposition.NOT_IMPLEMENTED;
    }

    /** Whether the route is a paged list ({@code limit} and {@code cursor} apply). */
    public boolean isList() {
        return switch (kind) {
            case SHELLS, SUBMODEL_REFS, SUBMODELS, ELEMENTS, CONCEPT_DESCRIPTIONS -> true;
            default -> false;
        };
    }

    /** E.g. {@code GET /shells/{aasId}/submodels/{id}/$value}, for error messages. */
    public String describe(String method) {
        var submodel = scope.prefix + "/submodels/{id}";
        var element = submodel + "/submodel-elements/{idShortPath}";
        var path = switch (kind) {
            case DESCRIPTION -> "/description";
            case SERIALIZATION -> "/serialization";
            case QUERY_SHELLS -> "/query/shells";
            case QUERY_SUBMODELS -> "/query/submodels";
            case QUERY_CONCEPT_DESCRIPTIONS -> "/query/concept-descriptions";
            case SHELLS -> "/shells";
            case SHELLS_RECENT_CHANGES -> "/shells/$recent-changes";
            case SHELL -> scope.shell;
            case SHELL_SIGNED -> scope.shell + "/$signed";
            case SHELL_HISTORY -> scope.shell + "/$history";
            case ASSET_INFORMATION -> scope.shell + "/asset-information";
            case THUMBNAIL -> scope.shell + "/asset-information/thumbnail";
            case SUBMODEL_REFS -> scope.shell + "/submodel-refs";
            case SUBMODEL_REF -> scope.shell + "/submodel-refs/{submodelId}";
            case SUBMODELS -> "/submodels";
            case SUBMODELS_RECENT_CHANGES -> "/submodels/$recent-changes";
            case SUBMODEL -> submodel;
            case SUBMODEL_SIGNED -> submodel + "/$signed";
            case SUBMODEL_HISTORY -> submodel + "/$history";
            case ELEMENTS -> submodel + "/submodel-elements";
            case ELEMENT -> element;
            case ATTACHMENT -> element + "/attachment";
            case INVOKE -> element + "/invoke";
            case INVOKE_ASYNC -> element + "/invoke-async";
            case OPERATION_STATUS -> element + "/operation-status/{handleId}";
            case OPERATION_RESULT -> element + "/operation-results/{handleId}";
            case CONCEPT_DESCRIPTIONS -> "/concept-descriptions";
            case CONCEPT_DESCRIPTIONS_RECENT_CHANGES -> "/concept-descriptions/$recent-changes";
            case CONCEPT_DESCRIPTION -> "/concept-descriptions/{cdId}";
            case CONCEPT_DESCRIPTION_SIGNED -> "/concept-descriptions/{cdId}/$signed";
        };
        return method + " " + path + (representation == Representation.NORMAL ? "" : "/" + representation.segment());
    }
}
