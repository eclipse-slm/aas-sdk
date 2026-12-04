package org.eclipse.slm.aas.clients.shellrepository;

import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;
import org.eclipse.slm.aas.clients.core.http.IdEncoder;

import java.time.Instant;
import java.util.List;

/**
 * Filter of {@code GET /shells/$recent-changes} (V3.2). {@code null} components and an empty {@code assetIds} list
 * are not sent. Asset ids are validated and encoded when the filter is created.
 *
 * @param assetIds    only shells with these asset ids (see {@link ShellFilter#assetIds()}); empty for all
 * @param createdFrom only shells created at or after this instant, or {@code null}
 * @param updatedFrom only shells updated at or after this instant, or {@code null}
 * @throws IllegalArgumentException if an asset id has a blank name or value
 */
public record ShellRecentChangesFilter(List<SpecificAssetId> assetIds, Instant createdFrom, Instant updatedFrom) {

    public ShellRecentChangesFilter {
        assetIds = assetIds == null ? List.of() : List.copyOf(assetIds);
        assetIds.forEach(IdEncoder::encodeSpecificAssetId);
    }

    /** No filter: all recently changed shells. */
    public static ShellRecentChangesFilter none() {
        return new ShellRecentChangesFilter(List.of(), null, null);
    }

    /** Returns a copy with the given asset ids (empty for no restriction). */
    public ShellRecentChangesFilter withAssetIds(List<SpecificAssetId> assetIds) {
        return new ShellRecentChangesFilter(assetIds, createdFrom, updatedFrom);
    }

    /** Returns a copy with the given created-from bound. */
    public ShellRecentChangesFilter withCreatedFrom(Instant createdFrom) {
        return new ShellRecentChangesFilter(assetIds, createdFrom, updatedFrom);
    }

    /** Returns a copy with the given updated-from bound. */
    public ShellRecentChangesFilter withUpdatedFrom(Instant updatedFrom) {
        return new ShellRecentChangesFilter(assetIds, createdFrom, updatedFrom);
    }
}
