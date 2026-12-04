package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;

import java.util.Objects;
import java.util.Optional;

/**
 * Base class for the common case "shell of an entity type with an id prefix and an entity key": the shell id is
 * {@code prefix + formatKey(key)}, e.g. {@code Resource_<uuid>}. The prefix is matched exactly and the rest is parsed
 * as a whole, so the key itself may contain the separator.
 *
 * <pre>{@code
 * class ResourceShellProvider extends TypedShellProvider<UUID> {
 *     ResourceShellProvider() { super("Resource_"); }
 *     protected Optional<UUID> parseKey(String rest) { ... }          // invalid -> not this provider's id
 *     protected String formatKey(UUID key) { return key.toString(); }
 *     protected Optional<AssetAdministrationShell> generate(UUID key, RequestContext ctx) { ... }
 * }
 * provider.shellId(resourceId);   // "Resource_<uuid>"
 * }</pre>
 *
 * @param <K> the entity key type
 */
public abstract class TypedShellProvider<K> implements ShellProvider {

    private final String idPrefix;

    /**
     * @param idPrefix the prefix of every shell id of this type, e.g. {@code Resource_}; not blank
     */
    protected TypedShellProvider(String idPrefix) {
        Objects.requireNonNull(idPrefix, "idPrefix");
        if (idPrefix.isBlank()) {
            throw new IllegalArgumentException("idPrefix must not be blank");
        }
        this.idPrefix = idPrefix;
    }

    public final String idPrefix() {
        return idPrefix;
    }

    /** The shell id of an entity: {@code idPrefix + formatKey(key)}. */
    public final String shellId(K key) {
        return idPrefix + formatKey(Objects.requireNonNull(key, "key"));
    }

    /** The entity key of a shell id, or empty if the id does not belong to this type. */
    public final Optional<K> key(String shellId) {
        if (shellId == null || !shellId.startsWith(idPrefix)) {
            return Optional.empty();
        }
        return parseKey(shellId.substring(idPrefix.length()));
    }

    /** {@code true} if the id has this provider's prefix and a parsable key. */
    @Override
    public boolean handles(String shellId) {
        return key(shellId).isPresent();
    }

    @Override
    public final Optional<AssetAdministrationShell> getShell(String shellId, RequestContext ctx) {
        return key(shellId).flatMap(key -> generate(key, ctx));
    }

    /** Parses the part of the id after the prefix; empty if it is not a valid key (never throws). */
    protected abstract Optional<K> parseKey(String rest);

    /** Formats a key so that {@link #parseKey(String)} gives it back. */
    protected abstract String formatKey(K key);

    /** Generates the shell of an entity, or empty if the entity does not exist. */
    protected abstract Optional<AssetAdministrationShell> generate(K key, RequestContext ctx);
}
