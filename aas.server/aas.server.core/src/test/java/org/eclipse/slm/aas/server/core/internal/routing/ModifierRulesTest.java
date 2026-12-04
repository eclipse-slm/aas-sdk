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
}
