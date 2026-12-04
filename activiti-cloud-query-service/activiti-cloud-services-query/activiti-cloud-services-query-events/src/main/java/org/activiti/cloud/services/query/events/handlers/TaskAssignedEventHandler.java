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
package org.activiti.cloud.services.query.events.handlers;

import jakarta.persistence.EntityManager;
import java.util.Date;
import java.util.Objects;
import java.util.Optional;
import org.activiti.api.task.model.Task;
import org.activiti.api.task.model.events.TaskRuntimeEvent;
import org.activiti.cloud.api.model.shared.events.CloudRuntimeEvent;
import org.activiti.cloud.api.task.model.events.CloudTaskAssignedEvent;
import org.activiti.cloud.services.query.model.QueryException;
import org.activiti.cloud.services.query.model.TaskAssignmentEventReceiptEntity;
import org.activiti.cloud.services.query.model.TaskAssignmentHistoryEntity;
import org.activiti.cloud.services.query.model.TaskEntity;

public class TaskAssignedEventHandler implements QueryEventHandler {

    private static final String ASSIGNED = "ASSIGNED";

    private static final String LATEST_HISTORY_QUERY =
        "select h from TaskAssignmentHistory h where h.taskId = :taskId order by h.timestamp desc, h.id desc";

    private final EntityManager entityManager;

    public TaskAssignedEventHandler(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @Override
    public void handle(CloudRuntimeEvent<?, ?> event) {
        CloudTaskAssignedEvent taskAssignedEvent = (CloudTaskAssignedEvent) event;
        if (entityManager.find(TaskAssignmentEventReceiptEntity.class, event.getId()) != null) {
            return;
        }
        Task eventTask = taskAssignedEvent.getEntity();
        Optional<TaskEntity> findResult = Optional.ofNullable(entityManager.find(TaskEntity.class, eventTask.getId()));
        TaskEntity queryTaskEntity = findResult.orElseThrow(() ->
            new QueryException("Unable to find task with id: " + eventTask.getId())
        );
        String assignee = eventTask.getAssignee();
        entityManager.persist(new TaskAssignmentEventReceiptEntity(event.getId(), eventTask.getId()));
        String previousAssignee = queryTaskEntity.getAssignee();
        if (
            !Objects.equals(previousAssignee, assignee) &&
            !completePendingReassignment(taskAssignedEvent, previousAssignee, assignee)
        ) {
            String action = taskAssignedEvent.getAssignmentAction();
            if (action == null) {
                action = assignee == null || assignee.isEmpty() ? "RELEASED" : ASSIGNED;
            }
            TaskAssignmentHistoryEntity history = new TaskAssignmentHistoryEntity(
                event.getId(),
                eventTask.getId(),
                event.getActor(),
                previousAssignee,
                assignee,
                action,
                event.getTimestamp()
            );
            history.setReason(taskAssignedEvent.getReason());
            history.setActorUsername(taskAssignedEvent.getActorUsername());
            entityManager.persist(history);
        }
        queryTaskEntity.setAssignee(assignee);
        if (assignee != null && !assignee.isEmpty()) {
            queryTaskEntity.setStatus(Task.TaskStatus.ASSIGNED);
        } else {
            queryTaskEntity.setStatus(Task.TaskStatus.CREATED);
        }
        queryTaskEntity.setLastModified(new Date(taskAssignedEvent.getTimestamp()));
        queryTaskEntity.setServiceName(taskAssignedEvent.getServiceName());
        queryTaskEntity.setServiceFullName(taskAssignedEvent.getServiceFullName());
        queryTaskEntity.setServiceVersion(taskAssignedEvent.getServiceVersion());
        queryTaskEntity.setAppName(taskAssignedEvent.getAppName());
        queryTaskEntity.setAppVersion(taskAssignedEvent.getAppVersion());
        queryTaskEntity.setOwner(eventTask.getOwner());
        queryTaskEntity.setClaimedDate(eventTask.getClaimedDate());

        entityManager.persist(queryTaskEntity);
    }

    // A non-admin reassignment is executed by the engine as release + claim, producing two events with the
    // ASSIGNED action. The release is recorded with an empty new assignee and completed here by the claim.
    private boolean completePendingReassignment(
        CloudTaskAssignedEvent event,
        String previousAssignee,
        String assignee
    ) {
        if (
            !ASSIGNED.equals(event.getAssignmentAction()) ||
            (previousAssignee != null && !previousAssignee.isEmpty()) ||
            assignee == null ||
            assignee.isEmpty()
        ) {
            return false;
        }
        Optional<TaskAssignmentHistoryEntity> pending = entityManager
            .createQuery(LATEST_HISTORY_QUERY, TaskAssignmentHistoryEntity.class)
            .setParameter("taskId", event.getEntity().getId())
            .setMaxResults(1)
            .getResultStream()
            .findFirst()
            .filter(
                latest ->
                    ASSIGNED.equals(latest.getAction()) &&
                    latest.getNewAssignee() == null &&
                    Objects.equals(latest.getActor(), event.getActor())
            );
        pending.ifPresent(history -> {
            history.setNewAssignee(assignee);
            history.setTimestamp(event.getTimestamp());
            if (history.getReason() == null) {
                history.setReason(event.getReason());
            }
        });
        return pending.isPresent();
    }

    @Override
    public String getHandledEvent() {
        return TaskRuntimeEvent.TaskEvents.TASK_ASSIGNED.name();
    }
}
