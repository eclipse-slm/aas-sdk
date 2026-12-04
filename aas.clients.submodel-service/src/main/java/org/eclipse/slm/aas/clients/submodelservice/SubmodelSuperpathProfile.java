package org.eclipse.slm.aas.clients.submodelservice;

import org.eclipse.slm.aas.clients.core.profile.ServiceProfile;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.Objects;
import java.util.Set;

/**
 * The Submodel Service operations that a profile of another service offers below its submodel superpath, when they
 * do not form a whole Submodel Service profile: e.g. the Template profile of the Submodel Repository (no
 * {@code $value} of whole submodels, no invocation) or its Query profile (none at all). Version, specification name,
 * profile id and URI are those of {@code owner}, so profile errors name the profile the server actually reports.
 *
 * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
 *
 * @param owner      the profile of the service that exposes the superpath, e.g. a Submodel Repository profile
 * @param operations the Submodel Service operations available below the superpath; may be empty
 */
public record SubmodelSuperpathProfile(ServiceProfile owner, Set<SubmodelServiceOperation> operations)
        implements ServiceProfile {

    public SubmodelSuperpathProfile {
        Objects.requireNonNull(owner, "owner");
        operations = Set.copyOf(Objects.requireNonNull(operations, "operations"));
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
