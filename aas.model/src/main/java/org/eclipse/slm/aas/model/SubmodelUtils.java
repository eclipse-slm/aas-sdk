package org.eclipse.slm.aas.model;

import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.LangStringTextType;
import org.eclipse.digitaltwin.aas4j.v3.model.Qualifier;
import org.eclipse.digitaltwin.aas4j.v3.model.QualifierKind;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultLangStringTextType;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultQualifier;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Helpers to build submodels with AAS4J: semantic ids, language strings, multiplicity qualifiers and categories.
 *
 * <p>Moved here from {@code org.eclipse.slm.aas.repositories.submodels.SubmodelUtils} of the removed
 * {@code aas.repositories} module; the static members are unchanged, but the class is now final with a private
 * constructor, so it can no longer be subclassed or instantiated. The qualifiers are shared AAS4J objects: copy them
 * before changing them.
 */
public final class SubmodelUtils {

    /** The multiplicity qualifier {@code ZeroToOne} of the IDTA submodel templates. */
    public final static Qualifier QUALIFIER_ZERO_TO_ONE = new DefaultQualifier.Builder()
            .kind(QualifierKind.CONCEPT_QUALIFIER)
            .type("Multiplicity")
            .valueType(DataTypeDefXsd.STRING)
            .value("ZeroToOne")
            .build();

    /** The multiplicity qualifier {@code One} of the IDTA submodel templates. */
    public final static Qualifier QUALIFIER_ONE = new DefaultQualifier.Builder()
            .kind(QualifierKind.CONCEPT_QUALIFIER)
            .type("Multiplicity")
            .valueType(DataTypeDefXsd.STRING)
            .value("One")
            .build();

    public final static String CATEGORY_CONSTANT = "CONSTANT";
    public final static String CATEGORY_PARAMETER = "PARAMETER";

    private SubmodelUtils() {
    }

    /** An external reference with one {@code GlobalReference} key of the value. */
    public static Reference generateSemanticId(String value) {
        return new DefaultReference.Builder()
                .type(ReferenceTypes.EXTERNAL_REFERENCE)
                .keys(new DefaultKey.Builder()
                        .type(KeyTypes.GLOBAL_REFERENCE)
                        .value(value)
                        .build())
                .build();
    }

    public static LangStringTextType generateLangString(String language, String text) {
        return new DefaultLangStringTextType.Builder().language(language).text(text).build();
    }

    /** A mutable list with one English language string. */
    public static List<LangStringTextType> generateEnglishDescription(String text) {
        return new ArrayList<>(Collections.singletonList(SubmodelUtils.generateLangString("en", text)));
    }
}
