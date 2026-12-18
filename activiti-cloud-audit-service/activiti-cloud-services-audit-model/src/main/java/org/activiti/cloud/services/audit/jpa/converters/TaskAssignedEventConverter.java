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

import org.activiti.api.task.model.events.TaskRuntimeEvent;
import org.activiti.cloud.api.model.shared.events.CloudRuntimeEvent;
import org.activiti.cloud.api.model.shared.impl.events.CloudRuntimeEventImpl;
import org.activiti.cloud.api.task.model.events.CloudTaskAssignedEvent;
import org.activiti.cloud.api.task.model.impl.events.CloudTaskAssignedEventImpl;
import org.activiti.cloud.services.audit.jpa.events.AuditEventEntity;
import org.activiti.cloud.services.audit.jpa.events.TaskAssignedEventEntity;
import org.activiti.cloud.services.audit.jpa.events.TaskAssignmentEventMetadataEntity;

public class TaskAssignedEventConverter extends BaseEventToEntityConverter {

    public TaskAssignedEventConverter(EventContextInfoAppender eventContextInfoAppender) {
        super(eventContextInfoAppender);
    }

    @Override
    public String getSupportedEvent() {
        return TaskRuntimeEvent.TaskEvents.TASK_ASSIGNED.name();
    }

    @Override
    protected TaskAssignedEventEntity createEventEntity(CloudRuntimeEvent cloudRuntimeEvent) {
        return new TaskAssignedEventEntity((CloudTaskAssignedEvent) cloudRuntimeEvent);
    }

    @Override
    protected CloudRuntimeEventImpl<?, ?> createAPIEvent(AuditEventEntity auditEventEntity) {
        TaskAssignedEventEntity taskAssignedEventEntity = (TaskAssignedEventEntity) auditEventEntity;

        CloudTaskAssignedEventImpl apiEvent = new CloudTaskAssignedEventImpl(
            taskAssignedEventEntity.getEventId(),
            taskAssignedEventEntity.getTimestamp(),
            taskAssignedEventEntity.getTask()
        );
        TaskAssignmentEventMetadataEntity metadata = taskAssignedEventEntity.getAssignmentMetadata();
        if (metadata != null) {
            apiEvent.setActor(metadata.getActor());
            apiEvent.setActorUsername(metadata.getActorUsername());
            apiEvent.setReason(metadata.getReason());
            apiEvent.setAssignmentAction(metadata.getAssignmentAction());
            apiEvent.setReassignmentId(metadata.getReassignmentId());
        }
        return apiEvent;
    }
}
