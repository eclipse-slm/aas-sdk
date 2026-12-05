package org.eclipse.slm.aas.server.core.internal.handler;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.eclipse.slm.aas.core.attachment.Attachment;
import org.eclipse.slm.aas.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.FormPart;
import org.eclipse.slm.aas.server.core.internal.json.AasServerJson;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Reads request bodies: AAS JSON with the server's AAS4J mapper, ValueOnly JSON with the shared codec, and the
 * {@code multipart/form-data} of attachment and thumbnail uploads. A missing or unreadable body is a 400. The
 * {@code Content-Type} of JSON bodies is not checked, so clients that send none still work.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class RequestBodies {

    private RequestBodies() {
    }

    /** The whole body; 400 if it cannot be read. */
    public static byte[] bytes(AasRequest request) {
        try (var in = request.body().open()) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new BadRequestException("The request body could not be read", e);
        }
    }

    /**
     * An AAS model object, e.g. {@code json(request, Submodel.class, "Submodel")}.
     *
     * @throws BadRequestException if the body is empty or not valid AAS JSON of that type
     */
    public static <T> T json(AasRequest request, Class<T> type, String what) {
        return json(bytes(request), type, what);
    }

    private static <T> T json(byte[] bytes, Class<T> type, String what) {
        if (isBlank(bytes)) {
            throw new BadRequestException("The request body must contain a " + what);
        }
        try {
            var value = AasServerJson.shared().read(bytes, type);
            if (value == null) {
                throw new BadRequestException("The request body must contain a " + what + ", not null");
            }
            return value;
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("The request body is not a valid " + what + ": " + e.getMessage(), e);
        }
    }

    /**
     * The body of a {@code PATCH}: validated as an AAS model object of the type (400 as for {@link #json}), and its raw
     * JSON tree, which holds only the attributes the client sent.
     */
    public record JsonPatch<T>(T value, ObjectNode tree) {
    }

    /**
     * A {@code PATCH} body, e.g. {@code jsonPatch(request, Submodel.class, "Submodel")}: AAS4J reads it only to validate
     * it; the merge uses the raw tree, because the AAS4J object carries defaults the client did not send
     * ({@code kind}, {@code orderRelevant}, …).
     *
     * @throws BadRequestException if the body is empty, not a JSON object or not valid AAS JSON of that type
     */
    public static <T> JsonPatch<T> jsonPatch(AasRequest request, Class<T> type, String what) {
        var bytes = bytes(request);
        var value = json(bytes, type, what);
        JsonNode tree;
        try {
            tree = AasServerJson.shared().readTree(bytes);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("The request body is not a valid " + what + ": " + e.getMessage(), e);
        }
        if (!(tree instanceof ObjectNode object)) {
            throw new BadRequestException("The request body must contain a " + what + " object");
        }
        return new JsonPatch<>(value, object);
    }

    /** A ValueOnly document; 400 if empty or not valid JSON. */
    public static ValueOnly valueOnly(AasRequest request) {
        var bytes = bytes(request);
        if (isBlank(bytes)) {
            throw new BadRequestException("The request body must contain a ValueOnly value");
        }
        try {
            return ValueOnly.parse(new String(bytes, StandardCharsets.UTF_8));
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("The request body is not valid ValueOnly JSON: " + e.getMessage(), e);
        }
    }

    /**
     * The uploaded file of {@code PUT …/attachment} and {@code PUT …/thumbnail}: the part {@code file} (required),
     * named by the part {@code fileName} (V3.0, V3.1) or, without it, by the file part's {@code filename} (V3.2);
     * its content type is the file part's, {@code application/octet-stream} if none.
     *
     * @throws BadRequestException if the body is no {@code multipart/form-data} or has no {@code file} part
     */
    public static Attachment file(AasRequest request) {
        List<FormPart> parts = request.formParts().orElseGet(() ->
                MultipartForm.parse(request.header("Content-Type").stream().findFirst().orElse(null), bytes(request)));
        var file = parts.stream().filter(p -> p.name().equals("file")).findFirst()
                .orElseThrow(() -> new BadRequestException("The multipart/form-data body has no 'file' part"));
        var fileName = parts.stream().filter(p -> p.name().equals("fileName")).findFirst()
                .map(p -> new String(p.content(), StandardCharsets.UTF_8).strip())
                .filter(name -> !name.isEmpty())
                .or(file::fileName).orElse(null);
        return Attachment.of(file.content(), file.contentType().orElse(null), fileName);
    }

    private static boolean isBlank(byte[] bytes) {
        for (var b : bytes) {
            if (b != ' ' && b != '\n' && b != '\r' && b != '\t') {
                return false;
            }
        }
        return true;
    }
}
