package org.eclipse.slm.aas.server.core.endpoint;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * One HTTP operation (method and path) that an {@link AasEndpoint} serves, for API documentation such as the OpenAPI
 * groups of the Spring adapter. {@link ServedOperations#of(AasEndpoint)} lists them. Immutable.
 *
 * <p>The path is relative to the endpoint's base path and uses the path parameter names of the specification's
 * OpenAPI files: {@code aasIdentifier}, {@code submodelIdentifier}, {@code cdIdentifier} (Base64URL-encoded ids),
 * {@code idShortPath} and {@code handleId}, e.g.
 * {@code /shells/{aasIdentifier}/submodels/{submodelIdentifier}/submodel-elements/{idShortPath}/$value}. The variables
 * of the base path are not part of it ({@link BasePath#variableNames()}).
 */
public final class ServedOperation {

    /** The API (service specification) an operation belongs to. */
    public enum Api {
        /** {@code /description} */
        DESCRIPTION,
        /** {@code /serialization} */
        SERIALIZATION,
        /** {@code /shells/…}: Asset Administration Shell Repository, with the superpaths */
        AAS_REPOSITORY,
        /** {@code /aas/…}: Asset Administration Shell Service form of a single-shell endpoint */
        AAS_SERVICE,
        /** {@code /submodels/…}: Submodel Repository */
        SUBMODEL_REPOSITORY,
        /** {@code /concept-descriptions/…}: Concept Description Repository */
        CONCEPT_DESCRIPTION_REPOSITORY
    }

    /** A query parameter an operation accepts. */
    public enum Parameter {
        /** {@code limit}: maximum number of entries of a page, at least 1 */
        LIMIT("limit"),
        /** {@code cursor}: the opaque cursor of the next page */
        CURSOR("cursor"),
        /** {@code level}: {@code deep} or {@code core} */
        LEVEL("level"),
        /** {@code level}: {@code core} only (the {@code $reference} lists and the superpaths' {@code $reference}) */
        LEVEL_CORE("level"),
        /** {@code extent}: {@code withBlobValue} or {@code withoutBlobValue} */
        EXTENT("extent"),
        /** {@code idShort} filter */
        ID_SHORT("idShort"),
        /** {@code semanticId} filter: the Base64URL-encoded semantic id */
        SEMANTIC_ID("semanticId"),
        /** {@code assetIds} filter, repeatable: each the Base64URL-encoded JSON of a {@code SpecificAssetId} */
        ASSET_IDS("assetIds"),
        /** {@code isCaseOf} filter: the Base64URL-encoded JSON of a {@code Reference} */
        IS_CASE_OF("isCaseOf"),
        /** {@code dataSpecificationRef} filter: the Base64URL-encoded JSON of a {@code Reference} */
        DATA_SPECIFICATION_REF("dataSpecificationRef"),
        /** {@code aasIds} of {@code /serialization}, repeatable: Base64URL-encoded shell ids */
        AAS_IDS("aasIds"),
        /** {@code submodelIds} of {@code /serialization}, repeatable: Base64URL-encoded submodel ids */
        SUBMODEL_IDS("submodelIds"),
        /** {@code includeConceptDescriptions} of {@code /serialization}: {@code true} (default) or {@code false} */
        INCLUDE_CONCEPT_DESCRIPTIONS("includeConceptDescriptions");

        private final String parameterName;

        Parameter(String parameterName) {
            this.parameterName = parameterName;
        }

        /** The name in the query string, e.g. {@code semanticId}. */
        public String parameterName() {
            return parameterName;
        }

        /** Whether the parameter may be given more than once. */
        public boolean repeatable() {
            return this == ASSET_IDS || this == AAS_IDS || this == SUBMODEL_IDS;
        }
    }

    /**
     * What a request or response body contains. The {@code _PAGE} payloads are the paging envelope
     * ({@code paging_metadata}, {@code result}) around entries of the named kind.
     */
    public enum Payload {
        ASSET_ADMINISTRATION_SHELL,
        ASSET_ADMINISTRATION_SHELL_PAGE,
        ASSET_INFORMATION,
        REFERENCE,
        REFERENCE_PAGE,
        SUBMODEL,
        SUBMODEL_PAGE,
        /** A submodel without the values of its elements ({@code $metadata}) */
        SUBMODEL_METADATA,
        SUBMODEL_METADATA_PAGE,
        /** The ValueOnly serialization of a submodel ({@code $value}) */
        SUBMODEL_VALUE,
        SUBMODEL_VALUE_PAGE,
        SUBMODEL_ELEMENT,
        SUBMODEL_ELEMENT_PAGE,
        SUBMODEL_ELEMENT_METADATA,
        SUBMODEL_ELEMENT_METADATA_PAGE,
        SUBMODEL_ELEMENT_VALUE,
        SUBMODEL_ELEMENT_VALUE_PAGE,
        /** The idShort paths of a resource ({@code $path}): a JSON array of strings */
        PATH_LIST,
        /** The idShort paths of a list ({@code $path}) in the paging envelope */
        PATH_PAGE,
        CONCEPT_DESCRIPTION,
        CONCEPT_DESCRIPTION_PAGE,
        OPERATION_REQUEST,
        OPERATION_REQUEST_VALUE_ONLY,
        OPERATION_RESULT,
        OPERATION_RESULT_VALUE_ONLY,
        /** The state of an asynchronous execution ({@code operation-status}) */
        BASE_OPERATION_RESULT,
        /** The body of {@code /description} */
        SERVICE_DESCRIPTION,
        /** An environment ({@code /serialization}) */
        ENVIRONMENT,
        /** A {@code multipart/form-data} upload with the part {@code file} (and {@code fileName} before V3.2) */
        FILE_UPLOAD,
        /** The content of a file, in the file's content type */
        FILE_DOWNLOAD;

        /** Whether the payload is a page in the paging envelope. */
        public boolean isPage() {
            return name().endsWith("_PAGE");
        }
    }

    private final String method;
    private final String path;
    private final Api api;
    private final List<String> pathParameters;
    private final List<Parameter> queryParameters;
    private final Payload requestBody;
    private final Payload responseBody;
    private final List<String> responseMediaTypes;
    private final List<Integer> statuses;

    ServedOperation(String method, String path, Api api, List<String> pathParameters,
                    List<Parameter> queryParameters, Payload requestBody, Payload responseBody,
                    List<String> responseMediaTypes, List<Integer> statuses) {
        this.method = Objects.requireNonNull(method, "method");
        this.path = Objects.requireNonNull(path, "path");
        this.api = Objects.requireNonNull(api, "api");
        this.pathParameters = List.copyOf(pathParameters);
        this.queryParameters = List.copyOf(queryParameters);
        this.requestBody = requestBody;
        this.responseBody = responseBody;
        this.responseMediaTypes = List.copyOf(responseMediaTypes);
        this.statuses = List.copyOf(statuses);
    }

    /**
     * The HTTP method: {@code GET}, {@code POST}, {@code PUT}, {@code PATCH} or {@code DELETE}. Every GET also
     * answers {@code HEAD}, which is not listed separately.
     */
    public String method() {
        return method;
    }

    /** The path below the base path, e.g. {@code /submodels/{submodelIdentifier}/$value}. */
    public String path() {
        return path;
    }

    public Api api() {
        return api;
    }

    /** The names of the path parameters of {@link #path()}, in their order. */
    public List<String> pathParameters() {
        return pathParameters;
    }

    /** The query parameters the operation accepts; others are ignored or, for {@code level}/{@code extent}, 400. */
    public List<Parameter> queryParameters() {
        return queryParameters;
    }

    /** The request body, if the operation takes one. */
    public Optional<Payload> requestBody() {
        return Optional.ofNullable(requestBody);
    }

    /** The body of the successful answer with status 200 or 201, if it has one. */
    public Optional<Payload> responseBody() {
        return Optional.ofNullable(responseBody);
    }

    /**
     * The media types of {@link #responseBody()}: {@code application/json}; for {@code /serialization} also XML and
     * AASX if their AAS4J modules are on the class path; {@code application/octet-stream} for file contents, which
     * are served in the file's own content type. Empty without response body.
     */
    public List<String> responseMediaTypes() {
        return responseMediaTypes;
    }

    /**
     * The HTTP statuses of the answer, in ascending order: the successful ones (e.g. 201 and 204 for a {@code PUT}
     * that may create) and the errors the operation may answer with a {@code Result} body. 501 is not listed: an
     * operation is served because a provider has the capability; the provider of a resource without it answers 501.
     */
    public List<Integer> statuses() {
        return statuses;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ServedOperation other && method.equals(other.method) && path.equals(other.path)
                && api == other.api && pathParameters.equals(other.pathParameters)
                && queryParameters.equals(other.queryParameters) && Objects.equals(requestBody, other.requestBody)
                && Objects.equals(responseBody, other.responseBody)
                && responseMediaTypes.equals(other.responseMediaTypes) && statuses.equals(other.statuses);
    }

    @Override
    public int hashCode() {
        return Objects.hash(method, path, api, pathParameters, queryParameters, requestBody, responseBody,
                responseMediaTypes, statuses);
    }

    /** E.g. {@code GET /submodels/{submodelIdentifier}/$value}. */
    @Override
    public String toString() {
        return method + " " + path;
    }
}
