package org.eclipse.slm.aas.core.events;

import org.eclipse.slm.aas.core.events.SubmodelRepositoryTopics.Topic;
import org.eclipse.slm.aas.core.events.SubmodelRepositoryTopics.Type;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SubmodelRepositoryTopicsTest {

    @Test
    void buildsTheTopicsOfBasyxMilestone17() {
        // As captured from aas-environment 2.0.0-milestone-17 (repository name sm-repo)
        assertThat(SubmodelRepositoryTopics.topic("sm-repo", Type.CREATED)).isEqualTo("sm-repository/sm-repo/submodels/created");
        assertThat(SubmodelRepositoryTopics.topic("resource-management", Type.UPDATED))
                .isEqualTo("sm-repository/resource-management/submodels/updated");
        assertThat(SubmodelRepositoryTopics.topic("sm-repo", Type.DELETED)).isEqualTo("sm-repository/sm-repo/submodels/deleted");
        assertThat(SubmodelRepositoryTopics.allRepositoriesFilter()).isEqualTo("sm-repository/+/submodels/+");
    }

    @Test
    void parsesLifecycleTopics() {
        assertThat(SubmodelRepositoryTopics.parse("sm-repository/sm-repo/submodels/deleted"))
                .contains(new Topic("sm-repo", Type.DELETED));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "sm-repository/sm-repo/submodels/patched",
            "sm-repository/sm-repo/submodels/U00/submodelElements/a/updated",
            "sm-repository//submodels/created",
            "aas-repository/aas-repo/shells/created",
            "sm-repository/sm-repo/submodels",
            ""
    })
    void ignoresOtherTopics(String topic) {
        assertThat(SubmodelRepositoryTopics.parse(topic)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "a/b", "a+", "#"})
    void rejectsRepositoryNamesThatAreNoTopicLevel(String name) {
        assertThatThrownBy(() -> SubmodelRepositoryTopics.topic(name, Type.CREATED)).isInstanceOf(IllegalArgumentException.class);
    }
}
