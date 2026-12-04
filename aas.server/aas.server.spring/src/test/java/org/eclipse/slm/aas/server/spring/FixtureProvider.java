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
 * Serves {@code fixtures/fixture-submodel.json}, an empty second submodel and, reachable by id only (not listed),
 * {@link #COMPARABLE_ID}: the fixture without the elements whose ValueOnly BaSyx does not produce like the
 * specification (see {@code BasyxComparisonTest}). The SDK pages the list. Remembers the last request context.
 * Contributes {@link #SECOND_ID} to the shell {@link FixtureShellProvider#FIXTURE_SHELL_ID} through
 * {@link #submodelIdsOf}.
 */
public class FixtureProvider implements SubmodelProvider {

    public static final String FIXTURE_ID = "urn:aas-sdk:test:sm:fixture";
    public static final String SECOND_ID = "urn:aas-sdk:test:sm:second";
    public static final String COMPARABLE_ID = "urn:aas-sdk:test:sm:comparable";

    private final List<Submodel> submodels = List.of(fixture(),
            new DefaultSubmodel.Builder().id(SECOND_ID).idShort("Second").build());
    private final Submodel comparable = comparable();
    public final AtomicReference<RequestContext> lastContext = new AtomicReference<>();

    public static Submodel fixture() {
        try (var in = FixtureProvider.class.getResourceAsStream("/fixtures/fixture-submodel.json")) {
            return AasJson.mapper().readValue(in, Submodel.class);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * The fixture without {@code Image} (BaSyx writes the Blob value of ValueOnly as text), {@code Reset} and
     * {@code Weld} (BaSyx answers 500 for the ValueOnly of operations and capabilities) and {@code Annotated}
     * (BaSyx names the ValueOnly {@code annotation}), with another id and no semanticId.
     */
    public static Submodel comparable() {
        var copy = fixture();
        copy.setId(COMPARABLE_ID);
        copy.setIdShort("Comparable");
        copy.setSemanticId(null);
        copy.getSubmodelElements().removeIf(e -> List.of("Image", "Reset", "Weld", "Annotated")
                .contains(e.getIdShort()));
        return copy;
    }

    @Override
    public boolean handles(String submodelId) {
        return COMPARABLE_ID.equals(submodelId) || submodels.stream().anyMatch(s -> s.getId().equals(submodelId));
    }

    @Override
    public Optional<Submodel> getSubmodel(String submodelId, RequestContext ctx) {
        lastContext.set(ctx);
        if (COMPARABLE_ID.equals(submodelId)) {
            return Optional.of(comparable);
        }
        return submodels.stream().filter(s -> s.getId().equals(submodelId)).findFirst();
    }

    @Override
    public List<String> submodelIdsOf(String shellId, RequestContext ctx) {
        return FixtureShellProvider.FIXTURE_SHELL_ID.equals(shellId) ? List.of(SECOND_ID) : List.of();
    }

    /** Returns everything at once; the SDK filters, sorts by id and pages. */
    @Override
    public Page<Submodel> listSubmodels(SubmodelFilter filter, PageRequest page, RequestContext ctx) {
        lastContext.set(ctx);
        return new Page<>(submodels, Optional.empty());
    }
}
