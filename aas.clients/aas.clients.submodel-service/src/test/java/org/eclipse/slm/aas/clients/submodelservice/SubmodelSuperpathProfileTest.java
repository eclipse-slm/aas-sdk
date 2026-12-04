package org.eclipse.slm.aas.clients.submodelservice;

import org.eclipse.slm.aas.core.profile.SubmodelSuperpathProfile;
import org.eclipse.slm.aas.core.profile.SubmodelServiceOperation;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.profile.ActiveProfiles;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.core.profile.ServiceOperation;
import org.eclipse.slm.aas.core.profile.ServiceProfile;
import org.eclipse.slm.aas.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.util.List;
import java.util.Set;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SubmodelSuperpathProfileTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    /** Stands in for a profile of another service, e.g. a Submodel Repository profile. */
    enum OwnerProfile implements ServiceProfile {
        TEMPLATE;

        @Override
        public ApiVersion version() {
            return ApiVersion.V3_1;
        }

        @Override
        public String specificationName() {
            return "SubmodelRepositoryServiceSpecification";
        }

        @Override
        public String profileId() {
            return "SSP-003";
        }

        @Override
        public Set<? extends ServiceOperation> operations() {
            return Set.of();
        }
    }

    @Test
    void superpathProfileRestrictsBoundClientAndNamesItsOwner() {
        var config = new AasClientConfig(wm.baseUrl(), null, false, null, null, null, null);
        var profile = new SubmodelSuperpathProfile(OwnerProfile.TEMPLATE,
                Set.of(SubmodelServiceOperation.GET_SUBMODEL, SubmodelServiceOperation.PUT_SUBMODEL));
        var bound = SubmodelServiceClient.boundTo(config, "/submodels/eA",
                ActiveProfiles.of(ApiVersion.V3_1, List.of(profile)));

        assertThat(profile.uri())
                .isEqualTo("https://admin-shell.io/aas/API/3/1/SubmodelRepositoryServiceSpecification/SSP-003");
        assertThat(bound.supports(SubmodelServiceOperation.PUT_SUBMODEL)).isTrue();
        assertThat(bound.supports(SubmodelServiceOperation.GET_SUBMODEL_VALUE)).isFalse();
        assertThatThrownBy(() -> bound.patchSubmodelValue(ValueOnly.parse("{}")))
                .isInstanceOf(OperationNotSupportedByProfileException.class)
                .hasMessageContaining("SubmodelRepositoryServiceSpecification/SSP-003");
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void emptySuperpathProfileRejectsEverything() {
        var config = new AasClientConfig(wm.baseUrl(), null, false, null, null, null, null);
        var bound = SubmodelServiceClient.boundTo(config, "/submodels/eA", ActiveProfiles.of(ApiVersion.V3_1,
                List.of(new SubmodelSuperpathProfile(OwnerProfile.TEMPLATE, Set.of()))));

        assertThatThrownBy(bound::getSubmodel).isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(java.util.Arrays.stream(SubmodelServiceOperation.values()).noneMatch(bound::supports)).isTrue();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void boundToRejectsProfilesOfOtherServices() {
        var config = new AasClientConfig(wm.baseUrl(), null, false, null, null, null, null);

        assertThatThrownBy(() -> SubmodelServiceClient.boundTo(config, "/submodels/x",
                ActiveProfiles.of(ApiVersion.V3_1, List.of(OwnerProfile.TEMPLATE))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("SubmodelSuperpathProfile");
        wm.verify(0, anyRequestedFor(anyUrl()));
    }
}
