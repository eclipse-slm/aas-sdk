package org.eclipse.slm.aas.server.core.testing;

import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.EntityType;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultBlob;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEntity;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultLangStringTextType;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultMultiLanguageProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationVariable;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultRange;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelElementCollection;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelElementList;
import org.eclipse.digitaltwin.aas4j.v3.model.AasSubmodelElements;

import java.nio.charset.StandardCharsets;

/** Submodels for the core tests. */
public final class TestSubmodels {

    private TestSubmodels() {
    }

    /** A submodel with id {@code id}, idShort {@code idShort}, a semanticId key {@code semanticId} and no elements. */
    public static Submodel plain(String id, String idShort, String semanticId) {
        var builder = new DefaultSubmodel.Builder().id(id).idShort(idShort);
        if (semanticId != null) {
            builder.semanticId(new DefaultReference.Builder().type(ReferenceTypes.EXTERNAL_REFERENCE)
                    .keys(new DefaultKey.Builder().type(KeyTypes.GLOBAL_REFERENCE).value(semanticId).build())
                    .build());
        }
        return builder.build();
    }

    /**
     * {@code urn:test:sm:nameplate} with: {@code Temperature} (xs:double 21.5), {@code Name} (MLP en/de),
     * {@code Limits} (Range 0..100), {@code Nameplate} (collection: {@code Serial}, {@code Address} (collection:
     * {@code City})), {@code Readings} (list of xs:int 1, 2), {@code Device} (entity with statement {@code Status}),
     * {@code Image} (Blob "png"), {@code Reset} (operation with an input variable {@code Force}).
     */
    public static Submodel nameplate() {
        return new DefaultSubmodel.Builder()
                .id("urn:test:sm:nameplate")
                .idShort("Nameplate")
                .semanticId(new DefaultReference.Builder().type(ReferenceTypes.EXTERNAL_REFERENCE)
                        .keys(new DefaultKey.Builder().type(KeyTypes.GLOBAL_REFERENCE).value("urn:test:sem:nameplate")
                                .build())
                        .build())
                .submodelElements(property("Temperature", DataTypeDefXsd.DOUBLE, "21.5"))
                .submodelElements(new DefaultMultiLanguageProperty.Builder().idShort("Name")
                        .value(new DefaultLangStringTextType.Builder().language("en").text("Pump").build())
                        .value(new DefaultLangStringTextType.Builder().language("de").text("Pumpe").build())
                        .build())
                .submodelElements(new DefaultRange.Builder().idShort("Limits").valueType(DataTypeDefXsd.INT)
                        .min("0").max("100").build())
                .submodelElements(new DefaultSubmodelElementCollection.Builder().idShort("Nameplate")
                        .value(property("Serial", DataTypeDefXsd.STRING, "SN-1"))
                        .value(new DefaultSubmodelElementCollection.Builder().idShort("Address")
                                .value(property("City", DataTypeDefXsd.STRING, "Berlin"))
                                .build())
                        .build())
                .submodelElements(new DefaultSubmodelElementList.Builder().idShort("Readings")
                        .typeValueListElement(AasSubmodelElements.PROPERTY).valueTypeListElement(DataTypeDefXsd.INT)
                        .value(property(null, DataTypeDefXsd.INT, "1"))
                        .value(property(null, DataTypeDefXsd.INT, "2"))
                        .build())
                .submodelElements(new DefaultEntity.Builder().idShort("Device").entityType(EntityType.SELF_MANAGED_ENTITY)
                        .globalAssetId("urn:test:asset:1")
                        .statements(property("Status", DataTypeDefXsd.STRING, "ok"))
                        .build())
                .submodelElements(new DefaultBlob.Builder().idShort("Image").contentType("image/png")
                        .value("png".getBytes(StandardCharsets.UTF_8)).build())
                .submodelElements(new DefaultOperation.Builder().idShort("Reset")
                        .inputVariables(new DefaultOperationVariable.Builder()
                                .value(property("Force", DataTypeDefXsd.BOOLEAN, "false")).build())
                        .build())
                .build();
    }

    /**
     * {@code urn:test:sm:lenient} with idShorts the specification does not allow, which AAS4J accepts and a virtual
     * provider may publish: {@code 3abc}, {@code Name With Space}, a collection {@code Group 1} with a child
     * {@code Child 1}, and {@code bad.dot}, {@code bad[x]}, {@code a/b} and {@code $value}, which no path can address.
     */
    public static Submodel lenient() {
        return new DefaultSubmodel.Builder().id("urn:test:sm:lenient").idShort("Lenient")
                .submodelElements(property("3abc", DataTypeDefXsd.STRING, "digit"))
                .submodelElements(property("Name With Space", DataTypeDefXsd.STRING, "space"))
                .submodelElements(new DefaultSubmodelElementCollection.Builder().idShort("Group 1")
                        .value(property("Child 1", DataTypeDefXsd.STRING, "child")).build())
                .submodelElements(property("bad.dot", DataTypeDefXsd.STRING, "dot"))
                .submodelElements(property("bad[x]", DataTypeDefXsd.STRING, "bracket"))
                .submodelElements(property("a/b", DataTypeDefXsd.STRING, "slash"))
                .submodelElements(property("$value", DataTypeDefXsd.STRING, "representation"))
                .build();
    }

    /**
     * {@code urn:test:sm:attachments}: {@code Image} (Blob, image/png, bytes "png"), {@code Raw} (Blob without
     * content type), {@code Empty} (Blob without value), {@code Manual} (File), {@code Temperature} (Property) and
     * {@code Reset} (Operation).
     */
    public static Submodel attachments() {
        return new DefaultSubmodel.Builder().id("urn:test:sm:attachments").idShort("Attachments")
                .submodelElements(new DefaultBlob.Builder().idShort("Image").contentType("image/png")
                        .value("png".getBytes(StandardCharsets.UTF_8)).build())
                .submodelElements(new DefaultBlob.Builder().idShort("Raw")
                        .value(new byte[] {0, 1, (byte) 0xFF}).build())
                .submodelElements(new DefaultBlob.Builder().idShort("Empty").contentType("image/png").build())
                .submodelElements(new org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultFile.Builder()
                        .idShort("Manual").contentType("application/pdf").value("/docs/manual.pdf").build())
                .submodelElements(property("Temperature", DataTypeDefXsd.DOUBLE, "21.5"))
                .submodelElements(new DefaultOperation.Builder().idShort("Reset").build())
                .build();
    }

    /**
     * {@code urn:test:sm:operations}: {@code Add} (Operation with the int inputs {@code a}, {@code b} and the
     * output {@code sum}), {@code Calc.Add} (the same inside a collection) and {@code Temperature} (Property).
     */
    public static Submodel operations() {
        return new DefaultSubmodel.Builder().id("urn:test:sm:operations").idShort("Operations")
                .submodelElements(add())
                .submodelElements(new org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelElementCollection
                        .Builder().idShort("Calc").value(add()).build())
                .submodelElements(property("Temperature", DataTypeDefXsd.DOUBLE, "21.5"))
                .build();
    }

    private static DefaultOperation add() {
        return new DefaultOperation.Builder().idShort("Add")
                .inputVariables(java.util.List.of(variable("a"), variable("b")))
                .outputVariables(variable("sum"))
                .build();
    }

    private static org.eclipse.digitaltwin.aas4j.v3.model.OperationVariable variable(String idShort) {
        return new org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationVariable.Builder()
                .value(property(idShort, DataTypeDefXsd.INT, null)).build();
    }

    public static DefaultProperty property(String idShort, DataTypeDefXsd type, String value) {
        return new DefaultProperty.Builder().idShort(idShort).valueType(type).value(value).build();
    }
}
