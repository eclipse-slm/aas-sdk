package org.eclipse.slm.aas.server.remote;

/**
 * The outcome of a synchronization with the registries: how many shells were registered (or unregistered) and how
 * many failed (each failure is logged). Immutable.
 */
public final class SyncResult {

    private final int succeeded;
    private final int failed;

    public SyncResult(int succeeded, int failed) {
        if (succeeded < 0 || failed < 0) {
            throw new IllegalArgumentException("Counts must not be negative: " + succeeded + ", " + failed);
        }
        this.succeeded = succeeded;
        this.failed = failed;
    }

    /** The shells registered or unregistered. */
    public int succeeded() {
        return succeeded;
    }

    /** The shells whose registration or unregistration failed. */
    public int failed() {
        return failed;
    }

    /** Whether nothing failed. */
    public boolean isComplete() {
        return failed == 0;
    }

    /** The sum of this and {@code other}. */
    public SyncResult plus(SyncResult other) {
        return new SyncResult(succeeded + other.succeeded, failed + other.failed);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof SyncResult other && succeeded == other.succeeded && failed == other.failed;
    }

    @Override
    public int hashCode() {
        return 31 * succeeded + failed;
    }

    @Override
    public String toString() {
        return "SyncResult[succeeded=" + succeeded + ", failed=" + failed + "]";
    }
}
