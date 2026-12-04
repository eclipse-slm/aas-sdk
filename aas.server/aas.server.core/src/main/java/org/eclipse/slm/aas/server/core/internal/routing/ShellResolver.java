package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.ShellProvider;

import java.util.List;
import java.util.Optional;

/**
 * Routes one shell id to its provider: the first provider, in registration order, whose
 * {@link ShellProvider#handles(String)} returns {@code true}.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class ShellResolver {

    private final List<ShellProvider> providers;

    public ShellResolver(List<ShellProvider> providers) {
        this.providers = List.copyOf(providers);
    }

    /** The provider of a shell id: the first that handles it. */
    public Optional<ShellProvider> providerFor(String shellId) {
        return providers.stream().filter(p -> p.handles(shellId)).findFirst();
    }

    /** The shell as its provider returns it, or empty if no provider handles the id or it does not have it. */
    public Optional<AssetAdministrationShell> shell(String shellId, RequestContext ctx) {
        return providerFor(shellId).flatMap(p -> p.getShell(shellId, ctx));
    }
}
