package org.eclipse.slm.aas.clients.shellrepository;

import org.eclipse.slm.aas.core.profile.AasRepositoryProfile;
import org.eclipse.slm.aas.core.profile.AasRepositoryOperation;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.slm.aas.core.attachment.Attachment;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.core.profile.AasServiceOperation;
import org.eclipse.slm.aas.core.profile.AasServiceProfile;
import org.eclipse.slm.aas.core.profile.SubmodelServiceOperation;
import org.eclipse.slm.aas.core.profile.SubmodelServiceProfile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.time.Instant;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.shellrepository.Shells.*;

class AasRepositoryClientProfileTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @Test
    void readProfileRejectsWritesOnAllThreeLevels() {
        var client = AasRepositoryClient.builder(wm.baseUrl()).profile(AasRepositoryProfile.SSP_002_V3_1).build();
        var shell = client.shell(SHELL_ID);
        var submodel = shell.submodel(SUBMODEL_ID);

        assertThatThrownBy(() -> client.postShell(shell(SHELL_ID, "a")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.deleteShell(SHELL_ID))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.upsertShell(shell(SHELL_ID, "a")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> shell.putThumbnail(Attachment.of(new byte[0], null, "a.png")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> submodel.patchSubmodelValue(ValueOnly.parse("{}")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(shell.activeProfiles().profiles()).containsExactly(AasServiceProfile.SSP_002_V3_1);
        assertThat(submodel.activeProfiles().profiles()).containsExactly(SubmodelServiceProfile.SSP_002_V3_1);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void readProfileOfV32OffersRecentChangesButNotThatOfV31() {
        var v32 = AasRepositoryClient.builder(wm.baseUrl()).profile(AasRepositoryProfile.SSP_002_V3_2).build();
        var v31 = AasRepositoryClient.builder(wm.baseUrl()).profile(AasRepositoryProfile.SSP_002_V3_1).build();

        assertThat(v32.supports(AasRepositoryOperation.GET_ALL_ASSET_ADMINISTRATION_SHELLS_RECENT_CHANGES)).isTrue();
        assertThat(v31.supports(AasRepositoryOperation.GET_ALL_ASSET_ADMINISTRATION_SHELLS_RECENT_CHANGES)).isFalse();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void identifiableProfileAllowsShellAndAttachmentWritesOnly() {
        var client = AasRepositoryClient.builder(wm.baseUrl()).profile(AasRepositoryProfile.SSP_005_V3_2).build();
        var shell = client.shell(SHELL_ID);
        var submodel = shell.submodel(SUBMODEL_ID);

        assertThat(client.supports(AasRepositoryOperation.DELETE_ASSET_ADMINISTRATION_SHELL_BY_ID)).isTrue();
        assertThatThrownBy(() -> client.getAllShells(PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(shell.supports(AasServiceOperation.PUT_ASSET_ADMINISTRATION_SHELL)).isTrue();
        assertThatThrownBy(shell::getAssetAdministrationShellReference)
                .isInstanceOf(OperationNotSupportedByProfileException.class)
                .hasMessageContaining("AssetAdministrationShellRepositoryServiceSpecification/SSP-005");
        assertThat(submodel.supports(SubmodelServiceOperation.PUT_FILE_BY_PATH)).isTrue();
        assertThatThrownBy(() -> submodel.getSubmodelElement("Temp"))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void versionGatesQueryRecentChangesAndHistory() {
        var v30 = AasRepositoryClient.builder(wm.baseUrl()).apiVersion(ApiVersion.V3_0).build();

        assertThatThrownBy(() -> v30.queryShells(
                org.eclipse.slm.aas.core.query.AasQuery.parse("{\"$condition\":true}"), PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class).hasMessageContaining("requires V3.1");
        assertThatThrownBy(() -> v30.getRecentlyChangedShells(ShellRecentChangesFilter.none(), PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> v30.getShellAtDate(SHELL_ID, Instant.EPOCH))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void detectsBasyxProfilesAndPassesThemToBoundClients() {
        wm.stubFor(get("/description").willReturn(okJson("""
                {"profiles":[
                 "https://admin-shell.io/aas/API/3/0/AssetAdministrationShellRepositoryServiceSpecification/SSP-001",
                 "https://admin-shell.io/aas/API/3/0/AssetAdministrationShellRepositoryServiceSpecification/SSP-002",
                 "https://admin-shell.io/aas/API/3/0/SubmodelRepositoryServiceSpecification/SSP-001",
                 "https://basyx.org/aas/API/3/0/BaSyxServiceSpecification/SSP-001"]}""")));

        var client = AasRepositoryClient.builder(wm.baseUrl()).detectProfile().build();

        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(client.activeProfiles().profiles()).containsExactly(AasRepositoryProfile.SSP_001_V3_0,
                AasRepositoryProfile.SSP_002_V3_0);
        assertThat(client.shell(SHELL_ID).activeProfiles().profiles())
                .containsExactly(AasServiceProfile.SSP_001_V3_0, AasServiceProfile.SSP_002_V3_0);
        assertThat(client.shell(SHELL_ID).submodel(SUBMODEL_ID).activeProfiles().profiles())
                .containsExactly(SubmodelServiceProfile.SSP_001_V3_0, SubmodelServiceProfile.SSP_002_V3_0);
        wm.verify(1, getRequestedFor(urlEqualTo("/description")));
    }
}
