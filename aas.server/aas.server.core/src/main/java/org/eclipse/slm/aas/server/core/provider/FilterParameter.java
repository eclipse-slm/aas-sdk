package org.eclipse.slm.aas.server.core.provider;

/**
 * Query parameters of the list endpoints that a provider may apply itself (see
 * {@link SubmodelProvider#supportedFilters()}, {@link ShellProvider#supportedFilters()} and
 * {@link ConceptDescriptionProvider#supportedFilters()}). The SDK applies every filter a provider does not declare to
 * that provider's results.
 */
public enum FilterParameter {
    /** {@code semanticId} of {@code GET /submodels}. */
    SEMANTIC_ID,
    /** {@code idShort} of {@code GET /submodels}, {@code GET /shells} and {@code GET /concept-descriptions}. */
    ID_SHORT,
    /** {@code assetIds} of {@code GET /shells}. */
    ASSET_IDS,
    /** {@code isCaseOf} of {@code GET /concept-descriptions}. */
    IS_CASE_OF,
    /** {@code dataSpecificationRef} of {@code GET /concept-descriptions}. */
    DATA_SPECIFICATION_REF
}
