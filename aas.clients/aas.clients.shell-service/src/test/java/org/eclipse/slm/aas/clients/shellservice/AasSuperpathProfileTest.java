package org.eclipse.slm.aas.clients.shellservice;

import org.eclipse.slm.aas.core.profile.AasSuperpathProfile;
import org.eclipse.slm.aas.core.profile.AasServiceProfile;
import org.eclipse.slm.aas.core.profile.AasServiceOperation;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.profile.ActiveProfiles;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.core.profile.ServiceOperation;
import org.eclipse.slm.aas.core.profile.ServiceProfile;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.core.profile.SubmodelServiceOperation;
import org.eclipse.slm.aas.core.profile.SubmodelServiceProfile;
import org.eclipse.slm.aas.core.profile.SubmodelSuperpathProfile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.util.List;
import java.util.Set;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.shellservice.Shells.*;

class AasSuperpathProfileTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    /** Stands in for a profile of another service, e.g. the AAS Repository Identifiable profile. */
    enum OwnerProfile implements ServiceProfile {
        IDENTIFIABLE;

        @Override
        public ApiVersion version() {
            return ApiVersion.V3_2;
        }

        @Override
        public String specificationName() {
            return "AssetAdministrationShellRepositoryServiceSpecification";
        }

        @Override
        public String profileId() {
            return "SSP-005";
        }

        @Override
        public Set<? extends ServiceOperation> operations() {
            return Set.of();
        }
    }

    @Test
    void superpathProfileRestrictsShellAndPassesItsSubmodelProfileOn() {
        var config = new AasClientConfig(wm.baseUrl(), null, false, null, null, null, null);
        var submodelProfile = new SubmodelSuperpathProfile(OwnerProfile.IDENTIFIABLE,
                Set.of(SubmodelServiceOperation.GET_SUBMODEL));
        var profile = new AasSuperpathProfile(OwnerProfile.IDENTIFIABLE,
                Set.of(AasServiceOperation.GET_ASSET_ADMINISTRATION_SHELL), submodelProfile);
        var shell = AasServiceClient.boundTo(config, "/shells/QQ", ActiveProfiles.of(ApiVersion.V3_2, List.of(profile)));
        var submodel = shell.submodel(SUBMODEL_ID);

        assertThat(shell.supports(AasServiceOperation.GET_ASSET_ADMINISTRATION_SHELL)).isTrue();
        assertThatThrownBy(shell::getAssetAdministrationShellReference)
                .isInstanceOf(OperationNotSupportedByProfileException.class)
                .hasMessageContaining("AssetAdministrationShellRepositoryServiceSpecification/SSP-005");
        assertThat(submodel.activeProfiles().profiles()).containsExactly(submodelProfile);
        assertThat(submodel.supports(SubmodelServiceOperation.GET_SUBMODEL)).isTrue();
        assertThatThrownBy(submodel::getSubmodelValue).isInstanceOf(OperationNotSupportedByProfileException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void submodelProfileMustBeASubmodelProfile() {
        assertThatThrownBy(() -> new AasSuperpathProfile(OwnerProfile.IDENTIFIABLE, Set.of(),
                AasServiceProfile.SSP_001_V3_2)).isInstanceOf(IllegalArgumentException.class);
        assertThat(new AasSuperpathProfile(OwnerProfile.IDENTIFIABLE, Set.of(), SubmodelServiceProfile.SSP_002_V3_2)
                .submodelProfile()).isEqualTo(SubmodelServiceProfile.SSP_002_V3_2);
    }
}
