package org.eclipse.slm.aas.clients.submodelservice;

import org.eclipse.slm.aas.clients.core.valueonly.ValueNode;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;

import java.util.Optional;

/**
 * One page of {@code GET …/submodel-elements/$value}. From V3.0.4 on, {@code values} is one ValueOnly object keyed
 * by the idShorts of the elements on this page (e.g. {@code {"Temp": 21.5, "Coll": {...}}}); servers that follow
 * V3.0 to V3.0.3 send a list of the bare values instead.
 *
 * @param values     the values of this page; an empty object if the server sent none
 * @param nextCursor cursor of the next page, if there is one
 */
public record SubmodelElementsValuePage(ValueOnly values, Optional<String> nextCursor) {

    public SubmodelElementsValuePage {
        values = values == null ? ValueOnly.of(ValueNode.object(java.util.Map.of())) : values;
        nextCursor = nextCursor == null ? Optional.empty() : nextCursor;
    }

    public boolean hasNext() {
        return nextCursor.isPresent();
    }
}
