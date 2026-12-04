package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;

import java.util.Objects;
import java.util.Optional;

/**
 * Base class for the common case "submodel type with an id prefix and an entity key": the submodel id is
 * {@code prefix + formatKey(key)}, e.g. {@code DeviceInfo-<uuid>}. The prefix is matched exactly and the rest is
 * parsed as a whole, so the key itself may contain {@code -}.
 *
 * <pre>{@code
 * class DeviceInfoProvider extends TypedSubmodelProvider<UUID> {
 *     DeviceInfoProvider() { super("DeviceInfo-"); }
 *     protected Optional<UUID> parseKey(String rest) { ... }          // invalid -> not this provider's id
 *     protected String formatKey(UUID key) { return key.toString(); }
 *     protected Optional<Submodel> generate(UUID key, RequestContext ctx) { ... }
 * }
 * provider.submodelId(resourceId);   // "DeviceInfo-<uuid>"
 * }</pre>
 *
 * @param <K> the entity key type
 */
public abstract class TypedSubmodelProvider<K> implements SubmodelProvider {

    private final String idPrefix;

    /**
     * @param idPrefix the prefix of every submodel id of this type, e.g. {@code DeviceInfo-}; not blank
     */
    protected TypedSubmodelProvider(String idPrefix) {
        Objects.requireNonNull(idPrefix, "idPrefix");
        if (idPrefix.isBlank()) {
            throw new IllegalArgumentException("idPrefix must not be blank");
        }
        this.idPrefix = idPrefix;
    }

    public final String idPrefix() {
        return idPrefix;
    }

    /** The submodel id of an entity: {@code idPrefix + formatKey(key)}. */
    public final String submodelId(K key) {
        return idPrefix + formatKey(Objects.requireNonNull(key, "key"));
    }

    /** The entity key of a submodel id, or empty if the id does not belong to this type. */
    public final Optional<K> key(String submodelId) {
        if (submodelId == null || !submodelId.startsWith(idPrefix)) {
            return Optional.empty();
        }
        return parseKey(submodelId.substring(idPrefix.length()));
    }

    /** {@code true} if the id has this provider's prefix and a parsable key. */
    @Override
    public boolean handles(String submodelId) {
        return key(submodelId).isPresent();
    }

    @Override
    public final Optional<Submodel> getSubmodel(String submodelId, RequestContext ctx) {
        return key(submodelId).flatMap(key -> generate(key, ctx));
    }

    /** Parses the part of the id after the prefix; empty if it is not a valid key (never throws). */
    protected abstract Optional<K> parseKey(String rest);

    /** Formats a key so that {@link #parseKey(String)} gives it back. */
    protected abstract String formatKey(K key);

    /** Generates the submodel of an entity, or empty if the entity does not exist. */
    protected abstract Optional<Submodel> generate(K key, RequestContext ctx);
}
