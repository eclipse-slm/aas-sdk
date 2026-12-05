package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.slm.aas.server.core.endpoint.ListErrorPolicy;
import org.eclipse.slm.aas.server.core.internal.model.References;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The submodel references of a shell: the references the shell provider returned in
 * {@code AssetAdministrationShell.submodels}, in their order, followed by a {@code ModelReference} with one
 * {@code Submodel} key for every id that a submodel provider contributes through
 * {@link SubmodelProvider#submodelIdsOf(String, RequestContext)}, in provider registration order. An id that is
 * already referenced (first key {@code Submodel} with that value) is not added again. Used for
 * {@code GET /shells/{id}}, {@code /submodel-refs} and the superpath check.
 *
 * <p>A provider whose {@code submodelIdsOf} throws always fails a single-resource read ({@link #of} and
 * {@link #contains}), whatever the {@link ListErrorPolicy}: an answer that silently lacks references or a 404 for a
 * submodel that exists would be wrong. Only {@link #ofListed} (the shells of list endpoints) applies the policy:
 * with {@link ListErrorPolicy#SKIP_AND_LOG} the provider is left out with a warning. Blank and {@code null} ids are
 * ignored.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class SubmodelReferences {

    private static final Logger LOG = LoggerFactory.getLogger(SubmodelReferences.class);

    private final List<SubmodelProvider> providers;
    private final ListErrorPolicy errorPolicy;

    public SubmodelReferences(List<SubmodelProvider> providers, ListErrorPolicy errorPolicy) {
        this.providers = List.copyOf(providers);
        this.errorPolicy = Objects.requireNonNull(errorPolicy, "errorPolicy");
    }

    /**
     * All submodel references of the shell, merged and without duplicates; a failing provider fails the call
     * (single-resource reads).
     */
    public List<Reference> of(AssetAdministrationShell shell, RequestContext ctx) {
        return merged(shell, ctx, false);
    }

    /** Like {@link #of}, but a failing provider is handled by the {@link ListErrorPolicy} (list endpoints). */
    public List<Reference> ofListed(AssetAdministrationShell shell, RequestContext ctx) {
        return merged(shell, ctx, true);
    }

    private List<Reference> merged(AssetAdministrationShell shell, RequestContext ctx, boolean listed) {
        var references = new ArrayList<Reference>();
        var ids = new LinkedHashSet<String>();
        if (shell.getSubmodels() != null) {
            for (var reference : shell.getSubmodels()) {
                if (reference == null) {
                    continue;
                }
                var id = References.submodelIdOf(reference);
                if (id.isEmpty() || ids.add(id.get())) {
                    references.add(reference);
                }
            }
        }
        for (var provider : providers) {
            for (var id : contributed(provider, shell.getId(), ctx, listed)) {
                if (ids.add(id)) {
                    references.add(References.ofSubmodel(id));
                }
            }
        }
        return references;
    }

    /**
     * The ids that submodel providers contribute to the shell through {@code submodelIdsOf}, in provider
     * registration order; a failing provider fails the call.
     */
    public Set<String> contributedIds(String shellId, RequestContext ctx) {
        var ids = new LinkedHashSet<String>();
        for (var provider : providers) {
            ids.addAll(contributed(provider, shellId, ctx, false));
        }
        return ids;
    }

    /**
     * Whether the shell references the submodel, either itself or through a submodel provider. Stops at the first
     * match, so providers after it are not asked. A failing provider fails the call.
     */
    public boolean contains(AssetAdministrationShell shell, String submodelId, RequestContext ctx) {
        if (shell.getSubmodels() != null && shell.getSubmodels().stream()
                .anyMatch(r -> References.submodelIdOf(r).filter(submodelId::equals).isPresent())) {
            return true;
        }
        for (var provider : providers) {
            if (contributed(provider, shell.getId(), ctx, false).contains(submodelId)) {
                return true;
            }
        }
        return false;
    }

    private Set<String> contributed(SubmodelProvider provider, String shellId, RequestContext ctx,
                                    boolean listed) {
        List<String> ids;
        try {
            ids = provider.submodelIdsOf(shellId, ctx);
        } catch (RuntimeException e) {
            if (!listed || errorPolicy == ListErrorPolicy.FAIL) {
                throw e;
            }
            LOG.warn("Submodel provider {} failed in submodelIdsOf('{}'); leaving it out (SKIP_AND_LOG)",
                    provider.getClass().getName(), shellId, e);
            return Set.of();
        }
        var result = new LinkedHashSet<String>();
        if (ids != null) {
            ids.stream().filter(id -> id != null && !id.isBlank()).forEach(result::add);
        }
        return result;
    }
}
