package org.eclipse.slm.aas.server.core.handler;

import org.eclipse.slm.aas.core.attachment.Attachment;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.testing.MemoryProviders;
import org.eclipse.slm.aas.server.core.testing.TestShells;
import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;

class SerializationFormatsTest {

    private static final String ROBOT_ID = "urn:test:aas:1";

    private static AasEndpointHandler handler(ApiVersion version) {
        var shell = TestShells.shellWithThumbnail(ROBOT_ID, "Robot");
        shell.getAssetInformation().getDefaultThumbnail().setPath("/aasx/thumbnail.png");
        var shells = new MemoryProviders.Shells("urn:test:aas:", shell);
        shells.thumbnails.put(ROBOT_ID, Attachment.of(new byte[] {7, 7}, "image/png", "robot.png"));
        var submodels = new MemoryProviders.Attachments("urn:test:sm:", TestSubmodels.attachments());
        submodels.files.put("urn:test:sm:attachments/" + IdShortPath.parse("Manual"),
                Attachment.of("%PDF".getBytes(StandardCharsets.UTF_8), "application/pdf", "manual.pdf"));
        return AasEndpointHandler.of(AasEndpoint.builder("/api").apiVersion(version).shells(shells)
                .submodels(submodels).build());
    }

    private static AasResponse serialization(AasEndpointHandler handler, String accept) {
        return handler.handle(AasRequest.of("GET", "/api/serialization?aasIds=" + IdEncoder.encode(ROBOT_ID)
                + "&submodelIds=" + IdEncoder.encode("urn:test:sm:attachments")).withHeader("Accept", accept));
    }

    private static Map<String, byte[]> entries(byte[] zip) throws IOException {
        var entries = new HashMap<String, byte[]>();
        try (var in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (var entry = in.getNextEntry(); entry != null; entry = in.getNextEntry()) {
                entries.put(entry.getName(), in.readAllBytes());
            }
        }
        return entries;
    }

    @Test
    void writesTheEnvironmentAsXml() {
        var response = serialization(handler(ApiVersion.V3_2), "application/xml");
        assertThat(response.status()).isEqualTo(200);
        assertThat(response.header(AasResponse.CONTENT_TYPE)).contains("application/xml");
        var xml = new String(response.bodyBytes(), StandardCharsets.UTF_8);
        assertThat(xml).contains("<aas:environment").contains("<aas:idShort>Robot</aas:idShort>")
                .contains("urn:test:sm:attachments");
    }

    @Test
    void packsTheEnvironmentWithFilesAndThumbnailsAsAasx() throws IOException {
        var v32 = serialization(handler(ApiVersion.V3_2), "application/aas+zip");
        assertThat(v32.status()).isEqualTo(200);
        assertThat(v32.header(AasResponse.CONTENT_TYPE)).contains("application/aas+zip");
        assertThat(v32.header("Content-Disposition")).hasValueSatisfying(v -> assertThat(v)
                .contains("environment.aasx"));
        var entries = entries(v32.bodyBytes());
        assertThat(entries).hasEntrySatisfying("docs/manual.pdf", content -> assertThat(content)
                .isEqualTo("%PDF".getBytes(StandardCharsets.UTF_8)));
        assertThat(entries).hasEntrySatisfying("aasx/thumbnail.png", content -> assertThat(content)
                .containsExactly(7, 7));
        assertThat(entries.keySet()).anyMatch(name -> name.endsWith(".xml") && name.startsWith("aasx/"));

        var v30 = serialization(handler(ApiVersion.V3_0), "application/asset-administration-shell-package+xml");
        assertThat(v30.status()).isEqualTo(200);
        assertThat(v30.header(AasResponse.CONTENT_TYPE))
                .contains("application/asset-administration-shell-package+xml");
    }

    @Test
    void negotiatesByQualityValuesAndRefusesRangesWithQZero() {
        var handler = handler(ApiVersion.V3_2);
        assertThat(serialization(handler, "text/plain, application/xml;q=0.5, application/json").header(
                AasResponse.CONTENT_TYPE)).contains("application/json");
        assertThat(serialization(handler, "application/json;q=0.4, application/xml;q=0.9").header(
                AasResponse.CONTENT_TYPE)).contains("application/xml");
        // equal quality: the first range wins
        assertThat(serialization(handler, "application/xml, application/json").header(AasResponse.CONTENT_TYPE))
                .contains("application/xml");
        assertThat(serialization(handler, "*/*").header(AasResponse.CONTENT_TYPE)).contains("application/json");
        // q=0 refuses a type, also against a wildcard that would otherwise allow it
        assertThat(serialization(handler, "application/json;q=0, */*").header(AasResponse.CONTENT_TYPE))
                .contains("application/xml");
        assertThat(serialization(handler, "application/json; q=0").status()).isEqualTo(501);
        assertThat(serialization(handler, "*/*;q=0").status()).isEqualTo(501);
        assertThat(serialization(handler, "text/plain").status()).isEqualTo(501);
        assertThat(serialization(handler, "application/aas+zip;q=0.8, */*;q=0.1").header(AasResponse.CONTENT_TYPE))
                .contains("application/aas+zip");
    }

    @Test
    void packsFilesWithoutModelContentTypeAndSkipsAttachmentsThatFail() throws IOException {
        var shell = TestShells.shellWithThumbnail(ROBOT_ID, "Robot");
        shell.getAssetInformation().getDefaultThumbnail().setPath("/aasx/thumbnail.png");
        shell.getAssetInformation().getDefaultThumbnail().setContentType(null);
        var shells = new MemoryProviders.Shells("urn:test:aas:", shell);
        shells.thumbnails.put(ROBOT_ID, Attachment.of(new byte[] {7, 7}, "image/png", "robot.png"));
        var submodel = TestSubmodels.attachments();
        submodel.getSubmodelElements().add(new org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultFile.Builder()
                .idShort("Spec").value("/docs/spec.txt").build());
        submodel.getSubmodelElements().add(new org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultFile.Builder()
                .idShort("Broken").contentType("text/plain").value("/docs/broken.txt").build());
        var submodels = new MemoryProviders.Attachments("urn:test:sm:", submodel) {
            @Override
            public java.util.Optional<Attachment> getAttachment(String submodelId, IdShortPath path,
                    org.eclipse.digitaltwin.aas4j.v3.model.File file,
                    org.eclipse.slm.aas.server.core.provider.RequestContext ctx) {
                if (path.toString().equals("Broken")) {
                    throw new IllegalStateException("storage unavailable");
                }
                return super.getAttachment(submodelId, path, file, ctx);
            }
        };
        submodels.files.put("urn:test:sm:attachments/Manual",
                Attachment.of("%PDF".getBytes(StandardCharsets.UTF_8), "application/pdf", "manual.pdf"));
        submodels.files.put("urn:test:sm:attachments/Spec",
                Attachment.of("spec".getBytes(StandardCharsets.UTF_8), "text/plain", "spec.txt"));
        var handler = AasEndpointHandler.of(AasEndpoint.builder("/api").shells(shells).submodels(submodels).build());

        var response = serialization(handler, "application/aas+zip");
        assertThat(response.status()).isEqualTo(200);
        var entries = entries(response.bodyBytes());
        assertThat(entries).containsKeys("docs/manual.pdf", "docs/spec.txt", "aasx/thumbnail.png")
                .doesNotContainKey("docs/broken.txt");
        // the provider's objects stay unchanged
        assertThat(shell.getAssetInformation().getDefaultThumbnail().getContentType()).isNull();
        assertThat(((org.eclipse.digitaltwin.aas4j.v3.model.File) IdShortPath.parse("Spec")
                .find(submodels.store.get("urn:test:sm:attachments")).orElseThrow()).getContentType()).isNull();
    }
}
