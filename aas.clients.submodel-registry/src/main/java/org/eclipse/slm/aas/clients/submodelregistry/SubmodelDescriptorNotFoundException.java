package org.eclipse.slm.aas.clients.submodelregistry;

import org.eclipse.slm.aas.clients.core.error.NotFoundException;

public class SubmodelDescriptorNotFoundException extends NotFoundException {

    private final String submodelId;

    public SubmodelDescriptorNotFoundException(String submodelId, NotFoundException source) {
        super("Submodel descriptor '" + submodelId + "' not found", source);
        this.submodelId = submodelId;
    }

    public String getSubmodelId() {
        return submodelId;
    }
}
