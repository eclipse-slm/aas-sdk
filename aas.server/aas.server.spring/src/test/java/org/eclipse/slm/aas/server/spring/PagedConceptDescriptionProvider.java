package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultConceptDescription;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.provider.ConceptDescriptionFilter;
import org.eclipse.slm.aas.server.core.provider.ConceptDescriptionProvider;
import org.eclipse.slm.aas.server.core.provider.RequestContext;

import java.util.List;
import java.util.Optional;

/**
 * Three concept descriptions with native paging: the cursor is the index of the next one, a request without limit
 * gets a page of {@link #DEFAULT_PAGE_SIZE}.
 */
public class PagedConceptDescriptionProvider implements ConceptDescriptionProvider {

    public static final int DEFAULT_PAGE_SIZE = 2;
    public static final String FIRST_ID = "urn:aas-sdk:test:cd:paged:1";
    public static final String SECOND_ID = "urn:aas-sdk:test:cd:paged:2";
    public static final String THIRD_ID = "urn:aas-sdk:test:cd:paged:3";

    private final List<ConceptDescription> all = List.of(cd(FIRST_ID, "Paged1"), cd(SECOND_ID, "Paged2"),
            cd(THIRD_ID, "Paged3"));

    private static ConceptDescription cd(String id, String idShort) {
        return new DefaultConceptDescription.Builder().id(id).idShort(idShort).build();
    }

    @Override
    public boolean handles(String conceptDescriptionId) {
        return all.stream().anyMatch(c -> c.getId().equals(conceptDescriptionId));
    }

    @Override
    public Optional<ConceptDescription> getConceptDescription(String conceptDescriptionId, RequestContext ctx) {
        return all.stream().filter(c -> c.getId().equals(conceptDescriptionId)).findFirst();
    }

    @Override
    public Page<ConceptDescription> listConceptDescriptions(ConceptDescriptionFilter filter, PageRequest page,
                                                            RequestContext ctx) {
        int start;
        try {
            start = page.cursor() == null ? 0 : Integer.parseInt(page.cursor());
        } catch (NumberFormatException e) {
            throw new BadRequestException("Invalid cursor '" + page.cursor() + "'", e);
        }
        var size = page.limit() != null ? page.limit() : DEFAULT_PAGE_SIZE;
        var end = Math.min(all.size(), start + size);
        return new Page<>(all.subList(Math.min(start, end), end),
                end < all.size() ? Optional.of(String.valueOf(end)) : Optional.empty());
    }
}
