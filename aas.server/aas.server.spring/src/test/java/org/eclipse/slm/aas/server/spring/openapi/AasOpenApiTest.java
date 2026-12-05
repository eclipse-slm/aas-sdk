package org.eclipse.slm.aas.server.spring.openapi;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.parameters.Parameter;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.spring.FixtureProvider;
import org.eclipse.slm.aas.server.spring.MemoryShellProvider;
import org.eclipse.slm.aas.server.spring.MemorySubmodelProvider;
import org.eclipse.slm.aas.server.spring.ResourceShellProvider;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

class AasOpenApiTest {

    private static final String ELEMENT = "/submodels/{submodelIdentifier}/submodel-elements/{idShortPath}";

    private static OpenAPI document(AasEndpoint endpoint) {
        var openApi = new OpenAPI();
        AasOpenApi.customizer(endpoint).customise(openApi);
        return openApi;
    }

    private static Operation operation(OpenAPI openApi, PathItem.HttpMethod method, String path) {
        var item = openApi.getPaths().get(path);
        assertThat(item).as(path).isNotNull();
        var operation = item.readOperationsMap().get(method);
        assertThat(operation).as(method + " " + path).isNotNull();
        return operation;
    }

    private static Schema<?> property(Schema<?> schema, String name) {
        return (Schema<?>) schema.getProperties().get(name);
    }

    private static List<String> parameterNames(Operation operation) {
        return operation.getParameters().stream().map(Parameter::getName).toList();
    }

    private static AasEndpoint writable(ApiVersion version) {
        return AasEndpoint.builder("/w").apiVersion(version).submodels(new MemorySubmodelProvider())
                .shells(new MemoryShellProvider()).build();
    }

    @Test
    void groupNamesFollowTheBasePath() {
        assertThat(AasOpenApi.groupName(AasEndpoint.builder("/resources/{resourceId}")
                .submodels(new FixtureProvider()).build())).isEqualTo("aas-resources-resourceId");
        assertThat(AasOpenApi.groupName(AasEndpoint.builder("/services/offerings/{offeringId}/versions")
                .submodels(new FixtureProvider()).build())).isEqualTo("aas-services-offerings-offeringId-versions");
        assertThat(AasOpenApi.groupName(AasEndpoint.builder("/").submodels(new FixtureProvider()).build()))
                .isEqualTo("aas");
    }

    @Test
    void documentsTheServedPathsWithTheBasePathVariablesAsPathParameters() {
        var endpoint = AasEndpoint.builder("/resources/{resourceId}").shells(new ResourceShellProvider())
                .shellRepository(false).aasService(ctx -> "Resource_" + ctx.pathVariable("resourceId"))
                .submodels(new FixtureProvider()).build();

        var openApi = document(endpoint);

        assertThat(openApi.getPaths()).containsKeys("/resources/{resourceId}/description",
                "/resources/{resourceId}/aas", "/resources/{resourceId}/aas/submodels/{submodelIdentifier}/$value",
                "/resources/{resourceId}/submodels");
        assertThat(openApi.getPaths().keySet()).noneMatch(path -> path.contains("/shells"));
        var value = operation(openApi, PathItem.HttpMethod.GET,
                "/resources/{resourceId}/aas/submodels/{submodelIdentifier}/$value");
        assertThat(parameterNames(value)).containsExactly("resourceId", "submodelIdentifier", "level", "extent");
        assertThat(value.getParameters().getFirst().getIn()).isEqualTo("path");
        assertThat(value.getParameters().getFirst().getRequired()).isTrue();
        assertThat(value.getParameters().get(1).getSchema().getFormat()).isEqualTo("byte");
        assertThat(value.getParameters().get(2).getSchema().getEnum()).containsExactly("deep", "core");
        assertThat(value.getTags()).containsExactly("Asset Administration Shell API");
        assertThat(value.getResponses().get("200").getContent().get("application/json").getSchema().get$ref())
                .isEqualTo("#/components/schemas/SubmodelValue");
        assertThat(value.getResponses().get("404").getContent().get("application/json").getSchema().get$ref())
                .isEqualTo("#/components/schemas/Result");
    }

    @Test
    void readOnlyEndpointsDocumentNoWrites() {
        var openApi = document(AasEndpoint.builder("/api").submodels(new FixtureProvider()).build());

        assertThat(openApi.getPaths().values()).allSatisfy(item ->
                assertThat(item.readOperationsMap().keySet()).containsExactly(PathItem.HttpMethod.GET));
        assertThat(openApi.getPaths()).doesNotContainKey("/api" + ELEMENT + "/invoke");
        var list = operation(openApi, PathItem.HttpMethod.GET, "/api/submodels");
        assertThat(parameterNames(list)).containsExactly("semanticId", "idShort", "limit", "cursor", "level",
                "extent");
        assertThat(list.getParameters().get(2).getSchema().getMinimum()).isEqualByComparingTo("1");
    }

    @Test
    void writesHaveTheirBodiesAndStatuses() {
        var openApi = document(writable(ApiVersion.V3_2));

        var post = operation(openApi, PathItem.HttpMethod.POST, "/w/submodels");
        assertThat(post.getRequestBody().getContent().get("application/json").getSchema().get$ref())
                .isEqualTo("#/components/schemas/Submodel");
        assertThat(post.getResponses()).containsKeys("201", "409", "413");
        assertThat(post.getResponses().get("201").getHeaders()).containsKey("Location");
        assertThat(post.getResponses().get("201").getContent().get("application/json").getSchema().get$ref())
                .isEqualTo("#/components/schemas/Submodel");
        var put = operation(openApi, PathItem.HttpMethod.PUT, "/w/submodels/{submodelIdentifier}");
        assertThat(put.getResponses()).containsKeys("201", "204");
        assertThat(put.getResponses().get("204").getContent()).isNull();
        var async = operation(openApi, PathItem.HttpMethod.POST, "/w" + ELEMENT + "/invoke-async");
        assertThat(async.getResponses().get("202").getHeaders()).containsKey("Location");
        assertThat(async.getResponses().get("503").getHeaders()).containsKey("Retry-After");
        var upload = operation(openApi, PathItem.HttpMethod.PUT, "/w" + ELEMENT + "/attachment");
        var form = upload.getRequestBody().getContent().get("multipart/form-data").getSchema();
        assertThat(form.getProperties()).containsOnlyKeys("file");
        assertThat(property(form, "file").getFormat()).isEqualTo("binary");
        var download = operation(openApi, PathItem.HttpMethod.GET, "/w" + ELEMENT + "/attachment");
        assertThat(download.getResponses().get("200").getContent()).containsOnlyKeys("application/octet-stream");
    }

    @Test
    void uploadsBeforeV32HaveTheFileNamePart() {
        var openApi = document(writable(ApiVersion.V3_0));

        var upload = operation(openApi, PathItem.HttpMethod.PUT, "/w" + ELEMENT + "/attachment");
        var form = upload.getRequestBody().getContent().get("multipart/form-data").getSchema();
        assertThat(form.getProperties()).containsOnlyKeys("file", "fileName");
        assertThat(form.getRequired()).containsExactly("file", "fileName");
        assertThat(operation(openApi, PathItem.HttpMethod.PUT, "/w/submodels/{submodelIdentifier}").getResponses())
                .doesNotContainKey("201");
    }

    @Test
    void componentsDescribeTheEnvelopesAndNameTheMetamodelTypes() {
        var openApi = document(writable(ApiVersion.V3_2));
        var schemas = openApi.getComponents().getSchemas();

        assertThat(schemas).containsKeys("Result", "Message", "PagingMetadata", "GetSubmodelsResult", "Submodel",
                "GetSubmodelElementsValueResult", "SubmodelElementValue", "GetPathItemsResult", "OperationRequest",
                "BaseOperationResult", "ServiceDescription", "Environment", "AssetAdministrationShell");
        var page = schemas.get("GetSubmodelsResult");
        assertThat(page.getProperties()).containsOnlyKeys("paging_metadata", "result");
        assertThat(property(page, "result").getItems().get$ref()).isEqualTo("#/components/schemas/Submodel");
        assertThat(property(schemas.get("GetPathItemsResult"), "result").getItems().getType())
                .isEqualTo("string");
        assertThat(schemas.get("Submodel").getType()).isEqualTo("object");
        assertThat(schemas.get("Submodel").getTypes()).containsExactly("object");
        assertThat(schemas.get("Submodel").getDescription()).contains("IDTA-01001", "V3.2");
        assertThat(schemas.get("Submodel").getExternalDocs().getUrl()).isEqualTo(AasSchemas.SPECIFICATION);
        assertThat(property(schemas.get("Result"), "messages").getItems().get$ref())
                .isEqualTo("#/components/schemas/Message");
    }

    @Test
    void serializationOffersTheFormatsOnTheClassPath() {
        var openApi = document(AasEndpoint.builder("/api").submodels(new FixtureProvider()).build());

        var serialization = operation(openApi, PathItem.HttpMethod.GET, "/api/serialization");
        assertThat(serialization.getResponses().get("200").getContent()).containsOnlyKeys("application/json",
                "application/xml", "application/aas+zip");
        assertThat(parameterNames(serialization)).containsExactly("aasIds", "submodelIds",
                "includeConceptDescriptions");
        assertThat(serialization.getParameters().getFirst().getSchema().getItems().getFormat()).isEqualTo("byte");
        assertThat(serialization.getParameters().getFirst().getExplode()).isTrue();
    }

    @Test
    void operationIdsAreUniqueAndTagsListedOnce() {
        var openApi = document(writable(ApiVersion.V3_2));
        AasOpenApi.customizer(AasEndpoint.builder("/other").submodels(new FixtureProvider()).build())
                .customise(openApi);

        var ids = openApi.getPaths().values().stream().flatMap(item -> item.readOperations().stream())
                .map(Operation::getOperationId).toList();
        assertThat(ids).doesNotHaveDuplicates().contains("getWSubmodelsSubmodelIdentifierValue",
                "getOtherSubmodelsSubmodelIdentifierValue");
        assertThat(openApi.getTags()).extracting(t -> t.getName()).doesNotHaveDuplicates()
                .contains("Submodel Repository API", "Asset Administration Shell Repository API", "Description API");
    }

    @Test
    void theCustomizerKeepsWhatTheDocumentHasAndTheGroupReplacesIt() {
        var endpoint = AasEndpoint.builder("/api").submodels(new FixtureProvider()).build();
        var openApi = new OpenAPI().paths(new Paths().addPathItem("/app", new PathItem()));
        AasOpenApi.customizer(endpoint).customise(openApi);
        assertThat(openApi.getPaths()).containsKeys("/app", "/api/submodels");

        var group = AasOpenApi.group(endpoint);
        assertThat(group.getGroup()).isEqualTo("aas-api");
        assertThat(group.getDisplayName()).isEqualTo("AAS /api (V3.2)");
        var grouped = new OpenAPI().paths(new Paths().addPathItem("/api/health", new PathItem()));
        group.getOpenApiCustomizers().forEach(customizer -> customizer.customise(grouped));
        assertThat(grouped.getPaths()).doesNotContainKey("/api/health").containsKey("/api/submodels");
        assertThat(grouped.getInfo().getTitle()).isEqualTo("Asset Administration Shell API /api");
        assertThat(grouped.getInfo().getVersion()).isEqualTo("3.2");
        assertThat(grouped.getPaths().values().stream().flatMap(item -> item.readOperations().stream())
                .map(Operation::getOperationId).filter(Objects::isNull)).isEmpty();
    }
}
