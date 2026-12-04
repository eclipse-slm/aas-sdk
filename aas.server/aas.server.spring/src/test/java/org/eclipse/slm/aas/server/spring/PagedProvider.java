package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelElementCollection;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.SubmodelFilter;
import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;

import java.util.List;
import java.util.Optional;

/**
 * Three submodels with native paging: the cursor is the index of the next submodel, a request without limit gets a
 * page of {@link #DEFAULT_PAGE_SIZE}. {@link #LENIENT_ID} has idShorts that the specification does not allow
 * ({@code 3abc}, {@code Name With Space}), which AAS4J accepts.
 */
public class PagedProvider implements SubmodelProvider {

    public static final int DEFAULT_PAGE_SIZE = 2;
    public static final String FIRST_ID = "urn:aas-sdk:test:sm:paged:1";
    public static final String SECOND_ID = "urn:aas-sdk:test:sm:paged:2";
    public static final String LENIENT_ID = "urn:aas-sdk:test:sm:paged:3";

    private final List<Submodel> submodels = List.of(
            new DefaultSubmodel.Builder().id(FIRST_ID).idShort("Paged1").build(),
            new DefaultSubmodel.Builder().id(SECOND_ID).idShort("Paged2").build(),
            new DefaultSubmodel.Builder().id(LENIENT_ID).idShort("Lenient")
                    .submodelElements(property("3abc", "digit"))
                    .submodelElements(property("Name With Space", "space"))
                    .submodelElements(new DefaultSubmodelElementCollection.Builder().idShort("Group 1")
                            .value(property("Child 1", "child")).build())
                    .build());

    private static DefaultProperty property(String idShort, String value) {
        return new DefaultProperty.Builder().idShort(idShort).valueType(DataTypeDefXsd.STRING).value(value).build();
    }

    @Override
    public boolean handles(String submodelId) {
        return submodels.stream().anyMatch(s -> s.getId().equals(submodelId));
    }

    @Override
    public Optional<Submodel> getSubmodel(String submodelId, RequestContext ctx) {
        return submodels.stream().filter(s -> s.getId().equals(submodelId)).findFirst();
    }

    @Override
    public Page<Submodel> listSubmodels(SubmodelFilter filter, PageRequest page, RequestContext ctx) {
        int start;
        try {
            start = page.cursor() == null ? 0 : Integer.parseInt(page.cursor());
        } catch (NumberFormatException e) {
            throw new BadRequestException("Invalid cursor '" + page.cursor() + "'", e);
        }
        var size = page.limit() != null ? page.limit() : DEFAULT_PAGE_SIZE;
        var end = Math.min(submodels.size(), start + size);
        return new Page<>(submodels.subList(Math.min(start, end), end),
                end < submodels.size() ? Optional.of(String.valueOf(end)) : Optional.empty());
    }
}
