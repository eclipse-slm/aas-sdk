package org.eclipse.slm.aas.server.core.provider;

/**
 * Query parameters of the list endpoints that a provider may apply itself (see
 * {@link SubmodelProvider#supportedFilters()}). The SDK applies every filter a provider does not declare to that
 * provider's results.
 */
public enum FilterParameter {
    /** {@code semanticId} of {@code GET /submodels}. */
    SEMANTIC_ID,
    /** {@code idShort} of {@code GET /submodels} (and, from phase 3, of {@code GET /shells}). */
    ID_SHORT
}
