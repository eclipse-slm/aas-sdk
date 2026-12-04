package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.Key;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;

import java.util.Objects;

/**
 * The filter query parameters of {@code GET /submodels} and its representations, already decoded.
 *
 * @param semanticId the value of a key of the submodel's {@code semanticId} (the query parameter carries its
 *                   Base64URL, as the clients and BaSyx send it), or {@code null} for no filter
 * @param idShort    the submodel's idShort, or {@code null} for no filter
 */
public record SubmodelFilter(String semanticId, String idShort) {

    private static final SubmodelFilter NONE = new SubmodelFilter(null, null);

    public static SubmodelFilter none() {
        return NONE;
    }

    /** Whether no filter is set. */
    public boolean isEmpty() {
        return semanticId == null && idShort == null;
    }

    /**
     * Whether a submodel passes the filters selected by {@code apply}: {@code semanticId} matches if any key of
     * the submodel's semanticId has this value; {@code idShort} must be equal.
     */
    public boolean matches(Submodel submodel, boolean applySemanticId, boolean applyIdShort) {
        Objects.requireNonNull(submodel, "submodel");
        if (applySemanticId && semanticId != null) {
            var reference = submodel.getSemanticId();
            if (reference == null || reference.getKeys() == null
                    || reference.getKeys().stream().map(Key::getValue).noneMatch(semanticId::equals)) {
                return false;
            }
        }
        return !applyIdShort || idShort == null || idShort.equals(submodel.getIdShort());
    }
}
