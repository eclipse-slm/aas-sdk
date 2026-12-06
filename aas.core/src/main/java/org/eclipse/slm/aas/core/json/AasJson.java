package org.eclipse.slm.aas.core.json;

import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;
import org.eclipse.digitaltwin.aas4j.v3.dataformat.json.JsonMapperFactory;
import org.eclipse.digitaltwin.aas4j.v3.dataformat.json.SimpleAbstractTypeResolverFactory;
import org.eclipse.slm.aas.core.valueonly.ValueOnlyJackson;

/**
 * Jackson mapper configured like aas4j's JSON (de)serializer: it knows the AAS model interfaces,
 * their default implementations and the AAS enum spelling, and ignores unknown properties. It also
 * (de)serializes {@code ValueOnly} and {@code ValueNode} exactly (see {@link ValueOnlyJackson}).
 *
 * <p>This is the mapper the SDK clients and the server use for AAS model JSON. {@link #mapper()} returns a shared
 * instance; Jackson 3 mappers are immutable, so customise with {@code mapper().rebuild()...build()} (or start from
 * {@link #create()}).
 */
public final class AasJson {

    private static final JsonMapper MAPPER = create();

    private AasJson() {
    }

    /** Shared, fully configured mapper. Use {@code mapper().rebuild()} to derive a customised one. */
    public static JsonMapper mapper() {
        return MAPPER;
    }

    /** Creates a new mapper with the same configuration. */
    public static JsonMapper create() {
        return new JsonMapperFactory().create(new SimpleAbstractTypeResolverFactory().create())
                .rebuild()
                // Jackson 3 sorts properties alphabetically by default; keep the declaration order of AAS4J
                // (e.g. "type" before "keys" in a Reference), as written by SDK 1.x and AAS4J 2.
                .disable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
                .disable(SerializationFeature.INDENT_OUTPUT)
                .addModule(ValueOnlyJackson.module())
                .build();
    }
}
