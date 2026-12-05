package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.slm.aas.core.attachment.Attachment;

import java.util.Optional;

/**
 * The thumbnail capability of a {@link ShellProvider}: {@code GET}, {@code PUT} ({@code multipart/form-data}) and
 * {@code DELETE} of {@code /shells/{aasId}/asset-information/thumbnail} and {@code /aas/asset-information/thumbnail}.
 * Without it, {@code GET} answers 404 for a shell without {@code defaultThumbnail} and 501 for one with it, and
 * {@code PUT}/{@code DELETE} answer 501. The SDK has checked that the shell exists (404) before a method is called.
 * Thumbnails are also packed into {@code /serialization} AASX packages, under the {@code defaultThumbnail} path.
 */
public interface ThumbnailProvider extends ShellProvider {

    /** The thumbnail of the shell, or empty if it has none (404). */
    Optional<Attachment> getThumbnail(String shellId, RequestContext ctx);

    /**
     * Stores the thumbnail. The provider updates the shell's {@code assetInformation.defaultThumbnail} as it sees
     * fit. {@code thumbnail.fileName()} is the name the client sent; it is client input, sanitized as described at
     * {@code AttachmentProvider.putAttachment} (last path segment, no control characters, no {@code .}/{@code ..}),
     * and must not be used as a path without further checks.
     */
    void putThumbnail(String shellId, Attachment thumbnail, RequestContext ctx);

    /**
     * Removes the thumbnail.
     *
     * @return {@code false} if the shell had none (answered with 404)
     */
    boolean deleteThumbnail(String shellId, RequestContext ctx);
}
