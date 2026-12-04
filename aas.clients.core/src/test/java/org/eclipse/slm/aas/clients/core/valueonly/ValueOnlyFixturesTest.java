package org.eclipse.slm.aas.clients.core.valueonly;

import org.eclipse.digitaltwin.aas4j.v3.model.AasSubmodelElements;
import org.eclipse.digitaltwin.aas4j.v3.model.AnnotatedRelationshipElement;
import org.eclipse.digitaltwin.aas4j.v3.model.Blob;
import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.Entity;
import org.eclipse.digitaltwin.aas4j.v3.model.EntityType;
import org.eclipse.digitaltwin.aas4j.v3.model.File;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceElement;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementCollection;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementList;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAnnotatedRelationshipElement;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultBasicEventElement;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEntity;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultRelationshipElement;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel;
import org.eclipse.slm.aas.clients.core.http.AasJson;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.core.valueonly.TestElements.*;

/**
 * Payloads taken verbatim from IDTA-01001/IDTA-01002 and from BaSyx 2.0.0-milestone-15
 * ({@code src/test/resources/valueonly/}).
 */
class ValueOnlyFixturesTest {

    private final ValueOnlyMapper mapper = ValueOnlyMapper.create();

    private static SubmodelElement element(Submodel submodel, String idShort) {
        return submodel.getSubmodelElements().stream()
                .filter(e -> idShort.equals(e.getIdShort()))
                .findFirst().orElseThrow();
    }

    /** Template (no values) for the example of IDTA-01001 V3.1/V3.2 annex "ValueOnly-Serialization Example". */
    private static Submodel annexTemplate() {
        return new DefaultSubmodel.Builder()
                .id("urn:x:sm:annex")
                .submodelElements(List.of(
                        property("MyPropertyIdShortNumber", DataTypeDefXsd.INT, null),
                        property("MyPropertyIdShortString", DataTypeDefXsd.STRING, null),
                        property("MyPropertyIdShortBoolean", DataTypeDefXsd.BOOLEAN, null),
                        mlp("MyMultiLanguageProperty"),
                        range("MyRange", DataTypeDefXsd.INT, null, null),
                        file("MyFile", null, null),
                        blob("MyBlob", null, null),
                        new DefaultEntity.Builder().idShort("MyEntity")
                                .statements(property("MaxRotationSpeed", DataTypeDefXsd.INT, null)).build(),
                        referenceElement("MyReference", null),
                        new DefaultBasicEventElement.Builder().idShort("MyBasicEvent").build(),
                        new DefaultRelationshipElement.Builder().idShort("MyRelationship").build(),
                        new DefaultAnnotatedRelationshipElement.Builder().idShort("MyAnnotatedRelationship")
                                .annotations(property("AppliedRule", DataTypeDefXsd.STRING, null)).build(),
                        list("MySubmodelElementIntegerPropertyList", AasSubmodelElements.PROPERTY,
                                property(null, DataTypeDefXsd.INT, null), property(null, DataTypeDefXsd.INT, null),
                                property(null, DataTypeDefXsd.INT, null), property(null, DataTypeDefXsd.INT, null)),
                        list("MySubmodelElementFileList", AasSubmodelElements.FILE,
                                file(null, null, null), file(null, null, null)),
                        collection("MySubmodelElementCollection",
                                property("myStringElement", DataTypeDefXsd.STRING, null),
                                property("myIntegerElement", DataTypeDefXsd.INT, null),
                                property("myBooleanElement", DataTypeDefXsd.BOOLEAN, null))))
                .build();
    }

    @Test
    void appliesTheAnnexExampleOfIdta01001() {
        var result = mapper.applyValues(annexTemplate(), ValueOnly.parse(resource("idta-01001-annex-example.json")));

        assertThat(((Property) element(result, "MyPropertyIdShortNumber")).getValue()).isEqualTo("5000");
        assertThat(((Property) element(result, "MyPropertyIdShortBoolean")).getValue()).isEqualTo("true");
        assertThat(element(result, "MyMultiLanguageProperty")).isEqualTo(mlp("MyMultiLanguageProperty",
                "de", "Das ist ein deutscher Bezeichner", "en", "That's an English label"));
        assertThat(element(result, "MyRange")).isEqualTo(range("MyRange", DataTypeDefXsd.INT, "3", "15"));
        assertThat(element(result, "MyFile")).isEqualTo(file("MyFile", "application/pdf", "SafetyInstructions.pdf"));
        assertThat(new String(((Blob) element(result, "MyBlob")).getValue(), StandardCharsets.UTF_8))
                .isEqualTo("This is my blob");
        var entity = (Entity) element(result, "MyEntity");
        assertThat(entity.getEntityType()).isEqualTo(EntityType.SELF_MANAGED_ENTITY);
        assertThat(entity.getGlobalAssetId()).isEqualTo("http://customer.com/demo/asset/1/1/MySubAsset");
        assertThat(((Property) entity.getStatements().get(0)).getValue()).isEqualTo("5000");
        assertThat(((ReferenceElement) element(result, "MyReference")).getValue())
                .isEqualTo(modelReference("http://customer.com/demo/aas/1/1/1234859590", "MaxRotationSpeed"));
        // the annex still uses the V3.0 list form for annotations
        assertThat(((Property) ((AnnotatedRelationshipElement) element(result, "MyAnnotatedRelationship"))
                .getAnnotations().get(0)).getValue()).isEqualTo("TechnicalCurrentFlowDirection");
        assertThat(((SubmodelElementList) element(result, "MySubmodelElementIntegerPropertyList")).getValue())
                .extracting(p -> ((Property) p).getValue()).containsExactly("1", "2", "30", "50");
        assertThat(((SubmodelElementList) element(result, "MySubmodelElementFileList")).getValue())
                .extracting(f -> ((File) f).getValue())
                .containsExactly("https://myDomain/MyFirstFile.pdf", "https://myDomain/MySecondFile.pdf");
        assertThat(((SubmodelElementCollection) element(result, "MySubmodelElementCollection")).getValue())
                .extracting(p -> ((Property) p).getValue()).containsExactly("That’s a string", "5", "true");
    }

    @Test
    void writesTheAnnexExampleBackInTheV3_1Form() {
        var example = ValueOnly.parse(resource("idta-01001-annex-example.json"));
        var result = mapper.applyValues(annexTemplate(), example);

        var written = mapper.toValueOnly(result);

        // identical except for annotations, which the V3.1+ schema defines as one object
        var expected = new LinkedHashMap<>(((ValueNode.ObjectValue) example.root()).members());
        var annotated = new LinkedHashMap<>(((ValueNode.ObjectValue) expected.get("MyAnnotatedRelationship")).members());
        annotated.put("annotations", ValueNode.parse("{\"AppliedRule\":\"TechnicalCurrentFlowDirection\"}"));
        expected.put("MyAnnotatedRelationship", ValueNode.object(annotated));
        assertThat(written.root()).isEqualTo(ValueNode.object(expected));
    }

    @Test
    void roundTripsTheSerializationModifierExampleOfIdta01002() {
        var template = new DefaultSubmodel.Builder().id("http://i40.customer.com/type/1/1/7A7104BDAB57E184")
                .idShort("TechnicalData")
                .submodelElements(collection("RotationSpeed", property("MaxRotationSpeed", DataTypeDefXsd.INT, "0")))
                .build();
        var submodelValue = ValueOnly.parse("{\"RotationSpeed\":{\"MaxRotationSpeed\":5000}}");

        var result = mapper.applyValues(template, submodelValue);

        assertThat(mapper.toValueOnly(result)).isEqualTo(submodelValue);
        assertThat(mapper.toValueOnly(element(result, "RotationSpeed")).toJson()).isEqualTo("{\"MaxRotationSpeed\":5000}");
        var property = ((SubmodelElementCollection) element(result, "RotationSpeed")).getValue().get(0);
        assertThat(mapper.toValueOnly(property).toJson()).isEqualTo("5000");
    }

    @Test
    void appliesTheIdta01001ExamplesOfSingleElements() {
        assertThat(mapper.applyValues(list("Authors", AasSubmodelElements.PROPERTY,
                        property(null, DataTypeDefXsd.STRING, null), property(null, DataTypeDefXsd.STRING, null),
                        property(null, DataTypeDefXsd.STRING, null)),
                ValueOnly.parse("[\"Martha\",\"Jonathan\",\"Clark\"]")).getValue())
                .extracting(p -> ((Property) p).getValue()).containsExactly("Martha", "Jonathan", "Clark");
        var listOfLists = list("ListOfLists", AasSubmodelElements.SUBMODEL_ELEMENT_LIST,
                list(null, AasSubmodelElements.PROPERTY, property(null, DataTypeDefXsd.STRING, "A")),
                list(null, AasSubmodelElements.PROPERTY),
                list(null, AasSubmodelElements.PROPERTY, property(null, DataTypeDefXsd.STRING, "B"),
                        property(null, DataTypeDefXsd.STRING, "C")));
        assertThat(mapper.toValueOnly(listOfLists).toJson()).isEqualTo("[[\"A\"],[],[\"B\",\"C\"]]");
        assertThat(mapper.toValueOnly(blob("Library", "application/octet-stream", "This is my blob")).toJson())
                .isEqualTo("{\"contentType\":\"application/octet-stream\",\"value\":\"VGhpcyBpcyBteSBibG9i\"}");
    }

    private static Submodel basyxReference() throws Exception {
        return AasJson.mapper().readValue(resource("basyx-m15-submodel.json"), Submodel.class);
    }

    @Test
    void basyxBlobValuesAreNotBase64() throws Exception {
        assertThatThrownBy(() -> mapper.applyValues(basyxReference(), ValueOnly.parse(resource("basyx-m15-value.json"))))
                .isInstanceOf(ValueOnlyMappingException.class)
                .hasMessage("At 'Lib': Blob value is not valid Base64");
    }

    @Test
    void appliesTheBasyxSubmodelValue() throws Exception {
        var basyx = (ValueNode.ObjectValue) ValueNode.parse(resource("basyx-m15-value.json"));
        var withoutBlob = new LinkedHashMap<>(basyx.members());
        withoutBlob.remove("Lib");
        var reference = basyxReference();

        var result = mapper.applyValues(reference, ValueOnly.of(ValueNode.object(withoutBlob)));

        // BaSyx drops referredSemanticId from references; everything else comes back unchanged
        var refSem = (ReferenceElement) element(result, "RefSem");
        assertThat(refSem.getValue().getReferredSemanticId()).isNull();
        assertThat(((ReferenceElement) element(reference, "RefSem")).getValue().getReferredSemanticId()).isNotNull();
        for (var expected : reference.getSubmodelElements()) {
            if (!List.of("RefSem").contains(expected.getIdShort())) {
                assertThat(element(result, expected.getIdShort())).as(expected.getIdShort()).isEqualTo(expected);
            }
        }
    }

    @Test
    void readsBasyxStringPropertyValuesAndLegacyForms() {
        var basyx = ValueOnly.parse(resource("basyx-m15-value.json"));

        assertThat(basyx.get("PInt").asInt()).isEqualTo(5000);
        assertThat(basyx.get("PBool").asBoolean()).isTrue();
        assertThat(basyx.get("ARel.annotation[1].Weight").asInt()).isEqualTo(7);
        assertThat(basyx.get("Ent.statements[0].MaxRotationSpeed").asInt()).isEqualTo(5000);
        assertThat(basyx.get("Ent.specificAssetIds[0].serial").asText()).isEqualTo("sn-1");
        assertThat(basyx.get("PNull").isNull()).isTrue();
    }

    @Test
    void writesWhatBasyxAcceptsForPatchWithStringPropertyValues() throws Exception {
        var basyxMapper = ValueOnlyMapper.forVersion(ApiVersion.V3_0).withPropertyValuesAsStrings(true);
        var reference = basyxReference();

        // BaSyx milestone-15 answers 204 to these element bodies (checked with curl)
        assertThat(basyxMapper.toValueOnly(element(reference, "PInt")).toJson()).isEqualTo("\"5000\"");
        assertThat(basyxMapper.toValueOnly(element(reference, "Coll")).toJson())
                .isEqualTo("{\"Inner\":\"2.5\",\"Nested\":{\"Deep\":\"false\"}}");
        assertThat(basyxMapper.toValueOnly(element(reference, "RangeInt")).toJson()).isEqualTo("{\"min\":3,\"max\":15}");
        var annotated = basyxMapper.withLegacyAnnotationKey(true).toValueOnly(element(reference, "ARel"));
        assertThat(annotated.get("annotation").toJson())
                .isEqualTo("[{\"AppliedRule\":\"TechnicalCurrentFlowDirection\"},{\"Weight\":\"7\"}]");
    }
}
