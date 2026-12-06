package org.eclipse.slm.aas.core.valueonly;

import tools.jackson.databind.JacksonModule;

/**
 * Jackson support for {@link ValueOnly} and {@link ValueNode} fields in DTOs; registered in
 * {@code AasJson.create()}.
 *
 * <p><b>Internal:</b> used by the AAS SDK clients and server; not part of the public API and may change without notice.
 */
public final class ValueOnlyJackson {

    private ValueOnlyJackson() {
    }

    /** A new Jackson module that (de)serializes {@link ValueOnly} and every {@link ValueNode} type exactly. */
    public static JacksonModule module() {
        return new ValueOnlyJsonModule();
    }
}
