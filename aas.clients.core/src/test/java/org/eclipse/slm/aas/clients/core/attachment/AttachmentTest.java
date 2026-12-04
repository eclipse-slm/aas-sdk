package org.eclipse.slm.aas.clients.core.attachment;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AttachmentTest {

    @Test
    void copiesContentAndKeepsMetadata() {
        var bytes = "hello".getBytes(StandardCharsets.UTF_8);
        var attachment = Attachment.of(bytes, "text/plain", "hello.txt");
        bytes[0] = 'X';

        assertThat(attachment.content()).asString(StandardCharsets.UTF_8).isEqualTo("hello");
        attachment.content()[0] = 'Y';
        assertThat(attachment.content()).asString(StandardCharsets.UTF_8).isEqualTo("hello");
        assertThat(attachment.size()).isEqualTo(5);
        assertThat(attachment.contentType()).isEqualTo("text/plain");
        assertThat(attachment.fileName()).contains("hello.txt");
    }

    @Test
    void defaultsContentTypeAndDropsBlankFileName() {
        var attachment = Attachment.of(new byte[0], " ", "");

        assertThat(attachment.contentType()).isEqualTo(Attachment.DEFAULT_CONTENT_TYPE);
        assertThat(attachment.fileName()).isEmpty();
        assertThat(Attachment.of(new byte[0], null, null).contentType()).isEqualTo("application/octet-stream");
    }

    @Test
    void readsAndClosesStreams() throws IOException {
        var closed = new AtomicBoolean();
        InputStream in = new ByteArrayInputStream(new byte[] {1, 2, 3}) {
            @Override
            public void close() throws IOException {
                closed.set(true);
                super.close();
            }
        };

        var attachment = Attachment.of(in, "application/octet-stream", "b.bin");

        assertThat(closed).isTrue();
        assertThat(attachment.content()).containsExactly(1, 2, 3);
        try (var again = attachment.inputStream()) {
            assertThat(again.readAllBytes()).containsExactly(1, 2, 3);
        }
    }

    @Test
    void wrapsReadErrors() {
        InputStream broken = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("boom");
            }
        };

        assertThatThrownBy(() -> Attachment.of(broken, null, null))
                .isInstanceOf(UncheckedIOException.class)
                .hasRootCauseMessage("boom");
    }

    @Test
    void equalityUsesContent() {
        var a = Attachment.of(new byte[] {1}, "image/png", "a.png");

        assertThat(a).isEqualTo(Attachment.of(new byte[] {1}, "image/png", "a.png"))
                .hasSameHashCodeAs(Attachment.of(new byte[] {1}, "image/png", "a.png"))
                .isNotEqualTo(Attachment.of(new byte[] {2}, "image/png", "a.png"))
                .isNotEqualTo(Attachment.of(new byte[] {1}, "image/png", null));
        assertThat(a.toString()).isEqualTo("Attachment{image/png, 1 bytes, fileName=a.png}");
        assertThatThrownBy(() -> Attachment.of((byte[]) null, null, null)).isInstanceOf(NullPointerException.class);
    }
}
