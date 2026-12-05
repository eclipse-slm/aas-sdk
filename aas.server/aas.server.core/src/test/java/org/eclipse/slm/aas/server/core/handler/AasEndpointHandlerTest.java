package org.eclipse.slm.aas.server.core.handler;

import com.fasterxml.jackson.databind.JsonNode;
import org.eclipse.digitaltwin.aas4j.v3.model.Environment;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.internal.error.ErrorResponses;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.testing.TestProviders;
import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.Clock;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AasEndpointHandlerTest {

    private static final String NAMEPLATE = IdEncoder.encode("urn:test:sm:nameplate");

    private final TestProviders.Fixed provider = new TestProviders.Fixed(TestSubmodels.nameplate(),
            TestSubmodels.plain("urn:test:sm:other", "Other", "urn:test:sem:other"));
    private final AasEndpointHandler handler = handler(ApiVersion.V3_2, provider);

    private static AasEndpointHandler handler(ApiVersion version, org.eclipse.slm.aas.server.core.provider.SubmodelProvider... providers) {
        var endpoint = AasEndpoint.builder("/api/{tenant}").apiVersion(version).submodels(providers).build();
        return new AasEndpointHandler(endpoint, new ErrorResponses(Clock.systemUTC(), () -> "corr-42"));
    }

    private AasResponse get(String pathAndQuery) {
        return handler.handle(AasRequest.of("GET", "/api/t1" + pathAndQuery));
    }

    private static JsonNode json(AasResponse response) {
        try {
            return AasJson.mapper().readTree(response.bodyBytes());
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
    }

    private static String text(AasResponse response) {
        return new String(response.bodyBytes(), StandardCharsets.UTF_8);
    }

    @Test
    void matchesOnlyTheApiRootsBelowTheBasePath() {
        assertThat(handler.matches("/api/t1/submodels")).isTrue();
        assertThat(handler.matches("/api/t1/submodels/" + NAMEPLATE + "/submodel-elements/A%5B0%5D")).isTrue();
        assertThat(handler.matches("/api/t1/description")).isTrue();
        assertThat(handler.matches("/api/t1/serialization")).isTrue();
        // an endpoint without shell providers, AAS Service form or concept description providers leaves these paths
        assertThat(handler.matches("/api/t1/shells")).isFalse();
        assertThat(handler.matches("/api/t1/aas")).isFalse();
        assertThat(handler.matches("/api/t1/concept-descriptions")).isFalse();
        assertThat(handler.matches("/api/t1/health")).isFalse();
        assertThat(handler.matches("/api/t1")).isFalse();
        assertThat(handler.matches("/other/submodels")).isFalse();
        assertThat(handler.matches("/api/t1//submodels")).isFalse();
    }

    @Test
    void onlyClaimsRoutePrefixesThatExistInTheVersionAndNeverTrailingSlashes() {
        assertThat(handler(ApiVersion.V3_0, provider).matches("/api/t1/query/submodels")).isFalse();
        assertThat(handler(ApiVersion.V3_0, provider).matches("/api/t1/query")).isFalse();
        assertThat(handler(ApiVersion.V3_1, provider).matches("/api/t1/query/submodels")).isTrue();
        assertThat(handler.matches("/api/t1/query/submodels")).isTrue();
        // a trailing slash is not an API path: it falls through to the application
        assertThat(handler.matches("/api/t1/submodels/")).isFalse();
        assertThat(handler.matches("/api/t1/description/")).isFalse();
        assertThat(handler.handle(AasRequest.of("GET", "/api/t1/submodels/")).status()).isEqualTo(404);
    }

    @Test
    void descriptionAnnouncesTheReadProfile() {
        var response = get("/description");

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.header("Content-Type")).contains("application/json");
        assertThat(text(response)).isEqualTo("{\"profiles\":"
                + "[\"https://admin-shell.io/aas/API/3/2/SubmodelRepositoryServiceSpecification/SSP-002\"]}");
    }

    @Test
    void servesTheSubmodelInAllRepresentations() throws Exception {
        var full = AasJson.mapper().readValue(get("/submodels/" + NAMEPLATE + "?extent=withBlobValue").bodyBytes(),
                Submodel.class);
        assertThat(full).isEqualTo(TestSubmodels.nameplate());

        assertThat(json(get("/submodels/" + NAMEPLATE)).get("modelType").asText()).isEqualTo("Submodel");
        assertThat(json(get("/submodels/" + NAMEPLATE + "/$metadata")).has("submodelElements")).isFalse();
        var value = json(get("/submodels/" + NAMEPLATE + "/$value"));
        assertThat(value.get("Temperature").decimalValue()).isEqualByComparingTo("21.5");
        assertThat(value.get("Nameplate").get("Address").get("City").asText()).isEqualTo("Berlin");
        assertThat(value.has("Reset")).isFalse();
        assertThat(value.get("Image").has("value")).isFalse();
        assertThat(text(get("/submodels/" + NAMEPLATE + "/$reference")))
                .isEqualTo("{\"type\":\"ModelReference\",\"keys\":[{\"type\":\"Submodel\","
                        + "\"value\":\"urn:test:sm:nameplate\"}]}");
        assertThat(text(get("/submodels/" + NAMEPLATE + "/$path?level=core")))
                .isEqualTo("[\"Temperature\",\"Name\",\"Limits\",\"Nameplate\",\"Readings\",\"Device\",\"Image\","
                        + "\"Reset\"]");
        var core = json(get("/submodels/" + NAMEPLATE + "?level=core"));
        assertThat(core.get("submodelElements").get(3).has("value")).isFalse();
    }

    @Test
    void listsSubmodelsWithFiltersAndPaging() {
        var first = json(get("/submodels?limit=1"));
        assertThat(first.get("result")).hasSize(1);
        assertThat(first.get("result").get(0).get("modelType").asText()).isEqualTo("Submodel");
        var cursor = first.get("paging_metadata").get("cursor").asText();
        var second = json(get("/submodels?limit=1&cursor=" + cursor));
        assertThat(second.get("result").get(0).get("id").asText()).isEqualTo("urn:test:sm:other");
        assertThat(second.get("paging_metadata").has("cursor")).isFalse();

        var filtered = json(get("/submodels/$reference?semanticId=" + IdEncoder.encode("urn:test:sem:other")));
        assertThat(filtered.get("result")).hasSize(1);
        assertThat(filtered.get("result").get(0).get("keys").get(0).get("value").asText())
                .isEqualTo("urn:test:sm:other");
        assertThat(json(get("/submodels/$metadata?idShort=Nameplate")).get("result").get(0).has("submodelElements"))
                .isFalse();
        assertThat(json(get("/submodels/$value")).get("result").isArray()).isTrue();
        assertThat(json(get("/submodels/$path?idShort=Nameplate&level=core")).get("result")).hasSize(8);
    }

    @Test
    void listsElementsWithOffsetPagingInAllRepresentations() {
        var base = "/submodels/" + NAMEPLATE + "/submodel-elements";
        var first = json(get(base + "?limit=3"));
        assertThat(first.get("result")).extracting(n -> n.get("idShort").asText())
                .containsExactly("Temperature", "Name", "Limits");
        assertThat(first.get("result").get(0).get("modelType").asText()).isEqualTo("Property");
        var next = json(get(base + "?limit=3&cursor=" + first.get("paging_metadata").get("cursor").asText()));
        assertThat(next.get("result")).extracting(n -> n.get("idShort").asText())
                .containsExactly("Nameplate", "Readings", "Device");

        var values = json(get(base + "/$value?limit=2"));
        assertThat(values.get("result").get("Name").isArray()).isTrue();
        assertThat(values.get("paging_metadata").get("cursor").asText()).isNotBlank();
        assertThat(json(get(base + "/$metadata")).get("result").get(0).has("value")).isFalse();
        assertThat(json(get(base + "/$reference?limit=1")).get("result").get(0).get("keys")).hasSize(2);
        assertThat(json(get(base + "/$path?limit=4&level=core")).get("result")).extracting(JsonNode::asText)
                .containsExactly("Temperature", "Name", "Limits", "Nameplate");
    }

    @Test
    void servesElementsByPathInAllRepresentations() throws Exception {
        var base = "/submodels/" + NAMEPLATE + "/submodel-elements/";
        var city = AasJson.mapper().readValue(get(base + "Nameplate.Address.City").bodyBytes(), SubmodelElement.class);
        assertThat(city.getIdShort()).isEqualTo("City");
        assertThat(text(get(base + "Readings%5B1%5D/$value"))).isEqualTo("2");
        assertThat(text(get(base + "Nameplate/$value"))).isEqualTo("{\"Serial\":\"SN-1\",\"Address\":{\"City\":\"Berlin\"}}");
        assertThat(json(get(base + "Temperature/$metadata")).has("value")).isFalse();
        assertThat(json(get(base + "Readings%5B1%5D/$reference")).get("keys")).hasSize(3);
        assertThat(text(get(base + "Nameplate/$path?level=core")))
                .isEqualTo("[\"Nameplate\",\"Nameplate.Serial\",\"Nameplate.Address\"]");
        assertThat(json(get(base + "Nameplate?level=core")).get("value").get(1).has("value")).isFalse();
    }

    @Test
    void answersErrorsWithResultBodies() {
        assertThat(get("/submodels/" + IdEncoder.encode("urn:missing")).status()).isEqualTo(404);
        assertThat(get("/submodels/" + NAMEPLATE + "/submodel-elements/Missing").status()).isEqualTo(404);
        assertThat(get("/submodels/not+base64").status()).isEqualTo(400);
        assertThat(get("/submodels/" + NAMEPLATE + "/submodel-elements/a%5B0").status()).isEqualTo(400);
        assertThat(get("/submodels/" + NAMEPLATE + "/$metadata?level=core").status()).isEqualTo(400);
        assertThat(get("/submodels/" + NAMEPLATE + "/$reference?level=core").status()).isEqualTo(400);
        assertThat(get("/submodels?limit=0").status()).isEqualTo(400);
        assertThat(get("/submodels?cursor=nonsense").status()).isEqualTo(400);
        assertThat(get("/submodels/" + NAMEPLATE + "/submodel-elements/Reset/$value").status()).isEqualTo(400);
        assertThat(get("/submodels/" + NAMEPLATE + "/other").status()).isEqualTo(404);
        var notFound = json(get("/submodels/" + IdEncoder.encode("urn:missing")));
        assertThat(notFound.get("messages").get(0).get("text").asText()).isEqualTo("Submodel 'urn:missing' not found");
        assertThat(notFound.get("messages").get(0).get("code").asText()).isEqualTo("404");
    }

    @Test
    void writesInvocationAndAttachmentsAreNotImplementedAndOtherMethodsNotAllowed() {
        var element = "/api/t1/submodels/" + NAMEPLATE + "/submodel-elements/Reset";
        assertThat(handler.handle(AasRequest.of("POST", "/api/t1/submodels")).status()).isEqualTo(501);
        assertThat(handler.handle(AasRequest.of("PUT", "/api/t1/submodels/" + NAMEPLATE)).status()).isEqualTo(501);
        assertThat(handler.handle(AasRequest.of("PATCH", element + "/$value")).status()).isEqualTo(501);
        assertThat(handler.handle(AasRequest.of("POST", element + "/invoke")).status()).isEqualTo(501);
        assertThat(get("/submodels/" + IdEncoder.encode("urn:x") + "/$history").status()).isEqualTo(501);
        assertThat(get("/submodels/" + NAMEPLATE + "?date=2026-01-01T00:00:00Z").status()).isEqualTo(501);
        var notAllowed = handler.handle(AasRequest.of("DELETE", "/api/t1/submodels"));
        assertThat(notAllowed.status()).isEqualTo(405);
        assertThat(notAllowed.header("Allow")).contains("GET, HEAD, POST");
        assertThat(json(handler.handle(AasRequest.of("POST", "/api/t1/submodels"))).get("messages").get(0)
                .get("text").asText()).isEqualTo("POST /submodels is not implemented by this server");
    }

    @Test
    void laterVersionRoutesAreUnknownOnV30() {
        var v30 = handler(ApiVersion.V3_0, provider);

        assertThat(v30.handle(AasRequest.of("GET", "/api/t1/submodels/" + NAMEPLATE + "/$history")).status())
                .isEqualTo(404);
        assertThat(v30.handle(AasRequest.of("GET", "/api/t1/submodels/" + NAMEPLATE + "?date=x")).status())
                .isEqualTo(200);
    }

    @Test
    void serveTheContentOfBlobsAsAttachmentsAndNotYetThatOfFiles() {
        var attachments = handler(ApiVersion.V3_2, new TestProviders.Fixed(TestSubmodels.attachments()));
        var base = "/api/t1/submodels/" + IdEncoder.encode("urn:test:sm:attachments") + "/submodel-elements/";

        var image = attachments.handle(AasRequest.of("GET", base + "Image/attachment"));
        assertThat(image.status()).isEqualTo(200);
        assertThat(image.header("Content-Type")).contains("image/png");
        assertThat(image.header("Content-Disposition")).contains("attachment; filename=\"Image\"; filename*=UTF-8''Image");
        assertThat(image.bodyBytes()).isEqualTo("png".getBytes(StandardCharsets.UTF_8));
        var raw = attachments.handle(AasRequest.of("GET", base + "Raw/attachment"));
        assertThat(raw.header("Content-Type")).contains("application/octet-stream");
        assertThat(raw.bodyBytes()).isEqualTo(new byte[] {0, 1, (byte) 0xFF});
        var head = attachments.handle(AasRequest.of("HEAD", base + "Image/attachment"));
        assertThat(head.status()).isEqualTo(200);
        assertThat(head.header("Content-Type")).contains("image/png");
        assertThat(head.bodyBytes()).isEmpty();

        assertThat(attachments.handle(AasRequest.of("GET", base + "Empty/attachment")).status()).isEqualTo(404);
        assertThat(attachments.handle(AasRequest.of("GET", base + "Missing/attachment")).status()).isEqualTo(404);
        var file = attachments.handle(AasRequest.of("GET", base + "Manual/attachment"));
        assertThat(file.status()).isEqualTo(501);
        assertThat(text(file)).contains("File").contains("AttachmentProvider");
        var property = attachments.handle(AasRequest.of("GET", base + "Temperature/attachment"));
        assertThat(property.status()).isEqualTo(405);
        assertThat(text(property)).contains("neither a File nor a Blob");
        assertThat(attachments.handle(AasRequest.of("GET", base + "Reset/attachment")).status()).isEqualTo(405);
        assertThat(attachments.handle(AasRequest.of("GET", base + "Image/attachment?level=core")).status())
                .isEqualTo(400);
        assertThat(attachments.handle(AasRequest.of("PUT", base + "Image/attachment")).status()).isEqualTo(501);
    }

    @Test
    void v32ChangeTrackingIsNotImplementedWhileOlderVersionsIgnoreTheUnknownParameters() {
        for (var representation : List.of("", "/$metadata", "/$value", "/$reference", "/$path")) {
            for (var parameter : List.of("createdFrom", "updatedFrom")) {
                var path = "/submodels" + representation + "?" + parameter + "=2026-01-01T00:00:00Z";
                var response = get(path);
                assertThat(response.status()).as(path).isEqualTo(501);
                assertThat(json(response).get("messages").get(0).get("text").asText()).contains(parameter)
                        .contains("not implemented");
                for (var older : List.of(ApiVersion.V3_0, ApiVersion.V3_1)) {
                    assertThat(handler(older, provider).handle(AasRequest.of("GET", "/api/t1" + path)).status())
                            .as(older + " " + path).isEqualTo(200);
                }
            }
        }
        assertThat(get("/submodels/$recent-changes").status()).isEqualTo(501);
        assertThat(json(get("/submodels/$recent-changes")).get("messages").get(0).get("text").asText())
                .isEqualTo("GET /submodels/$recent-changes is not implemented by this server");
        assertThat(handler(ApiVersion.V3_1, provider).handle(AasRequest.of("GET", "/api/t1/submodels/$recent-changes"))
                .status()).isEqualTo(404);
        assertThat(get("/submodels?someOtherParameter=1").status()).isEqualTo(200);
    }

    /**
     * One rule for level=core: the addressed resource and its direct children. The submodel and its list of
     * elements are the same content, so core gives the top-level elements without their children on both, in
     * every representation; an element gives itself and its direct children.
     */
    @Test
    void levelCoreFollowsOneRuleOnTheSubmodelAndItsElementList() {
        var submodelPath = text(get("/submodels/" + NAMEPLATE + "/$path?level=core"));
        var listPath = json(get("/submodels/" + NAMEPLATE + "/submodel-elements/$path?level=core")).get("result");

        assertThat(listPath.toString()).isEqualTo(submodelPath);
        assertThat(json(get("/submodels/" + NAMEPLATE + "/submodel-elements/$path")).get("result"))
                .extracting(JsonNode::asText).contains("Nameplate.Address.City");
        var listCore = json(get("/submodels/" + NAMEPLATE + "/submodel-elements?level=core")).get("result");
        var submodelCore = json(get("/submodels/" + NAMEPLATE + "?level=core")).get("submodelElements");
        assertThat(listCore).isEqualTo(submodelCore);
        assertThat(listCore.get(3).has("value")).isFalse();
        assertThat(json(get("/submodels/" + NAMEPLATE + "/submodel-elements/$value?level=core")).get("result"))
                .isEqualTo(json(get("/submodels/" + NAMEPLATE + "/$value?level=core")));
        assertThat(text(get("/submodels/" + NAMEPLATE + "/submodel-elements/Nameplate/$path?level=core")))
                .isEqualTo("[\"Nameplate\",\"Nameplate.Serial\",\"Nameplate.Address\"]");
    }

    @Test
    void theMethodIsCheckedBeforeIdsAndPathsAreParsed() {
        assertThat(handler.handle(AasRequest.of("PUT", "/api/t1/submodels/!!!")).status()).isEqualTo(501);
        assertThat(handler.handle(AasRequest.of("DELETE", "/api/t1/submodels/!!!/submodel-elements/a%5B0")).status())
                .isEqualTo(501);
        var notAllowed = handler.handle(AasRequest.of("POST", "/api/t1/submodels/!!!"));
        assertThat(notAllowed.status()).isEqualTo(405);
        assertThat(notAllowed.header("Allow")).contains("GET, HEAD, PUT, PATCH, DELETE");
        assertThat(handler.handle(AasRequest.of("GET", "/api/t1/submodels/!!!")).status()).isEqualTo(400);
        assertThat(handler.handle(AasRequest.of("GET", "/api/t1/submodels/!!!/unknown")).status()).isEqualTo(404);
    }

    @Test
    void serializationWithoutIdsFollowsTheCursorsOfNativelyPagingProviders() {
        var paging = TestProviders.Paging.sized(2, TestSubmodels.plain("urn:p:1", "P1", null),
                TestSubmodels.plain("urn:p:2", "P2", null), TestSubmodels.plain("urn:p:3", "P3", null));
        var both = handler(ApiVersion.V3_2, provider, paging);

        var response = both.handle(AasRequest.of("GET", "/api/t1/serialization"));

        assertThat(response.status()).isEqualTo(200);
        var ids = new java.util.ArrayList<String>();
        json(response).get("submodels").forEach(s -> ids.add(s.get("id").asText()));
        assertThat(ids).containsExactlyInAnyOrder("urn:test:sm:nameplate", "urn:test:sm:other", "urn:p:1", "urn:p:2",
                "urn:p:3");
        assertThat(paging.listRequests).hasSize(2);
    }

    @Test
    void serializationDoesNotLoopOverAProviderThatRepeatsItsCursor() {
        var stuck = new TestProviders.Fixed(TestSubmodels.plain("urn:s:1", "S1", null)) {
            @Override
            public org.eclipse.slm.aas.core.paging.Page<Submodel> listSubmodels(
                    org.eclipse.slm.aas.server.core.provider.SubmodelFilter filter,
                    org.eclipse.slm.aas.core.paging.PageRequest page,
                    org.eclipse.slm.aas.server.core.provider.RequestContext ctx) {
                return new org.eclipse.slm.aas.core.paging.Page<>(List.of(TestSubmodels.plain("urn:s:1", "S1", null)),
                        java.util.Optional.of("same"));
            }
        };

        assertThat(handler(ApiVersion.V3_2, stuck).handle(AasRequest.of("GET", "/api/t1/serialization")).status())
                .isEqualTo(500);
    }

    @Test
    void base64UrlIdsWithInvalidUtf8AreBadRequests() {
        var invalid = java.util.Base64.getUrlEncoder().withoutPadding()
                .encodeToString(new byte[] {'u', (byte) 0xC3, (byte) 0x28});

        assertThat(get("/submodels/" + invalid).status()).isEqualTo(400);
        assertThat(get("/submodels?semanticId=" + invalid).status()).isEqualTo(400);
        assertThat(get("/serialization?submodelIds=" + invalid).status()).isEqualTo(400);
        assertThat(text(get("/submodels/" + invalid))).contains("UTF-8");
    }

    @Test
    void headAnswersLikeGetWithoutBody() {
        for (var path : List.of("/submodels", "/submodels/" + NAMEPLATE, "/submodels/" + NAMEPLATE + "/$value",
                "/submodels/" + NAMEPLATE + "/submodel-elements/Temperature", "/description", "/serialization",
                "/submodels/" + IdEncoder.encode("urn:missing"), "/submodels?limit=0")) {
            var get = handler.handle(AasRequest.of("GET", "/api/t1" + path));
            var head = handler.handle(AasRequest.of("HEAD", "/api/t1" + path));

            assertThat(head.status()).as(path).isEqualTo(get.status());
            assertThat(head.headers()).as(path).isEqualTo(get.headers());
            assertThat(head.bodyBytes()).as(path).isEmpty();
            assertThat(get.bodyBytes()).as(path).isNotEmpty();
        }
        assertThat(handler.handle(AasRequest.of("HEAD", "/api/t1/submodels/" + NAMEPLATE + "/submodel-elements/Temperature/invoke"))
                .status()).isEqualTo(405);
    }

    @Test
    void providerFailuresBecome500WithCorrelationId() {
        var failing = handler(ApiVersion.V3_2, new TestProviders.Failing(new IllegalStateException("secret")));

        var response = failing.handle(AasRequest.of("GET", "/api/t1/submodels/" + IdEncoder.encode("urn:test:failing:1")));

        assertThat(response.status()).isEqualTo(500);
        assertThat(json(response).get("messages").get(0).get("correlationId").asText()).isEqualTo("corr-42");
        assertThat(text(response)).doesNotContain("secret");
    }

    @Test
    void readsServeEveryPathTheServerPublishes() {
        var lenient = handler(ApiVersion.V3_2, new TestProviders.Fixed(TestSubmodels.lenient()));
        var base = "/api/t1/submodels/" + IdEncoder.encode("urn:test:sm:lenient");

        var paths = json(lenient.handle(AasRequest.of("GET", base + "/$path")));
        var published = new java.util.ArrayList<String>();
        paths.forEach(p -> published.add(p.asText()));
        // bad.dot, bad[x], a/b and $value cannot be addressed, so they are not published
        assertThat(published).containsExactly("3abc", "Name With Space", "Group 1", "Group 1.Child 1");
        assertThat(json(lenient.handle(AasRequest.of("GET", base + "/submodel-elements/$path"))).get("result"))
                .extracting(JsonNode::asText).containsExactly("3abc", "Name With Space", "Group 1", "Group 1.Child 1");
        for (var path : published) {
            var response = lenient.handle(AasRequest.of("GET", base + "/submodel-elements/"
                    + path.replace(" ", "%20")));
            assertThat(response.status()).as(path).isEqualTo(200);
        }
        assertThat(json(lenient.handle(AasRequest.of("GET", base + "/submodel-elements/Name%20With%20Space/$value")))
                .asText()).isEqualTo("space");
        assertThat(json(lenient.handle(AasRequest.of("GET", base + "/submodel-elements/3abc"))).get("idShort")
                .asText()).isEqualTo("3abc");
        assertThat(lenient.handle(AasRequest.of("GET", base + "/submodel-elements/Group%201..x")).status())
                .isEqualTo(400);
        assertThat(lenient.handle(AasRequest.of("GET", base + "/submodel-elements/A%5B0")).status()).isEqualTo(400);
        assertThat(lenient.handle(AasRequest.of("GET", base + "/submodel-elements/Missing%20One")).status())
                .isEqualTo(404);
    }

    @Test
    void checkedExceptionsOfProvidersBecome500Too() {
        var sneaky = new TestProviders.Failing(new IllegalStateException("unused")) {
            @Override
            public java.util.Optional<Submodel> getSubmodel(String submodelId,
                    org.eclipse.slm.aas.server.core.provider.RequestContext ctx) {
                return AasEndpointHandlerTest.<RuntimeException, java.util.Optional<Submodel>>sneakyThrow(
                        new java.io.IOException("disk gone"));
            }
        };

        var response = handler(ApiVersion.V3_2, sneaky)
                .handle(AasRequest.of("GET", "/api/t1/submodels/" + IdEncoder.encode("urn:test:failing:1")));

        assertThat(response.status()).isEqualTo(500);
        assertThat(text(response)).contains("corr-42").doesNotContain("disk gone");
    }

    @SuppressWarnings("unchecked")
    private static <E extends Throwable, R> R sneakyThrow(Throwable throwable) throws E {
        throw (E) throwable;
    }

    @Test
    void domainErrorsOfProvidersKeepTheirStatus() {
        for (var failure : List.<org.eclipse.slm.aas.server.core.error.AasServerException>of(
                new org.eclipse.slm.aas.server.core.error.UnauthorizedException("login first"),
                new org.eclipse.slm.aas.server.core.error.ForbiddenException("no"),
                new org.eclipse.slm.aas.server.core.error.ConflictException("dup"))) {
            var response = handler(ApiVersion.V3_2, new TestProviders.Failing(failure))
                    .handle(AasRequest.of("GET", "/api/t1/submodels/" + IdEncoder.encode("urn:test:failing:1")));

            assertThat(response.status()).isEqualTo(failure.status());
            assertThat(json(response).get("messages").get(0).get("text").asText()).isEqualTo(failure.getMessage());
        }
    }

    @Test
    void unauthorizedAnswersChallengeForBearerToken() {
        var response = handler(ApiVersion.V3_2, new TestProviders.Failing(
                new org.eclipse.slm.aas.server.core.error.UnauthorizedException("login first")))
                .handle(AasRequest.of("GET", "/api/t1/submodels/" + IdEncoder.encode("urn:test:failing:1")));

        assertThat(response.status()).isEqualTo(401);
        assertThat(response.header("WWW-Authenticate")).contains("Bearer");
    }

    @Test
    void adaptersCanAnswerFailuresOutsideOfHandle() {
        assertThat(handler.errorResponse(new org.eclipse.slm.aas.server.core.error.BadRequestException("bad")).status())
                .isEqualTo(400);
        assertThat(handler.errorResponse(new IllegalStateException("x")).status()).isEqualTo(500);
    }

    @Test
    void providersGetPathVariablesCallerAndExternalBaseUrl() {
        Principal alice = () -> "alice";
        var request = AasRequest.of("GET", "/api/t%C3%BC1/submodels/" + NAMEPLATE)
                .withBaseUrl(URI.create("https://example.com/app"))
                .withCaller(alice, "token-1").withHeader("X-Test", "one");

        assertThat(handler.handle(request).status()).isEqualTo(200);

        var ctx = provider.contexts.getLast();
        assertThat(ctx.apiVersion()).isEqualTo(ApiVersion.V3_2);
        assertThat(ctx.pathVariables()).isEqualTo(Map.of("tenant", "tü1"));
        assertThat(ctx.principal()).contains(alice);
        assertThat(ctx.bearerToken()).contains("token-1");
        assertThat(ctx.externalBaseUrl()).isEqualTo(URI.create("https://example.com/app"));
        assertThat(ctx.servicePath()).isEqualTo("/api/t%C3%BC1");
        assertThat(ctx.serviceUrl()).isEqualTo("https://example.com/app/api/t%C3%BC1");
        assertThat(ctx.header("x-test")).containsExactly("one");
    }

    @Test
    void configuredExternalBaseUrlWinsOverTheRequest() {
        var endpoint = AasEndpoint.builder("/api/{tenant}").submodels(provider)
                .externalBaseUrl(URI.create("https://public.example.com/slm")).build();

        AasEndpointHandler.of(endpoint).handle(AasRequest.of("GET", "/api/t1/submodels/" + NAMEPLATE)
                .withBaseUrl(URI.create("http://internal:8080")));

        assertThat(provider.contexts.getLast().externalBaseUrl()).isEqualTo(URI.create("https://public.example.com/slm"));
    }

    @Test
    void serializationReturnsTheJsonEnvironmentOfTheRequestedSubmodels() throws Exception {
        var response = get("/serialization?submodelIds=" + NAMEPLATE + "&includeConceptDescriptions=false");

        assertThat(response.status()).isEqualTo(200);
        var environment = AasJson.mapper().readValue(response.bodyBytes(), Environment.class);
        assertThat(environment.getSubmodels()).extracting(Submodel::getId).containsExactly("urn:test:sm:nameplate");
        assertThat(AasJson.mapper().readValue(get("/serialization").bodyBytes(), Environment.class).getSubmodels())
                .hasSize(2);
        assertThat(get("/serialization?aasIds=" + IdEncoder.encode("urn:shell")).status()).isEqualTo(404);
        assertThat(handler.handle(AasRequest.of("GET", "/api/t1/serialization")
                .withHeader("Accept", "text/plain")).status()).isEqualTo(501);
        assertThat(handler.handle(AasRequest.of("GET", "/api/t1/serialization")
                .withHeader("Accept", "application/json, text/plain")).status()).isEqualTo(200);
        assertThat(get("/serialization?includeConceptDescriptions=yes").status()).isEqualTo(400);
    }

    @Test
    void responsesNeverExposeProviderObjectsForModification() {
        get("/submodels/" + NAMEPLATE + "?level=core");
        get("/submodels/" + NAMEPLATE + "/$metadata");

        assertThat(provider.getSubmodel("urn:test:sm:nameplate", null).orElseThrow())
                .isEqualTo(TestSubmodels.nameplate());
    }
}
