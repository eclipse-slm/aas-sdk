package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

import org.eclipse.slm.aas.clients.core.profile.ServiceOperation;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Operations of the Concept Description Repository Service Specification (named after the spec's operationIds).
 * {@code GET /description} is always allowed and therefore not listed.
 */
public enum ConceptDescriptionRepositoryOperation implements ServiceOperation {

    GET_ALL_CONCEPT_DESCRIPTIONS(ApiVersion.V3_0),
    POST_CONCEPT_DESCRIPTION(ApiVersion.V3_0),
    GET_CONCEPT_DESCRIPTION_BY_ID(ApiVersion.V3_0),
    PUT_CONCEPT_DESCRIPTION_BY_ID(ApiVersion.V3_0),
    DELETE_CONCEPT_DESCRIPTION_BY_ID(ApiVersion.V3_0),
    GENERATE_SERIALIZATION_BY_IDS(ApiVersion.V3_0),
    /** POST /query/concept-descriptions (Query profile). */
    QUERY_CONCEPT_DESCRIPTIONS(ApiVersion.V3_1),
    /** GET /concept-descriptions/$recent-changes (Full profile, V3.2). */
    GET_ALL_CONCEPT_DESCRIPTION_RECENT_CHANGES(ApiVersion.V3_2),
    /** GET /concept-descriptions/{id}/$signed (Signature profile). */
    GET_CONCEPT_DESCRIPTION_BY_ID_SIGNED(ApiVersion.V3_2);

    /** SSP-001 Full, V3.0 and V3.1. */
    static final Set<ConceptDescriptionRepositoryOperation> FULL = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_CONCEPT_DESCRIPTIONS, POST_CONCEPT_DESCRIPTION, GET_CONCEPT_DESCRIPTION_BY_ID,
            PUT_CONCEPT_DESCRIPTION_BY_ID, DELETE_CONCEPT_DESCRIPTION_BY_ID, GENERATE_SERIALIZATION_BY_IDS));

    /** SSP-001 Full, V3.2: adds GET /concept-descriptions/$recent-changes. */
    static final Set<ConceptDescriptionRepositoryOperation> FULL_V3_2;

    static {
        var full = EnumSet.copyOf(FULL);
        full.add(GET_ALL_CONCEPT_DESCRIPTION_RECENT_CHANGES);
        FULL_V3_2 = Collections.unmodifiableSet(full);
    }

    /** SSP-002 Query (V3.1+). */
    static final Set<ConceptDescriptionRepositoryOperation> QUERY = Collections.unmodifiableSet(
            EnumSet.of(QUERY_CONCEPT_DESCRIPTIONS));

    /** SSP-003 Signature (V3.2). */
    static final Set<ConceptDescriptionRepositoryOperation> SIGNATURE = Collections.unmodifiableSet(
            EnumSet.of(GET_CONCEPT_DESCRIPTION_BY_ID_SIGNED));

    private final ApiVersion since;

    ConceptDescriptionRepositoryOperation(ApiVersion since) {
        this.since = since;
    }

    @Override
    public ApiVersion since() {
        return since;
    }
}
