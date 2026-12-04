package org.eclipse.slm.aas.server.core.internal.description;

import org.eclipse.slm.aas.core.profile.AasRepositoryProfile;
import org.eclipse.slm.aas.core.profile.AasServiceProfile;
import org.eclipse.slm.aas.core.profile.ConceptDescriptionRepositoryProfile;
import org.eclipse.slm.aas.core.profile.ServiceProfile;
import org.eclipse.slm.aas.core.profile.SubmodelRepositoryProfile;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.provider.AttachmentProvider;
import org.eclipse.slm.aas.server.core.provider.OperationProvider;
import org.eclipse.slm.aas.server.core.provider.ThumbnailProvider;
import org.eclipse.slm.aas.server.core.provider.WritableConceptDescriptionProvider;
import org.eclipse.slm.aas.server.core.provider.WritableShellProvider;
import org.eclipse.slm.aas.server.core.provider.WritableSubmodelProvider;

import java.util.ArrayList;
import java.util.List;

/**
 * The profiles an endpoint announces in {@code GET /description}, of its API version. An API is announced with its
 * Full profile (SSP-001) only if <b>every</b> provider behind it has all the capabilities the profile needs;
 * otherwise with its Read profile (SSP-002), because a client that detects profiles must not expect writes that
 * answer 501 for some ids.
 *
 * <ul>
 *   <li>Submodel Repository (submodel providers): Full if every submodel provider is a
 *   {@code WritableSubmodelProvider}, {@code OperationProvider} and {@code AttachmentProvider}; otherwise Read.
 *   The Read Template profile (SSP-004) is a subset but describes a repository of submodel templates, so it is not
 *   announced.</li>
 *   <li>AAS Repository (shell providers, unless {@code shellRepository(false)}) and AAS Service (its form
 *   {@code /aas}): Full if every shell provider is a {@code WritableShellProvider} and {@code ThumbnailProvider}
 *   and the submodel side is Full too (or has no providers), since both profiles contain the superpaths;
 *   otherwise Read.</li>
 *   <li>Concept Description Repository (concept description providers): Full if every provider is a
 *   {@code WritableConceptDescriptionProvider}; otherwise nothing, since the API has no read profile. A client that
 *   detects profiles then takes the API version from the other announced profiles and is unrestricted.</li>
 * </ul>
 *
 * <p>Announced although not every operation is served: in V3.2 the profiles of the repositories contain
 * {@code GET …/$recent-changes} and the parameters {@code createdFrom}/{@code updatedFrom}; a virtual repository has
 * no change history, so they answer 501. Everything else of the announced profiles is served.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class ServedProfiles {

    private ServedProfiles() {
    }

    /**
     * The profiles the endpoint serves, in the order AAS Repository, AAS Service, Submodel Repository, Concept
     * Description Repository.
     */
    public static List<ServiceProfile> of(AasEndpoint endpoint) {
        var version = endpoint.apiVersion();
        var submodelsFull = all(endpoint.submodelProviders(), WritableSubmodelProvider.class, OperationProvider.class,
                AttachmentProvider.class);
        var shellsFull = all(endpoint.shellProviders(), WritableShellProvider.class, ThumbnailProvider.class)
                && (endpoint.submodelProviders().isEmpty() || submodelsFull);
        var shellProfile = shellsFull ? "SSP-001" : "SSP-002";
        var profiles = new ArrayList<ServiceProfile>();
        if (endpoint.servesShellRepository()) {
            profiles.add(AasRepositoryProfile.of(version, shellProfile).orElseThrow());
        }
        if (endpoint.hasAasService()) {
            profiles.add(AasServiceProfile.of(version, shellProfile).orElseThrow());
        }
        if (!endpoint.submodelProviders().isEmpty()) {
            profiles.add(SubmodelRepositoryProfile.of(version, submodelsFull ? "SSP-001" : "SSP-002").orElseThrow());
        }
        if (!endpoint.conceptDescriptionProviders().isEmpty()
                && all(endpoint.conceptDescriptionProviders(), WritableConceptDescriptionProvider.class)) {
            profiles.add(ConceptDescriptionRepositoryProfile.of(version, "SSP-001").orElseThrow());
        }
        return List.copyOf(profiles);
    }

    /** The profile URIs, e.g. {@code https://admin-shell.io/aas/API/3/2/SubmodelRepositoryServiceSpecification/SSP-002}. */
    public static List<String> uris(AasEndpoint endpoint) {
        return of(endpoint).stream().map(ServiceProfile::uri).toList();
    }

    /** Whether there are providers and every one is an instance of every capability. */
    private static boolean all(List<?> providers, Class<?>... capabilities) {
        if (providers.isEmpty()) {
            return false;
        }
        for (var provider : providers) {
            for (var capability : capabilities) {
                if (!capability.isInstance(provider)) {
                    return false;
                }
            }
        }
        return true;
    }
}
