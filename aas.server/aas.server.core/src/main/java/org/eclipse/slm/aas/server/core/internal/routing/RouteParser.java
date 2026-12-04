package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;

import java.util.List;
import java.util.Optional;

/**
 * Parses the decoded path segments below an endpoint's base path into a {@link Route}. Ids are Base64URL-decoded
 * and idShort paths validated here, so that malformed ones are answered with 400 before any provider is asked.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class RouteParser {

    private final ApiVersion apiVersion;

    public RouteParser(ApiVersion apiVersion) {
        this.apiVersion = apiVersion;
    }

    /** Whether the segment is the first segment of an AAS API of any version served by this phase. */
    public static boolean isApiRoot(String firstSegment) {
        return rootSince(firstSegment) != null;
    }

    /**
     * Whether the first segment below the base path belongs to an API root that exists in this parser's version:
     * {@code query} exists from V3.1, so a V3.0 endpoint does not claim {@code {base}/query/**}.
     */
    public boolean claims(String firstSegment) {
        var since = rootSince(firstSegment);
        return since != null && apiVersion.isAtLeast(since);
    }

    private static ApiVersion rootSince(String firstSegment) {
        return switch (firstSegment) {
            case "submodels", "description", "serialization" -> ApiVersion.V3_0;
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
        if (s.isEmpty()) {
            return Optional.empty();
        }
        var route = switch (s.getFirst()) {
            case "description" -> s.size() == 1 ? route(RouteKind.DESCRIPTION, null) : null;
            case "serialization" -> s.size() == 1 ? route(RouteKind.SERIALIZATION, null) : null;
            case "query" -> s.size() == 2 && s.get(1).equals("submodels") ? route(RouteKind.QUERY_SUBMODELS, null) : null;
            case "submodels" -> submodels(s, decode);
            default -> null;
        };
        return Optional.ofNullable(route).filter(r -> apiVersion.isAtLeast(r.kind().since()));
    }

    private Route submodels(List<String> s, boolean decode) {
        if (s.size() == 1) {
            return route(RouteKind.SUBMODELS, null);
        }
        var second = s.get(1);
        if (s.size() == 2 && second.equals("$recent-changes")) {
            return route(RouteKind.SUBMODELS_RECENT_CHANGES, null);
        }
        var listRepresentation = Representation.ofSegment(second);
        if (listRepresentation.isPresent()) {
            return s.size() == 2 ? new Route(RouteKind.SUBMODELS, listRepresentation.get(), null, null) : null;
        }
        var id = decode ? decodeId(second) : null;
        if (s.size() == 2) {
            return route(RouteKind.SUBMODEL, id);
        }
        var third = s.get(2);
        if (s.size() == 3) {
            if (third.equals("$signed")) {
                return route(RouteKind.SUBMODEL_SIGNED, id);
            }
            if (third.equals("$history")) {
                return route(RouteKind.SUBMODEL_HISTORY, id);
            }
            if (third.equals("submodel-elements")) {
                return route(RouteKind.ELEMENTS, id);
            }
            return Representation.ofSegment(third).map(r -> new Route(RouteKind.SUBMODEL, r, id, null)).orElse(null);
        }
        if (!third.equals("submodel-elements")) {
            return null;
        }
        return elements(id, s.subList(3, s.size()), decode);
    }

    private Route elements(String id, List<String> s, boolean decode) {
        var first = s.getFirst();
        var listRepresentation = Representation.ofSegment(first);
        if (listRepresentation.isPresent()) {
            return s.size() == 1 ? new Route(RouteKind.ELEMENTS, listRepresentation.get(), id, null) : null;
        }
        var path = decode ? parsePath(first) : null;
        if (s.size() == 1) {
            return new Route(RouteKind.ELEMENT, Representation.NORMAL, id, path);
        }
        var rest = s.subList(1, s.size());
        var next = rest.getFirst();
        if (rest.size() == 1) {
            if (next.equals("attachment")) {
                return new Route(RouteKind.ATTACHMENT, Representation.NORMAL, id, path);
            }
            if (next.equals("invoke") || next.equals("invoke-async")) {
                return new Route(RouteKind.INVOKE, Representation.NORMAL, id, path);
            }
            return Representation.ofSegment(next).map(r -> new Route(RouteKind.ELEMENT, r, id, path)).orElse(null);
        }
        if (rest.size() == 2 && (next.equals("invoke") || next.equals("invoke-async"))
                && rest.get(1).equals("$value")) {
            return new Route(RouteKind.INVOKE, Representation.VALUE, id, path);
        }
        if (rest.size() == 2 && next.equals("operation-status")) {
            return new Route(RouteKind.OPERATION_STATUS, Representation.NORMAL, id, path);
        }
        if (next.equals("operation-results") && (rest.size() == 2
                || (rest.size() == 3 && rest.get(2).equals("$value")))) {
            return new Route(RouteKind.OPERATION_RESULT,
                    rest.size() == 3 ? Representation.VALUE : Representation.NORMAL, id, path);
        }
        return null;
    }

    private static Route route(RouteKind kind, String id) {
        return new Route(kind, Representation.NORMAL, id, null);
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
