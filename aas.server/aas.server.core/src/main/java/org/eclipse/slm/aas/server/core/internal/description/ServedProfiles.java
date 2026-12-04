package org.eclipse.slm.aas.server.core.internal.description;

import org.eclipse.slm.aas.core.profile.ServiceProfile;
import org.eclipse.slm.aas.core.profile.SubmodelRepositoryProfile;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;

import java.util.ArrayList;
import java.util.List;

/**
 * The profiles an endpoint announces in {@code GET /description}: exactly those whose operations it serves.
 *
 * <p>Phase 2: an endpoint with submodel providers serves every operation of the Submodel Repository read profile
 * ({@code SubmodelRepositoryServiceSpecification/SSP-002}) of its API version, so it announces that one profile. The
 * Read Template profile (SSP-004) is a subset but describes a repository of submodel templates, so it is not
 * announced; Full (SSP-001) needs the write capabilities of phase 4.
 *
 * <p>V3.2 deviation: the V3.2 Read profile (per the IDTA YAML on GitHub) also lists
 * {@code GET /submodels/$recent-changes} and the parameters {@code createdFrom}, {@code updatedFrom} and
 * {@code date}. A virtual repository has no change history, so these answer 501; the profile is announced anyway,
 * because everything else of it is served and clients detect it by its URI.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class ServedProfiles {

    private ServedProfiles() {
    }

    /**
     * The profiles the endpoint serves completely: with submodel providers, the Submodel Repository read profile
     * (SSP-002) of its API version.
     */
    public static List<ServiceProfile> of(AasEndpoint endpoint) {
        var profiles = new ArrayList<ServiceProfile>();
        if (!endpoint.submodelProviders().isEmpty()) {
            profiles.add(SubmodelRepositoryProfile.of(endpoint.apiVersion(), "SSP-002").orElseThrow());
        }
        return List.copyOf(profiles);
    }

    /** The profile URIs, e.g. {@code https://admin-shell.io/aas/API/3/2/SubmodelRepositoryServiceSpecification/SSP-002}. */
    public static List<String> uris(AasEndpoint endpoint) {
        return of(endpoint).stream().map(ServiceProfile::uri).toList();
    }
}
