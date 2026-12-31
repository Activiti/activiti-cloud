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
package org.activiti.cloud.services.audit.jpa.converters;

import static org.assertj.core.api.Assertions.assertThat;

import org.activiti.api.task.model.Task;
import org.activiti.api.task.model.impl.TaskImpl;
import org.activiti.cloud.api.task.model.impl.events.CloudTaskAssignedEventImpl;
import org.activiti.cloud.services.audit.jpa.events.TaskAssignedEventEntity;
import org.activiti.cloud.services.audit.jpa.events.TaskAssignmentEventMetadataEntity;
import org.junit.jupiter.api.Test;

class TaskAssignedEventConverterTest {

    private final TaskAssignedEventConverter eventConverter = new TaskAssignedEventConverter(
        new EventContextInfoAppender()
    );

    @Test
    void shouldPreserveAssignmentMetadataWhenConvertingToAndFromAuditEntity() {
        CloudTaskAssignedEventImpl event = assignmentEvent();

        TaskAssignedEventEntity auditEvent = (TaskAssignedEventEntity) eventConverter.convertToEntity(event);
        TaskAssignmentEventMetadataEntity metadata = auditEvent.getAssignmentMetadata();

        assertThat(metadata)
            .returns("admin-id", TaskAssignmentEventMetadataEntity::getActor)
            .returns("admin-user", TaskAssignmentEventMetadataEntity::getActorUsername)
            .returns("handover", TaskAssignmentEventMetadataEntity::getReason)
            .returns("ASSIGNED", TaskAssignmentEventMetadataEntity::getAssignmentAction)
            .returns("reassignment-id", TaskAssignmentEventMetadataEntity::getReassignmentId);

        CloudTaskAssignedEventImpl restored = (CloudTaskAssignedEventImpl) eventConverter.convertToAPI(auditEvent);

        assertThat(restored)
            .returns("admin-id", CloudTaskAssignedEventImpl::getActor)
            .returns("admin-user", CloudTaskAssignedEventImpl::getActorUsername)
            .returns("handover", CloudTaskAssignedEventImpl::getReason)
            .returns("ASSIGNED", CloudTaskAssignedEventImpl::getAssignmentAction)
            .returns("reassignment-id", CloudTaskAssignedEventImpl::getReassignmentId);
    }

    @Test
    void shouldConvertLegacyAuditEventWithoutAssignmentMetadata() {
        CloudTaskAssignedEventImpl event = new CloudTaskAssignedEventImpl("event-id", 100L, task());
        event.setSequenceNumber(0);
        event.setActor(null);
        TaskAssignedEventEntity auditEvent = (TaskAssignedEventEntity) eventConverter.convertToEntity(event);

        CloudTaskAssignedEventImpl restored = (CloudTaskAssignedEventImpl) eventConverter.convertToAPI(auditEvent);

        assertThat(auditEvent.getAssignmentMetadata()).isNull();
        assertThat(restored.getReason()).isNull();
        assertThat(restored.getAssignmentAction()).isNull();
        assertThat(restored.getReassignmentId()).isNull();
    }

    private static CloudTaskAssignedEventImpl assignmentEvent() {
        CloudTaskAssignedEventImpl event = new CloudTaskAssignedEventImpl("event-id", 100L, task());
        event.setSequenceNumber(0);
        event.setActor("admin-id");
        event.setActorUsername("admin-user");
        event.setReason("handover");
        event.setAssignmentAction("ASSIGNED");
        event.setReassignmentId("reassignment-id");
        return event;
    }

    private static Task task() {
        TaskImpl task = new TaskImpl("task-id", "Task", Task.TaskStatus.ASSIGNED);
        task.setAssignee("user-id");
        return task;
    }
}
