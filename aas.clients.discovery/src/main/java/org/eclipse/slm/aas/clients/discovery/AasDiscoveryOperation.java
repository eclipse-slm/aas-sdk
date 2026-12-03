package org.eclipse.slm.aas.clients.discovery;

import org.eclipse.slm.aas.clients.core.profile.ServiceOperation;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/** All operations of the Discovery Service Specification. */
public enum AasDiscoveryOperation implements ServiceOperation {

    /** GET /lookup/shells?assetIds=... (deprecated since V3.1, still part of SSP-001). */
    GET_ALL_SHELL_IDS_BY_ASSET_LINK(ApiVersion.V3_0),
    /** POST /lookup/shellsByAssetLink. */
    SEARCH_ALL_SHELL_IDS_BY_ASSET_LINK(ApiVersion.V3_1),
    /** GET /lookup/shells/{aasIdentifier}. */
    GET_ALL_ASSET_LINKS_BY_ID(ApiVersion.V3_0),
    /** POST /lookup/shells/{aasIdentifier}. */
    POST_ALL_ASSET_LINKS_BY_ID(ApiVersion.V3_0),
    /** DELETE /lookup/shells/{aasIdentifier}. */
    DELETE_ALL_ASSET_LINKS_BY_ID(ApiVersion.V3_0);

    /** SSP-001 in V3.0. */
    static final Set<AasDiscoveryOperation> FULL_V3_0 = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_SHELL_IDS_BY_ASSET_LINK, GET_ALL_ASSET_LINKS_BY_ID, POST_ALL_ASSET_LINKS_BY_ID,
            DELETE_ALL_ASSET_LINKS_BY_ID));

    /** SSP-001 from V3.1: adds POST /lookup/shellsByAssetLink. */
    static final Set<AasDiscoveryOperation> FULL = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_SHELL_IDS_BY_ASSET_LINK, SEARCH_ALL_SHELL_IDS_BY_ASSET_LINK, GET_ALL_ASSET_LINKS_BY_ID,
            POST_ALL_ASSET_LINKS_BY_ID, DELETE_ALL_ASSET_LINKS_BY_ID));

    /** SSP-002 (V3.1+). */
    static final Set<AasDiscoveryOperation> READ = Collections.unmodifiableSet(EnumSet.of(
            SEARCH_ALL_SHELL_IDS_BY_ASSET_LINK, GET_ALL_ASSET_LINKS_BY_ID));

    private final ApiVersion since;

    AasDiscoveryOperation(ApiVersion since) {
        this.since = since;
    }

    @Override
    public ApiVersion since() {
        return since;
    }
}
