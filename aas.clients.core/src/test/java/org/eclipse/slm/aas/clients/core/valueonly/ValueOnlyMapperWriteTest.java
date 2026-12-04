package org.eclipse.slm.aas.clients.core.valueonly;

import org.eclipse.digitaltwin.aas4j.v3.model.AasSubmodelElements;
import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEntity;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultRange;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSpecificAssetId;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelElementList;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.core.valueonly.TestElements.*;

class ValueOnlyMapperWriteTest {

    private final ValueOnlyMapper mapper = ValueOnlyMapper.create();

    @Test
    void writesEveryElementTypeOfASubmodel() {
        var values = mapper.toValueOnly(allTypes());

        assertThat(values).isEqualTo(ValueOnly.parse(resource("all-types-v3_1.json")));
        assertThat(values.root().size()).isEqualTo(22);
        assertThat(values.toJson()).startsWith("{\"PString\":\"hello\",\"PInt\":5000,\"PDecimal\":100000.00,");
    }

    @Test
    void writesStatementsAndAnnotationsAsListsForV3_0() {
        var values = ValueOnlyMapper.forVersion(ApiVersion.V3_0).toValueOnly(allTypes());

        assertThat(values).isEqualTo(ValueOnly.parse(resource("all-types-v3_0.json")));
        assertThat(values.get("Ent.statements[0].MaxRotationSpeed").asInt()).isEqualTo(5000);
        assertThat(values.get("ARel.annotations[1].Weight").asInt()).isEqualTo(7);
    }

    @Test
    void writesV3_2LikeV3_1() {
        assertThat(ValueOnlyMapper.forVersion(ApiVersion.V3_2).toValueOnly(allTypes()))
                .isEqualTo(ValueOnlyMapper.forVersion(ApiVersion.V3_1).toValueOnly(allTypes()));
        assertThat(mapper.apiVersion()).isEqualTo(ApiVersion.latest());
    }

    @Test
    void leavesOutOperationsCapabilitiesAndEmptyValues() {
        var values = mapper.toValueOnly(allTypes());

        assertThat(values.root().has("Op")).isFalse();
        assertThat(values.root().has("Cap")).isFalse();
        assertThat(values.root().has("ListOps")).isFalse();
        assertThat(values.get("Coll").has("InnerCap")).isFalse();
        assertThat(values.root().has("PNull")).isFalse();
        assertThat(values.root().has("MlpEmpty")).isFalse();
        assertThat(values.get("CollEmpty").size()).isZero();
        assertThat(values.get("ListEmpty").size()).isZero();
    }

    @Test
    void keepsEveryListItemSoIndicesStayStable() {
        var values = mapper.toValueOnly(allTypes());

        assertThat(values.get("ListProps").toJson()).isEqualTo("[1,null,2]");
        assertThat(values.get("ListColls[1].System").asText()).isEqualTo("IEC CDD");
    }

    @Test
    void writesSingleElementsAsBareValues() {
        assertThat(mapper.toValueOnly(property("P", DataTypeDefXsd.INT, "5000")).toJson()).isEqualTo("5000");
        assertThat(mapper.toValueOnly(property("P", DataTypeDefXsd.INT, null)).toJson()).isEqualTo("null");
        assertThat(mapper.toValueOnly(mlp("M")).toJson()).isEqualTo("[]");
        assertThat(mapper.toValueOnly(range("R", DataTypeDefXsd.INT, "3", "15")).toJson())
                .isEqualTo("{\"min\":3,\"max\":15}");
        assertThat(mapper.toValueOnly(collection("C", property("Inner", DataTypeDefXsd.DOUBLE, "2.5"))).toJson())
                .isEqualTo("{\"Inner\":2.5}");
        assertThat(mapper.toValueOnly(list("L", AasSubmodelElements.PROPERTY,
                property(null, DataTypeDefXsd.STRING, "Martha"), property(null, DataTypeDefXsd.STRING, "Clark"))).toJson())
                .isEqualTo("[\"Martha\",\"Clark\"]");
        assertThat(mapper.toValueOnly(referenceElement("R", null)).toJson()).isEqualTo("null");
        assertThat(mapper.toValueOnly(blob("B", "application/octet-stream", null)).toJson())
                .isEqualTo("{\"contentType\":\"application/octet-stream\"}");
    }

    @Test
    void writesSeveralElementsAsOneObject() {
        var values = mapper.toValueOnly(List.of(property("arg1", DataTypeDefXsd.INT, "5000"),
                property("arg2", DataTypeDefXsd.INT, "2")));

        assertThat(values.toJson()).isEqualTo("{\"arg1\":5000,\"arg2\":2}");
    }

    @Test
    void canWritePropertyValuesAsStringsForServersThatRejectTypedValues() {
        var stringMapper = mapper.withPropertyValuesAsStrings(true);
        var values = stringMapper.toValueOnly(allTypes());

        assertThat(stringMapper.propertyValuesAsStrings()).isTrue();
        assertThat(mapper.propertyValuesAsStrings()).isFalse();
        assertThat(values.get("PInt")).isEqualTo(ValueNode.text("5000"));
        assertThat(values.get("PBool")).isEqualTo(ValueNode.text("true"));
        assertThat(values.get("ListProps").toJson()).isEqualTo("[\"1\",null,\"2\"]");
        assertThat(values.get("RangeInt").toJson()).isEqualTo("{\"min\":3,\"max\":15}");
    }

    @Test
    void writesAnnotationsUnderTheKeyAnnotationsByDefault() {
        var values = mapper.toValueOnly(annotatedRelationship("A"));

        assertThat(mapper.legacyAnnotationKey()).isFalse();
        assertThat(values.root().has("annotations")).isTrue();
        assertThat(values.root().has("annotation")).isFalse();
        assertThat(values.get("annotations.Weight").asInt()).isEqualTo(7);
    }

    @Test
    void canWriteTheLegacyAnnotationKeyForServersThatNeedIt() {
        var legacy = ValueOnlyMapper.forVersion(ApiVersion.V3_0).withLegacyAnnotationKey(true);
        var values = legacy.toValueOnly(allTypes());

        assertThat(legacy.legacyAnnotationKey()).isTrue();
        assertThat(legacy.withPropertyValuesAsStrings(true).legacyAnnotationKey()).isTrue();
        assertThat(mapper.withPropertyValuesAsStrings(true).withLegacyAnnotationKey(true).propertyValuesAsStrings())
                .isTrue();
        assertThat(values.get("ARel").has("annotations")).isFalse();
        assertThat(values.get("ARel.annotation[1].Weight").asInt()).isEqualTo(7);
        assertThat(mapper.withLegacyAnnotationKey(true).toValueOnly(annotatedRelationship("A")).toJson())
                .endsWith("\"annotation\":{\"AppliedRule\":\"TechnicalCurrentFlowDirection\",\"Weight\":7}}");
    }

    @Test
    void writesAnEmptyObjectForASubmodelWithoutElements() {
        assertThat(mapper.toValueOnly(new DefaultSubmodel.Builder().id("urn:x:empty").build()).toJson())
                .isEqualTo("{}");
    }

    @Test
    void writesOnlyTheEntityMembersThatAreSet() {
        var entity = new DefaultEntity.Builder().idShort("E")
                .entityType(org.eclipse.digitaltwin.aas4j.v3.model.EntityType.CO_MANAGED_ENTITY).build();

        assertThat(mapper.toValueOnly(entity).toJson()).isEqualTo("{\"entityType\":\"CoManagedEntity\"}");
    }

    @Test
    void rejectsElementsWithoutValueOnlyForm() {
        assertThatThrownBy(() -> mapper.toValueOnly(operation("Op")))
                .isInstanceOf(ValueOnlyMappingException.class)
                .hasMessage("At the root: an Operation has no ValueOnly form");
        assertThatThrownBy(() -> mapper.toValueOnly(list("L", AasSubmodelElements.CAPABILITY, capability(null))))
                .isInstanceOf(ValueOnlyMappingException.class)
                .hasMessageContaining("a SubmodelElementList has no ValueOnly form");
    }

    @Test
    void rejectsInvalidValuesWithTheirPath() {
        var submodel = new DefaultSubmodel.Builder().id("urn:x:bad")
                .submodelElements(collection("Coll", list("L", AasSubmodelElements.PROPERTY,
                        property(null, DataTypeDefXsd.INT, "1"), property(null, DataTypeDefXsd.INT, "abc"))))
                .build();

        assertThatThrownBy(() -> mapper.toValueOnly(submodel))
                .isInstanceOf(ValueOnlyMappingException.class)
                .hasMessage("At 'Coll.L[1]': Property value 'abc' is not a valid xs:int")
                .extracting(e -> ((ValueOnlyMappingException) e).getIdShortPath()).isEqualTo("Coll.L[1]");
        assertThat(mapper.withPropertyValuesAsStrings(true).toValueOnly(submodel).get("Coll.L[1]").asText())
                .isEqualTo("abc");
    }

    @Test
    void rejectsDuplicateAndMissingIdShorts() {
        var duplicate = new DefaultSubmodel.Builder().id("urn:x:dup")
                .submodelElements(List.of(property("P", DataTypeDefXsd.INT, "1"), property("P", DataTypeDefXsd.INT, "2")))
                .build();
        var missing = new DefaultSubmodel.Builder().id("urn:x:missing")
                .submodelElements(collection("C", property(null, DataTypeDefXsd.INT, "1")))
                .build();

        assertThatThrownBy(() -> mapper.toValueOnly(duplicate)).isInstanceOf(ValueOnlyMappingException.class)
                .hasMessage("At 'P': duplicate idShort 'P'");
        assertThatThrownBy(() -> mapper.toValueOnly(missing)).isInstanceOf(ValueOnlyMappingException.class)
                .hasMessageContaining("At 'C': a Property without idShort");
    }

    @Test
    void usesAnBeforeVowels() {
        var submodel = new DefaultSubmodel.Builder().id("urn:x:noid")
                .submodelElements(collection("C", annotatedRelationship(null)))
                .build();

        assertThatThrownBy(() -> mapper.toValueOnly(submodel)).isInstanceOf(ValueOnlyMappingException.class)
                .hasMessage("At 'C': an AnnotatedRelationshipElement without idShort cannot be written as a member"
                        + " of a ValueOnly object");
    }

    @Test
    void rejectsSpecificAssetIdsWithoutShortForm() {
        for (var id : List.of(
                new DefaultSpecificAssetId.Builder().value("x").build(),
                new DefaultSpecificAssetId.Builder().name("serial").build(),
                new DefaultSpecificAssetId.Builder().name("externalSubjectId").value("x").build())) {
            var entity = new DefaultEntity.Builder().idShort("E").specificAssetIds(id).build();
            var submodel = new DefaultSubmodel.Builder().id("urn:x:ids").submodelElements(entity).build();

            assertThatThrownBy(() -> mapper.toValueOnly(submodel)).as(id.toString())
                    .isInstanceOf(ValueOnlyMappingException.class)
                    .hasMessageStartingWith("At 'E': specific asset id ")
                    .extracting(e -> ((ValueOnlyMappingException) e).getIdShortPath()).isEqualTo("E");
        }
    }

    @Test
    void listItemsWithoutValueTypeUseTheValueTypeOfTheList() {
        var list = new DefaultSubmodelElementList.Builder().idShort("L")
                .typeValueListElement(AasSubmodelElements.PROPERTY).valueTypeListElement(DataTypeDefXsd.INT)
                .value(List.of(property(null, null, "1"), property(null, DataTypeDefXsd.STRING, "2"),
                        new DefaultRange.Builder().min("3").build()))
                .build();

        assertThat(mapper.toValueOnly(list).toJson()).isEqualTo("[1,\"2\",{\"min\":3}]");
    }

    @Test
    void rejectsNullArguments() {
        assertThatThrownBy(() -> mapper.toValueOnly((DefaultSubmodel) null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ValueOnlyMapper.forVersion(null)).isInstanceOf(NullPointerException.class);
    }
}
