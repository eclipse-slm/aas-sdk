package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.ShellFilter;
import org.eclipse.slm.aas.server.core.provider.ShellProvider;

import java.util.List;
import java.util.Optional;

/**
 * Three shells with native paging: the cursor is the index of the next shell, a request without limit gets a page of
 * {@link #DEFAULT_PAGE_SIZE}.
 */
public class PagedShellProvider implements ShellProvider {

    public static final int DEFAULT_PAGE_SIZE = 2;
    public static final String FIRST_ID = "urn:aas-sdk:test:aas:paged:1";
    public static final String SECOND_ID = "urn:aas-sdk:test:aas:paged:2";
    public static final String THIRD_ID = "urn:aas-sdk:test:aas:paged:3";

    private final List<AssetAdministrationShell> shells = List.of(
            FixtureShellProvider.shell(FIRST_ID, "Paged1"),
            FixtureShellProvider.shell(SECOND_ID, "Paged2"),
            FixtureShellProvider.shell(THIRD_ID, "Paged3"));

    @Override
    public boolean handles(String shellId) {
        return shells.stream().anyMatch(s -> s.getId().equals(shellId));
    }

    @Override
    public Optional<AssetAdministrationShell> getShell(String shellId, RequestContext ctx) {
        return shells.stream().filter(s -> s.getId().equals(shellId)).findFirst();
    }

    @Override
    public Page<AssetAdministrationShell> listShells(ShellFilter filter, PageRequest page, RequestContext ctx) {
        int start;
        try {
            start = page.cursor() == null ? 0 : Integer.parseInt(page.cursor());
        } catch (NumberFormatException e) {
            throw new BadRequestException("Invalid cursor '" + page.cursor() + "'", e);
        }
        var size = page.limit() != null ? page.limit() : DEFAULT_PAGE_SIZE;
        var end = Math.min(shells.size(), start + size);
        return new Page<>(shells.subList(Math.min(start, end), end),
                end < shells.size() ? Optional.of(String.valueOf(end)) : Optional.empty());
    }
}
