package org.eclipse.slm.aas.server.core.internal.model;

import org.eclipse.digitaltwin.aas4j.v3.model.Key;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.slm.aas.core.modifier.Modifiers.Level;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class ReferencesAndPathsTest {

    private final org.eclipse.digitaltwin.aas4j.v3.model.Submodel submodel = TestSubmodels.nameplate();

    @Test
    void submodelReferenceIsAModelReferenceWithOneKey() {
        var reference = References.ofSubmodel("urn:x");

        assertThat(reference.getType()).isEqualTo(ReferenceTypes.MODEL_REFERENCE);
        assertThat(reference.getKeys()).extracting(Key::getType, Key::getValue)
                .containsExactly(tuple(KeyTypes.SUBMODEL, "urn:x"));
    }

    @Test
    void elementReferenceFollowsThePathWithTypedKeysAndIndices() {
        var nested = IdShortPath.parse("Nameplate.Address.City");
        var item = IdShortPath.parse("Readings[1]");

        assertThat(References.ofElement(submodel.getId(), nested, nested.resolve(submodel).orElseThrow()).getKeys())
                .extracting(Key::getType, Key::getValue)
                .containsExactly(tuple(KeyTypes.SUBMODEL, "urn:test:sm:nameplate"),
                        tuple(KeyTypes.SUBMODEL_ELEMENT_COLLECTION, "Nameplate"),
                        tuple(KeyTypes.SUBMODEL_ELEMENT_COLLECTION, "Address"), tuple(KeyTypes.PROPERTY, "City"));
        assertThat(References.ofElement(submodel.getId(), item, item.resolve(submodel).orElseThrow()).getKeys())
                .extracting(Key::getType, Key::getValue)
                .containsExactly(tuple(KeyTypes.SUBMODEL, "urn:test:sm:nameplate"),
                        tuple(KeyTypes.SUBMODEL_ELEMENT_LIST, "Readings"), tuple(KeyTypes.PROPERTY, "1"));
    }

    @Test
    void submodelPathsListEveryElementDeepOrTheTopLevelForCore() {
        assertThat(IdShortPaths.of(submodel, null)).containsExactly("Temperature", "Name", "Limits", "Nameplate",
                "Nameplate.Serial", "Nameplate.Address", "Nameplate.Address.City", "Readings", "Readings[0]",
                "Readings[1]", "Device", "Device.Status", "Image", "Reset");
        assertThat(IdShortPaths.of(submodel, Level.CORE)).containsExactly("Temperature", "Name", "Limits",
                "Nameplate", "Readings", "Device", "Image", "Reset");
    }

    @Test
    void elementPathsStartWithTheElementItself() {
        var path = IdShortPath.parse("Nameplate");
        var element = path.find(submodel).orElseThrow();

        assertThat(IdShortPaths.of(element, path, Level.DEEP)).containsExactly("Nameplate", "Nameplate.Serial",
                "Nameplate.Address", "Nameplate.Address.City");
        assertThat(IdShortPaths.of(element, path, Level.CORE)).containsExactly("Nameplate", "Nameplate.Serial",
                "Nameplate.Address");
    }
}
