package org.eclipse.slm.aas.clients.core.modifier;

import java.util.Objects;
import java.util.Set;

/**
 * Serialization modifiers {@code level} and {@code extent} of the AAS API (IDTA-01002 Part 2). Immutable.
 *
 * <p>A modifier that is not set is not sent, so the server applies the spec defaults ({@link Level#DEEP},
 * {@link Extent#WITHOUT_BLOB_VALUE}). Each client method checks the modifiers against what the spec allows for
 * its endpoint and throws {@link IllegalArgumentException} before sending a request, e.g. {@code extent} on
 * {@code $path} or any modifier on {@code $metadata}.
 *
 * <pre>{@code
 * client.getSubmodel(Modifiers.of(Level.CORE).withExtent(Extent.WITH_BLOB_VALUE));
 * }</pre>
 *
 * @param level  the level, or {@code null} for the server default
 * @param extent the extent, or {@code null} for the server default
 */
public record Modifiers(Level level, Extent extent) {

    private static final Modifiers DEFAULTS = new Modifiers(null, null);

    /** {@code level}: whether children of elements are included. */
    public enum Level {
        /** All children, recursively (spec default). */
        DEEP("deep"),
        /** Only the element itself and its direct children. */
        CORE("core");

        private final String value;

        Level(String value) {
            this.value = value;
        }

        /** The query parameter value, e.g. {@code deep}. */
        public String value() {
            return value;
        }
    }

    /** {@code extent}: whether Blob values are included. */
    public enum Extent {
        WITH_BLOB_VALUE("withBlobValue"),
        /** Blob values are left out (spec default). */
        WITHOUT_BLOB_VALUE("withoutBlobValue");

        private final String value;

        Extent(String value) {
            this.value = value;
        }

        /** The query parameter value, e.g. {@code withBlobValue}. */
        public String value() {
            return value;
        }
    }

    /** No modifier set: nothing is sent and the server defaults apply. */
    public static Modifiers defaults() {
        return DEFAULTS;
    }

    public static Modifiers of(Level level) {
        return new Modifiers(Objects.requireNonNull(level, "level"), null);
    }

    public static Modifiers of(Extent extent) {
        return new Modifiers(null, Objects.requireNonNull(extent, "extent"));
    }

    public Modifiers withLevel(Level level) {
        return new Modifiers(level, extent);
    }

    public Modifiers withExtent(Extent extent) {
        return new Modifiers(level, extent);
    }

    /** Value of the {@code level} query parameter, or {@code null} if it is not sent. */
    public String levelParameter() {
        return level == null ? null : level.value();
    }

    /** Value of the {@code extent} query parameter, or {@code null} if it is not sent. */
    public String extentParameter() {
        return extent == null ? null : extent.value();
    }

    /**
     * Checks these modifiers against what an endpoint allows.
     *
     * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
     *
     * @param endpoint      endpoint name for the error message, e.g. {@code GET /submodel/$path}
     * @param allowedLevels the levels the endpoint accepts (empty: no {@code level} parameter)
     * @param extentAllowed whether the endpoint accepts {@code extent}
     * @return these modifiers
     * @throws IllegalArgumentException if a modifier is set that the endpoint does not accept
     */
    public Modifiers check(String endpoint, Set<Level> allowedLevels, boolean extentAllowed) {
        if (level != null && !allowedLevels.contains(level)) {
            throw new IllegalArgumentException(endpoint + " does not accept level=" + level.value()
                    + (allowedLevels.isEmpty() ? "" : "; allowed: " + allowedLevels.stream().map(Level::value).toList()));
        }
        if (extent != null && !extentAllowed) {
            throw new IllegalArgumentException(endpoint + " does not accept extent=" + extent.value());
        }
        return this;
    }
}
