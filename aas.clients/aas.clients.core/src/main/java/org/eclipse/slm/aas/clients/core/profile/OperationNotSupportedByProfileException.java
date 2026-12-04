package org.eclipse.slm.aas.clients.core.profile;

import org.eclipse.slm.aas.core.profile.ServiceProfile;
import org.eclipse.slm.aas.core.profile.ServiceOperation;
import org.eclipse.slm.aas.core.version.ApiVersion;

import java.util.List;

/**
 * Thrown before any request is sent when the active API version or profiles do not offer an operation.
 */
public class OperationNotSupportedByProfileException extends RuntimeException {

    private final ServiceOperation operation;
    private final ApiVersion apiVersion;
    private final List<ServiceProfile> profiles;

    public OperationNotSupportedByProfileException(ServiceOperation operation, ApiVersion apiVersion,
                                                   List<ServiceProfile> profiles) {
        super("Operation " + operation.name() + " is not supported by API version " + apiVersion
                + (profiles.isEmpty() ? "" : " with active profiles "
                + profiles.stream().map(ServiceProfile::uri).toList())
                + (apiVersion.isAtLeast(operation.since()) ? "" : " (requires " + operation.since() + ")"));
        this.operation = operation;
        this.apiVersion = apiVersion;
        this.profiles = List.copyOf(profiles);
    }

    public ServiceOperation getOperation() {
        return operation;
    }

    public ApiVersion getApiVersion() {
        return apiVersion;
    }

    public List<ServiceProfile> getProfiles() {
        return profiles;
    }
}
