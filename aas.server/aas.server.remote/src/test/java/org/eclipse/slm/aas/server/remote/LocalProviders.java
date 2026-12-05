package org.eclipse.slm.aas.server.remote;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.ShellFilter;
import org.eclipse.slm.aas.server.core.provider.ShellProvider;
import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;

import java.util.List;
import java.util.Optional;

/**
 * Local providers for the synchronizer tests: shells {@link #SHELL_A} (own reference to {@link #OWN} and to
 * {@link #REMOTE_REF}, which only a remote provider handles) and {@link #SHELL_B}; submodels {@link #OWN} and
 * {@link #CONTRIBUTED} (contributed to {@link #SHELL_A} while {@link Submodels#contribute} is set).
 */
final class LocalProviders {

    static final String SHELL_A = "urn:test:shell:a";
    static final String SHELL_B = "urn:test:shell:b";
    static final String OWN = "urn:test:sm:own";
    static final String CONTRIBUTED = "urn:test:sm:contributed";
    static final String REMOTE_REF = "urn:remote:sm:1";

    private LocalProviders() {
    }

    static DefaultReference submodelReference(String id) {
        return new DefaultReference.Builder().type(ReferenceTypes.MODEL_REFERENCE)
                .keys(List.of(new DefaultKey.Builder().type(KeyTypes.SUBMODEL).value(id).build())).build();
    }

    /** Lists {@link #SHELL_A} and {@link #SHELL_B}; handles every {@code urn:test:shell:} id. */
    static final class Shells implements ShellProvider {

        @Override
        public boolean handles(String shellId) {
            return shellId.startsWith("urn:test:shell:");
        }

        @Override
        public Optional<AssetAdministrationShell> getShell(String shellId, RequestContext ctx) {
            if (SHELL_A.equals(shellId)) {
                return Optional.of(shell(SHELL_A, List.of(submodelReference(OWN), submodelReference(REMOTE_REF))));
            }
            return SHELL_B.equals(shellId) ? Optional.of(shell(SHELL_B, List.of())) : Optional.empty();
        }

        @Override
        public Page<AssetAdministrationShell> listShells(ShellFilter filter, PageRequest page, RequestContext ctx) {
            return Page.last(List.of(getShell(SHELL_A, ctx).orElseThrow(), getShell(SHELL_B, ctx).orElseThrow()));
        }

        private static AssetAdministrationShell shell(String id, List<org.eclipse.digitaltwin.aas4j.v3.model.Reference>
                submodels) {
            return new DefaultAssetAdministrationShell.Builder().id(id).idShort("Shell")
                    .assetInformation(new DefaultAssetInformation.Builder().assetKind(AssetKind.INSTANCE)
                            .globalAssetId(id + ":asset").build())
                    .submodels(submodels).build();
        }
    }

    /** {@link #OWN} and {@link #CONTRIBUTED}; handles every {@code urn:test:sm:} id. */
    static final class Submodels implements SubmodelProvider {

        volatile boolean contribute = true;

        @Override
        public boolean handles(String submodelId) {
            return submodelId.startsWith("urn:test:sm:");
        }

        @Override
        public Optional<Submodel> getSubmodel(String submodelId, RequestContext ctx) {
            if (!OWN.equals(submodelId) && !(CONTRIBUTED.equals(submodelId) && contribute)) {
                return Optional.empty();
            }
            return Optional.of(new DefaultSubmodel.Builder().id(submodelId).idShort("Local")
                    .semanticId(new DefaultReference.Builder().type(ReferenceTypes.EXTERNAL_REFERENCE)
                            .keys(List.of(new DefaultKey.Builder().type(KeyTypes.GLOBAL_REFERENCE)
                                    .value("urn:test:semantic:" + submodelId).build())).build())
                    .build());
        }

        @Override
        public List<String> submodelIdsOf(String shellId, RequestContext ctx) {
            return SHELL_A.equals(shellId) && contribute ? List.of(CONTRIBUTED) : List.of();
        }
    }
}
