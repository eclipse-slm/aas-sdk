package org.eclipse.slm.aas.clients.shellservice;

import org.eclipse.slm.aas.core.profile.AasServiceProfile;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.slm.aas.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.core.profile.SubmodelServiceOperation;
import org.eclipse.slm.aas.core.profile.SubmodelServiceProfile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.shellservice.Shells.*;

class AasServiceClientProfileTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @Test
    void readProfileRejectsWritesOnShellAndNestedSubmodels() {
        var client = AasServiceClient.builder(wm.baseUrl()).profile(AasServiceProfile.SSP_002_V3_1).build();
        var submodel = client.submodel(SUBMODEL_ID);

        assertThatThrownBy(() -> client.putAssetAdministrationShell(shell(SHELL_ID, "s")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.putThumbnail(Attachment.of(new byte[0], null, "a.png")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.postSubmodelReference(submodelReference(SUBMODEL_ID)))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.deleteSubmodel(SUBMODEL_ID))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> submodel.patchSubmodelValue(ValueOnly.parse("{}")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(submodel.activeProfiles().profiles()).containsExactly(SubmodelServiceProfile.SSP_002_V3_1);
        assertThat(submodel.supports(SubmodelServiceOperation.GET_SUBMODEL_ELEMENT_BY_PATH_VALUE)).isTrue();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void detectsProfileAndPassesItToSubmodelClients() {
        wm.stubFor(get("/description").willReturn(okJson("""
                {"profiles":["https://admin-shell.io/aas/API/3/0/AssetAdministrationShellServiceSpecification/SSP-001"]}""")));

        var client = AasServiceClient.builder(wm.baseUrl()).detectProfile().build();

        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(client.activeProfiles().profiles()).containsExactly(AasServiceProfile.SSP_001_V3_0);
        assertThat(client.submodel(SUBMODEL_ID).activeProfiles().profiles())
                .containsExactly(SubmodelServiceProfile.SSP_001_V3_0);
        wm.verify(1, getRequestedFor(urlEqualTo("/description")));
    }

    @Test
    void unrestrictedShellGivesUnrestrictedSubmodelClients() {
        var client = AasServiceClient.builder(wm.baseUrl()).apiVersion(ApiVersion.V3_2).build();

        var submodel = client.submodel(SUBMODEL_ID);

        assertThat(submodel.activeProfiles().isUnrestricted()).isTrue();
        assertThat(submodel.apiVersion()).isEqualTo(ApiVersion.V3_2);
    }
}
