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

import java.util.Objects;
import org.activiti.api.task.model.Task;
import org.activiti.api.task.model.events.TaskRuntimeEvent;
import org.activiti.cloud.api.task.model.events.CloudTaskAssignedEvent;

public class CloudTaskAssignedEventImpl extends CloudTaskEventImpl implements CloudTaskAssignedEvent {

    private String reason;
    private String assignmentAction;
    private String reassignmentId;

    public CloudTaskAssignedEventImpl() {}

    public CloudTaskAssignedEventImpl(Task task) {
        super(task);
    }

    public CloudTaskAssignedEventImpl(String id, Long timestamp, Task task) {
        super(id, timestamp, task);
    }

    @Override
    public TaskRuntimeEvent.TaskEvents getEventType() {
        return TaskRuntimeEvent.TaskEvents.TASK_ASSIGNED;
    }

    @Override
    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    @Override
    public String getAssignmentAction() {
        return assignmentAction;
    }

    public void setAssignmentAction(String assignmentAction) {
        this.assignmentAction = assignmentAction;
    }

    @Override
    public String getReassignmentId() {
        return reassignmentId;
    }

    public void setReassignmentId(String reassignmentId) {
        this.reassignmentId = reassignmentId;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof CloudTaskAssignedEventImpl other) || !super.equals(obj)) {
            return false;
        }
        return (
            Objects.equals(reason, other.reason) &&
            Objects.equals(assignmentAction, other.assignmentAction) &&
            Objects.equals(reassignmentId, other.reassignmentId)
        );
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), reason, assignmentAction, reassignmentId);
    }
}
