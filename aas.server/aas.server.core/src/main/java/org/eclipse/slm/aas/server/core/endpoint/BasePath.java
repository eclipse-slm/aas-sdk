package org.eclipse.slm.aas.server.core.endpoint;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The base path of an endpoint, e.g. {@code /services/offerings/{offeringId}/versions}: literal segments and
 * variables that each take one whole segment. {@code ""} and {@code "/"} are the application root.
 *
 * <p><b>Internal:</b> used by {@link AasEndpoint} and the request handling; not part of the public API.
 */
public final class BasePath {

    private static final Pattern VARIABLE = Pattern.compile("\\{([A-Za-z][A-Za-z0-9_]*)}");
    private static final Pattern LITERAL = Pattern.compile("[A-Za-z0-9._~!$&'()*+,;=:@-]+");

    /** One segment: a literal or a variable name. */
    private record Segment(String literal, String variable) {
    }

    /**
     * The variables of a matched path and the number of path segments the base path consumed.
     *
     * @param variables decoded variable values in template order
     * @param consumed  number of request path segments that belong to the base path
     */
    public record Match(Map<String, String> variables, int consumed) {
    }

    private final String template;
    private final List<Segment> segments;

    private BasePath(String template, List<Segment> segments) {
        this.template = template;
        this.segments = segments;
    }

    /**
     * @throws IllegalArgumentException if the template does not start with {@code /}, ends with {@code /}, has an
     *                                  empty segment, a segment that mixes text and a variable, or a variable twice
     */
    public static BasePath parse(String template) {
        Objects.requireNonNull(template, "template");
        var normalized = template.equals("/") ? "" : template;
        if (!normalized.isEmpty() && (!normalized.startsWith("/") || normalized.endsWith("/"))) {
            throw new IllegalArgumentException("A base path starts with '/' and does not end with '/': '"
                    + template + "'");
        }
        var segments = new ArrayList<Segment>();
        var names = new ArrayList<String>();
        if (!normalized.isEmpty()) {
            for (var part : normalized.substring(1).split("/", -1)) {
                var variable = VARIABLE.matcher(part);
                if (variable.matches()) {
                    if (names.contains(variable.group(1))) {
                        throw new IllegalArgumentException("Duplicate path variable '" + variable.group(1)
                                + "' in base path '" + template + "'");
                    }
                    names.add(variable.group(1));
                    segments.add(new Segment(null, variable.group(1)));
                } else if (LITERAL.matcher(part).matches()) {
                    segments.add(new Segment(part, null));
                } else {
                    throw new IllegalArgumentException("Invalid segment '" + part + "' in base path '" + template
                            + "': use literal text or one whole {variable}");
                }
            }
        }
        return new BasePath(normalized, List.copyOf(segments));
    }

    /** The variable names in template order. */
    public List<String> variableNames() {
        return segments.stream().filter(s -> s.variable() != null).map(Segment::variable).toList();
    }

    /** Number of segments, i.e. of request path segments a match consumes. */
    public int size() {
        return segments.size();
    }

    /**
     * Matches the start of a request path.
     *
     * @param decodedSegments the decoded segments of the request path
     * @return the variables, if the path starts with this base path
     */
    public Optional<Match> match(List<String> decodedSegments) {
        if (decodedSegments.size() < segments.size()) {
            return Optional.empty();
        }
        var variables = new LinkedHashMap<String, String>();
        for (var i = 0; i < segments.size(); i++) {
            var segment = segments.get(i);
            var actual = decodedSegments.get(i);
            if (segment.literal() != null) {
                if (!segment.literal().equals(actual)) {
                    return Optional.empty();
                }
            } else {
                if (actual.isEmpty()) {
                    return Optional.empty();
                }
                variables.put(segment.variable(), actual);
            }
        }
        return Optional.of(new Match(variables, segments.size()));
    }

    /**
     * The base path with all variables replaced by their percent-encoded values.
     *
     * @throws IllegalArgumentException if a variable has no value or a blank one, so that no URL with a
     *                                  placeholder can be built
     */
    public String expand(Map<String, String> values) {
        Objects.requireNonNull(values, "values");
        var builder = new StringBuilder();
        for (var segment : segments) {
            builder.append('/');
            if (segment.literal() != null) {
                builder.append(segment.literal());
            } else {
                var value = values.get(segment.variable());
                if (value == null || value.isBlank()) {
                    throw new IllegalArgumentException("Missing value for path variable '" + segment.variable()
                            + "' of base path '" + template + "'");
                }
                builder.append(encodeSegment(value));
            }
        }
        return builder.toString();
    }

    /** Percent-encodes everything except the RFC 3986 unreserved characters. */
    static String encodeSegment(String value) {
        var builder = new StringBuilder();
        for (var b : value.getBytes(StandardCharsets.UTF_8)) {
            var c = (char) (b & 0xFF);
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '-' || c == '.' || c == '_' || c == '~') {
                builder.append(c);
            } else {
                builder.append('%').append(String.format("%02X", b & 0xFF));
            }
        }
        return builder.toString();
    }

    @Override
    public String toString() {
        return template;
    }
}
