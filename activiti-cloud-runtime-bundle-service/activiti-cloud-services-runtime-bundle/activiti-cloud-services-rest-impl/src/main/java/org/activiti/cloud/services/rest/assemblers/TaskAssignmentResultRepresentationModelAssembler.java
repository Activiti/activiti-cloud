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
package org.activiti.cloud.services.rest.assemblers;

import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.CONFLICT;
import static org.springframework.http.HttpStatus.INTERNAL_SERVER_ERROR;
import static org.springframework.http.HttpStatus.NOT_FOUND;

import org.activiti.api.runtime.model.impl.ActivitiErrorMessageImpl;
import org.activiti.api.task.model.results.TaskAssignmentResult;
import org.activiti.cloud.services.rest.api.resources.CloudTaskAssignmentResult;
import org.springframework.hateoas.EntityModel;
import org.springframework.hateoas.server.RepresentationModelAssembler;
import org.springframework.http.HttpStatus;

public class TaskAssignmentResultRepresentationModelAssembler
    implements RepresentationModelAssembler<TaskAssignmentResult, EntityModel<CloudTaskAssignmentResult>>
{

    private final ToCloudTaskConverter converter;

    public TaskAssignmentResultRepresentationModelAssembler(ToCloudTaskConverter converter) {
        this.converter = converter;
    }

    @Override
    public EntityModel<CloudTaskAssignmentResult> toModel(TaskAssignmentResult taskAssignmentResult) {
        CloudTaskAssignmentResult cloudTaskAssignmentResult = new CloudTaskAssignmentResult();
        cloudTaskAssignmentResult.setTaskId(taskAssignmentResult.getTaskId());
        cloudTaskAssignmentResult.setStatus(taskAssignmentResult.getStatus());
        if (taskAssignmentResult.getTask() != null) {
            cloudTaskAssignmentResult.setTask(converter.from(taskAssignmentResult.getTask()));
        }
        if (taskAssignmentResult.getErrorType() != null) {
            cloudTaskAssignmentResult.setError(
                new ActivitiErrorMessageImpl(
                    toHttpStatus(taskAssignmentResult.getErrorType()).value(),
                    taskAssignmentResult.getErrorMessage()
                )
            );
        }
        return EntityModel.of(cloudTaskAssignmentResult);
    }

    private HttpStatus toHttpStatus(TaskAssignmentResult.ErrorType errorType) {
        return switch (errorType) {
            case NOT_FOUND -> NOT_FOUND;
            case INVALID_ARGUMENT -> CONFLICT;
            case INVALID_STATE -> BAD_REQUEST;
            case UNEXPECTED -> INTERNAL_SERVER_ERROR;
        };
    }
}
