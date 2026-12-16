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

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import org.activiti.cloud.api.task.model.events.CloudTaskAssignedEvent;

@Entity
@Table(name = "task_assignment_event_metadata")
public class TaskAssignmentEventMetadataEntity {

    @Id
    @Column(name = "audit_event_id")
    private Long auditEventId;

    @MapsId
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "audit_event_id")
    private TaskAssignedEventEntity taskAssignedEvent;

    private String actor;
    private String actorUsername;
    private String reason;

    @Column(name = "assignment_action")
    private String assignmentAction;

    private String reassignmentId;

    protected TaskAssignmentEventMetadataEntity() {}

    TaskAssignmentEventMetadataEntity(TaskAssignedEventEntity taskAssignedEvent, CloudTaskAssignedEvent event) {
        this.taskAssignedEvent = taskAssignedEvent;
        this.actor = event.getActor();
        this.actorUsername = event.getActorUsername();
        this.reason = event.getReason();
        this.assignmentAction = event.getAssignmentAction();
        this.reassignmentId = event.getReassignmentId();
    }

    boolean hasMetadata() {
        return (
            actor != null ||
            actorUsername != null ||
            reason != null ||
            assignmentAction != null ||
            reassignmentId != null
        );
    }

    public String getActor() {
        return actor;
    }

    public String getActorUsername() {
        return actorUsername;
    }

    public String getReason() {
        return reason;
    }

    public String getAssignmentAction() {
        return assignmentAction;
    }

    public String getReassignmentId() {
        return reassignmentId;
    }
}
