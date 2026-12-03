package org.eclipse.slm.aas.clients.core.error;

import com.fasterxml.jackson.databind.ObjectMapper;
import feign.Response;
import feign.codec.ErrorDecoder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Maps non-2xx responses to the {@link AasClientException} hierarchy. */
public class AasErrorDecoder implements ErrorDecoder {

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
            default -> status >= 500
                    ? new ServerErrorException(status, method, url, messages, body)
                    : new AasClientException(status, method, url, messages, body);
        };
    }

    /** Parses an AAS {@code Result} body; returns an empty list if the body is missing or not a Result. */
    public List<Message> parseMessages(String body) {
        if (body == null || body.isBlank()) {
            return List.of();
        }
        try {
            return mapper.readValue(body, Result.class).messages();
        } catch (IOException | RuntimeException e) {
            return List.of();
        }
    }

    /** Reads the whole body as UTF-8; returns {@code null} if there is none or it cannot be read. */
    public static String readBody(Response response) {
        if (response.body() == null) {
            return null;
        }
        try (var in = response.body().asInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }
}
