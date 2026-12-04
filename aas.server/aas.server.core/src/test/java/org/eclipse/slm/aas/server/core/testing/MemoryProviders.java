package org.eclipse.slm.aas.server.core.testing;

import org.eclipse.digitaltwin.aas4j.v3.model.File;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.slm.aas.core.attachment.Attachment;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.provider.AttachmentProvider;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.PutResult;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.SubmodelFilter;
import org.eclipse.slm.aas.server.core.provider.WritableSubmodelProvider;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentSkipListMap;

/** Writable in-memory providers for the core tests of the optional capabilities. */
public final class MemoryProviders {

    private MemoryProviders() {
    }

    /**
     * A writable submodel provider for the ids that start with {@code prefix}; implements only the abstract write
     * methods, so element writes use the read-modify-write defaults.
     */
    public static class Submodels implements WritableSubmodelProvider {

        private final String prefix;
        public final Map<String, Submodel> store = new ConcurrentSkipListMap<>();

        public Submodels(String prefix, Submodel... submodels) {
            this.prefix = prefix;
            for (var submodel : submodels) {
                store.put(submodel.getId(), submodel);
            }
        }

        @Override
        public boolean handles(String submodelId) {
            return submodelId.startsWith(prefix);
        }

        @Override
        public Optional<Submodel> getSubmodel(String submodelId, RequestContext ctx) {
            return Optional.ofNullable(store.get(submodelId));
        }

        @Override
        public Page<Submodel> listSubmodels(SubmodelFilter filter, PageRequest page, RequestContext ctx) {
            return new Page<>(List.copyOf(store.values()), Optional.empty());
        }

        @Override
        public PutResult putSubmodel(String submodelId, Submodel submodel, RequestContext ctx) {
            return store.put(submodelId, submodel) == null ? PutResult.CREATED : PutResult.REPLACED;
        }

        @Override
        public boolean deleteSubmodel(String submodelId, RequestContext ctx) {
            return store.remove(submodelId) != null;
        }
    }

    /** {@link Submodels} with File contents in memory, keyed by {@code submodelId + "/" + path}. */
    public static class Attachments extends Submodels implements AttachmentProvider {

        public final Map<String, Attachment> files = new ConcurrentSkipListMap<>();

        public Attachments(String prefix, Submodel... submodels) {
            super(prefix, submodels);
        }

        @Override
        public Optional<Attachment> getAttachment(String submodelId, IdShortPath path, File file,
                                                  RequestContext ctx) {
            return Optional.ofNullable(files.get(submodelId + "/" + path));
        }

        @Override
        public void putAttachment(String submodelId, IdShortPath path, File file, Attachment attachment,
                                  RequestContext ctx) {
            files.put(submodelId + "/" + path, attachment);
        }

        @Override
        public boolean deleteAttachment(String submodelId, IdShortPath path, File file, RequestContext ctx) {
            return files.remove(submodelId + "/" + path) != null;
        }
    }
}
