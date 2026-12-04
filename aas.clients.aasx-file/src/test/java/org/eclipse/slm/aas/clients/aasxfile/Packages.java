package org.eclipse.slm.aas.clients.aasxfile;

import org.eclipse.slm.aas.clients.core.attachment.Attachment;

import java.nio.charset.StandardCharsets;
import java.util.Random;

/** Test fixtures: package ids, package bytes and the JSON a server sends for package descriptions. */
final class Packages {

    static final String PACKAGE_ID = "pkg-1";
    /** Base64URL of {@link #PACKAGE_ID}, without padding. */
    static final String PACKAGE_ID_B64 = "cGtnLTE";
    static final String AAS_ID = "urn:x:aas:1";
    /** Base64URL of {@link #AAS_ID}, without padding. */
    static final String AAS_ID_B64 = "dXJuOng6YWFzOjE";
    static final String AAS_ID_2 = "urn:x:aas:2";
    /** Base64URL of {@link #AAS_ID_2}, without padding. */
    static final String AAS_ID_2_B64 = "dXJuOng6YWFzOjI";
    /** The first bytes of every AASX (ZIP) package. */
    static final byte[] ZIP_BYTES = {'P', 'K', 3, 4, 20, 0};

    private Packages() {
    }

    static Attachment aasx(String fileName) {
        return Attachment.of(ZIP_BYTES, null, fileName);
    }

    /** Pseudo-random bytes, larger than every buffer on the way (Feign buffers bodies up to 8 KiB). */
    static byte[] largePackage() {
        var bytes = new byte[512 * 1024];
        new Random(7).nextBytes(bytes);
        return bytes;
    }

    static String description(String packageId, String... aasIds) {
        var ids = new StringBuilder();
        for (var aasId : aasIds) {
            ids.append(ids.isEmpty() ? "" : ",").append('"').append(aasId).append('"');
        }
        return "{\"packageId\":\"" + packageId + "\",\"aasIds\":[" + ids + "]}";
    }

    static String page(String cursor, String... items) {
        var metadata = cursor == null ? "{}" : "{\"cursor\":\"" + cursor + "\"}";
        return "{\"paging_metadata\":" + metadata + ",\"result\":[" + String.join(",", items) + "]}";
    }

    static String utf8(byte[] bytes) {
        return new String(bytes, StandardCharsets.UTF_8);
    }
}
