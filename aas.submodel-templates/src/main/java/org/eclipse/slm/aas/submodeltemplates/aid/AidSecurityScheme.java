package org.eclipse.slm.aas.submodeltemplates.aid;

import java.util.Arrays;
import java.util.Optional;

/** The security schemes {@link AidSubmodelBuilder} can describe, a subset of the WoT security vocabulary. */
public enum AidSecurityScheme {
    NOSEC("nosec", AidSemantics.NO_SECURITY_SCHEME),
    BASIC("basic", AidSemantics.BASIC_SECURITY_SCHEME),
    BEARER("bearer", AidSemantics.BEARER_SECURITY_SCHEME);

    private final String scheme;
    private final String semanticId;

    AidSecurityScheme(String scheme, String semanticId) {
        this.scheme = scheme;
        this.semanticId = semanticId;
    }

    /** The value of the {@code scheme} property, e.g. {@code nosec}. */
    public String scheme() {
        return scheme;
    }

    /** The idShort of the definition below {@code securityDefinitions}, e.g. {@code nosec_sc}. */
    public String idShort() {
        return scheme + "_sc";
    }

    public String semanticId() {
        return semanticId;
    }

    /** The scheme with this {@code scheme} value, if it is one of these. */
    public static Optional<AidSecurityScheme> ofScheme(String scheme) {
        return Arrays.stream(values()).filter(s -> s.scheme.equals(scheme)).findFirst();
    }
}
