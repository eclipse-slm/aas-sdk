package org.eclipse.slm.aas.server.core.endpoint;

import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.slm.aas.server.core.provider.RequestContext;

import java.util.Objects;
import java.util.Optional;

/**
 * A change that a write through an {@link AasEndpoint} made, passed to its {@link AasChangeListener}s after the
 * provider call succeeded. Immutable; created by the SDK (tests use {@link #builder}). A final class with accessors
 * rather than a record, so that further properties can be added without breaking listeners.
 *
 * <p>Which write is reported as which {@link Type}:
 * <ul>
 *   <li>{@code POST /shells}: {@link Type#SHELL_CREATED}; {@code PUT /shells/{aasId}} and {@code PUT /aas}:
 *       {@link Type#SHELL_CREATED} if the provider created the shell, else {@link Type#SHELL_UPDATED};
 *       {@code PUT …/asset-information}: {@link Type#SHELL_UPDATED}; {@code DELETE /shells/{aasId}}:
 *       {@link Type#SHELL_DELETED}.</li>
 *   <li>{@code POST …/submodel-refs}: {@link Type#SUBMODEL_REFERENCE_ADDED}; {@code DELETE …/submodel-refs/{smId}}:
 *       {@link Type#SUBMODEL_REFERENCE_REMOVED}.</li>
 *   <li>{@code POST /submodels}: {@link Type#SUBMODEL_CREATED}; {@code PUT} of a submodel: {@link Type#SUBMODEL_CREATED}
 *       if the provider created it, else {@link Type#SUBMODEL_UPDATED}; {@code PATCH} of a submodel (also
 *       {@code $metadata} and {@code $value}): {@link Type#SUBMODEL_UPDATED}; {@code DELETE} of a submodel:
 *       {@link Type#SUBMODEL_DELETED}. Below a shell ({@code /shells/{aasId}/submodels/{smId}},
 *       {@code /aas/submodels/{smId}}) the event also has the {@link #shellId()}; the {@code DELETE} there is followed
 *       by {@link Type#SUBMODEL_REFERENCE_REMOVED} if the shell's own reference was removed with the submodel.</li>
 * </ul>
 * Writes of submodel elements, attachments, thumbnails and concept descriptions, and operation calls, are not
 * reported (they change nothing a registry describes); further types may be added in later versions, so a listener
 * ignores the types it does not know (a {@code switch} with a {@code default} branch).
 */
public final class AasChangeEvent {

    /** What changed. */
    public enum Type {
        /** A shell was created; has {@link #shellId()}. */
        SHELL_CREATED,
        /** A shell was replaced or its asset information changed; has {@link #shellId()}. */
        SHELL_UPDATED,
        /** A shell was deleted; has {@link #shellId()}. */
        SHELL_DELETED,
        /** A submodel was created; has {@link #submodelId()}, and {@link #shellId()} if written below a shell. */
        SUBMODEL_CREATED,
        /** A submodel was replaced or patched; has {@link #submodelId()}, and {@link #shellId()} below a shell. */
        SUBMODEL_UPDATED,
        /** A submodel was deleted; has {@link #submodelId()}, and {@link #shellId()} below a shell. */
        SUBMODEL_DELETED,
        /** A shell got a reference to a submodel; has {@link #shellId()} and {@link #submodelId()}. */
        SUBMODEL_REFERENCE_ADDED,
        /** A shell's own reference to a submodel was removed; has {@link #shellId()} and {@link #submodelId()}. */
        SUBMODEL_REFERENCE_REMOVED;

        /** Whether the type is about a shell itself ({@code SHELL_*}). */
        public boolean isShellChange() {
            return this == SHELL_CREATED || this == SHELL_UPDATED || this == SHELL_DELETED;
        }

        /** Whether the type is about a submodel itself ({@code SUBMODEL_CREATED/UPDATED/DELETED}). */
        public boolean isSubmodelChange() {
            return this == SUBMODEL_CREATED || this == SUBMODEL_UPDATED || this == SUBMODEL_DELETED;
        }

        /** Whether the type is about the submodel references of a shell ({@code SUBMODEL_REFERENCE_*}). */
        public boolean isReferenceChange() {
            return this == SUBMODEL_REFERENCE_ADDED || this == SUBMODEL_REFERENCE_REMOVED;
        }
    }

    private final Type type;
    private final AasEndpoint endpoint;
    private final RequestContext context;
    private final Optional<String> shellId;
    private final Optional<String> submodelId;
    private final Optional<Submodel> submodel;

    private AasChangeEvent(Builder builder) {
        this.type = builder.type;
        this.endpoint = builder.endpoint;
        this.context = builder.context;
        this.shellId = Optional.ofNullable(builder.shellId);
        this.submodelId = Optional.ofNullable(builder.submodelId);
        this.submodel = Optional.ofNullable(builder.submodel);
    }

    /**
     * Starts an event.
     *
     * @param endpoint the endpoint that served the write
     * @param context  the context of the request (path variables, external base URL, caller)
     */
    public static Builder builder(Type type, AasEndpoint endpoint, RequestContext context) {
        return new Builder(Objects.requireNonNull(type, "type"), Objects.requireNonNull(endpoint, "endpoint"),
                Objects.requireNonNull(context, "context"));
    }

    public Type type() {
        return type;
    }

    /** The endpoint that served the write; a listener shared by several endpoints tells them apart by it. */
    public AasEndpoint endpoint() {
        return endpoint;
    }

    /**
     * The context of the request: path variables, external base URL, caller, bearer token and request headers.
     * <b>Never log it or pass it on as it is:</b> the bearer token and header values (e.g. {@code Authorization}) are
     * the caller's credentials; its {@code toString()} leaves them out, use that or single fields.
     */
    public RequestContext context() {
        return context;
    }

    /**
     * The id of the shell: always for {@code SHELL_*} and {@code SUBMODEL_REFERENCE_*}; for {@code SUBMODEL_*} only if
     * the submodel was written below a shell.
     */
    public Optional<String> shellId() {
        return shellId;
    }

    /** The id of the submodel: always for {@code SUBMODEL_*} and {@code SUBMODEL_REFERENCE_*}, never for {@code SHELL_*}. */
    public Optional<String> submodelId() {
        return submodelId;
    }

    /**
     * The submodel after the change, if the one who reported the change passed it ({@link AasChangePublisher}); for
     * {@code SUBMODEL_DELETED} the submodel before the deletion, or at least its id and semantic id. Writes through
     * the endpoint do not set it: a listener that needs the content reads it from the endpoint's providers. Not part
     * of {@link #equals}.
     */
    public Optional<Submodel> submodel() {
        return submodel;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof AasChangeEvent other && type == other.type && endpoint == other.endpoint
                && context.equals(other.context) && shellId.equals(other.shellId)
                && submodelId.equals(other.submodelId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(type, System.identityHashCode(endpoint), context, shellId, submodelId);
    }

    @Override
    public String toString() {
        return "AasChangeEvent[" + type + shellId.map(id -> ", shellId=" + id).orElse("")
                + submodelId.map(id -> ", submodelId=" + id).orElse("") + ", endpoint=" + endpoint.basePath()
                + ", pathVariables=" + context.pathVariables() + "]";
    }

    /** Builder of {@link AasChangeEvent}. */
    public static final class Builder {

        private final Type type;
        private final AasEndpoint endpoint;
        private final RequestContext context;
        private String shellId;
        private String submodelId;
        private Submodel submodel;

        private Builder(Type type, AasEndpoint endpoint, RequestContext context) {
            this.type = type;
            this.endpoint = endpoint;
            this.context = context;
        }

        /** {@code null}: none. */
        public Builder shellId(String shellId) {
            this.shellId = shellId;
            return this;
        }

        /** {@code null}: none. */
        public Builder submodelId(String submodelId) {
            this.submodelId = submodelId;
            return this;
        }

        /** The submodel for {@link AasChangeEvent#submodel()}; {@code null}: none. Only for {@code SUBMODEL_*}. */
        public Builder submodel(Submodel submodel) {
            this.submodel = submodel;
            return this;
        }

        /**
         * @throws IllegalStateException if an id the type requires is missing, a shell event has a submodel id, or a
         *                               submodel is given that is not of a {@code SUBMODEL_*} event or has another id
         */
        public AasChangeEvent build() {
            if ((type.isShellChange() || type.isReferenceChange()) && shellId == null) {
                throw new IllegalStateException(type + " needs a shell id");
            }
            if ((type.isSubmodelChange() || type.isReferenceChange()) && submodelId == null) {
                throw new IllegalStateException(type + " needs a submodel id");
            }
            if (type.isShellChange() && submodelId != null) {
                throw new IllegalStateException(type + " has no submodel id");
            }
            if (submodel != null && (!type.isSubmodelChange() || !submodelId.equals(submodel.getId()))) {
                throw new IllegalStateException("The submodel of " + type + " must be the one of the submodel id");
            }
            return new AasChangeEvent(this);
        }
    }
}
