package org.eclipse.slm.aas.core.id;

import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSpecificAssetId;
import org.eclipse.slm.aas.core.json.AasJson;
import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IdEncoderTest {

    @Test
    void encodesBase64UrlWithoutPadding() {
        assertThat(IdEncoder.encode("urn:x:1")).isEqualTo("dXJuOng6MQ");
        assertThat(IdEncoder.encode("sm-1")).isEqualTo("c20tMQ");
    }

    @Test
    void usesUrlAlphabet() {
        assertThat(IdEncoder.encode("~~~")).isEqualTo("fn5-");
        assertThat(IdEncoder.encode("???")).isEqualTo("Pz8_");
    }

    @Test
    void encodesUtf8() {
        assertThat(IdEncoder.encode("https://example.com/ids/sm/1234?x=ä"))
                .isEqualTo("aHR0cHM6Ly9leGFtcGxlLmNvbS9pZHMvc20vMTIzND94PcOk");
    }

    @Test
    void decodesWithAndWithoutPadding() {
        assertThat(IdEncoder.decode("dXJuOng6MQ")).isEqualTo("urn:x:1");
        assertThat(IdEncoder.decode("dXJuOng6MQ==")).isEqualTo("urn:x:1");
    }

    @Test
    void rejectsNull() {
        assertThatThrownBy(() -> IdEncoder.encode(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void rejectsEmptyAndBlank() {
        assertThatThrownBy(() -> IdEncoder.encode("")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must not be empty");
        assertThatThrownBy(() -> IdEncoder.encode("  ")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must not be empty");
    }

    @Test
    void decodeReportsOffendingInput() {
        assertThatThrownBy(() -> IdEncoder.decode("a*b"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("a*b")
                .hasCauseInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void encodesSpecificAssetIdAsBase64UrlJson() {
        var assetId = new DefaultSpecificAssetId.Builder().name("serial").value("sn-1").build();

        // Base64URL of {"name":"serial","value":"sn-1"} without padding
        assertThat(IdEncoder.encodeSpecificAssetId(assetId)).isEqualTo("eyJuYW1lIjoic2VyaWFsIiwidmFsdWUiOiJzbi0xIn0");
    }

    @Test
    void encodesExternalSubjectIdOfSpecificAssetId() throws Exception {
        var assetId = new DefaultSpecificAssetId.Builder()
                .name("serial")
                .value("sn-1")
                .externalSubjectId(new DefaultReference.Builder()
                        .type(ReferenceTypes.EXTERNAL_REFERENCE)
                        .keys(new DefaultKey.Builder().type(KeyTypes.GLOBAL_REFERENCE).value("urn:ext").build())
                        .build())
                .build();

        var encoded = IdEncoder.encodeSpecificAssetId(assetId);

        assertThat(encoded).doesNotContain("=", "+", "/");
        var json = AasJson.mapper().readTree(Base64.getUrlDecoder().decode(encoded));
        assertThat(json.get("name").asString()).isEqualTo("serial");
        assertThat(json.get("value").asString()).isEqualTo("sn-1");
        assertThat(json.at("/externalSubjectId/type").asString()).isEqualTo("ExternalReference");
        assertThat(json.at("/externalSubjectId/keys/0/value").asString()).isEqualTo("urn:ext");
    }

    @Test
    void rejectsSpecificAssetIdWithoutNameOrValue() {
        assertThatThrownBy(() -> IdEncoder.encodeSpecificAssetId(null))
                .isInstanceOf(NullPointerException.class).hasMessage("specificAssetId");
        assertThatThrownBy(() -> IdEncoder.encodeSpecificAssetId(new DefaultSpecificAssetId.Builder().value("v").build()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("name");
        assertThatThrownBy(() -> IdEncoder.encodeSpecificAssetId(
                new DefaultSpecificAssetId.Builder().name("n").value(" ").build()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("value");
    }

    @Test
    void encodesReferenceAsBase64UrlJson() throws Exception {
        var reference = new DefaultReference.Builder()
                .type(ReferenceTypes.EXTERNAL_REFERENCE)
                .keys(new DefaultKey.Builder().type(KeyTypes.GLOBAL_REFERENCE).value("0173-1#02-AAA123#001").build())
                .build();

        var encoded = IdEncoder.encodeReference(reference);

        assertThat(encoded).doesNotContain("=", "+", "/");
        var json = AasJson.mapper().readTree(Base64.getUrlDecoder().decode(encoded));
        assertThat(json.get("type").asString()).isEqualTo("ExternalReference");
        assertThat(json.at("/keys/0/type").asString()).isEqualTo("GlobalReference");
        assertThat(json.at("/keys/0/value").asString()).isEqualTo("0173-1#02-AAA123#001");
    }

    @Test
    void rejectsReferenceWithoutTypeOrKeys() {
        assertThatThrownBy(() -> IdEncoder.encodeReference(null))
                .isInstanceOf(NullPointerException.class).hasMessage("reference");
        assertThatThrownBy(() -> IdEncoder.encodeReference(new DefaultReference.Builder().type(null)
                .keys(new DefaultKey.Builder().type(KeyTypes.GLOBAL_REFERENCE).value("x").build()).build()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("type");
        assertThatThrownBy(() -> IdEncoder.encodeReference(
                new DefaultReference.Builder().type(ReferenceTypes.EXTERNAL_REFERENCE).build()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("key");
    }

    @Test
    void decodeStrictRejectsInvalidUtf8WhileDecodeReplacesIt() {
        var invalid = Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[] {'a', (byte) 0xC3, (byte) 0x28});

        assertThat(IdEncoder.decode(invalid)).contains("\uFFFD");
        assertThatThrownBy(() -> IdEncoder.decodeStrict(invalid)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("UTF-8");
        assertThat(IdEncoder.decodeStrict(IdEncoder.encode("urn:x:\u00fc\u20ac"))).isEqualTo("urn:x:\u00fc\u20ac");
        assertThatThrownBy(() -> IdEncoder.decodeStrict("not+base64")).isInstanceOf(IllegalArgumentException.class);
    }
}
