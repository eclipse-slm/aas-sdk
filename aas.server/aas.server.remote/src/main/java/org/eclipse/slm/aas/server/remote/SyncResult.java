package org.eclipse.slm.aas.server.remote;

/**
 * The outcome of a synchronization with the registries: how many shells (or submodels) were registered or
 * unregistered, how many failed in a way a retry may cure (registry unavailable, 5xx, 401, 404, 409, 429, provider
 * failures), and how many the registry rejected permanently (other 4xx, e.g. 400 for a descriptor it does not
 * accept). Each failure is logged. Immutable.
 */
public final class SyncResult {

    private final int succeeded;
    private final int failed;
    private final int rejected;

    /** A result without permanent rejections. */
    public SyncResult(int succeeded, int failed) {
        this(succeeded, failed, 0);
    }

    public SyncResult(int succeeded, int failed, int rejected) {
        if (succeeded < 0 || failed < 0 || rejected < 0) {
            throw new IllegalArgumentException("Counts must not be negative: " + succeeded + ", " + failed + ", "
                    + rejected);
        }
        this.succeeded = succeeded;
        this.failed = failed;
        this.rejected = rejected;
    }

    /** The shells (or submodels) registered or unregistered. */
    public int succeeded() {
        return succeeded;
    }

    /** The registrations that failed and may succeed when retried. */
    public int failed() {
        return failed;
    }

    /** The registrations the registry rejected permanently; retrying does not help. */
    public int rejected() {
        return rejected;
    }

    /** Whether nothing failed that a retry may cure; permanent {@link #rejected() rejections} do not count. */
    public boolean isComplete() {
        return failed == 0;
    }

    /** The sum of this and {@code other}. */
    public SyncResult plus(SyncResult other) {
        return new SyncResult(succeeded + other.succeeded, failed + other.failed, rejected + other.rejected);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof SyncResult other && succeeded == other.succeeded && failed == other.failed
                && rejected == other.rejected;
    }

    @Override
    public int hashCode() {
        return 31 * (31 * succeeded + failed) + rejected;
    }

    @Override
    public String toString() {
        return "SyncResult[succeeded=" + succeeded + ", failed=" + failed + ", rejected=" + rejected + "]";
    }
}
