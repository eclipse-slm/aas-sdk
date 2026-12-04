package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultDataSpecificationIec61360;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEmbeddedDataSpecification;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultLangStringPreferredNameTypeIec61360;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.provider.ConceptDescriptionFilter;
import org.eclipse.slm.aas.server.core.provider.ConceptDescriptionProvider;
import org.eclipse.slm.aas.server.core.provider.RequestContext;

import java.util.List;
import java.util.Optional;

/**
 * Serves two concept descriptions, both listed (the SDK filters, sorts by id and pages) and uploaded to BaSyx:
 * {@link #TEMPERATURE_ID} (with {@code isCaseOf} {@link #TEMPERATURE_IRDI} and IEC 61360 content) and
 * {@link #PLAIN_ID} (without either).
 */
public class FixtureConceptDescriptionProvider implements ConceptDescriptionProvider {

    public static final String PLAIN_ID = "urn:aas-sdk:test:cd:plain";
    public static final String TEMPERATURE_ID = "urn:aas-sdk:test:cd:temperature";
    public static final String TEMPERATURE_IRDI = "0173-1#02-AAA001#001";
    public static final String IEC61360 =
            "https://admin-shell.io/DataSpecificationTemplates/DataSpecificationIec61360/3";

    private static final List<ConceptDescription> ALL = List.of(plain(), temperature());

    public static List<ConceptDescription> all() {
        return ALL;
    }

    public static Reference globalReference(String value) {
        return new DefaultReference.Builder().type(ReferenceTypes.EXTERNAL_REFERENCE)
                .keys(new DefaultKey.Builder().type(KeyTypes.GLOBAL_REFERENCE).value(value).build()).build();
    }

    private static ConceptDescription plain() {
        return new DefaultConceptDescription.Builder().id(PLAIN_ID).idShort("Plain").build();
    }

    private static ConceptDescription temperature() {
        return new DefaultConceptDescription.Builder().id(TEMPERATURE_ID).idShort("Temperature")
                .isCaseOf(globalReference(TEMPERATURE_IRDI))
                .embeddedDataSpecifications(new DefaultEmbeddedDataSpecification.Builder()
                        .dataSpecification(globalReference(IEC61360))
                        .dataSpecificationContent(new DefaultDataSpecificationIec61360.Builder()
                                .preferredName(new DefaultLangStringPreferredNameTypeIec61360.Builder()
                                        .language("en").text("Temperature").build())
                                .build())
                        .build())
                .build();
    }

    @Override
    public boolean handles(String conceptDescriptionId) {
        return ALL.stream().anyMatch(c -> c.getId().equals(conceptDescriptionId));
    }

    @Override
    public Optional<ConceptDescription> getConceptDescription(String conceptDescriptionId, RequestContext ctx) {
        return ALL.stream().filter(c -> c.getId().equals(conceptDescriptionId)).findFirst();
    }

    @Override
    public Page<ConceptDescription> listConceptDescriptions(ConceptDescriptionFilter filter, PageRequest page,
                                                            RequestContext ctx) {
        return new Page<>(ALL, Optional.empty());
    }
}
