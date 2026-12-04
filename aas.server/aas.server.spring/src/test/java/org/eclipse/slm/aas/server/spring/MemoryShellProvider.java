package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.slm.aas.core.attachment.Attachment;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.provider.PutResult;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.ShellFilter;
import org.eclipse.slm.aas.server.core.provider.ThumbnailProvider;
import org.eclipse.slm.aas.server.core.provider.WritableShellProvider;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentSkipListMap;

/**
 * A shell repository in memory with writes and thumbnails, for the HTTP tests of the writes; handles every id.
 * Seeded with {@link #WRITABLE_SHELL_ID}, which references the two seeded submodels of
 * {@link MemorySubmodelProvider} and is the shell of the AAS Service form of the writable endpoints.
 */
public class MemoryShellProvider implements WritableShellProvider, ThumbnailProvider {

    public static final String WRITABLE_SHELL_ID = "urn:aas-sdk:test:aas:writable";

    private final Map<String, AssetAdministrationShell> shells = new ConcurrentSkipListMap<>();
    private final Map<String, Attachment> thumbnails = new ConcurrentSkipListMap<>();

    public MemoryShellProvider() {
        shells.put(WRITABLE_SHELL_ID, FixtureShellProvider.shell(WRITABLE_SHELL_ID, "WritableShell",
                MemorySubmodelProvider.WRITABLE_ID, MemorySubmodelProvider.OPERATIONS_ID));
    }

    @Override
    public boolean handles(String shellId) {
        return true;
    }

    @Override
    public Optional<AssetAdministrationShell> getShell(String shellId, RequestContext ctx) {
        return Optional.ofNullable(shells.get(shellId));
    }

    @Override
    public Page<AssetAdministrationShell> listShells(ShellFilter filter, PageRequest page, RequestContext ctx) {
        return new Page<>(List.copyOf(shells.values()), Optional.empty());
    }

    @Override
    public PutResult putShell(String shellId, AssetAdministrationShell shell, RequestContext ctx) {
        return shells.put(shellId, shell) == null ? PutResult.CREATED : PutResult.REPLACED;
    }

    @Override
    public boolean deleteShell(String shellId, RequestContext ctx) {
        thumbnails.remove(shellId);
        return shells.remove(shellId) != null;
    }

    @Override
    public Optional<Attachment> getThumbnail(String shellId, RequestContext ctx) {
        return Optional.ofNullable(thumbnails.get(shellId));
    }

    @Override
    public void putThumbnail(String shellId, Attachment thumbnail, RequestContext ctx) {
        thumbnails.put(shellId, thumbnail);
    }

    @Override
    public boolean deleteThumbnail(String shellId, RequestContext ctx) {
        return thumbnails.remove(shellId) != null;
    }
}
