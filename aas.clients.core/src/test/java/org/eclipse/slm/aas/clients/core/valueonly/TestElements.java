package org.eclipse.slm.aas.clients.core.valueonly;

import org.eclipse.digitaltwin.aas4j.v3.model.AasSubmodelElements;
import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.EntityType;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAnnotatedRelationshipElement;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultBasicEventElement;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultBlob;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultCapability;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEntity;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultFile;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultLangStringTextType;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultMultiLanguageProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationVariable;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultRange;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReferenceElement;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultRelationshipElement;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSpecificAssetId;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelElementCollection;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelElementList;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** aas4j fixtures with every submodel element type (the same model as the BaSyx probe in the plan). */
final class TestElements {

    private TestElements() {
    }

    /** Text of a test resource below {@code src/test/resources/valueonly/}. */
    static String resource(String name) {
        try (var in = TestElements.class.getResourceAsStream("/valueonly/" + name)) {
            if (in == null) {
                throw new IllegalArgumentException("Missing test resource valueonly/" + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static DefaultProperty property(String idShort, DataTypeDefXsd type, String value) {
        return new DefaultProperty.Builder().idShort(idShort).valueType(type).value(value).build();
    }

    static Reference modelReference(String submodelId, String propertyIdShort) {
        return new DefaultReference.Builder()
                .type(ReferenceTypes.MODEL_REFERENCE)
                .keys(new DefaultKey.Builder().type(KeyTypes.SUBMODEL).value(submodelId).build())
                .keys(new DefaultKey.Builder().type(KeyTypes.PROPERTY).value(propertyIdShort).build())
                .build();
    }

    static Reference externalReference(String value) {
        return new DefaultReference.Builder()
                .type(ReferenceTypes.EXTERNAL_REFERENCE)
                .keys(new DefaultKey.Builder().type(KeyTypes.GLOBAL_REFERENCE).value(value).build())
                .build();
    }

    static DefaultMultiLanguageProperty mlp(String idShort, String... languageTextPairs) {
        var builder = new DefaultMultiLanguageProperty.Builder().idShort(idShort);
        for (var i = 0; i < languageTextPairs.length; i += 2) {
            builder.value(new DefaultLangStringTextType.Builder()
                    .language(languageTextPairs[i]).text(languageTextPairs[i + 1]).build());
        }
        return builder.build();
    }

    static DefaultRange range(String idShort, DataTypeDefXsd type, String min, String max) {
        return new DefaultRange.Builder().idShort(idShort).valueType(type).min(min).max(max).build();
    }

    static DefaultFile file(String idShort, String contentType, String value) {
        return new DefaultFile.Builder().idShort(idShort).contentType(contentType).value(value).build();
    }

    static DefaultBlob blob(String idShort, String contentType, String text) {
        return new DefaultBlob.Builder().idShort(idShort).contentType(contentType)
                .value(text == null ? null : text.getBytes(StandardCharsets.UTF_8)).build();
    }

    static DefaultReferenceElement referenceElement(String idShort, Reference value) {
        return new DefaultReferenceElement.Builder().idShort(idShort).value(value).build();
    }

    static DefaultRelationshipElement relationship(String idShort) {
        return new DefaultRelationshipElement.Builder().idShort(idShort)
                .first(modelReference("urn:x:sm:all", "PInt"))
                .second(modelReference("urn:x:sm:all", "PString"))
                .build();
    }

    static DefaultAnnotatedRelationshipElement annotatedRelationship(String idShort) {
        return new DefaultAnnotatedRelationshipElement.Builder().idShort(idShort)
                .first(modelReference("urn:x:sm:all", "PInt"))
                .second(modelReference("urn:x:sm:all", "PString"))
                .annotations(property("AppliedRule", DataTypeDefXsd.STRING, "TechnicalCurrentFlowDirection"))
                .annotations(property("Weight", DataTypeDefXsd.INT, "7"))
                .build();
    }

    static DefaultEntity entity(String idShort) {
        return new DefaultEntity.Builder().idShort(idShort)
                .entityType(EntityType.SELF_MANAGED_ENTITY)
                .globalAssetId("urn:asset:sub:1")
                .specificAssetIds(new DefaultSpecificAssetId.Builder().name("serial").value("sn-1")
                        .semanticId(externalReference("urn:sem:serial")).build())
                .specificAssetIds(new DefaultSpecificAssetId.Builder().name("vendor").value("acme")
                        .externalSubjectId(externalReference("urn:vendor")).build())
                .statements(property("MaxRotationSpeed", DataTypeDefXsd.INT, "5000"))
                .statements(mlp("Name", "en", "Sub"))
                .build();
    }

    static DefaultBasicEventElement basicEvent(String idShort) {
        return new DefaultBasicEventElement.Builder().idShort(idShort)
                .observed(modelReference("urn:x:sm:all", "PInt"))
                .build();
    }

    static DefaultSubmodelElementCollection collection(String idShort, SubmodelElement... children) {
        return new DefaultSubmodelElementCollection.Builder().idShort(idShort).value(List.of(children)).build();
    }

    static DefaultSubmodelElementList list(String idShort, AasSubmodelElements type, SubmodelElement... items) {
        return new DefaultSubmodelElementList.Builder().idShort(idShort).typeValueListElement(type)
                .value(List.of(items)).build();
    }

    static DefaultOperation operation(String idShort) {
        return new DefaultOperation.Builder().idShort(idShort)
                .inputVariables(new DefaultOperationVariable.Builder()
                        .value(property("in1", DataTypeDefXsd.INT, null)).build())
                .build();
    }

    static DefaultCapability capability(String idShort) {
        return new DefaultCapability.Builder().idShort(idShort).build();
    }

    /** One element of every type, nested collections and lists, plus elements without value. */
    static Submodel allTypes() {
        return new DefaultSubmodel.Builder()
                .id("urn:x:sm:all")
                .idShort("AllTypes")
                .submodelElements(List.of(
                        property("PString", DataTypeDefXsd.STRING, "hello"),
                        property("PInt", DataTypeDefXsd.INT, "5000"),
                        property("PDecimal", DataTypeDefXsd.DECIMAL, "100000.00"),
                        property("PDouble", DataTypeDefXsd.DOUBLE, "2.5"),
                        property("PBool", DataTypeDefXsd.BOOLEAN, "true"),
                        property("PDateTime", DataTypeDefXsd.DATE_TIME, "2000-01-01T14:23:00.66372+14:00"),
                        property("PNull", DataTypeDefXsd.INT, null),
                        mlp("Mlp", "de", "Hallo", "en", "Hello"),
                        mlp("MlpEmpty"),
                        range("RangeInt", DataTypeDefXsd.INT, "3", "15"),
                        range("RangeDate", DataTypeDefXsd.DATE, "2000-01-01", null),
                        file("Doc", "application/pdf", "/aasx/doc.pdf"),
                        file("DocEmpty", "application/pdf", null),
                        blob("Lib", "application/octet-stream", "This is my blob"),
                        referenceElement("Ref", externalReference("0173-1#02-BAA120#008")),
                        relationship("Rel"),
                        annotatedRelationship("ARel"),
                        entity("Ent"),
                        basicEvent("Evt"),
                        operation("Op"),
                        capability("Cap"),
                        collection("Coll",
                                property("Inner", DataTypeDefXsd.DOUBLE, "2.5"),
                                collection("Nested", property("Deep", DataTypeDefXsd.BOOLEAN, "false")),
                                capability("InnerCap")),
                        collection("CollEmpty"),
                        list("ListProps", AasSubmodelElements.PROPERTY,
                                property(null, DataTypeDefXsd.INT, "1"),
                                property(null, DataTypeDefXsd.INT, null),
                                property(null, DataTypeDefXsd.INT, "2")),
                        list("ListColls", AasSubmodelElements.SUBMODEL_ELEMENT_COLLECTION,
                                collection(null, property("System", DataTypeDefXsd.STRING, "ECLASS")),
                                collection(null, property("System", DataTypeDefXsd.STRING, "IEC CDD"))),
                        list("ListEmpty", AasSubmodelElements.PROPERTY),
                        list("ListOps", AasSubmodelElements.OPERATION, operation(null))))
                .build();
    }
}
