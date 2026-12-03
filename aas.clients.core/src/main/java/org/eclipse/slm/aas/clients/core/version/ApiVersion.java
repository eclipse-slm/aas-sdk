package org.eclipse.slm.aas.clients.core.version;

import java.util.Arrays;
import java.util.Optional;

/**
 * Versions of the AAS Part 2 HTTP/REST API supported by the clients.
 * Constants are declared in ascending order; {@link #latest()} relies on that.
 */
public enum ApiVersion {

    V3_0(3, 0),
    V3_1(3, 1),
    V3_2(3, 2);

    private final int major;
    private final int minor;

    ApiVersion(int major, int minor) {
        this.major = major;
        this.minor = minor;
    }

    public int major() {
        return major;
    }

    public int minor() {
        return minor;
    }

    public boolean isAtLeast(ApiVersion other) {
        return this.compareTo(other) >= 0;
    }

    public static ApiVersion latest() {
        var all = values();
        return all[all.length - 1];
    }

    public static Optional<ApiVersion> of(int major, int minor) {
        return Arrays.stream(values())
                .filter(v -> v.major == major && v.minor == minor)
                .findFirst();
    }

    @Override
    public String toString() {
        return "V" + major + "." + minor;
    }
}
