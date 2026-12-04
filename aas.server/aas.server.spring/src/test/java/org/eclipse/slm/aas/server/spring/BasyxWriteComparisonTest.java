package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.testcontainers.AasEnvironmentTestContainer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Compares the status codes of writes of the V3.0 writable endpoint ({@code /w30/tenant-1}) with BaSyx
 * (aas-environment m15, V3.0): the same sequence of requests on both (create, conflict, replace, patch, element,
 * attachment, shell, reference, thumbnail and concept description writes, deletes and their repetition). The SDK
 * answers what {@link Step#expected()} says; BaSyx the same except for {@link #BASYX_DEVIATIONS}. Operations are not
 * compared: BaSyx invokes them only through a configured delegation.
 */
@Testcontainers
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BasyxWriteComparisonTest {

    @Container
    static final AasEnvironmentTestContainer BASYX = AasEnvironmentTestContainer.builder().build();

    @LocalServerPort
    int port;

    private final HttpClient http = HttpClient.newHttpClient();

    /** A request and the status the SDK answers (the specification's, V3.0). */
    record Step(String name, String method, String path, String contentType, byte[] body, int expected) {
    }

    private static byte[] json(Object model, Class<?> type) {
        try {
            return AasJson.mapper().writerFor(type).writeValueAsBytes(model);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static List<Step> steps() {
        var smId = "urn:aas-sdk:test:sm:compare-writes";
        var sm = "/submodels/" + IdEncoder.encode(smId);
        var submodel = FixtureProvider.fixture();
        submodel.setId(smId);
        var other = FixtureProvider.fixture();
        other.setId("urn:aas-sdk:test:sm:other");
        var missing = FixtureProvider.fixture();
        missing.setId("urn:aas-sdk:test:sm:missing");
        var pressure = new DefaultProperty.Builder().idShort("Pressure").valueType(DataTypeDefXsd.INT).value("1")
                .build();
        var invalid = new DefaultProperty.Builder().idShort("9lives").valueType(DataTypeDefXsd.INT).value("1")
                .build();
        var renamed = new DefaultProperty.Builder().idShort("Other").valueType(DataTypeDefXsd.INT).value("1").build();
        var shellId = "urn:aas-sdk:test:aas:compare-writes";
        var shell = "/shells/" + IdEncoder.encode(shellId);
        AssetAdministrationShell shellBody = FixtureShellProvider.shell(shellId, "CompareWrites");
        var otherShell = FixtureShellProvider.shell("urn:aas-sdk:test:aas:other", "Other");
        Reference reference = new DefaultReference.Builder().type(ReferenceTypes.MODEL_REFERENCE)
                .keys(new DefaultKey.Builder().type(KeyTypes.SUBMODEL).value(smId).build()).build();
        var cdId = "urn:aas-sdk:test:cd:compare-writes";
        ConceptDescription cdBody = new DefaultConceptDescription.Builder().id(cdId).idShort("Compare").build();
        var cd = "/concept-descriptions/" + IdEncoder.encode(cdId);
        var form = ("--b\r\nContent-Disposition: form-data; name=\"fileName\"\r\n\r\nmanual.pdf\r\n"
                + "--b\r\nContent-Disposition: form-data; name=\"file\"; filename=\"manual.pdf\"\r\n"
                + "Content-Type: application/pdf\r\n\r\n%PDF\r\n--b--\r\n").getBytes(StandardCharsets.UTF_8);
        var j = "application/json";
        var multipart = "multipart/form-data; boundary=b";
        return List.of(
                new Step("POST submodel", "POST", "/submodels", j, json(submodel, Submodel.class), 201),
                new Step("POST submodel again", "POST", "/submodels", j, json(submodel, Submodel.class), 409),
                new Step("POST submodel without body", "POST", "/submodels", j, new byte[0], 400),
                new Step("PUT submodel", "PUT", sm, j, json(submodel, Submodel.class), 204),
                new Step("PUT submodel other id", "PUT", sm, j, json(other, Submodel.class), 400),
                new Step("PUT missing submodel", "PUT", "/submodels/" + IdEncoder.encode(missing.getId()),
                        j, json(missing, Submodel.class), 204),
                new Step("PATCH submodel $value", "PATCH", sm + "/$value",
                        j, "{\"Count\":7}".getBytes(StandardCharsets.UTF_8), 204),
                new Step("POST element", "POST", sm + "/submodel-elements",
                        j, json(pressure, SubmodelElement.class), 201),
                new Step("POST element again", "POST", sm + "/submodel-elements",
                        j, json(pressure, SubmodelElement.class), 409),
                new Step("POST element invalid idShort", "POST", sm + "/submodel-elements",
                        j, json(invalid, SubmodelElement.class), 400),
                new Step("POST element below collection", "POST", sm + "/submodel-elements/Nameplate",
                        j, json(pressure, SubmodelElement.class), 201),
                new Step("POST element below missing", "POST", sm + "/submodel-elements/Missing",
                        j, json(pressure, SubmodelElement.class), 404),
                new Step("PUT element", "PUT", sm + "/submodel-elements/Pressure",
                        j, json(pressure, SubmodelElement.class), 204),
                new Step("PUT element other idShort", "PUT", sm + "/submodel-elements/Enabled",
                        j, json(renamed, SubmodelElement.class), 400),
                new Step("PATCH element $value", "PATCH", sm + "/submodel-elements/Pressure/$value",
                        j, "\"5\"".getBytes(StandardCharsets.UTF_8), 204),
                new Step("DELETE element", "DELETE", sm + "/submodel-elements/Pressure", null, null, 204),
                new Step("DELETE element again", "DELETE", sm + "/submodel-elements/Pressure", null, null, 404),
                new Step("PUT attachment", "PUT", sm + "/submodel-elements/Manual/attachment", multipart, form, 204),
                new Step("GET attachment", "GET", sm + "/submodel-elements/Manual/attachment", null, null, 200),
                new Step("DELETE attachment", "DELETE", sm + "/submodel-elements/Manual/attachment", null, null, 200),
                new Step("PUT attachment of property", "PUT", sm + "/submodel-elements/Count/attachment",
                        multipart, form, 405),
                new Step("POST shell", "POST", "/shells", j, json(shellBody, AssetAdministrationShell.class), 201),
                new Step("POST shell again", "POST", "/shells",
                        j, json(shellBody, AssetAdministrationShell.class), 409),
                new Step("PUT shell", "PUT", shell, j, json(shellBody, AssetAdministrationShell.class), 204),
                new Step("PUT shell other id", "PUT", shell, j, json(otherShell, AssetAdministrationShell.class), 400),
                new Step("PUT asset information", "PUT", shell + "/asset-information",
                        j, json(shellBody.getAssetInformation(), AssetInformation.class), 204),
                new Step("POST submodel reference", "POST", shell + "/submodel-refs",
                        j, json(reference, Reference.class), 201),
                new Step("POST submodel reference again", "POST", shell + "/submodel-refs",
                        j, json(reference, Reference.class), 409),
                new Step("DELETE submodel reference", "DELETE", shell + "/submodel-refs/" + IdEncoder.encode(smId),
                        null, null, 204),
                new Step("DELETE submodel reference again", "DELETE",
                        shell + "/submodel-refs/" + IdEncoder.encode(smId), null, null, 404),
                new Step("PUT thumbnail", "PUT", shell + "/asset-information/thumbnail", multipart, form, 204),
                new Step("GET thumbnail", "GET", shell + "/asset-information/thumbnail", null, null, 200),
                new Step("DELETE thumbnail", "DELETE", shell + "/asset-information/thumbnail", null, null, 200),
                new Step("DELETE shell", "DELETE", shell, null, null, 204),
                new Step("DELETE shell again", "DELETE", shell, null, null, 404),
                new Step("POST concept description", "POST", "/concept-descriptions",
                        j, json(cdBody, ConceptDescription.class), 201),
                new Step("POST concept description again", "POST", "/concept-descriptions",
                        j, json(cdBody, ConceptDescription.class), 409),
                new Step("PUT concept description", "PUT", cd, j, json(cdBody, ConceptDescription.class), 204),
                new Step("DELETE concept description", "DELETE", cd, null, null, 204),
                new Step("DELETE submodel", "DELETE", sm, null, null, 204),
                new Step("DELETE submodel again", "DELETE", sm, null, null, 404));
    }

    /**
     * The statuses of BaSyx m15 that differ from the SDK's, keyed by step; every other step must answer the same.
     * Asserted, so that a BaSyx upgrade shows a change.
     */
    private static final Map<String, Integer> BASYX_DEVIATIONS = Map.of(
            // V3.0 PUT defines 204 and 404; the SDK passes on what the provider did (the in-memory provider creates)
            "PUT missing submodel", 404,
            // BaSyx m15 refuses PATCH /submodels/{id}/$value, even with the complete ValueOnly of the submodel
            "PATCH submodel $value", 400,
            // BaSyx does not check the idShort rule [A-Za-z][A-Za-z0-9_-]* nor the idShort of the path
            "POST element invalid idShort", 201,
            "PUT element other idShort", 204,
            // the attachment of an element that is no File or Blob: the specification lists no status, BaSyx 412
            "PUT attachment of property", 412);

    private Map<String, Integer> run(String baseUrl) throws Exception {
        var statuses = new LinkedHashMap<String, Integer>();
        for (var step : steps()) {
            var builder = HttpRequest.newBuilder(URI.create(baseUrl + step.path())).header("Accept", "*/*")
                    .method(step.method(), step.body() == null ? HttpRequest.BodyPublishers.noBody()
                            : HttpRequest.BodyPublishers.ofByteArray(step.body()));
            if (step.contentType() != null) {
                builder.header("Content-Type", step.contentType());
            }
            statuses.put(step.name(), http.send(builder.build(), HttpResponse.BodyHandlers.discarding())
                    .statusCode());
        }
        return statuses;
    }

    @Test
    void writeStatusCodesMatchBasyxExceptForTheKnownDeviations() throws Exception {
        var expected = new LinkedHashMap<String, Integer>();
        steps().forEach(step -> expected.put(step.name(), step.expected()));
        var expectedBasyx = new LinkedHashMap<>(expected);
        expectedBasyx.putAll(BASYX_DEVIATIONS);

        assertThat(run("http://localhost:" + port + "/w30/tenant-1")).containsExactlyEntriesOf(expected);
        assertThat(run(BASYX.getExternalUrl())).containsExactlyEntriesOf(expectedBasyx);
    }
}
