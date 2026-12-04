package org.eclipse.slm.aas.clients.core.http;

import org.eclipse.slm.aas.clients.core.modifier.Modifiers;
import org.eclipse.slm.aas.clients.core.modifier.Modifiers.Level;

import java.util.Objects;
import java.util.Set;

/**
 * Checks {@link Modifiers} against what an endpoint of the AAS API allows, before a request is sent.
 *
 * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
 */
public final class ModifierChecks {

    private ModifierChecks() {
    }

    /**
     * @param modifiers     the modifiers to check
     * @param endpoint      endpoint name for the error message, e.g. {@code GET /submodel/$path}
     * @param allowedLevels the levels the endpoint accepts (empty: no {@code level} parameter)
     * @param extentAllowed whether the endpoint accepts {@code extent}
     * @return {@code modifiers}
     * @throws NullPointerException     if {@code modifiers} is {@code null}
     * @throws IllegalArgumentException if a modifier is set that the endpoint does not accept
     */
    public static Modifiers check(Modifiers modifiers, String endpoint, Set<Level> allowedLevels,
                                  boolean extentAllowed) {
        Objects.requireNonNull(modifiers, "modifiers");
        var level = modifiers.level();
        if (level != null && !allowedLevels.contains(level)) {
            throw new IllegalArgumentException(endpoint + " does not accept level=" + level.value()
                    + (allowedLevels.isEmpty() ? "" : "; allowed: " + allowedLevels.stream().map(Level::value).toList()));
        }
        if (modifiers.extent() != null && !extentAllowed) {
            throw new IllegalArgumentException(endpoint + " does not accept extent=" + modifiers.extent().value());
        }
        return modifiers;
    }
}
