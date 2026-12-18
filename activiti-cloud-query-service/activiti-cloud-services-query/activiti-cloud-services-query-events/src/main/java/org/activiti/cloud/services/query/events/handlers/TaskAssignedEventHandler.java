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
import java.util.stream.Stream;
import org.activiti.api.task.model.Task;
import org.activiti.api.task.model.events.TaskRuntimeEvent;
import org.activiti.cloud.api.model.shared.events.CloudRuntimeEvent;
import org.activiti.cloud.api.task.model.events.CloudTaskAssignedEvent;
import org.activiti.cloud.services.query.model.QueryException;
import org.activiti.cloud.services.query.model.TaskAssignmentEventReceiptEntity;
import org.activiti.cloud.services.query.model.TaskAssignmentHistoryEntity;
import org.activiti.cloud.services.query.model.TaskEntity;
import org.springframework.util.StringUtils;

public class TaskAssignedEventHandler implements QueryEventHandler {

    private static final String ASSIGNED = "ASSIGNED";

    private static final String RELEASED = "RELEASED";

    private static final String REASSIGNMENT_HISTORY_QUERY =
        "select h from TaskAssignmentHistory h " +
        "where h.taskId = :taskId and h.reassignmentId = :reassignmentId and h.actor = :actor " +
        "order by h.timestamp desc, h.id desc";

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
        Optional<TaskAssignmentHistoryEntity> pairedHistory = completePendingReassignment(taskAssignedEvent, assignee);
        boolean reassignmentClaim =
            ASSIGNED.equals(taskAssignedEvent.getAssignmentAction()) &&
            StringUtils.hasLength(taskAssignedEvent.getReassignmentId());
        if (pairedHistory.isEmpty() && (!Objects.equals(previousAssignee, assignee) || reassignmentClaim)) {
            recordHistory(taskAssignedEvent, previousAssignee, assignee);
        }
        if (pairedHistory.isPresent() && !StringUtils.hasLength(assignee)) {
            // The release leg arrived after its claim; the task already reflects the newer assignee.
            return;
        }
        updateTask(queryTaskEntity, taskAssignedEvent, assignee);
    }

    private void recordHistory(CloudTaskAssignedEvent event, String previousAssignee, String assignee) {
        TaskAssignmentHistoryEntity history = new TaskAssignmentHistoryEntity(
            event.getId(),
            event.getEntity().getId(),
            event.getActor(),
            previousAssignee,
            assignee,
            resolveAssignmentAction(event.getAssignmentAction(), assignee),
            event.getTimestamp()
        );
        history.setReason(event.getReason());
        history.setActorUsername(event.getActorUsername());
        if (ASSIGNED.equals(event.getAssignmentAction())) {
            history.setReassignmentId(event.getReassignmentId());
        }
        entityManager.persist(history);
    }

    private void updateTask(TaskEntity queryTaskEntity, CloudTaskAssignedEvent taskAssignedEvent, String assignee) {
        Task eventTask = taskAssignedEvent.getEntity();
        queryTaskEntity.setAssignee(assignee);
        if (StringUtils.hasLength(assignee)) {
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

    private static String resolveAssignmentAction(String action, String assignee) {
        if ((action == null || ASSIGNED.equals(action)) && !StringUtils.hasLength(assignee)) {
            return RELEASED;
        }
        return action == null ? ASSIGNED : action;
    }

    private Optional<TaskAssignmentHistoryEntity> completePendingReassignment(
        CloudTaskAssignedEvent event,
        String assignee
    ) {
        if (!ASSIGNED.equals(event.getAssignmentAction()) || !StringUtils.hasLength(event.getReassignmentId())) {
            return Optional.empty();
        }
        boolean isClaim = StringUtils.hasLength(assignee);
        Stream<TaskAssignmentHistoryEntity> matchingHistory = entityManager
            .createQuery(REASSIGNMENT_HISTORY_QUERY, TaskAssignmentHistoryEntity.class)
            .setParameter("taskId", event.getEntity().getId())
            .setParameter("reassignmentId", event.getReassignmentId())
            .setParameter("actor", event.getActor())
            .getResultStream()
            .filter(history -> matchesReassignment(history, event, isClaim));
        Optional<TaskAssignmentHistoryEntity> pairedHistory = matchingHistory.findFirst();
        pairedHistory.ifPresent(history -> {
            if (isClaim) {
                history.setAction(ASSIGNED);
                history.setNewAssignee(assignee);
            } else {
                history.setTimestamp(event.getTimestamp());
            }
            history.setReassignmentId(null);
            if (history.getReason() == null) {
                history.setReason(event.getReason());
            }
            if (history.getActorUsername() == null) {
                history.setActorUsername(event.getActorUsername());
            }
        });
        return pairedHistory;
    }

    private static boolean matchesReassignment(
        TaskAssignmentHistoryEntity history,
        CloudTaskAssignedEvent event,
        boolean isClaim
    ) {
        if (
            !Objects.equals(history.getReassignmentId(), event.getReassignmentId()) ||
            !Objects.equals(history.getActor(), event.getActor())
        ) {
            return false;
        }
        if (isClaim) {
            return RELEASED.equals(history.getAction()) && !StringUtils.hasLength(history.getNewAssignee());
        }
        return ASSIGNED.equals(history.getAction()) && StringUtils.hasLength(history.getNewAssignee());
    }

    @Override
    public String getHandledEvent() {
        return TaskRuntimeEvent.TaskEvents.TASK_ASSIGNED.name();
    }
}
