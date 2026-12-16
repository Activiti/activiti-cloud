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

import jakarta.persistence.CascadeType;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.OneToOne;
import java.util.Objects;
import org.activiti.cloud.api.task.model.events.CloudTaskAssignedEvent;

@Entity(name = TaskAssignedEventEntity.TASK_ASSIGNED_EVENT)
@DiscriminatorValue(value = TaskAssignedEventEntity.TASK_ASSIGNED_EVENT)
public class TaskAssignedEventEntity extends TaskAuditEventEntity {

    protected static final String TASK_ASSIGNED_EVENT = "TaskAssignedEvent";

    @OneToOne(mappedBy = "taskAssignedEvent", cascade = CascadeType.ALL, fetch = FetchType.EAGER)
    private TaskAssignmentEventMetadataEntity assignmentMetadata;

    public TaskAssignedEventEntity() {}

    public TaskAssignedEventEntity(CloudTaskAssignedEvent cloudEvent) {
        super(cloudEvent);
        TaskAssignmentEventMetadataEntity metadata = new TaskAssignmentEventMetadataEntity(this, cloudEvent);
        if (metadata.hasMetadata()) {
            this.assignmentMetadata = metadata;
        }
    }

    public TaskAssignmentEventMetadataEntity getAssignmentMetadata() {
        return assignmentMetadata;
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (obj == null || getClass() != obj.getClass()) {
            return false;
        }
        TaskAssignedEventEntity other = (TaskAssignedEventEntity) obj;
        return getId() != null && Objects.equals(getId(), other.getId());
    }

    @Override
    public String toString() {
        StringBuilder builder = new StringBuilder();
        builder.append("TaskAssignedEventEntity [toString()=").append(super.toString()).append("]");
        return builder.toString();
    }
}
