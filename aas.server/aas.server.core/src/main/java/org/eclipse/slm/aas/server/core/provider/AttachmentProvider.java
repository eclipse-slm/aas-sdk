package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.File;
import org.eclipse.slm.aas.core.attachment.Attachment;

import java.util.Optional;

/**
 * The attachment capability of a {@link SubmodelProvider} for {@code File} elements: {@code GET}, {@code PUT}
 * ({@code multipart/form-data}) and {@code DELETE} of {@code …/submodel-elements/{idShortPath}/attachment}. A
 * {@code File} element holds only a path or URI; the provider knows where the content is. Without the capability,
 * these requests answer 501 for {@code File} elements of the provider's submodels.
 *
 * <p>{@code Blob} elements carry their content themselves: their attachment is read by every provider (phase 2)
 * and written through {@link WritableSubmodelProvider} (the SDK sets {@code value} and {@code contentType} of the
 * Blob and puts the element), not through this interface.
 *
 * <p>The SDK has checked that the element exists (404) and is a {@code File} (405) before it calls a method. Files
 * of this provider are also packed into {@code /serialization} AASX packages (see {@link #getAttachment}).
 */
public interface AttachmentProvider extends SubmodelProvider {

    /**
     * The content of the File element, or empty if it has none (answered with 404). Also called for every
     * {@code File} with a relative path value (e.g. {@code /aasx/files/manual.pdf}) when an AASX package is
     * generated; the content is stored under that path in the package.
     *
     * @param file the element as {@link #getSubmodelElement} returned it
     */
    Optional<Attachment> getAttachment(String submodelId, IdShortPath path, File file, RequestContext ctx);

    /**
     * Stores the content of the File element. The provider sets the element's {@code value} (the path under which
     * it serves the content) and {@code contentType} as it sees fit. {@code attachment.fileName()} is the name the
     * client sent (form field {@code fileName}, or the file part's {@code filename}). It is client input: the SDK
     * keeps only the part after the last {@code /} or {@code \}, removes control characters and drops {@code .},
     * {@code ..} and empty names (then the name is absent), but it may still contain any other character. Do not
     * use it as a path without further checks.
     */
    void putAttachment(String submodelId, IdShortPath path, File file, Attachment attachment, RequestContext ctx);

    /**
     * Removes the content of the File element (and typically clears its {@code value}).
     *
     * @return {@code false} if there was no content (answered with 404)
     */
    boolean deleteAttachment(String submodelId, IdShortPath path, File file, RequestContext ctx);
}
