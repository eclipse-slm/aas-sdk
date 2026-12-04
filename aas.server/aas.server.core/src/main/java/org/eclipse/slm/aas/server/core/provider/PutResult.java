package org.eclipse.slm.aas.server.core.provider;

/**
 * What a {@code PUT} did: created the resource or replaced an existing one. The SDK answers {@link #CREATED} with
 * {@code 201 Created}, a {@code Location} header and the written resource (V3.1 and later; V3.0 defines no 201 for
 * {@code PUT}, so a V3.0 endpoint answers 204), and {@link #REPLACED} with {@code 204 No Content}. A provider that
 * does not create resources on {@code PUT} throws {@code NotFoundException} for an unknown id instead.
 */
public enum PutResult {
    /** The resource did not exist and was created. */
    CREATED,
    /** An existing resource was replaced. */
    REPLACED
}
