package org.eclipse.slm.aas.clients.shellservice;

import org.eclipse.slm.aas.clients.core.profile.ServiceProfile;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceProfile;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelSuperpathProfile;

import java.util.Objects;
import java.util.Set;

/**
 * The AAS Service operations that a profile of another service offers below its shell superpath, when they do not
 * form a whole AAS Service profile: e.g. the Identifiable profile of the AAS Repository (V3.2) or its Query profile
 * (none at all). Version, specification name, profile id and URI are those of {@code owner}.
 *
 * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
 *
 * @param owner           the profile of the service that exposes the superpath, e.g. an AAS Repository profile
 * @param operations      the AAS Service operations available below the superpath; may be empty
 * @param submodelProfile the profile for the submodels below the shell ({@code {shell}/submodels/{id}}): a
 *                        {@link SubmodelServiceProfile} or a {@link SubmodelSuperpathProfile}
 */
public record AasSuperpathProfile(ServiceProfile owner, Set<AasServiceOperation> operations,
                                  ServiceProfile submodelProfile) implements ServiceProfile {

    public AasSuperpathProfile {
        Objects.requireNonNull(owner, "owner");
        operations = Set.copyOf(Objects.requireNonNull(operations, "operations"));
        Objects.requireNonNull(submodelProfile, "submodelProfile");
        if (!(submodelProfile instanceof SubmodelServiceProfile)
                && !(submodelProfile instanceof SubmodelSuperpathProfile)) {
            throw new IllegalArgumentException(
                    "submodelProfile must be a SubmodelServiceProfile or SubmodelSuperpathProfile: " + submodelProfile);
        }
    }

    @Override
    public ApiVersion version() {
        return owner.version();
    }

    @Override
    public String specificationName() {
        return owner.specificationName();
    }

    @Override
    public String profileId() {
        return owner.profileId();
    }
}
