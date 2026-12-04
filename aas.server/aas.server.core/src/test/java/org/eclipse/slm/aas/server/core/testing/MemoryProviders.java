package org.eclipse.slm.aas.server.core.testing;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.File;
import org.eclipse.digitaltwin.aas4j.v3.model.Operation;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationRequest;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationResult;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.slm.aas.core.attachment.Attachment;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.provider.AttachmentProvider;
import org.eclipse.slm.aas.server.core.provider.ConceptDescriptionFilter;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.OperationProvider;
import org.eclipse.slm.aas.server.core.provider.PutResult;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.ShellFilter;
import org.eclipse.slm.aas.server.core.provider.ThumbnailProvider;
import org.eclipse.slm.aas.server.core.provider.WritableConceptDescriptionProvider;
import org.eclipse.slm.aas.server.core.provider.WritableShellProvider;
import org.eclipse.slm.aas.server.core.provider.SubmodelFilter;
import org.eclipse.slm.aas.server.core.provider.WritableSubmodelProvider;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.function.BiFunction;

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

    /** A writable shell provider with thumbnails for the ids that start with {@code prefix}. */
    public static class Shells implements WritableShellProvider, ThumbnailProvider {

        private final String prefix;
        public final Map<String, AssetAdministrationShell> store = new ConcurrentSkipListMap<>();
        public final Map<String, Attachment> thumbnails = new ConcurrentSkipListMap<>();

        public Shells(String prefix, AssetAdministrationShell... shells) {
            this.prefix = prefix;
            for (var shell : shells) {
                store.put(shell.getId(), shell);
            }
        }

        @Override
        public boolean handles(String shellId) {
            return shellId.startsWith(prefix);
        }

        @Override
        public Optional<AssetAdministrationShell> getShell(String shellId, RequestContext ctx) {
            return Optional.ofNullable(store.get(shellId));
        }

        @Override
        public Page<AssetAdministrationShell> listShells(ShellFilter filter, PageRequest page, RequestContext ctx) {
            return new Page<>(List.copyOf(store.values()), Optional.empty());
        }

        @Override
        public PutResult putShell(String shellId, AssetAdministrationShell shell, RequestContext ctx) {
            return store.put(shellId, shell) == null ? PutResult.CREATED : PutResult.REPLACED;
        }

        @Override
        public boolean deleteShell(String shellId, RequestContext ctx) {
            return store.remove(shellId) != null;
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

    /** A writable concept description provider for the ids that start with {@code prefix}. */
    public static class ConceptDescriptions implements WritableConceptDescriptionProvider {

        private final String prefix;
        public final Map<String, ConceptDescription> store = new ConcurrentSkipListMap<>();

        public ConceptDescriptions(String prefix, ConceptDescription... conceptDescriptions) {
            this.prefix = prefix;
            for (var conceptDescription : conceptDescriptions) {
                store.put(conceptDescription.getId(), conceptDescription);
            }
        }

        @Override
        public boolean handles(String conceptDescriptionId) {
            return conceptDescriptionId.startsWith(prefix);
        }

        @Override
        public Optional<ConceptDescription> getConceptDescription(String conceptDescriptionId, RequestContext ctx) {
            return Optional.ofNullable(store.get(conceptDescriptionId));
        }

        @Override
        public Page<ConceptDescription> listConceptDescriptions(ConceptDescriptionFilter filter, PageRequest page,
                                                                RequestContext ctx) {
            return new Page<>(List.copyOf(store.values()), Optional.empty());
        }

        @Override
        public PutResult putConceptDescription(String conceptDescriptionId, ConceptDescription conceptDescription,
                                               RequestContext ctx) {
            return store.put(conceptDescriptionId, conceptDescription) == null ? PutResult.CREATED
                    : PutResult.REPLACED;
        }

        @Override
        public boolean deleteConceptDescription(String conceptDescriptionId, RequestContext ctx) {
            return store.remove(conceptDescriptionId) != null;
        }
    }

    /** {@link Attachments} whose operations run {@code invoker} (operation, request) → result. */
    public static class Full extends Attachments implements OperationProvider {

        private final BiFunction<Operation, OperationRequest, OperationResult> invoker;

        public Full(String prefix, BiFunction<Operation, OperationRequest, OperationResult> invoker,
                    Submodel... submodels) {
            super(prefix, submodels);
            this.invoker = invoker;
        }

        @Override
        public OperationResult invokeOperation(String submodelId, IdShortPath path, Operation operation,
                                               OperationRequest request, RequestContext ctx) {
            return invoker.apply(operation, request);
        }
    }
}
