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
/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 */

package org.activiti.cloud.services.rest.controllers;

import java.util.Collections;
import java.util.List;
import org.activiti.api.runtime.shared.query.Page;
import org.activiti.api.task.model.Task;
import org.activiti.api.task.model.builders.TaskPayloadBuilder;
import org.activiti.api.task.model.payloads.CompleteTaskPayload;
import org.activiti.api.task.model.payloads.UpdateTaskPayload;
import org.activiti.api.task.model.results.TaskAssignmentResult;
import org.activiti.api.task.runtime.TaskAdminRuntime;
import org.activiti.cloud.alfresco.data.domain.AlfrescoPagedModelAssembler;
import org.activiti.cloud.api.task.model.CloudTask;
import org.activiti.cloud.services.core.pageable.SpringPageConverter;
import org.activiti.cloud.services.events.assignment.TaskAssignmentHistoryContext;
import org.activiti.cloud.services.rest.api.TaskAdminController;
import org.activiti.cloud.services.rest.api.payload.AssignTaskWithReasonPayload;
import org.activiti.cloud.services.rest.api.payload.AssignTasksWithReasonPayload;
import org.activiti.cloud.services.rest.api.payload.AssignmentReasonPayload;
import org.activiti.cloud.services.rest.api.resources.CloudTaskAssignmentResult;
import org.activiti.cloud.services.rest.assemblers.CollectionModelAssembler;
import org.activiti.cloud.services.rest.assemblers.TaskAssignmentResultRepresentationModelAssembler;
import org.activiti.cloud.services.rest.assemblers.TaskRepresentationModelAssembler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Pageable;
import org.springframework.hateoas.CollectionModel;
import org.springframework.hateoas.EntityModel;
import org.springframework.hateoas.PagedModel;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class TaskAdminControllerImpl implements TaskAdminController {

    private static final Logger LOGGER = LoggerFactory.getLogger(TaskAdminControllerImpl.class);

    private static final String ASSIGNED = "ASSIGNED";

    private final TaskAdminRuntime taskAdminRuntime;

    private final TaskRepresentationModelAssembler taskRepresentationModelAssembler;

    private final AlfrescoPagedModelAssembler<Task> pagedCollectionModelAssembler;

    private final SpringPageConverter pageConverter;

    private final TaskAssignmentResultRepresentationModelAssembler taskAssignmentResultRepresentationModelAssembler;

    private final CollectionModelAssembler resourcesAssembler;

    private final int bulkAssignMaxItems;

    private final boolean bulkAssignMaxItemsEnabled;

    @Autowired
    public TaskAdminControllerImpl(
        TaskAdminRuntime taskAdminRuntime,
        TaskRepresentationModelAssembler taskRepresentationModelAssembler,
        AlfrescoPagedModelAssembler<Task> pagedCollectionModelAssembler,
        SpringPageConverter pageConverter,
        TaskAssignmentResultRepresentationModelAssembler taskAssignmentResultRepresentationModelAssembler,
        CollectionModelAssembler resourcesAssembler,
        @Value("${activiti.cloud.rest.bulk-assign.max-items}") int bulkAssignMaxItems,
        @Value("${activiti.cloud.rest.bulk-assign.max-items.enabled}") boolean bulkAssignMaxItemsEnabled
    ) {
        this.taskAdminRuntime = taskAdminRuntime;
        this.taskRepresentationModelAssembler = taskRepresentationModelAssembler;
        this.pagedCollectionModelAssembler = pagedCollectionModelAssembler;
        this.pageConverter = pageConverter;
        this.taskAssignmentResultRepresentationModelAssembler = taskAssignmentResultRepresentationModelAssembler;
        this.resourcesAssembler = resourcesAssembler;
        this.bulkAssignMaxItems = bulkAssignMaxItems;
        this.bulkAssignMaxItemsEnabled = bulkAssignMaxItemsEnabled;
    }

    @Override
    public PagedModel<EntityModel<CloudTask>> getTasks(Pageable pageable) {
        Page<Task> tasksPage = taskAdminRuntime.tasks(pageConverter.toAPIPageable(pageable));
        return pagedCollectionModelAssembler.toModel(
            pageable,
            pageConverter.toSpringPage(pageable, tasksPage),
            taskRepresentationModelAssembler
        );
    }

    @Override
    public EntityModel<CloudTask> getTaskById(@PathVariable String taskId) {
        Task task = taskAdminRuntime.task(taskId);
        return taskRepresentationModelAssembler.toModel(task);
    }

    @Override
    public EntityModel<CloudTask> completeTask(
        @PathVariable String taskId,
        @RequestBody(required = false) CompleteTaskPayload completeTaskPayload
    ) {
        TaskControllerLoggingHelper.logTaskAttempt(LOGGER, "complete", taskId);
        if (completeTaskPayload == null) {
            completeTaskPayload = TaskPayloadBuilder.complete().withTaskId(taskId).build();
        } else {
            completeTaskPayload.setTaskId(taskId);
        }
        return taskRepresentationModelAssembler.toModel(taskAdminRuntime.complete(completeTaskPayload));
    }

    @Override
    public EntityModel<CloudTask> deleteTask(@PathVariable String taskId) {
        TaskControllerLoggingHelper.logTaskAttempt(LOGGER, "delete", taskId);
        return taskRepresentationModelAssembler.toModel(
            taskAdminRuntime.delete(TaskPayloadBuilder.delete().withTaskId(taskId).build())
        );
    }

    @Override
    @SuppressWarnings("java:S6856")
    public EntityModel<CloudTask> releaseTask(
        @PathVariable String taskId,
        @RequestBody(required = false) AssignmentReasonPayload assignmentReasonPayload
    ) {
        TaskControllerLoggingHelper.logTaskAttempt(LOGGER, "release", taskId);
        return TaskAssignmentHistoryContext.withChange(
            "RELEASED",
            assignmentReasonPayload == null ? null : assignmentReasonPayload.getReason(),
            Collections.singleton(taskId),
            () ->
                taskRepresentationModelAssembler.toModel(
                    taskAdminRuntime.release(TaskPayloadBuilder.release().withTaskId(taskId).build())
                )
        );
    }

    @Override
    public EntityModel<CloudTask> updateTask(
        @PathVariable String taskId,
        @RequestBody UpdateTaskPayload updateTaskPayload
    ) {
        TaskControllerLoggingHelper.logTaskAttempt(LOGGER, "update", taskId);
        if (updateTaskPayload != null) {
            updateTaskPayload.setTaskId(taskId);
        }
        return taskRepresentationModelAssembler.toModel(taskAdminRuntime.update(updateTaskPayload));
    }

    @Override
    public EntityModel<CloudTask> assign(
        @PathVariable String taskId,
        @RequestBody AssignTaskWithReasonPayload assignTaskPayload
    ) {
        TaskControllerLoggingHelper.logTaskAttempt(LOGGER, "assign", taskId);
        if (assignTaskPayload != null) {
            assignTaskPayload.setTaskId(taskId);
        }
        return TaskAssignmentHistoryContext.withChange(
            ASSIGNED,
            assignTaskPayload == null ? null : assignTaskPayload.getReason(),
            Collections.singleton(taskId),
            () -> taskRepresentationModelAssembler.toModel(taskAdminRuntime.assign(assignTaskPayload))
        );
    }

    @Override
    public PagedModel<EntityModel<CloudTask>> assign(@RequestBody AssignTasksWithReasonPayload assignTasksPayload) {
        TaskControllerLoggingHelper.logTaskAttempt(LOGGER, "assign multiple tasks");
        return TaskAssignmentHistoryContext.withChange(
            ASSIGNED,
            assignTasksPayload == null ? null : assignTasksPayload.getReason(),
            assignTasksPayload == null || assignTasksPayload.getTaskIds() == null
                ? List.of()
                : assignTasksPayload.getTaskIds(),
            () -> {
                Page<Task> tasks = taskAdminRuntime.assignMultiple(assignTasksPayload);
                Pageable pageable =
                    tasks.getTotalItems() == 0 ? Pageable.unpaged() : Pageable.ofSize(tasks.getTotalItems());
                return pagedCollectionModelAssembler.toModel(
                    pageConverter.toSpringPage(pageable, tasks),
                    taskRepresentationModelAssembler
                );
            }
        );
    }

    @Override
    public CollectionModel<EntityModel<CloudTaskAssignmentResult>> bulkAssign(
        @RequestBody AssignTasksWithReasonPayload assignTasksPayload
    ) {
        TaskControllerLoggingHelper.logTaskAttempt(LOGGER, "bulk assign tasks");
        validateBulkAssignPayload(assignTasksPayload);
        List<TaskAssignmentResult> results = TaskAssignmentHistoryContext.withChange(
            ASSIGNED,
            assignTasksPayload.getReason(),
            assignTasksPayload.getTaskIds(),
            () -> taskAdminRuntime.assignMultipleWithResults(assignTasksPayload)
        );
        return resourcesAssembler.toCollectionModel(results, taskAssignmentResultRepresentationModelAssembler);
    }

    private void validateBulkAssignPayload(AssignTasksWithReasonPayload assignTasksPayload) {
        List<String> taskIds = assignTasksPayload.getTaskIds();
        if (taskIds == null || taskIds.isEmpty()) {
            throw new IllegalStateException("taskIds must not be empty");
        }
        if (taskIds.stream().anyMatch(taskId -> taskId == null || taskId.isBlank())) {
            throw new IllegalStateException("taskIds must not contain null or blank values");
        }
        if (bulkAssignMaxItemsEnabled && taskIds.size() > bulkAssignMaxItems) {
            throw new IllegalStateException("Exceeded max limit of " + bulkAssignMaxItems + " elements");
        }
        if (assignTasksPayload.getAssignee() == null || assignTasksPayload.getAssignee().isBlank()) {
            throw new IllegalStateException("assignee must not be blank");
        }
    }
}
