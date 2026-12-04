package org.eclipse.slm.aas.clients.submodelservice;

import org.eclipse.digitaltwin.aas4j.v3.model.MultiLanguageProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.error.AasClientException;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.core.profile.ProfileDetectionException;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnlyMapper;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.testcontainers.SubmodelServiceTestContainer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.submodelservice.Submodels.property;

/** Standalone BaSyx Submodel Service (milestone-15) serving {@code it-submodel.json} at {@code /submodel}. */
@Testcontainers
class SubmodelServiceClientIntegrationTest {

    @Container
    static final SubmodelServiceTestContainer SERVICE = SubmodelServiceTestContainer.builder(resource("/it-submodel.json"))
            .build();

    private SubmodelServiceClient client;

    @BeforeEach
    void setUp() {
        client = SubmodelServiceClient.builder(SERVICE.getExternalUrl()).build();
    }

    static String resource(String name) {
        try (var in = SubmodelServiceClientIntegrationTest.class.getResourceAsStream(name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String uniqueIdShort() {
        return "P" + UUID.randomUUID().toString().replace("-", "");
    }

    @Test
    void basyxReportsNoProfileSoDetectionFallsBack() {
        var detected = SubmodelServiceClient.builder(SERVICE.getExternalUrl()).detectProfile().build();

        assertThat(detected.activeProfiles().isUnrestricted()).isTrue();
        assertThat(detected.apiVersion()).isEqualTo(ApiVersion.latest());
        assertThatThrownBy(() -> SubmodelServiceClient.builder(SERVICE.getExternalUrl())
                .detectProfile(DetectionFallback.FAIL).build())
                .isInstanceOf(ProfileDetectionException.class);
    }

    @Test
    void readsSubmodelElementsAndValues() {
        var submodel = client.getSubmodel();
        var value = client.getSubmodelValue();

        assertThat(submodel.getId()).isEqualTo("urn:it:sm:service");
        assertThat(value.get("Temp").asInt()).isEqualTo(21);
        assertThat(value.get("Coll.Inner").asText()).isEqualTo("x");
        assertThat(((Property) client.getSubmodelElement("List[1]")).getValue()).isEqualTo("2");
        assertThat(client.getSubmodelElementValue("List[0]").root().asInt()).isEqualTo(1);
        assertThat(((MultiLanguageProperty) client.getSubmodelElement("Name")).getValue())
                .singleElement().satisfies(l -> assertThat(l.getText()).isEqualTo("Pump"));
    }

    @Test
    void createReplacePatchAndDeleteElements() {
        var idShort = uniqueIdShort();
        // BaSyx milestone-15 accepts only string property values on PATCH .../$value
        var mapper = ValueOnlyMapper.forVersion(ApiVersion.V3_0).withPropertyValuesAsStrings(true);

        client.postSubmodelElement(property(idShort, "1"));
        assertThatThrownBy(() -> client.postSubmodelElement(property(idShort, "1")))
                .isInstanceOf(ConflictException.class);
        client.putSubmodelElement(idShort, property(idShort, "2"));
        assertThat(((Property) client.getSubmodelElement(idShort)).getValue()).isEqualTo("2");

        client.patchSubmodelElementValue(idShort, mapper.toValueOnly(property(idShort, "6000")));
        assertThat(client.getSubmodelElementValue(idShort).root().asInt()).isEqualTo(6000);

        client.postSubmodelElement("Coll", property(idShort, "3"));
        assertThat(client.findSubmodelElement("Coll." + idShort)).isPresent();
        client.deleteSubmodelElement("Coll." + idShort);

        client.deleteSubmodelElement(idShort);
        assertThat(client.findSubmodelElement(idShort)).isEmpty();
        assertThatThrownBy(() -> client.deleteSubmodelElement(idShort))
                .isInstanceOfSatisfying(SubmodelElementNotFoundException.class,
                        e -> assertThat(e.getIdShortPath()).isEqualTo(idShort));
    }

    @Test
    void pagingWithRealCursors() {
        var firstPage = client.getAllSubmodelElements(PageRequest.of(1));

        assertThat(firstPage.items()).hasSize(1);
        assertThat(firstPage.nextCursor()).isPresent();
        assertThat(client.streamAllSubmodelElements(2).map(SubmodelElement::getIdShort))
                .contains("Temp", "Name", "Coll", "List", "Doc")
                .doesNotHaveDuplicates();
    }

    @Test
    void attachmentRoundTrip() {
        var text = Attachment.of("hello".getBytes(StandardCharsets.UTF_8), "text/plain", "hello.txt");

        client.putAttachment("Doc", text);
        var downloaded = client.getAttachment("Doc");
        client.deleteAttachment("Doc");

        assertThat(downloaded.content()).isEqualTo(text.content());
        assertThat(downloaded.contentType()).startsWith("text/plain");
        // the standalone service sends no Content-Disposition (aas-environment does)
        assertThat(downloaded.fileName()).isEmpty();
        assertThatThrownBy(() -> client.getAttachment("Doc")).isInstanceOf(SubmodelElementNotFoundException.class);
    }

    @Test
    void endpointsMilestone15DoesNotImplement() {
        assertThatThrownBy(() -> client.getSubmodelReference()).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> client.getSubmodelPath()).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> client.putSubmodel(client.getSubmodel()))
                .isInstanceOfSatisfying(AasClientException.class, e -> assertThat(e.getStatus()).isEqualTo(405));
    }
}
