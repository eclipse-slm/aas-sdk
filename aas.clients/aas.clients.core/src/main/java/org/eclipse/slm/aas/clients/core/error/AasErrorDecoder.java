package org.eclipse.slm.aas.clients.core.error;

import org.eclipse.slm.aas.core.error.Result;
import org.eclipse.slm.aas.core.error.Message;
import com.fasterxml.jackson.databind.ObjectMapper;
import feign.Response;
import feign.codec.ErrorDecoder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Maps non-2xx responses to the {@link AasClientException} hierarchy (a 3xx that was not followed is a
 * {@link RedirectException} with its {@code Location}).
 *
 * <p>The helpers {@link #parseMessages(String)} and {@link #readBody(Response)} are shared with other
 * response handling code.
 *
 * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
 */
public class AasErrorDecoder implements ErrorDecoder {

    /** Maximum number of error body bytes that are read. */
    public static final int MAX_BODY_BYTES = 1024 * 1024;
    static final String TRUNCATED_MARKER = "…[truncated]";

    private final ObjectMapper mapper;

    public AasErrorDecoder(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Exception decode(String methodKey, Response response) {
        var body = readBody(response);
        var messages = parseMessages(body);
        var request = response.request();
        var method = request != null ? request.httpMethod().name() : null;
        var url = request != null ? request.url() : null;
        var status = response.status();

        return switch (status) {
            case 400 -> new BadRequestException(status, method, url, messages, body);
            case 401 -> new UnauthorizedException(status, method, url, messages, body);
            case 403 -> new ForbiddenException(status, method, url, messages, body);
            case 404 -> new NotFoundException(status, method, url, messages, body);
            case 409 -> new ConflictException(status, method, url, messages, body);
            case 501 -> new NotImplementedException(status, method, url, messages, body);
            default -> status >= 300 && status < 400
                    ? new RedirectException(status, method, url, messages, body, location(response))
                    : status >= 500
                    ? new ServerErrorException(status, method, url, messages, body)
                    : new AasClientException(status, method, url, messages, body);
        };
    }

    private static String location(Response response) {
        if (response.headers() == null) {
            return null;
        }
        return response.headers().entrySet().stream()
                .filter(e -> e.getKey() != null && e.getKey().equalsIgnoreCase("Location"))
                .flatMap(e -> e.getValue().stream()).findFirst().orElse(null);
    }

    /**
     * Parses the messages of an error body. Accepts an AAS {@code Result} ({@code {"messages":[...]}}) and a bare
     * JSON array of messages, which BaSyx discovery (milestone-15) sends instead of a Result. Returns an empty
     * list if the body is missing or neither of the two; {@code null} entries and messages
     * without any field are skipped.
     *
     * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
     */
    public List<Message> parseMessages(String body) {
        if (body == null || body.isBlank()) {
            return List.of();
        }
        try {
            var node = mapper.readTree(body);
            if (node == null) {
                return List.of();
            }
            if (node.isArray()) {
                var messages = new ArrayList<Message>();
                for (var element : node) {
                    if (element != null && !element.isNull()) {
                        messages.add(mapper.treeToValue(element, Message.class));
                    }
                }
                return withContent(messages);
            }
            var result = mapper.treeToValue(node, Result.class);
            return result == null ? List.of() : withContent(result.messages());
        } catch (IOException | RuntimeException e) {
            return List.of();
        }
    }

    private static List<Message> withContent(List<Message> messages) {
        return messages.stream()
                .filter(m -> m != null && (m.code() != null || m.correlationId() != null || m.messageType() != null
                        || m.text() != null || m.timestamp() != null))
                .toList();
    }

    /**
     * Reads at most {@link #MAX_BODY_BYTES} of the body, decoded with the response charset (UTF-8 by default).
     * A longer body is cut and marked with {@link #TRUNCATED_MARKER}. Returns {@code null} if there is no body
     * or it cannot be read.
     *
     * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
     */
    public static String readBody(Response response) {
        if (response.body() == null) {
            return null;
        }
        var charset = response.charset() != null ? response.charset() : StandardCharsets.UTF_8;
        try (var in = response.body().asInputStream()) {
            var bytes = in.readNBytes(MAX_BODY_BYTES + 1);
            if (bytes.length > MAX_BODY_BYTES) {
                return new String(bytes, 0, MAX_BODY_BYTES, charset) + TRUNCATED_MARKER;
            }
            return new String(bytes, charset);
        } catch (IOException e) {
            return null;
        }
    }
}
