package org.eclipse.slm.aas.clients.core.profile;

/**
 * What to do when profile detection via GET /description yields no usable profile, i.e. no known profile
 * (of the configured API version, if any) is reported or the request itself fails.
 */
public enum DetectionFallback {
    /** Log a warning and allow every operation (the server decides). */
    ALLOW_ALL_WITH_WARNING,
    /** Throw {@link ProfileDetectionException} when the client is built. */
    FAIL
}
