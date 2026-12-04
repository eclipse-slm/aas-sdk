package org.eclipse.slm.aas.clients.core;

import feign.Request;
import feign.Response;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public final class TestResponses {

    private TestResponses() {
    }

    public static Response response(int status, String body) {
        return response(status, Map.of(), body);
    }

    public static Response response(int status, String body, java.nio.charset.Charset charset) {
        return response(status, Map.of(), body, charset);
    }

    public static Response response(int status, Map<String, String> headers, String body) {
        return response(status, headers, body, StandardCharsets.UTF_8);
    }

    public static Response response(int status, Map<String, String> headers, String body,
                                    java.nio.charset.Charset charset) {
        Map<String, Collection<String>> headerMap = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        headers.forEach((k, v) -> headerMap.put(k, List.of(v)));
        var builder = Response.builder()
                .status(status)
                .reason("test")
                .headers(headerMap)
                .request(Request.create(Request.HttpMethod.GET, "http://localhost/test", Map.of(), null,
                        StandardCharsets.UTF_8, null));
        if (body != null) {
            builder.body(body, charset);
        }
        return builder.build();
    }
}
