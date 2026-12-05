package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.slm.aas.core.modifier.ModifierChecks;
import org.eclipse.slm.aas.core.modifier.Modifiers;
import org.eclipse.slm.aas.core.modifier.Modifiers.Extent;
import org.eclipse.slm.aas.core.modifier.Modifiers.Level;
import org.eclipse.slm.aas.server.core.error.BadRequestException;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The {@code level} and {@code extent} query parameters each read route accepts, from the Submodel Repository
 * read profile (SSP-002) of V3.0.4, V3.1.3 and V3.2.0, which agree:
 *
 * <table>
 *   <caption>Allowed modifiers</caption>
 *   <tr><th>Representation</th><th>{@code /submodels}, {@code …/submodel-elements} (lists)</th>
 *       <th>{@code /submodels/{id}}, {@code …/{idShortPath}}</th></tr>
 *   <tr><td>normal, {@code $value}</td><td>level deep|core, extent</td><td>level deep|core, extent</td></tr>
 *   <tr><td>{@code $metadata}</td><td>none</td><td>none</td></tr>
 *   <tr><td>{@code $reference}</td><td>level core</td><td>none</td></tr>
 *   <tr><td>{@code $path}</td><td>level deep|core</td><td>level deep|core</td></tr>
 * </table>
 *
 * <p><b>Writes</b> ({@code PUT}, {@code POST}, {@code PATCH}, {@code DELETE}): {@code level} (deep|core) is accepted on
 * {@code PUT} and {@code PATCH} of submodels and elements (including {@code $metadata} and {@code $value}), as the
 * union of the Submodel Service and Submodel Repository YAMLs, and has no effect; {@code extent} is never accepted;
 * other writes accept no modifier. The same holds in V3.0, V3.1 and V3.2.
 *
 * <p>{@code …/attachment}, {@code invoke}, {@code invoke-async}, {@code operation-status} and
 * {@code operation-results} accept none, and neither do the resources of shells ({@code /shells},
 * {@code /shells/{aasId}}, {@code asset-information}, {@code submodel-refs}, their {@code $reference}) and of concept
 * descriptions, whose operations define no {@code level} or {@code extent}. Any other modifier, or an unknown value,
 * is answered with 400.
 *
 * <p>Below {@code /shells/{aasId}/submodels/{id}} and {@code /aas/submodels/{id}} the IDTA YAML files (V3.1, V3.2)
 * differ slightly from the Submodel Repository: {@code level} on the {@code $reference} of a submodel (AAS Service)
 * and of an element (AAS Repository), {@code extent} on {@code /submodel-elements/$path} (AAS Repository), and no
 * {@code extent} on the element list's {@code $value} (AAS Repository) or the element's {@code $value} (AAS
 * Service). The superpaths accept the union of these and the table above, because the SDK clients (bound
 * {@code SubmodelServiceClient}s) send the Submodel Service modifiers there; the extra modifiers change nothing
 * ({@code $reference} is always core, {@code $path} has no Blob values).
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class ModifierRules {

    private static final Set<Level> ALL = EnumSet.allOf(Level.class);
    private static final Set<Level> CORE = EnumSet.of(Level.CORE);
    private static final Set<Level> NONE = EnumSet.noneOf(Level.class);

    private ModifierRules() {
    }

    /**
     * Reads {@code level} and {@code extent} from the query and checks them against the route.
     *
     * @throws BadRequestException for an unknown value, a repeated parameter or a modifier the route does not accept
     */
    public static Modifiers parse(Route route, Map<String, List<String>> query, String method) {
        var level = single(query, "level");
        var extent = single(query, "extent");
        var modifiers = new Modifiers(level == null ? null : level(level), extent == null ? null : extent(extent));
        var allowed = allowed(route, method);
        try {
            return ModifierChecks.check(modifiers, route.describe(method), allowed.levels(), allowed.extent());
        } catch (IllegalArgumentException e) {
            throw new BadRequestException(e.getMessage(), e);
        }
    }

    /**
     * The modifiers {@code method} ({@code HEAD} like {@code GET}) accepts on the route, as in the table above.
     *
     * @param levels the accepted {@code level} values (empty: none)
     * @param extent whether {@code extent} is accepted
     */
    public record Allowed(Set<Level> levels, boolean extent) {

        public Allowed {
            levels = Set.copyOf(levels);
        }
    }

    /** The modifiers {@code method} accepts on the route. */
    public static Allowed allowed(Route route, String method) {
        var list = route.isList();
        var nested = route.scope() != Route.Scope.REPOSITORY;
        var noModifiers = switch (route.kind()) {
            case ATTACHMENT, INVOKE, INVOKE_ASYNC, OPERATION_STATUS, OPERATION_RESULT -> true;
            default -> !route.kind().isSubmodelResource();
        };
        if (!method.equals("GET") && !method.equals("HEAD")) {
            var levelAllowed = (method.equals("PUT") || method.equals("PATCH"))
                    && (route.kind() == RouteKind.SUBMODEL || route.kind() == RouteKind.ELEMENT);
            return new Allowed(levelAllowed ? ALL : NONE, false);
        }
        var levels = noModifiers ? NONE : switch (route.representation()) {
            case NORMAL, VALUE, PATH -> ALL;
            case METADATA -> NONE;
            case REFERENCE -> list || nested ? CORE : NONE;
        };
        var extentAllowed = !noModifiers && (route.representation() == Representation.NORMAL
                || route.representation() == Representation.VALUE
                || (nested && route.kind() == RouteKind.ELEMENTS && route.representation() == Representation.PATH));
        return new Allowed(levels, extentAllowed);
    }

    private static String single(Map<String, List<String>> query, String name) {
        var values = query.getOrDefault(name, List.of());
        if (values.size() > 1) {
            throw new BadRequestException("Query parameter '" + name + "' must not be repeated");
        }
        return values.isEmpty() ? null : values.getFirst();
    }

    private static Level level(String value) {
        for (var level : Level.values()) {
            if (level.value().equals(value)) {
                return level;
            }
        }
        throw new BadRequestException("Invalid level '" + value + "'; allowed: deep, core");
    }

    private static Extent extent(String value) {
        for (var extent : Extent.values()) {
            if (extent.value().equals(value)) {
                return extent;
            }
        }
        throw new BadRequestException("Invalid extent '" + value + "'; allowed: withBlobValue, withoutBlobValue");
    }
}
