package org.eclipse.slm.aas.server.core.handler;

import com.fasterxml.jackson.databind.JsonNode;
import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.internal.error.ErrorResponses;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.testing.MemoryProviders;
import org.eclipse.slm.aas.server.core.testing.TestProviders;
import org.eclipse.slm.aas.server.core.testing.TestShells;
import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;

import static org.assertj.core.api.Assertions.assertThat;

class SubmodelWritesHandlerTest {

    private static final String NAMEPLATE_ID = "urn:test:sm:nameplate";
    private static final String NAMEPLATE = IdEncoder.encode(NAMEPLATE_ID);
    private static final String READ_ONLY = IdEncoder.encode("urn:ro:sm:1");

    private final MemoryProviders.Submodels writable = new MemoryProviders.Submodels("urn:test:",
            TestSubmodels.nameplate());
    private final TestProviders.Fixed readOnly = new TestProviders.Fixed(
            TestSubmodels.plain("urn:ro:sm:1", "ReadOnly", "urn:sem:ro"));
    private final TestProviders.FixedShells shells = new TestProviders.FixedShells(
            TestShells.shell("urn:test:aas:1", "Robot", NAMEPLATE_ID));

    private AasEndpointHandler handler(ApiVersion version) {
        var endpoint = AasEndpoint.builder("/api/{tenant}").apiVersion(version).submodels(writable, readOnly)
                .shells(shells).build();
        return new AasEndpointHandler(endpoint, new ErrorResponses(Clock.systemUTC(), () -> "corr"));
    }

    private AasResponse send(String method, String pathAndQuery, String body) {
        return send(handler(ApiVersion.V3_2), method, pathAndQuery, body);
    }

    private static AasResponse send(AasEndpointHandler handler, String method, String pathAndQuery, String body) {
        var bytes = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
        var q = pathAndQuery.indexOf('?');
        return handler.handle(AasRequest.builder().method(method).baseUrl(java.net.URI.create("http://h"))
                .rawPath("/api/t1" + (q < 0 ? pathAndQuery : pathAndQuery.substring(0, q)))
                .rawQuery(q < 0 ? null : pathAndQuery.substring(q + 1))
                .body(() -> new ByteArrayInputStream(bytes)).build());
    }

    private static String json(Object model, Class<?> type) {
        try {
            return AasJson.mapper().writerFor(type).writeValueAsString(model);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static JsonNode body(AasResponse response) {
        try {
            return AasJson.mapper().readTree(response.bodyBytes());
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private Submodel stored() {
        return writable.store.get(NAMEPLATE_ID);
    }

    @Test
    void postsSubmodelsAndRefusesDuplicatesForeignIdsAndReadOnlyProviders() {
        var created = send("POST", "/submodels", json(TestSubmodels.plain("urn:test:sm:new", "New", "urn:sem:new"),
                Submodel.class));
        assertThat(created.status()).isEqualTo(201);
        assertThat(created.header("Location")).contains("http://h/api/t1/submodels/"
                + IdEncoder.encode("urn:test:sm:new"));
        assertThat(body(created).get("idShort").asText()).isEqualTo("New");
        assertThat(writable.store).containsKey("urn:test:sm:new");

        assertThat(send("POST", "/submodels", json(TestSubmodels.nameplate(), Submodel.class)).status())
                .isEqualTo(409);
        assertThat(send("POST", "/submodels", json(TestSubmodels.plain("urn:other:1", "O", null), Submodel.class))
                .status()).isEqualTo(400);
        assertThat(send("POST", "/submodels", json(TestSubmodels.plain("urn:ro:sm:1", "R", null), Submodel.class))
                .status()).isEqualTo(501);
        assertThat(send("POST", "/submodels", "{").status()).isEqualTo(400);
        assertThat(send("POST", "/submodels", json(TestSubmodels.plain("urn:test:sm:bad", "3bad", null),
                Submodel.class)).status()).isEqualTo(400);
    }

    @Test
    void putsSubmodelsWith204Or201AndChecksTheId() {
        var changed = TestSubmodels.nameplate();
        changed.setIdShort("Changed");
        assertThat(send("PUT", "/submodels/" + NAMEPLATE, json(changed, Submodel.class)).status()).isEqualTo(204);
        assertThat(stored().getIdShort()).isEqualTo("Changed");

        var other = TestSubmodels.plain("urn:test:sm:other", "Other", null);
        assertThat(send("PUT", "/submodels/" + NAMEPLATE, json(other, Submodel.class)).status()).isEqualTo(400);
        var created = send("PUT", "/submodels/" + IdEncoder.encode("urn:test:sm:other"), json(other, Submodel.class));
        assertThat(created.status()).isEqualTo(201);
        assertThat(created.header("Location")).contains("http://h/api/t1/submodels/"
                + IdEncoder.encode("urn:test:sm:other"));
        var v30 = send(handler(ApiVersion.V3_0), "PUT", "/submodels/" + IdEncoder.encode("urn:test:sm:v30"),
                json(TestSubmodels.plain("urn:test:sm:v30", "V30", null), Submodel.class));
        assertThat(v30.status()).isEqualTo(204);

        assertThat(send("PUT", "/submodels/" + READ_ONLY, json(TestSubmodels.plain("urn:ro:sm:1", "R", null),
                Submodel.class)).status()).isEqualTo(501);
        assertThat(send("PUT", "/submodels/" + IdEncoder.encode("urn:nobody"), "{}").status()).isEqualTo(404);
        assertThat(send("PUT", "/submodels/" + NAMEPLATE + "?extent=withBlobValue", json(changed, Submodel.class))
                .status()).isEqualTo(400);
        assertThat(send("PUT", "/submodels/" + NAMEPLATE + "?level=core", json(changed, Submodel.class)).status())
                .isEqualTo(204);
    }

    @Test
    void patchesSubmodelsMetadataAndValues() {
        assertThat(send("PATCH", "/submodels/" + NAMEPLATE, "{\"modelType\":\"Submodel\",\"idShort\":\"Patched\"}")
                .status()).isEqualTo(204);
        assertThat(stored().getIdShort()).isEqualTo("Patched");
        assertThat(stored().getSubmodelElements()).hasSize(8);

        assertThat(send("PATCH", "/submodels/" + NAMEPLATE + "/$metadata",
                "{\"modelType\":\"Submodel\",\"id\":\"" + NAMEPLATE_ID + "\",\"idShort\":\"Meta\"}").status())
                .isEqualTo(204);
        assertThat(stored().getIdShort()).isEqualTo("Meta");
        assertThat(stored().getSemanticId()).isNull();
        assertThat(stored().getSubmodelElements()).hasSize(8);

        assertThat(send("PATCH", "/submodels/" + NAMEPLATE + "/$value", "{\"Temperature\":30.5}").status())
                .isEqualTo(204);
        assertThat(((Property) IdShortPath.parse("Temperature").find(stored()).orElseThrow()).getValue())
                .isEqualTo("30.5");
        assertThat(send("PATCH", "/submodels/" + NAMEPLATE + "/$value", "{\"Unknown\":1}").status()).isEqualTo(400);
    }

    @Test
    void patchRefusesToRemoveOrChangeTheSubmodelId() {
        assertThat(send("PATCH", "/submodels/" + NAMEPLATE, "{\"modelType\":\"Submodel\",\"id\":null,"
                + "\"idShort\":\"Patched\"}").status()).isEqualTo(400);
        assertThat(send("PATCH", "/submodels/" + NAMEPLATE, "{\"modelType\":\"Submodel\",\"id\":\"urn:other\"}")
                .status()).isEqualTo(400);
        assertThat(stored().getId()).isEqualTo(NAMEPLATE_ID);
        assertThat(stored().getIdShort()).isNotEqualTo("Patched");
        assertThat(send("PATCH", "/submodels/" + NAMEPLATE, "{\"modelType\":\"Submodel\",\"id\":\""
                + NAMEPLATE_ID + "\",\"idShort\":\"Patched\"}").status()).isEqualTo(204);
        assertThat(stored().getId()).isEqualTo(NAMEPLATE_ID);
    }

    @Test
    void patchKeepsAttributesTheBodyDoesNotNameEvenWhereAas4jHasDefaults() {
        var template = TestSubmodels.nameplate();
        template.setKind(org.eclipse.digitaltwin.aas4j.v3.model.ModellingKind.TEMPLATE);
        ((org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementList) IdShortPath.parse("Readings").find(template)
                .orElseThrow()).setOrderRelevant(true);
        writable.store.put(NAMEPLATE_ID, template);
        var description = "\"description\":[{\"language\":\"en\",\"text\":\"Changed\"}]";

        assertThat(send("PATCH", "/submodels/" + NAMEPLATE, "{\"modelType\":\"Submodel\"," + description + "}")
                .status()).isEqualTo(204);
        assertThat(stored().getKind()).isEqualTo(org.eclipse.digitaltwin.aas4j.v3.model.ModellingKind.TEMPLATE);
        assertThat(stored().getDescription()).hasSize(1);

        var elements = "/submodels/" + NAMEPLATE + "/submodel-elements/";
        assertThat(send("PATCH", elements + "Readings", "{\"modelType\":\"SubmodelElementList\"," + description
                + "}").status()).isEqualTo(204);
        var readings = (org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementList) IdShortPath.parse("Readings")
                .find(stored()).orElseThrow();
        assertThat(readings.getOrderRelevant()).isTrue();
        assertThat(readings.getDescription()).hasSize(1);

        assertThat(send("PATCH", elements + "Limits", "{\"modelType\":\"Range\"," + description + "}").status())
                .isEqualTo(204);
        var limits = (org.eclipse.digitaltwin.aas4j.v3.model.Range) IdShortPath.parse("Limits").find(stored())
                .orElseThrow();
        assertThat(limits.getValueType()).isEqualTo(DataTypeDefXsd.INT);
        assertThat(limits.getMax()).isEqualTo("100");

        // the body is still validated as AAS JSON of the type
        assertThat(send("PATCH", elements + "Limits", "{\"modelType\":\"Range\",\"valueType\":\"xs:nonsense\"}")
                .status()).isEqualTo(400);
        assertThat(send("PATCH", elements + "Limits", "[]").status()).isEqualTo(400);
    }

    @Test
    void deletesSubmodels() {
        assertThat(send("DELETE", "/submodels/" + NAMEPLATE, null).status()).isEqualTo(204);
        assertThat(send("DELETE", "/submodels/" + NAMEPLATE, null).status()).isEqualTo(404);
        assertThat(send("DELETE", "/submodels/" + READ_ONLY, null).status()).isEqualTo(501);
    }

    @Test
    void postsElementsWithLocationsAndChecks() {
        var top = send("POST", "/submodels/" + NAMEPLATE + "/submodel-elements",
                json(TestSubmodels.property("Pressure", DataTypeDefXsd.INT, "3"), SubmodelElement.class));
        assertThat(top.status()).isEqualTo(201);
        assertThat(top.header("Location")).contains("http://h/api/t1/submodels/" + NAMEPLATE
                + "/submodel-elements/Pressure");
        var item = send("POST", "/submodels/" + NAMEPLATE + "/submodel-elements/Readings",
                json(TestSubmodels.property(null, DataTypeDefXsd.INT, "3"), SubmodelElement.class));
        assertThat(item.status()).isEqualTo(201);
        assertThat(item.header("Location")).hasValueSatisfying(l -> assertThat(l).endsWith("/Readings%5B2%5D"));
        assertThat(send("POST", "/submodels/" + NAMEPLATE + "/submodel-elements/Nameplate",
                json(TestSubmodels.property("Serial", DataTypeDefXsd.STRING, "x"), SubmodelElement.class)).status())
                .isEqualTo(409);
        assertThat(send("POST", "/submodels/" + NAMEPLATE + "/submodel-elements/Missing",
                json(TestSubmodels.property("A", DataTypeDefXsd.STRING, "x"), SubmodelElement.class)).status())
                .isEqualTo(404);
        assertThat(send("POST", "/submodels/" + NAMEPLATE + "/submodel-elements",
                json(TestSubmodels.property("3abc", DataTypeDefXsd.STRING, "x"), SubmodelElement.class)).status())
                .isEqualTo(400);
        assertThat(send("POST", "/submodels/" + NAMEPLATE + "/submodel-elements/Name%20With%20Space",
                json(TestSubmodels.property("A", DataTypeDefXsd.STRING, "x"), SubmodelElement.class)).status())
                .isEqualTo(400);
        assertThat(IdShortPath.parse("Pressure").find(stored())).isPresent();
        assertThat(IdShortPath.parse("Readings[2]").find(stored())).isPresent();
    }

    @Test
    void locationsOfElementsBelowAnElementNamedSubmodelElements() {
        var elements = "/submodels/" + NAMEPLATE + "/submodel-elements";
        var collection = send("POST", elements, "{\"modelType\":\"SubmodelElementCollection\","
                + "\"idShort\":\"submodel-elements\"}");
        assertThat(collection.header("Location")).contains("http://h/api/t1" + elements + "/submodel-elements");
        var child = send("POST", elements + "/submodel-elements",
                json(TestSubmodels.property("Child", DataTypeDefXsd.INT, "3"), SubmodelElement.class));
        assertThat(child.status()).isEqualTo(201);
        assertThat(child.header("Location")).contains("http://h/api/t1" + elements + "/submodel-elements.Child");
    }

    @Test
    void putsPatchesAndDeletesElements() {
        var path = "/submodels/" + NAMEPLATE + "/submodel-elements/Nameplate.Serial";
        assertThat(send("PUT", path, json(TestSubmodels.property("Serial", DataTypeDefXsd.STRING, "SN-9"),
                SubmodelElement.class)).status()).isEqualTo(204);
        assertThat(send("PUT", path, json(TestSubmodels.property("Other", DataTypeDefXsd.STRING, "SN-9"),
                SubmodelElement.class)).status()).isEqualTo(400);
        var created = send("PUT", "/submodels/" + NAMEPLATE + "/submodel-elements/Nameplate.Batch",
                json(TestSubmodels.property("Batch", DataTypeDefXsd.STRING, "B"), SubmodelElement.class));
        assertThat(created.status()).isEqualTo(201);
        assertThat(send("PUT", "/submodels/" + NAMEPLATE + "/submodel-elements/Missing.Batch",
                json(TestSubmodels.property("Batch", DataTypeDefXsd.STRING, "B"), SubmodelElement.class)).status())
                .isEqualTo(404);

        assertThat(send("PATCH", path + "/$value", "\"SN-10\"").status()).isEqualTo(204);
        assertThat(send("PATCH", path + "/$metadata", "{\"modelType\":\"Property\",\"idShort\":\"Serial\","
                + "\"valueType\":\"xs:string\",\"category\":\"PARAMETER\"}").status()).isEqualTo(204);
        assertThat(send("PATCH", path, "{\"modelType\":\"Property\",\"description\":[{\"language\":\"en\","
                + "\"text\":\"Serial number\"}]}").status()).isEqualTo(204);
        assertThat(send("PATCH", path, "{\"modelType\":\"Range\"}").status()).isEqualTo(400);
        var serial = (Property) IdShortPath.parse("Nameplate.Serial").find(stored()).orElseThrow();
        assertThat(serial.getValue()).isEqualTo("SN-10");
        assertThat(serial.getCategory()).isEqualTo("PARAMETER");
        assertThat(serial.getDescription()).hasSize(1);
        assertThat(send("PATCH", "/submodels/" + NAMEPLATE + "/submodel-elements/Reset/$value", "{}").status())
                .isEqualTo(400);
        assertThat(send("PATCH", "/submodels/" + NAMEPLATE + "/submodel-elements/Missing/$value", "1").status())
                .isEqualTo(404);

        assertThat(send("DELETE", path, null).status()).isEqualTo(204);
        assertThat(send("DELETE", path, null).status()).isEqualTo(404);
        assertThat(IdShortPath.parse("Nameplate.Serial").find(stored())).isEmpty();
    }

    @Test
    void superpathWritesCheckTheShellFirst() {
        var superpath = "/shells/" + IdEncoder.encode("urn:test:aas:1") + "/submodels/" + NAMEPLATE
                + "/submodel-elements/Temperature";
        assertThat(send("PUT", superpath, json(TestSubmodels.property("Temperature", DataTypeDefXsd.DOUBLE, "1.0"),
                SubmodelElement.class)).status()).isEqualTo(204);
        assertThat(((Property) IdShortPath.parse("Temperature").find(stored()).orElseThrow()).getValue())
                .isEqualTo("1.0");
        assertThat(send("DELETE", "/shells/" + IdEncoder.encode("urn:test:aas:1") + "/submodels/" + READ_ONLY
                + "/submodel-elements/A", null).status()).isEqualTo(404);
        assertThat(send("PATCH", superpath + "?extent=withBlobValue", "1").status()).isEqualTo(400);
    }

    @Test
    void endpointsWithoutWritableProvidersAnswer501BeforeParsingIds() {
        var endpoint = AasEndpoint.builder("/api/{tenant}").submodels(readOnly).build();
        var handler = new AasEndpointHandler(endpoint, new ErrorResponses(Clock.systemUTC(), () -> "corr"));
        assertThat(send(handler, "PUT", "/submodels/!!!", "{}").status()).isEqualTo(501);
        assertThat(send(handler, "POST", "/submodels", "{}").status()).isEqualTo(501);
    }
}
