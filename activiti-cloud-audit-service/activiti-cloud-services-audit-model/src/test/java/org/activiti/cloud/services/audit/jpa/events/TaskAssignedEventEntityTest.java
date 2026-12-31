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
package org.activiti.cloud.services.audit.jpa.events;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Stream;
import org.activiti.api.task.model.impl.TaskImpl;
import org.activiti.cloud.api.task.model.impl.events.CloudTaskAssignedEventImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class TaskAssignedEventEntityTest {

    @Test
    void shouldCompareEntitiesByIdRegardlessOfAssignmentMetadata() {
        CloudTaskAssignedEventImpl event = new CloudTaskAssignedEventImpl("event-id", 100L, new TaskImpl());
        event.setSequenceNumber(0);
        event.setReason("Handover");
        TaskAssignedEventEntity entity = new TaskAssignedEventEntity(event);
        TaskAssignedEventEntity other = new TaskAssignedEventEntity();
        entity.setId(1L);
        other.setId(1L);

        assertThat(entity.getAssignmentMetadata()).isNotNull();
        assertThat(other.getAssignmentMetadata()).isNull();
        assertThat(entity).isEqualTo(other).hasSameHashCodeAs(other);
        assertThat(other).isEqualTo(entity);
    }

    @Test
    void shouldDistinguishDifferentIds() {
        TaskAssignedEventEntity entity = new TaskAssignedEventEntity();
        TaskAssignedEventEntity other = new TaskAssignedEventEntity();
        entity.setId(1L);
        other.setId(2L);

        assertThat(entity).isNotEqualTo(other);
        assertThat(other).isNotEqualTo(entity);
    }

    @Test
    void shouldDistinguishTransientEntitiesFromOtherInstances() {
        TaskAssignedEventEntity entity = new TaskAssignedEventEntity();
        TaskAssignedEventEntity other = new TaskAssignedEventEntity();

        assertThat(entity).isNotEqualTo(other);
        assertThat(other).isNotEqualTo(entity);
        other.setId(1L);
        assertThat(entity).isNotEqualTo(other);
        assertThat(other).isNotEqualTo(entity);
    }

    @ParameterizedTest
    @MethodSource("equalityCases")
    void shouldRespectEqualityContract(AuditEventEntity entity, AuditEventEntity other, boolean expected) {
        assertThat(entity.equals(other)).isEqualTo(expected);
    }

    private static Stream<Arguments> equalityCases() {
        TaskAssignedEventEntity transientEntity = new TaskAssignedEventEntity();
        TaskAssignedEventEntity entity = new TaskAssignedEventEntity();
        TaskCreatedEventEntity other = new TaskCreatedEventEntity();
        entity.setId(1L);
        other.setId(1L);

        return Stream.of(
            Arguments.of(transientEntity, transientEntity, true),
            Arguments.of(entity, entity, true),
            Arguments.of(entity, null, false),
            Arguments.of(entity, other, false),
            Arguments.of(other, entity, false)
        );
    }

    @Test
    void shouldKeepHashCodeStableWhenIdIsAssigned() {
        TaskAssignedEventEntity entity = new TaskAssignedEventEntity();
        int hashCode = entity.hashCode();

        entity.setId(1L);

        assertThat(entity.hashCode()).isEqualTo(hashCode);
    }
}
