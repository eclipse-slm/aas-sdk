package org.eclipse.slm.aas.server.core.internal.model;

import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;

/**
 * The strict idShort rule of the specification ({@code [A-Za-z][A-Za-z0-9_-]*}) for everything a client writes:
 * reads accept any idShort a provider publishes (see {@link IdShortPath#parse(String)}), writes do not let new ones
 * in. Items of a {@code SubmodelElementList} may have no idShort (AASd-120); if they have one, it must follow the rule
 * as well.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class IdShortRules {

    private IdShortRules() {
    }

    /** The idShort path of a write request; 400 if it does not follow the rule. */
    public static IdShortPath strictPath(IdShortPath path) {
        try {
            return IdShortPath.parseStrict(path.toString());
        } catch (IllegalArgumentException e) {
            throw new BadRequestException(e.getMessage(), e);
        }
    }

    /** Every idShort of the submodel and its elements; 400 at the first that does not follow the rule. */
    public static void requireStrict(Submodel submodel) {
        if (submodel.getIdShort() != null) {
            check(submodel.getIdShort());
        }
        if (submodel.getSubmodelElements() != null) {
            submodel.getSubmodelElements().forEach(e -> requireStrict(e, false));
        }
    }

    /**
     * Every idShort of the element and its descendants.
     *
     * @param listItem whether the element is an item of a list (its idShort may be absent)
     */
    public static void requireStrict(SubmodelElement element, boolean listItem) {
        if (element == null) {
            return;
        }
        if (element.getIdShort() != null || !listItem) {
            check(element.getIdShort());
        }
        var list = ElementTree.isList(element);
        ElementTree.children(element).forEach(child -> requireStrict(child, list));
    }

    private static void check(String idShort) {
        if (!IdShortPath.isStrictIdShort(idShort)) {
            throw new BadRequestException("Invalid idShort '" + idShort + "': expected [A-Za-z][A-Za-z0-9_-]*");
        }
    }
}
