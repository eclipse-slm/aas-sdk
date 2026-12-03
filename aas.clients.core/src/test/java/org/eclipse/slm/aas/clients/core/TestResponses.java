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

    public static Response response(int status, Map<String, String> headers, String body) {
        Map<String, Collection<String>> headerMap = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        headers.forEach((k, v) -> headerMap.put(k, List.of(v)));
        var builder = Response.builder()
                .status(status)
                .reason("test")
                .headers(headerMap)
                .request(Request.create(Request.HttpMethod.GET, "http://localhost/test", Map.of(), null,
                        StandardCharsets.UTF_8, null));
        if (body != null) {
            builder.body(body, StandardCharsets.UTF_8);
        }
        return builder.build();
    }
}
