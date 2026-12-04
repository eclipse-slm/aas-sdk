package org.eclipse.slm.aas.clients.core.valueonly;

import org.eclipse.digitaltwin.aas4j.v3.model.AasSubmodelElements;
import org.eclipse.digitaltwin.aas4j.v3.model.AnnotatedRelationshipElement;
import org.eclipse.digitaltwin.aas4j.v3.model.Blob;
import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.Entity;
import org.eclipse.digitaltwin.aas4j.v3.model.EntityType;
import org.eclipse.digitaltwin.aas4j.v3.model.MultiLanguageProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementCollection;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementList;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultLangStringTextType;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSpecificAssetId;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.core.valueonly.TestElements.*;

class ValueOnlyMapperApplyTest {

    private final ValueOnlyMapper mapper = ValueOnlyMapper.create();

    private static SubmodelElement element(Submodel submodel, String idShort) {
        return submodel.getSubmodelElements().stream()
                .filter(e -> idShort.equals(e.getIdShort()))
                .findFirst().orElseThrow();
    }

    @ParameterizedTest
    @EnumSource(ApiVersion.class)
    void roundTripsEveryElementTypeOfASubmodel(ApiVersion version) {
        var versionMapper = ValueOnlyMapper.forVersion(version);
        var reference = allTypes();

        var result = versionMapper.applyValues(reference, versionMapper.toValueOnly(reference));

        assertThat(result).isEqualTo(allTypes()).isNotSameAs(reference);
    }

    @Test
    void roundTripsPropertyValuesWrittenAsStrings() {
        var stringMapper = mapper.withPropertyValuesAsStrings(true);

        assertThat(mapper.applyValues(allTypes(), stringMapper.toValueOnly(allTypes()))).isEqualTo(allTypes());
    }

    @Test
    void setsOnlyTheGivenValuesOnACopy() {
        var reference = allTypes();
        var values = ValueOnly.parse("""
                {"PInt": 6000, "Coll": {"Nested": {"Deep": true}}, "ListProps": [7]}""");

        var result = mapper.applyValues(reference, values);

        assertThat(((Property) element(result, "PInt")).getValue()).isEqualTo("6000");
        var coll = (SubmodelElementCollection) element(result, "Coll");
        assertThat(((Property) coll.getValue().get(0)).getValue()).isEqualTo("2.5");
        assertThat(((Property) ((SubmodelElementCollection) coll.getValue().get(1)).getValue().get(0)).getValue())
                .isEqualTo("true");
        var list = (SubmodelElementList) element(result, "ListProps");
        assertThat(list.getValue()).extracting(e -> ((Property) e).getValue()).containsExactly("7", null, "2");
        assertThat(((Property) element(result, "PString")).getValue()).isEqualTo("hello");
        assertThat(reference).isEqualTo(allTypes());
    }

    @Test
    void appliesTheBareValueOfOneElement() {
        var reference = property("P", DataTypeDefXsd.INT, "1");

        DefaultProperty result = mapper.applyValues(reference, ValueOnly.parse("5000"));

        assertThat(result.getValue()).isEqualTo("5000");
        assertThat(result.getIdShort()).isEqualTo("P");
        assertThat(reference.getValue()).isEqualTo("1");
    }

    @Test
    void appliesAnObjectKeyedByIdShortToAListOfElements() {
        var reference = List.of(property("out1", DataTypeDefXsd.INT, null), property("out2", DataTypeDefXsd.STRING, "x"));

        var result = mapper.applyValues(reference, ValueOnly.parse("{\"out1\":5002}"));

        assertThat(result).extracting(e -> ((Property) e).getValue()).containsExactly("5002", "x");
        assertThat(reference.get(0).getValue()).isNull();
    }

    @Test
    void appliesEveryCompositeValue() {
        var values = ValueOnly.parse("""
                {
                  "Mlp": [{"en": "Bye"}],
                  "RangeInt": {"min": 1, "max": 2},
                  "Doc": {"contentType": "text/plain", "value": "/x.txt"},
                  "Lib": {"contentType": "text/plain", "value": "SGVsbG8="},
                  "Ref": {"type": "ExternalReference", "keys": [{"type": "GlobalReference", "value": "urn:new"}]},
                  "Rel": {"first": {"type": "ModelReference", "keys": [{"type": "Submodel", "value": "urn:a"}]}},
                  "Evt": {"observed": {"type": "ModelReference", "keys": [{"type": "Submodel", "value": "urn:b"}]}},
                  "ListColls": [{"System": "X"}, {"System": "Y"}]
                }""");

        var result = mapper.applyValues(allTypes(), values);

        assertThat(element(result, "Mlp")).isEqualTo(mlp("Mlp", "en", "Bye"));
        assertThat(element(result, "RangeInt")).isEqualTo(range("RangeInt", DataTypeDefXsd.INT, "1", "2"));
        assertThat(element(result, "Doc")).isEqualTo(file("Doc", "text/plain", "/x.txt"));
        assertThat(element(result, "Lib")).isEqualTo(blob("Lib", "text/plain", "Hello"));
        assertThat(element(result, "Ref")).isEqualTo(referenceElement("Ref", externalReference("urn:new")));
        var rel = (org.eclipse.digitaltwin.aas4j.v3.model.RelationshipElement) element(result, "Rel");
        assertThat(rel.getFirst().getKeys()).singleElement().satisfies(k -> assertThat(k.getValue()).isEqualTo("urn:a"));
        assertThat(rel.getSecond()).isEqualTo(modelReference("urn:x:sm:all", "PString"));
        var evt = (org.eclipse.digitaltwin.aas4j.v3.model.BasicEventElement) element(result, "Evt");
        assertThat(evt.getObserved().getKeys().get(0).getValue()).isEqualTo("urn:b");
        var listColls = (SubmodelElementList) element(result, "ListColls");
        assertThat(listColls.getValue()).extracting(c -> ((Property) ((SubmodelElementCollection) c).getValue().get(0)).getValue())
                .containsExactly("X", "Y");
    }

    @Test
    void appliesAnnotationsInEveryForm() {
        var objectForm = "{\"annotations\":{\"Weight\":8}}";
        var listForm = "{\"annotations\":[{\"AppliedRule\":\"R\"},{\"Weight\":9}]}";
        var basyxForm = "{\"annotation\":[{\"Weight\":\"10\"}]}";

        assertThat(weight(mapper.applyValues(annotatedRelationship("A"), ValueOnly.parse(objectForm)))).isEqualTo("8");
        var fromList = mapper.applyValues(annotatedRelationship("A"), ValueOnly.parse(listForm));
        assertThat(weight(fromList)).isEqualTo("9");
        assertThat(((Property) fromList.getAnnotations().get(0)).getValue()).isEqualTo("R");
        assertThat(weight(mapper.applyValues(annotatedRelationship("A"), ValueOnly.parse(basyxForm)))).isEqualTo("10");
    }

    @Test
    void roundTripsTheLegacyAnnotationKey() {
        var changed = mapper.applyValues(annotatedRelationship("A"), ValueOnly.parse("{\"annotations\":{\"Weight\":8}}"));

        for (var version : ApiVersion.values()) {
            var legacy = ValueOnlyMapper.forVersion(version).withLegacyAnnotationKey(true);
            var written = legacy.toValueOnly(changed);

            assertThat(written.root().has("annotation")).as(version.toString()).isTrue();
            assertThat(legacy.applyValues(annotatedRelationship("A"), written)).as(version.toString()).isEqualTo(changed);
            assertThat(legacy.applyValues(allTypes(), legacy.toValueOnly(allTypes()))).as(version.toString())
                    .isEqualTo(allTypes());
        }
        assertThat(weight(changed)).isEqualTo("8");
    }

    private static String weight(AnnotatedRelationshipElement element) {
        return ((Property) element.getAnnotations().get(1)).getValue();
    }

    @Test
    void appliesEntityValuesInEveryForm() {
        var v31 = ValueOnly.parse("""
                {"statements": {"MaxRotationSpeed": 6000},
                 "entityType": "CoManagedEntity",
                 "globalAssetId": "urn:asset:new",
                 "specificAssetIds": [{"serial": "sn-2"}, {"name": "vendor", "value": "other"}]}""");
        var v30 = ValueOnly.parse("""
                {"statements": [{"MaxRotationSpeed": "6001"}, {"Name": [{"de": "Unter"}]}]}""");

        Entity fromV31 = mapper.applyValues(entity("E"), v31);
        Entity fromV30 = mapper.applyValues(entity("E"), v30);

        assertThat(((Property) fromV31.getStatements().get(0)).getValue()).isEqualTo("6000");
        assertThat(fromV31.getEntityType()).isEqualTo(EntityType.CO_MANAGED_ENTITY);
        assertThat(fromV31.getGlobalAssetId()).isEqualTo("urn:asset:new");
        assertThat(fromV31.getSpecificAssetIds()).containsExactly(
                new DefaultSpecificAssetId.Builder().name("serial").value("sn-2")
                        .semanticId(externalReference("urn:sem:serial")).build(),
                new DefaultSpecificAssetId.Builder().name("vendor").value("other").build());
        assertThat(((Property) fromV30.getStatements().get(0)).getValue()).isEqualTo("6001");
        assertThat(((MultiLanguageProperty) fromV30.getStatements().get(1)).getValue())
                .containsExactly(new DefaultLangStringTextType.Builder().language("de").text("Unter").build());
        assertThat(fromV30.getGlobalAssetId()).isEqualTo("urn:asset:sub:1");
    }

    @ParameterizedTest
    @EnumSource(ApiVersion.class)
    void roundTripsAnEntityWhoseAssetIdsHaveMetadata(ApiVersion version) {
        var versionMapper = ValueOnlyMapper.forVersion(version);
        var entity = entity("E");
        entity.getSpecificAssetIds().get(1).setSupplementalSemanticIds(List.of(externalReference("urn:sem:extra")));

        Entity result = versionMapper.applyValues(entity, versionMapper.toValueOnly(entity));

        assertThat(result).isEqualTo(entity);
        assertThat(result.getSpecificAssetIds().get(0).getSemanticId()).isEqualTo(externalReference("urn:sem:serial"));
    }

    @Test
    void keepsAssetIdMetadataByNameOrElseByIndex() {
        var values = ValueOnly.parse("""
                {"specificAssetIds": [{"vendor": "other"}, {"lot": "7", "externalSubjectId": null}, {"extra": "x"}]}""");

        Entity result = mapper.applyValues(entity("E"), values);

        assertThat(result.getSpecificAssetIds()).containsExactly(
                // same name: semanticId and externalSubjectId of "vendor"
                new DefaultSpecificAssetId.Builder().name("vendor").value("other")
                        .externalSubjectId(externalReference("urn:vendor")).build(),
                // no name match: metadata of the id at the same index ("vendor"), externalSubjectId cleared
                new DefaultSpecificAssetId.Builder().name("lot").value("7").build(),
                // neither: nothing to keep
                new DefaultSpecificAssetId.Builder().name("extra").value("x").build());
        var renamed = mapper.applyValues(entity("E"), ValueOnly.parse("{\"specificAssetIds\": [{\"lot\": \"7\"}]}"));
        assertThat(renamed.getSpecificAssetIds()).containsExactly(new DefaultSpecificAssetId.Builder().name("lot")
                .value("7").semanticId(externalReference("urn:sem:serial")).build());
    }

    @Test
    void appliesReferencesWithReferredSemanticId() {
        var reference = new org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference.Builder()
                .type(org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes.MODEL_REFERENCE)
                .keys(modelReference("urn:x:sm:all", "PInt").getKeys())
                .referredSemanticId(externalReference("urn:sem:1"))
                .build();
        var element = referenceElement("R", reference);

        assertThat(mapper.applyValues(referenceElement("R", null), mapper.toValueOnly(element))).isEqualTo(element);
    }

    @Test
    void readsAMultiLanguageObjectWithSeveralLanguages() {
        MultiLanguageProperty result = mapper.applyValues(mlp("M"), ValueOnly.parse("{\"de\":\"Hallo\",\"en\":\"Hello\"}"));

        assertThat(result).isEqualTo(mlp("M", "de", "Hallo", "en", "Hello"));
    }

    @Test
    void nullClearsValues() {
        var values = ValueOnly.parse("""
                {"PInt": null, "Mlp": null, "RangeInt": null, "Doc": null, "Lib": null, "Ref": null,
                 "Ent": {"globalAssetId": null, "specificAssetIds": null}}""");

        var result = mapper.applyValues(allTypes(), values);

        assertThat(((Property) element(result, "PInt")).getValue()).isNull();
        assertThat(((MultiLanguageProperty) element(result, "Mlp")).getValue()).isEmpty();
        assertThat(element(result, "RangeInt")).isEqualTo(range("RangeInt", DataTypeDefXsd.INT, null, null));
        assertThat(element(result, "Doc")).isEqualTo(file("Doc", "application/pdf", null));
        assertThat(((Blob) element(result, "Lib")).getValue()).isNull();
        assertThat(element(result, "Ref")).isEqualTo(referenceElement("Ref", null));
        var entity = (Entity) element(result, "Ent");
        assertThat(entity.getGlobalAssetId()).isNull();
        assertThat(entity.getSpecificAssetIds()).isEmpty();
        assertThat(entity.getStatements()).hasSize(2);
    }

    @Test
    void readsBlobValuesAsBase64() {
        Blob result = mapper.applyValues(blob("B", "application/octet-stream", null),
                ValueOnly.parse("{\"value\":\"VGhpcyBpcyBteSBibG9i\"}"));

        assertThat(new String(result.getValue(), StandardCharsets.UTF_8)).isEqualTo("This is my blob");
        assertThat(result.getContentType()).isEqualTo("application/octet-stream");
    }

    @Test
    void readsLineWrappedBase64BlobValues() {
        Blob result = mapper.applyValues(blob("B", "application/octet-stream", null),
                ValueOnly.parse("{\"value\":\"VGhpcyBp\\r\\ncyBteSBi\\nbG9i\\n\"}"));

        assertThat(new String(result.getValue(), StandardCharsets.UTF_8)).isEqualTo("This is my blob");
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "`{\"Nope\":1}`                                  | Nope       | no submodel element with idShort 'Nope' in the reference",
            "`{\"Coll\":{\"Nope\":1}}`                       | Coll.Nope  | no submodel element with idShort 'Nope' in the reference",
            "`{\"Op\":{}}`                                   | Op         | an Operation has no ValueOnly form",
            "`{\"Coll\":{\"InnerCap\":{}}}`                  | Coll.InnerCap | a Capability has no ValueOnly form",
            "`{\"PInt\":\"abc\"}`                            | PInt       | Property value 'abc' is not a valid xs:int",
            "`{\"PString\":42}`                              | PString    | is a number, which does not fit valueType xs:string",
            "`{\"PBool\":{}}`                                | PBool      | is an object",
            "`{\"ListProps\":[1,2,3,4]}`                     | ListProps[3] | the reference list has only 3 element(s)",
            "`{\"ListProps\":{}}`                            | ListProps  | expected a list",
            "`{\"Coll\":[]}`                                 | Coll       | expected an object keyed by idShort",
            "`{\"RangeInt\":{\"min\":1,\"avg\":2}}`          | RangeInt   | unexpected member 'avg'",
            "`{\"Mlp\":[\"de\"]}`                            | Mlp        | expected a {\"<language>\": \"<text>\"} object",
            "`{\"Mlp\":[{\"de\":1}]}`                        | Mlp        | text of language 'de' as a string",
            "`{\"Doc\":\"/x.pdf\"}`                          | Doc        | expected an object with contentType and value",
            "`{\"Lib\":{\"value\":\"This is my blob\"}}`     | Lib        | Blob value is not valid Base64",
            "`{\"Ref\":{\"keys\":[]}}`                       | Ref        | expected the value as a Reference with type and keys",
            "`{\"Ref\":{\"type\":\"Nope\",\"keys\":[]}}`     | Ref        | the value is not a valid Reference",
            "`{\"Rel\":{\"third\":null}}`                    | Rel        | unexpected member 'third'",
            "`{\"Rel\":null}`                                | Rel        | expected an object with first and second",
            "`{\"ARel\":{\"annotations\":{},\"annotation\":{}}}` | ARel   | both 'annotations' and 'annotation' are present",
            "`{\"ARel\":{\"annotations\":[{\"Weight\":1},{\"Weight\":2}]}}` | ARel.Weight | duplicate idShort 'Weight' in annotations",
            "`{\"Ent\":{\"entityType\":\"Managed\"}}`        | Ent        | unknown entityType 'Managed'",
            "`{\"Ent\":{\"specificAssetIds\":[{\"a\":\"1\",\"b\":\"2\"}]}}` | Ent | a specific asset id needs exactly one",
            "`{\"Ent\":{\"statements\":5}}`                  | Ent        | statements as an object or a list of objects",
            "`{\"Evt\":{\"observed\":\"x\"}}`                | Evt        | expected observed as a Reference with type and keys",
            "`{\"Ref\":{\"type\":\"ModelReference\",\"keys\":[{}]}}` | Ref | the value is not a valid Reference: key 0 must be an object with exactly type and value, found {}",
            "`{\"Ref\":{\"type\":\"ModelReference\",\"keys\":[]}}` | Ref   | the value is not a valid Reference: keys must not be empty",
            "`{\"Ref\":{\"type\":\"ModelReference\",\"keys\":[{\"type\":\"Submodel\",\"value\":\"x\"}],\"foo\":1}}` | Ref | the value is not a valid Reference: unexpected member 'foo'",
            "`{\"Ref\":{\"type\":\"ModelReference\",\"keys\":[{\"type\":\"Nope\",\"value\":\"x\"}]}}` | Ref | the value is not a valid Reference: unknown key type 'Nope' in key 0",
            "`{\"Ref\":{\"type\":\"ModelReference\",\"keys\":[{\"type\":\"Submodel\",\"value\":1}]}}` | Ref | the value is not a valid Reference: key 0 needs type and value as strings",
            "`{\"Ref\":{\"type\":\"ModelReference\",\"keys\":[{\"type\":\"Submodel\",\"value\":\"x\",\"x\":1}]}}` | Ref | key 0 must be an object with exactly type and value",
            "`{\"Ref\":{\"type\":\"ModelReference\",\"keys\":[\"x\"]}}` | Ref | key 0 must be an object with exactly type and value",
            "`{\"Rel\":{\"first\":{\"type\":\"ModelReference\",\"keys\":[{\"type\":\"Submodel\",\"value\":\"x\"}],\"referredSemanticId\":{\"type\":\"ExternalReference\",\"keys\":[]}}}}` | Rel | first is not a valid Reference: referredSemanticId: keys must not be empty",
            "`{\"Ent\":{\"specificAssetIds\":[{\"serial\":\"1\",\"externalSubjectId\":{\"type\":\"ExternalReference\",\"keys\":[{}]}}]}}` | Ent | externalSubjectId is not a valid Reference",
            "`{\"Ent\":{\"specificAssetIds\":[{\"name\":\"serial\",\"value\":\"1\",\"semanticId\":{\"type\":\"ExternalReference\",\"keys\":[]}}]}}` | Ent | semanticId is not a valid Reference: keys must not be empty",
            "`{\"Ent\":{\"specificAssetIds\":[{\"name\":\"serial\",\"value\":\"1\",\"supplementalSemanticIds\":[{\"type\":\"ExternalReference\",\"keys\":[]}]}]}}` | Ent | supplementalSemanticIds[0] is not a valid Reference",
            "`{\"Mlp\":[{\"de\":null}]}`                     | Mlp        | expected text of language 'de' as a string, found null",
            "`{\"Ent\":{\"specificAssetIds\":[{\"serial\":null}]}}` | Ent | expected specific asset id 'serial' as a string, found null",
            "`{\"Ent\":{\"specificAssetIds\":[{\"name\":null,\"value\":\"1\"}]}}` | Ent | expected specific asset id name as a string, found null",
            "`{\"Ent\":{\"specificAssetIds\":[{\"name\":\"serial\",\"value\":null}]}}` | Ent | expected specific asset id value as a string, found null"})
    void rejectsPayloadsThatDoNotFitTheReference(String json, String path, String message) {
        assertThatThrownBy(() -> mapper.applyValues(allTypes(), ValueOnly.parse(json)))
                .isInstanceOf(ValueOnlyMappingException.class)
                .hasMessageContaining(message)
                .extracting(e -> ((ValueOnlyMappingException) e).getIdShortPath()).isEqualTo(path);
    }

    @Test
    void rejectsANonObjectRootForSubmodels() {
        assertThatThrownBy(() -> mapper.applyValues(allTypes(), ValueOnly.parse("[1]")))
                .isInstanceOf(ValueOnlyMappingException.class)
                .hasMessage("At the root: expected an object keyed by idShort, found [1]");
    }

    @Test
    void submodelWithoutElementsAcceptsOnlyAnEmptyObject() {
        var metadataOnly = new org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel.Builder()
                .id("urn:x:meta").build();

        assertThat(mapper.applyValues(metadataOnly, ValueOnly.parse("{}")).getId()).isEqualTo("urn:x:meta");
        assertThatThrownBy(() -> mapper.applyValues(metadataOnly, ValueOnly.parse("{\"PInt\":1}")))
                .isInstanceOf(ValueOnlyMappingException.class)
                .hasMessageContaining("no submodel element with idShort 'PInt'");
    }

    @Test
    void rejectsNullArguments() {
        assertThatThrownBy(() -> mapper.applyValues(allTypes(), null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> mapper.applyValues((Submodel) null, ValueOnly.parse("{}")))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> mapper.applyValues(List.of(property("P", DataTypeDefXsd.INT, "1")), null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> mapper.applyValues((List<SubmodelElement>) null, ValueOnly.parse("{}")))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void skipsNullItemsOfTheReferenceListOnlyForNullPayloadItems() {
        var reference = list("L", AasSubmodelElements.PROPERTY);
        reference.setValue(new java.util.ArrayList<>(java.util.Arrays.asList(property(null, DataTypeDefXsd.INT, "1"), null)));

        SubmodelElementList result = mapper.applyValues(reference, ValueOnly.parse("[5,null]"));

        assertThat(result.getValue()).hasSize(2);
        assertThat(((Property) result.getValue().get(0)).getValue()).isEqualTo("5");
        assertThat(result.getValue().get(1)).isNull();
        assertThatThrownBy(() -> mapper.applyValues(reference, ValueOnly.parse("[5,6]")))
                .isInstanceOf(ValueOnlyMappingException.class)
                .hasMessage("At '[1]': the reference list has no element at this index (null), so it cannot take the value 6")
                .extracting(e -> ((ValueOnlyMappingException) e).getIdShortPath()).isEqualTo("[1]");
    }

    @Test
    void listItemsWithoutValueTypeUseTheValueTypeOfTheList() {
        var reference = new org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelElementList.Builder()
                .idShort("L").typeValueListElement(AasSubmodelElements.PROPERTY)
                .valueTypeListElement(DataTypeDefXsd.INT)
                .value(List.of(property(null, null, "1"), property(null, null, "2")))
                .build();

        SubmodelElementList result = mapper.applyValues(reference, ValueOnly.parse("[3,\"4\"]"));

        assertThat(result.getValue()).extracting(p -> ((Property) p).getValue()).containsExactly("3", "4");
        assertThatThrownBy(() -> mapper.applyValues(reference, ValueOnly.parse("[3,\"x\"]")))
                .isInstanceOf(ValueOnlyMappingException.class)
                .hasMessage("At '[1]': Property value 'x' is not a valid xs:int");
    }
}
