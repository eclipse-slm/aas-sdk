package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.slm.aas.server.core.error.BadRequestException;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Parses a raw query string ({@code application/x-www-form-urlencoded} rules) into decoded, repeated values. */
public final class QueryParameters {

    private QueryParameters() {
    }

    /**
     * @throws BadRequestException for malformed percent escapes
     */
    public static Map<String, List<String>> parse(String rawQuery) {
        var result = new LinkedHashMap<String, List<String>>();
        if (rawQuery == null || rawQuery.isEmpty()) {
            return result;
        }
        for (var pair : rawQuery.split("&")) {
            if (pair.isEmpty()) {
                continue;
            }
            var eq = pair.indexOf('=');
            var name = decode(eq < 0 ? pair : pair.substring(0, eq));
            var value = eq < 0 ? "" : decode(pair.substring(eq + 1));
            result.computeIfAbsent(name, n -> new ArrayList<>()).add(value);
        }
        result.replaceAll((name, values) -> Collections.unmodifiableList(values));
        return Collections.unmodifiableMap(result);
    }

    private static String decode(String raw) {
        try {
            return URLDecoder.decode(raw, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Malformed query string near '" + raw + "'", e);
        }
    }
}
