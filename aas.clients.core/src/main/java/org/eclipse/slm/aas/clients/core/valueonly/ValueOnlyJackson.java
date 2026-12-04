package org.eclipse.slm.aas.clients.core.valueonly;

import com.fasterxml.jackson.databind.Module;

/**
 * Jackson support for {@link ValueOnly} and {@link ValueNode} fields in DTOs; registered in
 * {@code AasJson.create()}.
 *
 * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
 */
public final class ValueOnlyJackson {

    private ValueOnlyJackson() {
    }

    /** A new Jackson module that (de)serializes {@link ValueOnly} and every {@link ValueNode} type exactly. */
    public static Module module() {
        return new ValueOnlyJsonModule();
    }
}
