package org.eclipse.slm.aas.clients.shellservice;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.modifier.Modifiers;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.ActiveProfiles;
import org.eclipse.slm.aas.clients.core.serialization.SerializationFormat;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelElementNotFoundException;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceProfile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.shellservice.Shells.*;

class AasServiceClientRequestTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private AasServiceClient client;

    @BeforeEach
    void setUp() {
        client = AasServiceClient.builder(wm.baseUrl()).auth(new BearerTokenAuthRequestInterceptor("t0k")).build();
    }

    @Test
    void getsAndReplacesShell() {
        wm.stubFor(get("/aas").willReturn(okJson(shellJson(SHELL_ID, "shell"))));
        wm.stubFor(put("/aas").willReturn(noContent()));

        var shell = client.getAssetAdministrationShell();
        client.putAssetAdministrationShell(shell(SHELL_ID, "renamed"));

        assertThat(shell.getId()).isEqualTo(SHELL_ID);
        assertThat(shell.getSubmodels()).singleElement()
                .satisfies(r -> assertThat(r.getKeys().get(0).getValue()).isEqualTo(SUBMODEL_ID));
        wm.verify(getRequestedFor(urlEqualTo("/aas")).withHeader("Authorization", equalTo("Bearer t0k")));
        wm.verify(putRequestedFor(urlEqualTo("/aas"))
                .withRequestBody(matchingJsonPath("$.idShort", equalTo("renamed")))
                .withRequestBody(matchingJsonPath("$.assetInformation.assetKind", equalTo("Instance"))));
    }

    @Test
    void shellReference() {
        wm.stubFor(get("/aas/$reference").willReturn(okJson("""
                {"type":"ModelReference","keys":[{"type":"AssetAdministrationShell","value":"urn:x:aas:1"}]}""")));

        assertThat(client.getAssetAdministrationShellReference().getKeys().get(0).getValue()).isEqualTo(SHELL_ID);
    }

    @Test
    void assetInformation() {
        wm.stubFor(get("/aas/asset-information").willReturn(okJson(
                "{\"assetKind\":\"Type\",\"globalAssetId\":\"urn:x:asset:2\"}")));
        wm.stubFor(put("/aas/asset-information").willReturn(noContent()));

        var info = client.getAssetInformation();
        client.putAssetInformation(new DefaultAssetInformation.Builder().assetKind(AssetKind.INSTANCE)
                .globalAssetId("urn:x:asset:3").build());

        assertThat(info.getAssetKind()).isEqualTo(AssetKind.TYPE);
        wm.verify(putRequestedFor(urlEqualTo("/aas/asset-information"))
                .withRequestBody(matchingJsonPath("$.globalAssetId", equalTo("urn:x:asset:3"))));
    }

    @Test
    void thumbnailUploadDownloadAndDelete() {
        wm.stubFor(put("/aas/asset-information/thumbnail").willReturn(noContent()));
        wm.stubFor(get("/aas/asset-information/thumbnail").willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "image/png").withBody(new byte[] {(byte) 0x89, 'P'})));
        wm.stubFor(delete("/aas/asset-information/thumbnail").willReturn(ok()));

        client.putThumbnail(Attachment.of(new byte[] {(byte) 0x89, 'P'}, "image/png", "logo.png"));
        var thumbnail = client.getThumbnail();
        client.deleteThumbnail();

        assertThat(thumbnail.content()).containsExactly(0x89, 'P');
        assertThat(thumbnail.contentType()).isEqualTo("image/png");
        assertThat(thumbnail.fileName()).isEmpty();
        wm.verify(putRequestedFor(urlEqualTo("/aas/asset-information/thumbnail"))
                .withHeader("Content-Type", containing("multipart/form-data"))
                .withRequestBodyPart(aMultipart().withName("fileName").withBody(equalTo("logo.png")).build())
                .withRequestBodyPart(aMultipart().withName("file")
                        .withHeader("Content-Type", equalTo("image/png")).build()));
        wm.verify(getRequestedFor(urlEqualTo("/aas/asset-information/thumbnail")).withHeader("Accept", equalTo("*/*")));
        wm.verify(deleteRequestedFor(urlEqualTo("/aas/asset-information/thumbnail")));
    }

    @Test
    void missingThumbnail() {
        wm.stubFor(get("/aas/asset-information/thumbnail").willReturn(notFound()));

        assertThat(client.findThumbnail()).isEmpty();
        assertThatThrownBy(() -> client.getThumbnail()).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> client.putThumbnail(Attachment.of(new byte[] {1}, "image/png", null)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void submodelReferencesArePagedAndStreamed() {
        wm.stubFor(get(urlPathEqualTo("/aas/submodel-refs")).withQueryParam("cursor", absent()).willReturn(okJson(
                "{\"paging_metadata\":{\"cursor\":\"c1\"},\"result\":[" + submodelReferenceJson("urn:a") + "]}")));
        wm.stubFor(get(urlPathEqualTo("/aas/submodel-refs")).withQueryParam("cursor", equalTo("c1")).willReturn(okJson(
                "{\"paging_metadata\":{},\"result\":[" + submodelReferenceJson("urn:b") + "]}")));

        var page = client.getAllSubmodelReferences(PageRequest.of(1));

        assertThat(page.items()).singleElement()
                .satisfies(r -> assertThat(r.getKeys().get(0).getValue()).isEqualTo("urn:a"));
        assertThat(page.nextCursor()).contains("c1");
        assertThat(client.streamAllSubmodelReferences(1).map(r -> r.getKeys().get(0).getValue()))
                .containsExactly("urn:a", "urn:b");
        wm.verify(getRequestedFor(urlEqualTo("/aas/submodel-refs?limit=1")));
        wm.verify(getRequestedFor(urlEqualTo("/aas/submodel-refs?limit=1&cursor=c1")));
    }

    @Test
    void addAndRemoveSubmodelReferences() {
        wm.stubFor(post("/aas/submodel-refs").willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(submodelReferenceJson(SUBMODEL_ID))));
        wm.stubFor(delete("/aas/submodel-refs/" + SUBMODEL_ID_B64).willReturn(noContent()));
        wm.stubFor(delete("/aas/submodels/" + SUBMODEL_ID_B64).willReturn(noContent()));

        var stored = client.postSubmodelReference(submodelReference(SUBMODEL_ID));
        client.deleteSubmodelReference(SUBMODEL_ID);
        client.deleteSubmodel(SUBMODEL_ID);

        assertThat(stored.getKeys().get(0).getValue()).isEqualTo(SUBMODEL_ID);
        wm.verify(postRequestedFor(urlEqualTo("/aas/submodel-refs"))
                .withRequestBody(matchingJsonPath("$.keys[0].value", equalTo(SUBMODEL_ID))));
        wm.verify(deleteRequestedFor(urlEqualTo("/aas/submodel-refs/" + SUBMODEL_ID_B64)));
        wm.verify(deleteRequestedFor(urlEqualTo("/aas/submodels/" + SUBMODEL_ID_B64)));

        // BaSyx answers a duplicate reference with 409 and an empty body
        wm.stubFor(post("/aas/submodel-refs").willReturn(aResponse().withStatus(409)));
        assertThatThrownBy(() -> client.postSubmodelReference(submodelReference(SUBMODEL_ID)))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> client.deleteSubmodelReference(" ")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void submodelClientIsBoundBelowTheShell() {
        wm.stubFor(get(urlPathEqualTo("/aas/submodels/" + SUBMODEL_ID_B64 + "/submodel-elements/Coll.Temp/$value"))
                .willReturn(okJson("21")));
        wm.stubFor(put("/aas/submodels/" + SUBMODEL_ID_B64 + "/submodel-elements/Coll.Temp").willReturn(noContent()));
        wm.stubFor(get(urlPathEqualTo("/aas/submodels/" + SUBMODEL_ID_B64 + "/submodel-elements/Nope"))
                .willReturn(notFound()));

        var submodel = client.submodel(SUBMODEL_ID);
        Property temp = new DefaultProperty.Builder().idShort("Temp").value("22").build();

        assertThat(submodel.submodelUrl()).isEqualTo(wm.baseUrl() + "/aas/submodels/" + SUBMODEL_ID_B64);
        assertThat(submodel.getSubmodelElementValue("Coll.Temp").root().asInt()).isEqualTo(21);
        submodel.putSubmodelElement("Coll.Temp", temp);
        assertThatThrownBy(() -> submodel.getSubmodelElement("Nope"))
                .isInstanceOf(SubmodelElementNotFoundException.class);
        assertThat(submodel.config().auth()).isSameAs(client.config().auth());
        wm.verify(putRequestedFor(urlEqualTo("/aas/submodels/" + SUBMODEL_ID_B64 + "/submodel-elements/Coll.Temp"))
                .withHeader("Authorization", equalTo("Bearer t0k")));
    }

    @Test
    void boundToRejectsProfilesOfOtherServices() {
        var config = new AasClientConfig(wm.baseUrl(), null, false, null, null, null, null);
        var submodelProfiles = ActiveProfiles.of(ApiVersion.V3_1, List.of(SubmodelServiceProfile.SSP_001_V3_1));

        assertThatThrownBy(() -> AasServiceClient.boundTo(config, "/shells/x", submodelProfiles))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("AasServiceProfile");
        assertThat(AasServiceClient.boundTo(config, "/shells/x",
                ActiveProfiles.of(ApiVersion.V3_1, List.of(AasServiceProfile.SSP_002_V3_1))).apiVersion())
                .isEqualTo(ApiVersion.V3_1);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void nestedSubmodelClientRejectsExtentOnPathBeforeSending() {
        var submodel = client.submodel(SUBMODEL_ID);

        assertThatThrownBy(() -> submodel.getSubmodelPath(Modifiers.of(Modifiers.Extent.WITH_BLOB_VALUE)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("extent");
        assertThatThrownBy(() -> submodel.getSubmodelElement("Coll/Temp"))
                .isInstanceOf(IllegalArgumentException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void repositoryBoundShellNestsSubmodelsBelowItsPath() {
        var config = new AasClientConfig(wm.baseUrl() + "/api", null, false, null, null, null, null);
        var shell = AasServiceClient.boundTo(config, "/shells/dXJuOng6YWFzOjE", ActiveProfiles.unrestricted(ApiVersion.V3_1));
        wm.stubFor(get("/api/shells/dXJuOng6YWFzOjE").willReturn(okJson(shellJson(SHELL_ID, "shell"))));
        wm.stubFor(patch(urlEqualTo("/api/shells/dXJuOng6YWFzOjE/submodels/" + SUBMODEL_ID_B64 + "/$value"))
                .willReturn(noContent()));

        assertThat(shell.getAssetAdministrationShell().getId()).isEqualTo(SHELL_ID);
        shell.submodel(SUBMODEL_ID).patchSubmodelValue(ValueOnly.parse("{\"Temp\":1}"));

        assertThat(shell.shellUrl()).isEqualTo(wm.baseUrl() + "/api/shells/dXJuOng6YWFzOjE");
        assertThat(shell.submodel(SUBMODEL_ID).apiVersion()).isEqualTo(ApiVersion.V3_1);
        wm.verify(patchRequestedFor(urlEqualTo("/api/shells/dXJuOng6YWFzOjE/submodels/" + SUBMODEL_ID_B64 + "/$value")));
    }

    @Test
    void serializationGoesToTheServiceRoot() {
        wm.stubFor(get(urlPathEqualTo("/serialization")).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/xml").withBody("<environment/>")));

        var xml = client.generateSerialization(List.of(SHELL_ID), List.of(), true, SerializationFormat.XML);

        assertThat(xml.content()).asString(StandardCharsets.UTF_8).isEqualTo("<environment/>");
        wm.verify(getRequestedFor(urlEqualTo("/serialization?aasIds=dXJuOng6YWFzOjE&includeConceptDescriptions=true"))
                .withHeader("Accept", equalTo("application/xml")));
    }
}
