package org.eclipse.slm.aas.clients.core.http;

import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.eclipse.digitaltwin.aas4j.v3.dataformat.json.JsonMapperFactory;
import org.eclipse.digitaltwin.aas4j.v3.dataformat.json.SimpleAbstractTypeResolverFactory;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnlyJackson;

/**
 * Jackson mapper configured like aas4j's JSON (de)serializer: it knows the AAS model interfaces,
 * their default implementations and the AAS enum spelling, and ignores unknown properties. It also
 * (de)serializes {@code ValueOnly} and {@code ValueNode} exactly (see {@link ValueOnlyJackson}).
 *
 * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
 */
public final class AasJson {

    private static final JsonMapper MAPPER = create();

    private AasJson() {
    }

    /** Shared, fully configured mapper. Do not reconfigure it. */
    public static JsonMapper mapper() {
        return MAPPER;
    }

    public static JsonMapper create() {
        var mapper = new JsonMapperFactory().create(new SimpleAbstractTypeResolverFactory().create());
        mapper.disable(SerializationFeature.INDENT_OUTPUT);
        mapper.registerModule(ValueOnlyJackson.module());
        return mapper;
    }
}
