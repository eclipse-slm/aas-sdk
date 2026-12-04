package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.slm.aas.core.modifier.Modifiers;
import org.eclipse.slm.aas.core.modifier.Modifiers.Extent;
import org.eclipse.slm.aas.core.modifier.Modifiers.Level;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ModifierRulesTest {

    private static Route route(RouteKind kind, Representation representation) {
        return new Route(kind, representation, kind == RouteKind.SUBMODELS ? null : "urn:x", null);
    }

    private static Modifiers parse(Route route, String level, String extent) {
        var query = new java.util.HashMap<String, List<String>>();
        if (level != null) {
            query.put("level", List.of(level));
        }
        if (extent != null) {
            query.put("extent", List.of(extent));
        }
        return ModifierRules.parse(route, query, "GET");
    }

    @Test
    void normalAndValueAcceptLevelAndExtent() {
        for (var kind : List.of(RouteKind.SUBMODELS, RouteKind.SUBMODEL, RouteKind.ELEMENTS, RouteKind.ELEMENT)) {
            for (var representation : List.of(Representation.NORMAL, Representation.VALUE)) {
                assertThat(parse(route(kind, representation), "core", "withBlobValue"))
                        .isEqualTo(new Modifiers(Level.CORE, Extent.WITH_BLOB_VALUE));
            }
        }
        assertThat(parse(route(RouteKind.SUBMODEL, Representation.NORMAL), null, null)).isEqualTo(Modifiers.defaults());
    }

    @Test
    void metadataAcceptsNothingAndPathOnlyLevel() {
        assertThatThrownBy(() -> parse(route(RouteKind.SUBMODEL, Representation.METADATA), "core", null))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("does not accept level=core");
        assertThatThrownBy(() -> parse(route(RouteKind.ELEMENTS, Representation.METADATA), null, "withBlobValue"))
                .isInstanceOf(BadRequestException.class);
        assertThat(parse(route(RouteKind.ELEMENT, Representation.PATH), "core", null).level()).isEqualTo(Level.CORE);
        assertThatThrownBy(() -> parse(route(RouteKind.SUBMODEL, Representation.PATH), null, "withBlobValue"))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("extent");
    }

    @Test
    void referenceListsAcceptOnlyCoreAndSingleReferencesNothing() {
        assertThat(parse(route(RouteKind.SUBMODELS, Representation.REFERENCE), "core", null).level())
                .isEqualTo(Level.CORE);
        assertThatThrownBy(() -> parse(route(RouteKind.ELEMENTS, Representation.REFERENCE), "deep", null))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> parse(route(RouteKind.SUBMODEL, Representation.REFERENCE), "core", null))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void unknownAndRepeatedValuesAreBadRequests() {
        var normal = route(RouteKind.SUBMODEL, Representation.NORMAL);
        assertThatThrownBy(() -> parse(normal, "Deep", null)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> parse(normal, null, "all")).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> ModifierRules.parse(normal, Map.of("level", List.of("deep", "core")), "GET"))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("repeated");
    }

    private static Route nested(RouteKind kind, Representation representation, Route.Scope scope) {
        return new Route(kind, representation, scope, scope == Route.Scope.SHELL ? "urn:aas" : null, "urn:x", null,
                null);
    }

    @Test
    void superpathsAcceptTheUnionOfTheRepositoryAndTheNestedYamlModifiers() {
        for (var scope : List.of(Route.Scope.SHELL, Route.Scope.AAS)) {
            assertThat(parse(nested(RouteKind.SUBMODEL, Representation.REFERENCE, scope), "core", null).level())
                    .isEqualTo(Level.CORE);
            assertThat(parse(nested(RouteKind.ELEMENT, Representation.REFERENCE, scope), "core", null).level())
                    .isEqualTo(Level.CORE);
            assertThat(parse(nested(RouteKind.ELEMENTS, Representation.PATH, scope), "core", "withBlobValue")
                    .extent()).isEqualTo(Extent.WITH_BLOB_VALUE);
            assertThat(parse(nested(RouteKind.ELEMENT, Representation.VALUE, scope), "core", "withBlobValue")
                    .level()).isEqualTo(Level.CORE);
            assertThatThrownBy(() -> parse(nested(RouteKind.SUBMODEL, Representation.REFERENCE, scope), "deep", null))
                    .isInstanceOf(BadRequestException.class);
            assertThatThrownBy(() -> parse(nested(RouteKind.SUBMODEL, Representation.METADATA, scope), "core", null))
                    .isInstanceOf(BadRequestException.class);
        }
        assertThatThrownBy(() -> parse(route(RouteKind.ELEMENTS, Representation.PATH), null, "withBlobValue"))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void shellAndConceptDescriptionResourcesAcceptNoModifiers() {
        for (var kind : List.of(RouteKind.SHELLS, RouteKind.SHELL, RouteKind.ASSET_INFORMATION,
                RouteKind.SUBMODEL_REFS, RouteKind.CONCEPT_DESCRIPTIONS, RouteKind.CONCEPT_DESCRIPTION)) {
            var route = new Route(kind, Representation.NORMAL, Route.Scope.SHELL, "urn:aas", null, null, null);
            assertThat(parse(route, null, null)).as(kind.name()).isEqualTo(Modifiers.defaults());
            assertThatThrownBy(() -> parse(route, "core", null)).as(kind.name())
                    .isInstanceOf(BadRequestException.class);
            assertThatThrownBy(() -> parse(route, null, "withBlobValue")).as(kind.name())
                    .isInstanceOf(BadRequestException.class);
        }
    }

    @Test
    void writesAcceptLevelOnPutAndPatchOfSubmodelsAndElementsOnly() {
        var query = Map.of("level", List.of("core"));
        for (var kind : List.of(RouteKind.SUBMODEL, RouteKind.ELEMENT)) {
            for (var method : List.of("PUT", "PATCH")) {
                assertThat(ModifierRules.parse(route(kind, Representation.NORMAL), query, method).level())
                        .isEqualTo(Level.CORE);
            }
            assertThat(ModifierRules.parse(route(kind, Representation.VALUE), query, "PATCH").level())
                    .isEqualTo(Level.CORE);
            assertThatThrownBy(() -> ModifierRules.parse(route(kind, Representation.NORMAL), query, "DELETE"))
                    .isInstanceOf(BadRequestException.class);
            assertThatThrownBy(() -> ModifierRules.parse(route(kind, Representation.NORMAL),
                    Map.of("extent", List.of("withBlobValue")), "PUT")).isInstanceOf(BadRequestException.class);
        }
        assertThatThrownBy(() -> ModifierRules.parse(route(RouteKind.ELEMENTS, Representation.NORMAL), query, "POST"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> ModifierRules.parse(route(RouteKind.INVOKE, Representation.NORMAL), query, "POST"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> ModifierRules.parse(route(RouteKind.OPERATION_STATUS, Representation.NORMAL), query,
                "GET")).isInstanceOf(BadRequestException.class);
    }
}
