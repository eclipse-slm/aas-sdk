package org.eclipse.slm.aas.clients.submodelservice;

import org.eclipse.slm.aas.clients.core.error.NotFoundException;

/**
 * Thrown when the service answers 404 for an operation that addresses one submodel element by its idShort path
 * (get, put, patch, delete, its representations, attachment and invocation). Inside a repository or a shell, the
 * 404 may also mean that the submodel itself does not exist; the API does not say which.
 */
public class SubmodelElementNotFoundException extends NotFoundException {

    private final String idShortPath;

    /**
     * @param idShortPath the idShort path of the element, e.g. {@code Coll.List[0]}
     * @param source      the underlying 404 error; its status, messages and cause are preserved
     */
    public SubmodelElementNotFoundException(String idShortPath, NotFoundException source) {
        super("Submodel element '" + idShortPath + "' not found", source);
        this.idShortPath = idShortPath;
    }

    /** @return the idShort path of the element that was not found */
    public String getIdShortPath() {
        return idShortPath;
    }
}
