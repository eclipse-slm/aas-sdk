package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.Blob;
import org.eclipse.digitaltwin.aas4j.v3.model.File;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.core.attachment.Attachment;
import org.eclipse.slm.aas.server.core.error.MethodNotAllowedException;
import org.eclipse.slm.aas.server.core.error.NotFoundException;
import org.eclipse.slm.aas.server.core.error.NotImplementedException;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.internal.json.AasServerJson;
import org.eclipse.slm.aas.server.core.internal.model.IdShortRules;
import org.eclipse.slm.aas.server.core.internal.routing.Route;
import org.eclipse.slm.aas.server.core.internal.routing.SubmodelResolver;
import org.eclipse.slm.aas.server.core.provider.AttachmentProvider;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.RequestContext;

import java.util.List;

/**
 * {@code PUT} ({@code multipart/form-data}) and {@code DELETE} of {@code …/submodel-elements/{idShortPath}/attachment}.
 * A {@code File} goes to the {@link AttachmentProvider} of its submodel; a {@code Blob} carries its content itself,
 * so the SDK sets (or clears) its {@code value} and {@code contentType} and writes the element with
 * {@link org.eclipse.slm.aas.server.core.provider.WritableSubmodelProvider#putSubmodelElement}. Any other element is
 * 405. Answers: {@code PUT} 204, {@code DELETE} 200 (the status all versions define for {@code DeleteFileByPath}).
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class AttachmentWrites {

    private final SubmodelResolver resolver;
    private final SubmodelWrites submodelWrites;

    public AttachmentWrites(SubmodelResolver resolver, SubmodelWrites submodelWrites) {
        this.resolver = resolver;
        this.submodelWrites = submodelWrites;
    }

    public AasResponse write(Route route, String method, AasRequest request, RequestContext ctx) {
        var id = route.submodelId();
        var path = IdShortRules.strictPath(route.idShortPath());
        var provider = resolver.providerFor(id).orElseThrow(() -> SubmodelWrites.submodelNotFound(id));
        var element = provider.getSubmodelElement(id, path, ctx)
                .orElseThrow(() -> SubmodelWrites.elementNotFound(id, path));
        var put = method.equals("PUT");
        switch (element) {
            case Blob blob -> {
                var writable = submodelWrites.writable(id);
                var copy = (Blob) AasServerJson.shared().copy(blob, SubmodelElement.class);
                if (put) {
                    var attachment = RequestBodies.file(request);
                    copy.setValue(attachment.content());
                    copy.setContentType(attachment.contentType());
                } else {
                    if (blob.getValue() == null || blob.getValue().length == 0) {
                        throw new NotFoundException("Blob '" + path + "' of submodel '" + id + "' has no content");
                    }
                    copy.setValue(null);
                }
                writable.putSubmodelElement(id, path, copy, ctx);
            }
            case File file -> {
                if (!(provider instanceof AttachmentProvider attachments)) {
                    throw new NotImplementedException("The provider of submodel '" + id + "' does not implement"
                            + " AttachmentProvider: the content of the File element '" + path + "' is read-only");
                }
                if (put) {
                    Attachment attachment = RequestBodies.file(request);
                    attachments.putAttachment(id, path, file, attachment, ctx);
                } else if (!attachments.deleteAttachment(id, path, file, ctx)) {
                    throw new NotFoundException("File '" + path + "' of submodel '" + id + "' has no content");
                }
            }
            default -> throw notFileOrBlob(path);
        }
        return put ? AasResponse.builder(204).build() : AttachmentResponses.deleted();
    }

    private static MethodNotAllowedException notFileOrBlob(IdShortPath path) {
        return MethodNotAllowedException.withMessage("Submodel element '" + path + "' is neither a File nor a Blob:"
                + " only those have an attachment", List.of());
    }
}
