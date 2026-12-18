package org.eclipse.slm.aas.submodeltemplates.aid;

import org.eclipse.digitaltwin.aas4j.v3.dataformat.json.JsonDeserializer;
import org.eclipse.digitaltwin.aas4j.v3.dataformat.json.JsonSerializer;
import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceElement;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementCollection;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementList;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultQualifier;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AidSubmodelBuilderTest {

    private static final String SUBMODEL_ID = "AssetInterfacesDescription-0c8fbd4b-6ad7-4a87-8e3a-1a3f4d0c2b11";
    private static final String PROMETHEUS = "https://eclipse.dev/slm/aas/purposes/prometheus-metrics";

    private static AidInterfaceSpec nodeExporter() {
        return new AidInterfaceSpec("node_exporter__metrics", "node_exporter", AidProtocol.HTTP, "10.0.0.5", 9100,
                "/metrics", "text/plain", List.of(PROMETHEUS), AidSecurityScheme.NOSEC,
                List.of(new DefaultQualifier.Builder().type("SLM/Source").valueType(DataTypeDefXsd.STRING)
                        .value("capability:cc-base").build()));
    }

    private static AidInterfaceSpec mqttBroker() {
        return new AidInterfaceSpec("broker__mqtt", "broker", AidProtocol.MQTTS, "fd00::1", 8883, null, null,
                List.of(), AidSecurityScheme.BASIC, List.of());
    }

    @Test
    void buildsTheSubmodelOfVersion12() {
        var submodel = AidSubmodelBuilder.build(SUBMODEL_ID, List.of(nodeExporter()));

        assertThat(submodel.getId()).isEqualTo(SUBMODEL_ID);
        assertThat(submodel.getIdShort()).isEqualTo("AssetInterfacesDescription");
        assertThat(semanticId(submodel.getSemanticId()))
                .isEqualTo("https://admin-shell.io/idta/AssetInterfacesDescription/1/2/Submodel");
        assertThat(submodel.getSubmodelElements()).singleElement().satisfies(e -> {
            var itf = (SubmodelElementCollection) e;
            assertThat(itf.getIdShort()).isEqualTo("node_exporter__metrics");
            assertThat(semanticId(itf.getSemanticId()))
                    .isEqualTo("https://admin-shell.io/idta/AssetInterfacesDescription/1/0/Interface");
            assertThat(itf.getSupplementalSemanticIds()).extracting(AidSubmodelBuilderTest::semanticId)
                    .containsExactly("http://www.w3.org/2011/http", "https://www.w3.org/2019/wot/td", PROMETHEUS);
            assertThat(itf.getQualifiers()).singleElement()
                    .satisfies(q -> assertThat(q.getValue()).isEqualTo("capability:cc-base"));
            assertThat(property(itf, "title").getValue()).isEqualTo("node_exporter");
        });
    }

    @Test
    void describesEndpointAndSecurity() {
        var submodel = AidSubmodelBuilder.build(SUBMODEL_ID, List.of(nodeExporter()));
        var endpoint = collection(collection(submodel.getSubmodelElements().get(0), null), "EndpointMetadata");

        assertThat(semanticId(endpoint.getSemanticId()))
                .isEqualTo("https://admin-shell.io/idta/AssetInterfacesDescription/1/0/EndpointMetadata");
        assertThat(property(endpoint, "base").getValue()).isEqualTo("http://10.0.0.5:9100");
        assertThat(semanticId(property(endpoint, "base").getSemanticId())).isEqualTo("https://www.w3.org/2019/wot/td#baseURI");
        assertThat(property(endpoint, "contentType").getValue()).isEqualTo("text/plain");

        var definitions = collection(endpoint, "securityDefinitions");
        var nosec = collection(definitions, "nosec_sc");
        assertThat(semanticId(nosec.getSemanticId())).isEqualTo("https://www.w3.org/2019/wot/security#NoSecurityScheme");
        assertThat(property(nosec, "scheme").getValue()).isEqualTo("nosec");

        var security = (SubmodelElementList) child(endpoint, "security");
        assertThat(semanticId(security.getSemanticId())).isEqualTo("https://www.w3.org/2019/wot/td#hasSecurityConfiguration");
        var reference = ((ReferenceElement) security.getValue().get(0)).getValue();
        assertThat(reference.getType()).isEqualTo(ReferenceTypes.MODEL_REFERENCE);
        assertThat(reference.getKeys()).extracting(k -> k.getType() + ":" + k.getValue()).containsExactly(
                KeyTypes.SUBMODEL + ":" + SUBMODEL_ID,
                KeyTypes.SUBMODEL_ELEMENT_COLLECTION + ":node_exporter__metrics",
                KeyTypes.SUBMODEL_ELEMENT_COLLECTION + ":EndpointMetadata",
                KeyTypes.SUBMODEL_ELEMENT_COLLECTION + ":securityDefinitions",
                KeyTypes.SUBMODEL_ELEMENT_COLLECTION + ":nosec_sc");
    }

    @Test
    void describesTheHttpFormOfThePath() {
        var submodel = AidSubmodelBuilder.build(SUBMODEL_ID, List.of(nodeExporter()));
        var interaction = collection(submodel.getSubmodelElements().get(0), "InteractionMetadata");
        var forms = collection(collection(collection(interaction, "properties"), "endpoint"), "forms");

        assertThat(property(forms, "href").getValue()).isEqualTo("/metrics");
        assertThat(semanticId(property(forms, "href").getSemanticId())).isEqualTo("https://www.w3.org/2019/wot/hypermedia#hasTarget");
        assertThat(property(forms, "htv_methodName").getValue()).isEqualTo("GET");
        assertThat(property(forms, "contentType").getValue()).isEqualTo("text/plain");
    }

    @Test
    void putsIpv6InBracketsAndLeavesInteractionEmptyWithoutPath() {
        var submodel = AidSubmodelBuilder.build(SUBMODEL_ID, List.of(mqttBroker()));
        var itf = (SubmodelElementCollection) submodel.getSubmodelElements().get(0);

        assertThat(property(collection(itf, "EndpointMetadata"), "base").getValue()).isEqualTo("mqtts://[fd00::1]:8883");
        assertThat(itf.getSupplementalSemanticIds()).extracting(AidSubmodelBuilderTest::semanticId)
                .containsExactly("http://www.w3.org/2011/mqtt", "https://www.w3.org/2019/wot/td");
        assertThat(collection(itf, "InteractionMetadata").getValue()).isEmpty();
        assertThat(collection(collection(itf, "EndpointMetadata"), "securityDefinitions").getValue())
                .extracting(SubmodelElement::getIdShort).containsExactly("basic_sc");
    }

    @Test
    void describesTcpInterfaceAndDataPointsOfAnyProtocol() {
        var tcp = new AidInterfaceSpec("device__command", "Command", AidProtocol.TCP, "10.0.0.7", 3000, null, null,
                List.of(), AidSecurityScheme.NOSEC, List.of());
        var opcua = new AidInterfaceSpec("device__opcua", "OPC UA server", AidProtocol.OPCUA, "10.0.0.7", 4840, null, null,
                List.of(), AidSecurityScheme.NOSEC, List.of(),
                List.of(new AidDataPoint("level", "ns=2;s=Demo.Level", "number", "m", false),
                        new AidDataPoint("delay", "ns=2;s=Demo.Delay", "integer", "ms", true)));
        var submodel = AidSubmodelBuilder.build(SUBMODEL_ID, List.of(tcp, opcua));
        var tcpItf = (SubmodelElementCollection) submodel.getSubmodelElements().get(0);
        var opcuaItf = (SubmodelElementCollection) submodel.getSubmodelElements().get(1);

        assertThat(property(collection(tcpItf, "EndpointMetadata"), "base").getValue()).isEqualTo("tcp://10.0.0.7:3000");
        assertThat(collection(tcpItf, "InteractionMetadata").getValue()).isEmpty();
        assertThat(property(collection(opcuaItf, "EndpointMetadata"), "base").getValue()).isEqualTo("opc.tcp://10.0.0.7:4840");
        var properties = collection(collection(opcuaItf, "InteractionMetadata"), "properties");
        assertThat(properties.getValue()).extracting(SubmodelElement::getIdShort).containsExactly("level", "delay");
        var delay = collection(properties, "delay");
        assertThat(property(delay, "unit").getValue()).isEqualTo("ms");
        assertThat(delay.getQualifiers()).singleElement().satisfies(q -> assertThat(q.getType()).isEqualTo("SLM/Writable"));
        assertThat(collection(collection(opcua_properties(opcuaItf), "level"), "forms")).isNotNull();
        assertThat(collection(opcua_properties(opcuaItf), "level").getQualifiers()).isEmpty();
        assertThat(property(collection(delay, "forms"), "href").getValue()).isEqualTo("ns=2;s=Demo.Delay");

        var read = AidReader.read(submodel).interfaces();
        assertThat(read.get(0).dataPoints()).isEmpty();
        assertThat(read.get(1).dataPoints()).containsExactly(
                new AidDataPoint("level", "ns=2;s=Demo.Level", "number", "m", false),
                new AidDataPoint("delay", "ns=2;s=Demo.Delay", "integer", "ms", true));
    }

    private static SubmodelElementCollection opcua_properties(SubmodelElementCollection itf) {
        return collection(collection(itf, "InteractionMetadata"), "properties");
    }

    @Test
    void rejectsInvalidAndDuplicateDataPoints() {
        var point = new AidDataPoint("a", "x", null, null, false);
        assertThatThrownBy(() -> new AidDataPoint("1a", "x", null, null, false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AidDataPoint("a", " ", null, null, false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AidDataPoint("a", "x", "float", null, false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AidInterfaceSpec("i", "t", AidProtocol.OPCUA, "h", 4840, null, null, List.of(),
                AidSecurityScheme.NOSEC, List.of(), List.of(point, point))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsEmptyAndDuplicateInterfaces() {
        assertThatThrownBy(() -> AidSubmodelBuilder.build(SUBMODEL_ID, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AidSubmodelBuilder.build(SUBMODEL_ID, List.of(nodeExporter(), nodeExporter())))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("node_exporter__metrics");
    }

    @Test
    void rejectsInvalidSpecs() {
        assertThatThrownBy(() -> new AidInterfaceSpec("a", "a", AidProtocol.HTTP, "h", 0, null, null, null, AidSecurityScheme.NOSEC, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AidInterfaceSpec("a", "a", AidProtocol.MQTT, "h", 1883, "/x", null, null, AidSecurityScheme.NOSEC, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AidInterfaceSpec("a", "a", AidProtocol.HTTP, "h", 80, "metrics", null, null, AidSecurityScheme.NOSEC, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void survivesAJsonRoundtripAndIsReadBack() throws Exception {
        var submodel = AidSubmodelBuilder.build(SUBMODEL_ID, List.of(nodeExporter(), mqttBroker()));
        var json = new JsonSerializer().write(submodel);
        var parsed = new JsonDeserializer().read(json, Submodel.class);

        assertThat(AidReader.isAidSubmodel(parsed)).isTrue();
        var result = AidReader.read(parsed);
        assertThat(result.skipped()).isEmpty();
        assertThat(result.interfaces()).hasSize(2);
        var metrics = result.interfaces().get(0);
        assertThat(metrics.idShort()).isEqualTo("node_exporter__metrics");
        assertThat(metrics.title()).isEqualTo("node_exporter");
        assertThat(metrics.base()).isEqualTo("http://10.0.0.5:9100");
        assertThat(metrics.contentType()).isEqualTo("text/plain");
        assertThat(metrics.securitySchemes()).containsExactly("nosec_sc");
        assertThat(metrics.hrefs()).containsExactly("/metrics");
        assertThat(metrics.hasSupplementalSemanticId(PROMETHEUS)).isTrue();
        assertThat(metrics.qualifierValue("SLM/Source")).contains("capability:cc-base");
        assertThat(metrics.baseUri()).hasValueSatisfying(uri -> assertThat(uri.getPort()).isEqualTo(9100));

        var broker = result.interfaces().get(1);
        assertThat(broker.base()).isEqualTo("mqtts://[fd00::1]:8883");
        assertThat(broker.securitySchemes()).containsExactly("basic_sc");
        assertThat(broker.hrefs()).isEmpty();
        assertThat(metrics.dataPoints()).isEmpty();
    }

    static String semanticId(Reference reference) {
        return reference.getKeys().get(0).getValue();
    }

    private static SubmodelElement child(SubmodelElementCollection parent, String idShort) {
        return parent.getValue().stream().filter(e -> idShort.equals(e.getIdShort())).findFirst().orElseThrow();
    }

    private static SubmodelElementCollection collection(SubmodelElement parent, String idShort) {
        var collection = (SubmodelElementCollection) parent;
        return idShort == null ? collection : (SubmodelElementCollection) child(collection, idShort);
    }

    private static Property property(SubmodelElementCollection parent, String idShort) {
        return (Property) child(parent, idShort);
    }
}
