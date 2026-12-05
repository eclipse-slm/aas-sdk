package org.eclipse.slm.aas.server.spring.openapi;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.ExternalDocumentation;
import io.swagger.v3.oas.models.media.Schema;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.ServedOperation.Payload;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The component schemas of the AAS OpenAPI documents. The paging envelope, {@code Result}, {@code Message},
 * {@code BaseOperationResult} and {@code ServiceDescription} are described completely; the metamodel types
 * (shells, submodels, elements, references, ...) are named objects whose description points to the specification,
 * because their JSON schema is that of IDTA-01001 (written by AAS4J) and is not repeated here. Names follow the
 * specification's OpenAPI files ({@code GetSubmodelsResult}, {@code SubmodelElementValue}, ...).
 */
final class AasSchemas {

    static final String PREFIX = "#/components/schemas/";
    static final String SPECIFICATION = "https://github.com/admin-shell-io/aas-specs-api";

    /** What each metamodel payload is, for its description. */
    private static final Map<Payload, String> METAMODEL = new LinkedHashMap<>();

    static {
        METAMODEL.put(Payload.ASSET_ADMINISTRATION_SHELL, "An AssetAdministrationShell");
        METAMODEL.put(Payload.ASSET_INFORMATION, "The AssetInformation of a shell");
        METAMODEL.put(Payload.REFERENCE, "A Reference");
        METAMODEL.put(Payload.SUBMODEL, "A Submodel");
        METAMODEL.put(Payload.SUBMODEL_METADATA, "A Submodel without the values of its elements ($metadata)");
        METAMODEL.put(Payload.SUBMODEL_VALUE, "The ValueOnly serialization of a Submodel ($value)");
        METAMODEL.put(Payload.SUBMODEL_ELEMENT, "A SubmodelElement, distinguished by its modelType");
        METAMODEL.put(Payload.SUBMODEL_ELEMENT_METADATA, "A SubmodelElement without its value ($metadata)");
        METAMODEL.put(Payload.SUBMODEL_ELEMENT_VALUE, "The ValueOnly serialization of a SubmodelElement ($value)");
        METAMODEL.put(Payload.CONCEPT_DESCRIPTION, "A ConceptDescription");
        METAMODEL.put(Payload.OPERATION_REQUEST, "The request of an operation invocation");
        METAMODEL.put(Payload.OPERATION_REQUEST_VALUE_ONLY, "The ValueOnly request of an operation invocation");
        METAMODEL.put(Payload.OPERATION_RESULT, "The result of an operation invocation");
        METAMODEL.put(Payload.OPERATION_RESULT_VALUE_ONLY, "The ValueOnly result of an operation invocation");
        METAMODEL.put(Payload.ENVIRONMENT, "An Environment of shells, submodels and concept descriptions");
    }

    private AasSchemas() {
    }

    /** A schema of one JSON type, written as {@code type} in OpenAPI 3.0 and in {@code types} for 3.1. */
    static Schema<Object> typed(String type) {
        var schema = new Schema<Object>();
        schema.type(type).types(Set.of(type));
        return schema;
    }

    static Schema<Object> ref(String name) {
        return new Schema<Object>().$ref(PREFIX + name);
    }

    static Schema<Object> array(Schema<?> items) {
        return typed("array").items(items);
    }

    static Schema<Object> binary() {
        return typed("string").format("binary");
    }

    /** The schema of a payload in a JSON body: a reference to a component, or an array of idShort paths. */
    static Schema<Object> of(Payload payload) {
        return payload == Payload.PATH_LIST ? array(typed("string")) : ref(name(payload));
    }

    /** The component name of a payload; {@code PATH_LIST}, {@code FILE_UPLOAD} and {@code FILE_DOWNLOAD} have none. */
    static String name(Payload payload) {
        return switch (payload) {
            case ASSET_ADMINISTRATION_SHELL -> "AssetAdministrationShell";
            case ASSET_ADMINISTRATION_SHELL_PAGE -> "GetAssetAdministrationShellsResult";
            case ASSET_INFORMATION -> "AssetInformation";
            case REFERENCE -> "Reference";
            case REFERENCE_PAGE -> "GetReferencesResult";
            case SUBMODEL -> "Submodel";
            case SUBMODEL_PAGE -> "GetSubmodelsResult";
            case SUBMODEL_METADATA -> "SubmodelMetadata";
            case SUBMODEL_METADATA_PAGE -> "GetSubmodelsMetadataResult";
            case SUBMODEL_VALUE -> "SubmodelValue";
            case SUBMODEL_VALUE_PAGE -> "GetSubmodelsValueResult";
            case SUBMODEL_ELEMENT -> "SubmodelElement";
            case SUBMODEL_ELEMENT_PAGE -> "GetSubmodelElementsResult";
            case SUBMODEL_ELEMENT_METADATA -> "SubmodelElementMetadata";
            case SUBMODEL_ELEMENT_METADATA_PAGE -> "GetSubmodelElementsMetadataResult";
            case SUBMODEL_ELEMENT_VALUE -> "SubmodelElementValue";
            case SUBMODEL_ELEMENT_VALUE_PAGE -> "GetSubmodelElementsValueResult";
            case PATH_PAGE -> "GetPathItemsResult";
            case CONCEPT_DESCRIPTION -> "ConceptDescription";
            case CONCEPT_DESCRIPTION_PAGE -> "GetConceptDescriptionsResult";
            case OPERATION_REQUEST -> "OperationRequest";
            case OPERATION_REQUEST_VALUE_ONLY -> "OperationRequestValueOnly";
            case OPERATION_RESULT -> "OperationResult";
            case OPERATION_RESULT_VALUE_ONLY -> "OperationResultValueOnly";
            case BASE_OPERATION_RESULT -> "BaseOperationResult";
            case SERVICE_DESCRIPTION -> "ServiceDescription";
            case ENVIRONMENT -> "Environment";
            case PATH_LIST, FILE_UPLOAD, FILE_DOWNLOAD -> throw new IllegalArgumentException(payload + " has no component");
        };
    }

    /** Adds the component of a payload and the components it refers to, unless they exist. */
    static void add(Components components, Payload payload, ApiVersion version) {
        if (payload == Payload.PATH_LIST || payload == Payload.FILE_UPLOAD || payload == Payload.FILE_DOWNLOAD) {
            return;
        }
        if (payload.isPage()) {
            var entries = entries(payload);
            var entrySchema = entries == null ? typed("string") : ref(name(entries));
            if (entries != null) {
                add(components, entries, version);
            }
            addResult(components);
            put(components, name(payload), typed("object")
                    .description("A page of a list, in the paging envelope of the specification")
                    .addProperty("paging_metadata", ref("PagingMetadata"))
                    .addProperty("result", array(entrySchema)));
            return;
        }
        switch (payload) {
            case SERVICE_DESCRIPTION -> put(components, name(payload), typed("object")
                    .description("The service description: the profiles the endpoint serves")
                    .addProperty("profiles", array(typed("string"))));
            case BASE_OPERATION_RESULT -> {
                addResult(components);
                put(components, name(payload), typed("object")
                        .description("The state of an asynchronous operation execution")
                        .addProperty("executionState", strings("Initiated", "Running", "Completed", "Canceled",
                                "Failed", "Timeout"))
                        .addProperty("success", typed("boolean"))
                        .addProperty("messages", array(ref("Message"))));
            }
            default -> put(components, name(payload), metamodel(payload, version));
        }
    }

    /** {@code Result}, {@code Message} and {@code PagingMetadata}, which every document needs. */
    static void addResult(Components components) {
        put(components, "PagingMetadata", typed("object").addProperty("cursor", typed("string")
                .description("The cursor of the next page; absent on the last page")));
        put(components, "Message", typed("object")
                .addProperty("code", typed("string"))
                .addProperty("correlationId", typed("string"))
                .addProperty("messageType", strings("Undefined", "Info", "Warning", "Error", "Exception"))
                .addProperty("text", typed("string"))
                .addProperty("timestamp", typed("string")));
        put(components, "Result", typed("object").description("The error body of every answer with status 4xx or 5xx")
                .addProperty("messages", array(ref("Message"))));
    }

    private static Payload entries(Payload page) {
        return switch (page) {
            case ASSET_ADMINISTRATION_SHELL_PAGE -> Payload.ASSET_ADMINISTRATION_SHELL;
            case REFERENCE_PAGE -> Payload.REFERENCE;
            case SUBMODEL_PAGE -> Payload.SUBMODEL;
            case SUBMODEL_METADATA_PAGE -> Payload.SUBMODEL_METADATA;
            case SUBMODEL_VALUE_PAGE -> Payload.SUBMODEL_VALUE;
            case SUBMODEL_ELEMENT_PAGE -> Payload.SUBMODEL_ELEMENT;
            case SUBMODEL_ELEMENT_METADATA_PAGE -> Payload.SUBMODEL_ELEMENT_METADATA;
            case SUBMODEL_ELEMENT_VALUE_PAGE -> Payload.SUBMODEL_ELEMENT_VALUE;
            case CONCEPT_DESCRIPTION_PAGE -> Payload.CONCEPT_DESCRIPTION;
            case PATH_PAGE -> null;
            default -> throw new IllegalArgumentException(page + " is not a page");
        };
    }

    private static Schema<Object> metamodel(Payload payload, ApiVersion version) {
        var value = payload == Payload.SUBMODEL_ELEMENT_VALUE;
        var schema = value ? new Schema<Object>() : typed("object");
        return schema.description(METAMODEL.get(payload) + " in the JSON serialization of IDTA-01001 and IDTA-01002 "
                        + version + "; its schema is defined by the specification")
                .externalDocs(new ExternalDocumentation().description("Specification of the AAS API")
                        .url(SPECIFICATION));
    }

    private static Schema<Object> strings(String... values) {
        var schema = typed("string");
        schema._enum(List.of((Object[]) values));
        return schema;
    }

    private static void put(Components components, String name, Schema<?> schema) {
        if (components.getSchemas() == null || !components.getSchemas().containsKey(name)) {
            components.addSchemas(name, schema);
        }
    }
}
