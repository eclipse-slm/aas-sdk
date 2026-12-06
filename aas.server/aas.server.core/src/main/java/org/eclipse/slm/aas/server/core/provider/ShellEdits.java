package org.eclipse.slm.aas.server.core.provider;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.slm.aas.core.json.AasJson;

import java.util.Optional;

/**
 * The helpers of the default methods of {@link WritableShellProvider}, package-private so that the public SPI does
 * not depend on the server's internal packages: a deep copy with an own AAS4J mapper (never the shared
 * {@code AasJson.mapper()}) and the submodel id of a reference.
 */
final class ShellEdits {

    private static final JsonMapper MAPPER = AasJson.create();

    private ShellEdits() {
    }

    /** A deep copy of the shell, so that a default method never changes the object the provider returned. */
    static AssetAdministrationShell copy(AssetAdministrationShell shell) {
        try {
            return MAPPER.readerFor(AssetAdministrationShell.class).readValue(
                    MAPPER.writerFor(AssetAdministrationShell.class).writeValueAsBytes(shell));
        } catch (JacksonException e) {
            throw new IllegalStateException("Cannot copy the Asset Administration Shell: " + e.getOriginalMessage(), e);
        }
    }

    /** The value of the first key if it is of type {@code Submodel}; empty for any other reference. */
    static Optional<String> submodelIdOf(Reference reference) {
        if (reference == null || reference.getKeys() == null || reference.getKeys().isEmpty()) {
            return Optional.empty();
        }
        var first = reference.getKeys().getFirst();
        return first != null && first.getType() == KeyTypes.SUBMODEL ? Optional.ofNullable(first.getValue())
                : Optional.empty();
    }
}
