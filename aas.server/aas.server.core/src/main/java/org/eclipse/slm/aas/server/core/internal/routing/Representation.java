package org.eclipse.slm.aas.server.core.internal.routing;

import java.util.Optional;

/**
 * The representation modifiers of the AAS API path: the resource itself, {@code $metadata}, {@code $value},
 * {@code $reference} or {@code $path}.
 */
public enum Representation {
    NORMAL(null),
    METADATA("$metadata"),
    VALUE("$value"),
    REFERENCE("$reference"),
    PATH("$path");

    private final String segment;

    Representation(String segment) {
        this.segment = segment;
    }

    /** The path segment, e.g. {@code $value}; {@code null} for {@link #NORMAL}. */
    public String segment() {
        return segment;
    }

    /** The representation of a path segment such as {@code $value}; empty for anything else. */
    public static Optional<Representation> ofSegment(String segment) {
        for (var representation : values()) {
            if (representation.segment != null && representation.segment.equals(segment)) {
                return Optional.of(representation);
            }
        }
        return Optional.empty();
    }
}
