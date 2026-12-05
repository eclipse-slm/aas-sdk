package org.eclipse.slm.aas.server.core.internal.json;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.core.paging.PagedResultDto;
import org.eclipse.slm.aas.core.paging.PagedValueResultDto;
import org.eclipse.slm.aas.core.paging.PagingMetadata;
import org.eclipse.slm.aas.core.valueonly.ValueOnly;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Optional;

/**
 * The server's JSON writer: its own instance of the AAS4J mapper of {@link AasJson} (never the application's
 * {@code ObjectMapper}, and never the shared {@code AasJson.mapper()}, which callers could reconfigure).
 *
 * <p>Model objects are always written through a writer for their <em>declared</em> AAS type
 * ({@code writerFor(Submodel.class)}, {@code PagedResultDto<SubmodelElement>}): AAS4J adds {@code modelType} only
 * for the declared interface type, so a plain {@code List<Submodel>} or {@code PagedResultDto<T>} with an erased
 * {@code T} would lose it.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class AasServerJson {

    private static final AasServerJson SHARED = new AasServerJson();

    private final JsonMapper mapper = AasJson.create();

    private AasServerJson() {
    }

    public static AasServerJson shared() {
        return SHARED;
    }

    /** Writes {@code value} as its declared type, e.g. {@code write(submodel, Submodel.class)}. */
    public <T> byte[] write(T value, Class<? super T> declaredType) {
        try {
            return mapper.writerFor(declaredType).writeValueAsBytes(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialise " + declaredType.getSimpleName() + ": "
                    + e.getOriginalMessage(), e);
        }
    }

    /** Writes a list whose items are written as {@code itemType}, e.g. the {@code $path} list of strings. */
    public <T> byte[] writeList(List<T> items, Class<T> itemType) {
        try {
            return mapper.writerFor(mapper.getTypeFactory().constructCollectionType(List.class, itemType))
                    .writeValueAsBytes(items);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialise list of " + itemType.getSimpleName() + ": "
                    + e.getOriginalMessage(), e);
        }
    }

    /** Writes the paging envelope {@code {"paging_metadata":{…},"result":[…]}} with items of type {@code itemType}. */
    public <T> byte[] writePage(List<T> items, Optional<String> nextCursor, Class<T> itemType) {
        var dto = new PagedResultDto<>(new PagingMetadata(nextCursor.orElse(null), null), items);
        try {
            return mapper.writerFor(mapper.getTypeFactory().constructParametricType(PagedResultDto.class, itemType))
                    .writeValueAsBytes(dto);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialise page of " + itemType.getSimpleName() + ": "
                    + e.getOriginalMessage(), e);
        }
    }

    /** Writes the ValueOnly paging envelope {@code {"paging_metadata":{…},"result":<value>}}. */
    public byte[] writeValuePage(ValueOnly result, Optional<String> nextCursor) {
        return write(PagedValueResultDto.of(result, nextCursor), PagedValueResultDto.class);
    }

    /** Writes a ValueOnly tree exactly as {@link ValueOnly#toJson()}. */
    public byte[] writeValue(ValueOnly value) {
        return value.toJson().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    /**
     * Reads AAS JSON, e.g. a {@code SpecificAssetId} or {@code Reference} from a query parameter.
     *
     * @throws IllegalArgumentException if the text is not valid JSON of that type
     */
    public <T> T read(String json, Class<T> type) {
        try {
            return mapper.readerFor(type).readValue(json);
        } catch (IOException e) {
            throw new IllegalArgumentException("Not a valid " + type.getSimpleName() + " in AAS JSON", e);
        }
    }

    /**
     * Reads AAS JSON from a request body.
     *
     * @throws IllegalArgumentException if the bytes are not valid JSON of that type
     */
    public <T> T read(byte[] json, Class<T> type) {
        try {
            return mapper.readerFor(type).readValue(json);
        } catch (IOException e) {
            throw new IllegalArgumentException("Not a valid " + type.getSimpleName() + " in AAS JSON: "
                    + (e instanceof com.fasterxml.jackson.core.JsonProcessingException j ? j.getOriginalMessage()
                    : e.getMessage()), e);
        }
    }

    /**
     * Reads a JSON array of AAS objects.
     *
     * @throws IllegalArgumentException if the text is not a valid JSON array of that type
     */
    public <T> List<T> readList(String json, Class<T> itemType) {
        try {
            return mapper.readerFor(mapper.getTypeFactory().constructCollectionType(List.class, itemType))
                    .readValue(json);
        } catch (IOException e) {
            throw new IllegalArgumentException("Not a valid list of " + itemType.getSimpleName() + " in AAS JSON", e);
        }
    }

    /**
     * Reads a JSON tree with the server's mapper, e.g. the raw body of a {@code PATCH}, whose absent attributes must
     * stay absent (an AAS4J object would carry its defaults, such as {@code kind: Instance}).
     *
     * @throws IllegalArgumentException if the bytes are not valid JSON
     */
    public com.fasterxml.jackson.databind.JsonNode readTree(byte[] json) {
        try {
            return mapper.readTree(json);
        } catch (IOException e) {
            throw new IllegalArgumentException("Not valid JSON: "
                    + (e instanceof JsonProcessingException j ? j.getOriginalMessage() : e.getMessage()), e);
        }
    }

    /** The JSON tree of an AAS model object written as its declared type (with {@code modelType}). */
    public <T> com.fasterxml.jackson.databind.node.ObjectNode tree(T value, Class<? super T> declaredType) {
        try {
            return (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(
                    mapper.writerFor(declaredType).writeValueAsBytes(value));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot convert " + declaredType.getSimpleName(), e);
        }
    }

    /**
     * Reads an AAS model object from a JSON tree.
     *
     * @throws IllegalArgumentException if the tree is not valid JSON of that type
     */
    public <T> T fromTree(com.fasterxml.jackson.databind.JsonNode tree, Class<T> type) {
        try {
            return mapper.readerFor(type).readValue(tree);
        } catch (IOException e) {
            throw new IllegalArgumentException("Not a valid " + type.getSimpleName() + " in AAS JSON", e);
        }
    }

    /** A deep copy of an AAS model object, so that the server never modifies what a provider returned. */
    public <T> T copy(T value, Class<T> declaredType) {
        try {
            return mapper.readerFor(declaredType).readValue(mapper.writerFor(declaredType).writeValueAsBytes(value));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot copy " + declaredType.getSimpleName(), e);
        }
    }
}
