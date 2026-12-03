package org.eclipse.slm.aas.clients.core.http;

import org.junit.jupiter.api.Test;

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
}
