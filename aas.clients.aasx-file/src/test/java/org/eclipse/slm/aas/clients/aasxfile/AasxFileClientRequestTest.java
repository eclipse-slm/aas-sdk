package org.eclipse.slm.aas.clients.aasxfile;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.PackageDescription;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.error.BadRequestException;
import org.eclipse.slm.aas.clients.core.error.ServerErrorException;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.aasxfile.Packages.*;

class AasxFileClientRequestTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final String NOT_FOUND = "[{\"code\":404,\"messageType\":\"Error\",\"text\":\"not found\"}]";

    private AasxFileClient client;

    @BeforeEach
    void setUp() {
        client = AasxFileClient.builder(wm.baseUrl()).auth(new BearerTokenAuthRequestInterceptor("t0k")).build();
    }

    // --- Package descriptions ---------------------------------------------------------------------

    @Test
    void getAllPackagesSendsEncodedAasIdAndPaging() {
        wm.stubFor(get(urlPathEqualTo("/packages"))
                .willReturn(okJson(page("c2", description(PACKAGE_ID, AAS_ID, AAS_ID_2)))));

        var page = client.getAllPackages(AAS_ID, new PageRequest(5, "c1"));

        assertThat(page.items()).singleElement().satisfies(d -> {
            assertThat(d.getPackageId()).isEqualTo(PACKAGE_ID);
            assertThat(d.getAasIds()).containsExactly(AAS_ID, AAS_ID_2);
        });
        assertThat(page.nextCursor()).contains("c2");
        wm.verify(getRequestedFor(urlEqualTo("/packages?aasId=" + AAS_ID_B64 + "&limit=5&cursor=c1"))
                .withHeader("Authorization", equalTo("Bearer t0k")));
    }

    @Test
    void getAllPackagesWithoutFilterSendsNoParameters() {
        wm.stubFor(get(urlPathEqualTo("/packages")).willReturn(okJson(page(null))));

        assertThat(client.getAllPackages(PageRequest.unpaged()).items()).isEmpty();
        wm.verify(getRequestedFor(urlEqualTo("/packages")));
    }

    @Test
    void streamAllPackagesFollowsCursor() {
        wm.stubFor(get(urlPathEqualTo("/packages")).withQueryParam("cursor", absent())
                .willReturn(okJson(page("c1", description(PACKAGE_ID, AAS_ID)))));
        wm.stubFor(get(urlPathEqualTo("/packages")).withQueryParam("cursor", equalTo("c1"))
                .willReturn(okJson(page(null, description("pkg-2", AAS_ID)))));

        assertThat(client.streamAllPackages(AAS_ID, 1).map(PackageDescription::getPackageId))
                .containsExactly(PACKAGE_ID, "pkg-2");
        wm.verify(2, getRequestedFor(urlPathEqualTo("/packages"))
                .withQueryParam("aasId", equalTo(AAS_ID_B64))
                .withQueryParam("limit", equalTo("1")));
    }

    // --- Upload -----------------------------------------------------------------------------------

    @Test
    void postPackageSendsTheMultipartFieldsOfTheSpec() {
        wm.stubFor(post("/packages").willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json")
                .withHeader("Location", "/packages/" + PACKAGE_ID_B64)
                .withBody(description(PACKAGE_ID, AAS_ID, AAS_ID_2))));

        var created = client.postPackage(aasx("motor.aasx"), List.of(AAS_ID, AAS_ID_2));

        assertThat(created.getPackageId()).isEqualTo(PACKAGE_ID);
        assertThat(created.getAasIds()).containsExactly(AAS_ID, AAS_ID_2);
        var request = wm.findAll(postRequestedFor(urlEqualTo("/packages"))).get(0);
        assertThat(request.getHeader("Content-Type")).startsWith("multipart/form-data");
        assertThat(request.getParts()).extracting(p -> p.getName() + "=" + (p.getName().equals("file")
                        ? p.getHeader("Content-Type").firstValue() : p.getBody().asString()))
                .containsExactlyInAnyOrder("aasIds=" + AAS_ID, "aasIds=" + AAS_ID_2,
                        "fileName=motor.aasx", "file=" + AasxFileClient.AASX_MEDIA_TYPE);
        wm.verify(postRequestedFor(urlEqualTo("/packages"))
                .withRequestBodyPart(aMultipart().withName("file")
                        .withHeader("Content-Disposition", containing("filename=\"motor.aasx\""))
                        .withBody(binaryEqualTo(ZIP_BYTES)).build()));
    }

    @Test
    void uploadKeepsAnExplicitContentTypeAndLeavesOutAnEmptyAasIdList() {
        wm.stubFor(post("/packages").willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(description(PACKAGE_ID))));

        client.postPackage(Attachment.of(ZIP_BYTES, "application/aas+zip", "motor.aasx"), List.of());

        var parts = wm.findAll(postRequestedFor(urlEqualTo("/packages"))).get(0).getParts();
        assertThat(parts).extracting(p -> p.getName()).containsExactlyInAnyOrder("file", "fileName");
        assertThat(parts).filteredOn(p -> p.getName().equals("file")).singleElement()
                .satisfies(p -> assertThat(p.getHeader("Content-Type").firstValue()).isEqualTo("application/aas+zip"));
    }

    @Test
    void base64UrlEncodedFormFieldsForBasyx() {
        var basyx = AasxFileClient.builder(wm.baseUrl()).base64UrlEncodedFormFields().build();
        wm.stubFor(post("/packages").willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(description(PACKAGE_ID, AAS_ID))));

        basyx.postPackage(aasx("motor.aasx"), List.of(AAS_ID));

        assertThat(basyx.base64UrlEncodedFormFields()).isTrue();
        assertThat(client.base64UrlEncodedFormFields()).isFalse();
        wm.verify(postRequestedFor(urlEqualTo("/packages"))
                .withRequestBodyPart(aMultipart().withName("aasIds").withBody(equalTo(AAS_ID_B64)).build())
                .withRequestBodyPart(aMultipart().withName("fileName").withBody(equalTo("bW90b3IuYWFzeA")).build())
                // the file part keeps its plain file name
                .withRequestBodyPart(aMultipart().withName("file")
                        .withHeader("Content-Disposition", containing("filename=\"motor.aasx\"")).build()));
    }

    @Test
    void putAndDeletePackage() {
        wm.stubFor(put("/packages/" + PACKAGE_ID_B64).willReturn(noContent()));
        wm.stubFor(delete("/packages/" + PACKAGE_ID_B64).willReturn(noContent()));

        client.putPackage(PACKAGE_ID, aasx("v2.aasx"), List.of(AAS_ID));
        client.deletePackage(PACKAGE_ID);

        wm.verify(putRequestedFor(urlEqualTo("/packages/" + PACKAGE_ID_B64))
                .withHeader("Content-Type", containing("multipart/form-data"))
                .withRequestBodyPart(aMultipart().withName("aasIds").withBody(equalTo(AAS_ID)).build())
                .withRequestBodyPart(aMultipart().withName("fileName").withBody(equalTo("v2.aasx")).build())
                .withRequestBodyPart(aMultipart().withName("file").withBody(binaryEqualTo(ZIP_BYTES)).build()));
        wm.verify(deleteRequestedFor(urlEqualTo("/packages/" + PACKAGE_ID_B64)));
    }

    @Test
    void putAcceptsTheCreatedAnswerOfV31() {
        wm.stubFor(put("/packages/" + PACKAGE_ID_B64).willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(description(PACKAGE_ID, AAS_ID))));

        client.putPackage(PACKAGE_ID, aasx("v2.aasx"), List.of(AAS_ID));

        wm.verify(1, putRequestedFor(urlEqualTo("/packages/" + PACKAGE_ID_B64)));
    }

    @Test
    void uploadErrorsAreMapped() {
        wm.stubFor(post("/packages").willReturn(aResponse().withStatus(400)
                .withHeader("Content-Type", "application/json")
                .withBody("[{\"code\":400,\"messageType\":\"Error\",\"text\":\"bad aasIds\"}]")));

        assertThatThrownBy(() -> client.postPackage(aasx("motor.aasx"), List.of(AAS_ID)))
                .isInstanceOfSatisfying(BadRequestException.class,
                        e -> assertThat(e.getMessages().get(0).text()).isEqualTo("bad aasIds"));
    }

    @Test
    void argumentsAreCheckedBeforeAnyRequest() {
        assertThatThrownBy(() -> client.postPackage(Attachment.of(ZIP_BYTES, null, null), List.of()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("file name");
        assertThatThrownBy(() -> client.postPackage(aasx("a.aasx"), List.of(" ")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("aasIds");
        assertThatThrownBy(() -> client.postPackage(null, List.of())).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> client.putPackage(" ", aasx("a.aasx"), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.getAllPackages(" ", PageRequest.unpaged()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.deletePackage(null)).isInstanceOf(NullPointerException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    // --- Buffered download and 404 ----------------------------------------------------------------

    @Test
    void getPackageReturnsContentTypeAndTheFileNameOfTheSpecHeader() {
        wm.stubFor(get("/packages/" + PACKAGE_ID_B64).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", AasxFileClient.AASX_MEDIA_TYPE)
                .withHeader("X-FileName", "motor.aasx")
                .withHeader("Content-Disposition", "attachment; filename=test.aasx")
                .withBody(ZIP_BYTES)));

        var aasx = client.getPackage(PACKAGE_ID);

        assertThat(aasx.content()).isEqualTo(ZIP_BYTES);
        assertThat(aasx.contentType()).isEqualTo(AasxFileClient.AASX_MEDIA_TYPE);
        assertThat(aasx.fileName()).contains("motor.aasx");
        wm.verify(getRequestedFor(urlEqualTo("/packages/" + PACKAGE_ID_B64)).withHeader("Accept", equalTo("*/*")));
    }

    @Test
    void notFoundOnOnePackageIsPackageNotFound() {
        wm.stubFor(any(urlPathEqualTo("/packages/" + PACKAGE_ID_B64)).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/json").withBody(NOT_FOUND)));

        assertThatThrownBy(() -> client.getPackage(PACKAGE_ID))
                .isInstanceOfSatisfying(PackageNotFoundException.class, e -> {
                    assertThat(e.getPackageId()).isEqualTo(PACKAGE_ID);
                    assertThat(e.getMessages().get(0).text()).isEqualTo("not found");
                });
        assertThat(client.findPackage(PACKAGE_ID)).isEmpty();
        assertThatThrownBy(() -> client.putPackage(PACKAGE_ID, aasx("a.aasx"), List.of()))
                .isInstanceOfSatisfying(PackageNotFoundException.class,
                        e -> assertThat(e.getPackageId()).isEqualTo(PACKAGE_ID));
        assertThatThrownBy(() -> client.deletePackage(PACKAGE_ID))
                .isInstanceOfSatisfying(PackageNotFoundException.class,
                        e -> assertThat(e.getPackageId()).isEqualTo(PACKAGE_ID));
    }

    @Test
    void findThrowsErrorsOtherThanNotFound() {
        wm.stubFor(get("/packages/" + PACKAGE_ID_B64).willReturn(aResponse().withStatus(500)));

        assertThatThrownBy(() -> client.findPackage(PACKAGE_ID)).isInstanceOf(ServerErrorException.class);
    }
}
