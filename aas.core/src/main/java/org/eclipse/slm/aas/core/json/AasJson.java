package org.eclipse.slm.aas.core.json;

import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.eclipse.digitaltwin.aas4j.v3.dataformat.json.JsonMapperFactory;
import org.eclipse.digitaltwin.aas4j.v3.dataformat.json.SimpleAbstractTypeResolverFactory;
import org.eclipse.slm.aas.core.valueonly.ValueOnlyJackson;

/**
 * Jackson mapper configured like aas4j's JSON (de)serializer: it knows the AAS model interfaces,
 * their default implementations and the AAS enum spelling, and ignores unknown properties. It also
 * (de)serializes {@code ValueOnly} and {@code ValueNode} exactly (see {@link ValueOnlyJackson}).
 *
 * <p>This is the mapper the SDK clients and the server use for AAS model JSON. {@link #mapper()} returns a shared
 * instance that must not be reconfigured; call {@code copy()} on it (or {@link #create()}) for customisation.
 */
public final class AasJson {

    private static final JsonMapper MAPPER = create();

    private AasJson() {
    }

    /** Shared, fully configured mapper. Do not reconfigure it; use {@code mapper().copy()} to customise. */
    public static JsonMapper mapper() {
        return MAPPER;
    }

    /** Creates a new, independently configurable mapper with the same configuration. */
    public static JsonMapper create() {
        var mapper = new JsonMapperFactory().create(new SimpleAbstractTypeResolverFactory().create());
        mapper.disable(SerializationFeature.INDENT_OUTPUT);
        mapper.registerModule(ValueOnlyJackson.module());
        return mapper;
    }
}
