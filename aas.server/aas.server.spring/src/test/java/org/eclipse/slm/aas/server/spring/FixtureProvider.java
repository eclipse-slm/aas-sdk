package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.SubmodelFilter;
import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Serves {@code fixtures/fixture-submodel.json} and an empty second submodel; the SDK pages the list. Remembers the
 * last request context.
 */
public class FixtureProvider implements SubmodelProvider {

    public static final String FIXTURE_ID = "urn:aas-sdk:test:sm:fixture";
    public static final String SECOND_ID = "urn:aas-sdk:test:sm:second";

    private final List<Submodel> submodels = List.of(fixture(),
            new DefaultSubmodel.Builder().id(SECOND_ID).idShort("Second").build());
    public final AtomicReference<RequestContext> lastContext = new AtomicReference<>();

    public static Submodel fixture() {
        try (var in = FixtureProvider.class.getResourceAsStream("/fixtures/fixture-submodel.json")) {
            return AasJson.mapper().readValue(in, Submodel.class);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public boolean handles(String submodelId) {
        return submodels.stream().anyMatch(s -> s.getId().equals(submodelId));
    }

    @Override
    public Optional<Submodel> getSubmodel(String submodelId, RequestContext ctx) {
        lastContext.set(ctx);
        return submodels.stream().filter(s -> s.getId().equals(submodelId)).findFirst();
    }

    /** Returns everything at once; the SDK filters, sorts by id and pages. */
    @Override
    public Page<Submodel> listSubmodels(SubmodelFilter filter, PageRequest page, RequestContext ctx) {
        lastContext.set(ctx);
        return new Page<>(submodels, Optional.empty());
    }
}
