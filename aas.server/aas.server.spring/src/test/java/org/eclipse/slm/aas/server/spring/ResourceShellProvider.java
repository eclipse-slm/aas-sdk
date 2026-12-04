package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.ShellProvider;

import java.util.Optional;

/** Generates the shell {@code Resource_<key>} of any resource key; lists nothing. */
public class ResourceShellProvider implements ShellProvider {

    @Override
    public boolean handles(String shellId) {
        return shellId.startsWith("Resource_");
    }

    @Override
    public Optional<AssetAdministrationShell> getShell(String shellId, RequestContext ctx) {
        return Optional.of(FixtureShellProvider.shell(shellId, shellId));
    }
}
