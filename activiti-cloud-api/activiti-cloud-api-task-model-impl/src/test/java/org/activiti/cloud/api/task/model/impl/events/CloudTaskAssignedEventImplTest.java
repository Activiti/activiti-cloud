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
package org.activiti.cloud.api.task.model.impl.events;

import static org.assertj.core.api.Assertions.assertThat;

import org.activiti.api.task.model.impl.TaskImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CloudTaskAssignedEventImplTest {

    @Test
    void shouldIncludeAssignmentMetadataInEqualityAndHashCode() {
        TaskImpl task = new TaskImpl();
        task.setId("task-id");
        CloudTaskAssignedEventImpl event = new CloudTaskAssignedEventImpl("event-id", 100L, task);
        CloudTaskAssignedEventImpl other = new CloudTaskAssignedEventImpl("event-id", 100L, task);
        event.setReason("Workload");
        event.setAssignmentAction("CLAIMED");
        event.setReassignmentId("reassignment-id");
        other.setReason("Workload");
        other.setAssignmentAction("CLAIMED");
        other.setReassignmentId("reassignment-id");

        assertThat(event).isEqualTo(other).hasSameHashCodeAs(other);
        assertThat(other).isEqualTo(event);
    }

    @ParameterizedTest
    @CsvSource({ "Workload, CLAIMED", ", CLAIMED", "Workload," })
    void shouldDistinguishDifferentAssignmentMetadata(String reason, String action) {
        TaskImpl task = new TaskImpl();
        task.setId("task-id");
        CloudTaskAssignedEventImpl event = new CloudTaskAssignedEventImpl("event-id", 100L, task);
        CloudTaskAssignedEventImpl other = new CloudTaskAssignedEventImpl("event-id", 100L, task);
        other.setReason(reason);
        other.setAssignmentAction(action);
        other.setReassignmentId("reassignment-id");

        assertThat(event).isNotEqualTo(other);
        assertThat(other).isNotEqualTo(event);
    }

    @Test
    void shouldPreserveSuperclassEquality() {
        TaskImpl task = new TaskImpl();
        task.setId("task-id");
        CloudTaskAssignedEventImpl event = new CloudTaskAssignedEventImpl("event-id", 100L, task);
        CloudTaskAssignedEventImpl other = new CloudTaskAssignedEventImpl("other-event", 100L, task);

        assertThat(event).isNotEqualTo(other).isNotEqualTo(null);
    }

    @Test
    void shouldAllowNullAssignmentMetadata() {
        TaskImpl task = new TaskImpl();
        task.setId("task-id");
        CloudTaskAssignedEventImpl event = new CloudTaskAssignedEventImpl("event-id", 100L, task);
        CloudTaskAssignedEventImpl other = new CloudTaskAssignedEventImpl("event-id", 100L, task);

        assertThat(event).isEqualTo(other).hasSameHashCodeAs(other);
    }

    @Test
    void shouldIncludeReassignmentIdInEqualityAndHashCode() {
        TaskImpl task = new TaskImpl();
        task.setId("task-id");
        CloudTaskAssignedEventImpl event = new CloudTaskAssignedEventImpl("event-id", 100L, task);
        CloudTaskAssignedEventImpl other = new CloudTaskAssignedEventImpl("event-id", 100L, task);
        event.setReassignmentId("first-reassignment");
        other.setReassignmentId("second-reassignment");

        assertThat(event).isNotEqualTo(other);
    }

    @Test
    void shouldIncludeActorUsernameInEqualityAndHashCode() {
        TaskImpl task = new TaskImpl();
        task.setId("task-id");
        CloudTaskAssignedEventImpl event = new CloudTaskAssignedEventImpl("event-id", 100L, task);
        CloudTaskAssignedEventImpl other = new CloudTaskAssignedEventImpl("event-id", 100L, task);
        CloudTaskAssignedEventImpl different = new CloudTaskAssignedEventImpl("event-id", 100L, task);
        event.setActorUsername("testadmin");
        other.setActorUsername("testadmin");
        different.setActorUsername("another-admin");
        event.setReassignmentId("reassignment-id");
        other.setReassignmentId("reassignment-id");

        assertThat(event).isEqualTo(other).hasSameHashCodeAs(other).isNotEqualTo(different);
    }
}
