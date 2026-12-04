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
 * <p>{@code …/attachment} accepts none. Any other modifier, or an unknown value, is answered with 400.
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
        var list = route.isList();
        var noModifiers = route.kind() == RouteKind.ATTACHMENT;
        var levels = noModifiers ? NONE : switch (route.representation()) {
            case NORMAL, VALUE, PATH -> ALL;
            case METADATA -> NONE;
            case REFERENCE -> list ? CORE : NONE;
        };
        var extentAllowed = !noModifiers && (route.representation() == Representation.NORMAL
                || route.representation() == Representation.VALUE);
        try {
            return ModifierChecks.check(modifiers, route.describe(method), levels, extentAllowed);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException(e.getMessage(), e);
        }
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
