package org.eclipse.slm.aas.server.core.endpoint;

import org.eclipse.slm.aas.core.modifier.Modifiers.Level;
import org.eclipse.slm.aas.core.serialization.SerializationFormat;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.ServedOperation.Api;
import org.eclipse.slm.aas.server.core.endpoint.ServedOperation.Parameter;
import org.eclipse.slm.aas.server.core.endpoint.ServedOperation.Payload;
import org.eclipse.slm.aas.server.core.internal.routing.Capabilities;
import org.eclipse.slm.aas.server.core.internal.routing.ModifierRules;
import org.eclipse.slm.aas.server.core.internal.routing.Representation;
import org.eclipse.slm.aas.server.core.internal.routing.Route;
import org.eclipse.slm.aas.server.core.internal.routing.RouteKind;
import org.eclipse.slm.aas.server.core.internal.routing.RouteParser;
import org.eclipse.slm.aas.server.core.internal.serialization.EnvironmentWriters;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The operations an {@link AasEndpoint} serves, derived from the same routing rules that answer its requests: the
 * APIs it has providers for, its API version, and the optional capabilities of its providers (§3.1 of the design).
 * Operations the endpoint answers with 501 whatever the request ({@code $signed}, {@code $history},
 * {@code $recent-changes}, {@code /query/…}, writes without a capable provider, the thumbnail without a
 * {@code ThumbnailProvider}) are left out; so are {@code HEAD} (answered wherever {@code GET} is) and the
 * {@code invoke-asnyc} alias of the V3.0 and V3.1 AAS Service. Without submodel providers the submodel superpaths
 * ({@code /shells/{aasIdentifier}/submodels/{submodelIdentifier}/…}, {@code /aas/submodels/…}), which then always
 * answer 404, are left out too; the {@code submodel-refs} of the shells stay.
 */
public final class ServedOperations {

    private static final Pattern PARAMETER = Pattern.compile("\\{([A-Za-z]+)}");
    private static final List<String> METHODS = List.of("GET", "POST", "PUT", "PATCH", "DELETE");
    private static final List<String> SHELL_SUFFIXES = List.of("", "/$reference", "/asset-information",
            "/asset-information/thumbnail", "/submodel-refs", "/submodel-refs/{submodelIdentifier}");
    private static final List<String> REPRESENTATIONS = List.of("", "/$metadata", "/$value", "/$reference", "/$path");
    private static final List<String> ELEMENT_SUFFIXES = List.of("/attachment", "/invoke", "/invoke/$value",
            "/invoke-async", "/invoke-async/$value", "/operation-status/{handleId}", "/operation-results/{handleId}",
            "/operation-results/{handleId}/$value");

    private ServedOperations() {
    }

    /** The served operations, by path (in the order of the specification's APIs) and method. */
    public static List<ServedOperation> of(AasEndpoint endpoint) {
        var parser = RouteParser.of(endpoint);
        var capabilities = Capabilities.of(endpoint);
        var operations = new ArrayList<ServedOperation>();
        for (var path : paths(!endpoint.submodelProviders().isEmpty())) {
            var route = parser.shape(segments(path)).orElse(null);
            if (route == null) {
                continue;
            }
            for (var method : METHODS) {
                if (route.disposition(method, capabilities) != Route.Disposition.SERVE
                        || (route.kind() == RouteKind.THUMBNAIL && method.equals("GET") && !capabilities.thumbnails())) {
                    continue;
                }
                operations.add(operation(endpoint.apiVersion(), path, route, method));
            }
        }
        return List.copyOf(operations);
    }

    /**
     * Every path template of the APIs, including those of other versions and of APIs the endpoint lacks; the
     * superpaths of submodels only if the endpoint has submodel providers (without one, the handler answers them 404).
     */
    private static List<String> paths(boolean superpaths) {
        var paths = new ArrayList<String>(List.of("/description", "/serialization", "/shells", "/shells/$reference"));
        for (var shell : List.of("/shells/{aasIdentifier}", "/aas")) {
            SHELL_SUFFIXES.forEach(suffix -> paths.add(shell + suffix));
            if (superpaths) {
                paths.addAll(submodelPaths(shell + "/submodels/{submodelIdentifier}"));
            }
        }
        REPRESENTATIONS.forEach(representation -> paths.add("/submodels" + representation));
        paths.addAll(submodelPaths("/submodels/{submodelIdentifier}"));
        paths.add("/concept-descriptions");
        paths.add("/concept-descriptions/{cdIdentifier}");
        return paths;
    }

    private static List<String> submodelPaths(String submodel) {
        var paths = new ArrayList<String>();
        REPRESENTATIONS.forEach(representation -> paths.add(submodel + representation));
        REPRESENTATIONS.forEach(representation -> paths.add(submodel + "/submodel-elements" + representation));
        var element = submodel + "/submodel-elements/{idShortPath}";
        REPRESENTATIONS.forEach(representation -> paths.add(element + representation));
        ELEMENT_SUFFIXES.forEach(suffix -> paths.add(element + suffix));
        return paths;
    }

    /** The segments of a template with a placeholder value for every parameter (the parser checks only shapes). */
    private static List<String> segments(String path) {
        return Arrays.stream(path.substring(1).split("/")).map(s -> PARAMETER.matcher(s).matches() ? "x" : s)
                .toList();
    }

    private static ServedOperation operation(ApiVersion version, String path, Route route, String method) {
        var pathParameters = new ArrayList<String>();
        Matcher matcher = PARAMETER.matcher(path);
        while (matcher.find()) {
            pathParameters.add(matcher.group(1));
        }
        var request = requestBody(route, method);
        var statuses = statuses(version, path, route, method, request != null, !pathParameters.isEmpty());
        var response = responseBody(route, method, request, statuses);
        var mediaTypes = response == null ? List.<String>of()
                : response == Payload.FILE_DOWNLOAD ? List.of("application/octet-stream")
                : response == Payload.ENVIRONMENT ? serializationMediaTypes(version) : List.of("application/json");
        return new ServedOperation(method, path, api(path), pathParameters, queryParameters(route, method), request,
                response, mediaTypes, statuses);
    }

    private static Api api(String path) {
        var root = path.substring(1).split("/")[0];
        return switch (root) {
            case "description" -> Api.DESCRIPTION;
            case "serialization" -> Api.SERIALIZATION;
            case "shells" -> Api.AAS_REPOSITORY;
            case "aas" -> Api.AAS_SERVICE;
            case "submodels" -> Api.SUBMODEL_REPOSITORY;
            case "concept-descriptions" -> Api.CONCEPT_DESCRIPTION_REPOSITORY;
            default -> throw new IllegalStateException("Unknown API root of " + path);
        };
    }

    private static List<Parameter> queryParameters(Route route, String method) {
        var parameters = new ArrayList<Parameter>();
        if (method.equals("GET")) {
            switch (route.kind()) {
                case SHELLS -> parameters.addAll(List.of(Parameter.ASSET_IDS, Parameter.ID_SHORT));
                case SUBMODELS -> parameters.addAll(List.of(Parameter.SEMANTIC_ID, Parameter.ID_SHORT));
                case CONCEPT_DESCRIPTIONS -> parameters.addAll(List.of(Parameter.ID_SHORT, Parameter.IS_CASE_OF,
                        Parameter.DATA_SPECIFICATION_REF));
                case SERIALIZATION -> parameters.addAll(List.of(Parameter.AAS_IDS, Parameter.SUBMODEL_IDS,
                        Parameter.INCLUDE_CONCEPT_DESCRIPTIONS));
                default -> {
                }
            }
            if (route.isList()) {
                parameters.addAll(List.of(Parameter.LIMIT, Parameter.CURSOR));
            }
        }
        var allowed = ModifierRules.allowed(route, method);
        if (allowed.levels().contains(Level.DEEP)) {
            parameters.add(Parameter.LEVEL);
        } else if (allowed.levels().contains(Level.CORE)) {
            parameters.add(Parameter.LEVEL_CORE);
        }
        if (allowed.extent()) {
            parameters.add(Parameter.EXTENT);
        }
        return parameters;
    }

    private static Payload requestBody(Route route, String method) {
        if (method.equals("GET") || method.equals("DELETE")) {
            return null;
        }
        var representation = route.representation();
        return switch (route.kind()) {
            case SHELLS, SHELL -> Payload.ASSET_ADMINISTRATION_SHELL;
            case ASSET_INFORMATION -> Payload.ASSET_INFORMATION;
            case THUMBNAIL, ATTACHMENT -> Payload.FILE_UPLOAD;
            case SUBMODEL_REFS -> Payload.REFERENCE;
            case SUBMODELS -> Payload.SUBMODEL;
            case SUBMODEL -> switch (representation) {
                case METADATA -> Payload.SUBMODEL_METADATA;
                case VALUE -> Payload.SUBMODEL_VALUE;
                default -> Payload.SUBMODEL;
            };
            case ELEMENTS -> Payload.SUBMODEL_ELEMENT;
            case ELEMENT -> switch (representation) {
                case METADATA -> Payload.SUBMODEL_ELEMENT_METADATA;
                case VALUE -> Payload.SUBMODEL_ELEMENT_VALUE;
                default -> Payload.SUBMODEL_ELEMENT;
            };
            case INVOKE, INVOKE_ASYNC -> representation == Representation.VALUE
                    ? Payload.OPERATION_REQUEST_VALUE_ONLY : Payload.OPERATION_REQUEST;
            case CONCEPT_DESCRIPTIONS, CONCEPT_DESCRIPTION -> Payload.CONCEPT_DESCRIPTION;
            default -> throw new IllegalStateException("No request body known for " + route.describe(method));
        };
    }

    private static Payload responseBody(Route route, String method, Payload request, List<Integer> statuses) {
        return switch (method) {
            case "GET" -> readPayload(route);
            case "POST" -> switch (route.kind()) {
                case INVOKE -> route.representation() == Representation.VALUE
                        ? Payload.OPERATION_RESULT_VALUE_ONLY : Payload.OPERATION_RESULT;
                case INVOKE_ASYNC -> null;
                default -> request;
            };
            case "PUT" -> statuses.contains(201) ? request : null;
            default -> null;
        };
    }

    private static Payload readPayload(Route route) {
        var representation = route.representation();
        return switch (route.kind()) {
            case DESCRIPTION -> Payload.SERVICE_DESCRIPTION;
            case SERIALIZATION -> Payload.ENVIRONMENT;
            case SHELLS -> representation == Representation.REFERENCE
                    ? Payload.REFERENCE_PAGE : Payload.ASSET_ADMINISTRATION_SHELL_PAGE;
            case SHELL -> representation == Representation.REFERENCE
                    ? Payload.REFERENCE : Payload.ASSET_ADMINISTRATION_SHELL;
            case ASSET_INFORMATION -> Payload.ASSET_INFORMATION;
            case THUMBNAIL, ATTACHMENT -> Payload.FILE_DOWNLOAD;
            case SUBMODEL_REFS -> Payload.REFERENCE_PAGE;
            case SUBMODELS -> switch (representation) {
                case NORMAL -> Payload.SUBMODEL_PAGE;
                case METADATA -> Payload.SUBMODEL_METADATA_PAGE;
                case VALUE -> Payload.SUBMODEL_VALUE_PAGE;
                case REFERENCE -> Payload.REFERENCE_PAGE;
                case PATH -> Payload.PATH_PAGE;
            };
            case SUBMODEL -> switch (representation) {
                case NORMAL -> Payload.SUBMODEL;
                case METADATA -> Payload.SUBMODEL_METADATA;
                case VALUE -> Payload.SUBMODEL_VALUE;
                case REFERENCE -> Payload.REFERENCE;
                case PATH -> Payload.PATH_LIST;
            };
            case ELEMENTS -> switch (representation) {
                case NORMAL -> Payload.SUBMODEL_ELEMENT_PAGE;
                case METADATA -> Payload.SUBMODEL_ELEMENT_METADATA_PAGE;
                case VALUE -> Payload.SUBMODEL_ELEMENT_VALUE_PAGE;
                case REFERENCE -> Payload.REFERENCE_PAGE;
                case PATH -> Payload.PATH_PAGE;
            };
            case ELEMENT -> switch (representation) {
                case NORMAL -> Payload.SUBMODEL_ELEMENT;
                case METADATA -> Payload.SUBMODEL_ELEMENT_METADATA;
                case VALUE -> Payload.SUBMODEL_ELEMENT_VALUE;
                case REFERENCE -> Payload.REFERENCE;
                case PATH -> Payload.PATH_LIST;
            };
            case OPERATION_STATUS -> Payload.BASE_OPERATION_RESULT;
            case OPERATION_RESULT -> representation == Representation.VALUE
                    ? Payload.OPERATION_RESULT_VALUE_ONLY : Payload.OPERATION_RESULT;
            case CONCEPT_DESCRIPTIONS -> Payload.CONCEPT_DESCRIPTION_PAGE;
            case CONCEPT_DESCRIPTION -> Payload.CONCEPT_DESCRIPTION;
            default -> throw new IllegalStateException("No response body known for " + route.describe("GET"));
        };
    }

    /**
     * The statuses of the handlers: 201 for a {@code POST} that creates, 201 or 204 for a {@code PUT} that may
     * create where the version's YAML defines 201 (from V3.1, not below {@code /aas} for shells and submodels), 200
     * for {@code DELETE} of attachments and thumbnails; the errors 400, 401, 403 and 500 always, 404 where the path
     * names a resource (and on {@code /serialization}, whose unknown ids are 404), 409 for creating {@code POST}s and
     * removing a contributed submodel reference, 413 with a request body, 503 for {@code invoke-async}.
     */
    private static List<Integer> statuses(ApiVersion version, String path, Route route, String method,
                                          boolean body, boolean named) {
        var statuses = new TreeSet<>(List.of(400, 401, 403, 500));
        var kind = route.kind();
        var creates = method.equals("POST") && kind != RouteKind.INVOKE && kind != RouteKind.INVOKE_ASYNC;
        switch (method) {
            case "GET" -> {
                statuses.add(200);
                if (kind == RouteKind.OPERATION_STATUS) {
                    statuses.add(302);
                }
            }
            case "POST" -> statuses.add(creates ? 201 : kind == RouteKind.INVOKE ? 200 : 202);
            case "PUT" -> {
                statuses.add(204);
                if (putMayCreate(version, route)) {
                    statuses.add(201);
                }
            }
            case "PATCH" -> statuses.add(204);
            case "DELETE" -> statuses.add(kind == RouteKind.ATTACHMENT || kind == RouteKind.THUMBNAIL ? 200 : 204);
            default -> throw new IllegalStateException("Unexpected method " + method);
        }
        if (named || path.startsWith("/aas") || kind == RouteKind.SERIALIZATION) {
            statuses.add(404);
        }
        if (creates || (method.equals("DELETE") && kind == RouteKind.SUBMODEL_REF)) {
            statuses.add(409);
        }
        if (body) {
            statuses.add(413);
        }
        if (kind == RouteKind.INVOKE_ASYNC) {
            statuses.add(503);
        }
        return List.copyOf(statuses);
    }

    private static boolean putMayCreate(ApiVersion version, Route route) {
        if (!version.isAtLeast(ApiVersion.V3_1) || route.representation() != Representation.NORMAL) {
            return false;
        }
        return switch (route.kind()) {
            case SHELL, SUBMODEL -> route.scope() != Route.Scope.AAS;
            case ELEMENT, CONCEPT_DESCRIPTION -> true;
            default -> false;
        };
    }

    private static List<String> serializationMediaTypes(ApiVersion version) {
        var types = new ArrayList<String>(List.of(SerializationFormat.JSON.mediaType(version)));
        EnvironmentWriters.xml().ifPresent(writer -> types.add(SerializationFormat.XML.mediaType(version)));
        EnvironmentWriters.aasx().ifPresent(writer -> types.add(SerializationFormat.AASX.mediaType(version)));
        return types;
    }
}
