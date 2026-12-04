package org.eclipse.slm.aas.server.core.testing;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.provider.ConceptDescriptionFilter;
import org.eclipse.slm.aas.server.core.provider.ConceptDescriptionProvider;
import org.eclipse.slm.aas.server.core.provider.FilterParameter;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.ShellFilter;
import org.eclipse.slm.aas.server.core.provider.ShellProvider;
import org.eclipse.slm.aas.server.core.provider.SubmodelFilter;
import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/** Shell, submodel and concept description providers for the core tests. */
public final class TestProviders {

    private TestProviders() {
    }

    /**
     * Serves fixed submodels by id; lists all of them without paging (in insertion order, not sorted) and
     * records every list request and context.
     */
    public static class Fixed implements SubmodelProvider {

        private final Map<String, Submodel> submodels = new LinkedHashMap<>();
        private final Set<FilterParameter> supported;
        public final List<PageRequest> listRequests = new CopyOnWriteArrayList<>();
        public final List<RequestContext> contexts = new CopyOnWriteArrayList<>();

        public Fixed(Submodel... submodels) {
            this(Set.of(), submodels);
        }

        public Fixed(Set<FilterParameter> supported, Submodel... submodels) {
            this.supported = supported;
            for (var submodel : submodels) {
                this.submodels.put(submodel.getId(), submodel);
            }
        }

        @Override
        public boolean handles(String submodelId) {
            return submodels.containsKey(submodelId);
        }

        @Override
        public Optional<Submodel> getSubmodel(String submodelId, RequestContext ctx) {
            contexts.add(ctx);
            return Optional.ofNullable(submodels.get(submodelId));
        }

        @Override
        public Page<Submodel> listSubmodels(SubmodelFilter filter, PageRequest page, RequestContext ctx) {
            listRequests.add(page);
            contexts.add(ctx);
            var result = new ArrayList<Submodel>();
            for (var submodel : submodels.values()) {
                if (!supported.contains(FilterParameter.ID_SHORT) || filter.idShort() == null
                        || filter.idShort().equals(submodel.getIdShort())) {
                    result.add(submodel);
                }
            }
            return new Page<>(result, Optional.empty());
        }

        @Override
        public Set<FilterParameter> supportedFilters() {
            return supported;
        }
    }

    /**
     * Pages natively over the given submodels: the cursor is the index of the next submodel as text. Without a
     * limit it returns everything, or, with {@link #sized}, one page of its default page size.
     */
    public static class Paging implements SubmodelProvider {

        private final List<Submodel> submodels;
        private final Integer defaultPageSize;
        public final List<PageRequest> listRequests = new CopyOnWriteArrayList<>();

        public Paging(Submodel... submodels) {
            this(null, submodels);
        }

        private Paging(Integer defaultPageSize, Submodel... submodels) {
            this.submodels = List.of(submodels);
            this.defaultPageSize = defaultPageSize;
        }

        /** A provider that returns at most {@code defaultPageSize} submodels per page even if no limit is given. */
        public static Paging sized(int defaultPageSize, Submodel... submodels) {
            return new Paging(defaultPageSize, submodels);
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
            listRequests.add(page);
            var start = page.cursor() == null ? 0 : Integer.parseInt(page.cursor());
            var limit = page.limit() != null ? page.limit() : defaultPageSize;
            var end = limit == null ? submodels.size() : Math.min(submodels.size(), start + limit);
            return new Page<>(submodels.subList(start, end),
                    end < submodels.size() ? Optional.of(String.valueOf(end)) : Optional.empty());
        }
    }

    /** Handles every id and fails on every call with the given exception. */
    public static class Failing implements SubmodelProvider {

        private final RuntimeException failure;

        public Failing(RuntimeException failure) {
            this.failure = failure;
        }

        @Override
        public boolean handles(String submodelId) {
            return submodelId.startsWith("urn:test:failing:");
        }

        @Override
        public Optional<Submodel> getSubmodel(String submodelId, RequestContext ctx) {
            throw failure;
        }

        @Override
        public Page<Submodel> listSubmodels(SubmodelFilter filter, PageRequest page, RequestContext ctx) {
            throw failure;
        }
    }

    /** Serves fixed shells by id and lists all of them without paging, in insertion order; records the contexts. */
    public static class FixedShells implements ShellProvider {

        private final Map<String, AssetAdministrationShell> shells = new LinkedHashMap<>();
        public final List<RequestContext> contexts = new CopyOnWriteArrayList<>();

        public FixedShells(AssetAdministrationShell... shells) {
            for (var shell : shells) {
                this.shells.put(shell.getId(), shell);
            }
        }

        @Override
        public boolean handles(String shellId) {
            return shells.containsKey(shellId);
        }

        @Override
        public Optional<AssetAdministrationShell> getShell(String shellId, RequestContext ctx) {
            contexts.add(ctx);
            return Optional.ofNullable(shells.get(shellId));
        }

        @Override
        public Page<AssetAdministrationShell> listShells(ShellFilter filter, PageRequest page, RequestContext ctx) {
            contexts.add(ctx);
            return new Page<>(List.copyOf(shells.values()), Optional.empty());
        }
    }

    /** Serves fixed concept descriptions by id and lists all of them without paging, in insertion order. */
    public static class FixedConceptDescriptions implements ConceptDescriptionProvider {

        private final Map<String, ConceptDescription> conceptDescriptions = new LinkedHashMap<>();

        public FixedConceptDescriptions(ConceptDescription... conceptDescriptions) {
            for (var conceptDescription : conceptDescriptions) {
                this.conceptDescriptions.put(conceptDescription.getId(), conceptDescription);
            }
        }

        @Override
        public boolean handles(String conceptDescriptionId) {
            return conceptDescriptions.containsKey(conceptDescriptionId);
        }

        @Override
        public Optional<ConceptDescription> getConceptDescription(String conceptDescriptionId, RequestContext ctx) {
            return Optional.ofNullable(conceptDescriptions.get(conceptDescriptionId));
        }

        @Override
        public Page<ConceptDescription> listConceptDescriptions(ConceptDescriptionFilter filter, PageRequest page,
                                                                RequestContext ctx) {
            return new Page<>(List.copyOf(conceptDescriptions.values()), Optional.empty());
        }
    }

    /**
     * Serves fixed submodels like {@link Fixed} and contributes submodel ids to shells through
     * {@code submodelIdsOf}; records the shells it was asked for.
     */
    public static class Contributing extends Fixed {

        private final Map<String, List<String>> idsByShell;
        public final List<String> askedFor = new CopyOnWriteArrayList<>();

        public Contributing(Map<String, List<String>> idsByShell, Submodel... submodels) {
            super(submodels);
            this.idsByShell = Map.copyOf(idsByShell);
        }

        @Override
        public List<String> submodelIdsOf(String shellId, RequestContext ctx) {
            askedFor.add(shellId);
            return idsByShell.getOrDefault(shellId, List.of());
        }
    }
}
