package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Parses the decoded path segments below an endpoint's base path into a {@link Route}. Ids are Base64URL-decoded
 * and idShort paths validated here, so that malformed ones are answered with 400 before any provider is asked.
 *
 * <p>A parser knows which of the APIs {@link #SHELLS}, {@link #AAS}, {@link #SUBMODELS} and
 * {@link #CONCEPT_DESCRIPTIONS} its endpoint serves; the paths of the others are unknown to it (and their
 * {@code /query/…} routes too), so that an adapter leaves them to the application.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class RouteParser {

    /** The AAS Repository: {@code /shells/…}. */
    public static final String SHELLS = "shells";
    /** The AAS Service form of a single-shell endpoint: {@code /aas/…}. */
    public static final String AAS = "aas";
    /** The Submodel Repository: {@code /submodels/…}. */
    public static final String SUBMODELS = "submodels";
    /** The Concept Description Repository: {@code /concept-descriptions/…}. */
    public static final String CONCEPT_DESCRIPTIONS = "concept-descriptions";

    /**
     * The V3.0 and V3.1 AAS Service YAMLs (IDTA-01002-3-0, tag v3.0.4, and IDTA-01002-3-1) spell
     * {@code POST /aas/submodels/{id}/submodel-elements/{idShortPath}/invoke-async} as {@code …/invoke-asnyc};
     * V3.0 and V3.1 endpoints serve that path as an alias. Its {@code $value} variant ({@code …/invoke-async/$value}
     * in both YAMLs), the other APIs and V3.2 have no typo.
     */
    private static final String INVOKE_ASYNC_TYPO = "invoke-asnyc";

    private static final Set<String> ALL = Set.of(SHELLS, AAS, SUBMODELS, CONCEPT_DESCRIPTIONS);

    private final ApiVersion apiVersion;
    private final Set<String> apis;

    /** A parser for every API, as for an endpoint that serves all of them. */
    public RouteParser(ApiVersion apiVersion) {
        this(apiVersion, ALL);
    }

    /**
     * @param apiVersion the endpoint's API version
     * @param apis       the APIs the endpoint serves, a subset of {@link #SHELLS}, {@link #AAS}, {@link #SUBMODELS},
     *                   {@link #CONCEPT_DESCRIPTIONS}
     */
    public RouteParser(ApiVersion apiVersion, Set<String> apis) {
        this.apiVersion = apiVersion;
        if (!ALL.containsAll(apis)) {
            throw new IllegalArgumentException("Unknown API in " + apis);
        }
        this.apis = Set.copyOf(apis);
    }

    /** The parser of an endpoint: its API version and the APIs it has providers (or the AAS Service form) for. */
    public static RouteParser of(AasEndpoint endpoint) {
        var apis = new HashSet<String>();
        if (endpoint.servesShellRepository()) {
            apis.add(SHELLS);
        }
        if (endpoint.hasAasService()) {
            apis.add(AAS);
        }
        if (!endpoint.submodelProviders().isEmpty()) {
            apis.add(SUBMODELS);
        }
        if (!endpoint.conceptDescriptionProviders().isEmpty()) {
            apis.add(CONCEPT_DESCRIPTIONS);
        }
        return new RouteParser(endpoint.apiVersion(), apis);
    }

    /**
     * Whether the segment is the first segment of an AAS API of any version: {@code shells}, {@code aas},
     * {@code submodels}, {@code concept-descriptions}, {@code description}, {@code serialization}, {@code query}.
     * Used for the overlap detection of endpoints, independently of what an endpoint serves.
     */
    public static boolean isApiRoot(String firstSegment) {
        return rootSince(firstSegment) != null;
    }

    /**
     * Whether the first segment below the base path belongs to an API root that this parser serves in its version:
     * {@code description} and {@code serialization} always, {@code query} from V3.1, the others if they are among the
     * parser's APIs.
     */
    public boolean claims(String firstSegment) {
        var since = rootSince(firstSegment);
        return since != null && apiVersion.isAtLeast(since)
                && (!ALL.contains(firstSegment) || apis.contains(firstSegment));
    }

    private static ApiVersion rootSince(String firstSegment) {
        return switch (firstSegment) {
            case SHELLS, AAS, SUBMODELS, CONCEPT_DESCRIPTIONS, "description", "serialization" -> ApiVersion.V3_0;
            case "query" -> ApiVersion.V3_1;
            default -> null;
        };
    }

    /**
     * @param s the decoded segments below the base path
     * @return the route, or empty if the path is not part of the API (404)
     * @throws BadRequestException if an id is not valid Base64URL or an idShort path is invalid
     */
    public Optional<Route> parse(List<String> s) {
        return parse(s, true);
    }

    /**
     * Only the shape of the path: kind and representation, without decoding ids and idShort paths (which stay
     * {@code null}), so that the method can be checked before malformed ids are reported. Never throws.
     *
     * @param s the decoded segments below the base path
     */
    public Optional<Route> shape(List<String> s) {
        return parse(s, false);
    }

    private Optional<Route> parse(List<String> s, boolean decode) {
        if (s.isEmpty() || !claims(s.getFirst())) {
            return Optional.empty();
        }
        var route = switch (s.getFirst()) {
            case "description" -> s.size() == 1 ? route(RouteKind.DESCRIPTION) : null;
            case "serialization" -> s.size() == 1 ? route(RouteKind.SERIALIZATION) : null;
            case "query" -> s.size() == 2 ? query(s.get(1)) : null;
            case SHELLS -> shells(s, decode);
            case AAS -> shell(Route.Scope.AAS, null, s.subList(1, s.size()), decode);
            case SUBMODELS -> submodels(s, decode);
            case CONCEPT_DESCRIPTIONS -> conceptDescriptions(s, decode);
            default -> null;
        };
        return Optional.ofNullable(route).filter(r -> apiVersion.isAtLeast(r.kind().since()));
    }

    private Route query(String api) {
        if (!apis.contains(api)) {
            return null;
        }
        return switch (api) {
            case SHELLS -> route(RouteKind.QUERY_SHELLS);
            case SUBMODELS -> route(RouteKind.QUERY_SUBMODELS);
            case CONCEPT_DESCRIPTIONS -> route(RouteKind.QUERY_CONCEPT_DESCRIPTIONS);
            default -> null;
        };
    }

    private Route shells(List<String> s, boolean decode) {
        if (s.size() == 1) {
            return route(RouteKind.SHELLS);
        }
        var second = s.get(1);
        if (s.size() == 2 && second.equals("$recent-changes")) {
            return route(RouteKind.SHELLS_RECENT_CHANGES);
        }
        if (Representation.ofSegment(second).isPresent()) {
            return s.size() == 2 && second.equals(Representation.REFERENCE.segment())
                    ? new Route(RouteKind.SHELLS, Representation.REFERENCE, null, null) : null;
        }
        var shellId = decode ? decodeId(second) : null;
        return shell(Route.Scope.SHELL, shellId, s.subList(2, s.size()), decode);
    }

    /** The resources of one shell; {@code rest} is the path after {@code /shells/{aasId}} or {@code /aas}. */
    private Route shell(Route.Scope scope, String shellId, List<String> rest, boolean decode) {
        if (rest.isEmpty()) {
            return shellRoute(RouteKind.SHELL, Representation.NORMAL, scope, shellId, null);
        }
        var first = rest.getFirst();
        if (rest.size() == 1) {
            return switch (first) {
                case "$reference" -> shellRoute(RouteKind.SHELL, Representation.REFERENCE, scope, shellId, null);
                case "$signed" -> scope == Route.Scope.SHELL
                        ? shellRoute(RouteKind.SHELL_SIGNED, Representation.NORMAL, scope, shellId, null) : null;
                case "$history" -> scope == Route.Scope.SHELL
                        ? shellRoute(RouteKind.SHELL_HISTORY, Representation.NORMAL, scope, shellId, null) : null;
                case "asset-information" ->
                        shellRoute(RouteKind.ASSET_INFORMATION, Representation.NORMAL, scope, shellId, null);
                case "submodel-refs" ->
                        shellRoute(RouteKind.SUBMODEL_REFS, Representation.NORMAL, scope, shellId, null);
                default -> null;
            };
        }
        if (rest.size() == 2 && first.equals("asset-information") && rest.get(1).equals("thumbnail")) {
            return shellRoute(RouteKind.THUMBNAIL, Representation.NORMAL, scope, shellId, null);
        }
        if (rest.size() == 2 && first.equals("submodel-refs")) {
            return shellRoute(RouteKind.SUBMODEL_REF, Representation.NORMAL, scope, shellId,
                    decode ? decodeId(rest.get(1)) : null);
        }
        if (first.equals("submodels") && Representation.ofSegment(rest.get(1)).isEmpty()
                && !rest.get(1).equals("$recent-changes")) {
            return submodel(scope, shellId, rest.get(1), rest.subList(2, rest.size()), decode);
        }
        return null;
    }

    private static Route shellRoute(RouteKind kind, Representation representation, Route.Scope scope, String shellId,
                                    String submodelId) {
        return new Route(kind, representation, scope, shellId, submodelId, null, null);
    }

    private Route submodels(List<String> s, boolean decode) {
        if (s.size() == 1) {
            return route(RouteKind.SUBMODELS);
        }
        var second = s.get(1);
        if (s.size() == 2 && second.equals("$recent-changes")) {
            return route(RouteKind.SUBMODELS_RECENT_CHANGES);
        }
        var listRepresentation = Representation.ofSegment(second);
        if (listRepresentation.isPresent()) {
            return s.size() == 2 ? new Route(RouteKind.SUBMODELS, listRepresentation.get(), null, null) : null;
        }
        return submodel(Route.Scope.REPOSITORY, null, second, s.subList(2, s.size()), decode);
    }

    /**
     * One submodel and its elements; {@code rest} is the path after {@code …/submodels/{id}}. {@code $signed} and
     * {@code $history} exist at the top level only.
     */
    private Route submodel(Route.Scope scope, String shellId, String idSegment, List<String> rest, boolean decode) {
        var id = decode ? decodeId(idSegment) : null;
        if (rest.isEmpty()) {
            return new Route(RouteKind.SUBMODEL, Representation.NORMAL, scope, shellId, id, null, null);
        }
        var first = rest.getFirst();
        if (rest.size() == 1) {
            if (scope == Route.Scope.REPOSITORY && first.equals("$signed")) {
                return new Route(RouteKind.SUBMODEL_SIGNED, Representation.NORMAL, scope, shellId, id, null, null);
            }
            if (scope == Route.Scope.REPOSITORY && first.equals("$history")) {
                return new Route(RouteKind.SUBMODEL_HISTORY, Representation.NORMAL, scope, shellId, id, null, null);
            }
            if (first.equals("submodel-elements")) {
                return new Route(RouteKind.ELEMENTS, Representation.NORMAL, scope, shellId, id, null, null);
            }
            return Representation.ofSegment(first)
                    .map(r -> new Route(RouteKind.SUBMODEL, r, scope, shellId, id, null, null)).orElse(null);
        }
        if (!first.equals("submodel-elements")) {
            return null;
        }
        return elements(scope, shellId, id, rest.subList(1, rest.size()), decode);
    }

    private Route elements(Route.Scope scope, String shellId, String id, List<String> s, boolean decode) {
        var first = s.getFirst();
        var listRepresentation = Representation.ofSegment(first);
        if (listRepresentation.isPresent()) {
            return s.size() == 1
                    ? new Route(RouteKind.ELEMENTS, listRepresentation.get(), scope, shellId, id, null, null) : null;
        }
        var path = decode ? parsePath(first) : null;
        if (s.size() == 1) {
            return element(RouteKind.ELEMENT, Representation.NORMAL, scope, shellId, id, path);
        }
        var rest = s.subList(1, s.size());
        var next = rest.getFirst();
        if (rest.size() == 1) {
            if (next.equals("attachment")) {
                return element(RouteKind.ATTACHMENT, Representation.NORMAL, scope, shellId, id, path);
            }
            if (next.equals("invoke") || next.equals("invoke-async")) {
                return element(invokeKind(next), Representation.NORMAL, scope, shellId, id, path);
            }
            if (next.equals(INVOKE_ASYNC_TYPO) && scope == Route.Scope.AAS
                    && !apiVersion.isAtLeast(ApiVersion.V3_2)) {
                return element(RouteKind.INVOKE_ASYNC, Representation.NORMAL, scope, shellId, id, path);
            }
            return Representation.ofSegment(next)
                    .map(r -> element(RouteKind.ELEMENT, r, scope, shellId, id, path)).orElse(null);
        }
        if (rest.size() == 2 && (next.equals("invoke") || next.equals("invoke-async"))
                && rest.get(1).equals("$value")) {
            return element(invokeKind(next), Representation.VALUE, scope, shellId, id, path);
        }
        if (rest.size() == 2 && next.equals("operation-status")) {
            return new Route(RouteKind.OPERATION_STATUS, Representation.NORMAL, scope, shellId, id, path, null,
                    rest.get(1));
        }
        if (next.equals("operation-results") && (rest.size() == 2
                || (rest.size() == 3 && rest.get(2).equals("$value")))) {
            return new Route(RouteKind.OPERATION_RESULT,
                    rest.size() == 3 ? Representation.VALUE : Representation.NORMAL, scope, shellId, id, path, null,
                    rest.get(1));
        }
        return null;
    }

    private static RouteKind invokeKind(String segment) {
        return segment.equals("invoke") ? RouteKind.INVOKE : RouteKind.INVOKE_ASYNC;
    }

    private static Route element(RouteKind kind, Representation representation, Route.Scope scope, String shellId,
                                 String id, IdShortPath path) {
        return new Route(kind, representation, scope, shellId, id, path, null);
    }

    private Route conceptDescriptions(List<String> s, boolean decode) {
        if (s.size() == 1) {
            return route(RouteKind.CONCEPT_DESCRIPTIONS);
        }
        var second = s.get(1);
        if (s.size() == 2 && second.equals("$recent-changes")) {
            return route(RouteKind.CONCEPT_DESCRIPTIONS_RECENT_CHANGES);
        }
        if (Representation.ofSegment(second).isPresent() || s.size() > 3) {
            return null;
        }
        var id = decode ? decodeId(second) : null;
        if (s.size() == 2) {
            return new Route(RouteKind.CONCEPT_DESCRIPTION, Representation.NORMAL, Route.Scope.REPOSITORY, null, null,
                    null, id);
        }
        return s.get(2).equals("$signed") ? new Route(RouteKind.CONCEPT_DESCRIPTION_SIGNED, Representation.NORMAL,
                Route.Scope.REPOSITORY, null, null, null, id) : null;
    }

    private static Route route(RouteKind kind) {
        return new Route(kind, Representation.NORMAL, null, null);
    }

    private static String decodeId(String segment) {
        String id;
        try {
            id = IdEncoder.decodeStrict(segment);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Invalid identifier '" + segment + "': not Base64URL-encoded UTF-8 text", e);
        }
        if (id.isBlank()) {
            throw new BadRequestException("Invalid identifier '" + segment + "': empty after decoding");
        }
        return id;
    }

    private static IdShortPath parsePath(String segment) {
        try {
            return IdShortPath.parse(segment);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException(e.getMessage(), e);
        }
    }
}
