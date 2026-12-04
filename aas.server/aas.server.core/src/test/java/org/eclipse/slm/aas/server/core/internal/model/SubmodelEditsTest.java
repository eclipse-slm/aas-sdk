package org.eclipse.slm.aas.server.core.internal.model;

import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.Entity;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementCollection;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementList;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.error.ConflictException;
import org.eclipse.slm.aas.server.core.error.NotFoundException;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.PutResult;
import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SubmodelEditsTest {

    private final org.eclipse.digitaltwin.aas4j.v3.model.Submodel nameplate = TestSubmodels.nameplate();

    @Test
    void insertsIntoTheSubmodelCollectionsEntitiesAndListsOfACopy() {
        var top = SubmodelEdits.insert(nameplate, null, TestSubmodels.property("Pressure", DataTypeDefXsd.INT, "3"));
        assertThat(top.path()).hasToString("Pressure");
        assertThat(IdShortPath.parse("Pressure").find(top.submodel())).isPresent();
        assertThat(IdShortPath.parse("Pressure").find(nameplate)).isEmpty();

        var nested = SubmodelEdits.insert(nameplate, IdShortPath.parse("Nameplate.Address"),
                TestSubmodels.property("Zip", DataTypeDefXsd.STRING, "10115"));
        assertThat(nested.path()).hasToString("Nameplate.Address.Zip");
        assertThat(((SubmodelElementCollection) IdShortPath.parse("Nameplate.Address").find(nested.submodel())
                .orElseThrow()).getValue()).hasSize(2);

        var statement = SubmodelEdits.insert(nameplate, IdShortPath.parse("Device"),
                TestSubmodels.property("Mode", DataTypeDefXsd.STRING, "auto"));
        assertThat(((Entity) IdShortPath.parse("Device").find(statement.submodel()).orElseThrow()).getStatements())
                .hasSize(2);

        var item = SubmodelEdits.insert(nameplate, IdShortPath.parse("Readings"),
                TestSubmodels.property(null, DataTypeDefXsd.INT, "3"));
        assertThat(item.path()).hasToString("Readings[2]");
        assertThat(((SubmodelElementList) IdShortPath.parse("Readings").find(item.submodel()).orElseThrow())
                .getValue()).hasSize(3);
    }

    @Test
    void refusesDuplicatesMissingParentsAndNonContainers() {
        assertThatThrownBy(() -> SubmodelEdits.insert(nameplate, null,
                TestSubmodels.property("Temperature", DataTypeDefXsd.INT, "1")))
                .isInstanceOf(ConflictException.class).hasMessageContaining("Temperature");
        assertThatThrownBy(() -> SubmodelEdits.insert(nameplate, IdShortPath.parse("Missing"),
                TestSubmodels.property("A", DataTypeDefXsd.INT, "1"))).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> SubmodelEdits.insert(nameplate, IdShortPath.parse("Temperature"),
                TestSubmodels.property("A", DataTypeDefXsd.INT, "1"))).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> SubmodelEdits.insert(nameplate, null,
                TestSubmodels.property(null, DataTypeDefXsd.INT, "1"))).isInstanceOf(BadRequestException.class);
    }

    @Test
    void replacesOrAddsAndRemoves() {
        var replaced = SubmodelEdits.replace(nameplate, IdShortPath.parse("Nameplate.Serial"),
                TestSubmodels.property("Serial", DataTypeDefXsd.STRING, "SN-2"));
        assertThat(replaced.result()).isEqualTo(PutResult.REPLACED);
        assertThat(IdShortPath.parse("Nameplate.Serial").find(replaced.submodel()).orElseThrow())
                .extracting("value").isEqualTo("SN-2");

        var added = SubmodelEdits.replace(nameplate, IdShortPath.parse("Nameplate.Batch"),
                TestSubmodels.property("Batch", DataTypeDefXsd.STRING, "B-1"));
        assertThat(added.result()).isEqualTo(PutResult.CREATED);

        var item = SubmodelEdits.replace(nameplate, IdShortPath.parse("Readings[0]"),
                TestSubmodels.property(null, DataTypeDefXsd.INT, "7"));
        assertThat(IdShortPath.parse("Readings[0]").find(item.submodel()).orElseThrow()).extracting("value")
                .isEqualTo("7");
        assertThatThrownBy(() -> SubmodelEdits.replace(nameplate, IdShortPath.parse("Readings[5]"),
                TestSubmodels.property(null, DataTypeDefXsd.INT, "7"))).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> SubmodelEdits.replace(nameplate, IdShortPath.parse("Missing.A"),
                TestSubmodels.property("A", DataTypeDefXsd.INT, "7"))).isInstanceOf(NotFoundException.class);

        assertThat(SubmodelEdits.remove(nameplate, IdShortPath.parse("Nameplate.Address.City")).orElseThrow())
                .satisfies(s -> assertThat(IdShortPath.parse("Nameplate.Address.City").find(s)).isEmpty());
        assertThat(SubmodelEdits.remove(nameplate, IdShortPath.parse("Readings[1]")).orElseThrow())
                .satisfies(s -> assertThat(IdShortPath.parse("Readings[1]").find(s)).isEmpty());
        assertThat(SubmodelEdits.remove(nameplate, IdShortPath.parse("Missing"))).isEmpty();
        assertThat(SubmodelEdits.remove(nameplate, IdShortPath.parse("Readings[9]"))).isEmpty();
        assertThat(IdShortPath.parse("Nameplate.Address.City").find(nameplate)).isPresent();
    }
}
