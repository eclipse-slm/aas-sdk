package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RouteParserTest {

    private static final String ID = "dXJuOng"; // urn:x

    private final RouteParser v30 = new RouteParser(ApiVersion.V3_0);
    private final RouteParser v32 = new RouteParser(ApiVersion.V3_2);

    private static List<String> path(String path) {
        return Arrays.asList(path.split("/"));
    }

    private Route parse(RouteParser parser, String path) {
        return parser.parse(path(path)).orElseThrow(() -> new AssertionError("no route for " + path));
    }

    @Test
    void parsesTheRepositoryAndServiceRoutes() {
        assertThat(parse(v30, "description").kind()).isEqualTo(RouteKind.DESCRIPTION);
        assertThat(parse(v30, "serialization").kind()).isEqualTo(RouteKind.SERIALIZATION);
        assertThat(parse(v30, "submodels")).isEqualTo(new Route(RouteKind.SUBMODELS, Representation.NORMAL, null, null));
        assertThat(parse(v30, "submodels/$path").representation()).isEqualTo(Representation.PATH);
        assertThat(parse(v30, "submodels/" + ID)).isEqualTo(new Route(RouteKind.SUBMODEL, Representation.NORMAL,
                "urn:x", null));
        assertThat(parse(v30, "submodels/" + ID + "/$metadata").representation()).isEqualTo(Representation.METADATA);
        assertThat(parse(v30, "submodels/" + ID + "/submodel-elements").kind()).isEqualTo(RouteKind.ELEMENTS);
        assertThat(parse(v30, "submodels/" + ID + "/submodel-elements/$reference"))
                .isEqualTo(new Route(RouteKind.ELEMENTS, Representation.REFERENCE, "urn:x", null));
        var element = parse(v30, "submodels/" + ID + "/submodel-elements/A.B[2]/$value");
        assertThat(element.kind()).isEqualTo(RouteKind.ELEMENT);
        assertThat(element.idShortPath()).hasToString("A.B[2]");
        assertThat(element.representation()).isEqualTo(Representation.VALUE);
    }

    @Test
    void parsesTheRoutesOfLaterPhases() {
        var base = "submodels/" + ID + "/submodel-elements/Op";
        assertThat(parse(v30, base + "/attachment").kind()).isEqualTo(RouteKind.ATTACHMENT);
        assertThat(parse(v30, base + "/invoke").kind()).isEqualTo(RouteKind.INVOKE);
        assertThat(parse(v30, base + "/invoke-async/$value").kind()).isEqualTo(RouteKind.INVOKE);
        assertThat(parse(v30, base + "/operation-status/h1").kind()).isEqualTo(RouteKind.OPERATION_STATUS);
        assertThat(parse(v30, base + "/operation-results/h1/$value").kind()).isEqualTo(RouteKind.OPERATION_RESULT);
        assertThat(parse(v32, "submodels/$recent-changes").kind()).isEqualTo(RouteKind.SUBMODELS_RECENT_CHANGES);
        assertThat(parse(v32, "submodels/" + ID + "/$signed").kind()).isEqualTo(RouteKind.SUBMODEL_SIGNED);
        assertThat(parse(v32, "query/submodels").kind()).isEqualTo(RouteKind.QUERY_SUBMODELS);
    }

    @Test
    void routesOfLaterVersionsAreUnknownOnOlderEndpoints() {
        assertThat(v30.parse(path("query/submodels"))).isEmpty();
        assertThat(v30.parse(path("submodels/" + ID + "/$history"))).isEmpty();
        assertThat(new RouteParser(ApiVersion.V3_1).parse(path("query/submodels"))).isPresent();
    }

    @Test
    void unknownPathsHaveNoRoute() {
        for (var unknown : List.of("shells", "submodels/" + ID + "/other", "submodels/$value/x",
                "submodels/" + ID + "/submodel-elements/A/$value/x", "description/x")) {
            assertThat(v32.parse(path(unknown))).as(unknown).isEmpty();
        }
    }

    @Test
    void malformedIdsAndPathsAreBadRequests() {
        assertThatThrownBy(() -> v30.parse(path("submodels/not+base64"))).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> v30.parse(path("submodels/" + ID + "/submodel-elements/a[0")))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Invalid idShort path");
    }

    @Test
    void dispositionsFollowTheSpecificationMethods() {
        var submodels = parse(v30, "submodels");
        assertThat(submodels.disposition("GET")).isEqualTo(Route.Disposition.SERVE);
        assertThat(submodels.disposition("POST")).isEqualTo(Route.Disposition.NOT_IMPLEMENTED);
        assertThat(submodels.disposition("DELETE")).isEqualTo(Route.Disposition.NOT_ALLOWED);
        var value = parse(v30, "submodels/" + ID + "/$value");
        assertThat(value.disposition("PATCH")).isEqualTo(Route.Disposition.NOT_IMPLEMENTED);
        assertThat(value.disposition("PUT")).isEqualTo(Route.Disposition.NOT_ALLOWED);
        var attachment = parse(v30, "submodels/" + ID + "/submodel-elements/F/attachment");
        assertThat(attachment.disposition("GET")).isEqualTo(Route.Disposition.SERVE);
        assertThat(attachment.disposition("PUT")).isEqualTo(Route.Disposition.NOT_IMPLEMENTED);
        assertThat(attachment.disposition("PATCH")).isEqualTo(Route.Disposition.NOT_ALLOWED);
    }

    @Test
    void shapeDoesNotDecodeIdsOrPaths() {
        var element = v30.shape(path("submodels/!!!/submodel-elements/a[0")).orElseThrow();

        assertThat(element.kind()).isEqualTo(RouteKind.ELEMENT);
        assertThat(element.submodelId()).isNull();
        assertThat(element.idShortPath()).isNull();
        assertThat(v30.shape(path("submodels/!!!")).orElseThrow().kind()).isEqualTo(RouteKind.SUBMODEL);
        assertThat(v30.shape(path("submodels/!!!/unknown"))).isEmpty();
        assertThat(v30.shape(path("query/submodels"))).isEmpty();
    }

    @Test
    void headIsServedWhereGetIsServedAndListedAsAllowed() {
        var submodels = parse(v30, "submodels");
        assertThat(submodels.disposition("HEAD")).isEqualTo(Route.Disposition.SERVE);
        assertThat(submodels.methods()).containsExactly("GET", "HEAD", "POST");
        assertThat(parse(v30, "submodels/" + ID + "/submodel-elements/F/invoke").disposition("HEAD"))
                .isEqualTo(Route.Disposition.NOT_ALLOWED);
        assertThat(parse(v32, "submodels/$recent-changes").disposition("HEAD"))
                .isEqualTo(Route.Disposition.NOT_IMPLEMENTED);
        assertThat(parse(v30, "submodels/" + ID + "/$value").methods()).containsExactly("GET", "HEAD", "PATCH");
    }
}
