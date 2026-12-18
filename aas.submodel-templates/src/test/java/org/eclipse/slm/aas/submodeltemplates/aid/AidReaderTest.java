package org.eclipse.slm.aas.submodeltemplates.aid;

import org.eclipse.digitaltwin.aas4j.v3.dataformat.json.JsonDeserializer;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Reads AID submodels that {@link AidSubmodelBuilder} did not build: shaped like the published IDTA template
 * (more elements, other idShorts of the interfaces, forms below several properties) or without semantic ids.
 */
class AidReaderTest {

    /** Shaped like an interface of the IDTA 02017 1.2 template, with elements the builder never writes. */
    private static final String TEMPLATE_LIKE = """
            {
              "modelType": "Submodel",
              "id": "https://example.com/ids/sm/aid",
              "semanticId": {"type": "ExternalReference", "keys": [{"type": "GlobalReference",
                "value": "https://admin-shell.io/idta/AssetInterfacesDescription/1/2/Submodel"}]},
              "submodelElements": [
                {
                  "modelType": "SubmodelElementCollection",
                  "idShort": "InterfaceHTTP",
                  "semanticId": {"type": "ExternalReference", "keys": [{"type": "GlobalReference",
                    "value": "https://admin-shell.io/idta/AssetInterfacesDescription/1/0/Interface"}]},
                  "supplementalSemanticIds": [
                    {"type": "ExternalReference", "keys": [{"type": "GlobalReference", "value": "http://www.w3.org/2011/http"}]},
                    {"type": "ExternalReference", "keys": [{"type": "GlobalReference", "value": "https://www.w3.org/2019/wot/td"}]}
                  ],
                  "value": [
                    {"modelType": "Property", "idShort": "title", "valueType": "xs:string", "value": "Energy meter"},
                    {"modelType": "Property", "idShort": "created", "valueType": "xs:string", "value": "2024-01-01"},
                    {
                      "modelType": "SubmodelElementCollection",
                      "idShort": "EndpointMetadata",
                      "semanticId": {"type": "ExternalReference", "keys": [{"type": "GlobalReference",
                        "value": "https://admin-shell.io/idta/AssetInterfacesDescription/1/0/EndpointMetadata"}]},
                      "value": [
                        {"modelType": "Property", "idShort": "base", "valueType": "xs:string", "value": "http://192.168.1.20:80"},
                        {"modelType": "Property", "idShort": "contentType", "valueType": "xs:string", "value": "application/json"},
                        {"modelType": "Property", "idShort": "protocolVersion", "valueType": "xs:string", "value": "1.1"},
                        {
                          "modelType": "SubmodelElementList",
                          "idShort": "security",
                          "typeValueListElement": "ReferenceElement",
                          "value": [
                            {"modelType": "ReferenceElement", "value": {"type": "ModelReference", "keys": [
                              {"type": "Submodel", "value": "https://example.com/ids/sm/aid"},
                              {"type": "SubmodelElementCollection", "value": "InterfaceHTTP"},
                              {"type": "SubmodelElementCollection", "value": "EndpointMetadata"},
                              {"type": "SubmodelElementCollection", "value": "securityDefinitions"},
                              {"type": "SubmodelElementCollection", "value": "basic_sc"}]}}
                          ]
                        }
                      ]
                    },
                    {
                      "modelType": "SubmodelElementCollection",
                      "idShort": "InteractionMetadata",
                      "value": [
                        {"modelType": "SubmodelElementCollection", "idShort": "properties", "value": [
                          {"modelType": "SubmodelElementCollection", "idShort": "voltage", "value": [
                            {"modelType": "Property", "idShort": "type", "valueType": "xs:string", "value": "number"},
                            {"modelType": "SubmodelElementCollection", "idShort": "forms", "value": [
                              {"modelType": "Property", "idShort": "href", "valueType": "xs:string", "value": "/voltage"},
                              {"modelType": "Property", "idShort": "htv_methodName", "valueType": "xs:string", "value": "GET"}]}]},
                          {"modelType": "SubmodelElementCollection", "idShort": "current", "value": [
                            {"modelType": "SubmodelElementCollection", "idShort": "forms", "value": [
                              {"modelType": "Property", "idShort": "href", "valueType": "xs:string", "value": "/current"}]}]}
                        ]}
                      ]
                    }
                  ]
                },
                {
                  "modelType": "SubmodelElementCollection",
                  "idShort": "InterfaceWithoutBase",
                  "value": [
                    {"modelType": "SubmodelElementCollection", "idShort": "EndpointMetadata", "value": []}
                  ]
                },
                {
                  "modelType": "SubmodelElementCollection",
                  "idShort": "NotAnInterface",
                  "semanticId": {"type": "ExternalReference", "keys": [{"type": "GlobalReference",
                    "value": "https://admin-shell.io/idta/AssetInterfacesDescription/1/0/ExternalDescriptor"}]},
                  "value": []
                }
              ]
            }
            """;

    @Test
    void readsTemplateShapedInterfacesByIdShortAndSemanticId() throws Exception {
        var submodel = new JsonDeserializer().read(TEMPLATE_LIKE, Submodel.class);

        assertThat(AidReader.isAidSubmodel(submodel)).isTrue();
        var result = AidReader.read(submodel);

        assertThat(result.interfaces()).singleElement().satisfies(itf -> {
            assertThat(itf.idShort()).isEqualTo("InterfaceHTTP");
            assertThat(itf.title()).isEqualTo("Energy meter");
            assertThat(itf.base()).isEqualTo("http://192.168.1.20:80");
            assertThat(itf.contentType()).isEqualTo("application/json");
            assertThat(itf.securitySchemes()).containsExactly("basic_sc");
            assertThat(itf.hrefs()).containsExactly("/voltage", "/current");
            assertThat(itf.hasSupplementalSemanticId(AidSemantics.PROTOCOL_HTTP)).isTrue();
        });
        assertThat(result.skipped()).singleElement().satisfies(s -> {
            assertThat(s.idShort()).isEqualTo("InterfaceWithoutBase");
            assertThat(s.reason()).contains("base");
        });
    }

    @Test
    void recognisesOnlyAidSubmodels() throws Exception {
        var other = new JsonDeserializer().read("""
                {"modelType": "Submodel", "id": "x", "semanticId": {"type": "ExternalReference", "keys": [
                  {"type": "GlobalReference", "value": "https://admin-shell.io/idta/nameplate/3/0/Nameplate"}]}}
                """, Submodel.class);
        var none = new JsonDeserializer().read("""
                {"modelType": "Submodel", "id": "y"}
                """, Submodel.class);

        assertThat(AidReader.isAidSubmodel(other)).isFalse();
        assertThat(AidReader.isAidSubmodel(none)).isFalse();
        assertThat(AidReader.read(none).interfaces()).isEmpty();
    }
}
