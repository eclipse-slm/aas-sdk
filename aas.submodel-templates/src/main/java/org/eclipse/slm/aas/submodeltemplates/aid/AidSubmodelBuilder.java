package org.eclipse.slm.aas.submodeltemplates.aid;

import org.eclipse.digitaltwin.aas4j.v3.model.AasSubmodelElements;
import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.Key;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.ModellingKind;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementCollection;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultQualifier;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReferenceElement;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelElementCollection;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelElementList;
import org.eclipse.slm.aas.model.SubmodelUtils;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/**
 * Builds an Asset Interfaces Description submodel (IDTA 02017 1.2) with one interface collection per
 * {@link AidInterfaceSpec}. It covers the subset that describes where an interface is reached and what it is for:
 * {@code title}, {@code EndpointMetadata} ({@code base}, {@code contentType}, {@code security},
 * {@code securityDefinitions}) and the properties of the interaction metadata: one {@code GET} form for HTTP
 * interfaces with a path, one property per data point.
 */
public final class AidSubmodelBuilder {

    /** The idShort of the submodel. */
    public static final String SUBMODEL_ID_SHORT = "AssetInterfacesDescription";

    /** The idShort of the property that carries the HTTP form of an interface with a path. */
    public static final String ENDPOINT_PROPERTY_ID_SHORT = "endpoint";

    private AidSubmodelBuilder() {
    }

    /**
     * The submodel with these interfaces.
     *
     * @throws IllegalArgumentException if there is no interface (the template requires at least one) or two
     *                                  interfaces have the same idShort
     */
    public static Submodel build(String submodelId, List<AidInterfaceSpec> interfaces) {
        Objects.requireNonNull(submodelId, "submodelId");
        if (interfaces == null || interfaces.isEmpty()) {
            throw new IllegalArgumentException("An AID submodel needs at least one interface");
        }
        var idShorts = new HashSet<String>();
        for (var spec : interfaces) {
            if (!idShorts.add(spec.idShort())) {
                throw new IllegalArgumentException("Duplicate interface idShort: " + spec.idShort());
            }
        }
        var elements = new ArrayList<SubmodelElement>();
        interfaces.forEach(spec -> elements.add(buildInterface(submodelId, spec)));
        return new DefaultSubmodel.Builder()
                .id(submodelId)
                .idShort(SUBMODEL_ID_SHORT)
                .kind(ModellingKind.INSTANCE)
                .semanticId(SubmodelUtils.generateSemanticId(AidSemantics.SUBMODEL))
                .submodelElements(elements)
                .build();
    }

    private static SubmodelElementCollection buildInterface(String submodelId, AidInterfaceSpec spec) {
        var supplemental = new ArrayList<Reference>();
        supplemental.add(SubmodelUtils.generateSemanticId(spec.protocol().bindingIri()));
        supplemental.add(SubmodelUtils.generateSemanticId(AidSemantics.THING_DESCRIPTION));
        spec.purposeIris().forEach(iri -> supplemental.add(SubmodelUtils.generateSemanticId(iri)));

        return new DefaultSubmodelElementCollection.Builder()
                .idShort(spec.idShort())
                .semanticId(SubmodelUtils.generateSemanticId(AidSemantics.INTERFACE))
                .supplementalSemanticIds(supplemental)
                .qualifiers(new ArrayList<>(spec.qualifiers()))
                .value(List.of(
                        property("title", AidSemantics.TITLE, spec.title()),
                        endpointMetadata(submodelId, spec),
                        interactionMetadata(spec)))
                .build();
    }

    private static SubmodelElementCollection endpointMetadata(String submodelId, AidInterfaceSpec spec) {
        var elements = new ArrayList<SubmodelElement>();
        elements.add(property("base", AidSemantics.BASE, spec.base()));
        if (spec.contentType() != null) {
            elements.add(property("contentType", AidSemantics.CONTENT_TYPE, spec.contentType()));
        }
        elements.add(new DefaultSubmodelElementList.Builder()
                .idShort("security")
                .semanticId(SubmodelUtils.generateSemanticId(AidSemantics.SECURITY))
                .typeValueListElement(AasSubmodelElements.REFERENCE_ELEMENT)
                .semanticIdListElement(SubmodelUtils.generateSemanticId(AidSemantics.SECURITY_DEFINITIONS))
                .value(List.of(new DefaultReferenceElement.Builder()
                        .semanticId(SubmodelUtils.generateSemanticId(AidSemantics.SECURITY_DEFINITIONS))
                        .value(securityReference(submodelId, spec))
                        .build()))
                .build());
        elements.add(new DefaultSubmodelElementCollection.Builder()
                .idShort("securityDefinitions")
                .semanticId(SubmodelUtils.generateSemanticId(AidSemantics.SECURITY_DEFINITIONS))
                .value(List.of(new DefaultSubmodelElementCollection.Builder()
                        .idShort(spec.security().idShort())
                        .semanticId(SubmodelUtils.generateSemanticId(spec.security().semanticId()))
                        .value(List.of(property("scheme", AidSemantics.SECURITY_SCHEME, spec.security().scheme())))
                        .build()))
                .build());
        return new DefaultSubmodelElementCollection.Builder()
                .idShort("EndpointMetadata")
                .semanticId(SubmodelUtils.generateSemanticId(AidSemantics.ENDPOINT_METADATA))
                .value(elements)
                .build();
    }

    private static Reference securityReference(String submodelId, AidInterfaceSpec spec) {
        return new DefaultReference.Builder()
                .type(ReferenceTypes.MODEL_REFERENCE)
                .keys(List.of(
                        key(KeyTypes.SUBMODEL, submodelId),
                        key(KeyTypes.SUBMODEL_ELEMENT_COLLECTION, spec.idShort()),
                        key(KeyTypes.SUBMODEL_ELEMENT_COLLECTION, "EndpointMetadata"),
                        key(KeyTypes.SUBMODEL_ELEMENT_COLLECTION, "securityDefinitions"),
                        key(KeyTypes.SUBMODEL_ELEMENT_COLLECTION, spec.security().idShort())))
                .build();
    }

    private static SubmodelElementCollection interactionMetadata(AidInterfaceSpec spec) {
        var elements = new ArrayList<SubmodelElement>();
        var properties = new ArrayList<SubmodelElement>();
        if (spec.protocol().isHttp() && spec.path() != null) {
            var form = new ArrayList<SubmodelElement>();
            form.add(property("href", AidSemantics.HREF, spec.path()));
            if (spec.contentType() != null) {
                form.add(property("contentType", AidSemantics.CONTENT_TYPE, spec.contentType()));
            }
            form.add(property("htv_methodName", AidSemantics.HTTP_METHOD_NAME, "GET"));
            properties.add(propertyDefinition(ENDPOINT_PROPERTY_ID_SHORT, List.of(), form));
        }
        for (var dataPoint : spec.dataPoints()) {
            var definition = new ArrayList<SubmodelElement>();
            if (dataPoint.valueType() != null) {
                definition.add(property("type", AidSemantics.DATA_TYPE, dataPoint.valueType()));
            }
            if (dataPoint.unit() != null && !dataPoint.unit().isBlank()) {
                definition.add(property("unit", AidSemantics.UNIT, dataPoint.unit()));
            }
            var definitionCollection = propertyDefinition(dataPoint.idShort(), definition,
                    List.of(property("href", AidSemantics.HREF, dataPoint.address())));
            if (dataPoint.writable()) {
                definitionCollection.setQualifiers(List.of(new DefaultQualifier.Builder()
                        .type(AidSemantics.WRITABLE_QUALIFIER).valueType(DataTypeDefXsd.BOOLEAN).value("true").build()));
            }
            properties.add(definitionCollection);
        }
        if (!properties.isEmpty()) {
            elements.add(new DefaultSubmodelElementCollection.Builder()
                    .idShort("properties")
                    .semanticId(SubmodelUtils.generateSemanticId(AidSemantics.PROPERTY_AFFORDANCE))
                    .value(properties)
                    .build());
        }
        return new DefaultSubmodelElementCollection.Builder()
                .idShort("InteractionMetadata")
                .semanticId(SubmodelUtils.generateSemanticId(AidSemantics.INTERACTION_METADATA))
                .supplementalSemanticIds(List.of(SubmodelUtils.generateSemanticId(AidSemantics.INTERACTION_AFFORDANCE)))
                .value(elements)
                .build();
    }

    private static SubmodelElementCollection propertyDefinition(String idShort, List<SubmodelElement> definition,
                                                                List<SubmodelElement> form) {
        var value = new ArrayList<SubmodelElement>(definition);
        value.add(new DefaultSubmodelElementCollection.Builder()
                .idShort("forms")
                .semanticId(SubmodelUtils.generateSemanticId(AidSemantics.FORMS))
                .value(form)
                .build());
        return new DefaultSubmodelElementCollection.Builder()
                .idShort(idShort)
                .semanticId(SubmodelUtils.generateSemanticId(AidSemantics.PROPERTY_DEFINITION))
                .supplementalSemanticIds(List.of(SubmodelUtils.generateSemanticId(AidSemantics.NAME)))
                .value(value)
                .build();
    }

    private static SubmodelElement property(String idShort, String semanticId, String value) {
        return new DefaultProperty.Builder()
                .idShort(idShort)
                .semanticId(SubmodelUtils.generateSemanticId(semanticId))
                .valueType(DataTypeDefXsd.STRING)
                .value(value)
                .build();
    }

    private static Key key(KeyTypes type, String value) {
        return new DefaultKey.Builder().type(type).value(value).build();
    }
}
