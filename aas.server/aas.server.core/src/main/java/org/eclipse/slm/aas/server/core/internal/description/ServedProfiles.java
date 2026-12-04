package org.eclipse.slm.aas.server.core.internal.description;

import org.eclipse.slm.aas.core.profile.AasRepositoryProfile;
import org.eclipse.slm.aas.core.profile.AasServiceProfile;
import org.eclipse.slm.aas.core.profile.ServiceProfile;
import org.eclipse.slm.aas.core.profile.SubmodelRepositoryProfile;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;

import java.util.ArrayList;
import java.util.List;

/**
 * The profiles an endpoint announces in {@code GET /description}: the read profiles of the APIs it serves, of its
 * API version.
 *
 * <ul>
 *   <li>Shell providers (unless {@code shellRepository(false)}): AAS Repository Read ({@code AssetAdministrationShellRepositoryServiceSpecification/SSP-002}),
 *   which includes the superpaths {@code /shells/{aasId}/submodels/{smId}/…}.</li>
 *   <li>The AAS Service form: AAS Service Read ({@code AssetAdministrationShellServiceSpecification/SSP-002}).</li>
 *   <li>Submodel providers: Submodel Repository Read ({@code SubmodelRepositoryServiceSpecification/SSP-002}). The
 *   Read Template profile (SSP-004) is a subset but describes a repository of submodel templates, so it is not
 *   announced.</li>
 *   <li>Concept description providers: nothing. The Concept Description Repository has no read profile, only Full
 *   (SSP-001, with POST, PUT and DELETE), Query and Signature; Full needs the write capability of phase 4. A client
 *   that detects profiles therefore takes the API version from the other announced profiles and is unrestricted.</li>
 * </ul>
 *
 * <p>Announced although not every operation is served: in V3.2 the read profiles of both repositories contain
 * {@code GET /shells/$recent-changes} and {@code GET /submodels/$recent-changes} and the parameters
 * {@code createdFrom}/{@code updatedFrom} (IDTA YAML on GitHub); a virtual repository has no change history, so they
 * answer 501. The thumbnail of a shell and the attachment of a {@code File} element answer 501 until the providers
 * of phase 4. Everything else of the profiles is served, and clients detect the profiles by their URIs.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class ServedProfiles {

    private ServedProfiles() {
    }

    /** The profiles the endpoint serves, in the order AAS Repository, AAS Service, Submodel Repository. */
    public static List<ServiceProfile> of(AasEndpoint endpoint) {
        var version = endpoint.apiVersion();
        var profiles = new ArrayList<ServiceProfile>();
        if (endpoint.servesShellRepository()) {
            profiles.add(AasRepositoryProfile.of(version, "SSP-002").orElseThrow());
        }
        if (endpoint.hasAasService()) {
            profiles.add(AasServiceProfile.of(version, "SSP-002").orElseThrow());
        }
        if (!endpoint.submodelProviders().isEmpty()) {
            profiles.add(SubmodelRepositoryProfile.of(version, "SSP-002").orElseThrow());
        }
        return List.copyOf(profiles);
    }

    /** The profile URIs, e.g. {@code https://admin-shell.io/aas/API/3/2/SubmodelRepositoryServiceSpecification/SSP-002}. */
    public static List<String> uris(AasEndpoint endpoint) {
        return of(endpoint).stream().map(ServiceProfile::uri).toList();
    }
}
