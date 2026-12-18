package org.eclipse.slm.aas.submodeltemplates.aid;

import org.eclipse.digitaltwin.aas4j.v3.model.HasSemantics;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceElement;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementCollection;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementList;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Reads the interfaces of an Asset Interfaces Description submodel (IDTA 02017), whoever built it. Tolerant:
 * elements it does not know are ignored, elements are found by semantic id and, failing that, by the idShort of the
 * template. An interface without {@code base} cannot be reached and is skipped with the reason.
 */
public final class AidReader {

    private AidReader() {
    }

    /** The result of {@link #read}: the interfaces read and the ones skipped. */
    public record Result(List<AidInterface> interfaces, List<Skipped> skipped) {
    }

    /** An interface collection that was skipped, with the reason. */
    public record Skipped(String idShort, String reason) {
    }

    /** Whether the submodel is an AID submodel of any version ({@code .../AssetInterfacesDescription/...}). */
    public static boolean isAidSubmodel(Submodel submodel) {
        return semanticId(submodel).map(id -> id.startsWith("https://admin-shell.io/idta/AssetInterfacesDescription/"))
                .orElse(false);
    }

    public static Result read(Submodel submodel) {
        Objects.requireNonNull(submodel, "submodel");
        var interfaces = new ArrayList<AidInterface>();
        var skipped = new ArrayList<Skipped>();
        for (var element : nullToEmpty(submodel.getSubmodelElements())) {
            if (!(element instanceof SubmodelElementCollection collection) || !isInterface(collection)) {
                continue;
            }
            var endpoint = child(collection, AidSemantics.ENDPOINT_METADATA, "EndpointMetadata", SubmodelElementCollection.class);
            var base = endpoint.flatMap(e -> propertyValue(e, AidSemantics.BASE, "base"));
            if (base.isEmpty() || base.get().isBlank()) {
                skipped.add(new Skipped(collection.getIdShort(), "no base in EndpointMetadata"));
                continue;
            }
            interfaces.add(new AidInterface(
                    collection.getIdShort(),
                    propertyValue(collection, AidSemantics.TITLE, "title").orElse(null),
                    nullToEmpty(collection.getSupplementalSemanticIds()).stream()
                            .map(AidReader::firstKeyValue).flatMap(Optional::stream).toList(),
                    base.get(),
                    endpoint.flatMap(e -> propertyValue(e, AidSemantics.CONTENT_TYPE, "contentType")).orElse(null),
                    endpoint.map(AidReader::securitySchemes).orElse(List.of()),
                    child(collection, AidSemantics.INTERACTION_METADATA, "InteractionMetadata", SubmodelElementCollection.class)
                            .map(AidReader::hrefs).orElse(List.of()),
                    List.copyOf(nullToEmpty(collection.getQualifiers())),
                    child(collection, AidSemantics.INTERACTION_METADATA, "InteractionMetadata", SubmodelElementCollection.class)
                            .map(AidReader::dataPoints).orElse(List.of())));
        }
        return new Result(List.copyOf(interfaces), List.copyOf(skipped));
    }

    private static boolean isInterface(SubmodelElementCollection collection) {
        return semanticId(collection).map(AidSemantics.INTERFACE::equals).orElse(true);
    }

    /** The idShorts the {@code security} list refers to, i.e. the last key of each reference. */
    private static List<String> securitySchemes(SubmodelElementCollection endpoint) {
        return child(endpoint, AidSemantics.SECURITY, "security", SubmodelElementList.class)
                .map(list -> nullToEmpty(list.getValue()).stream()
                        .filter(ReferenceElement.class::isInstance)
                        .map(e -> ((ReferenceElement) e).getValue())
                        .filter(Objects::nonNull)
                        .map(r -> nullToEmpty(r.getKeys()))
                        .filter(keys -> !keys.isEmpty())
                        .map(keys -> keys.get(keys.size() - 1).getValue())
                        .toList())
                .orElse(List.of());
    }

    /** The property definitions below {@code properties} that {@link AidSubmodelBuilder} writes for data points. */
    private static List<AidDataPoint> dataPoints(SubmodelElementCollection interaction) {
        var result = new ArrayList<AidDataPoint>();
        var properties = child(interaction, AidSemantics.PROPERTY_AFFORDANCE, "properties", SubmodelElementCollection.class);
        for (var element : properties.map(SubmodelElementCollection::getValue).orElse(List.of())) {
            if (!(element instanceof SubmodelElementCollection definition)) {
                continue;
            }
            var forms = child(definition, AidSemantics.FORMS, "forms", SubmodelElementCollection.class);
            var address = forms.flatMap(f -> propertyValue(f, AidSemantics.HREF, "href"));
            var isHttpForm = forms.flatMap(f -> propertyValue(f, AidSemantics.HTTP_METHOD_NAME, "htv_methodName")).isPresent();
            if (address.isEmpty() || address.get().isBlank() || isHttpForm) {
                continue;
            }
            try {
                result.add(new AidDataPoint(definition.getIdShort(), address.get(),
                        propertyValue(definition, AidSemantics.DATA_TYPE, "type").orElse(null),
                        propertyValue(definition, AidSemantics.UNIT, "unit").orElse(null),
                        nullToEmpty(definition.getQualifiers()).stream().anyMatch(q -> AidSemantics.WRITABLE_QUALIFIER.equals(q.getType())
                                && "true".equalsIgnoreCase(q.getValue()))));
            } catch (IllegalArgumentException invalid) {
                // not one of ours (foreign AID): ignore
            }
        }
        return List.copyOf(result);
    }

    /** All {@code href}s of the forms below the interaction metadata, in document order. */
    private static List<String> hrefs(SubmodelElementCollection interaction) {
        var result = new ArrayList<String>();
        collectHrefs(interaction, result);
        return List.copyOf(result);
    }

    private static void collectHrefs(SubmodelElement element, List<String> result) {
        if (element instanceof Property property
                && (semanticId(property).map(AidSemantics.HREF::equals).orElse(false) || "href".equals(property.getIdShort()))
                && property.getValue() != null) {
            result.add(property.getValue());
        } else if (element instanceof SubmodelElementCollection collection) {
            nullToEmpty(collection.getValue()).forEach(e -> collectHrefs(e, result));
        } else if (element instanceof SubmodelElementList list) {
            nullToEmpty(list.getValue()).forEach(e -> collectHrefs(e, result));
        }
    }

    private static <T extends SubmodelElement> Optional<T> child(SubmodelElementCollection parent, String semanticId,
                                                                 String idShort, Class<T> type) {
        var children = nullToEmpty(parent.getValue()).stream().filter(type::isInstance).map(type::cast).toList();
        return children.stream().filter(c -> semanticId(c).map(semanticId::equals).orElse(false)).findFirst()
                .or(() -> children.stream().filter(c -> idShort.equals(c.getIdShort())).findFirst());
    }

    private static Optional<String> propertyValue(SubmodelElementCollection parent, String semanticId, String idShort) {
        return child(parent, semanticId, idShort, Property.class).map(Property::getValue);
    }

    private static Optional<String> semanticId(HasSemantics element) {
        return firstKeyValue(element.getSemanticId());
    }

    private static Optional<String> firstKeyValue(Reference reference) {
        if (reference == null || reference.getKeys() == null || reference.getKeys().isEmpty()) {
            return Optional.empty();
        }
        return Optional.ofNullable(reference.getKeys().get(0).getValue());
    }

    private static <T> List<T> nullToEmpty(List<T> list) {
        return list == null ? List.of() : list;
    }
}
