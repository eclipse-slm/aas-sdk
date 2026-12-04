package org.eclipse.slm.aas.clients.core.valueonly;

/**
 * A ValueOnly payload does not fit the reference model (unknown idShort, wrong JSON type, value not valid for
 * the element's {@code valueType}, too many list items), or an aas4j element cannot be written as ValueOnly
 * (for example an Operation, or {@code "abc"} in an {@code xs:int} Property).
 */
public class ValueOnlyMappingException extends RuntimeException {

    private final String idShortPath;

    public ValueOnlyMappingException(String idShortPath, String message) {
        this(idShortPath, message, null);
    }

    public ValueOnlyMappingException(String idShortPath, String message, Throwable cause) {
        super((idShortPath == null || idShortPath.isEmpty() ? "At the root" : "At '" + idShortPath + "'")
                + ": " + message, cause);
        this.idShortPath = idShortPath == null ? "" : idShortPath;
    }

    /**
     * idShort path of the element where the problem was found, relative to the mapped submodel or element
     * (for example {@code "Coll.Nested[1].Deep"}); empty for the root itself.
     */
    public String getIdShortPath() {
        return idShortPath;
    }
}
