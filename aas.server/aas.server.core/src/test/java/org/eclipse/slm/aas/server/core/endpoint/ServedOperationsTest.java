package org.eclipse.slm.aas.server.core.endpoint;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.ServedOperation.Api;
import org.eclipse.slm.aas.server.core.endpoint.ServedOperation.Parameter;
import org.eclipse.slm.aas.server.core.endpoint.ServedOperation.Payload;
import org.eclipse.slm.aas.server.core.handler.AasEndpointHandler;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.testing.MemoryProviders;
import org.eclipse.slm.aas.server.core.testing.TestProviders;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ServedOperationsTest {

    private static final String SUBMODEL = "/submodels/{submodelIdentifier}";
    private static final String ELEMENT = SUBMODEL + "/submodel-elements/{idShortPath}";

    private static List<String> names(AasEndpoint endpoint) {
        return ServedOperations.of(endpoint).stream().map(ServedOperation::toString).toList();
    }

    private static ServedOperation find(AasEndpoint endpoint, String method, String path) {
        return ServedOperations.of(endpoint).stream()
                .filter(o -> o.method().equals(method) && o.path().equals(path)).findFirst()
                .orElseThrow(() -> new AssertionError(method + " " + path + " not served: " + names(endpoint)));
    }

    private static AasEndpoint full(ApiVersion version) {
        return AasEndpoint.builder("/api/{tenant}").apiVersion(version)
                .shells(new MemoryProviders.Shells("urn:aas:"))
                .submodels(new MemoryProviders.Full("urn:sm:", (operation, request) -> null))
                .conceptDescriptions(new MemoryProviders.ConceptDescriptions("urn:cd:"))
                .aasService("urn:aas:1").build();
    }

    @Test
    void aReadOnlySubmodelEndpointServesTheReadsOfTheSubmodelRepositoryOnly() {
        var endpoint = AasEndpoint.builder("/api").submodels(new TestProviders.Fixed()).build();

        assertThat(names(endpoint)).contains("GET /description", "GET /serialization", "GET /submodels",
                "GET /submodels/$metadata", "GET /submodels/$value", "GET /submodels/$reference", "GET /submodels/$path",
                "GET " + SUBMODEL, "GET " + SUBMODEL + "/$value", "GET " + SUBMODEL + "/submodel-elements",
                "GET " + ELEMENT, "GET " + ELEMENT + "/$path", "GET " + ELEMENT + "/attachment");
        assertThat(ServedOperations.of(endpoint)).allSatisfy(operation -> {
            assertThat(operation.method()).isEqualTo("GET");
            assertThat(operation.path()).doesNotStartWith("/shells").doesNotStartWith("/aas")
                    .doesNotStartWith("/concept-descriptions").doesNotContain("invoke").doesNotContain("operation-")
                    .doesNotContain("$signed").doesNotContain("$history").doesNotContain("$recent-changes");
        });
        assertThat(ServedOperations.of(endpoint)).extracting(ServedOperation::toString).doesNotHaveDuplicates();
    }

    @Test
    void listsHaveTheirFiltersPagingAndTheModifiersOfTheRepresentation() {
        var endpoint = AasEndpoint.builder("/api").submodels(new TestProviders.Fixed()).build();

        var list = find(endpoint, "GET", "/submodels");
        assertThat(list.api()).isEqualTo(Api.SUBMODEL_REPOSITORY);
        assertThat(list.pathParameters()).isEmpty();
        assertThat(list.queryParameters()).containsExactly(Parameter.SEMANTIC_ID, Parameter.ID_SHORT, Parameter.LIMIT,
                Parameter.CURSOR, Parameter.LEVEL, Parameter.EXTENT);
        assertThat(list.responseBody()).contains(Payload.SUBMODEL_PAGE);
        assertThat(list.responseMediaTypes()).containsExactly("application/json");
        assertThat(list.statuses()).containsExactly(200, 400, 401, 403, 500);

        assertThat(find(endpoint, "GET", "/submodels/$reference").queryParameters()).containsExactly(
                Parameter.SEMANTIC_ID, Parameter.ID_SHORT, Parameter.LIMIT, Parameter.CURSOR, Parameter.LEVEL_CORE);
        var metadata = find(endpoint, "GET", SUBMODEL + "/$metadata");
        assertThat(metadata.queryParameters()).isEmpty();
        assertThat(metadata.pathParameters()).containsExactly("submodelIdentifier");
        assertThat(metadata.responseBody()).contains(Payload.SUBMODEL_METADATA);
        assertThat(metadata.statuses()).containsExactly(200, 400, 401, 403, 404, 500);
        var value = find(endpoint, "GET", ELEMENT + "/$value");
        assertThat(value.pathParameters()).containsExactly("submodelIdentifier", "idShortPath");
        assertThat(value.queryParameters()).containsExactly(Parameter.LEVEL, Parameter.EXTENT);
        assertThat(value.responseBody()).contains(Payload.SUBMODEL_ELEMENT_VALUE);
        assertThat(find(endpoint, "GET", ELEMENT + "/attachment").responseMediaTypes())
                .containsExactly("application/octet-stream");
    }

    @Test
    void theCapabilitiesOfTheProvidersAddTheirWritesOperationsAndAttachments() {
        var endpoint = full(ApiVersion.V3_2);

        assertThat(names(endpoint)).contains("POST /shells", "PUT /shells/{aasIdentifier}",
                "DELETE /shells/{aasIdentifier}", "PUT /shells/{aasIdentifier}/asset-information",
                "GET /shells/{aasIdentifier}/asset-information/thumbnail",
                "PUT /shells/{aasIdentifier}/asset-information/thumbnail",
                "POST /shells/{aasIdentifier}/submodel-refs",
                "DELETE /shells/{aasIdentifier}/submodel-refs/{submodelIdentifier}",
                "DELETE /shells/{aasIdentifier}/submodels/{submodelIdentifier}", "PUT /aas", "POST /submodels",
                "PUT " + SUBMODEL, "PATCH " + SUBMODEL, "PATCH " + SUBMODEL + "/$metadata", "PATCH " + SUBMODEL + "/$value",
                "DELETE " + SUBMODEL, "POST " + SUBMODEL + "/submodel-elements", "POST " + ELEMENT, "PUT " + ELEMENT,
                "PUT " + ELEMENT + "/attachment", "DELETE " + ELEMENT + "/attachment", "POST " + ELEMENT + "/invoke",
                "POST " + ELEMENT + "/invoke/$value", "POST " + ELEMENT + "/invoke-async",
                "GET " + ELEMENT + "/operation-status/{handleId}", "GET " + ELEMENT + "/operation-results/{handleId}/$value",
                "POST /concept-descriptions", "PUT /concept-descriptions/{cdIdentifier}",
                "DELETE /concept-descriptions/{cdIdentifier}");
        assertThat(names(endpoint)).doesNotContain("DELETE /aas", "PATCH /shells/{aasIdentifier}",
                "PUT " + SUBMODEL + "/$value");

        var post = find(endpoint, "POST", "/submodels");
        assertThat(post.requestBody()).contains(Payload.SUBMODEL);
        assertThat(post.responseBody()).contains(Payload.SUBMODEL);
        assertThat(post.statuses()).containsExactly(201, 400, 401, 403, 409, 413, 500);
        assertThat(find(endpoint, "PATCH", ELEMENT + "/$value").requestBody())
                .contains(Payload.SUBMODEL_ELEMENT_VALUE);
        var invoke = find(endpoint, "POST", ELEMENT + "/invoke/$value");
        assertThat(invoke.requestBody()).contains(Payload.OPERATION_REQUEST_VALUE_ONLY);
        assertThat(invoke.responseBody()).contains(Payload.OPERATION_RESULT_VALUE_ONLY);
        var async = find(endpoint, "POST", ELEMENT + "/invoke-async");
        assertThat(async.responseBody()).isEmpty();
        assertThat(async.statuses()).containsExactly(202, 400, 401, 403, 404, 413, 500, 503);
        var status = find(endpoint, "GET", ELEMENT + "/operation-status/{handleId}");
        assertThat(status.pathParameters()).containsExactly("submodelIdentifier", "idShortPath", "handleId");
        assertThat(status.responseBody()).contains(Payload.BASE_OPERATION_RESULT);
        assertThat(status.statuses()).contains(200, 302);
        var upload = find(endpoint, "PUT", ELEMENT + "/attachment");
        assertThat(upload.requestBody()).contains(Payload.FILE_UPLOAD);
        assertThat(upload.statuses()).contains(204);
        assertThat(find(endpoint, "DELETE", ELEMENT + "/attachment").statuses()).contains(200).doesNotContain(204);
        assertThat(find(endpoint, "DELETE", "/shells/{aasIdentifier}/submodel-refs/{submodelIdentifier}").statuses())
                .contains(204, 409);
    }

    @Test
    void putAnswers201FromV31ExceptBelowTheAasServiceForm() {
        var v30 = full(ApiVersion.V3_0);
        var v31 = full(ApiVersion.V3_1);

        assertThat(find(v30, "PUT", SUBMODEL).statuses()).contains(204).doesNotContain(201);
        assertThat(find(v30, "PUT", SUBMODEL).responseBody()).isEmpty();
        assertThat(find(v31, "PUT", SUBMODEL).statuses()).contains(201, 204);
        assertThat(find(v31, "PUT", SUBMODEL).responseBody()).contains(Payload.SUBMODEL);
        assertThat(find(v31, "PUT", "/shells/{aasIdentifier}").statuses()).contains(201, 204);
        assertThat(find(v31, "PUT", "/aas").statuses()).contains(204).doesNotContain(201);
        assertThat(find(v31, "PUT", "/aas/submodels/{submodelIdentifier}").statuses()).doesNotContain(201);
        assertThat(find(v31, "PUT", "/aas/submodels/{submodelIdentifier}/submodel-elements/{idShortPath}").statuses())
                .contains(201, 204);
        assertThat(find(v31, "PUT", "/concept-descriptions/{cdIdentifier}").statuses()).contains(201, 204);
    }

    @Test
    void theAasServiceFormWithoutRepositoryServesAasPathsOnly() {
        var endpoint = AasEndpoint.builder("/resources/{resourceId}").shells(new TestProviders.FixedShells())
                .shellRepository(false).aasService(ctx -> "Resource_" + ctx.pathVariable("resourceId"))
                .submodels(new TestProviders.Fixed()).build();

        assertThat(names(endpoint)).contains("GET /aas", "GET /aas/$reference", "GET /aas/asset-information",
                "GET /aas/submodel-refs", "GET /aas/submodels/{submodelIdentifier}/$value",
                "GET /aas/submodels/{submodelIdentifier}/submodel-elements/{idShortPath}");
        assertThat(names(endpoint)).noneMatch(name -> name.contains("/shells"))
                .doesNotContain("GET /aas/asset-information/thumbnail");
        assertThat(find(endpoint, "GET", "/aas").api()).isEqualTo(Api.AAS_SERVICE);
        assertThat(find(endpoint, "GET", "/aas").statuses()).contains(404);
        assertThat(find(endpoint, "GET", "/aas/submodels/{submodelIdentifier}/$reference").queryParameters())
                .containsExactly(Parameter.LEVEL_CORE);
    }

    @Test
    void shellsAndConceptDescriptionsHaveTheirFilters() {
        var endpoint = AasEndpoint.builder("/api").shells(new TestProviders.FixedShells())
                .conceptDescriptions(new TestProviders.FixedConceptDescriptions()).build();

        assertThat(find(endpoint, "GET", "/shells").queryParameters()).containsExactly(Parameter.ASSET_IDS,
                Parameter.ID_SHORT, Parameter.LIMIT, Parameter.CURSOR);
        assertThat(find(endpoint, "GET", "/shells/$reference").responseBody()).contains(Payload.REFERENCE_PAGE);
        assertThat(find(endpoint, "GET", "/shells/{aasIdentifier}/submodel-refs").queryParameters())
                .containsExactly(Parameter.LIMIT, Parameter.CURSOR);
        assertThat(find(endpoint, "GET", "/concept-descriptions").queryParameters()).containsExactly(
                Parameter.ID_SHORT, Parameter.IS_CASE_OF, Parameter.DATA_SPECIFICATION_REF, Parameter.LIMIT,
                Parameter.CURSOR);
        assertThat(find(endpoint, "GET", "/concept-descriptions/{cdIdentifier}").api())
                .isEqualTo(Api.CONCEPT_DESCRIPTION_REPOSITORY);
        assertThat(names(endpoint)).noneMatch(name -> name.contains(" /submodels"))
                .doesNotContain("GET /shells/{aasIdentifier}/asset-information/thumbnail");
        var serialization = find(endpoint, "GET", "/serialization");
        assertThat(serialization.queryParameters()).containsExactly(Parameter.AAS_IDS, Parameter.SUBMODEL_IDS,
                Parameter.INCLUDE_CONCEPT_DESCRIPTIONS);
        assertThat(serialization.statuses()).contains(404);
    }

    @ParameterizedTest
    @EnumSource(ApiVersion.class)
    void serializationNamesTheFormatsOfTheClassPathInTheMediaTypesOfTheVersion(ApiVersion version) {
        var endpoint = AasEndpoint.builder("/api").apiVersion(version).submodels(new TestProviders.Fixed()).build();

        assertThat(find(endpoint, "GET", "/serialization").responseMediaTypes()).containsExactly("application/json",
                "application/xml", version.isAtLeast(ApiVersion.V3_2) ? "application/aas+zip"
                        : "application/asset-administration-shell-package+xml");
    }

    @Test
    void withoutSubmodelProvidersTheSuperpathsAreLeftOutAndTheHandlerAnswersThem404() {
        var shell = new DefaultAssetAdministrationShell.Builder().id("urn:aas:1")
                .assetInformation(new DefaultAssetInformation.Builder().assetKind(AssetKind.INSTANCE).build())
                .submodels(new DefaultReference.Builder().type(ReferenceTypes.MODEL_REFERENCE)
                        .keys(new DefaultKey.Builder().type(KeyTypes.SUBMODEL).value("urn:sm:1").build()).build())
                .build();
        var endpoint = AasEndpoint.builder("/api").shells(new MemoryProviders.Shells("urn:aas:", shell))
                .aasService("urn:aas:1").build();

        assertThat(names(endpoint)).noneMatch(name -> name.contains("/submodels"))
                .contains("GET /shells/{aasIdentifier}/submodel-refs", "POST /shells/{aasIdentifier}/submodel-refs",
                        "DELETE /shells/{aasIdentifier}/submodel-refs/{submodelIdentifier}", "GET /aas/submodel-refs",
                        "POST /aas/submodel-refs", "DELETE /aas/submodel-refs/{submodelIdentifier}");
        var handler = AasEndpointHandler.of(endpoint);
        try {
            var id = IdEncoder.encode("urn:sm:1");
            for (var path : List.of("/api/shells/" + IdEncoder.encode("urn:aas:1") + "/submodels/" + id,
                    "/api/aas/submodels/" + id, "/api/aas/submodels/" + id + "/submodel-elements/P/$value")) {
                assertThat(handler.handle(AasRequest.builder().method("GET").rawPath(path).build()).status())
                        .as(path).isEqualTo(404);
            }
        } finally {
            handler.close();
        }
    }

    @ParameterizedTest
    @EnumSource(value = ApiVersion.class, names = {"V3_0", "V3_1", "V3_2"})
    void theHandlerAnswersEveryServedOperationWithoutRefusingTheMethod(ApiVersion version) {
        var endpoint = full(version);
        var handler = AasEndpointHandler.of(endpoint);
        try {
            for (var operation : ServedOperations.of(endpoint)) {
                var path = "/api/t1" + operation.path()
                        .replace("{aasIdentifier}", IdEncoder.encode("urn:aas:1"))
                        .replace("{submodelIdentifier}", IdEncoder.encode("urn:sm:1"))
                        .replace("{cdIdentifier}", IdEncoder.encode("urn:cd:1"))
                        .replace("{idShortPath}", "P").replace("{handleId}", "h");
                var response = handler.handle(AasRequest.builder().method(operation.method()).rawPath(path).build());
                assertThat(response.status()).as(operation.toString()).isNotIn(405, 501);
            }
        } finally {
            handler.close();
        }
    }
}
