package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.Blob;
import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementList;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel;
import org.eclipse.slm.aas.clients.core.error.BadRequestException;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.submodelrepository.SubmodelNotFoundException;
import org.eclipse.slm.aas.clients.submodelrepository.SubmodelRepositoryClient;
import org.eclipse.slm.aas.core.attachment.Attachment;
import org.eclipse.slm.aas.core.profile.SubmodelRepositoryProfile;
import org.eclipse.slm.aas.core.serialization.SerializationFormat;
import org.eclipse.slm.aas.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.zip.ZipInputStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The SDK's Submodel Repository client against the writable endpoints of {@link TestApplication}: it detects the
 * Full profile (SSP-001) with {@link DetectionFallback#FAIL} and uses every write of the Submodel Repository and
 * Submodel Service, the attachments and the serialization formats.
 */
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class WritableSubmodelContractTest {

    @LocalServerPort
    int port;

    static Stream<Arguments> endpoints() {
        return Stream.of(Arguments.of("/w30/tenant-1", ApiVersion.V3_0), Arguments.of("/w31", ApiVersion.V3_1),
                Arguments.of("/w32", ApiVersion.V3_2));
    }

    private SubmodelRepositoryClient client(String basePath) {
        return SubmodelRepositoryClient.builder("http://localhost:" + port + basePath)
                .detectProfile(DetectionFallback.FAIL).build();
    }

    private static Submodel submodel(String name, ApiVersion version) {
        var submodel = FixtureProvider.fixture();
        submodel.setId("urn:aas-sdk:test:sm:" + name + ":" + version);
        submodel.setIdShort(name);
        return submodel;
    }

    private static Property property(String idShort, String value) {
        return new DefaultProperty.Builder().idShort(idShort).valueType(DataTypeDefXsd.INT).value(value).build();
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void detectsTheFullProfile(String basePath, ApiVersion version) {
        assertThat(client(basePath).activeProfiles().profiles())
                .containsExactly(SubmodelRepositoryProfile.of(version, "SSP-001").orElseThrow());
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void createsReplacesPatchesAndDeletesSubmodels(String basePath, ApiVersion version) {
        var client = client(basePath);
        var submodel = submodel("Crud", version);

        assertThat(client.postSubmodel(submodel)).isEqualTo(submodel);
        assertThatThrownBy(() -> client.postSubmodel(submodel)).isInstanceOf(ConflictException.class);
        submodel.setIdShort("Replaced");
        client.putSubmodel(submodel);
        assertThat(client.getSubmodel(submodel.getId()).getIdShort()).isEqualTo("Replaced");
        assertThat(client.upsertSubmodel(submodel("Upserted", version)).getIdShort()).isEqualTo("Upserted");

        var service = client.submodel(submodel.getId());
        service.patchSubmodel(new DefaultSubmodel.Builder().id(submodel.getId()).idShort("Patched").build());
        assertThat(client.getSubmodel(submodel.getId()).getIdShort()).isEqualTo("Patched");
        assertThat(client.getSubmodel(submodel.getId()).getSubmodelElements()).hasSize(17);
        service.patchSubmodelMetadata(new DefaultSubmodel.Builder().id(submodel.getId()).idShort("Meta").build());
        assertThat(client.getSubmodel(submodel.getId()).getSemanticId()).isNull();
        assertThat(client.getSubmodel(submodel.getId()).getSubmodelElements()).hasSize(17);
        service.patchSubmodelValue(ValueOnly.parse("{\"Count\":7}"));
        assertThat(service.getSubmodelElementValue("Count").root().toString()).isEqualTo("7");

        client.deleteSubmodel(submodel.getId());
        assertThat(client.findSubmodel(submodel.getId())).isEmpty();
        assertThatThrownBy(() -> client.deleteSubmodel(submodel.getId()))
                .isInstanceOf(SubmodelNotFoundException.class);
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void writesSubmodelElements(String basePath, ApiVersion version) {
        var client = client(basePath);
        var submodel = submodel("Elements", version);
        client.postSubmodel(submodel);
        var service = client.submodel(submodel.getId());

        assertThat(service.postSubmodelElement(property("Pressure", "1")).getIdShort()).isEqualTo("Pressure");
        assertThat(service.postSubmodelElement("Nameplate", property("Batch", "2")).getIdShort()).isEqualTo("Batch");
        service.postSubmodelElement("Readings", property(null, "9"));
        assertThat(((SubmodelElementList) service.getSubmodelElement("Readings")).getValue()).hasSize(3);
        assertThatThrownBy(() -> service.postSubmodelElement(property("Pressure", "1")))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> service.postSubmodelElement(property("9lives", "1")))
                .isInstanceOf(BadRequestException.class);

        service.putSubmodelElement("Nameplate.Batch", property("Batch", "3"));
        assertThat(((Property) service.getSubmodelElement("Nameplate.Batch")).getValue()).isEqualTo("3");
        service.patchSubmodelElementValue("Pressure", ValueOnly.parse("5"));
        service.patchSubmodelElement("Pressure", new DefaultProperty.Builder().category("PARAMETER").build());
        service.patchSubmodelElementMetadata("Pressure", new DefaultProperty.Builder().idShort("Pressure")
                .valueType(DataTypeDefXsd.INT).category("VARIABLE").build());
        var pressure = (Property) service.getSubmodelElement("Pressure");
        assertThat(pressure.getValue()).isEqualTo("5");
        assertThat(pressure.getCategory()).isEqualTo("VARIABLE");

        service.deleteSubmodelElement("Nameplate.Batch");
        assertThat(service.findSubmodelElement("Nameplate.Batch")).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void uploadsAndDeletesAttachmentsOfFilesAndBlobs(String basePath, ApiVersion version) {
        var client = client(basePath);
        var submodel = submodel("Attachments", version);
        client.postSubmodel(submodel);
        var service = client.submodel(submodel.getId());

        service.putAttachment("Manual", Attachment.of("%PDF".getBytes(StandardCharsets.UTF_8), "application/pdf",
                "manual.pdf"));
        var manual = service.getAttachment("Manual");
        assertThat(manual.content()).isEqualTo("%PDF".getBytes(StandardCharsets.UTF_8));
        assertThat(manual.fileName()).contains("manual.pdf");
        service.deleteAttachment("Manual");
        assertThatThrownBy(() -> service.getAttachment("Manual"))
                .isInstanceOf(org.eclipse.slm.aas.clients.core.error.NotFoundException.class);

        service.putAttachment("Image", Attachment.of(new byte[] {9, 8}, "image/jpeg", "photo.jpg"));
        var image = (Blob) service.getSubmodelElement("Image",
                org.eclipse.slm.aas.core.modifier.Modifiers.of(org.eclipse.slm.aas.core.modifier.Modifiers.Extent
                        .WITH_BLOB_VALUE));
        assertThat(image.getValue()).containsExactly(9, 8);
        assertThat(image.getContentType()).isEqualTo("image/jpeg");
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void serializesAsXmlAndAsAasxWithTheFiles(String basePath, ApiVersion version) throws Exception {
        var client = client(basePath);
        var submodel = submodel("Packaged", version);
        client.postSubmodel(submodel);
        client.submodel(submodel.getId()).putAttachment("Manual", Attachment.of("%PDF".getBytes(
                StandardCharsets.UTF_8), "application/pdf", "manual.pdf"));

        var xml = client.generateSerialization(List.of(), List.of(submodel.getId()), false, SerializationFormat.XML);
        assertThat(xml.contentType()).startsWith("application/xml");
        assertThat(new String(xml.content(), StandardCharsets.UTF_8)).contains(submodel.getId());

        var aasx = client.generateSerialization(List.of(), List.of(submodel.getId()), false,
                SerializationFormat.AASX);
        assertThat(aasx.contentType()).startsWith(SerializationFormat.AASX.mediaType(version));
        var names = new HashSet<String>();
        try (var zip = new ZipInputStream(new ByteArrayInputStream(aasx.content()))) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                names.add(entry.getName());
            }
        }
        assertThat(names).contains("docs/manual.pdf", "aasx/xml/content.xml");
    }
}
