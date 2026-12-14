/*
 * Copyright 2017-2026 Hyland Software, Inc. and its affiliates.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.activiti.cloud.services.query.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Named.named;

import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class VariableEntityPayloadTest {

    @ParameterizedTest
    @MethodSource("variables")
    void should_clearValueAndPreserveMetadata(AbstractVariableEntity variable) {
        variable.setName("payload");
        variable.setType("json");
        variable.setProcessInstanceId("process");
        variable.setExecutionId("execution");
        String taskId = variable.getTaskId();
        boolean taskVariable = variable.isTaskVariable();
        variable.setValue(Map.of("nested", "secret"));
        assertThat(variable.hasValue()).isTrue();

        variable.clearValue();
        variable.clearValue();

        assertThat(variable.hasValue()).isFalse();
        assertThat((Object) variable.getValue()).isNull();
        assertThat(variable.getName()).isEqualTo("payload");
        assertThat(variable.getType()).isEqualTo("json");
        assertThat(variable.getProcessInstanceId()).isEqualTo("process");
        assertThat(variable.getExecutionId()).isEqualTo("execution");
        assertThat(variable.getTaskId()).isEqualTo(taskId);
        assertThat(variable.isTaskVariable()).isEqualTo(taskVariable);
    }

    @ParameterizedTest
    @MethodSource("variables")
    void should_preserveNullValue(AbstractVariableEntity variable) {
        variable.setValue(null);
        assertThat(variable.hasValue()).isFalse();

        variable.clearValue();
        variable.clearValue();

        assertThat(variable.hasValue()).isFalse();
        assertThat((Object) variable.getValue()).isNull();
    }

    @ParameterizedTest
    @MethodSource("variables")
    void should_treatEmptyValueAsPresent(AbstractVariableEntity variable) {
        variable.setValue(Map.of());
        assertThat(variable.hasValue()).isTrue();

        variable.clearValue();

        assertThat(variable.hasValue()).isFalse();
    }

    static Stream<Named<AbstractVariableEntity>> variables() {
        var task = new TaskVariableEntity();
        task.setTaskId("task");
        return Stream.of(named("process", new ProcessVariableEntity()), named("task", task));
    }
}
