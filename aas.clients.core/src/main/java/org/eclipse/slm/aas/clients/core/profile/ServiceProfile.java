package org.eclipse.slm.aas.clients.core.profile;

import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.Set;

/**
 * An IDTA service specification profile (e.g. SubmodelRegistryServiceSpecification/SSP-002 in V3.1)
 * together with the operations it contains.
 */
public interface ServiceProfile {

    String URI_PREFIX = "https://admin-shell.io/aas/API/";

    ApiVersion version();

    /** E.g. {@code SubmodelRegistryServiceSpecification}. */
    String specificationName();

    /** E.g. {@code SSP-001}. */
    String profileId();

    Set<? extends ServiceOperation> operations();

    default String uri() {
        return URI_PREFIX + version().major() + "/" + version().minor() + "/" + specificationName() + "/" + profileId();
    }

    default boolean matches(ProfileUri profileUri) {
        return version() == profileUri.version()
                && specificationName().equals(profileUri.specificationName())
                && profileId().equals(profileUri.profileId());
    }
}
