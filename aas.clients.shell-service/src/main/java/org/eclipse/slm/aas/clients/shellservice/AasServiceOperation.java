package org.eclipse.slm.aas.clients.shellservice;

import org.eclipse.slm.aas.clients.core.profile.ServiceOperation;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Operations of the Asset Administration Shell Service Specification on the shell itself (named after the spec's
 * operationIds). The operations under {@code /aas/submodels/{submodelIdentifier}} are Submodel Service operations
 * and are checked by the {@code SubmodelServiceClient} returned from {@link AasServiceClient#submodel(String)};
 * only {@code DeleteSubmodelById} has no Submodel Service counterpart and is listed here. Every operation exists
 * since V3.0; {@code GET /description} is always allowed and therefore not listed.
 *
 * <p>V3.0's {@code DELETE /aas} (removed in V3.0.1) is intentionally not supported: no later version offers it,
 * and deleting a shell belongs to the AAS Repository.
 */
public enum AasServiceOperation implements ServiceOperation {

    GET_ASSET_ADMINISTRATION_SHELL,
    PUT_ASSET_ADMINISTRATION_SHELL,
    GET_ASSET_ADMINISTRATION_SHELL_REFERENCE,
    GET_ASSET_INFORMATION,
    PUT_ASSET_INFORMATION,
    GET_THUMBNAIL,
    PUT_THUMBNAIL,
    DELETE_THUMBNAIL,
    GET_ALL_SUBMODEL_REFERENCES,
    POST_SUBMODEL_REFERENCE,
    DELETE_SUBMODEL_REFERENCE,
    DELETE_SUBMODEL_BY_ID,
    GENERATE_SERIALIZATION_BY_IDS;

    /** SSP-001 (Full profile): every operation. */
    static final Set<AasServiceOperation> FULL = Collections.unmodifiableSet(EnumSet.allOf(AasServiceOperation.class));

    /** SSP-002 (Read profile): every GET. */
    static final Set<AasServiceOperation> READ = Collections.unmodifiableSet(EnumSet.of(
            GET_ASSET_ADMINISTRATION_SHELL,
            GET_ASSET_ADMINISTRATION_SHELL_REFERENCE,
            GET_ASSET_INFORMATION,
            GET_THUMBNAIL,
            GET_ALL_SUBMODEL_REFERENCES,
            GENERATE_SERIALIZATION_BY_IDS));
}
