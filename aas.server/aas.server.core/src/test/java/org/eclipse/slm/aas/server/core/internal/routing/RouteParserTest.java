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
        assertThat(parse(v30, base + "/invoke-async/$value").kind()).isEqualTo(RouteKind.INVOKE_ASYNC);
        assertThat(parse(v30, base + "/invoke-async/$value").representation()).isEqualTo(Representation.VALUE);
        assertThat(parse(v30, base + "/operation-status/h1").kind()).isEqualTo(RouteKind.OPERATION_STATUS);
        assertThat(parse(v30, base + "/operation-status/h1").handleId()).isEqualTo("h1");
        assertThat(parse(v30, base + "/operation-results/h1/$value").kind()).isEqualTo(RouteKind.OPERATION_RESULT);
        assertThat(parse(v30, base + "/operation-results/h1/$value").handleId()).isEqualTo("h1");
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
        for (var unknown : List.of("shells/$value", "shells/" + ID + "/$metadata", "shells/" + ID + "/submodels",
                "shells/" + ID + "/submodels/$value", "shells/" + ID + "/submodels/" + ID + "/$signed",
                "aas/$signed", "concept-descriptions/$reference", "concept-descriptions/" + ID + "/x",
                "submodels/" + ID + "/other", "submodels/$value/x",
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
    void capabilitiesServeTheirMethodsAndLeaveTheOthersNotImplemented() {
        var writable = new Capabilities(false, false, true, false, false, false);
        assertThat(parse(v30, "submodels").disposition("POST", writable)).isEqualTo(Route.Disposition.SERVE);
        assertThat(parse(v30, "submodels/" + ID + "/$value").disposition("PATCH", writable))
                .isEqualTo(Route.Disposition.SERVE);
        assertThat(parse(v30, "submodels/" + ID + "/$value").disposition("PUT", writable))
                .isEqualTo(Route.Disposition.NOT_ALLOWED);
        var attachment = parse(v30, "submodels/" + ID + "/submodel-elements/F/attachment");
        assertThat(attachment.disposition("PUT", writable)).isEqualTo(Route.Disposition.SERVE);
        var invoke = parse(v30, "submodels/" + ID + "/submodel-elements/F/invoke-async");
        assertThat(invoke.disposition("POST", writable)).isEqualTo(Route.Disposition.NOT_IMPLEMENTED);
        var operations = new Capabilities(false, false, false, false, true, false);
        assertThat(invoke.disposition("POST", operations)).isEqualTo(Route.Disposition.SERVE);
        assertThat(parse(v30, "submodels/" + ID + "/submodel-elements/F/operation-status/h").disposition("HEAD",
                operations)).isEqualTo(Route.Disposition.SERVE);
        var shells = new Capabilities(true, false, false, false, false, false);
        assertThat(parse(v30, "aas").disposition("PUT", shells)).isEqualTo(Route.Disposition.SERVE);
        assertThat(parse(v30, "aas").disposition("DELETE", shells)).isEqualTo(Route.Disposition.NOT_ALLOWED);
        assertThat(parse(v30, "aas/asset-information/thumbnail").disposition("PUT", shells))
                .isEqualTo(Route.Disposition.NOT_IMPLEMENTED);
        assertThat(parse(v32, "shells/$recent-changes").disposition("GET", shells))
                .isEqualTo(Route.Disposition.NOT_IMPLEMENTED);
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

    private static final String AAS_ID = "dXJuOmFhcw"; // urn:aas

    @Test
    void servesTheInvokeAsyncTypoOfTheV30AndV31AasServiceOnly() {
        var typo = "aas/submodels/" + ID + "/submodel-elements/Op/invoke-asnyc";
        for (var version : java.util.List.of(ApiVersion.V3_0, ApiVersion.V3_1)) {
            var parser = new RouteParser(version);
            var route = parse(parser, typo);
            assertThat(route).isEqualTo(parse(parser, "aas/submodels/" + ID + "/submodel-elements/Op/invoke-async"));
            assertThat(route.kind()).isEqualTo(RouteKind.INVOKE_ASYNC);
            assertThat(route.representation()).isEqualTo(Representation.NORMAL);
            // the V3.0 and V3.1 YAMLs have the typo only there: not with $value, not in the other APIs
            assertThat(parser.parse(path(typo + "/$value"))).isEmpty();
            assertThat(parser.parse(path("submodels/" + ID + "/submodel-elements/Op/invoke-asnyc"))).isEmpty();
            assertThat(parser.parse(path("shells/" + AAS_ID + "/submodels/" + ID
                    + "/submodel-elements/Op/invoke-asnyc"))).isEmpty();
        }
        assertThat(v32.parse(path(typo))).isEmpty();
    }

    @Test
    void parsesTheShellRoutesAndTheirSuperpaths() {
        assertThat(parse(v30, "shells")).isEqualTo(new Route(RouteKind.SHELLS, Representation.NORMAL, null, null));
        assertThat(parse(v30, "shells/$reference").representation()).isEqualTo(Representation.REFERENCE);
        assertThat(parse(v30, "shells/" + AAS_ID)).isEqualTo(new Route(RouteKind.SHELL, Representation.NORMAL,
                Route.Scope.SHELL, "urn:aas", null, null, null));
        assertThat(parse(v30, "shells/" + AAS_ID + "/$reference").representation()).isEqualTo(Representation.REFERENCE);
        assertThat(parse(v30, "shells/" + AAS_ID + "/asset-information").kind()).isEqualTo(RouteKind.ASSET_INFORMATION);
        assertThat(parse(v30, "shells/" + AAS_ID + "/asset-information/thumbnail").kind())
                .isEqualTo(RouteKind.THUMBNAIL);
        assertThat(parse(v30, "shells/" + AAS_ID + "/submodel-refs").kind()).isEqualTo(RouteKind.SUBMODEL_REFS);
        assertThat(parse(v30, "shells/" + AAS_ID + "/submodel-refs/" + ID)).isEqualTo(new Route(RouteKind.SUBMODEL_REF,
                Representation.NORMAL, Route.Scope.SHELL, "urn:aas", "urn:x", null, null));
        var element = parse(v30, "shells/" + AAS_ID + "/submodels/" + ID + "/submodel-elements/A.B[2]/$value");
        assertThat(element).isEqualTo(new Route(RouteKind.ELEMENT, Representation.VALUE, Route.Scope.SHELL,
                "urn:aas", "urn:x", element.idShortPath(), null));
        assertThat(element.describe("GET")).isEqualTo(
                "GET /shells/{aasId}/submodels/{id}/submodel-elements/{idShortPath}/$value");
        assertThat(parse(v30, "shells/" + AAS_ID + "/submodels/" + ID + "/submodel-elements/$path").kind())
                .isEqualTo(RouteKind.ELEMENTS);
        assertThat(parse(v32, "shells/$recent-changes").kind()).isEqualTo(RouteKind.SHELLS_RECENT_CHANGES);
        assertThat(parse(v32, "shells/" + AAS_ID + "/$signed").kind()).isEqualTo(RouteKind.SHELL_SIGNED);
        assertThat(parse(v32, "shells/" + AAS_ID + "/$history").kind()).isEqualTo(RouteKind.SHELL_HISTORY);
        assertThat(parse(v32, "query/shells").kind()).isEqualTo(RouteKind.QUERY_SHELLS);
        assertThat(v30.parse(path("shells/$recent-changes"))).isEmpty();
    }

    @Test
    void parsesTheAasServiceFormAndTheConceptDescriptions() {
        assertThat(parse(v30, "aas")).isEqualTo(new Route(RouteKind.SHELL, Representation.NORMAL, Route.Scope.AAS,
                null, null, null, null));
        assertThat(parse(v30, "aas").describe("PUT")).isEqualTo("PUT /aas");
        assertThat(parse(v30, "aas/submodel-refs").describe("GET")).isEqualTo("GET /aas/submodel-refs");
        var submodel = parse(v30, "aas/submodels/" + ID + "/$metadata");
        assertThat(submodel).isEqualTo(new Route(RouteKind.SUBMODEL, Representation.METADATA, Route.Scope.AAS, null,
                "urn:x", null, null));
        assertThat(parse(v30, "concept-descriptions").kind()).isEqualTo(RouteKind.CONCEPT_DESCRIPTIONS);
        assertThat(parse(v30, "concept-descriptions/" + ID)).isEqualTo(new Route(RouteKind.CONCEPT_DESCRIPTION,
                Representation.NORMAL, Route.Scope.REPOSITORY, null, null, null, "urn:x"));
        assertThat(parse(v32, "concept-descriptions/" + ID + "/$signed").kind())
                .isEqualTo(RouteKind.CONCEPT_DESCRIPTION_SIGNED);
        assertThat(parse(v32, "concept-descriptions/$recent-changes").kind())
                .isEqualTo(RouteKind.CONCEPT_DESCRIPTIONS_RECENT_CHANGES);
        assertThat(parse(v32, "query/concept-descriptions").kind()).isEqualTo(RouteKind.QUERY_CONCEPT_DESCRIPTIONS);
    }

    @Test
    void shellMethodsFollowTheSpecificationAndAasHasNoDelete() {
        assertThat(parse(v30, "shells").methods()).containsExactly("GET", "HEAD", "POST");
        assertThat(parse(v30, "shells/" + AAS_ID).methods()).containsExactly("GET", "HEAD", "PUT", "DELETE");
        assertThat(parse(v30, "aas").methods()).containsExactly("GET", "HEAD", "PUT");
        assertThat(parse(v30, "aas").disposition("DELETE")).isEqualTo(Route.Disposition.NOT_ALLOWED);
        assertThat(parse(v30, "shells/" + AAS_ID + "/submodel-refs").disposition("POST"))
                .isEqualTo(Route.Disposition.NOT_IMPLEMENTED);
        assertThat(parse(v30, "shells/" + AAS_ID + "/submodel-refs/" + ID).methods()).containsExactly("DELETE");
        assertThat(parse(v30, "shells/" + AAS_ID + "/asset-information/thumbnail").disposition("GET"))
                .isEqualTo(Route.Disposition.SERVE);
        assertThat(parse(v30, "shells/" + AAS_ID + "/submodels/" + ID).disposition("DELETE"))
                .isEqualTo(Route.Disposition.NOT_IMPLEMENTED);
        assertThat(parse(v30, "concept-descriptions/" + ID).methods()).containsExactly("GET", "HEAD", "PUT", "DELETE");
        assertThat(parse(v30, "shells/" + AAS_ID + "/submodel-refs").isList()).isTrue();
        assertThat(parse(v30, "concept-descriptions").isList()).isTrue();
    }

    @Test
    void aParserKnowsOnlyTheApisOfItsEndpoint() {
        var submodelsOnly = new RouteParser(ApiVersion.V3_2, java.util.Set.of(RouteParser.SUBMODELS));

        assertThat(submodelsOnly.claims("submodels")).isTrue();
        assertThat(submodelsOnly.claims("description")).isTrue();
        assertThat(submodelsOnly.claims("query")).isTrue();
        assertThat(submodelsOnly.claims("shells")).isFalse();
        assertThat(submodelsOnly.claims("aas")).isFalse();
        assertThat(submodelsOnly.claims("concept-descriptions")).isFalse();
        assertThat(submodelsOnly.parse(path("shells"))).isEmpty();
        assertThat(submodelsOnly.parse(path("query/shells"))).isEmpty();
        assertThat(submodelsOnly.parse(path("query/submodels"))).isPresent();
        assertThat(RouteParser.isApiRoot("shells")).isTrue();
        assertThat(RouteParser.isApiRoot("aas")).isTrue();
        assertThat(RouteParser.isApiRoot("concept-descriptions")).isTrue();
        assertThat(RouteParser.isApiRoot("types")).isFalse();
        assertThatThrownBy(() -> new RouteParser(ApiVersion.V3_2, java.util.Set.of("packages")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
