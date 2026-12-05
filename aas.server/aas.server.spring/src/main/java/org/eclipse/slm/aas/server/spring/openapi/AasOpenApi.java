package org.eclipse.slm.aas.server.spring.openapi;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.headers.Header;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.parameters.RequestBody;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.tags.Tag;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.endpoint.ServedOperation;
import org.eclipse.slm.aas.server.core.endpoint.ServedOperation.Api;
import org.eclipse.slm.aas.server.core.endpoint.ServedOperation.Payload;
import org.eclipse.slm.aas.server.core.endpoint.ServedOperations;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.models.GroupedOpenApi;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * OpenAPI documentation of {@link AasEndpoint}s for springdoc: the paths, parameters and schemas an endpoint actually
 * serves ({@link ServedOperations}), with the variables of its base path as path parameters.
 *
 * <p>{@code AasOpenApiAutoConfiguration} registers one {@link #group(AasEndpoint) group} per endpoint bean. An
 * application that builds its springdoc documents itself adds an endpoint to any document with
 * {@link #customizer(AasEndpoint)}.
 */
public final class AasOpenApi {

    private static final Map<Integer, String> REASONS = Map.ofEntries(Map.entry(200, "OK"),
            Map.entry(201, "Created"), Map.entry(202, "Accepted"), Map.entry(204, "No Content"),
            Map.entry(302, "Found: the result is ready at Location"), Map.entry(400, "Bad Request"),
            Map.entry(401, "Unauthorized"), Map.entry(403, "Forbidden"), Map.entry(404, "Not Found"),
            Map.entry(409, "Conflict"), Map.entry(413, "Payload Too Large"), Map.entry(500, "Internal Server Error"),
            Map.entry(503, "Service Unavailable"));

    private AasOpenApi() {
    }

    /**
     * The springdoc group name of an endpoint: {@code aas} and the segments of its base path, without braces,
     * joined by {@code -}; e.g. {@code aas-resources-resourceId} for {@code /resources/{resourceId}}, {@code aas}
     * for {@code /}.
     */
    public static String groupName(AasEndpoint endpoint) {
        var segments = Arrays.stream(endpoint.basePath().toString().split("/")).filter(s -> !s.isEmpty())
                .map(s -> s.replace("{", "").replace("}", "")).toList();
        return segments.isEmpty() ? "aas" : "aas-" + String.join("-", segments);
    }

    /**
     * The springdoc group of an endpoint: exactly its served operations (no controller of the application, even
     * below the base path), its schemas, and an {@link Info} naming base path and API version.
     */
    public static GroupedOpenApi group(AasEndpoint endpoint) {
        var basePath = endpoint.basePath().toString();
        return GroupedOpenApi.builder().group(groupName(endpoint))
                .displayName("AAS " + basePath + " (" + endpoint.apiVersion() + ")")
                .pathsToMatch(prefix(endpoint) + "/**")
                .addOpenApiMethodFilter(method -> false)
                .addOpenApiCustomizer(openApi -> {
                    openApi.setPaths(new Paths());
                    openApi.info(new Info().title("Asset Administration Shell API " + basePath)
                            .version(endpoint.apiVersion().major() + "." + endpoint.apiVersion().minor())
                            .description("The AAS API (IDTA-01002 Part 2, " + endpoint.apiVersion() + ") of the "
                                    + "endpoint " + basePath + ". Only the operations its providers serve are listed;"
                                    + " a resource whose provider lacks a capability the endpoint has answers 501."));
                    describe(openApi, endpoint);
                })
                .build();
    }

    /**
     * Adds the endpoint's operations, schemas and tags to a document; what the document has stays. Components
     * (schemas) are added by name only when the document has none of that name yet, so an existing component with the
     * same name wins. Since the AAS schemas have the same names in every API version, a document that mixes endpoints
     * of different versions keeps the schema descriptions of the first endpoint added (operations are per path and
     * not affected); document such endpoints in separate documents.
     */
    public static OpenApiCustomizer customizer(AasEndpoint endpoint) {
        return openApi -> describe(openApi, endpoint);
    }

    static void describe(OpenAPI openApi, AasEndpoint endpoint) {
        if (openApi.getPaths() == null) {
            openApi.setPaths(new Paths());
        }
        if (openApi.getComponents() == null) {
            openApi.setComponents(new Components());
        }
        var version = endpoint.apiVersion();
        AasSchemas.addResult(openApi.getComponents());
        var prefix = prefix(endpoint);
        for (var served : ServedOperations.of(endpoint)) {
            var path = prefix + served.path();
            var item = openApi.getPaths().computeIfAbsent(path, p -> new PathItem());
            item.operation(PathItem.HttpMethod.valueOf(served.method()), operation(endpoint, path, served));
            served.requestBody().ifPresent(p -> AasSchemas.add(openApi.getComponents(), p, version));
            served.responseBody().ifPresent(p -> AasSchemas.add(openApi.getComponents(), p, version));
            var tag = tag(served.api());
            if (openApi.getTags() == null || openApi.getTags().stream().noneMatch(t -> t.getName().equals(tag))) {
                openApi.addTagsItem(new Tag().name(tag));
            }
        }
    }

    /** The base path without a trailing slash ({@code ""} for {@code /}). */
    private static String prefix(AasEndpoint endpoint) {
        var basePath = endpoint.basePath().toString();
        return basePath.endsWith("/") ? basePath.substring(0, basePath.length() - 1) : basePath;
    }

    private static Operation operation(AasEndpoint endpoint, String path, ServedOperation served) {
        var operation = new Operation().operationId(operationId(served.method(), path))
                .tags(List.of(tag(served.api())));
        var parameters = new ArrayList<Parameter>();
        for (var variable : endpoint.basePath().variableNames()) {
            parameters.add(new Parameter().in("path").name(variable).required(true)
                    .description("Variable of the endpoint's base path " + endpoint.basePath())
                    .schema(AasSchemas.typed("string")));
        }
        for (var name : served.pathParameters()) {
            parameters.add(new Parameter().in("path").name(name).required(true).description(describePath(name))
                    .schema(name.endsWith("Identifier") ? AasSchemas.typed("string").format("byte")
                            : AasSchemas.typed("string")));
        }
        for (var parameter : served.queryParameters()) {
            parameters.add(query(parameter));
        }
        operation.parameters(parameters);
        served.requestBody().ifPresent(body -> operation.requestBody(requestBody(body, endpoint.apiVersion())));
        var responses = new ApiResponses();
        for (var status : served.statuses()) {
            responses.addApiResponse(String.valueOf(status), response(served, status));
        }
        return operation.responses(responses);
    }

    private static String describePath(String name) {
        return switch (name) {
            case "aasIdentifier" -> "The id of the Asset Administration Shell, Base64URL-encoded (UTF-8)";
            case "submodelIdentifier" -> "The id of the submodel, Base64URL-encoded (UTF-8)";
            case "cdIdentifier" -> "The id of the concept description, Base64URL-encoded (UTF-8)";
            case "idShortPath" -> "The idShort path of the element, e.g. Sensors.Temperature or Readings[2]";
            case "handleId" -> "The handle of an asynchronous operation execution";
            default -> name;
        };
    }

    private static Parameter query(ServedOperation.Parameter parameter) {
        Schema<?> schema = switch (parameter) {
            case LIMIT -> AasSchemas.typed("integer").format("int32").minimum(java.math.BigDecimal.ONE);
            case LEVEL -> strings("deep", "core");
            case LEVEL_CORE -> strings("core");
            case EXTENT -> strings("withBlobValue", "withoutBlobValue");
            case INCLUDE_CONCEPT_DESCRIPTIONS -> AasSchemas.typed("boolean");
            case SEMANTIC_ID, ASSET_IDS, IS_CASE_OF, DATA_SPECIFICATION_REF, AAS_IDS, SUBMODEL_IDS ->
                    AasSchemas.typed("string").format("byte");
            case CURSOR, ID_SHORT -> AasSchemas.typed("string");
        };
        var description = switch (parameter) {
            case LIMIT -> "The maximum number of entries of the page";
            case CURSOR -> "The cursor of the next page, from paging_metadata";
            case SEMANTIC_ID -> "Only submodels with this semantic id (Base64URL-encoded)";
            case ASSET_IDS -> "Only shells with these asset ids: each the Base64URL-encoded JSON of a SpecificAssetId";
            case IS_CASE_OF, DATA_SPECIFICATION_REF -> "The Base64URL-encoded JSON of a Reference";
            case AAS_IDS -> "Shells to serialize (Base64URL-encoded ids); none: all";
            case SUBMODEL_IDS -> "Submodels to serialize (Base64URL-encoded ids); none: all";
            case INCLUDE_CONCEPT_DESCRIPTIONS -> "Whether to add the concept descriptions (default true)";
            default -> null;
        };
        var result = new Parameter().in("query").name(parameter.parameterName()).required(false)
                .description(description);
        if (parameter.repeatable()) {
            return result.schema(AasSchemas.array(schema)).explode(true);
        }
        return result.schema(schema);
    }

    private static Schema<?> strings(String... values) {
        var schema = AasSchemas.typed("string");
        schema._enum(List.of((Object[]) values));
        return schema;
    }

    private static RequestBody requestBody(Payload payload, ApiVersion version) {
        if (payload == Payload.FILE_UPLOAD) {
            var form = AasSchemas.typed("object").addProperty("file", AasSchemas.binary());
            var required = new ArrayList<>(List.of("file"));
            if (!version.isAtLeast(ApiVersion.V3_2)) {
                form.addProperty("fileName", AasSchemas.typed("string"));
                required.add("fileName");
            }
            form.required(required);
            return new RequestBody().required(true)
                    .content(new Content().addMediaType("multipart/form-data", new MediaType().schema(form)));
        }
        return new RequestBody().required(true)
                .content(new Content().addMediaType("application/json", new MediaType().schema(AasSchemas.of(payload))));
    }

    private static ApiResponse response(ServedOperation served, int status) {
        var response = new ApiResponse().description(REASONS.getOrDefault(status, String.valueOf(status)));
        if (status == 201 || status == 202 || status == 302) {
            response.addHeaderObject("Location", new Header().schema(AasSchemas.typed("string")));
        }
        if (status == 503) {
            response.addHeaderObject("Retry-After", new Header().schema(AasSchemas.typed("integer")));
        }
        if (status >= 400) {
            return response.content(new Content().addMediaType("application/json",
                    new MediaType().schema(AasSchemas.ref("Result"))));
        }
        var body = served.responseBody().orElse(null);
        if (body == null || (status != 200 && status != 201)) {
            return response;
        }
        var content = new Content();
        for (var mediaType : served.responseMediaTypes()) {
            content.addMediaType(mediaType, new MediaType().schema(
                    mediaType.equals("application/json") ? AasSchemas.of(body) : AasSchemas.binary()));
        }
        return response.content(content);
    }

    /** E.g. {@code getResourcesResourceIdAasSubmodelsSubmodelIdentifierValue}: unique per method and path. */
    static String operationId(String method, String path) {
        var words = Arrays.stream(path.split("[^A-Za-z0-9]+")).filter(w -> !w.isEmpty())
                .map(w -> Character.toUpperCase(w.charAt(0)) + w.substring(1)).collect(Collectors.joining());
        return method.toLowerCase(Locale.ROOT) + words;
    }

    private static String tag(Api api) {
        return switch (api) {
            case DESCRIPTION -> "Description API";
            case SERIALIZATION -> "Serialization API";
            case AAS_REPOSITORY -> "Asset Administration Shell Repository API";
            case AAS_SERVICE -> "Asset Administration Shell API";
            case SUBMODEL_REPOSITORY -> "Submodel Repository API";
            case CONCEPT_DESCRIPTION_REPOSITORY -> "Concept Description Repository API";
        };
    }
}
