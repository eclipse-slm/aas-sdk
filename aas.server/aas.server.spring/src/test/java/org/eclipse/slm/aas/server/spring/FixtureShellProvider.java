package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultResource;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSpecificAssetId;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.ShellFilter;
import org.eclipse.slm.aas.server.core.provider.ShellProvider;

import java.util.List;
import java.util.Optional;

/**
 * Serves three shells, all listed (the SDK filters, sorts by id and pages):
 * <ul>
 *   <li>{@link #FIXTURE_SHELL_ID}: references {@link FixtureProvider#FIXTURE_ID} itself; {@link FixtureProvider}
 *   contributes {@link FixtureProvider#SECOND_ID} through {@code submodelIdsOf}.</li>
 *   <li>{@link #THUMBNAIL_SHELL_ID}: no submodels, a default thumbnail (501 until phase 4).</li>
 *   <li>{@link #COMPARABLE_SHELL_ID}: references {@link FixtureProvider#COMPARABLE_ID}; uploaded to BaSyx too.</li>
 * </ul>
 */
public class FixtureShellProvider implements ShellProvider {

    public static final String FIXTURE_SHELL_ID = "urn:aas-sdk:test:aas:fixture";
    public static final String THUMBNAIL_SHELL_ID = "urn:aas-sdk:test:aas:thumbnail";
    public static final String COMPARABLE_SHELL_ID = "urn:aas-sdk:test:aas:comparable";

    private final List<AssetAdministrationShell> shells = List.of(
            shell(FIXTURE_SHELL_ID, "FixtureShell", FixtureProvider.FIXTURE_ID),
            thumbnailShell(),
            comparable());

    /** The shell of {@link #FIXTURE_SHELL_ID} as the SDK serves it: with the reference contributed by the provider. */
    public static AssetAdministrationShell fixtureWithContributedReference() {
        return shell(FIXTURE_SHELL_ID, "FixtureShell", FixtureProvider.FIXTURE_ID, FixtureProvider.SECOND_ID);
    }

    /** The shell uploaded to BaSyx for {@code BasyxComparisonTest}. */
    public static AssetAdministrationShell comparable() {
        return shell(COMPARABLE_SHELL_ID, "ComparableShell", FixtureProvider.COMPARABLE_ID);
    }

    /** A shell with the global asset id {@code urn:aas-sdk:test:asset:<idShort>} and {@code serial=<idShort>-sn}. */
    public static AssetAdministrationShell shell(String id, String idShort, String... submodelIds) {
        return new DefaultAssetAdministrationShell.Builder()
                .id(id)
                .idShort(idShort)
                .assetInformation(new DefaultAssetInformation.Builder()
                        .assetKind(AssetKind.INSTANCE)
                        .globalAssetId("urn:aas-sdk:test:asset:" + idShort)
                        .specificAssetIds(new DefaultSpecificAssetId.Builder().name("serial").value(idShort + "-sn")
                                .build())
                        .build())
                .submodels(java.util.Arrays.stream(submodelIds).<Reference>map(smId -> new DefaultReference.Builder()
                        .type(ReferenceTypes.MODEL_REFERENCE)
                        .keys(new DefaultKey.Builder().type(KeyTypes.SUBMODEL).value(smId).build())
                        .build()).toList())
                .build();
    }

    /** The shell with a default thumbnail; uploaded to BaSyx for {@code BasyxComparisonTest}. */
    public static AssetAdministrationShell thumbnailShell() {
        var shell = shell(THUMBNAIL_SHELL_ID, "ThumbnailShell");
        shell.getAssetInformation().setDefaultThumbnail(new DefaultResource.Builder().path("thumbnail.png")
                .contentType("image/png").build());
        return shell;
    }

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
        return new Page<>(shells, Optional.empty());
    }
}
