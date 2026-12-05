package org.eclipse.slm.aas.server.remote;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.handler.AasEndpointHandler;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.provider.PutResult;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.ShellFilter;
import org.eclipse.slm.aas.server.core.provider.SubmodelFilter;
import org.eclipse.slm.aas.server.core.provider.WritableShellProvider;
import org.eclipse.slm.aas.server.core.provider.WritableSubmodelProvider;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentSkipListMap;

/**
 * Writable in-memory providers for the tests of the registry updates after writes: shells {@code urn:w:shell:…},
 * submodels {@code urn:w:sm:…}, both empty at first.
 */
final class WritableProviders {

    static final URI APP = URI.create("https://app.example");

    private WritableProviders() {
    }

    static AssetAdministrationShell shell(String id, String... submodelIds) {
        return new DefaultAssetAdministrationShell.Builder().id(id).idShort("Writable")
                .assetInformation(new DefaultAssetInformation.Builder().assetKind(AssetKind.INSTANCE)
                        .globalAssetId(id + ":asset").build())
                .submodels(java.util.Arrays.stream(submodelIds).map(LocalProviders::submodelReference)
                        .map(org.eclipse.digitaltwin.aas4j.v3.model.Reference.class::cast).toList()).build();
    }

    static Submodel submodel(String id, String idShort) {
        return new DefaultSubmodel.Builder().id(id).idShort(idShort).build();
    }

    static String json(Object model, Class<?> type) {
        try {
            return AasJson.mapper().writerFor(type).writeValueAsString(model);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    /** Sends a request to the handler, with the base URL {@link #APP}. */
    static AasResponse send(AasEndpointHandler handler, String method, String path, String body) {
        var bytes = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
        return handler.handle(AasRequest.builder().method(method).baseUrl(APP).rawPath(path)
                .body(() -> new ByteArrayInputStream(bytes)).build());
    }

    /** {@code /api} (V3.0) with writable {@link Shells} and {@link Submodels}. */
    static AasEndpoint endpoint(Shells shells, Submodels submodels) {
        return AasEndpoint.builder("/api").apiVersion(org.eclipse.slm.aas.core.version.ApiVersion.V3_0)
                .shells(shells).submodels(submodels).build();
    }

    static class Shells implements WritableShellProvider {

        final Map<String, AssetAdministrationShell> store = new ConcurrentSkipListMap<>();

        @Override
        public boolean handles(String shellId) {
            return shellId.startsWith("urn:w:shell:");
        }

        @Override
        public Optional<AssetAdministrationShell> getShell(String shellId, RequestContext ctx) {
            return Optional.ofNullable(store.get(shellId));
        }

        @Override
        public Page<AssetAdministrationShell> listShells(ShellFilter filter, PageRequest page, RequestContext ctx) {
            return Page.last(List.copyOf(store.values()));
        }

        @Override
        public PutResult putShell(String shellId, AssetAdministrationShell shell, RequestContext ctx) {
            return store.put(shellId, shell) == null ? PutResult.CREATED : PutResult.REPLACED;
        }

        @Override
        public boolean deleteShell(String shellId, RequestContext ctx) {
            return store.remove(shellId) != null;
        }
    }

    static final class Submodels implements WritableSubmodelProvider {

        final Map<String, Submodel> store = new ConcurrentSkipListMap<>();

        @Override
        public boolean handles(String submodelId) {
            return submodelId.startsWith("urn:w:sm:");
        }

        @Override
        public Optional<Submodel> getSubmodel(String submodelId, RequestContext ctx) {
            return Optional.ofNullable(store.get(submodelId));
        }

        @Override
        public Page<Submodel> listSubmodels(SubmodelFilter filter, PageRequest page, RequestContext ctx) {
            return Page.last(List.copyOf(store.values()));
        }

        @Override
        public PutResult putSubmodel(String submodelId, Submodel submodel, RequestContext ctx) {
            return store.put(submodelId, submodel) == null ? PutResult.CREATED : PutResult.REPLACED;
        }

        @Override
        public boolean deleteSubmodel(String submodelId, RequestContext ctx) {
            return store.remove(submodelId) != null;
        }
    }
}
