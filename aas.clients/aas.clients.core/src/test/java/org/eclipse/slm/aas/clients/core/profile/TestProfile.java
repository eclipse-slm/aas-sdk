package org.eclipse.slm.aas.clients.core.profile;

import org.eclipse.slm.aas.core.profile.ServiceProfile;
import org.eclipse.slm.aas.core.version.ApiVersion;

import java.util.Set;

public enum TestProfile implements ServiceProfile {
    FULL_V3_0(ApiVersion.V3_0, "SSP-001", Set.of(TestOperation.READ, TestOperation.WRITE)),
    READ_V3_0(ApiVersion.V3_0, "SSP-002", Set.of(TestOperation.READ)),
    FULL_V3_1(ApiVersion.V3_1, "SSP-001", Set.of(TestOperation.READ, TestOperation.WRITE)),
    QUERY_V3_1(ApiVersion.V3_1, "SSP-003", Set.of(TestOperation.QUERY));

    public static final String SPEC = "TestServiceSpecification";

    private final ApiVersion version;
    private final String profileId;
    private final Set<TestOperation> operations;

    TestProfile(ApiVersion version, String profileId, Set<TestOperation> operations) {
        this.version = version;
        this.profileId = profileId;
        this.operations = operations;
    }

    @Override public ApiVersion version() { return version; }
    @Override public String specificationName() { return SPEC; }
    @Override public String profileId() { return profileId; }
    @Override public Set<TestOperation> operations() { return operations; }
}
