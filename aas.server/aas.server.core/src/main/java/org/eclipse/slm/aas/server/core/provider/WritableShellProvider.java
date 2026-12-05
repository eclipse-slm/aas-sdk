package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.slm.aas.server.core.error.NotFoundException;
import org.eclipse.slm.aas.server.core.internal.json.AasServerJson;
import org.eclipse.slm.aas.server.core.internal.model.References;

import java.util.ArrayList;
import java.util.Objects;

/**
 * The write capability of a {@link ShellProvider}: {@code POST /shells}, {@code PUT} and {@code DELETE} of
 * {@code /shells/{aasId}}, {@code PUT /aas}, {@code PUT …/asset-information}, {@code POST …/submodel-refs} and
 * {@code DELETE …/submodel-refs/{submodelId}}. Without it these requests answer 501 for the provider's shells.
 *
 * <p><b>Submodel references.</b> The SDK writes the shell's <em>own</em> references only. References that submodel
 * providers contribute through {@code submodelIdsOf} are not part of the shell: they are not passed to
 * {@link #putShell} (the SDK removes a reference from a {@code PUT} body if a submodel provider contributes its id
 * and the stored shell does not have it itself), and
 * {@code DELETE …/submodel-refs/{id}} of a contributed reference answers 409 (remove it at its submodel provider).
 *
 * <p>As for {@link WritableSubmodelProvider}, only {@link #putShell} and {@link #deleteShell} are abstract; the
 * other methods read the shell, change a copy and put it back, which is not atomic. The SDK has checked ids (400),
 * duplicates (409) and existence (404) before a method is called, and never modifies the objects it passes.
 */
public interface WritableShellProvider extends ShellProvider {

    /**
     * {@code PUT /shells/{aasId}} and {@code PUT /aas}: stores the shell under its id.
     *
     * @return {@link PutResult#CREATED} if the shell did not exist, otherwise {@link PutResult#REPLACED}
     * @throws NotFoundException if the shell does not exist and the provider does not create shells on {@code PUT}
     */
    PutResult putShell(String shellId, AssetAdministrationShell shell, RequestContext ctx);

    /**
     * {@code DELETE /shells/{aasId}}.
     *
     * @return {@code false} if the shell did not exist (answered with 404)
     */
    boolean deleteShell(String shellId, RequestContext ctx);

    /**
     * {@code POST /shells}: stores a new shell; the SDK has checked that no shell with this id exists. Default:
     * {@link #putShell}.
     *
     * @return the shell as stored
     */
    default AssetAdministrationShell createShell(AssetAdministrationShell shell, RequestContext ctx) {
        putShell(shell.getId(), shell, ctx);
        return shell;
    }

    /** {@code PUT …/asset-information}. Default: read the shell, replace its asset information, {@link #putShell}. */
    default void putAssetInformation(String shellId, AssetInformation assetInformation, RequestContext ctx) {
        var shell = copyOf(shellId, ctx);
        shell.setAssetInformation(assetInformation);
        putShell(shellId, shell, ctx);
    }

    /**
     * {@code POST …/submodel-refs}: adds a reference to the shell's own references. The SDK has checked that the
     * merged references do not contain the submodel yet (409). Default: read, append, {@link #putShell}.
     */
    default void addSubmodelReference(String shellId, Reference reference, RequestContext ctx) {
        var shell = copyOf(shellId, ctx);
        var references = shell.getSubmodels() == null ? new ArrayList<Reference>()
                : new ArrayList<>(shell.getSubmodels());
        references.add(reference);
        shell.setSubmodels(references);
        putShell(shellId, shell, ctx);
    }

    /**
     * {@code DELETE …/submodel-refs/{submodelId}}: removes the reference to the submodel from the shell's own
     * references. Default: read, remove, {@link #putShell}.
     *
     * @return {@code false} if the shell has no own reference to the submodel (answered with 404)
     */
    default boolean deleteSubmodelReference(String shellId, String submodelId, RequestContext ctx) {
        var shell = copyOf(shellId, ctx);
        if (shell.getSubmodels() == null) {
            return false;
        }
        var references = new ArrayList<>(shell.getSubmodels());
        if (!references.removeIf(r -> Objects.equals(References.submodelIdOf(r).orElse(null), submodelId))) {
            return false;
        }
        shell.setSubmodels(references);
        putShell(shellId, shell, ctx);
        return true;
    }

    private AssetAdministrationShell copyOf(String shellId, RequestContext ctx) {
        var shell = getShell(shellId, ctx).orElseThrow(() ->
                new NotFoundException("Asset Administration Shell '" + shellId + "' not found"));
        return AasServerJson.shared().copy(shell, AssetAdministrationShell.class);
    }
}
