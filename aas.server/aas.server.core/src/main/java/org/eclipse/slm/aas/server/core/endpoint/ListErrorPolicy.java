package org.eclipse.slm.aas.server.core.endpoint;

/** What a list endpoint does when one of several providers fails. */
public enum ListErrorPolicy {
    /** The whole list fails with the provider's error (default). */
    FAIL,
    /** The failing provider is left out of the list and a warning is logged. */
    SKIP_AND_LOG
}
