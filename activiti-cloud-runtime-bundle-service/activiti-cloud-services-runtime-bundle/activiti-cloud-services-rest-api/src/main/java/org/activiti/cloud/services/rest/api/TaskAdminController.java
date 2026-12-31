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
package org.activiti.cloud.services.rest.api;

import static org.springframework.http.MediaType.APPLICATION_JSON_VALUE;

import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.activiti.api.task.model.payloads.CompleteTaskPayload;
import org.activiti.api.task.model.payloads.UpdateTaskPayload;
import org.activiti.cloud.api.task.model.CloudTask;
import org.activiti.cloud.services.rest.api.payload.AssignTaskWithReasonPayload;
import org.activiti.cloud.services.rest.api.payload.AssignTasksWithReasonPayload;
import org.activiti.cloud.services.rest.api.payload.AssignmentReasonPayload;
import org.activiti.cloud.services.rest.api.resources.CloudTaskAssignmentResult;
import org.springframework.data.domain.Pageable;
import org.springframework.hateoas.CollectionModel;
import org.springframework.hateoas.EntityModel;
import org.springframework.hateoas.MediaTypes;
import org.springframework.hateoas.PagedModel;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;

@RequestMapping(value = "/admin/v1/tasks", produces = { MediaTypes.HAL_JSON_VALUE, MediaType.APPLICATION_JSON_VALUE })
public interface TaskAdminController {
    @RequestMapping(method = RequestMethod.GET)
    PagedModel<EntityModel<CloudTask>> getTasks(Pageable pageable);

    @RequestMapping(value = "/{taskId}", method = RequestMethod.GET)
    EntityModel<CloudTask> getTaskById(
        @Parameter(description = "Enter the taskId to retrieve task by id") @PathVariable String taskId
    );

    @RequestMapping(value = "/{taskId}", method = RequestMethod.PUT)
    EntityModel<CloudTask> updateTask(
        @Parameter(description = "Enter the taskId to update task") @PathVariable("taskId") String taskId,
        @RequestBody UpdateTaskPayload updateTaskPayload
    );

    @RequestMapping(value = "/{taskId}/complete", method = RequestMethod.POST)
    EntityModel<CloudTask> completeTask(
        @Parameter(description = "Enter the taskId to complete task") @PathVariable String taskId,
        @RequestBody(required = false) CompleteTaskPayload completeTaskPayload
    );

    @PostMapping(value = "/{taskId}/release")
    EntityModel<CloudTask> releaseTask(
        @Parameter(description = "Enter the taskId to release task") @PathVariable("taskId") String taskId,
        @Valid @RequestBody(required = false) AssignmentReasonPayload assignmentReasonPayload
    );

    @RequestMapping(value = "/{taskId}", method = RequestMethod.DELETE)
    EntityModel<CloudTask> deleteTask(
        @Parameter(description = "Enter the taskId to delete task") @PathVariable String taskId
    );

    @RequestMapping(value = "/{taskId}/assign", method = RequestMethod.POST)
    EntityModel<CloudTask> assign(
        @Parameter(description = "Enter the taskId to assign") @PathVariable("taskId") String taskId,
        @Valid @RequestBody AssignTaskWithReasonPayload assignTaskPayload
    );

    @PostMapping(value = "/assign", consumes = APPLICATION_JSON_VALUE)
    PagedModel<EntityModel<CloudTask>> assign(@Valid @RequestBody AssignTasksWithReasonPayload assignTasksPayload);

    @PostMapping(value = "/bulk-assign", consumes = APPLICATION_JSON_VALUE)
    CollectionModel<EntityModel<CloudTaskAssignmentResult>> bulkAssign(
        @Valid @RequestBody AssignTasksWithReasonPayload assignTasksPayload
    );
}
